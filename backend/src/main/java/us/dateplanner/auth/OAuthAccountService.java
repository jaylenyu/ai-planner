package us.dateplanner.auth;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;
import us.dateplanner.common.ApiException;
import us.dateplanner.entity.User;

/** Port of auth/oauth-account.service.ts. */
@Service
public class OAuthAccountService {

    private final AuthUserRepository users;

    public OAuthAccountService(AuthUserRepository users) {
        this.users = users;
    }

    private Optional<User> byProviderId(OAuthProvider provider, String providerId) {
        return switch (provider) {
            case GOOGLE -> users.findByGoogleId(providerId);
            case KAKAO -> users.findByKakaoId(providerId);
            case NAVER -> users.findByNaverId(providerId);
        };
    }

    private static void setProviderId(User user, OAuthProvider provider, String providerId) {
        switch (provider) {
            case GOOGLE -> user.setGoogleId(providerId);
            case KAKAO -> user.setKakaoId(providerId);
            case NAVER -> user.setNaverId(providerId);
        }
    }

    private static ApiException localConflict(OAuthProvider provider) {
        return ApiException.unauthorized("이 이메일은 이미 사이트 회원가입으로 사용 중입니다. "
                + "이메일/비밀번호로 로그인 후 [설정 → 소셜 연동]에서 " + provider.displayName() + " 계정을 연결해주세요.");
    }

    public Optional<User> findByProviderId(OAuthProvider provider, String providerId) {
        Optional<User> existing = byProviderId(provider, providerId);
        if (existing.isEmpty()) return Optional.empty();
        User u = existing.get();
        u.setLastLoginAt(Instant.now());
        return Optional.of(users.save(u));
    }

    public User completeSignup(OAuthProvider provider, String providerId, String providerEmail, String nickname) {
        Optional<User> existing = findByProviderId(provider, providerId);
        if (existing.isPresent()) return existing.get();

        String email = providerEmail == null || providerEmail.strip().isEmpty()
                ? null : providerEmail.strip().toLowerCase(Locale.ROOT);
        if (email != null) {
            Optional<User> byEmail = users.findByEmail(email);
            if (byEmail.isPresent()) {
                User u = byEmail.get();
                if (u.getPassword() != null) {
                    throw localConflict(provider);
                }
                setProviderId(u, provider, providerId);
                u.setLastLoginAt(Instant.now());
                return users.save(u);
            }
        }

        User created = new User();
        created.setEmail(email);
        created.setNickname(nickname);
        setProviderId(created, provider, providerId);
        created.setEmailVerified(email != null);
        created.setLastLoginAt(Instant.now());
        return users.save(created);
    }

    /** Empty means "new user: needs the signup onboarding step". */
    public Optional<User> findOrLinkOrCreate(OAuthProvider provider, String providerId, String email) {
        // 1. providerId로 직접 매칭
        Optional<User> existing = findByProviderId(provider, providerId);
        if (existing.isPresent()) return existing;

        // 신규 OAuth 가입은 별도 온보딩 화면에서 닉네임을 받은 뒤 완료한다.
        if (email == null || email.isEmpty()) return Optional.empty();

        // 2. 이메일로 기존 유저 검색
        Optional<User> byEmail = users.findByEmail(email);
        if (byEmail.isEmpty()) return Optional.empty();

        User u = byEmail.get();
        if (u.getPassword() != null) {
            // 2c. local 가입자 — 안전 모드 거부
            throw localConflict(provider);
        }

        // 2b. OAuth-only 유저 — providerId 자동 연결
        setProviderId(u, provider, providerId);
        u.setLastLoginAt(Instant.now());
        return Optional.of(users.save(u));
    }

    public void linkProviderToUser(String userId, OAuthProvider provider, String providerId) {
        Optional<User> other = switch (provider) {
            case GOOGLE -> users.findFirstByGoogleIdAndIdNot(providerId, userId);
            case KAKAO -> users.findFirstByKakaoIdAndIdNot(providerId, userId);
            case NAVER -> users.findFirstByNaverIdAndIdNot(providerId, userId);
        };
        if (other.isPresent()) {
            throw ApiException.conflict("PROVIDER_ALREADY_LINKED");
        }
        // prisma.user.update({where:{id}}) throws when the user does not exist
        User u = users.findById(userId).orElseThrow(() -> new IllegalStateException("User not found: " + userId));
        setProviderId(u, provider, providerId);
        users.save(u);
    }
}
