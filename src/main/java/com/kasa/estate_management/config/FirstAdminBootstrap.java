package com.kasa.estate_management.config;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.auth.repository.UserRepository;
import com.kasa.estate_management.auth.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Creates the very first administrator on an empty database, so a fresh deployment can be logged
 * into. It does nothing once any user exists, or when the two variables are not set.
 */
@Component
public class FirstAdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FirstAdminBootstrap.class);

    private final UserRepository userRepository;
    private final UserService userService;
    private final String email;
    private final String password;

    public FirstAdminBootstrap(UserRepository userRepository,
                               UserService userService,
                               @Value("${bootstrap.admin.email:}") String email,
                               @Value("${bootstrap.admin.password:}") String password) {
        this.userRepository = userRepository;
        this.userService = userService;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank()) {
            return;
        }
        if (userRepository.count() > 0) {
            return;
        }
        if (password.length() < 12) {
            throw new IllegalStateException("BOOTSTRAP_ADMIN_PASSWORD must be at least 12 characters");
        }

        userService.registerUser("Administrator", email.trim(), null, password, Role.ADMIN);
        log.info("Created the first administrator account. Remove the BOOTSTRAP_ADMIN_* settings now.");
    }
}
