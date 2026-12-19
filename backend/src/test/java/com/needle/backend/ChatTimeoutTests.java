package com.needle.backend;

import com.needle.backend.domain.chat.AiChatClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

// 서버·네트워크 없이 설정 값이 실제 HTTP 클라이언트에 반영되는지 확인한다.
class ChatTimeoutTests {
    @Test
    void defaultTimeoutAllowsAiPreparationAndFinishesBeforeFrontendTimeout() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yaml"));
        Properties properties = yaml.getObject();
        assertNotNull(properties);
        String setting = properties.getProperty("ai.timeout-seconds");
        assertNotNull(setting);
        String seconds = new MockEnvironment().resolveRequiredPlaceholders(setting);

        Duration configured = readTimeout(Map.of("ai.timeout-seconds", seconds));
        assertTrue(configured.compareTo(Duration.ofSeconds(600 + 240)) > 0);
        assertTrue(configured.compareTo(Duration.ofSeconds(900)) < 0);
        // YAML이 없는 환경에서도 생성자 기본값은 같은 정책을 사용한다.
        assertEquals(configured, readTimeout(Map.of()));
    }

    @Test
    void timeoutCanBeOverriddenForAnotherEnvironment() {
        assertEquals(Duration.ofSeconds(60), readTimeout(Map.of("ai.timeout-seconds", "60")));
    }

    private Duration readTimeout(Map<String, Object> settings) {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources()
                    .addFirst(new MapPropertySource("chat-test", settings));
            context.register(AiChatClient.class);
            context.refresh();
            AiChatClient client = context.getBean(AiChatClient.class);
            Object restClient = ReflectionTestUtils.getField(client, "restClient");
            assertNotNull(restClient);
            Object factory = ReflectionTestUtils.getField(restClient, "clientRequestFactory");
            assertNotNull(factory);
            return (Duration) ReflectionTestUtils.getField(factory, "readTimeout");
        }
    }
}
