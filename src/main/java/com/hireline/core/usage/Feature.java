package com.hireline.core.usage;

/** What an AI call was for, read from its prompt's name: the rows of the AI usage page. */
public enum Feature {
    SCREENING("Resume screening"),
    INTAKE_AND_PROFILE("Intake and role profile"),
    AI_INTERVIEW("AI interview"),
    PIPELINE_AGENT("Pipeline agent"),
    HIRING_MANAGER("Hiring manager chat"),
    CANDIDATE_QA("Candidate Q&A"),
    ROUND_SUMMARY("Interviewer transcript summary"),
    REJECTION_FEEDBACK("Rejection feedback"),
    DEMO_SIMULATOR("Demo candidate simulator"),
    OTHER("Other");

    private final String label;

    Feature(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** The prompt files under resources/prompts, by name; a new prompt shows as Other until added here. */
    public static Feature of(String promptName) {
        return switch (promptName) {
            case "extract-resume-facts" -> SCREENING;
            case "intake-turn", "intake-questions", "draft-role-profile" -> INTAKE_AND_PROFILE;
            case "interview-turn", "score-interview" -> AI_INTERVIEW;
            case "pipeline-agent" -> PIPELINE_AGENT;
            case "manager-chat" -> HIRING_MANAGER;
            case "answer-candidate-question" -> CANDIDATE_QA;
            case "summarize-round" -> ROUND_SUMMARY;
            case "draft-rejection-feedback" -> REJECTION_FEEDBACK;
            case "simulate-candidate" -> DEMO_SIMULATOR;
            default -> OTHER;
        };
    }
}
