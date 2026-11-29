package com.despensa.consumer.context;

import java.time.Duration;
import java.time.Instant;

/**
 * Decides the user's context from one location sample. The rule has state (the previous context)
 * and time (validity of the sample):
 * <ul>
 *   <li>a sample older than the validity is ignored (a delayed upload must not move the context back);</li>
 *   <li>a sample less precise than the limit is inconclusive and ignored;</li>
 *   <li>entering a place needs to be inside its radius, leaving it needs to go beyond radius times the
 *       exit margin, so a user standing at the border does not flip the context on every sample.</li>
 * </ul>
 * It is a plain class with no I/O, so it is tested without Spring.
 */
public final class ContextRule {

    private final ContextProperties properties;

    public ContextRule(ContextProperties properties) {
        this.properties = properties;
    }

    public ContextDecision decide(LocationSample sample, UserContext previous, Instant now) {
        if (Duration.between(sample.sampledAt(), now).getSeconds() > properties.validitySeconds()) {
            return ContextDecision.ignored(previous, "STALE_SAMPLE");
        }
        if (sample.accuracyMeters() > properties.maxAccuracyMeters()) {
            return ContextDecision.ignored(previous, "LOW_ACCURACY");
        }
        boolean atMarket = properties.markets().stream()
                .anyMatch(market -> inside(market, sample, previous == UserContext.NO_MERCADO));
        if (atMarket) {
            return ContextDecision.accepted(UserContext.NO_MERCADO);
        }
        if (inside(properties.home(), sample, previous == UserContext.EM_CASA)) {
            return ContextDecision.accepted(UserContext.EM_CASA);
        }
        return ContextDecision.accepted(UserContext.EM_TRANSITO);
    }

    private boolean inside(ContextProperties.Place place, LocationSample sample, boolean alreadyInside) {
        double distance = Geo.distanceMeters(sample.lat(), sample.lon(), place.lat(), place.lon());
        double limit = alreadyInside ? place.radiusMeters() * properties.exitMargin() : place.radiusMeters();
        return distance <= limit;
    }
}
