/*
GanttProject is an opensource project management tool.
Copyright (C) 2009 Dmitry Barashev

This program is free software; you can redistribute it and/or
modify it under the terms of the GNU General Public License
as published by the Free Software Foundation; either version 2
of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program; if not, write to the Free Software
Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
*/
package net.sourceforge.ganttproject.test.task;

import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import biz.ganttproject.core.calendar.GPCalendar;
import biz.ganttproject.core.calendar.WeekendCalendarImpl;
import net.sourceforge.ganttproject.TestSetupHelper;
import net.sourceforge.ganttproject.task.event.TaskListenerAdapter;
import net.sourceforge.ganttproject.task.event.TaskPropertyEvent;

import net.sourceforge.ganttproject.task.Task;
import net.sourceforge.ganttproject.task.TaskManager;
import net.sourceforge.ganttproject.task.TaskMutator;
import net.sourceforge.ganttproject.task.dependency.TaskDependency;
import net.sourceforge.ganttproject.task.dependency.TaskDependencyConstraint;
import net.sourceforge.ganttproject.task.dependency.constraint.FinishFinishConstraintImpl;
import net.sourceforge.ganttproject.task.dependency.constraint.StartStartConstraintImpl;

public class TestCriticalPath extends TaskTestCase {
    public void testSinglePathIsCritical() throws Exception {
        TaskManager mgr = getTaskManager();
        Task t1 = createTask();
        Task t2 = createTask();
        Task t3 = createTask();
        createDependency(t3, t2);
        createDependency(t2, t1);
        Set<Task> criticalTasks = new HashSet<Task>(Arrays.asList(
                mgr.getAlgorithmCollection().getCriticalPathAlgorithm().getCriticalTasks()));
        assertTrue(criticalTasks.contains(t1));
        assertTrue(criticalTasks.contains(t2));
        assertTrue(criticalTasks.contains(t3));
    }

    public void testLongerPathIsCritical() throws Exception {
        TaskManager mgr = getTaskManager();
        Task t1 = createTask();
        Task t2 = createTask();
        Task t3 = createTask();
        Task t4 = createTask();
        Task t5 = createTask();
        createDependency(t4, t3);
        createDependency(t3, t2);
        createDependency(t2, t1);
        createDependency(t4, t5);
        createDependency(t5, t1);
        Set<Task> criticalTasks = new HashSet<Task>(Arrays.asList(
                mgr.getAlgorithmCollection().getCriticalPathAlgorithm().getCriticalTasks()));
        assertTrue(criticalTasks.contains(t1));
        assertTrue(criticalTasks.contains(t2));
        assertTrue(criticalTasks.contains(t3));
        assertTrue(criticalTasks.contains(t4));
        assertFalse(criticalTasks.contains(t5));
    }

    public void testEqualPathsAreBothCritical() throws Exception {
        TaskManager mgr = getTaskManager();
        Task t1 = createTask();
        Task t2 = createTask();
        Task t3 = createTask();
        Task t4 = createTask();
        createDependency(t4, t2);
        createDependency(t4, t3);
        createDependency(t2, t1);
        createDependency(t3, t1);

        Set<Task> criticalTasks = new HashSet<Task>(Arrays.asList(
                mgr.getAlgorithmCollection().getCriticalPathAlgorithm().getCriticalTasks()));
        assertTrue(criticalTasks.contains(t1));
        assertTrue(criticalTasks.contains(t2));
        assertTrue(criticalTasks.contains(t3));
        assertTrue(criticalTasks.contains(t4));
    }

    public void testUnlinkedTaskICriticalIfEndsAtTheProjectEnd() throws Exception {
        TaskManager mgr = getTaskManager();
        Task t1 = createTask();
        Task t2 = createTask();
        Task t3 = createTask();
        createDependency(t3, t2);
        createDependency(t2, t1);

        Task u1 = createTask();
        TaskMutator mu1 = u1.createMutatorFixingDuration();
        mu1.setStart(t3.getStart());
        mu1.commit();

        Task u2 = createTask();
        TaskMutator mu2 = u2.createMutatorFixingDuration();
        mu2.setStart(t2.getStart());
        mu2.commit();

        Set<Task> criticalTasks = new HashSet<Task>(Arrays.asList(
                mgr.getAlgorithmCollection().getCriticalPathAlgorithm().getCriticalTasks()));
        assertTrue(criticalTasks.contains(t1));
        assertTrue(criticalTasks.contains(t2));
        assertTrue(criticalTasks.contains(t3));
        assertTrue(criticalTasks.contains(u1));
        assertFalse(criticalTasks.contains(u2));
    }

