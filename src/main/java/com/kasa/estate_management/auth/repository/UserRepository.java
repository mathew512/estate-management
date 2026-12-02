package com.kasa.estate_management.auth.repository;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.auth.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    List<User> findByActiveTrueAndRoleInOrderByFullNameAsc(Collection<Role> roles);
}
