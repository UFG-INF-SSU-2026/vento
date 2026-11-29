package com.despensa.consumer.web;

import com.despensa.consumer.context.ContextResult;
import com.despensa.consumer.context.ContextService;
import com.despensa.consumer.context.LocationSample;
import com.despensa.consumer.context.UserContext;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.Instant;
import java.util.Map;

/** Context producer endpoint: the phone sends its location, the backend answers with the decided context. */
@RestController
public class ContextController {

    /** Body of {@code POST /api/context}. All fields are required. */
    public record ContextRequest(Double lat, Double lon, Double accuracy, Instant timestamp) {
    }

    private final ContextService service;

    public ContextController(ContextService service) {
        this.service = service;
    }

    @PostMapping("/api/context")
    public ContextResult submit(@RequestBody ContextRequest request, Principal principal) {
        if (request.lat() == null || request.lon() == null || request.accuracy() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "lat, lon, accuracy and timestamp are required");
        }
        try {
            return service.submit(principal.getName(),
                    new LocationSample(request.lat(), request.lon(), request.accuracy(), request.timestamp()));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** The caller's own current context (never another user's). */
    @GetMapping("/api/context")
    public Map<String, UserContext> current(Principal principal) {
        return Map.of("context", service.current(principal.getName()));
    }
}
