/*
GanttProject is an opensource project management tool.
Copyright (C) 2004-2011 GanttProject Team

This program is free software; you can redistribute it and/or
modify it under the terms of the GNU General Public License
as published by the Free Software Foundation; either version 3
of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program; if not, write to the Free Software
Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */
package net.sourceforge.ganttproject.task;

import biz.ganttproject.core.calendar.AlwaysWorkingTimeCalendarImpl;
import biz.ganttproject.core.calendar.GPCalendarCalc;
import biz.ganttproject.core.chart.render.ShapePaint;
import biz.ganttproject.core.time.GanttCalendar;
import biz.ganttproject.core.time.TimeDuration;
import biz.ganttproject.core.time.TimeDurationImpl;
import biz.ganttproject.core.time.impl.GPTimeUnitStack;
import biz.ganttproject.customproperty.CustomColumnsException;
import biz.ganttproject.customproperty.CustomColumnsValues;
import biz.ganttproject.customproperty.CustomPropertyHolder;
import com.google.common.collect.ImmutableList;
import kotlin.Unit;
import net.sourceforge.ganttproject.GPLogger;
import net.sourceforge.ganttproject.chart.MilestoneTaskFakeActivity;
import net.sourceforge.ganttproject.document.AbstractURLDocument;
import net.sourceforge.ganttproject.document.Document;
import net.sourceforge.ganttproject.task.algorithm.CostAlgorithmImpl;
import net.sourceforge.ganttproject.task.dependency.*;
import net.sourceforge.ganttproject.task.hierarchy.TaskHierarchyItem;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.jetbrains.annotations.NotNull;

import java.awt.*;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;

/**
 * @author bard
 */
public class TaskImpl implements Task {
  private final String myUid;
  private final int myID;

  final TaskManagerImpl myManager;

  private String myName;

  private String myWebLink = "";

  private boolean isMilestone;

  boolean isProjectTask;

  private Priority myPriority;

  GanttCalendar myStart;

  /**
   * Cached end date, or null if it needs to be calculated from the start date and duration.
   * Writes are guarded by myDatesLock.
   */
  volatile GanttCalendar myEnd;

  GanttCalendar myThird;

  private int myThirdDateConstraint;

  int myCompletionPercentage;

  TimeDuration myLength;

  // The list is never modified after the assignment, so it is safe to read it from any thread.
  private volatile List<TaskActivity> myActivities = Collections.emptyList();

  private boolean bExpand;

  // private final TaskDependencyCollection myDependencies = new
  // TaskDependencyCollectionImpl();
  private final ResourceAssignmentCollectionImpl myAssignments;

  private final TaskDependencySlice myDependencySlice;

  private final TaskDependencySlice myDependencySliceAsDependant;

  private final TaskDependencySlice myDependencySliceAsDependee;

  private boolean myEventsEnabled;

  final TaskHierarchyItem myTaskHierarchyItem;

  private ShapePaint myShape;

  private Color myColor;

  private String myNotes;

  volatile MutatorBase myMutator;

  /**
   * Guards changes of the task dates: a mutator holds it while it is writing the new dates into this task, and getEnd()
   * holds it while it is calculating the end date. The code running under this lock must not call listeners or
   * access other tasks, otherwise two threads which commit different tasks may deadlock.
   */
  final ReentrantLock myDatesLock = new ReentrantLock();

  private final CustomColumnsValues customValues;

  private boolean critical;

  private List<TaskActivity> myMilestoneActivity;

  private final CostImpl myCost = new CostImpl();

  private TimeDuration myEffort;

  private boolean isEffortDriven;

  private boolean isUnplugged = false;

  public final static int NONE = 0;

  public final static int EARLIESTBEGIN = 1;

  public static final GPCalendarCalc RESTLESS_CALENDAR = new AlwaysWorkingTimeCalendarImpl();

  private static final TimeDuration EMPTY_DURATION = new TimeDurationImpl(GPTimeUnitStack.DAY, 0);
  private boolean isDeleted;

