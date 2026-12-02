package us.dateplanner.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import us.dateplanner.entity.User;
import us.dateplanner.repository.UserRepository;

/**
 * Bearer JWT filter. Valid token + existing, non-suspended, non-deleted user => authenticated.
 * Anything else leaves the request anonymous; protected routes then answer 401 via the entry point.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    static final String AUTH_ERROR_ATTR = "dateplanner.auth.error";
    static final String SUSPENDED_MESSAGE = "정지되었거나 존재하지 않는 계정입니다.";

    private final JwtService jwtService;
    private final UserRepository userRepository;

    public JwtAuthenticationFilter(JwtService jwtService, UserRepository userRepository) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            Optional<Claims> claims = jwtService.parse(header.substring(7).trim());
            if (claims.isPresent() && claims.get().getSubject() != null) {
                Optional<User> user = userRepository.findById(claims.get().getSubject());
                if (user.isEmpty() || Boolean.TRUE.equals(user.get().getIsSuspended()) || user.get().getDeletedAt() != null) {
                    request.setAttribute(AUTH_ERROR_ATTR, SUSPENDED_MESSAGE);
                } else {
                    authenticate(user.get());
                }
            }
        }
        chain.doFilter(request, response);
    }

    private static void authenticate(User u) {
        String role = u.getRole() == null ? "USER" : u.getRole().name();
        AuthenticatedUser principal = new AuthenticatedUser(
                u.getId(), u.getEmail(), u.getNickname(), role, Boolean.TRUE.equals(u.getAdminReadOnly()));
        var auth = new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }
}
