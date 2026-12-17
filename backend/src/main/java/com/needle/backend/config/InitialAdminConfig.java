package com.needle.backend.config;

import com.needle.backend.domain.user.InitialAdminService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.bootstrap-admin.enabled", havingValue = "true")
public class InitialAdminConfig implements ApplicationRunner {
    private final InitialAdminService service;
    private final String name;
    private final String email;
    private final String password;

    public InitialAdminConfig(InitialAdminService service,
            @Value("${BOOTSTRAP_ADMIN_NAME:}") String name,
            @Value("${BOOTSTRAP_ADMIN_EMAIL:}") String email,
            @Value("${BOOTSTRAP_ADMIN_PASSWORD:}") String password) {
        this.service = service;
        this.name = name;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        service.createIfAbsent(name, email, password);
    }
}
