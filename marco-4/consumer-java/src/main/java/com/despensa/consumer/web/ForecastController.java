package com.despensa.consumer.web;

import com.despensa.consumer.context.ContextService;
import com.despensa.consumer.forecast.Forecast;
import com.despensa.consumer.forecast.ForecastService;
import com.despensa.consumer.forecast.ShoppingList;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.List;

@RestController
public class ForecastController {

    private final ForecastService forecasts;
    private final ContextService context;

    public ForecastController(ForecastService forecasts, ContextService context) {
        this.forecasts = forecasts;
        this.context = context;
    }

    /** Forecast of every cell, computed now from the history. */
    @GetMapping("/api/forecasts")
    public List<Forecast> all() {
        return forecasts.all();
    }

    @GetMapping("/api/cells/{entityId:[\\w-]+}/forecast")
    public Forecast one(@PathVariable String entityId) {
        return forecasts.forCell(entityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown cell"));
    }

    /** Items to buy, with {@code shouldNotify} true when the caller is at the market. */
    @GetMapping("/api/shopping-list")
    public ShoppingList shoppingList(Principal principal) {
        return context.shoppingList(principal.getName());
    }
}
