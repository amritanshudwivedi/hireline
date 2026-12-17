package com.hireline.adapter.web;

import com.hireline.core.goal.HiringGoal;

/** One line of the goal list. */
record GoalRow(HiringGoal goal, GoalStatus status) {
}
