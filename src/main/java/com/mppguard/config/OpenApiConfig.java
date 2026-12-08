package com.mppguard.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI mppGuardOpenApi() {
        return new OpenAPI().info(new Info()
                .title("MPP Guard API")
                .version("v1")
                .description("""
                        Reliability and resilience testing for machine payment workflows.

                        Creates are idempotent: every POST /api/v1/payment-operations requires an
                        Idempotency-Key header. Repeating a request with the same key and payload
                        replays the original operation; reusing a key with a different payload is
                        rejected with 422.
                        """)
                .license(new License().name("MIT")));
    }
}