  protected TaskImpl(@NotNull TaskManagerImpl taskManager, int taskID, @NotNull String taskUid) {
    myManager = taskManager;
    myID = taskID;
    myUid = taskUid;

    myAssignments = new ResourceAssignmentCollectionImpl(this, () -> myManager.getConfig().getResourceManager());
    myDependencySlice = new TaskDependencySliceImpl(this, myManager.getDependencyCollection(), TaskDependencySlice.COMPLETE_SLICE_FXN);
    myDependencySliceAsDependant = new TaskDependencySliceAsDependant(this, myManager.getDependencyCollection());
    myDependencySliceAsDependee = new TaskDependencySliceAsDependee(this, myManager.getDependencyCollection());
    myPriority = DEFAULT_PRIORITY;
    myTaskHierarchyItem = myManager.getHierarchyManager().createItem(this);
    myNotes = "";
    bExpand = true;
    myColor = null;

    customValues = new CustomColumnsValues(myManager.getCustomPropertyManager(), event -> {
      myManager.fireTaskPropertiesChanged(this);
      return Unit.INSTANCE;
    });
  }

  protected TaskImpl(@NotNull TaskManagerImpl manager, @NotNull TaskImpl copy, boolean isUnplugged, int taskId, @NotNull String taskUid) {
    this.isUnplugged = isUnplugged;
    myManager = manager;
    // Use a new (unique) ID for the cloned task
    myID = taskId;
    myUid = taskUid;

    if (!isUnplugged) {
      myTaskHierarchyItem = myManager.getHierarchyManager().createItem(this);
    } else {
      myTaskHierarchyItem = copy.myTaskHierarchyItem;
    }
    myAssignments = new ResourceAssignmentCollectionImpl(this, () -> myManager.getConfig().getResourceManager());
    myAssignments.importData(copy.getAssignmentCollection());
    myName = copy.myName;
    myWebLink = copy.myWebLink;
    isMilestone = copy.isMilestone;
    isProjectTask = copy.isProjectTask;
    myPriority = copy.myPriority;
    myStart = copy.myStart;
    myEnd = copy.myEnd;
    myThird = copy.myThird;
    myThirdDateConstraint = copy.myThirdDateConstraint;
    myCompletionPercentage = copy.myCompletionPercentage;
    myLength = copy.myLength;
    myShape = copy.myShape;
    myColor = copy.myColor;
    myNotes = copy.myNotes;
    bExpand = copy.bExpand;
    myCost.setValue(copy.myCost);
    myEffort = copy.myEffort;
    isEffortDriven = copy.isEffortDriven;

    myDependencySlice = new TaskDependencySliceImpl(this, myManager.getDependencyCollection(), TaskDependencySlice.COMPLETE_SLICE_FXN);
    myDependencySliceAsDependant = new TaskDependencySliceAsDependant(this, myManager.getDependencyCollection());
    myDependencySliceAsDependee = new TaskDependencySliceAsDependee(this, myManager.getDependencyCollection());

    customValues = copy.getCustomValues().copyOf();

    recalculateActivities();
  }

  @Override
  public Task unpluggedClone() {
    return new TaskImpl(TaskImpl.this.myManager, TaskImpl.this, true, TaskImpl.this.myID, TaskImpl.this.myUid) {
      @Override
      public boolean isSupertask() {
        return false;
      }
    };
  }

  @Override
  public int getRowId() {
    return getTaskID();
  }

  @Override
  public TaskMutator createMutator() {
    MutatorBase mutator = getMutator();
    if (mutator != null) {
      return mutator.reentrance();
    }
    mutator = new MutatorImpl(myManager, this, getManager().createTaskUpdateBuilder(this));
    myMutator = mutator;
    return mutator;
  }

  /**
   * Returns the current mutator or null if there is none. If another thread is writing the mutator changes into this
   * task, waits until it completes. The mutator may be committed and cleared by another thread at any moment, so callers
   * must call this method once and keep the result in a local variable.
   */
  private MutatorBase getMutator() {
    if (myMutator != null && myDatesLock.isLocked() && !myDatesLock.isHeldByCurrentThread()) {
      myDatesLock.lock();
      myDatesLock.unlock();
    }
    return myMutator;
  }

