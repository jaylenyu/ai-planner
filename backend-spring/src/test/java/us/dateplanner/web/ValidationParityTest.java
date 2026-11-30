package us.dateplanner.web;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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
import us.dateplanner.common.GlobalExceptionHandler;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.WebConfig;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.security.JwtService;
import us.dateplanner.security.SecurityConfig;

/**
 * Regression tests for the request-validation differences found by backend-spring/contract-diff:
 * class-validator reports messages in property declaration order, validates an absent/non-JSON body as {},
 * and (no implicit conversion) rejects wrong JSON types instead of silently coercing them.
 */
@WebMvcTest(controllers = ValidationParityTest.ParityController.class)
@Import({SecurityConfig.class, WebConfig.class, GlobalExceptionHandler.class, JwtService.class,
        ValidationParityTest.ParityController.class})
@EnableConfigurationProperties(AppProperties.class)
@TestPropertySource(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "app.jwt.expires-in=15m",
    "app.cors-origin=http://localhost:3000",
    "spring.jackson.deserialization.fail-on-unknown-properties=true",
})
class ValidationParityTest {

    /** Property names deliberately not in alphabetical order. */
    record Body(
            @NotNull(message = "zeta must be a string") String zeta,
            @NotNull(message = "alpha must be a string") String alpha,
            @NotNull(message = "lat must be a number conforming to the specified constraints") Double lat,
            @NotNull(message = "flag must be a boolean value") Boolean flag) {}

    @RestController
    static class ParityController {
        @PostMapping("/parity")
        Map<String, Object> post(@Valid @RequestBody Body body) {
            return Map.of("zeta", body.zeta(), "lat", body.lat());
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockitoBean UserRepository users;
    @MockitoBean JdbcTemplate jdbc;

    @BeforeEach
    void stubUser() {
        User u = new User();
        u.setId("u1");
        u.setEmail("a@b.c");
        u.setNickname("nick");
        u.setRole(Role.USER);
        u.setIsSuspended(false);
        when(users.findById(anyString())).thenReturn(Optional.empty());
        when(users.findById("u1")).thenReturn(Optional.of(u));
    }

    private String bearer() {
        return "Bearer " + jwt.issueAccessToken(Map.of("email", "a@b.c", "role", "USER"), "u1");
    }

    private static final String[] IN_DECLARATION_ORDER = {
        "zeta must be a string", "alpha must be a string",
        "lat must be a number conforming to the specified constraints", "flag must be a boolean value"};

    @Test
    void violationsAreListedInDeclarationOrderNotHashOrder() throws Exception {
        mvc.perform(post("/api/parity").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message[0]").value(IN_DECLARATION_ORDER[0]))
                .andExpect(jsonPath("$.message[1]").value(IN_DECLARATION_ORDER[1]))
                .andExpect(jsonPath("$.message[2]").value(IN_DECLARATION_ORDER[2]))
                .andExpect(jsonPath("$.message[3]").value(IN_DECLARATION_ORDER[3]));
    }

    @Test
    void absentBodyIsValidatedAsEmptyObjectInsteadOfBareBadRequest() throws Exception {
        mvc.perform(post("/api/parity").header("Authorization", bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value(IN_DECLARATION_ORDER[0]))
                .andExpect(jsonPath("$.message.length()").value(4));
        mvc.perform(post("/api/parity").header("Authorization", bearer()).contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message.length()").value(4));
    }

    @Test
    void nonJsonBodyIs400WithFieldMessagesNot500() throws Exception {
        mvc.perform(post("/api/parity").header("Authorization", bearer())
                        .contentType(MediaType.TEXT_PLAIN).content("zeta=a"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value(IN_DECLARATION_ORDER[0]))
                .andExpect(jsonPath("$.message.length()").value(4));
    }

    @Test
    void wrongJsonTypesAreRejectedNotCoerced() throws Exception {
        mvc.perform(post("/api/parity").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"zeta\":5,\"alpha\":\"a\",\"lat\":1.5,\"flag\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("zeta must be a string"));
        mvc.perform(post("/api/parity").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"zeta\":\"z\",\"alpha\":\"a\",\"lat\":\"37.5\",\"flag\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("lat must be a number conforming to the specified constraints"));
        mvc.perform(post("/api/parity").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"zeta\":\"z\",\"alpha\":\"a\",\"lat\":1.5,\"flag\":\"true\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("flag must be a boolean value"));
    }

    @Test
    void integerLiteralForNumberFieldAndRealTypesStillPass() throws Exception {
        mvc.perform(post("/api/parity").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"zeta\":\"z\",\"alpha\":\"a\",\"lat\":127,\"flag\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zeta").value("z"));
    }
}
