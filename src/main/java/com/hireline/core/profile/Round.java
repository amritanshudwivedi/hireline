package com.hireline.core.profile;

/**
 * One round of a goal's interview plan.
 *
 * @param ownerRole for a human round, the kind of person who should run it (e.g. "Sales manager"); null for AI
 * @param checks    what the round checks, in a sentence. For round 1 code writes it from the interview rubric.
 */
public record Round(String name, RoundOwner owner, String ownerRole, String checks) {

    public Round {
        name = tidy(name);
        ownerRole = owner == RoundOwner.AI ? null : tidy(ownerRole);
        checks = tidy(checks);
    }

    private static String tidy(String text) {
        return text == null ? "" : text.strip();
    }
}