  /** Returns the current mutator if its uncommitted values shall be visible to the readers, otherwise null. */
  private MutatorBase getUncommittedMutator() {
    MutatorBase mutator = getMutator();
    return mutator != null && mutator.getMyIsolationLevel() == TaskMutator.READ_UNCOMMITED ? mutator : null;
  }

  @Override
  public ShiftMutator createShiftMutator() {
    return new ShiftMutatorImpl(this);
  }

  @Override
  public TaskMutator createMutatorFixingDuration() {
    MutatorBase mutator = getMutator();
    if (mutator != null) {
      return mutator.reentrance();
    }
    mutator = TaskImplKt.createMutatorFixingDuration(myManager, this, getManager().createTaskUpdateBuilder(this));
    myMutator = mutator;
    return mutator;
  }
  // main properties
  @Override
  public int getTaskID() {
    return myID;
  }

  @Override
  public String getUid() {
    return myUid;
  }

  @Override
  public String getName() {
    return myName;
  }

  public String getWebLink() {
    return myWebLink;
  }

  @Override
  public List<Document> getAttachments() {
    if (getWebLink() != null && !"".equals(getWebLink())) {
      return Collections.singletonList(new AbstractURLDocument() {
        @Override
        public boolean canRead() {
          return true;
        }

        @Override
        public IStatus canWrite() {
          return Status.CANCEL_STATUS;
        }

        @Override
        public String getFileName() {
          return null;
        }

        @Override
        public InputStream getInputStream() {
          return null;
        }

        @Override
        public OutputStream getOutputStream() {
          return null;
        }

        @Override
        public String getPath() {
          return null;
        }

        @Override
        public URI getURI() {
          try {
            return new URI(new URL(getWebLink()).toString());
          } catch (URISyntaxException e) {
            // Do nothing
          } catch (MalformedURLException e) {
            File f = new File(getWebLink());
            if (f.exists()) {
              return f.toURI();
            }
          }
          try {
            URL context = myManager.getProjectDocument();
            if (context == null) {
              return null;
            }
            URL relative = new URL(context, getWebLink());
            return new URI(URLEncoder.encode(relative.toString(), StandardCharsets.UTF_8));
          } catch (URISyntaxException | MalformedURLException e) {
            // Do nothing
          }
          return null;
        }

        @Override
        public boolean isLocal() {
          return false;
        }

        @Override
        public boolean isValidForMRU() {
          return false;
        }

        @Override
        public void write() {
        }
      });
    }
    return Collections.emptyList();
  }

  @Override
  public boolean isMilestone() {
    return isMilestone && Boolean.TRUE == myManager.isZeroMilestones();
  }

  public boolean isLegacyMilestone() {
    return isMilestone;
  }
  @Override
  public Priority getPriority() {
    return myPriority;
  }

  @Override
  public GanttCalendar getStart() {
    MutatorBase mutator = getUncommittedMutator();
    return mutator != null ? mutator.getStart() : myStart;
  }

  @Override
  public GanttCalendar getEnd() {
    MutatorBase mutator = getUncommittedMutator();
    GanttCalendar result = mutator != null ? mutator.getEnd() : null;
    if (result == null) {
      result = myEnd;
    }
    if (result == null) {
      // The lock guarantees that the start and duration do not change while we are calculating the end date, and that
      // we do not overwrite the result of a concurrent change with a stale value.
      myDatesLock.lock();
      try {
        result = myEnd;
        if (result == null) {
          result = calculateEnd();
          myEnd = result;
        }
      } finally {
        myDatesLock.unlock();
      }
    }
    return result;
  }

  @Override
  public GanttCalendar getDisplayEnd() {
    GanttCalendar modelEnd = getEnd();
    if (modelEnd.equals(getStart())) {
      boolean allMilestones = true;
      Task[] deepNestedTasks = getManager().getTaskHierarchy().getDeepNestedTasks(this);
      for (Task t : deepNestedTasks) {
        if (!t.isSupertask() && !t.isMilestone()) {
          allMilestones = false;
          break;
        }
      }
      if (!allMilestones) {
        GPLogger.getLogger(Task.class).warning(String.format(
            "This is probably a bug. Task #%d (%s) has end date=%s equal to start date." +
            "It could be possible if all child tasks were milestones, however they are not. Child tasks: %s",
            getTaskID(), getName(), modelEnd, Arrays.asList(deepNestedTasks)));
      }
      return modelEnd;
    }
    return isMilestone ? modelEnd : modelEnd.getDisplayValue();
  }

