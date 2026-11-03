package com.despensa.consumer.security;

import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Component;

/**
 * Feeds the login throttle with the authentication results that Spring Security publishes.
 */
@Component
public class LoginAttemptListener {

    private final LoginThrottle throttle;

    public LoginAttemptListener(LoginThrottle throttle) {
        this.throttle = throttle;
    }

    @EventListener
    public void onBadCredentials(AuthenticationFailureBadCredentialsEvent event) {
        String address = address(event.getAuthentication());
        throttle.recordFailure(address);
        System.err.println("[WARN] Failed dashboard login from " + address);
    }

    @EventListener
    public void onSuccess(AuthenticationSuccessEvent event) {
        String address = address(event.getAuthentication());
        throttle.recordSuccess(address);
        System.out.println("[INFO] Dashboard login from " + address);
    }

    private static String address(Authentication authentication) {
        return authentication.getDetails() instanceof WebAuthenticationDetails details
                ? details.getRemoteAddress() : "unknown";
    }
}
