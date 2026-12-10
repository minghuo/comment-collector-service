package com.sysj.collector.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CollectorDefaultsEnvironmentPostProcessorTest {

    @Test
    @DisplayName("未覆盖时落到 CollectorDefaults；显式属性优先")
    void defaultsRegisteredWithLowestPrecedence() {
        MockEnvironment env = new MockEnvironment();
        env.setProperty("collector.task.consumer-threads", "8");

        new CollectorDefaultsEnvironmentPostProcessor()
                .postProcessEnvironment(env, new SpringApplication());

        assertTrue(env.getPropertySources().contains(
                CollectorDefaultsEnvironmentPostProcessor.PROPERTY_SOURCE_NAME));
        assertEquals(8, env.getProperty("collector.task.consumer-threads", Integer.class));
        assertEquals(CollectorDefaults.QUEUE_CAPACITY,
                env.getProperty("collector.task.queue-capacity", Integer.class));
        assertEquals(CollectorDefaults.CIRCUIT_ENABLED,
                env.getProperty("collector.circuit.enabled", Boolean.class));
    }
}
