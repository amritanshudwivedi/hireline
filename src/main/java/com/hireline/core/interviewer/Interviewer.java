package com.hireline.core.interviewer;

/**
 * A person who can run a human interview round. Shared by every goal.
 *
 * @param skills      what they are good at interviewing for, in plain words (the suggestion matches on it)
 * @param active      inactive interviewers are kept for the history but not offered for new rounds
 * @param accessToken the private link to their own page (no login): whoever has it can send feedback as them
 */
public record Interviewer(long id, String name, String role, String skills, boolean active, String email,
                         String department, String team, String accessToken) {

    public Interviewer(long id, String name, String role, String skills, boolean active) {
        this(id, name, role, skills, active, null, null, null, null);
    }
}
