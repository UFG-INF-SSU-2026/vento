package com.despensa.consumer.context;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * Places and limits of the context rule (prefix {@code context}, see application.properties).
 * There is one home and any number of markets ({@code context.markets[0].lat}, {@code context.markets[1].lat}, ...);
 * being inside any of them counts as being at the market.
 *
 * @param validitySeconds   how long a location sample stays valid; older samples are ignored
 * @param maxAccuracyMeters samples less precise than this are inconclusive and do not change the context
 * @param exitMargin        hysteresis: a user already inside a place only leaves it beyond radius times this factor
 */
@ConfigurationProperties(prefix = "context")
public record ContextProperties(Place home, List<Place> markets,
                                @DefaultValue("300") long validitySeconds,
                                @DefaultValue("150") double maxAccuracyMeters,
                                @DefaultValue("1.2") double exitMargin) {

    public ContextProperties {
        markets = markets == null ? List.of() : List.copyOf(markets);
    }

    public record Place(double lat, double lon, @DefaultValue("150") double radiusMeters) {
    }
}