  GanttCalendar calculateEnd() {
    GanttCalendar result = getStart().clone();
    Date newEnd = shiftDate(result.getTime(), getDuration());
    result.setTime(newEnd);
    return result;
  }

  @Override
  public GanttCalendar getThird() {
    MutatorBase mutator = getUncommittedMutator();
    return mutator != null ? mutator.getThird() : myThird;
  }

  @Override
  public int getThirdDateConstraint() {
    return myThirdDateConstraint;
  }

  @Override
  public List<TaskActivity> getActivities() {
    if (isMilestone) {
      return myMilestoneActivity;
    }
    MutatorBase mutator = getMutator();
    List<TaskActivity> activities = mutator == null ? null : mutator.getActivities();
    if (activities == null) {
      activities = myActivities;
    }
    return ImmutableList.copyOf(activities);
  }

  @Override
  public TimeDuration getDuration() {
    if (isMilestone()) {
      return EMPTY_DURATION;
    }
    MutatorBase mutator = getUncommittedMutator();
    return mutator != null ? mutator.getDuration() : myLength;
  }

  @Override
  public int getCompletionPercentage() {
    MutatorBase mutator = getUncommittedMutator();
    return mutator != null ? mutator.getCompletionPercentage() : myCompletionPercentage;
  }

  @Override
  public boolean getExpand() {
    return bExpand;
  }

  @Override
  public ShapePaint getShape() {
    return myShape;
  }

  @Override
  public Color getColor() {
    Color result = myColor;
    if (result == null) {
      if (isMilestone() || myManager.getTaskHierarchy().hasNestedTasks(this)) {
        result = Color.BLACK;
      } else {
        result = myManager.getConfig().getDefaultColor();
      }
    }
    return result;
  }

  @Override
  public String getNotes() {
    return myNotes;
  }

  @Override
  public ResourceAssignment[] getAssignments() {
    return myAssignments.getAssignments();
  }

  @Override
  public ResourceAssignmentCollection getAssignmentCollection() {
    return myAssignments;
  }

  @Override
  public Task getSupertask() {
    TaskHierarchyItem container = myTaskHierarchyItem.getContainerItem();
    return container == null ? null : container.getTask();
  }

  @Override
  public Task[] getNestedTasks() {
    TaskHierarchyItem[] nestedItems = myTaskHierarchyItem.getNestedItems();
    Task[] result = new Task[nestedItems.length];
    for (int i = 0; i < nestedItems.length; i++) {
      result[i] = nestedItems[i].getTask();
    }
    return result;
  }

  @Override
  public void move(Task targetSupertask) {
    move(targetSupertask, -1);
  }

  @Override
  public void move(Task targetSupertask, int position) {
    TaskImpl supertaskImpl = (TaskImpl) targetSupertask;
    TaskHierarchyItem targetItem = supertaskImpl.myTaskHierarchyItem;
    myTaskHierarchyItem.delete();
    targetItem.addNestedItem(myTaskHierarchyItem, position);
    // The target has a child now, so it is a supertask and takes its duration from its children. It cannot also
    // take one from its effort and assignments: the child wins, the effort driven flag falls. This is the same
    // resolution as in setEffortDriven and setMilestone, on the path where a task becomes a supertask.
    if (supertaskImpl.isEffortDriven) {
      supertaskImpl.setEffortDriven(false);
      myManager.fireTaskPropertiesChanged(supertaskImpl);
    }
    myManager.onTaskMoved(this);
  }

  @Override
  public boolean isDeleted() { return this.isDeleted; }
  @Override
  public void delete() {
    isDeleted = true;
    getDependencies().clear();
    getAssignmentCollection().clear();
    myTaskHierarchyItem.delete();
  }

  @Override
  public TaskDependencySlice getDependencies() {
    return myDependencySlice;
  }

