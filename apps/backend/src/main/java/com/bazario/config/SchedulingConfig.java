package com.bazario.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on {@code @Scheduled}. Needed by the outbox relay (#25) and by the
 * consumer-lag logger (#27); nothing else in the app polls.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
