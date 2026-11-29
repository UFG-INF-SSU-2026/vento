package com.despensa.consumer.context;

import com.despensa.consumer.forecast.ShoppingList;

import java.time.Instant;
import java.util.List;

/**
 * Answer to a location sample. {@code atMarket} and {@code shoppingList} are the fields of docs/contract.md;
 * the others are additions. {@code ignoredReason} is null when the sample counted, and {@code validUntil}
 * is when the context expires if no new valid sample arrives.
 */
public record ContextResult(boolean atMarket, List<ShoppingList.Item> shoppingList, UserContext context,
                            boolean changed, String ignoredReason, Instant validUntil, boolean shouldNotify) {

    static ContextResult of(UserContext context, boolean changed, String ignoredReason, Instant validUntil,
                            ShoppingList list) {
        return new ContextResult(list.atMarket(), list.shoppingList(), context, changed, ignoredReason,
                validUntil, list.shouldNotify());
    }
}
