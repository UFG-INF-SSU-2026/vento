package com.despensa.consumer.web;

import com.despensa.consumer.config.ConfigService;
import com.despensa.consumer.config.DeviceConfig;
import com.despensa.consumer.context.ContextRepository;
import com.despensa.consumer.context.ContextResult;
import com.despensa.consumer.context.ContextService;
import com.despensa.consumer.context.UserContext;
import com.despensa.consumer.forecast.ForecastService;
import com.despensa.consumer.forecast.ShoppingList;
import com.despensa.consumer.security.LoginAttemptListener;
import com.despensa.consumer.security.LoginThrottle;
import com.despensa.consumer.security.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Authorization by role: what the app user (USER) and the administrator (ADMIN) can and cannot do. */
@WebMvcTest(controllers = {ContextController.class, ForecastController.class, AdminController.class,
        DeviceConfigController.class})
@Import({SecurityConfig.class, LoginThrottle.class, LoginAttemptListener.class})
class AuthorizationTest {

    private static final String VALID_BODY =
            "{\"lat\":-16.0,\"lon\":-49.0,\"accuracy\":12.5,\"timestamp\":\"2026-11-26T15:00:00Z\"}";

    @Autowired
    MockMvc mvc;

    @Autowired
    LoginThrottle throttle;

    @MockBean
    ContextService contextService;

    @MockBean
    ForecastService forecastService;

    @MockBean
    ContextRepository contextRepository;

    @MockBean
    ConfigService configService;

