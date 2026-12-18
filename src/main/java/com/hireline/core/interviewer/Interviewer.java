package com.hireline.core.interviewer;

/**
 * A person who can run a human interview round. Shared by every goal.
 *
 * @param skills what they are good at interviewing for, in plain words (the future panel suggestion matches on it)
 * @param active inactive interviewers are kept for the history but not offered for new rounds
 */
public record Interviewer(long id, String name, String role, String skills, boolean active) {
}
