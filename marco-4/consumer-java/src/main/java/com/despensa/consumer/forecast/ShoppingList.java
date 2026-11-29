package com.despensa.consumer.forecast;

import com.despensa.consumer.context.UserContext;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * What to buy (docs/contract.md): {@code atMarket} and {@code shoppingList} are the contract fields.
 * The list holds the items in ATENCAO or CRITICO and is filled only when the user is at the market.
 * {@code shouldNotify} (an addition) is true when the list has at least one item with a fresh reading:
 * it is the response to the context change.
 */
public record ShoppingList(UserContext context, boolean atMarket, boolean shouldNotify, Instant generatedAt,
                           List<Item> shoppingList) {

    public record Item(String entityId, String state, Integer currentGrams, Double daysRemaining,
                       LocalDate predictedEndDate, boolean stale) {
    }
}
