package com.despensa.consumer.forecast;

import com.despensa.consumer.context.UserContext;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Builds the shopping list from the forecasts and the user's context. Pure logic. */
public final class ShoppingListBuilder {

    private static final Set<String> LISTED_STATES = Set.of("ATENCAO", "CRITICO");

    private ShoppingListBuilder() {
    }

    public static ShoppingList build(UserContext context, List<Forecast> forecasts, Instant now) {
        boolean atMarket = context == UserContext.NO_MERCADO;
        List<ShoppingList.Item> items = !atMarket ? List.of() : forecasts.stream()
                .filter(f -> LISTED_STATES.contains(f.state()))
                .sorted(Comparator.comparing((Forecast f) -> !"CRITICO".equals(f.state()))
                        .thenComparing(Forecast::daysRemaining, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Forecast::entityId))
                .map(f -> new ShoppingList.Item(f.entityId(), f.state(), f.currentGrams(), f.daysRemaining(),
                        f.predictedEndDate(), f.stale()))
                .toList();
        boolean fresh = items.stream().anyMatch(item -> !item.stale());
        return new ShoppingList(context, atMarket, atMarket && fresh, now, items);
    }
}
