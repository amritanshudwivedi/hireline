package com.hireline.core.interview;

import java.util.List;
import java.util.Map;

/**
 * The fixed, versioned interview script and skills (resources/interview/<version>.json).
 *
 * @param scenario      who the AI buyer is (sent to the AI only)
 * @param candidateBrief what the candidate is told before starting
 * @param opening    the buyer's first line, scripted (no AI call)
 * @param stageGoals what the buyer should do in each stage
 * @param fallbacks  scripted buyer line per stage, used when the AI's reply is unusable
 */
public record Rubric(String version, String scenario, String candidateBrief, String opening, List<Skill> skills,
                     Map<InterviewStage, String> stageGoals, Map<InterviewStage, String> fallbacks) {

    public Rubric {
        skills = List.copyOf(skills);
        stageGoals = Map.copyOf(stageGoals);
        fallbacks = Map.copyOf(fallbacks);
    }
}
