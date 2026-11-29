package com.despensa.consumer.context;

/**
 * Outcome of the rule for one sample. When {@code ignoredReason} is set the sample did not count and
 * {@code context} is the unchanged previous context.
 */
public record ContextDecision(UserContext context, String ignoredReason) {

    public boolean accepted() {
        return ignoredReason == null;
    }

    static ContextDecision accepted(UserContext context) {
        return new ContextDecision(context, null);
    }

    static ContextDecision ignored(UserContext previous, String reason) {
        return new ContextDecision(previous, reason);
    }
}
