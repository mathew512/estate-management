package com.kasa.estate_management.auth.service;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.auth.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Account management for administrators, and password changes for everyone. */
@Service
public class UserAdminService {

    static final int STAFF_MIN_PASSWORD = 12;
    static final int TENANT_MIN_PASSWORD = 8;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserService userService;
    private final AuditService auditService;

    public UserAdminService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                            UserService userService, AuditService auditService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.userService = userService;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<User> listStaff() {
        return userRepository.findByRoleNotOrderByFullNameAsc(Role.TENANT);
    }

    @Transactional
    public User createStaff(String fullName, String email, String phoneNumber, String password, Role role) {
        if (role == Role.TENANT) {
            throw new IllegalArgumentException("Tenant logins are created from the Tenants screen");
        }
        requireLength(password, STAFF_MIN_PASSWORD);

        String phone = (phoneNumber == null || phoneNumber.isBlank()) ? null : phoneNumber.trim();
        return userService.registerUser(fullName.trim(), email.trim(), phone, password, role);
    }

    @Transactional
    public User setActive(User actor, UUID targetId, boolean active) {
        User peek = userRepository.findById(targetId)
            .orElseThrow(() -> new IllegalArgumentException("User not found: " + targetId));
        if (peek.getRole() == Role.TENANT) {
            throw new IllegalArgumentException("Tenant logins are managed from the tenant record");
        }

        // The active administrators are locked first, in a fixed order, so two administrators
        // deactivating each other at the same moment cannot leave the system with none.
        List<User> admins = peek.getRole() == Role.ADMIN
            ? userRepository.findByRoleAndActiveTrueOrderByIdAsc(Role.ADMIN)
            : List.of();
        User target = userRepository.findByIdForUpdate(targetId)
            .orElseThrow(() -> new IllegalArgumentException("User not found: " + targetId));

        if (!active && target.getId().equals(actor.getId())) {
            throw new IllegalArgumentException("You cannot deactivate your own account");
        }
        if (target.isActive() == active) {
            return target;
        }
        if (!active && target.getRole() == Role.ADMIN) {
            boolean anotherActiveAdmin = admins.stream().anyMatch(a -> !a.getId().equals(target.getId()));
            if (!anotherActiveAdmin) {
                throw new IllegalArgumentException("The last active administrator cannot be deactivated");
            }
        }

        target.setActive(active);
        target.setTokenVersion(target.getTokenVersion() + 1); // old logins stay dead, even after reactivation
        User saved = userRepository.save(target);

        auditService.record(active ? AuditAction.USER_REACTIVATED : AuditAction.USER_DEACTIVATED,
            "USER", saved.getId(),
            (active ? "Reactivated" : "Deactivated") + " the account of " + saved.getEmail());
        return saved;
    }

    @Transactional
    public User resetPassword(User actor, UUID targetId, String newPassword) {
        User target = userRepository.findByIdForUpdate(targetId)
            .orElseThrow(() -> new IllegalArgumentException("User not found: " + targetId));

        if (target.getRole() == Role.TENANT) {
            throw new IllegalArgumentException("Tenants reset their password by SMS");
        }
        if (target.getId().equals(actor.getId())) {
            throw new IllegalArgumentException("Use Change password on the Account page for your own account");
        }
        requireLength(newPassword, STAFF_MIN_PASSWORD);

        target.setPasswordHash(passwordEncoder.encode(newPassword));
        target.setTokenVersion(target.getTokenVersion() + 1);
        User saved = userRepository.save(target);

        auditService.record(AuditAction.USER_PASSWORD_RESET_BY_ADMIN, "USER", saved.getId(),
            "Reset the password of " + saved.getEmail());
        return saved;
    }

    /** Returns the updated user; the caller issues a fresh token for it, so this device stays logged in. */
    @Transactional
    public User changeOwnPassword(User principal, String currentPassword, String newPassword) {
        User user = userRepository.findByIdForUpdate(principal.getId())
            .orElseThrow(() -> new IllegalArgumentException("User not found"));

        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new IllegalArgumentException("Your current password is incorrect");
        }
        requireLength(newPassword, user.getRole() == Role.TENANT ? TENANT_MIN_PASSWORD : STAFF_MIN_PASSWORD);
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new IllegalArgumentException("The new password must be different from the current one");
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setTokenVersion(user.getTokenVersion() + 1);
        User saved = userRepository.save(user);

        auditService.record(AuditAction.USER_PASSWORD_CHANGED, "USER", saved.getId(),
            saved.getEmail() + " changed their own password");
        return saved;
    }

    private static void requireLength(String password, int minimum) {
        if (password == null || password.length() < minimum) {
            throw new IllegalArgumentException("Password must be at least " + minimum + " characters");
        }
    }
}
