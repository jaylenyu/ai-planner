package us.dateplanner.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import us.dateplanner.common.ErrorBodies;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.SecurityProperties;
import us.dateplanner.repository.UserRepository;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /** Routes that were not behind JwtAuthGuard in NestJS (full paths incl. /api prefix). */
    static final String[] PUBLIC_PATHS = {
        "/health",
        "/api/version",
        "/api/budget/limits",
        "/api/payment/webhook",
        "/api/auth/email/request-code",
        "/api/auth/email/verify-code",
        "/api/auth/email/check",
        "/api/auth/register",
        "/api/auth/oauth/complete",
        "/api/auth/oauth/exchange",
        "/api/auth/login",
        "/api/auth/admin/login",
        "/api/auth/refresh",
        "/api/auth/logout",
        "/api/auth/forgot-password",
        "/api/auth/reset-password",
        "/api/auth/google", "/api/auth/google/callback",
        "/api/auth/kakao", "/api/auth/kakao/callback",
        "/api/auth/naver", "/api/auth/naver/callback",
    };

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http, JwtService jwtService, UserRepository userRepository, ObjectMapper mapper,
            ObjectProvider<RateLimiter> rateLimiter, ObjectProvider<ClientIpResolver> clientIp,
            ObjectProvider<SecurityProperties> securityProps)
            throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(
                        new JwtAuthenticationFilter(jwtService, userRepository),
                        UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(entryPoint(mapper))
                        .accessDeniedHandler(accessDenied(mapper)))
                .authorizeHttpRequests(a -> a
                        .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/budget/usage").hasRole("ADMIN")
                        .anyRequest().authenticated());
        // Abuse limits on the public auth routes; absent in MVC slices that do not load the beans.
        RateLimiter limiter = rateLimiter.getIfAvailable();
        ClientIpResolver ipResolver = clientIp.getIfAvailable();
        SecurityProperties sp = securityProps.getIfAvailable();
        if (limiter != null && ipResolver != null && sp != null) {
            http.addFilterBefore(new RateLimitFilter(limiter, ipResolver, sp, mapper), JwtAuthenticationFilter.class);
        }
        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(AppProperties props) {
        List<String> origins = Arrays.stream(props.corsOrigin().split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.setAllowedOrigins(origins);
        cfg.setAllowedMethods(List.of("GET", "HEAD", "PUT", "PATCH", "POST", "DELETE"));
        cfg.setAllowedHeaders(List.of("*"));
        cfg.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cfg);
        return source;
    }

    /** Auth is done by JwtAuthenticationFilter; this only stops Boot from generating a default user. */
    @Bean
    UserDetailsService noUserDetailsService() {
        return username -> {
            throw new UsernameNotFoundException(username);
        };
    }

    private static AuthenticationEntryPoint entryPoint(ObjectMapper mapper) {
        return (HttpServletRequest req, HttpServletResponse res, org.springframework.security.core.AuthenticationException ex) -> {
            Object custom = req.getAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTR);
            write(res, mapper, HttpStatus.UNAUTHORIZED,
                    custom instanceof String msg ? ErrorBodies.of(HttpStatus.UNAUTHORIZED, msg) : ErrorBodies.bareUnauthorized());
        };
    }

    private static AccessDeniedHandler accessDenied(ObjectMapper mapper) {
        return (req, res, ex) -> write(res, mapper, HttpStatus.FORBIDDEN,
                ErrorBodies.of(HttpStatus.FORBIDDEN, "관리자 권한이 필요합니다."));
    }

    private static void write(HttpServletResponse res, ObjectMapper mapper, HttpStatus status, Object body)
            throws IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        mapper.writeValue(res.getWriter(), body);
    }
}
