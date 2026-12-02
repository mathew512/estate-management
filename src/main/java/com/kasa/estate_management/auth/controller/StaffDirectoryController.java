package com.kasa.estate_management.auth.controller;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.auth.repository.UserRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/staff")
public class StaffDirectoryController {

    public record StaffMember(UUID id, String fullName, String email, Role role) {}

    // The same roles the complaint service accepts as an assignee.
    private static final List<Role> ASSIGNABLE = List.of(Role.ADMIN, Role.PROPERTY_MANAGER, Role.CARETAKER);

    private final UserRepository userRepository;

    public StaffDirectoryController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /** Active staff a complaint can be assigned to. Open to admins and managers only. */
    @GetMapping("/assignable")
    public List<StaffMember> assignable() {
        return userRepository.findByActiveTrueAndRoleInOrderByFullNameAsc(ASSIGNABLE).stream()
            .map(u -> new StaffMember(u.getId(), u.getFullName(), u.getEmail(), u.getRole()))
            .toList();
    }
}
