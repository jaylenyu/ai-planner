package us.dateplanner.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import us.dateplanner.common.ApiException;
import us.dateplanner.entity.User;

class OAuthAccountServiceTest {

    AuthUserRepository users = mock(AuthUserRepository.class);
    OAuthAccountService service = new OAuthAccountService(users);

    static final String CONFLICT_GOOGLE = "이 이메일은 이미 사이트 회원가입으로 사용 중입니다. "
            + "이메일/비밀번호로 로그인 후 [설정 → 소셜 연동]에서 Google 계정을 연결해주세요.";

    @BeforeEach
    void setUp() {
        when(users.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
    }

    User user(String id, String email, String password) {
        User u = new User();
        u.setId(id);
        u.setEmail(email);
        u.setPassword(password);
        return u;
    }

    @Test
    void findByProviderIdMatchesAndTouchesLastLogin() {
        User u = user("u", "a@b.com", null);
        when(users.findByKakaoId("k1")).thenReturn(Optional.of(u));
        assertThat(service.findByProviderId(OAuthProvider.KAKAO, "k1")).contains(u);
        assertThat(u.getLastLoginAt()).isNotNull();
        assertThat(service.findByProviderId(OAuthProvider.NAVER, "none")).isEmpty();
    }

    @Test
    void unknownProviderIdWithoutEmailMeansNeedsSignup() {
        when(users.findByGoogleId("g")).thenReturn(Optional.empty());
        assertThat(service.findOrLinkOrCreate(OAuthProvider.GOOGLE, "g", null)).isEmpty();
        assertThat(service.findOrLinkOrCreate(OAuthProvider.GOOGLE, "g", "")).isEmpty();
        verify(users, never()).findByEmail(any());
    }

    @Test
    void unknownProviderIdAndUnknownEmailMeansNeedsSignup() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.empty());
        assertThat(service.findOrLinkOrCreate(OAuthProvider.GOOGLE, "g", "a@b.com")).isEmpty();
        verify(users, never()).save(any());
    }

    @Test
    void emailOfLocalPasswordAccountIsRejectedWith401AndGuidance() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(user("u", "a@b.com", "hash")));
        assertThatThrownBy(() -> service.findOrLinkOrCreate(OAuthProvider.GOOGLE, "g", "a@b.com"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(e.getMessage()).isEqualTo(CONFLICT_GOOGLE);
                });
    }

    @Test
    void oauthOnlyAccountWithSameEmailGetsProviderIdLinked() {
        User u = user("u", "a@b.com", null);
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(u));
        assertThat(service.findOrLinkOrCreate(OAuthProvider.NAVER, "n1", "a@b.com")).contains(u);
        assertThat(u.getNaverId()).isEqualTo("n1");
        assertThat(u.getLastLoginAt()).isNotNull();
    }

    @Test
    void completeSignupCreatesVerifiedUserWhenEmailPresent() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.empty());
        User u = service.completeSignup(OAuthProvider.KAKAO, "k1", " A@B.com ", "닉네임");
        assertThat(u.getEmail()).isEqualTo("a@b.com");
        assertThat(u.getKakaoId()).isEqualTo("k1");
        assertThat(u.getNickname()).isEqualTo("닉네임");
        assertThat(u.getEmailVerified()).isTrue();
    }

    @Test
    void completeSignupWithoutEmailCreatesUnverifiedUser() {
        User u = service.completeSignup(OAuthProvider.KAKAO, "k1", null, "닉네임");
        assertThat(u.getEmail()).isNull();
        assertThat(u.getEmailVerified()).isFalse();
    }

    @Test
    void completeSignupReturnsExistingProviderUserAndRejectsLocalEmail() {
        User existing = user("u", "a@b.com", null);
        when(users.findByGoogleId("g")).thenReturn(Optional.of(existing));
        assertThat(service.completeSignup(OAuthProvider.GOOGLE, "g", "a@b.com", "닉")).isSameAs(existing);

        when(users.findByGoogleId("g2")).thenReturn(Optional.empty());
        when(users.findByEmail("l@b.com")).thenReturn(Optional.of(user("l", "l@b.com", "hash")));
        assertThatThrownBy(() -> service.completeSignup(OAuthProvider.GOOGLE, "g2", "l@b.com", "닉"))
                .hasMessage(CONFLICT_GOOGLE);
    }

    @Test
    void completeSignupLinksOauthOnlyUserFoundByEmail() {
        User u = user("u", "a@b.com", null);
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(u));
        assertThat(service.completeSignup(OAuthProvider.GOOGLE, "g", "a@b.com", "닉")).isSameAs(u);
        assertThat(u.getGoogleId()).isEqualTo("g");
    }

    @Test
    void linkProviderToUserConflictsWhenProviderIdBelongsToAnotherUser() {
        when(users.findFirstByGoogleIdAndIdNot("g", "u1")).thenReturn(Optional.of(user("u2", null, null)));
        assertThatThrownBy(() -> service.linkProviderToUser("u1", OAuthProvider.GOOGLE, "g"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).isEqualTo("PROVIDER_ALREADY_LINKED");
                });
    }

    @Test
    void linkProviderToUserSetsField() {
        User u = user("u1", "a@b.com", "hash");
        when(users.findFirstByNaverIdAndIdNot("n", "u1")).thenReturn(Optional.empty());
        when(users.findById("u1")).thenReturn(Optional.of(u));
        service.linkProviderToUser("u1", OAuthProvider.NAVER, "n");
        assertThat(u.getNaverId()).isEqualTo("n");
        verify(users).save(u);
    }
}
