/*
GanttProject is an opensource project management tool.
Copyright (C) 2005-2016 GanttProject team

This file is part of GanttProject.

GanttProject is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

GanttProject is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with GanttProject.  If not, see <http://www.gnu.org/licenses/>.
*/
package net.sourceforge.ganttproject.gui

import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.core.option.DefaultEnumerationOption
import biz.ganttproject.core.time.TimeDuration
import biz.ganttproject.storage.*
import biz.ganttproject.storage.cloud.GPCloudDocument
import biz.ganttproject.storage.cloud.installOfflineMirror
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.fold
import com.google.common.collect.Lists
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.sourceforge.ganttproject.*
import net.sourceforge.ganttproject.action.GPAction
import net.sourceforge.ganttproject.action.CancelAction
import net.sourceforge.ganttproject.action.OkAction
import net.sourceforge.ganttproject.document.Document
import net.sourceforge.ganttproject.document.DocumentManager
import net.sourceforge.ganttproject.document.FileDocument
import net.sourceforge.ganttproject.gui.projectopen.DOCUMENT_ERROR_LOGGER
import net.sourceforge.ganttproject.gui.projectopen.showProjectOpenErrorDialog
import net.sourceforge.ganttproject.importer.Importer
import net.sourceforge.ganttproject.importer.ImporterWizardModel
import net.sourceforge.ganttproject.language.GanttLanguage
import net.sourceforge.ganttproject.plugins.PluginManager
import net.sourceforge.ganttproject.task.TaskImpl
import net.sourceforge.ganttproject.task.TaskManager
import net.sourceforge.ganttproject.task.TaskManagerImpl
import net.sourceforge.ganttproject.task.algorithm.AlgorithmCollection
import org.jdesktop.swingx.JXRadioGroup
import org.osgi.service.prefs.Preferences
import org.xml.sax.SAXException
import java.awt.BorderLayout
import java.awt.event.ActionEvent
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.function.Consumer
import java.util.regex.Pattern
import javax.swing.*

/**
 * When we open a file, we need to complete a number of steps in order to be sure
 * that should task dates change after the first scheduler run, user is informed about that.
 *
 * The steps are chained so that client can't invoke them in wrong order. Strategy is auto-closeable
 * and should be closed after using.
 *
 * @author bard
 */
