package com.kasa.estate_management.auth.controller;

import com.kasa.estate_management.auth.dto.UserAdminDtos.CreateStaffRequest;
import com.kasa.estate_management.auth.dto.UserAdminDtos.ResetPasswordRequest;
import com.kasa.estate_management.auth.dto.UserAdminDtos.SetActiveRequest;
import com.kasa.estate_management.auth.dto.UserAdminDtos.UserSummary;
import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.auth.service.UserAdminService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Administrator-only: the security rules end with "everything else is admin only", which covers this path. */
@RestController
@RequestMapping("/api/v1/users")
public class UserAdminController {

    private final UserAdminService userAdminService;

    public UserAdminController(UserAdminService userAdminService) {
        this.userAdminService = userAdminService;
    }

    /** Staff accounts. Tenant logins are managed from the tenant record. */
    @GetMapping
    public List<UserSummary> list() {
        return userAdminService.listStaff().stream().map(this::toSummary).toList();
    }

    @PostMapping
    public ResponseEntity<UserSummary> create(@Valid @RequestBody CreateStaffRequest request) {
        User user = userAdminService.createStaff(
            request.fullName(), request.email(), request.phoneNumber(), request.password(), request.role());
        return ResponseEntity.status(HttpStatus.CREATED).body(toSummary(user));
    }

    @PatchMapping("/{id}/active")
    public UserSummary setActive(@PathVariable("id") UUID id,
                                 @Valid @RequestBody SetActiveRequest request,
                                 @AuthenticationPrincipal User actor) {
        return toSummary(userAdminService.setActive(actor, id, request.active()));
    }

    @PostMapping("/{id}/password")
    public Map<String, String> resetPassword(@PathVariable("id") UUID id,
                                             @Valid @RequestBody ResetPasswordRequest request,
                                             @AuthenticationPrincipal User actor) {
        userAdminService.resetPassword(actor, id, request.newPassword());
        return Map.of("message", "Password reset. Give the new password to its owner in person.");
    }

    private UserSummary toSummary(User u) {
        return new UserSummary(u.getId(), u.getFullName(), u.getEmail(), u.getPhoneNumber(),
            u.getRole(), u.isActive(), u.getCreatedAt());
    }
}
