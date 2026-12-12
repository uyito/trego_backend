package com.trego.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trego.dto.ApiResponse;
import com.trego.service.PremiumAccessService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** Enforces {@link PremiumRequired}. Fails closed: if access cannot be checked, the request is refused. */
public class PremiumGateInterceptor implements HandlerInterceptor {

    private final ObjectProvider<PremiumAccessService> premiumAccess;
    private final ObjectMapper objectMapper;

    public PremiumGateInterceptor(ObjectProvider<PremiumAccessService> premiumAccess, ObjectMapper objectMapper) {
        this.premiumAccess = premiumAccess;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        boolean gated = method.hasMethodAnnotation(PremiumRequired.class)
                || method.getBeanType().isAnnotationPresent(PremiumRequired.class);
        if (!gated) {
            return true;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof FirebaseUserPrincipal principal)) {
            return deny(response, HttpServletResponse.SC_UNAUTHORIZED, "Authentication required", "AUTH_REQUIRED");
        }
        PremiumAccessService service = premiumAccess.getIfAvailable();
        if (service == null || !service.hasPremium(principal.getUser())) {
            return deny(response, HttpServletResponse.SC_FORBIDDEN, "Premium subscription required", "PREMIUM_REQUIRED");
        }
        return true;
    }

    private boolean deny(HttpServletResponse response, int status, String message, String code) throws Exception {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), ApiResponse.error(message, code));
        return false;
    }
}
