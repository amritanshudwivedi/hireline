package com.hireline.adapter.web;

import com.hireline.core.goal.HiringGoal;

/** One line of the goal list: the goal, how many are hired so far, and where its role profile stands. */
record GoalRow(HiringGoal goal, int hired, GoalStatus status) {
}
