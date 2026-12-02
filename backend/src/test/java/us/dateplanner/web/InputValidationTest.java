package us.dateplanner.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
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
import us.dateplanner.category.CategoryController;
import us.dateplanner.category.CategoryService;
import us.dateplanner.category.dto.CreateCategoryRequest;
import us.dateplanner.category.dto.UpdateCategoryRequest;
import us.dateplanner.common.GlobalExceptionHandler;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.WebConfig;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.payment.PaymentDtos.ConfirmPaymentRequest;
import us.dateplanner.plan.dto.CreatePlanItemRequest;
import us.dateplanner.plan.dto.UpdatePlanItemRequest;
import us.dateplanner.plan.dto.UpdatePlanRequest;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.security.JwtService;
import us.dateplanner.security.SecurityConfig;

/** Length limits, http(s)-only links and #RRGGBB colors on the request DTOs (400 in the existing message format). */
@WebMvcTest(controllers = CategoryController.class)
@Import({SecurityConfig.class, WebConfig.class, GlobalExceptionHandler.class, JwtService.class})
@EnableConfigurationProperties(AppProperties.class)
@TestPropertySource(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "app.jwt.expires-in=15m",
    "app.cors-origin=http://localhost:3000",
    "spring.jackson.deserialization.fail-on-unknown-properties=true",
})
class InputValidationTest {

    static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockitoBean UserRepository users;
    @MockitoBean JdbcTemplate jdbc;
    @MockitoBean CategoryService categoryService;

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

    private static CreatePlanItemRequest item(String link, String source) {
        return new CreatePlanItemRequest("2026-12-01T00:00:00.000Z", "cafe", "activity", "10:00", "서울", 37.5, 127.0,
                link, source, null);
    }

    private static List<String> messages(Object dto) {
        return VALIDATOR.validate(dto).stream().map(v -> v.getMessage()).sorted().toList();
    }

    @Test
    void link는_http_https만_허용한다() {
        for (String ok : List.of("https://map.naver.com/p/entry/place/1", "http://example.com", "HTTPS://EXAMPLE.COM/a?b=c")) {
            assertThat(messages(item(ok, "naver"))).as(ok).isEmpty();
        }
        assertThat(messages(item(null, null))).isEmpty();
        for (String bad : List.of("javascript:alert(1)", "data:text/html,<script>1</script>", "//evil.com", "ftp://x.com",
                "https://", "https://a b.com", "vbscript:x", " https://a.com", "")) {
            assertThat(messages(item(bad, null))).as(bad).containsExactly("link must be a URL address");
        }
    }

    @Test
    void link_source_summary_길이를_제한한다() {
        assertThat(messages(item("https://a.com/" + "x".repeat(2040), null)))
                .containsExactly("link must be shorter than or equal to 2048 characters");
        assertThat(messages(item(null, "s".repeat(41))))
                .containsExactly("source must be shorter than or equal to 40 characters");

        UpdatePlanRequest plan = new UpdatePlanRequest();
        plan.setUpdatedAt("2026-12-01T00:00:00.000Z");
        plan.setSummary("가".repeat(2001));
        assertThat(messages(plan)).containsExactly("summary must be shorter than or equal to 2000 characters");
        plan.setSummary("가".repeat(2000));
        assertThat(messages(plan)).isEmpty();
    }

    @Test
    void 수정_요청도_같은_link_규칙을_적용한다() {
        UpdatePlanItemRequest req = new UpdatePlanItemRequest();
        req.setUpdatedAt("2026-12-01T00:00:00.000Z");
        req.setLink("javascript:alert(1)");
        assertThat(messages(req)).containsExactly("link must be a URL address");
        req.setLink("https://ok.example/path");
        assertThat(messages(req)).isEmpty();
        req.setLink(null); // explicit null still clears the link
        assertThat(messages(req)).isEmpty();
    }

    @Test
    void 카테고리_color는_RRGGBB만_허용한다() {
        assertThat(messages(new CreateCategoryRequest("여행", "#6366f1"))).isEmpty();
        assertThat(messages(new CreateCategoryRequest("여행", null))).isEmpty();
        for (String bad : List.of("red", "#fff", "#12345g", "#1234567", "url(javascript:x)", "#6366f1;background:red", "")) {
            assertThat(messages(new CreateCategoryRequest("여행", bad))).as(bad)
                    .containsExactly("color must be a #RRGGBB hex color");
            assertThat(messages(new UpdateCategoryRequest("여행", bad))).as(bad)
                    .containsExactly("color must be a #RRGGBB hex color");
        }
    }

    @Test
    void 결제_확인_요청의_문자열_길이를_제한한다() {
        assertThat(messages(new ConfirmPaymentRequest("pk".repeat(101), "o", 1.0)))
                .containsExactly("paymentKey must be shorter than or equal to 200 characters");
        assertThat(messages(new ConfirmPaymentRequest("pk", "o".repeat(65), 1.0)))
                .containsExactly("orderId must be shorter than or equal to 64 characters");
    }

    @Test
    void 잘못된_color는_기존_형식의_400으로_거부되고_서비스는_호출되지_않는다() throws Exception {
        String bearer = "Bearer " + jwt.issueAccessToken(Map.of("email", "a@b.c", "role", "USER"), "u1");
        mvc.perform(post("/api/category").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"여행\",\"color\":\"red;x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message[0]").value("color must be a #RRGGBB hex color"));
        verifyNoInteractions(categoryService);
    }
}
