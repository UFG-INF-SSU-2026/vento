package com.despensa.consumer.web;

import com.despensa.consumer.context.ContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Routes under {@code /api/admin} are for the ADMIN role only (see SecurityConfig). The app never uses them. */
@RestController
public class AdminController {

    private static final int MAX_LIMIT = 500;

    private final ContextRepository repository;

    public AdminController(ContextRepository repository) {
        this.repository = repository;
    }

    /** Location trail of all users (rounded coordinates), newest first. Personal data: admin only. */
    @GetMapping("/api/admin/context/history")
    public List<ContextRepository.Stored> contextHistory(@RequestParam(defaultValue = "50") int limit) {
        return repository.history(Math.max(1, Math.min(limit, MAX_LIMIT)));
    }
}
