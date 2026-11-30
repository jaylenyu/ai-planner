package us.dateplanner.user;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.repository.UserRepository;

/**
 * Port of backend/prisma/seed.ts as a startup runner. Creates the full admin and the read-only public admin
 * from SEED_ADMIN_EMAIL (falls back to EMAIL_USER) / SEED_ADMIN_PASSWORD / SEED_PUBLIC_ADMIN_EMAIL /
 * SEED_PUBLIC_ADMIN_PASSWORD. Idempotent: existing accounts are left untouched; nothing runs unless all four are set.
 */
@Component
public class AdminSeedRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeedRunner.class);

    private final UserRepository users;
    private final String adminEmail;
    private final String adminPassword;
    private final String publicEmail;
    private final String publicPassword;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(10);

    @Autowired
    public AdminSeedRunner(
            UserRepository users,
            @Value("${SEED_ADMIN_EMAIL:${EMAIL_USER:}}") String adminEmail,
            @Value("${SEED_ADMIN_PASSWORD:}") String adminPassword,
            @Value("${SEED_PUBLIC_ADMIN_EMAIL:}") String publicEmail,
            @Value("${SEED_PUBLIC_ADMIN_PASSWORD:}") String publicPassword) {
        this.users = users;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
        this.publicEmail = publicEmail;
        this.publicPassword = publicPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (adminEmail.isBlank() || adminPassword.isBlank() || publicEmail.isBlank() || publicPassword.isBlank()) {
            return;
        }
        for (SeedUser s : List.of(
                new SeedUser(adminEmail, adminPassword, false), new SeedUser(publicEmail, publicPassword, true))) {
            if (users.findByEmail(s.email()).isPresent()) {
                continue;
            }
            User u = new User();
            u.setEmail(s.email());
            u.setNickname(s.email().split("@")[0]);
            u.setPassword(encoder.encode(s.password()));
            u.setEmailVerified(true);
            u.setRole(Role.ADMIN);
            u.setAdminReadOnly(s.readOnly());
            users.save(u);
            log.info("Seeded {}: {}", s.readOnly() ? "admin(read-only)" : "admin", s.email());
        }
    }

    private record SeedUser(String email, String password, boolean readOnly) {}
}
