package us.dateplanner.web;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.GetMapping;
import us.dateplanner.common.GlobalExceptionHandler;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.WebConfig;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.health.HealthController;
import us.dateplanner.health.VersionController;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.security.JwtService;
import us.dateplanner.security.SecurityConfig;

@WebMvcTest(controllers = {HealthController.class, VersionController.class, CommonWebLayerTest.SampleController.class})
@Import({SecurityConfig.class, WebConfig.class, GlobalExceptionHandler.class, JwtService.class,
        CommonWebLayerTest.SampleController.class})
@EnableConfigurationProperties(AppProperties.class)
@TestPropertySource(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "app.jwt.expires-in=15m",
    "app.cors-origin=https://date-planner.us, http://localhost:3000",
    "spring.jackson.deserialization.fail-on-unknown-properties=true",
})
class CommonWebLayerTest {

    static class SampleBody {
        @NotBlank(message = "이름을 입력해주세요.")
        public String name;
    }

    @RestController
    static class SampleController {
        @PostMapping("/sample")
        Map<String, Object> create(@Valid @RequestBody SampleBody body) {
            return Map.of("name", body.name, "at", Instant.parse("2026-01-02T03:04:05Z"));
        }

        @GetMapping("/admin/ping")
        Map<String, Object> adminPing() {
            return Map.of("ok", true);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockitoBean UserRepository users;
    @MockitoBean JdbcTemplate jdbc;

    private String bearer(String userId) {
        return "Bearer " + jwt.issueAccessToken(Map.of("email", "a@b.c", "role", "USER"), userId);
    }

    private User user(Role role, boolean suspended) {
        User u = new User();
        u.setId("u1");
        u.setEmail("a@b.c");
        u.setNickname("nick");
        u.setRole(role);
        u.setIsSuspended(suspended);
        return u;
    }

    @BeforeEach
    void stubUser() {
        when(users.findById(anyString())).thenReturn(Optional.empty());
        when(users.findById("u1")).thenReturn(Optional.of(user(Role.USER, false)));
        when(users.findById("admin")).thenReturn(Optional.of(user(Role.ADMIN, false)));
        when(users.findById("sus")).thenReturn(Optional.of(user(Role.USER, true)));
    }

    @Test
    void protectedRouteWithoutTokenIs401NestShape() throws Exception {
        mvc.perform(post("/api/sample").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.statusCode").value(401))
                .andExpect(jsonPath("$.message").value("Unauthorized"));
    }

    @Test
    void garbageTokenIs401() throws Exception {
        mvc.perform(post("/api/sample").header("Authorization", "Bearer nope")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void validTokenPassesAndInstantsUseMillisZ() throws Exception {
        mvc.perform(post("/api/sample").header("Authorization", bearer("u1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.at").value("2026-01-02T03:04:05.000Z"));
    }

    @Test
    void suspendedOrMissingUserIs401WithKoreanMessage() throws Exception {
        mvc.perform(post("/api/sample").header("Authorization", bearer("sus"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("정지되었거나 존재하지 않는 계정입니다."))
                .andExpect(jsonPath("$.error").value("Unauthorized"));
    }

    @Test
    void unknownFieldIs400LikeForbidNonWhitelisted() throws Exception {
        mvc.perform(post("/api/sample").header("Authorization", bearer("u1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\",\"hacker\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message[0]").value("property hacker should not exist"));
    }

    @Test
    void validationFailureKeepsKoreanMessageInArray() throws Exception {
        mvc.perform(post("/api/sample").header("Authorization", bearer("u1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("이름을 입력해주세요."));
    }

    @Test
    void adminRouteIs403ForNonAdminAnd200ForAdmin() throws Exception {
        mvc.perform(get("/api/admin/ping").header("Authorization", bearer("u1")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("관리자 권한이 필요합니다."))
                .andExpect(jsonPath("$.error").value("Forbidden"));
        mvc.perform(get("/api/admin/ping").header("Authorization", bearer("admin")))
                .andExpect(status().isOk());
    }

    @Test
    void unknownRouteIs404WithNestMessage() throws Exception {
        mvc.perform(get("/api/does-not-exist").header("Authorization", bearer("u1")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Cannot GET /api/does-not-exist"))
                .andExpect(jsonPath("$.error").value("Not Found"));
    }

    @Test
    void corsPreflightAllowsConfiguredOriginWithCredentials() throws Exception {
        mvc.perform(options("/api/sample")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
        mvc.perform(options("/api/sample")
                        .header("Origin", "https://date-planner.us")
                        .header("Access-Control-Request-Method", "DELETE"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://date-planner.us"));
    }

    @Test
    void corsRejectsUnknownOrigin() throws Exception {
        mvc.perform(options("/api/sample")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    void healthIsPublicWithoutApiPrefixAndHealthy() throws Exception {
        mvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("healthy"))
                .andExpect(jsonPath("$.services.database").value("healthy"))
                .andExpect(jsonPath("$.memory").doesNotExist())
                .andExpect(jsonPath("$.uptime").doesNotExist())
                .andExpect(jsonPath("$.apiBudget").doesNotExist())
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void healthStays200WhenDatabaseIsDown() throws Exception {
        when(jdbc.queryForObject("SELECT 1", Integer.class))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"));
        mvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("degraded"))
                .andExpect(jsonPath("$.services.database").value("unhealthy"));
    }

    @Test
    void versionIsPublicUnderApiPrefix() throws Exception {
        mvc.perform(get("/api/version"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").exists())
                .andExpect(jsonPath("$.runtime").value("java"))
                .andExpect(jsonPath("$.node").doesNotExist())
                .andExpect(jsonPath("$.platform").doesNotExist());
        mvc.perform(get("/version")).andExpect(status().isUnauthorized());
    }
}
