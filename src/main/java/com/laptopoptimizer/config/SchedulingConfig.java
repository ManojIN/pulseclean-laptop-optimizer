package com.laptopoptimizer.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "optimizer", name = "enable-scheduler", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
