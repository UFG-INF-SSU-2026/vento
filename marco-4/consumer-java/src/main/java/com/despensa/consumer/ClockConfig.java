package com.despensa.consumer;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ClockConfig {

    /** One clock for the whole backend, so tests can replace it. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
