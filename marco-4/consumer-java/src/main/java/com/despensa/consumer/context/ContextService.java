package com.despensa.consumer.context;

import com.despensa.consumer.forecast.ForecastService;
import com.despensa.consumer.forecast.ShoppingList;
import com.despensa.consumer.forecast.ShoppingListBuilder;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Keeps the current context of each user, fed by the location samples of the phone (the phone is the
 * context producer). A context is valid only for {@code validitySeconds} after its sample: with no new
 * sample it falls back to DESCONHECIDO, so an old "no mercado" never triggers a notification.
 * Samples are ordered by the time of the reading, not by arrival: one older than the newest accepted
 * sample is ignored ({@code OUT_OF_ORDER}), so a delayed "em casa" never overrides the current "no mercado".
 */
@Service
public class ContextService {

    private static final Duration MAX_CLOCK_SKEW = Duration.ofSeconds(60);

    private record State(UserContext context, Instant sampledAt, Instant validUntil) {
    }

    private final ContextProperties properties;
    private final ContextRule rule;
    private final ContextRepository repository;
    private final ForecastService forecasts;
    private final Clock clock;
    private final Map<String, State> byUser = new HashMap<>();

    public ContextService(ContextProperties properties, ContextRepository repository, ForecastService forecasts,
                          Clock clock) {
        this.properties = properties;
        this.rule = new ContextRule(properties);
        this.repository = repository;
        this.forecasts = forecasts;
        this.clock = clock;
    }

    /** @throws IllegalArgumentException if the sample is dated in the future */
    public synchronized ContextResult submit(String username, LocationSample sample) {
        Instant now = clock.instant();
        if (sample.sampledAt().isAfter(now.plus(MAX_CLOCK_SKEW))) {
            throw new IllegalArgumentException("sampledAt is in the future");
        }

        UserContext previous = current(username);
        State last = byUser.get(username);
        ContextDecision decision = rule.decide(sample, previous, now);
        if (decision.accepted() && last != null && sample.sampledAt().isBefore(last.sampledAt())) {
            decision = ContextDecision.ignored(previous, "OUT_OF_ORDER");
        }
        boolean changed = decision.accepted() && decision.context() != previous;
        if (decision.accepted()) {
            byUser.put(username, new State(decision.context(), sample.sampledAt(),
                    sample.sampledAt().plusSeconds(properties.validitySeconds())));
        }
        try {
            repository.save(username, sample, decision.context(), changed, decision.ignoredReason());
        } catch (DataAccessException e) {
            // the answer to the phone does not depend on the audit trail
            System.err.println("[ERROR] Could not save the context event: " + e.getMessage());
        }

        State state = byUser.get(username);
        return ContextResult.of(current(username), changed, decision.ignoredReason(),
                state == null ? null : state.validUntil(), shoppingList(username));
    }

    /** The current context, or DESCONHECIDO if none was received or the last one expired. */
    public synchronized UserContext current(String username) {
        State state = byUser.get(username);
        if (state == null || !clock.instant().isBefore(state.validUntil())) return UserContext.DESCONHECIDO;
        return state.context();
    }

    public synchronized ShoppingList shoppingList(String username) {
        return ShoppingListBuilder.build(current(username), forecasts.all(), clock.instant());
    }
}
