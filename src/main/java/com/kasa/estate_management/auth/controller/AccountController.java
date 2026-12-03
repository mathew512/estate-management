package com.kasa.estate_management.auth.controller;

import com.kasa.estate_management.auth.dto.UserAdminDtos.ChangePasswordRequest;
import com.kasa.estate_management.auth.dto.UserAdminDtos.TokenResponse;
import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.auth.service.JwtService;
import com.kasa.estate_management.auth.service.UserAdminService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/account")
public class AccountController {

    private final UserAdminService userAdminService;
    private final JwtService jwtService;

    public AccountController(UserAdminService userAdminService, JwtService jwtService) {
        this.userAdminService = userAdminService;
        this.jwtService = jwtService;
    }

    /** Changes the caller's own password. Every other login ends; the response carries a fresh token for this one. */
    @PostMapping("/password")
    public TokenResponse changePassword(@Valid @RequestBody ChangePasswordRequest request,
                                        @AuthenticationPrincipal User user) {
        User updated = userAdminService.changeOwnPassword(user, request.currentPassword(), request.newPassword());
        return new TokenResponse(jwtService.generateToken(updated));
    }
}