  @Override
  public TaskDependencySlice getDependenciesAsDependant() {
    return myDependencySliceAsDependant;
  }

  @Override
  public TaskDependencySlice getDependenciesAsDependee() {
    return myDependencySliceAsDependee;
  }

  @Override
  public TaskManager getManager() {
    return myManager;
  }



  @Override
  public void setName(String name) {
    myName = (name == null ? null : name.trim());
  }

  @Override
  public void setWebLink(String webLink) {
    myWebLink = webLink;
  }

  @Override
  public void setMilestone(boolean milestone) {
    isMilestone = milestone;
    if (milestone) {
      setEnd(null);
      // A milestone has no duration of its own, so it cannot also take one from its effort and assignments.
      // The milestone wins, as it does in setEffortDriven; the effort driven flag falls with it.
      isEffortDriven = false;
    }
  }

  @Override
  public void setPriority(Priority priority) {
    myPriority = priority;
  }

  @Override
  public void setStart(GanttCalendar start) {
    Date closestWorkingStart = myManager.findClosestWorkingTime(start.getTime());
    start.setTime(closestWorkingStart);
    myDatesLock.lock();
    try {
      myStart = start;
      recalculateActivities();
    } finally {
      myDatesLock.unlock();
    }
  }

  @Override
  public boolean isSupertask() {
    //return myManager.getTaskHierarchy().hasNestedTasks(this);
    return myTaskHierarchyItem.hasNested();
  }

  /**
   * Whether a duration set by a caller has to be ignored instead of stored. An effort driven task takes its
   * duration from its effort and assignments, so a duration asked for by a caller would be silently replaced at
   * commit time; ignoring it here keeps the duration unchanged, as a milestone and a supertask keep theirs.
   * The derived duration comes in through {@link #updateEffortDrivenDuration()}, not through this check.
   */
  boolean rejectsDurationChange() {
    return isEffortDriven && !isMilestone && !isSupertask();
  }

  @Override
  public void setEnd(GanttCalendar end) {
    myDatesLock.lock();
    try {
      myEnd = end;
      recalculateActivities();
    } finally {
      myDatesLock.unlock();
    }
  }

  @Override
  public void setThirdDate(GanttCalendar third) {
    if (third == null) {
      myThird = null;
      myThirdDateConstraint = 0;
    } else {
      Date closestWorkingStart = myManager.findClosestWorkingTime(third.getTime());
      third.setTime(closestWorkingStart);
      myThird = third;
      myThirdDateConstraint = 1;
    }
  }

  @Override
  public void setThirdDateConstraint(int thirdDateConstraint) {
    myThirdDateConstraint = thirdDateConstraint;
  }
  @Override
  public void setDuration(TimeDuration length) {
    assert length.getLength() >= 0 : "An attempt to set length=" + length + " to task=" + this;

    myDatesLock.lock();
    try {
      myLength = length;
      myEnd = null;
      recalculateActivities();
    } finally {
      myDatesLock.unlock();
    }
  }

  Date shiftDate(Date input, TimeDuration duration) {
    return myManager.getConfig().getCalendar().shiftDate(input, duration);
  }

  private void recalculateActivities() {
    if (myLength == null || myManager == null) {
      return;
    }
    if (isMilestone) {
      myMilestoneActivity = ImmutableList.of(new MilestoneTaskFakeActivity(this));
      return;
    }

    final Date startDate = myStart.getTime();
    final Date endDate = getEnd().getTime();

    if (startDate.equals(endDate)) {
      myActivities = ImmutableList.of(new MilestoneTaskFakeActivity(this));
      return;
    }

    final List<TaskActivity> activities = new ArrayList<>();
    recalculateActivities(myManager.getConfig().getCalendar(), this, activities, startDate, endDate);
    myActivities = activities;
    float length = 0;
    for (TaskActivity activity : activities) {
      if (activity.getIntensity() > 0) {
        length += activity.getDuration().getLength(getDuration().getTimeUnit());
      }
    }
    myLength = getManager().createLength(myLength.getTimeUnit(), length);
  }

