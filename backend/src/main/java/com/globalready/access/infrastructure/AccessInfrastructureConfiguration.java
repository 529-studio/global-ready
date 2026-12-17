package com.globalready.access.infrastructure;

import java.security.SecureRandom;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the cryptographically secure random source for token generation.
 * Tests override the {@code TokenGenerator} bean with a deterministic double;
 * the {@link SecureRandom} itself is never replaced in production.
 */
@Configuration(proxyBeanMethods = false)
public class AccessInfrastructureConfiguration {

    @Bean
    SecureRandom secureRandom() {
        return new SecureRandom();
    }
}
