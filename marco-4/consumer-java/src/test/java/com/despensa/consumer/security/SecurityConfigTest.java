package com.despensa.consumer.security;

import com.despensa.consumer.store.WeightStore;
import com.despensa.consumer.web.CellsController;
import com.despensa.consumer.web.SessionController;
import com.despensa.consumer.web.StreamBroadcaster;
import com.despensa.consumer.web.StreamController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {CellsController.class, SessionController.class, StreamController.class})
@Import({SecurityConfig.class, LoginThrottle.class, LoginAttemptListener.class})
class SecurityConfigTest {

    private static final String PASSWORD = "test-password-123";

    @Autowired
    MockMvc mvc;

    @Autowired
    LoginThrottle throttle;

    @MockBean
    WeightStore store;

    @MockBean
    StreamBroadcaster broadcaster;

    @BeforeEach
    void forgetPreviousAttempts() {
        throttle.recordSuccess("127.0.0.1");
    }

    @Test
    void dataEndpointsRequireLogin() throws Exception {
        for (String path : new String[]{"/api/cells", "/api/session", "/api/stream",
                "/api/cells/pote-cafe-01/consumption/daily"}) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void pageAssetsAndCsrfTokenArePublic() throws Exception {
        mvc.perform(get("/dashboard.js")).andExpect(status().isOk());
        mvc.perform(get("/dashboard.css")).andExpect(status().isOk());
        mvc.perform(get("/api/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void noGeneratedLoginPageIsExposed() throws Exception {
        mvc.perform(get("/login")).andExpect(status().isUnauthorized());
    }

    @Test
    void loginWithoutCsrfTokenIsForbidden() throws Exception {
        mvc.perform(post("/api/login").param("username", "admin").param("password", PASSWORD))
                .andExpect(status().isForbidden());
    }

    @Test
    void wrongPasswordAndUnknownUserGetTheSameAnswer() throws Exception {
        mvc.perform(post("/api/login").with(csrf()).param("username", "admin").param("password", "wrong"))
                .andExpect(status().isUnauthorized())
                .andExpect(unauthenticated());
        mvc.perform(post("/api/login").with(csrf()).param("username", "someone").param("password", PASSWORD))
                .andExpect(status().isUnauthorized())
                .andExpect(unauthenticated());
    }

    @Test
    void correctPasswordLogsIn() throws Exception {
        mvc.perform(formLogin("/api/login").user("admin").password(PASSWORD))
                .andExpect(status().isOk())
                .andExpect(authenticated().withUsername("admin"));
    }

    @Test
    void sessionFromLoginReachesTheData() throws Exception {
        MockHttpSession session = login();
        mvc.perform(get("/api/cells").session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/session").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));
    }

    @Test
    void logoutNeedsCsrfTokenAndEndsTheSession() throws Exception {
        MockHttpSession session = login();

        mvc.perform(post("/api/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/cells").session(session)).andExpect(status().isOk());

        mvc.perform(post("/api/logout").session(session).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/cells").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void fiveFailuresLockLoginEvenWithTheRightPassword() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/login").with(csrf()).param("username", "admin").param("password", "wrong"))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(formLogin("/api/login").user("admin").password(PASSWORD))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(unauthenticated());
    }

    @Test
    void anotherHostHeaderIsRejected() throws Exception {
        mvc.perform(get("/dashboard.js").with(request -> {
            request.setServerName("evil.example");
            return request;
        })).andExpect(status().isBadRequest());
    }

    @Test
    void methodsOtherThanGetHeadPostAreRejected() throws Exception {
        mvc.perform(put("/api/cells").with(user("admin")).with(csrf())).andExpect(status().isBadRequest());
    }

    @Test
    void securityHeadersAreSent() throws Exception {
        mvc.perform(get("/dashboard.js").secure(true))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'none'")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Cross-Origin-Resource-Policy", "same-origin"))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Strict-Transport-Security", containsString("max-age=31536000")));
    }

    @Test
    void unknownCellIsNotFound() throws Exception {
        mvc.perform(get("/api/cells/nao-existe/consumption/daily").with(user("admin")))
                .andExpect(status().isNotFound());
    }

    @Test
    void malformedCellIdNeverReachesTheController() throws Exception {
        mvc.perform(get("/api/cells/x'%20OR%201=1/consumption/daily").with(user("admin")))
                .andExpect(status().is4xxClientError());
        verify(store, never()).history(anyString());
    }

    private MockHttpSession login() throws Exception {
        MvcResult result = mvc.perform(formLogin("/api/login").user("admin").password(PASSWORD))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
}
