package com.trego.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Put on a controller class or handler method to require premium access (an active
 * Individual Premium subscription, membership of a club with an active Club plan, or an
 * admin). Non-premium callers get 403 with error code PREMIUM_REQUIRED.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface PremiumRequired {
}
