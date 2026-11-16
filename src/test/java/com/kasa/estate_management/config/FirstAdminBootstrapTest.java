package com.kasa.estate_management.config;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.auth.repository.UserRepository;
import com.kasa.estate_management.auth.service.UserService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FirstAdminBootstrapTest {

    private final UserRepository users = mock(UserRepository.class);
    private final UserService service = mock(UserService.class);

    @Test
    void createsTheFirstAdminWhenThereAreNoUsers() {
        when(users.count()).thenReturn(0L);

        new FirstAdminBootstrap(users, service, "boss@example.com", "a-long-password-1").run(null);

        verify(service).registerUser("Administrator", "boss@example.com", null, "a-long-password-1", Role.ADMIN);
    }

    @Test
    void doesNothingOnceAnyUserExists() {
        when(users.count()).thenReturn(1L);

        new FirstAdminBootstrap(users, service, "boss@example.com", "a-long-password-1").run(null);

        verifyNoInteractions(service);
    }

    @Test
    void doesNothingWhenNotConfigured() {
        new FirstAdminBootstrap(users, service, "", "").run(null);

        verifyNoInteractions(users, service);
    }

    @Test
    void refusesAShortPassword() {
        when(users.count()).thenReturn(0L);

        assertThatThrownBy(() -> new FirstAdminBootstrap(users, service, "boss@example.com", "short").run(null))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("at least 12 characters");

        verifyNoInteractions(service);
    }
}