    public void testCriticalPathInsideCriticalSupertask() throws Exception {
        Task t1 = createTask();
        Task t2 = createTask();
        Task t3 = createTask();
        createDependency(t3, t2);
        createDependency(t2, t1);

        Task n1 = createTask();
        n1.move(t2);
        Task n2 = createTask();
        n2.move(t2);
        createDependency(n2, n1);

        TaskManager mgr = getTaskManager();

        Set<Task> criticalTasks = new HashSet<Task>(Arrays.asList(
                mgr.getAlgorithmCollection().getCriticalPathAlgorithm().getCriticalTasks()));
        assertTrue(criticalTasks.contains(t1));
        assertTrue(criticalTasks.contains(t2));
        assertTrue(criticalTasks.contains(t3));

        assertTrue(criticalTasks.contains(n1));
        assertTrue(criticalTasks.contains(n2));
    }

    public void testLag() throws Exception {
        TaskManager mgr = getTaskManager();
        Task t1 = createTask();
        Task t2 = createTask();
        Task t3 = createTask();
        createDependency(t3, t2);
        TaskDependency dep = createDependency(t2, t1);
        dep.setDifference(2);

        Set<Task> criticalTasks = new HashSet<Task>(Arrays.asList(
                mgr.getAlgorithmCollection().getCriticalPathAlgorithm().getCriticalTasks()));
        assertTrue(criticalTasks.contains(t1));
        assertTrue(criticalTasks.contains(t2));
        assertTrue(criticalTasks.contains(t3));
    }

    public void testTaskBeforeNonCriticalIsNonCritical() throws Exception {
        TaskManager mgr = getTaskManager();
        Task t1 = createTask();
        Task t2 = createTask();
        Task t3 = createTask();
        Task t4 = createTask();
        Task t5 = createTask();
        Task t6 = createTask();
        createDependency(t2, t1);
        createDependency(t4, t3);
        createDependency(t5, t4);
        createDependency(t6, t5);
        createDependency(t6, t2);

        Set<Task> criticalTasks = new HashSet<Task>(Arrays.asList(
                mgr.getAlgorithmCollection().getCriticalPathAlgorithm().getCriticalTasks()));
        assertTrue(criticalTasks.contains(t3));
        assertTrue(criticalTasks.contains(t4));
        assertTrue(criticalTasks.contains(t5));
        assertTrue(criticalTasks.contains(t6));
        assertFalse(criticalTasks.contains(t1));
        assertFalse(criticalTasks.contains(t2));
    }

    class LaggedDependencyChainCriticalPathTester {
        private final Task t1;
        private final Task t2;
        private final Task t3;
        private final HashSet<Task> criticalTasks;

        public LaggedDependencyChainCriticalPathTester(TaskDependencyConstraint constraint) throws Exception {
            TaskManager mgr = getTaskManager();
            t1 = createTask();
            t2 = createTask();
            t3 = createTask();
            TaskDependency dep_3_2 = createDependency(t3, t2);
            dep_3_2.setConstraint((TaskDependencyConstraint) constraint.clone());

            TaskDependency dep_2_1 = createDependency(t2, t1);
            dep_2_1.setConstraint((TaskDependencyConstraint) constraint.clone());
            dep_2_1.setDifference(2);

            mgr.getAlgorithmCollection().getRecalculateTaskScheduleAlgorithm().run();
            criticalTasks = new HashSet<Task>(Arrays.asList(
                    mgr.getAlgorithmCollection().getCriticalPathAlgorithm().getCriticalTasks()));
        }

        public void runDefaultAsserts() {
            assertTrue(criticalTasks.contains(t1));
            assertTrue(criticalTasks.contains(t2));
            assertTrue(criticalTasks.contains(t3));
        }
    }

    public void testFinishFinishConstraint() throws Exception {
        LaggedDependencyChainCriticalPathTester tester =
            new LaggedDependencyChainCriticalPathTester(new FinishFinishConstraintImpl());
        tester.runDefaultAsserts();
    }

