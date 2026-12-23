package com.enterprise.config;

import com.enterprise.identity.DatabaseUserDetailsService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
public class ExplicitAuthenticationConfig {

    @Bean
    public DaoAuthenticationProvider daoAuthenticationProvider(
            DatabaseUserDetailsService userDetailsService,
            PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        provider.setHideUserNotFoundExceptions(true);

        // ✅ Diagnostic: verify at bean-construction time
        org.slf4j.LoggerFactory.getLogger(ExplicitAuthenticationConfig.class)
                .info("🔐 DaoAuthenticationProvider built with encoder: {}",
                        passwordEncoder.getClass().getName());

        return provider;
    }
}