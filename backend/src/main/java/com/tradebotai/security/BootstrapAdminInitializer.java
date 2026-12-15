package com.tradebotai.security;

import com.tradebotai.config.TradeBotProperties;
import com.tradebotai.persistence.entity.AppUserEntity;
import com.tradebotai.persistence.repo.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Seeds the initial owner account only when app_user is empty and
 * TRADEBOT_ADMIN_PASSWORD is supplied via environment configuration.
 */
@Component
public class BootstrapAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminInitializer.class);

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final TradeBotProperties properties;

    public BootstrapAdminInitializer(
            AppUserRepository appUserRepository,
            PasswordEncoder passwordEncoder,
            TradeBotProperties properties
    ) {
        this.appUserRepository = appUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (appUserRepository.count() > 0) {
            return;
        }
        String username = properties.auth() != null && properties.auth().bootstrapUsername() != null
                ? properties.auth().bootstrapUsername().trim()
                : "admin";
        String rawPassword = properties.auth() != null ? properties.auth().bootstrapPassword() : null;
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalStateException(
                    "No users exist in app_user and TRADEBOT_ADMIN_PASSWORD is not set. " +
                    "Set TRADEBOT_ADMIN_PASSWORD in environment before first startup."
            );
        }
        AppUserEntity admin = new AppUserEntity();
        admin.setId(UUID.randomUUID());
        admin.setUsername(username);
        admin.setPasswordHash(passwordEncoder.encode(rawPassword));
        admin.setRole("OWNER");
        admin.setEnabled(true);
        admin.setCreatedAt(Instant.now());
        appUserRepository.save(admin);
        log.info("Initialized initial OWNER account '{}'", username);
    }
}
