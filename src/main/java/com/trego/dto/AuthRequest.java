package com.trego.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Email;

public class AuthRequest {
    
    /**
     * Firebase ID token from the app's Firebase sign-in (email/password, Google or Apple).
     * The server never checks passwords itself: Firebase does, and this token proves it.
     */
    @JsonProperty("idToken")
    private String idToken;

    @JsonProperty("provider")
    private String provider;

    /** Accepted for backwards compatibility but never trusted on its own. */
    @JsonProperty("email")
    @Email(message = "Please provide a valid email address")
    private String email;
    
    /** Ignored: a password alone can't be verified here. Kept so old clients get a clear 401, not a 400. */
    @JsonProperty("password")
    private String password;
    
    public AuthRequest() {}
    
    public AuthRequest(String email, String password) {
        this.email = email;
        this.password = password;
    }
    
    // Getters and Setters
    public String getIdToken() {
        return idToken;
    }

    public void setIdToken(String idToken) {
        this.idToken = idToken;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getEmail() {
        return email;
    }
    
    public void setEmail(String email) {
        this.email = email;
    }
    
    public String getPassword() {
        return password;
    }
    
    public void setPassword(String password) {
        this.password = password;
    }
}