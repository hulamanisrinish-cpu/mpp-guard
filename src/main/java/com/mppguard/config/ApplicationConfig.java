package com.mppguard.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(MppGuardProperties.class)
public class ApplicationConfig {

    /**
     * All time-dependent behaviour (expiry, backoff scheduling, timestamps) reads
     * from this bean instead of calling {@code Instant.now()} directly, so tests
     * can move time without sleeping.
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Explicit transaction boundaries for the idempotency claim path.
     *
     * <p>The claim must fail in a transaction that is allowed to abort, and the
     * recovery read must then run in a genuinely new one; a
     * {@code TransactionTemplate} makes that boundary visible in the code
     * instead of hiding it behind proxy interception.
     */
    @Bean
    public TransactionTemplate transactionTemplate(PlatformTransactionManager transactionManager) {
        return new TransactionTemplate(transactionManager);
    }
}
