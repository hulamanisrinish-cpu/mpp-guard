package com.mppguard.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Serves the static dashboard.
 *
 * <p>The dashboard is plain HTML/CSS/JavaScript under
 * {@code src/main/resources/static/dashboard}. It is entirely separate from the
 * API and business logic: it only consumes the same public endpoints, which
 * keeps the UI replaceable and prevents view concerns leaking into services.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/", "/dashboard/index.html");
        registry.addRedirectViewController("/dashboard", "/dashboard/index.html");
        registry.addRedirectViewController("/dashboard/", "/dashboard/index.html");
    }
}
