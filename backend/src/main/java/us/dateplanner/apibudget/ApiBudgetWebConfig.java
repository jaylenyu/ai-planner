package us.dateplanner.apibudget;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import us.dateplanner.security.ClientIpResolver;

/**
 * Nest: consumer.apply(ApiBudgetMiddleware).forRoutes(POST plan/generate, POST plan/preview).
 *
 * <p>The interceptor is created here instead of being a @Component, and ApiBudgetService is optional: @WebMvcTest
 * slices of other modules pick up every WebMvcConfigurer/HandlerInterceptor bean but do not load services.
 */
@Configuration
public class ApiBudgetWebConfig implements WebMvcConfigurer {

    private final ObjectProvider<ApiBudgetService> budget;
    private final ObjectProvider<ObjectMapper> mapper;
    private final ObjectProvider<ClientIpResolver> clientIp;

    public ApiBudgetWebConfig(
            ObjectProvider<ApiBudgetService> budget,
            ObjectProvider<ObjectMapper> mapper,
            ObjectProvider<ClientIpResolver> clientIp) {
        this.budget = budget;
        this.mapper = mapper;
        this.clientIp = clientIp;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        ApiBudgetService service = budget.getIfAvailable();
        if (service == null) {
            return;
        }
        registry.addInterceptor(new ApiBudgetInterceptor(service, mapper.getObject(), clientIp.getIfAvailable()))
                .addPathPatterns("/api/plan/generate", "/api/plan/preview");
    }
}
