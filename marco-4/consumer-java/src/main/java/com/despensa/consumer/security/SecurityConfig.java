package com.despensa.consumer.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.firewall.StrictHttpFirewall;
import org.springframework.security.web.header.writers.CrossOriginResourcePolicyHeaderWriter.CrossOriginResourcePolicy;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.session.HttpSessionEventPublisher;

import java.util.List;
import java.util.Set;

/**
 * Security of the dashboard and API: login with a server-side session, CSRF protection, security
 * headers, a strict firewall, and no data served without authentication.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    public static final String SESSION_COOKIE = "__Host-JSESSIONID";

    public static final String ROLE_USER = "USER";
    public static final String ROLE_ADMIN = "ADMIN";

    private static final String CONTENT_SECURITY_POLICY = "default-src 'none'; script-src 'self'; "
            + "style-src 'self'; connect-src 'self'; img-src 'self'; base-uri 'none'; "
            + "form-action 'self'; frame-ancestors 'none'";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, LoginThrottle loginThrottle) throws Exception {
        http
                .authorizeHttpRequests(requests -> requests
                        // the page and its assets carry no data; the CSRF token is needed to log in
                        .requestMatchers(HttpMethod.GET, "/", "/index.html", "/dashboard.css", "/dashboard.js",
                                "/favicon.ico", "/api/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/login").permitAll()
                        // administrative routes: the app user (USER) gets 403, only ADMIN gets in
                        .requestMatchers("/api/admin/**").hasRole(ROLE_ADMIN)
                        // admin part of the remote configuration API (docs/contract.md)
                        .requestMatchers("/api/devices/*/config/admin").hasRole(ROLE_ADMIN)
                        .anyRequest().hasAnyRole(ROLE_USER, ROLE_ADMIN))
                // the page is the login screen, so no generated login page is exposed
                .formLogin(login -> login
                        .loginPage("/")
                        .loginProcessingUrl("/api/login")
                        .successHandler((request, response, authentication) -> response.setStatus(HttpStatus.OK.value()))
                        .failureHandler((request, response, exception) ->
                                response.setStatus(HttpStatus.UNAUTHORIZED.value())))
                .logout(logout -> logout
                        .logoutUrl("/api/logout")
                        .invalidateHttpSession(true)
                        .deleteCookies(SESSION_COOKIE)
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler()))
                // an API answers 401, it never redirects to a login page
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .csrf(Customizer.withDefaults())
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
                        .httpStrictTransportSecurity(hsts -> hsts.maxAgeInSeconds(31_536_000))
                        .crossOriginResourcePolicy(corp -> corp.policy(CrossOriginResourcePolicy.SAME_ORIGIN)))
                .addFilterBefore(new LoginThrottleFilter(loginThrottle), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /**
     * Two users with different permissions. {@code app} (role USER) is the account the mobile app logs in
     * with: it reads data and sends its context. {@code admin} (role ADMIN) also reaches {@code /api/admin/**};
     * its credentials are never inside the app. Passwords are stored only as hashes (see HashPasswordTool).
     */
    @Bean
    UserDetailsService userDetailsService(@Value("${api.app.user}") String appUser,
                                          @Value("${api.app.password.hash}") String appPasswordHash,
                                          @Value("${api.admin.user}") String adminUser,
                                          @Value("${api.admin.password.hash}") String adminPasswordHash) {
        return new InMemoryUserDetailsManager(
                User.withUsername(appUser).password(appPasswordHash).roles(ROLE_USER).build(),
                User.withUsername(adminUser).password(adminPasswordHash).roles(ROLE_ADMIN).build());
    }

    /** Delegating encoder: the hash carries its algorithm, like {@code {bcrypt}$2a$...}. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /**
     * Rejects (400) any request whose Host header is not in {@code api.allowed-hosts}, such as DNS rebinding, and any method
     * other than GET, HEAD and POST.
     */
    @Bean
    StrictHttpFirewall httpFirewall(
            @Value("${api.allowed-hosts:localhost,127.0.0.1,[::1]}") Set<String> allowedHosts) {
        StrictHttpFirewall firewall = new StrictHttpFirewall();
        firewall.setAllowedHostnames(allowedHosts::contains);
        firewall.setAllowedHttpMethods(List.of("GET", "HEAD", "POST"));
        return firewall;
    }

    /** Lets Spring know when a session ends, so the live streams of that session can be closed. */
    @Bean
    HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }
}
