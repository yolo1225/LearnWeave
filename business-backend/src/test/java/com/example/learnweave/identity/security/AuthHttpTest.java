package com.example.learnweave.identity.security;

import com.example.learnweave.common.*;
import com.example.learnweave.identity.config.AuthProperties;
import com.example.learnweave.identity.controller.AuthController;
import com.example.learnweave.identity.controller.AdminUserController;
import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.identity.dto.AdminUserPage;
import com.example.learnweave.identity.dto.AdminUserSummary;
import com.example.learnweave.identity.entity.IdentityUser;
import com.example.learnweave.identity.mapper.*;
import com.example.learnweave.identity.service.AccountService;
import com.example.learnweave.identity.service.impl.AuthServiceImpl;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.*;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import tools.jackson.databind.json.JsonMapper;

/** Real MVC, Security, BCrypt, JWT and session orchestration; storage and rate limiter are mocks.
 * Does not prove Redis Lua atomicity or MySQL isolation (covered separately).
 */
@SpringJUnitConfig(AuthHttpTest.Config.class)
@WebAppConfiguration
class AuthHttpTest {
    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, AuthController.class, AdminUserController.class,
            ApiExceptionHandler.class, AuthServiceImpl.class})
    static class Config {
        @Bean AuthProperties properties() {
            return new AuthProperties(Base64.getEncoder().encodeToString(new byte[32]),
                    "test-issuer", "test-audience", 15, 7, false, List.of("http://localhost:5173"));
        }
        @Bean ObjectMapper objectMapper() {
            // Match the application JSON contract: misspelled and legacy field names are rejected.
            return new ObjectMapper().rebuild().enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        }
        @Bean CookieSessionWriter cookies(AuthProperties p) { return new CookieSessionWriter(p); }
        @Bean IdentityUserMapper users() { return mock(IdentityUserMapper.class); }
        @Bean LearnerLinkMapper learners() { return mock(LearnerLinkMapper.class); }
        @Bean RedisSessionStore store() { return mock(RedisSessionStore.class); }
        @Bean LoginRateLimiter limiter() { return mock(LoginRateLimiter.class); }
        @Bean AccountService accounts() { return mock(AccountService.class); }
        @Bean JwtTokenService jwt(AuthProperties p) { return new JwtTokenService(p); }
        @Bean SessionManager sessions(IdentityUserMapper u, LearnerLinkMapper l, RedisSessionStore s,
                                    JwtTokenService j, CookieSessionWriter c, LoginRateLimiter r, AuthProperties p) {
            return new SessionManager(u, l, new BCryptPasswordEncoder(4), s, j, c, r, p, null);
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired IdentityUserMapper users;
    @Autowired LearnerLinkMapper learners;
    @Autowired RedisSessionStore store;
    @Autowired LoginRateLimiter limiter;
    @Autowired CookieSessionWriter writer;
    @Autowired AccountService accounts;
    // 集合业务用替身隔离；该测试只验证真实安全链是否允许合法创建请求。
    final com.example.learnweave.content.service.CollectionService collectionService =
            mock(com.example.learnweave.content.service.CollectionService.class);
    MockMvc mvc;
    @Test void errorDispatchDoesNotTriggerASecondAuthenticationFailure() throws Exception {
        mvc.perform(get("/error").with(request -> {
                    request.setDispatcherType(jakarta.servlet.DispatcherType.ERROR);
                    return request;
                }))
                // standalone测试未注册/error控制器，统一异常处理返回500；不能被认证链改写为401。
                .andExpect(status().isInternalServerError());
        mvc.perform(get("/error")).andExpect(status().isUnauthorized());
    }
    IdentityUser user;
    Map<String, Map<String, String>> sessions;

    @BeforeEach void setup() {
        reset(users, learners, store, limiter, accounts, collectionService);
        mvc = MockMvcBuilders.standaloneSetup(context.getBean(AuthController.class), context.getBean(AdminUserController.class),
                        new com.example.learnweave.content.controller.CollectionController(collectionService))
                .setCustomArgumentResolvers(new org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(context.getBean(ApiExceptionHandler.class))
                .setMessageConverters(new JacksonJsonHttpMessageConverter(
                        JsonMapper.builder()
                                .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                                .build()))
                .addFilters(new RequestIdFilter(), context.getBean("springSecurityFilterChain", Filter.class))
                .build();
        user = new IdentityUser();
        user.setId(1L); user.setPublicId("user-one"); user.setUsername("alice");
        user.setDisplayName("Alice"); user.setRole("user"); user.setStatus("active");
        user.setAuthVersion(0L); user.setPasswordHash(new BCryptPasswordEncoder(4).encode("password123"));
        when(users.selectOne(any())).thenAnswer(i -> user);
        when(learners.findLearnerIdByUserId(1L)).thenReturn("learner-one");
        sessions = new HashMap<>();
        doAnswer(i -> {
            sessions.put(i.getArgument(0), new HashMap<>(Map.of("userId", i.getArgument(1),
                    "authVersion", i.getArgument(2).toString(), "refreshHash", i.getArgument(3),
                    "csrfHash", i.getArgument(4), "expiresAt",
                    Long.toString(((java.time.Instant) i.getArgument(5)).getEpochSecond()), "generation", "0")));
            return null;
        }).when(store).create(anyString(), anyString(), anyLong(), anyString(), anyString(), any());
        when(store.read(anyString())).thenAnswer(i -> sessions.getOrDefault(i.getArgument(0), Map.of()));
        when(store.rotate(anyString(), anyString(), anyString(), anyLong(), anyString())).thenAnswer(i -> {
            var s = sessions.get(i.getArgument(0));
            if (s == null || !s.get("refreshHash").equals(i.getArgument(1))
                    || !s.get("csrfHash").equals(i.getArgument(2))) return false;
            s.put("refreshHash", i.getArgument(4)); return true;
        });
        doAnswer(i -> { sessions.remove(i.getArgument(0)); return null; }).when(store).delete(anyString());
    }

    Cookie[] login() throws Exception {
        var result = mvc.perform(post("/api/v1/auth/login").servletPath("/api/v1/auth/login")
                .header("Origin", "http://localhost:5173").header("X-CSRF-Token", "seed")
                .cookie(new Cookie("csrf_token", "seed")).contentType("application/json")
                .content("{\"username\":\"alice\",\"password\":\"password123\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.learnerId").value("learner-one"))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.data.accessToken").doesNotExist())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn();
        return result.getResponse().getCookies();
    }

    @Test void loginRequestAndResponseUseCamelCaseWireFields() throws Exception {
        Cookie[] cookies = login();
        me(cookies)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.data.userId").value("user-one"))
                .andExpect(jsonPath("$.data.displayName").value("Alice"))
                .andExpect(jsonPath("$.data.learnerId").value("learner-one"))
                .andExpect(jsonPath("$.data.user_id").doesNotExist())
                .andExpect(jsonPath("$.data.display_name").doesNotExist())
                .andExpect(jsonPath("$.data.learner_id").doesNotExist());
    }

    @Test void registrationAcceptsDisplayNameAndRejectsSnakeCaseAlias() throws Exception {
        var identity = new IdentityResponse("user-two", "bob", "Bob", "user", "active", "learner-two");
        var accounts = context.getBean(AccountService.class);
        when(accounts.register(any())).thenReturn(identity);

        mvc.perform(post("/api/v1/auth/register").servletPath("/api/v1/auth/register")
                .header("Origin", "http://localhost:5173").header("X-CSRF-Token", "seed")
                .cookie(new Cookie("csrf_token", "seed")).contentType("application/json")
                .content("{\"username\":\"bob\",\"password\":\"password123\",\"displayName\":\"Bob\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.data.displayName").value("Bob"))
                .andExpect(jsonPath("$.data.userId").value("user-two"))
                .andExpect(jsonPath("$.data.display_name").doesNotExist());

        mvc.perform(post("/api/v1/auth/register").servletPath("/api/v1/auth/register")
                .header("Origin", "http://localhost:5173").header("X-CSRF-Token", "seed")
                .cookie(new Cookie("csrf_token", "seed")).contentType("application/json")
                .content("{\"username\":\"bob\",\"password\":\"password123\",\"display_name\":\"Bob\"}"))
                // The legacy alias is rejected as an unknown JSON property before Bean Validation.
                .andExpect(status().isBadRequest());
        verify(accounts, times(1)).register(any());
    }

    @Test void accountPasswordChangeRevokesCurrentCookieAndAdminRoutesRequireAdminRole() throws Exception {
        Cookie[] userCookies = login();
        var passwordResponse = mvc.perform(put("/api/v1/auth/password").servletPath("/api/v1/auth/password")
                        .cookie(userCookies).header("Origin", "http://localhost:5173")
                        .header("X-CSRF-Token", csrf(userCookies)).contentType("application/json")
                        .content("{\"currentPassword\":\"password123\",\"newPassword\":\"new-password-123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.changed").value(true))
                .andExpect(jsonPath("$.data.reloginRequired").value(true))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse();
        assertThat(Arrays.stream(passwordResponse.getCookies()).filter(c -> c.getName().equals("access_token"))
                .map(Cookie::getMaxAge).toList()).contains(0);
        verify(accounts).changePassword(eq("user-one"), eq("password123"),
                eq("new-password-123"), anyString());

        Cookie[] regularCookies = login();
        mvc.perform(get("/api/v1/admin/users").servletPath("/api/v1/admin/users").cookie(regularCookies))
                .andExpect(status().isForbidden());
        verify(accounts, never()).listUsers(anyString(), any(), any(), anyInt());

        user.setRole("admin");
        Cookie[] adminCookies = login();
        when(accounts.listUsers("user-one", null, null, 20)).thenReturn(new AdminUserPage(
                List.of(new AdminUserSummary("user-one", "alice", "Alice", "admin", "active",
                        "learner-one", 0)), null));
        mvc.perform(get("/api/v1/admin/users?limit=20").servletPath("/api/v1/admin/users").cookie(adminCookies))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].userId").value("user-one"))
                .andExpect(jsonPath("$.data.items[0].passwordHash").doesNotExist());
        mvc.perform(get("/api/v1/admin/users?owner=other").servletPath("/api/v1/admin/users")
                        .cookie(adminCookies))
                .andExpect(status().isBadRequest());
    }


    @Test void loginRejectsSnakeCaseOrUnknownRequestFields() throws Exception {
        mvc.perform(post("/api/v1/auth/login").servletPath("/api/v1/auth/login")
                .header("Origin", "http://localhost:5173").header("X-CSRF-Token", "seed")
                .cookie(new Cookie("csrf_token", "seed")).contentType("application/json")
                .content("{\"username\":\"alice\",\"password\":\"password123\",\"display_name\":\"Alice\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(users, limiter, store);
    }

    String csrf(Cookie[] cookies) {
        return Arrays.stream(cookies).filter(c -> c.getName().equals("csrf_token")).findFirst().orElseThrow().getValue();
    }
    ResultActions me(Cookie[] cookies) throws Exception {
        var request = get("/api/v1/auth/me").servletPath("/api/v1/auth/me");
        if (cookies.length > 0) request.cookie(cookies);
        return mvc.perform(request);
    }
    ResultActions write(String path, Cookie[] cookies) throws Exception {
        return mvc.perform(post(path).servletPath(path).cookie(cookies)
                .header("Origin", "http://localhost:5173").header("X-CSRF-Token", csrf(cookies)));
    }

    @Test void loginRestoresIdentityWithRestrictedCookies() throws Exception {
        Cookie[] cookies = login();
        me(cookies).andExpect(status().isOk()).andExpect(jsonPath("$.data.userId").value("user-one"));
        assertThat(Arrays.stream(cookies).filter(c -> c.getName().equals("access_token")).findFirst().orElseThrow().isHttpOnly()).isTrue();
        Cookie refresh = Arrays.stream(cookies).filter(c -> c.getName().equals("refresh_token")).findFirst().orElseThrow();
        assertThat(refresh.getPath()).isEqualTo("/api/v1/auth");
        assertThat(refresh.isHttpOnly()).isTrue();
        assertThat(sessions.values().iterator().next().get("refreshHash")).isEqualTo(writer.digest(refresh.getValue().split("\\.")[1]));
    }

    @Test void bootstrapLoginBootstrapListAndCreateUseOneBoundToken() throws Exception {
        var bootstrap = mvc.perform(get("/api/v1/auth/csrf").servletPath("/api/v1/auth/csrf"))
                .andExpect(status().isOk()).andReturn().getResponse();
        Cookie seed = bootstrap.getCookie("csrf_token");
        assertThat(seed).isNotNull();
        Cookie[] cookies = mvc.perform(post("/api/v1/auth/login").servletPath("/api/v1/auth/login")
                .cookie(seed).header("Origin", "http://localhost:5173")
                .header("X-CSRF-Token", seed.getValue()).contentType("application/json")
                .content("{\"username\":\"alice\",\"password\":\"password123\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getCookies();
        assertThat(Arrays.stream(cookies).filter(c -> c.getName().equals("csrf_token"))).hasSize(1);
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(get("/api/v1/auth/csrf").servletPath("/api/v1/auth/csrf").cookie(cookies))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.csrfToken").value(csrf(cookies)));
        }
        when(collectionService.listMine("user-one")).thenReturn(List.of());
        mvc.perform(get("/api/v1/collections").servletPath("/api/v1/collections").cookie(cookies))
                .andExpect(status().isOk()).andExpect(header().doesNotExist("Set-Cookie"));
        when(collectionService.create(eq("user-one"), any())).thenReturn(
                new com.example.learnweave.content.dto.CollectionResponse(
                        "collection-one", "资料", "private", java.time.Instant.now()));
        mvc.perform(post("/api/v1/collections").servletPath("/api/v1/collections")
                .cookie(cookies).header("Origin", "http://localhost:5173")
                .header("X-CSRF-Token", csrf(cookies)).contentType("application/json")
                .content("{\"name\":\"资料\"}"))
                .andExpect(status().isCreated()).andExpect(header().doesNotExist("Set-Cookie"));
    }

    @Test void csrfClearsStaleRefreshCookieSoLoginCanRecover() throws Exception {
        var response = mvc.perform(get("/api/v1/auth/csrf").servletPath("/api/v1/auth/csrf")
                        .cookie(new Cookie("refresh_token", "stale.invalid")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.csrfToken").isNotEmpty())
                .andReturn().getResponse();

        assertThat(response.getCookies()).anySatisfy(cookie -> {
            assertThat(cookie.getName()).isEqualTo("refresh_token");
            assertThat(cookie.getMaxAge()).isZero();
        });
    }

    @Test void protectedWriteAcceptsLoginCookiesAndCaseInsensitiveHeader() throws Exception {
        Cookie[] cookies = login();
        when(collectionService.create(eq("user-one"), any())).thenReturn(
                new com.example.learnweave.content.dto.CollectionResponse(
                        "collection-one", "MySQL 学习资料 A1", "private", java.time.Instant.now()));
        mvc.perform(post("/api/v1/collections").servletPath("/api/v1/collections")
                .cookie(cookies).header("Origin", "http://localhost:5173")
                .header("X-CSRF-TOKEN", csrf(cookies))
                .contentType("application/json").content("{\"name\":\"MySQL 学习资料 A1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.collectionId").value("collection-one"));
        verify(collectionService).create(eq("user-one"), any());
    }

    @Test void csrfBootstrapRecoversCookieFromAnotherSession() throws Exception {
        Cookie[] first = login();
        Cookie[] second = login();
        // Header/Cookie 即使相等，也不能用另一会话的 CSRF 配合当前 access Cookie。
        String other = csrf(first);
        Arrays.stream(second).filter(c -> c.getName().equals("csrf_token"))
                .forEach(c -> c.setValue(other));
        var recovered = mvc.perform(get("/api/v1/auth/csrf").servletPath("/api/v1/auth/csrf").cookie(second))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("csrf_token");
        assertThat(recovered).isNotNull();
        Arrays.stream(second).filter(c -> c.getName().equals("csrf_token"))
                .forEach(c -> c.setValue(recovered.getValue()));
        write("/api/v1/auth/refresh", second).andExpect(status().isOk());
        me(second).andExpect(status().isOk());
    }

    @Test void missingCsrfOnWriteDoesNotOverwriteCookiesAndCanRecover() throws Exception {
        Cookie[] cookies = login();
        Cookie[] accessOnly = Arrays.stream(cookies).filter(c -> c.getName().equals("access_token"))
                .toArray(Cookie[]::new);
        mvc.perform(post("/api/v1/collections").servletPath("/api/v1/collections")
                .cookie(accessOnly).header("Origin", "http://localhost:5173")
                .header("X-CSRF-TOKEN", csrf(cookies)).contentType("application/json")
                .content("{\"name\":\"资料\"}"))
                .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Set-Cookie"));
        mvc.perform(get("/api/v1/auth/csrf").servletPath("/api/v1/auth/csrf").cookie(accessOnly))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.csrfToken").value(csrf(cookies)));
        mvc.perform(post("/api/v1/collections").servletPath("/api/v1/collections")
                .cookie(cookies).header("Origin", "http://localhost:5173")
                .header("X-CSRF-TOKEN", csrf(cookies)).contentType("application/json")
                .content("{\"name\":null}"))
                .andExpect(status().isUnprocessableEntity());
        verifyNoInteractions(collectionService);
    }

    @Test void refreshRotatesAndRejectsReplayWithoutClearingWinnerCookies() throws Exception {
        Cookie[] old = login();
        Cookie[] next = write("/api/v1/auth/refresh", old).andExpect(status().isOk()).andReturn().getResponse().getCookies();
        assertThat(csrf(next)).isEqualTo(csrf(old));
        write("/api/v1/auth/refresh", old).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("REFRESH_INVALID"))
                .andExpect(header().doesNotExist("Set-Cookie"));
        me(next).andExpect(status().isOk());
    }

    @Test void logoutRevokesOldAccessAndRefresh() throws Exception {
        Cookie[] cookies = login();
        Cookie[] cleared = write("/api/v1/auth/logout", cookies).andExpect(status().isOk()).andReturn().getResponse().getCookies();
        assertThat(cleared).hasSize(3).allSatisfy(c -> assertThat(c.getMaxAge()).isZero());
        me(cookies).andExpect(status().isUnauthorized());
        write("/api/v1/auth/refresh", cookies).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/logout").servletPath("/api/v1/auth/logout")
                .header("Origin", "http://localhost:5173")).andExpect(status().isOk());
    }

    @Test void missingAccessAndTamperedJwtAreRejected() throws Exception {
        me(new Cookie[0]).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("AUTH_REQUIRED"));
        me(new Cookie[]{new Cookie("access_token", "tampered")}).andExpect(status().isUnauthorized());
    }

    @Test void changedAuthVersionAndDisabledAccountRevokeAccess() throws Exception {
        Cookie[] cookies = login();
        user.setAuthVersion(1L); me(cookies).andExpect(status().isUnauthorized());
        user.setAuthVersion(0L); user.setStatus("disabled"); me(cookies).andExpect(status().isUnauthorized());
    }

    @Test void ordinaryUserCannotAccessAdminEndpoints() throws Exception {
        mvc.perform(get("/api/v1/admin/users").servletPath("/api/v1/admin/users").cookie(login()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
    }

    @Test void csrfAndForeignOriginBlockLoginBeforePasswordCheck() throws Exception {
        mvc.perform(post("/api/v1/auth/login").servletPath("/api/v1/auth/login")
                .header("Origin", "http://localhost:5173").contentType("application/json").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("CSRF_INVALID"));
        mvc.perform(post("/api/v1/auth/login").servletPath("/api/v1/auth/login")
                .header("Origin", "https://attacker.example").header("X-CSRF-Token", "seed")
                .cookie(new Cookie("csrf_token", "seed")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(users, limiter);
    }

    @Test void matchingButUnboundCsrfCannotRefreshOrLogout() throws Exception {
        Cookie[] cookies = login();
        Arrays.stream(cookies).filter(c -> c.getName().equals("csrf_token")).forEach(c -> c.setValue("unbound"));
        write("/api/v1/auth/refresh", cookies).andExpect(status().isUnauthorized());
        write("/api/v1/auth/logout", cookies).andExpect(status().isForbidden());
        assertThat(sessions).hasSize(1);
    }

    @Test void databaseFailureReturnsServiceUnavailable() throws Exception {
        Cookie[] cookies = login();
        when(users.selectOne(any())).thenThrow(new DataAccessResourceFailureException("test outage"));
        me(cookies).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.error.code").value("IDENTITY_UNAVAILABLE"));
    }

    @Test void redisFailureDoesNotPretendLogoutSucceeded() throws Exception {
        Cookie[] cookies = login();
        when(store.read(anyString())).thenThrow(new BusinessException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "IDENTITY_UNAVAILABLE", "test outage"));
        write("/api/v1/auth/logout", cookies).andExpect(status().isServiceUnavailable())
                .andExpect(header().doesNotExist("Set-Cookie"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"missing", "wrong-password", "disabled"})
    void credentialsFailuresHaveSamePublicResponse(String scenario) throws Exception {
        if (scenario.equals("missing")) when(users.selectOne(any())).thenReturn(null);
        if (scenario.equals("wrong-password")) user.setPasswordHash(new BCryptPasswordEncoder(4).encode("other-password"));
        if (scenario.equals("disabled")) user.setStatus("disabled");
        mvc.perform(post("/api/v1/auth/login").servletPath("/api/v1/auth/login")
                .header("Origin", "http://localhost:5173").header("X-CSRF-Token", "seed")
                .cookie(new Cookie("csrf_token", "seed")).contentType("application/json")
                .content("{\"username\":\"alice\",\"password\":\"password123\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.error.message").value("用户名或密码错误"));
        verify(limiter).failure(eq("alice"), anyString());
        verifyNoInteractions(store);
    }

    @Test void rateLimitIncludesRetryAfterWithoutCheckingPassword() throws Exception {
        when(limiter.retryAfter(anyString(), anyString())).thenReturn(900L);
        mvc.perform(post("/api/v1/auth/login").servletPath("/api/v1/auth/login")
                .header("Origin", "http://localhost:5173").header("X-CSRF-Token", "seed")
                .cookie(new Cookie("csrf_token", "seed")).contentType("application/json")
                .content("{\"username\":\"alice\",\"password\":\"password123\"}"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "900"));
        verifyNoInteractions(users, store);
    }
}