    public void testStartStartConstraint() throws Exception {
        LaggedDependencyChainCriticalPathTester tester =
            new LaggedDependencyChainCriticalPathTester(new StartStartConstraintImpl());
        tester.runDefaultAsserts();
    }

    public void testStartFinishConstraint() throws Exception {
        LaggedDependencyChainCriticalPathTester tester =
            new LaggedDependencyChainCriticalPathTester(new StartStartConstraintImpl());
        assertTrue(tester.criticalTasks.contains(tester.t1));
        assertTrue(tester.criticalTasks.contains(tester.t2));
    }

    public void testTotalFloatOfShorterPath() throws Exception {
        Task t1 = createTask();
        Task t2 = createTask();
        Task t3 = createTask();
        Task t4 = createTask();
        Task t5 = createTask();
        createDependency(t4, t3);
        createDependency(t3, t2);
        createDependency(t2, t1);
        createDependency(t4, t5);
        createDependency(t5, t1);
        Map<Task, Integer> totalFloat = getTaskManager().getAlgorithmCollection().getCriticalPathAlgorithm().calculate().totalFloat();
        assertEquals(Integer.valueOf(0), totalFloat.get(t1));
        assertEquals(Integer.valueOf(0), totalFloat.get(t2));
        assertEquals(Integer.valueOf(0), totalFloat.get(t3));
        assertEquals(Integer.valueOf(0), totalFloat.get(t4));
        // t5 is one day shorter than the t2-t3 chain it runs alongside
        assertEquals(Integer.valueOf(1), totalFloat.get(t5));
    }

    public void testTotalFloatCountsWorkingDaysOnly() throws Exception {
        WeekendCalendarImpl calendar = new WeekendCalendarImpl();
        calendar.setWeekDayType(Calendar.SATURDAY, GPCalendar.DayType.WEEKEND);
        calendar.setWeekDayType(Calendar.SUNDAY, GPCalendar.DayType.WEEKEND);
        setTaskManager(TestSetupHelper.newTaskManagerBuilder().withCalendar(calendar).build());

        // Both start on Friday. The long task runs Fri, Mon, Tue, so the short one can slip
        // to Tuesday: 2 working days, although 4 calendar days.
        Task shortTask = createTask(TestSetupHelper.newFriday(), 1);
        Task longTask = createTask(TestSetupHelper.newFriday(), 3);
        Map<Task, Integer> totalFloat = getTaskManager().getAlgorithmCollection().getCriticalPathAlgorithm().calculate().totalFloat();
        assertEquals(Integer.valueOf(0), totalFloat.get(longTask));
        assertEquals(Integer.valueOf(2), totalFloat.get(shortTask));
    }

    public void testTotalFloatIsSetOnTasksOnlyWhenCriticalPathIsOn() throws Exception {
        TaskManager mgr = getTaskManager();
        Task t1 = createTask();
        Task t2 = createTask();
        Task t3 = createTask();
        createDependency(t2, t1);
        createDependency(t3, t1);
        t2.setDuration(mgr.createLength(3));

        mgr.getAlgorithmCollection().getCriticalPathAlgorithm().setEnabled(true);
        mgr.processCriticalPath(mgr.getRootTask());
        assertEquals(Integer.valueOf(0), t2.getTotalFloat());
        assertEquals(Integer.valueOf(2), t3.getTotalFloat());

        mgr.getAlgorithmCollection().getCriticalPathAlgorithm().setEnabled(false);
        mgr.processCriticalPath(mgr.getRootTask());
        assertNull(t2.getTotalFloat());
        assertNull(t3.getTotalFloat());
    }

    public void testRecalculationWithoutChangesFiresNoPropertyEvents() throws Exception {
        TaskManager mgr = getTaskManager();
        Task t1 = createTask();
        Task t2 = createTask();
        createDependency(t2, t1);
        mgr.getAlgorithmCollection().getCriticalPathAlgorithm().setEnabled(true);
        mgr.processCriticalPath(mgr.getRootTask());

        final int[] eventCount = {0};
        mgr.addTaskListener(new TaskListenerAdapter() {
            @Override
            public void taskPropertiesChanged(TaskPropertyEvent e) {
                eventCount[0]++;
            }
        });
        mgr.processCriticalPath(mgr.getRootTask());
        assertEquals(0, eventCount[0]);
    }
}
