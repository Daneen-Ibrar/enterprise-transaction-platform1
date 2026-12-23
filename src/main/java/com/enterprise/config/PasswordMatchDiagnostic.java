package com.enterprise.config;

import com.enterprise.identity.UserRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@Order(999) // Run AFTER TestUserInitializer
public class PasswordMatchDiagnostic implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public PasswordMatchDiagnostic(UserRepository userRepository,
                                   PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        System.out.println("================================");
        System.out.println("=== PASSWORD MATCH DIAGNOSTIC ===");
        System.out.println("================================");
        System.out.println("Encoder bean class: " + passwordEncoder.getClass().getName());

        userRepository.findByEmail("admin@test.com").ifPresent(user -> {
            String dbHash = user.getPasswordHash();
            System.out.println("DB hash (from JPA): " + dbHash);
            System.out.println("DB hash length: " + dbHash.length());
            System.out.println("matches('password123', dbHash) = " + passwordEncoder.matches("password123", dbHash));
            System.out.println("matches('password',    dbHash) = " + passwordEncoder.matches("password", dbHash));
            System.out.println("matches('',            dbHash) = " + passwordEncoder.matches("", dbHash));
            System.out.println("matches('null',        dbHash) = " + passwordEncoder.matches("null", dbHash));
        });
        System.out.println("================================");
    }
}