package com.kasa.estate_management.auth.service;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.auth.repository.UserRepository;
import com.kasa.estate_management.security.SecurityEventService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final SecurityEventService securityEvents;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       AuditService auditService, SecurityEventService securityEvents) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.securityEvents = securityEvents;
    }

    @Transactional
    public User registerUser(String fullName, String email, String phoneNumber, String rawPassword, Role role) {
        if (userRepository.existsByEmail(email)) {
            throw new IllegalArgumentException("Email already registered: " + email);
        }

        User user = User.builder()
            .fullName(fullName)
            .email(email)
            .phoneNumber(phoneNumber)
            .passwordHash(passwordEncoder.encode(rawPassword))
            .role(role)
            .active(true)
            .build();

        User saved = userRepository.save(user);
        // The new account is the record (its id is stored); its email is never written to the log.
        auditService.record(AuditAction.USER_CREATED, "USER", saved.getId(), "Created " + role + " account");
        return saved;
    }

    public User getById(UUID id) {
        return userRepository.findById(id)
            .orElseThrow(() -> new IllegalArgumentException("User not found: " + id));
    }

    /**
     * Checks a login. Every failure is written to the security log (which holds the typed email and the
     * address for a limited time). The permanent audit log gets an entry only when the account is real,
     * and it holds the account's id, never an email or an address.
     */
    public User authenticate(String email, String rawPassword, String ip) {
        Optional<User> found = userRepository.findByEmail(email);

        if (found.isEmpty()) {
            securityEvents.record("LOGIN_FAILED", email, ip, "Unknown email");
            throw new IllegalArgumentException("Invalid email or password");
        }

        User user = found.get();

        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            securityEvents.record("LOGIN_FAILED", email, ip, "Wrong password");
            auditService.recordBestEffortAs(user.getId(), user.getRole().name(), AuditAction.LOGIN_FAILED,
                "USER", user.getId(), "Login failed: wrong password");
            throw new IllegalArgumentException("Invalid email or password");
        }

        if (!user.isActive()) {
            securityEvents.record("LOGIN_FAILED", email, ip, "Account disabled");
            auditService.recordBestEffortAs(user.getId(), user.getRole().name(), AuditAction.LOGIN_FAILED,
                "USER", user.getId(), "Login refused: account disabled");
            throw new IllegalArgumentException("Account is disabled");
        }

        auditService.recordBestEffortAs(user.getId(), user.getRole().name(), AuditAction.LOGIN_SUCCESS,
            "USER", user.getId(), "Logged in");
        return user;
    }
}
