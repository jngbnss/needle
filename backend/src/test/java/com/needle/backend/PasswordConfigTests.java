package com.needle.backend;

import com.needle.backend.config.PasswordConfig;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;

class PasswordConfigTests {
    @Test
    void newHashesHaveAnAlgorithmVersionAndExistingHashesStillMatch() {
        var encoder = new PasswordConfig().passwordEncoder();
        String password = "한글😀-test-password";
        String current = encoder.encode(password);
        assertTrue(current.startsWith("{pbkdf2-sha256-600k}"));
        assertTrue(encoder.matches(password, current));
        assertFalse(encoder.matches("wrong-password", current));

        String legacy = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode(password);
        assertTrue(encoder.matches(password, legacy));
        assertFalse(encoder.matches("wrong-password", legacy));
    }
}
