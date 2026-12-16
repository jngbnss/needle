package com.needle.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;

import java.util.Map;

@Configuration
public class PasswordConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        String currentId = "pbkdf2-sha256-600k";
        var current = new Pbkdf2PasswordEncoder("", 16, 600_000,
                Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);
        var previous = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
        var encoder = new DelegatingPasswordEncoder(currentId, Map.of(
                currentId, current,
                "pbkdf2@SpringSecurity_v5_8", previous
        ));
        // Preserve compatibility with hashes produced by our earlier unprefixed config.
        encoder.setDefaultPasswordEncoderForMatches(previous);
        return encoder;
    }
}