internal class ProjectOpenStrategy(
  private val project: IGanttProject,
  private val uiFacade: UIFacade,
  private val signin: AuthenticationFlow,
  private val stateMachine: ProjectOpenStateMachine
  ) : AutoCloseable {
  private val myDiagnostics: ProjectOpenDiagnosticImpl
  private val myCloseables = Lists.newArrayList<AutoCloseable>()
  private val myEnableAlgorithmsCmd: AutoCloseable
  private val myAlgs: AlgorithmCollection
  private val myTasks = Lists.newArrayList<Runnable>()
  private var myOldDuration: TimeDuration? = null
  private val i18n = GanttLanguage.getInstance()
  private var myResetModifiedState = true
  enum class ConvertMilestones {
    UNKNOWN, TRUE, FALSE
  }

  init {
    myDiagnostics = ProjectOpenDiagnosticImpl(this.uiFacade)
    myAlgs = this.project.taskManager.algorithmCollection
    myEnableAlgorithmsCmd = AutoCloseable {
      myAlgs.scheduler.isEnabled = true
      myAlgs.recalculateTaskScheduleAlgorithm.isEnabled = true
      myAlgs.adjustTaskBoundsAlgorithm.isEnabled = true
    }
  }

  override fun close() {
    for (c in myCloseables) {
      try {
        c.close()
      } catch (e: Exception) {
        GPLogger.log(e)
      }

    }
  }

  fun start(document: Document) {
    val onlineDocument = document.asOnlineDocument() ?: run {
      stateMachine.state = ProjectOpenActivityDocumentReady(document)
      return
    }
    stateMachine.scope.launch {
      withContext(Dispatchers.IO) {
        try {
          val currentFetch = onlineDocument.fetchResultProperty.get() ?: onlineDocument.fetch().also { it.update() }
          processFetchResult(currentFetch, document).fold(
            success = { doc -> stateMachine.state = ProjectOpenActivityDocumentReady(doc)},
            failure = { stateMachine.state = it }
          )
        } catch (ex: ForbiddenException) {
          DOCUMENT_ERROR_LOGGER.error("Access to document {} forbidden: {}", onlineDocument, ex.message.orEmpty())
          // It is possible that we need to sign into GP Cloud to open a document.
          stateMachine.state = ProjectOpenActivityAuthRequired(document)
        } catch (ex: PaymentRequiredException) {
          // Or probably we need to pay.
          DOCUMENT_ERROR_LOGGER.error("Access to document {} permitted, but payment is required", onlineDocument)
          stateMachine.fail(ex)
        } catch (ex: SAXException) {
          // It is also possible that the document can't be parsed as XML.
          stateMachine.fail(Document.DocumentException(
            RootLocalizer.formatText("document.error.read.unsupportedFormat"), ex
          ))
        } catch (ex: Exception) {
          stateMachine.fail(ex)
        }
      }
    }
  }

  private fun processFetchResult(fetchResult: FetchResult, document: Document): Result<Document, ProjectOpenActivityState> {
    val onlineDoc = fetchResult.onlineDocument
    (onlineDoc as? GPCloudDocument)?.installOfflineMirror(project.documentManager)
    val mirrorDoc = onlineDoc.offlineMirror
    val offlineChecksum = mirrorDoc?.checksum() ?: return Ok(document)

    if (offlineChecksum == fetchResult.actualChecksum) {
      // Offline mirror and actual file online are identical, only version could change
      // Just read the online
      return Ok(document)
    }
    if (fetchResult.syncVersion == fetchResult.actualVersion) {
      // This is the case when we have local modifications not yet written online,
      // e.g. because we have been offline for a while and went online
      // when GP was closed.
      return Err(ProjectOpenActivityDocumentForked(document, fetchResult, ProjectOpenActivityDocumentForked.ForkCase.OFFLINE_AHEAD))
    } else {
      // Online is different from mirror, and we have to find out if we had
      // any offline modifications.
      if (offlineChecksum == fetchResult.syncChecksum) {
        return Ok(document)
      } else {
        // Files modified both locally and online. Ask user which one wins
        return Err(ProjectOpenActivityDocumentForked(document, fetchResult, ProjectOpenActivityDocumentForked.ForkCase.FORK))
      }
    }
  }

  // First we open file "as is", that is, without running any algorithms which
  // change task dates.
  @Throws(Exception::class)
  fun openFileAsIs(document: Document): Step1 {
    myCloseables.add(myEnableAlgorithmsCmd)
    myAlgs.scheduler.isEnabled = false
    myAlgs.recalculateTaskScheduleAlgorithm.isEnabled = false
    myAlgs.adjustTaskBoundsAlgorithm.isEnabled = false
    myAlgs.scheduler.setDiagnostic(myDiagnostics)
    try {
      project.open(document)
    } finally {
      myAlgs.scheduler.setDiagnostic(null)
    }
//    if (document.portfolio != null) {
//      val defaultDocument = document.portfolio.defaultDocument
//      project.open(defaultDocument)
//    }
    // The document was read with the events off, so nothing has derived the durations of effort driven tasks
    // yet. This is the place where a project is opened -- unlike a read of a document into a buffer project,
    // and unlike a restore below, which has its own derivation.
    myAlgs.effortDrivenDurationAlgorithm.run()
    myOldDuration = project.taskManager.projectLength
    return Step1()
  }


  // This step checks if there are legacy 1-day milestones in the project.
  // If there are legacy milestones, we ask the user what shall we do with them.
  // This involves interaction with Swing thread and later task of patching
  // milestones.
  internal inner class Step1 {
    fun checkLegacyMilestones(): Step2 {
      val taskManager = project.taskManager
      var hasLegacyMilestones = false
      for (t in taskManager.tasks) {
        if ((t as TaskImpl).isLegacyMilestone) {
          hasLegacyMilestones = true
          break
        }
      }

      if (hasLegacyMilestones && taskManager.isZeroMilestones == null) {
        val option = if (milestonesOption.selectedValue == null)
          ConvertMilestones.UNKNOWN
        else
          milestonesOption.selectedValue
        when (option) {
          ConvertMilestones.UNKNOWN -> myTasks.add(Runnable {
            try {
              project.taskManager.algorithmCollection.scheduler.setDiagnostic(myDiagnostics)
              tryPatchMilestones(project, taskManager)
            } finally {
              project.taskManager.algorithmCollection.scheduler.setDiagnostic(null)
            }
          })
          ConvertMilestones.TRUE -> {
            taskManager.isZeroMilestones = true
            myResetModifiedState = false
          }
          ConvertMilestones.FALSE -> taskManager.isZeroMilestones = false
          else -> taskManager.isZeroMilestones = false
        }
      }
      return Step2()
    }

    // Asks user what shall we do with milestones and updates milestones if user
    // decides to convert them. This code is executed by Step3.runUiTasks
    private fun tryPatchMilestones(project: IGanttProject, taskManager: TaskManager) {
      val buttonConvert = JRadioButton(i18n.getText("legacyMilestones.choice.convert"))
      val buttonKeep = JRadioButton(i18n.getText("legacyMilestones.choice.keep"))
      buttonConvert.isSelected = true
      val group = JXRadioGroup.create(arrayOf(buttonConvert, buttonKeep))
      group.setLayoutAxis(BoxLayout.PAGE_AXIS)
      val remember = JCheckBox(i18n.getText("legacyMilestones.choice.remember"))

      val content = Box.createVerticalBox()
      val question = JLabel(i18n.getText("legacyMilestones.question"), SwingConstants.LEADING)
      question.isOpaque = true
      question.alignmentX = 0.5f
      content.add(question)
      content.add(Box.createVerticalStrut(15))
      content.add(group)
      content.add(Box.createVerticalStrut(5))
      content.add(remember)

      val icon = Box.createVerticalBox()
      icon.add(JLabel(GPAction.getIcon("64", "dialog-question.png")))
      icon.add(Box.createVerticalGlue())

      val result = JPanel(BorderLayout())
      result.add(content, BorderLayout.CENTER)
      result.add(icon, BorderLayout.WEST)
      result.border = BorderFactory.createEmptyBorder(5, 5, 5, 5)
      uiFacade.createDialog(result, arrayOf<Action>(object : OkAction() {
        override fun actionPerformed(e: ActionEvent) {
          taskManager.isZeroMilestones = buttonConvert.isSelected
          if (remember.isSelected) {
            milestonesOption.selectedValue = if (buttonConvert.isSelected) ConvertMilestones.TRUE else ConvertMilestones.FALSE
          }
          adjustTasks(taskManager)
          project.isModified = true
        }
      }), i18n.getText("legacyMilestones.title"), null).show()
    }

    private fun adjustTasks(taskManager: TaskManager) {
      try {
        taskManager.algorithmCollection.scheduler.run()
      } catch (e: Exception) {
        GPLogger.logToLogger(e)
      }

    }
  }

  // This step runs the scheduler and checks if there are tasks with earliest start constraints
  // which changed their dates. Such tasks will be reported in the dialog.
  internal inner class Step2 {
    @Throws(Exception::class)
    fun checkEarliestStartConstraints(): Step3 {
      myAlgs.scheduler.setDiagnostic(myDiagnostics)
      // ==== Uncomment to see Scheduler Report in any project
      // myDiagnostics.info("Lorem ipsum dolor sit amet!")
      // myProject.taskManager.tasks.forEach { t -> myDiagnostics.addModifiedTask(t, Date(), Date()) }
      // ====
      try {
        // This actually runs the scheduler by enabling it
        myEnableAlgorithmsCmd.close()
        // We enabled algoritmhs so we don't need to keep them in the list of closeables
        myCloseables.remove(myEnableAlgorithmsCmd)
      } finally {
        myAlgs.scheduler.setDiagnostic(null)
      }
      // Analyze earliest start dates
      for (t in project.taskManager.tasks) {
        if (t.third != null && myDiagnostics.myModifiedTasks.containsKey(t)) {
          myDiagnostics.addReason(t, "scheduler.warning.table.reason.earliestStart")
        }
      }

      val newDuration = project.taskManager.projectLength
      if (!myDiagnostics.myModifiedTasks.isEmpty()) {
        // Some tasks have been modified, so let's add introduction text to the dialog
        myDiagnostics.info(i18n.getText("scheduler.warning.summary.item0"))
        if (newDuration.length != myOldDuration!!.length) {
          myDiagnostics.info(i18n.formatText("scheduler.warning.summary.item1", myOldDuration, newDuration))
        }
      }
      return Step3()
    }
  }

  // This step runs the collected UI tasks. First (optional) task is legacy milestones question;
  // the remaining are added here.
  internal inner class Step3 {
    fun runUiTasks(): Step4 {
      myTasks.add(Runnable {
        if (!myDiagnostics.myMessages.isEmpty()) {
          myDiagnostics.showDialog()
        }
      })
      if (myDiagnostics.myMessages.isEmpty() && myResetModifiedState) {
        myTasks.add(Runnable { project.isModified = false })
      }
      myTasks.add(Runnable {
        try {
          this@ProjectOpenStrategy.close()
        } catch (e: Exception) {
          GPLogger.log(e)
        }
      })
      processTasks(myTasks)
      return Step4()
    }

    private fun processTasks(tasks: MutableList<Runnable>) {
      if (tasks.isEmpty()) {
        return
      }
      val task = tasks.removeAt(0)
      val wrapper = Runnable {
        task.run()
        processTasks(tasks)
      }
      SwingUtilities.invokeLater(wrapper)
    }
  }

  internal class Step4 {
  }
  companion object {
    val milestonesOption = DefaultEnumerationOption(
        "milestones_to_zero", ConvertMilestones.values())
  }
}

