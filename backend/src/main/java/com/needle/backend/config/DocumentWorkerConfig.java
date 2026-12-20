package com.needle.backend.config;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
@Configuration @EnableScheduling
@ConditionalOnProperty(name="app.document-worker.enabled",havingValue="true",matchIfMissing=true)
public class DocumentWorkerConfig {}
