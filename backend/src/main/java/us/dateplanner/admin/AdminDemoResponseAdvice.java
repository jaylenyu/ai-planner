package us.dateplanner.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import us.dateplanner.security.AuthenticatedUser;

/**
 * Last stop before serialization for every AdminController response: when the caller is the public demo account
 * the body is rewritten by {@link DemoMasker}; regular admins get the body untouched.
 */
@RestControllerAdvice(assignableTypes = AdminController.class)
public class AdminDemoResponseAdvice implements ResponseBodyAdvice<Object> {

    // ObjectProvider: @WebMvcTest slices of unrelated controllers also load every @ControllerAdvice but not DemoMasker.
    // In the real application DemoMasker is always a bean; if it were missing a demo response fails instead of leaking.
    private final ObjectProvider<DemoMasker> masker;
    private final ObjectMapper mapper;

    public AdminDemoResponseAdvice(ObjectProvider<DemoMasker> masker, ObjectMapper mapper) {
        this.masker = masker;
        this.mapper = mapper;
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body == null || !isPublicDemo()) {
            return body;
        }
        String path = request.getURI().getPath();
        boolean thirdPartyIds = path.endsWith("/ops/sentry") || path.endsWith("/ops/ga4") || path.endsWith("/ops/cost");
        return masker.getObject().mask(mapper.convertValue(body, Object.class), !thirdPartyIds);
    }

    static boolean isPublicDemo() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuthenticatedUser u && u.publicDemo();
    }
}