  static void recalculateActivities(GPCalendarCalc calendar, Task task, List<TaskActivity> output, Date startDate,
      Date endDate) {
    TaskActivitiesAlgorithm alg = new TaskActivitiesAlgorithm(calendar);
    alg.recalculateActivities(task, output, startDate, endDate);
  }

  @Override
  public void setCompletionPercentage(int percentage) {
    if (percentage != myCompletionPercentage) {
      myCompletionPercentage = percentage;
    }
  }

  @Override
  public void setShape(ShapePaint shape) {
    myShape = shape;
  }

  @Override
  public void setColor(Color color) {
    myColor = color;
  }

  @Override
  public void setNotes(String notes) {
    myNotes = notes;
  }

  @Override
  public void setExpand(boolean expand) {
    bExpand = expand;
  }

  protected void enableEvents(boolean enabled) {
    myEventsEnabled = enabled;
  }

  protected boolean areEventsEnabled() {
    return myEventsEnabled && myManager.areEventsEnabled();
  }

  /**
   * Determines whether a special shape is defined for this task.
   *
   * @return true, if this task has its own shape defined.
   */
  public boolean shapeDefined() {
    return (myShape != null);
  }

  /**
   * Determines whether a special color is defined for this task.
   *
   * @return true, if this task has its own color defined.
   */
  public boolean colorDefined() {
    return (myColor != null);
  }

  @Override
  public String toString() {
    return getName();
  }

  public boolean isUnplugged() {
    return this.isUnplugged;
  }

  /** @return The CustomColumnValues. */
  @Override
  public CustomColumnsValues getCustomValues() {
    return customValues;
  }

  @Override
  public void setCritical(boolean critical) {
    this.critical = critical;
  }

  @Override
  public boolean isCritical() {
    return this.critical;
  }

  @Override
  public boolean isProjectTask() {
    return isProjectTask;
  }

  @Override
  public void setProjectTask(boolean projectTask) {
    isProjectTask = projectTask;
  }

  private class CostImpl implements Cost {
    private BigDecimal myValue = BigDecimal.ZERO;
    private boolean isCalculated = true;

    @Override
    public BigDecimal getValue() {
      return (isCalculated) ? getCalculatedValue() : getManualValue();
    }

    @Override
    public BigDecimal getManualValue() {
      return myValue;
    }

    @Override
    public BigDecimal getCalculatedValue() {
      return new CostAlgorithmImpl().getCalculatedCost(TaskImpl.this);
    }

//    public void setValue(BigDecimal value) {
//      myValue = value;
//    }

    public void setValue(Cost copy) {
      myValue = copy.getValue();
      isCalculated = copy.isCalculated();
    }

    @Override
    public boolean isCalculated() {
      return isCalculated;
    }

  }

  @Override
  public Cost getCost() {
    return myCost;
  }

  @Override
  public void setCost(Cost cost) {
    myCost.setValue(cost);
  }

  @Override
  public TimeDuration getEffort() {
    return myEffort;
  }

  @Override
  public void setEffort(TimeDuration effort) {
    myEffort = effort;
  }

  @Override
  public boolean isEffortDriven() {
    return isEffortDriven;
  }

  @Override
  public void setEffortDriven(boolean effortDriven) {
    // Effort driven means the duration follows from effort and assignments. A milestone has no duration and a
    // supertask takes it from its children, so the two cannot both hold. The conflict is resolved here rather
    // than refused: whoever is a milestone or has a child keeps that, and does not become effort driven.
    isEffortDriven = effortDriven && !isMilestone && !isSupertask();
  }

  /**
   * The task itself carries no derivation of its own: the duration follows from effort and assignments when a
   * mutator is committed, and a caller who asks the task directly has asked the wrong object. This is the
   * implementation the interface demands because {@link Task} extends {@link MutableTask}.
   */
  @Override
  public void updateEffortDrivenDuration() {
    throw new UnsupportedOperationException("Ask a mutator of task " + getTaskID() + " to update its duration");
  }

  @Override
  public void setCustomProperties(CustomPropertyHolder customProperties) throws CustomColumnsException {
    customValues.importFrom(customProperties);
  }
}
