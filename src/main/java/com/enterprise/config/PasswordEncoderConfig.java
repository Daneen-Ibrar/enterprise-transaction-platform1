package com.enterprise.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
public class PasswordEncoderConfig {

    private static final Logger log = LoggerFactory.getLogger(PasswordEncoderConfig.class);

    @Bean
    public PasswordEncoder passwordEncoder() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

        // ✅ Self-test: does the encoder work inside the Spring context?
        String testHash = "$2a$10$fGahfbvGtjQtoYoOWakWXe4JgmQrVlxIbnxuE8zpJ5bNJJ2PcpAS2";
        boolean matches = encoder.matches("password123", testHash);
        log.info("🔐 BCrypt self-test: matches('password123', hash) = {}", matches);

        if (!matches) {
            log.error("❌ BCrypt self-test FAILED — encoder is not working as expected");
            String freshHash = encoder.encode("password123");
            log.error("   Fresh hash of 'password123': {}", freshHash);
        } else {
            log.info("✅ BCrypt self-test PASSED — encoder works correctly");
        }

        return encoder;
    }
}