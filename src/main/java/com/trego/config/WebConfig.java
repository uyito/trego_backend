package com.trego.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trego.security.PremiumGateInterceptor;
import com.trego.service.PremiumAccessService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final ObjectProvider<PremiumAccessService> premiumAccess;
    private final ObjectMapper objectMapper;

    public WebConfig(ObjectProvider<PremiumAccessService> premiumAccess, ObjectMapper objectMapper) {
        this.premiumAccess = premiumAccess;
        this.objectMapper = objectMapper;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new PremiumGateInterceptor(premiumAccess, objectMapper));
    }
}
