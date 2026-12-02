package us.dateplanner.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.repository.UserRepository;

class AdminSeedRunnerTest {

    private final UserRepository users = mock(UserRepository.class);

    @Test
    void 환경변수가_하나라도_없으면_아무것도_만들지_않는다() {
        new AdminSeedRunner(users, "a@x.com", "pw", "", "pw2").run(null);
        new AdminSeedRunner(users, "", "pw", "p@x.com", "pw2").run(null);

        verify(users, never()).save(any());
        verify(users, never()).findByEmail(any());
    }

    @Test
    void 두_계정을_BCrypt로_만들고_읽기전용_플래그를_구분한다() {
        when(users.findByEmail(any())).thenReturn(Optional.empty());

        new AdminSeedRunner(users, "boss@x.com", "pw-1", "pub@x.com", "pw-2").run(null);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users, times(2)).save(saved.capture());
        User admin = saved.getAllValues().get(0);
        User pub = saved.getAllValues().get(1);
        assertThat(admin.getEmail()).isEqualTo("boss@x.com");
        assertThat(admin.getNickname()).isEqualTo("boss");
        assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
        assertThat(admin.getAdminReadOnly()).isFalse();
        assertThat(admin.getEmailVerified()).isTrue();
        assertThat(new BCryptPasswordEncoder().matches("pw-1", admin.getPassword())).isTrue();
        assertThat(admin.getPassword()).doesNotContain("pw-1");
        assertThat(pub.getAdminReadOnly()).isTrue();
        assertThat(new BCryptPasswordEncoder().matches("pw-2", pub.getPassword())).isTrue();
    }

    @Test
    void 이미_있는_계정은_건너뛴다() {
        when(users.findByEmail("boss@x.com")).thenReturn(Optional.of(new User()));
        when(users.findByEmail("pub@x.com")).thenReturn(Optional.empty());

        new AdminSeedRunner(users, "boss@x.com", "pw-1", "pub@x.com", "pw-2").run(null);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users, times(1)).save(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("pub@x.com");
    }
}