    @BeforeEach
    void setUp() {
        throttle.recordSuccess("127.0.0.1");
        when(forecastService.all()).thenReturn(List.of());
        DeviceConfig pending = new DeviceConfig("esp32-kelvin-01", 3, 200, 60, 30000, "PENDENTE", null,
                Instant.parse("2026-11-28T12:00:00Z"));
        when(configService.current(anyString())).thenReturn(pending);
        when(configService.changeThresholds(anyString(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt())).thenReturn(pending);
        when(configService.changeWindow(anyString(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(pending);
        when(configService.reset(anyString())).thenReturn(pending);
        when(contextService.submit(anyString(), any())).thenReturn(new ContextResult(true,
                List.of(new ShoppingList.Item("pote-cafe-01", "CRITICO", 30, null, null, false)),
                UserContext.NO_MERCADO, true, null, Instant.parse("2026-11-26T15:05:00Z"), true));
    }

    @Test
    void noLoginIsUnauthorizedEverywhere() throws Exception {
        mvc.perform(get("/api/forecasts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/shopping-list")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/context")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/context/history")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/context").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void appUserReadsDataAndSendsContext() throws Exception {
        mvc.perform(get("/api/forecasts").with(user("app").roles("USER"))).andExpect(status().isOk());
        mvc.perform(get("/api/shopping-list").with(user("app").roles("USER"))).andExpect(status().isOk());
        mvc.perform(post("/api/context").with(user("app").roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.atMarket").value(true))
                .andExpect(jsonPath("$.shoppingList[0].entityId").value("pote-cafe-01"))
                .andExpect(jsonPath("$.shoppingList[0].state").value("CRITICO"))
                .andExpect(jsonPath("$.context").value("NO_MERCADO"))
                .andExpect(jsonPath("$.changed").value(true));
    }

    @Test
    void appUserCannotReachAdministrativeRoutes() throws Exception {
        mvc.perform(get("/api/admin/context/history").with(user("app").roles("USER")))
                .andExpect(status().isForbidden());
        verify(contextRepository, never()).history(org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void appUserCannotUseTheAdminPartOfTheConfigurationApi() throws Exception {
        // the route of docs/contract.md: a USER calling /config/admin must get 403 (a missing route would be 404)
        mvc.perform(post("/api/devices/esp32-kelvin-01/config/admin").with(user("app").roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"windowMs\":30000}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/devices/esp32-kelvin-01/config/admin").with(user("app").roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reset\":true}"))
                .andExpect(status().isForbidden());
        verify(configService, never()).changeWindow(anyString(), org.mockito.ArgumentMatchers.anyInt());
        verify(configService, never()).reset(anyString());

        mvc.perform(post("/api/devices/esp32-kelvin-01/config/admin").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"windowMs\":30000}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDENTE"));
        verify(configService).changeWindow("esp32-kelvin-01", 30000);
    }

    @Test
    void appUserReadsAndChangesTheThresholds() throws Exception {
        mvc.perform(get("/api/devices/esp32-kelvin-01/config").with(user("app").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configVersion").value(3))
                .andExpect(jsonPath("$.status").value("PENDENTE"));
        mvc.perform(post("/api/devices/esp32-kelvin-01/config").with(user("app").roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"thresholdWarning\":200,\"thresholdCritical\":60}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.thresholdWarning").value(200));
        verify(configService).changeThresholds("esp32-kelvin-01", 200, 60);
    }

    @Test
    void configurationRequiresLoginAndCsrfToken() throws Exception {
        mvc.perform(get("/api/devices/esp32-kelvin-01/config")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/devices/esp32-kelvin-01/config").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"thresholdWarning\":200,\"thresholdCritical\":60}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/devices/esp32-kelvin-01/config").with(user("app").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"thresholdWarning\":200,\"thresholdCritical\":60}"))
                .andExpect(status().isForbidden()); // no CSRF token
        verify(configService, never()).changeThresholds(anyString(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void invalidConfigurationRequestsAreBadRequests() throws Exception {
        when(configService.changeThresholds(anyString(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt())).thenThrow(new IllegalArgumentException("out of range"));
        mvc.perform(post("/api/devices/esp32-kelvin-01/config").with(user("app").roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"thresholdWarning\":900,\"thresholdCritical\":60}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/devices/esp32-kelvin-01/config").with(user("app").roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"thresholdWarning\":200}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/devices/esp32-kelvin-01/config/admin").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/devices/esp32-kelvin-01/config/admin").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"windowMs\":30000,\"reset\":true}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void adminReachesAdministrativeRoutes() throws Exception {
        when(contextRepository.history(50)).thenReturn(List.of());
        mvc.perform(get("/api/admin/context/history").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    void realLoginAsTheAppAccountIsForbiddenOnAdminRoutes() throws Exception {
        MockHttpSession session = (MockHttpSession) mvc.perform(formLogin("/api/login").user("app").password("app-password-123"))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);

        mvc.perform(get("/api/forecasts").session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/admin/context/history").session(session)).andExpect(status().isForbidden());
    }

    @Test
    void realLoginAsAdminReachesAdminRoutes() throws Exception {
        MockHttpSession session = (MockHttpSession) mvc.perform(formLogin("/api/login").user("admin").password("test-password-123"))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        mvc.perform(get("/api/admin/context/history").session(session)).andExpect(status().isOk());
    }

    @Test
    void contextPostNeedsCsrfToken() throws Exception {
        mvc.perform(post("/api/context").with(user("app").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isForbidden());
        verify(contextService, never()).submit(anyString(), any());
    }

    @Test
    void missingFieldsAreRejected() throws Exception {
        mvc.perform(post("/api/context").with(user("app").roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"lat\":-16.0}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/context").with(user("app").roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("not json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void valuesOutsideTheContractAreRejected() throws Exception {
        when(contextService.submit(anyString(), any())).thenCallRealMethod();
        mvc.perform(post("/api/context").with(user("app").roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lat\":120,\"lon\":-49.0,\"accuracy\":5,\"timestamp\":\"2026-11-26T15:00:00Z\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void userNameComesFromTheSessionNotFromTheBody() throws Exception {
        mvc.perform(post("/api/context").with(user("app").roles("USER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"admin\",\"lat\":-16.0,\"lon\":-49.0,\"accuracy\":5,\"timestamp\":\"2026-11-26T15:00:00Z\"}"));
        verify(contextService).submit(org.mockito.ArgumentMatchers.eq("app"), any());
    }
}
