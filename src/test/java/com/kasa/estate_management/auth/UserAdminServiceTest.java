package com.kasa.estate_management.auth;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.auth.repository.UserRepository;
import com.kasa.estate_management.auth.service.UserAdminService;
import com.kasa.estate_management.auth.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UserAdminServiceTest {

    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final UserService userService = mock(UserService.class);
    private final AuditService audit = mock(AuditService.class);
    private final UserAdminService service = new UserAdminService(users, encoder, userService, audit);

    @BeforeEach
    void saveReturnsWhatItIsGiven() {
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void youCannotDeactivateYourOwnAccount() {
        User admin = user(Role.ADMIN);
        User other = user(Role.ADMIN);
        willFind(admin);
        when(users.findByRoleAndActiveTrueOrderByIdAsc(Role.ADMIN)).thenReturn(List.of(admin, other));

        assertThatThrownBy(() -> service.setActive(admin, admin.getId(), false))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("own account");

        assertThat(admin.isActive()).isTrue();
        verifyNoInteractions(audit);
    }

    @Test
    void theLastActiveAdministratorCannotBeDeactivated() {
        User target = user(Role.ADMIN);
        User actor = user(Role.ADMIN);
        willFind(target);
        when(users.findByRoleAndActiveTrueOrderByIdAsc(Role.ADMIN)).thenReturn(List.of(target));

        assertThatThrownBy(() -> service.setActive(actor, target.getId(), false))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("last active administrator");

        assertThat(target.isActive()).isTrue();
        assertThat(target.getTokenVersion()).isZero();
    }

    @Test
    void anAdministratorCanBeDeactivatedWhileAnotherRemains() {
        User target = user(Role.ADMIN);
        User other = user(Role.ADMIN);
        User actor = user(Role.ADMIN);
        willFind(target);
        when(users.findByRoleAndActiveTrueOrderByIdAsc(Role.ADMIN)).thenReturn(List.of(target, other));

        User result = service.setActive(actor, target.getId(), false);

        assertThat(result.isActive()).isFalse();
        assertThat(result.getTokenVersion()).isEqualTo(1);
        verify(audit).record(eq(AuditAction.USER_DEACTIVATED), eq("USER"), eq(target.getId()), anyString());
    }

    @Test
    void reactivatingAlsoRaisesTheTokenVersion() {
        User target = user(Role.CARETAKER);
        target.setActive(false);
        willFind(target);

        User result = service.setActive(user(Role.ADMIN), target.getId(), true);

        assertThat(result.isActive()).isTrue();
        assertThat(result.getTokenVersion()).isEqualTo(1);
        verify(audit).record(eq(AuditAction.USER_REACTIVATED), eq("USER"), eq(target.getId()), anyString());
    }

    @Test
    void tenantLoginsAreNotManagedHere() {
        User tenant = user(Role.TENANT);
        willFind(tenant);

        assertThatThrownBy(() -> service.setActive(user(Role.ADMIN), tenant.getId(), false))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("tenant record");
        assertThatThrownBy(() -> service.resetPassword(user(Role.ADMIN), tenant.getId(), "a-long-password-1"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("SMS");

        assertThat(tenant.isActive()).isTrue();
    }

    @Test
    void doesNothingWhenTheAccountIsAlreadyInTheRequestedState() {
        User target = user(Role.CARETAKER);
        willFind(target);

        User result = service.setActive(user(Role.ADMIN), target.getId(), true);

        assertThat(result.getTokenVersion()).isZero();
        verify(users, never()).save(any(User.class));
        verifyNoInteractions(audit);
    }

    @Test
    void youCannotResetYourOwnPasswordThisWay() {
        User admin = user(Role.ADMIN);
        willFind(admin);

        assertThatThrownBy(() -> service.resetPassword(admin, admin.getId(), "a-long-password-1"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Account page");

        assertThat(admin.getPasswordHash()).isEqualTo("hash");
    }

    @Test
    void aResetPasswordMustHaveTwelveCharacters() {
        User target = user(Role.CARETAKER);
        willFind(target);

        assertThatThrownBy(() -> service.resetPassword(user(Role.ADMIN), target.getId(), "short-pass1"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("at least 12");

        assertThat(target.getPasswordHash()).isEqualTo("hash");
    }

    @Test
    void aResetEncodesTheNewPasswordAndEndsOldLogins() {
        User target = user(Role.CARETAKER);
        willFind(target);
        when(encoder.encode("a-long-password-1")).thenReturn("encoded");

        User result = service.resetPassword(user(Role.ADMIN), target.getId(), "a-long-password-1");

        assertThat(result.getPasswordHash()).isEqualTo("encoded");
        assertThat(result.getTokenVersion()).isEqualTo(1);
        verify(audit).record(eq(AuditAction.USER_PASSWORD_RESET_BY_ADMIN), eq("USER"), eq(target.getId()), anyString());
    }

    @Test
    void staffAccountsCannotBeGivenTheTenantRole() {
        assertThatThrownBy(() -> service.createStaff("Some One", "a@example.com", null, "a-long-password-1", Role.TENANT))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Tenants screen");

        verifyNoInteractions(userService);
    }

    @Test
    void staffPasswordsNeedTwelveCharacters() {
        assertThatThrownBy(() -> service.createStaff("Some One", "a@example.com", null, "short-pass1", Role.ACCOUNTANT))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("at least 12");

        verifyNoInteractions(userService);
    }

    @Test
    void changingYourPasswordNeedsTheRightCurrentOne() {
        User caretaker = user(Role.CARETAKER);
        willFind(caretaker);
        when(encoder.matches("wrong-password", "hash")).thenReturn(false);

        assertThatThrownBy(() -> service.changeOwnPassword(caretaker, "wrong-password", "a-brand-new-password"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("current password is incorrect");

        assertThat(caretaker.getPasswordHash()).isEqualTo("hash");
        verifyNoInteractions(audit);
    }

    @Test
    void theNewPasswordMustDifferFromTheCurrentOne() {
        User caretaker = user(Role.CARETAKER);
        willFind(caretaker);
        when(encoder.matches("old-password-123", "hash")).thenReturn(true);

        assertThatThrownBy(() -> service.changeOwnPassword(caretaker, "old-password-123", "old-password-123"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("different");

        assertThat(caretaker.getTokenVersion()).isZero();
    }

    @Test
    void aChangeEndsOldLoginsAndSavesTheNewHash() {
        User caretaker = user(Role.CARETAKER);
        willFind(caretaker);
        when(encoder.matches("old-password-123", "hash")).thenReturn(true);
        when(encoder.matches("a-brand-new-password", "hash")).thenReturn(false);
        when(encoder.encode("a-brand-new-password")).thenReturn("new-hash");

        User result = service.changeOwnPassword(caretaker, "old-password-123", "a-brand-new-password");

        assertThat(result.getPasswordHash()).isEqualTo("new-hash");
        assertThat(result.getTokenVersion()).isEqualTo(1);
        verify(audit).record(eq(AuditAction.USER_PASSWORD_CHANGED), eq("USER"), eq(caretaker.getId()), anyString());
    }

    private User user(Role role) {
        return User.builder()
            .id(UUID.randomUUID())
            .fullName("Test " + role)
            .email(role.name().toLowerCase() + "-" + UUID.randomUUID() + "@example.com")
            .passwordHash("hash")
            .role(role)
            .build();
    }

    private void willFind(User user) {
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        when(users.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
    }
}
