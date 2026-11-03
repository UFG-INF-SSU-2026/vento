package com.despensa.consumer.web;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class SessionController {

    /** Answers 200 when the session is valid (an invalid one never gets here: Spring Security answers 401). */
    @GetMapping("/api/session")
    public Map<String, Boolean> session() {
        return Map.of("ok", true);
    }

    /**
     * Gives the page the CSRF token to send in the header of every POST (login and logout).
     * The token belongs to the session and is renewed when the user logs in.
     */
    @GetMapping("/api/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }
}