/**
 * This class controls the process of opening a document passed in the command line arguments (or double-clicked in the
 * user interface). It tries to open the document and should it fail, tries to import it from MS Project format.
 */
internal class CommandLineProjectOpenStrategy(
  private val project: IGanttProject,
  private val documentManager: DocumentManager,
  private val taskManager: TaskManagerImpl,
  private val uiFacade: UIFacade,
  private val projectUiFacade: ProjectUIFacade,
  private val preferences: Preferences
) {
  /**
   * Opens the startup document: either the one passed in the command line, or the most recent one.
   * The returned future completes when we are done with the startup document, whatever the outcome is
   * (opened, failed, cancelled, declined by the user or nothing to open at all).
   */
  fun openStartupDocument(path: String?): CompletableFuture<Unit> {
    val done = CompletableFuture<Unit>()
    try {
      if (path != null) {
        doOpenStartupDocument(path, done)
      } else {
        maybeOpenLastDocument(done)
      }
    } catch (e: Exception) {
      done.complete(Unit)
      throw e
    }
    return done
  }

  private fun doOpenStartupDocument(path: String, done: CompletableFuture<Unit>) {
    DOCUMENT_LOGGER.debug(">>> openStartupDocument($path)")
    val document: Document = documentManager.getDocument(path)
    projectUiFacade.openProject(document, project, null).apply {
      stateCompleted.await {
        DOCUMENT_LOGGER.debug("<<< openStartupDocument($path)")
        done.complete(Unit)
      }
      stateCancelled.await {
        DOCUMENT_LOGGER.debug("<<< openStartupDocument($path) cancelled")
        done.complete(Unit)
      }
      stateFailed.await { it ->
        try {
          if (it.throwable is Document.DocumentException) {
            tryImportDocument(document, it.throwable)
          } else {
            uiFacade.showErrorDialog(it.throwable)
          }
        } finally {
          done.complete(Unit)
        }
      }
    }
  }

  private fun tryImportDocument(document: Document, ex: Exception) {
    try {
      if (!doTryImportDocument(document)) {
        uiFacade.showErrorDialog(ex)
      }
    } catch (e: Exception) {
      uiFacade.showErrorDialog(e)
    }
  }

  private fun doTryImportDocument(document: Document): Boolean {
    var success = false
    val importers = PluginManager.getExtensions(
      Importer.EXTENSION_POINT_ID,
      Importer::class.java
    )
    for (importer in importers) {
      if (Pattern.matches(".*(" + importer.fileNamePattern + ")$", document.filePath)) {
        try {
          taskManager.setEventsEnabled(false)
          importer.setContext(project, uiFacade, preferences)
          val wizardModel = ImporterWizardModel()
          importer.setModel(wizardModel)
          importer.setFile(File(document.filePath))
          importer.run()
          success = true
          break
        } catch (e: Throwable) {
          DOCUMENT_ERROR_LOGGER.error("Import with importer={} failed", importer, exception = e)
          uiFacade.showErrorDialog(e)
        } finally {
          taskManager.setEventsEnabled(true)
        }
      }
    }
    return success
  }

  // Tries to open the most recent document, if the corresponding option is switched on.
  // Opening a document may start some lengthy and unexpected activities, e.g. signing in to GanttProject Cloud in the
  // web browser, so we ask the user to confirm that they really want to open the last document.
  private fun maybeOpenLastDocument(done: CompletableFuture<Unit>) {
    // On macOS a file which the user double-clicked comes as an "open documents" event rather than as a command-line
    // argument. In this case we don't want to open the most recent document.
    if (!reopenLastFileOption.isChecked || DesktopIntegration.isOpenFileRequested()) {
      done.complete(Unit)
      return
    }
    val recentDocsConsumer = Consumer<List<RecentDocAsFolderItem>> { docList ->
      if (DesktopIntegration.isOpenFileRequested()) {
        // The open file request may come while we are loading the recent documents.
        done.complete(Unit)
        return@Consumer
      }
      val lastDocument = try {
        docList.firstOrNull()?.asDocument()
      } catch (e: Exception) {
        done.complete(Unit)
        throw e
      }
      if (lastDocument == null) {
        done.complete(Unit)
        return@Consumer
      }
      confirmOpenLastDocument(lastDocument, onDeclined = { done.complete(Unit) }) {
        try {
          val stateMachine = projectUiFacade.openProject(
            project.documentManager.getProxyDocument(lastDocument), project, null
          )
          stateMachine.stateCompleted.await { done.complete(Unit) }
          stateMachine.stateCancelled.await { done.complete(Unit) }
          stateMachine.stateFailed.await { error ->
            try {
              error.showProjectOpenErrorDialog(lastDocument, uiFacade.notificationManager)
            } finally {
              done.complete(Unit)
            }
          }
        } catch (e: Exception) {
          done.complete(Unit)
          DOCUMENT_ERROR_LOGGER.error("Failed to open the most recent document {}", lastDocument, exception = e)
          uiFacade.showErrorDialog(RootLocalizer.formatText("openLastDocument.error",
            lastDocument.fileName,
            e.cause?.message ?: e.message ?: RootLocalizer.formatText("error.channel.itemTitle")
          ))
        }
      }
    }
    val busyIndicator = Consumer<Boolean> {  }
    val progressLabel = RootLocalizer.create("foo")
    project.documentManager.loadRecentDocs(recentDocsConsumer, busyIndicator, progressLabel)
  }

  // Asks the user if they really want to open the given document and runs onConfirmed if the answer is yes.
  private fun confirmOpenLastDocument(document: Document, onDeclined: () -> Unit, onConfirmed: () -> Unit) {
    val documentKind = RootLocalizer.formatText(
      when {
        document is GPCloudDocument -> "openLastDocument.kind.cloud"
        document is FileDocument -> "openLastDocument.kind.local"
        else -> "openLastDocument.kind.remote"
      }
    )
    uiFacade.showOptionDialog(
      JOptionPane.QUESTION_MESSAGE,
      RootLocalizer.formatText("openLastDocument.question", document.fileName, documentKind),
      arrayOf(
        OkAction.create("yes") { onConfirmed() },
        CancelAction.create("no") { onDeclined() }
      )
    )
  }
}

private val DOCUMENT_LOGGER = GPLogger.create("Document.Info")
