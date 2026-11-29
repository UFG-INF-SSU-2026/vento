package com.despensa.consumer.web;

import com.despensa.consumer.config.ConfigService;
import com.despensa.consumer.config.DeviceConfig;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.function.Supplier;

/**
 * Remote configuration of the device. The USER (the app) changes the thresholds; the window and the reset are
 * ADMIN operations (the access rule is in SecurityConfig). The answer is {@code 202}: the change is accepted and
 * stays PENDENTE until the device confirms it.
 */
@RestController
public class DeviceConfigController {

    /** Body of the app's request. */
    public record ThresholdsRequest(Integer thresholdWarning, Integer thresholdCritical) {
    }

    /** Body of the admin request: a new {@code windowMs}, or {@code reset: true}. */
    public record AdminRequest(Integer windowMs, Boolean reset) {
    }

    private final ConfigService service;

    public DeviceConfigController(ConfigService service) {
        this.service = service;
    }

    @GetMapping("/api/devices/{id}/config")
    public DeviceConfig get(@PathVariable String id) {
        return run(() -> service.current(id));
    }

    @PostMapping("/api/devices/{id}/config")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public DeviceConfig changeThresholds(@PathVariable String id, @RequestBody ThresholdsRequest body) {
        if (body.thresholdWarning() == null || body.thresholdCritical() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "thresholdWarning and thresholdCritical are required");
        }
        return run(() -> service.changeThresholds(id, body.thresholdWarning(), body.thresholdCritical()));
    }

    @PostMapping("/api/devices/{id}/config/admin")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public DeviceConfig admin(@PathVariable String id, @RequestBody AdminRequest body) {
        boolean reset = Boolean.TRUE.equals(body.reset());
        if (reset == (body.windowMs() != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "send either windowMs or reset: true");
        }
        return run(() -> reset ? service.reset(id) : service.changeWindow(id, body.windowMs()));
    }

    private static DeviceConfig run(Supplier<DeviceConfig> action) {
        try {
            return action.get();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (DataAccessException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "database unavailable");
        }
    }
}
