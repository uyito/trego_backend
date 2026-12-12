package com.trego.service;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;
import com.google.firebase.auth.UserRecord;
import com.trego.dto.AuthResponse;
import com.trego.dto.ProfileUpdateRequest;
import com.trego.dto.RegisterRequest;
import com.trego.model.BillingOwnerType;
import com.trego.model.BillingRecord;
import com.trego.model.Club;
import com.trego.model.User;
import com.trego.model.UserProfile;
import com.trego.repository.BillingRepository;
import com.trego.repository.ClubRepository;
import com.trego.repository.UserProfileRepository;
import com.trego.repository.UserRepository;
import com.trego.security.JwtUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

@Service
public class AuthService {
    
    private static final Logger logger = LoggerFactory.getLogger(AuthService.class);
    
    @Autowired
    private FirebaseAuth firebaseAuth;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private UserProfileRepository userProfileRepository;

    @Autowired
    private UsernameService usernameService;
    
    @Autowired
    private JwtUtil jwtUtil;
    
    @Autowired
    private EmailService emailService;

    @Autowired
    private BillingRepository billingRepository;

    @Autowired
    private ClubRepository clubRepository;

    @Autowired
    private AccountDeletionService accountDeletionService;
    
    public AuthResponse registerUser(RegisterRequest request) throws FirebaseAuthException, ExecutionException, InterruptedException {
        logger.info("Registering new user with email: {}", request.getEmail());
        
        // Refuse before creating anything if tokens can't be issued, so a retry doesn't hit "already exists".
        if (!jwtUtil.isSecretUsable()) {
            throw new IllegalStateException("JWT signing is disabled: JWT_SECRET is not configured");
        }

        // Check if user already exists
        if (userRepository.emailExists(request.getEmail())) {
            throw new IllegalArgumentException("User with this email already exists");
        }
        
        try {
            // Create user in Firebase
            UserRecord.CreateRequest firebaseRequest = new UserRecord.CreateRequest()
                    .setEmail(request.getEmail())
                    .setPassword(request.getPassword())
                    .setDisplayName(request.getFirstName() + " " + request.getLastName())
                    .setEmailVerified(false);
            
            UserRecord firebaseUser = firebaseAuth.createUser(firebaseRequest);
            logger.info("Firebase user created with UID: {}", firebaseUser.getUid());
            
            // Create user in our database
            User user = new User(firebaseUser.getUid());
            user.setEmail(request.getEmail());
            user.setFirstName(request.getFirstName());
            user.setLastName(request.getLastName());
            user.setPhoneNumber(request.getPhoneNumber());
            user.setEmailVerified(false);
            user.setActive(true);
            user.setProfileComplete(false);
            
            // Set trial period for new users (7 days free trial)
            user.setTrialEndDate(LocalDateTime.now().plusDays(7));
            
            User savedUser = userRepository.save(user);
            logger.info("User saved to database with ID: {}", savedUser.getId());
            
            // Create default user profile
            createDefaultUserProfile(savedUser.getId());
            
            // Generate JWT tokens
            String accessToken = jwtUtil.generateToken(savedUser.getId(), savedUser.getEmail(), "USER");
            String refreshToken = jwtUtil.generateRefreshToken(savedUser.getId());
            
            // Send verification email
            try {
                emailService.sendVerificationEmail(savedUser.getEmail(), savedUser.getFirstName(), generateVerificationCode(savedUser.getId()));
            } catch (Exception e) {
                logger.warn("Failed to send verification email to {}: {}", savedUser.getEmail(), e.getMessage());
            }
            
            AuthResponse response = AuthResponse.fromUserWithTokens(savedUser, accessToken, refreshToken, jwtUtil.getTokenExpirationTime());
            logger.info("User registration completed successfully for: {}", request.getEmail());
            
            return response;
            
        } catch (FirebaseAuthException e) {
            logger.error("Firebase error during user registration: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            logger.error("Unexpected error during user registration: {}", e.getMessage(), e);
            throw new RuntimeException("Registration failed: " + e.getMessage(), e);
        }
    }
    
    /**
     * Exchanges a Firebase ID token for Trego access and refresh tokens.
     * Firebase has already checked the password (or Google/Apple sign-in) on the device;
     * verifying the ID token here is what proves who the caller is.
     */
    public AuthResponse loginWithFirebaseToken(String idToken)
            throws FirebaseAuthException, ExecutionException, InterruptedException {
        FirebaseToken decoded = firebaseAuth.verifyIdToken(idToken);
        Optional<User> userOpt = syncFirebaseUser(decoded);
        if (userOpt.isEmpty()) {
            throw new IllegalArgumentException("User not found");
        }
        User user = userOpt.get();
        if (!user.isActive()) {
            throw new IllegalArgumentException("User account is disabled");
        }

        String accessToken = jwtUtil.generateToken(user.getId(), user.getEmail(), "USER");
        String refreshToken = jwtUtil.generateRefreshToken(user.getId());
        AuthResponse response = AuthResponse.fromUserWithTokens(user, accessToken, refreshToken, jwtUtil.getTokenExpirationTime());
        try {
            userProfileRepository.findByUserId(user.getId()).ifPresent(response::setProfile);
        } catch (Exception e) {
            logger.warn("Failed to load user profile for {}: {}", user.getId(), e.getMessage());
        }
        logger.info("Login successful for user {}", user.getId());
        return response;
    }

    /**
     * True if the user pays, or may be about to pay, for anything that deleting the account would
     * orphan: their own Individual plan, or a Club plan for a club they own. billing/* is the source
     * of truth. A plan set to cancel at period end still counts until that period ends, and so does
     * a Checkout session that could still be completed.
     */
    public boolean hasPaidPlan(String userId) {
        if (billingRepository.find(BillingOwnerType.USER, userId).map(AuthService::blocksDeletion).orElse(false)) {
            return true;
        }
        for (Club club : clubRepository.findByMember(userId)) {
            if (club.isOwner(userId) && billingRepository.find(BillingOwnerType.CLUB, club.getId())
                    .map(AuthService::blocksDeletion).orElse(false)) {
                return true;
            }
        }
        return false;
    }

    /** Stripe expires a Checkout session 24 hours after it is created (we never set a shorter expires_at). */
    static final Duration CHECKOUT_SESSION_LIFETIME = Duration.ofHours(24);

    /** Still billing, or an open Checkout that would create a subscription if completed. */
    static boolean blocksDeletion(BillingRecord record) {
        return stillBilling(record) || checkoutMayStillComplete(record, Instant.now());
    }

    /**
     * A recorded Checkout session that may still be completed. The record does not store when the
     * session was created, but it was written no later than updatedAt, so once updatedAt is more than
     * the session lifetime ago the session has certainly expired. Without updatedAt, assume it is open.
     */
    static boolean checkoutMayStillComplete(BillingRecord record, Instant now) {
        String pending = record.getPendingCheckoutSessionId();
        if (pending == null || pending.isBlank()) {
            return false;
        }
        Instant writtenBy = record.getUpdatedAt();
        return writtenBy == null || writtenBy.plus(CHECKOUT_SESSION_LIFETIME).isAfter(now);
    }

    /** Entitled, or a Stripe subscription still attached that could charge again (e.g. unpaid, incomplete). */
    static boolean stillBilling(BillingRecord record) {
        if (record.isEntitled()) {
            return true;
        }
        String status = record.getStatus();
        return record.getStripeSubscriptionId() != null
                && !"canceled".equals(status) && !"incomplete_expired".equals(status);
    }
    
    public Optional<User> syncFirebaseUser(FirebaseToken firebaseToken) throws ExecutionException, InterruptedException {
        logger.info("Syncing Firebase user: {}", firebaseToken.getUid());
        
        String uid = firebaseToken.getUid();
        String email = firebaseToken.getEmail();
        String name = firebaseToken.getName();
        
        Optional<User> existingUser = findUserById(uid);
        if (existingUser.isPresent()) {
            User user = existingUser.get();
            user.setLastLogin(LocalDateTime.now());
            user.setEmailVerified(firebaseToken.isEmailVerified());
            // Sign-up syncs before the app sets the display name, which leaves
            // the placeholder name. Fill it in once the token carries a name.
            if (hasPlaceholderName(user) && name != null && !name.isBlank()) {
                applyName(user, name);
            }
            userRepository.update(user);
            return Optional.of(user);
        }
        
        // Create new user from Firebase token
        User user = new User(uid);
        user.setEmail(email);
        user.setEmailVerified(firebaseToken.isEmailVerified());
        
        applyName(user, name);
        
        user.setActive(true);
        user.setLastLogin(LocalDateTime.now());
        user.setTrialEndDate(LocalDateTime.now().plusDays(7));
        
        User savedUser = userRepository.save(user);
        createDefaultUserProfile(savedUser.getId());
        
        logger.info("Firebase user synced and saved: {}", uid);
        return Optional.of(savedUser);
    }
    
    static final String PLACEHOLDER_FIRST_NAME = "User";

    static boolean hasPlaceholderName(User user) {
        return PLACEHOLDER_FIRST_NAME.equals(user.getFirstName())
                && (user.getLastName() == null || user.getLastName().isEmpty());
    }

    static void applyName(User user, String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            user.setFirstName(PLACEHOLDER_FIRST_NAME);
            user.setLastName("");
        } else if (trimmed.contains(" ")) {
            String[] nameParts = trimmed.split("\\s+", 2);
            user.setFirstName(nameParts[0]);
            user.setLastName(nameParts[1]);
        } else {
            user.setFirstName(trimmed);
            user.setLastName("");
        }
    }

    public String refreshToken(String refreshToken) throws ExecutionException, InterruptedException {
        logger.info("Refreshing access token");
        if (!jwtUtil.isSecretUsable()) {
            throw new IllegalStateException("JWT signing is disabled: JWT_SECRET is not configured");
        }
        
        if (!jwtUtil.isRefreshToken(refreshToken) || jwtUtil.isTokenExpired(refreshToken)) {
            throw new IllegalArgumentException("Invalid or expired refresh token");
        }
        
        String userId = jwtUtil.getUserIdFromToken(refreshToken);
        Optional<User> userOpt = findUserById(userId);
        
        if (userOpt.isEmpty()) {
            throw new IllegalArgumentException("User not found");
        }
        
        User user = userOpt.get();
        if (!user.isActive()) {
            throw new IllegalArgumentException("User account is disabled");
        }
        
        String newAccessToken = jwtUtil.generateToken(user.getId(), user.getEmail(), "USER");
        logger.info("Access token refreshed for user: {}", userId);
        
        return newAccessToken;
    }
    
    public AuthResponse getCurrentUser(String userId) throws ExecutionException, InterruptedException {
        logger.info("Getting current user: {}", userId);
        
        Optional<User> userOpt = findUserById(userId);
        if (userOpt.isEmpty()) {
            throw new IllegalArgumentException("User not found");
        }
        
        User user = userOpt.get();
        AuthResponse response = AuthResponse.fromUser(user);
        
        // Include profile
        Optional<UserProfile> profileOpt = userProfileRepository.findByUserId(userId);
        profileOpt.ifPresent(response::setProfile);
        
        return response;
    }
    
    public AuthResponse updateUserProfile(String userId, ProfileUpdateRequest request) throws ExecutionException, InterruptedException {
        logger.info("Updating user profile: {}", userId);
        
        Optional<User> userOpt = findUserById(userId);
        if (userOpt.isEmpty()) {
            throw new IllegalArgumentException("User not found");
        }
        
        User user = userOpt.get();
        
        // Update user basic info if provided
        if (request.getFirstName() != null) {
            user.setFirstName(request.getFirstName());
        }
        if (request.getLastName() != null) {
            user.setLastName(request.getLastName());
        }
        if (request.getPhoneNumber() != null) {
            user.setPhoneNumber(request.getPhoneNumber());
        }
        
        userRepository.update(user);
        
        // Update user profile
        Optional<UserProfile> profileOpt = userProfileRepository.findByUserId(userId);
        UserProfile profile = profileOpt.orElse(new UserProfile(userId));
        
        updateProfileFromRequest(profile, request);
        userProfileRepository.save(profile);
        
        // Check if profile is complete
        boolean profileComplete = isProfileComplete(profile);
        if (profileComplete != user.isProfileComplete()) {
            user.setProfileComplete(profileComplete);
            userRepository.update(user);
        }
        
        AuthResponse response = AuthResponse.fromUser(user);
        response.setProfile(profile);

        logger.info("User profile updated successfully: {}", userId);
        return response;
    }

    /**
     * Claim (or rename to) a unique username for the user. Delegates uniqueness
     * to {@link UsernameService}; persists the normalized value on the user doc.
     *
     * @throws IllegalArgumentException invalid/reserved format
     * @throws IllegalStateException    already taken by another user
     */
    public AuthResponse setUsername(String userId, String desired) throws ExecutionException, InterruptedException {
        Optional<User> userOpt = findUserById(userId);
        if (userOpt.isEmpty()) {
            throw new IllegalArgumentException("User not found");
        }
        User user = userOpt.get();
        String normalized = usernameService.claim(userId, user.getUsername(), desired);
        user.setUsername(normalized);
        userRepository.update(user);
        logger.info("Username set for user {}: {}", userId, normalized);
        return AuthResponse.fromUser(user);
    }

    /** Deletes all of the user's data, then their Firebase account. Failures propagate. */
    public void deleteUser(String userId) throws ExecutionException, InterruptedException, FirebaseAuthException {
        logger.info("Deleting user: {}", userId);
        accountDeletionService.deleteAccount(userId);
        logger.info("User deleted successfully: {}", userId);
    }
    
    public Optional<User> findUserById(String userId) throws ExecutionException, InterruptedException {
        return userRepository.findById(userId);
    }
    
    public Optional<User> findUserByEmail(String email) throws ExecutionException, InterruptedException {
        return userRepository.findByEmail(email);
    }
    
    private void createDefaultUserProfile(String userId) throws ExecutionException, InterruptedException {
        UserProfile profile = new UserProfile(userId);
        userProfileRepository.save(profile);
        logger.info("Default user profile created for user: {}", userId);
    }
    
    private void updateProfileFromRequest(UserProfile profile, ProfileUpdateRequest request) {
        if (request.getFitnessGoals() != null) {
            profile.setFitnessGoals(request.getFitnessGoals());
        }
        if (request.getActivityLevel() != null) {
            profile.setActivityLevel(request.getActivityLevel());
        }
        if (request.getHeight() != null) {
            profile.setHeight(request.getHeight());
        }
        if (request.getWeight() != null) {
            profile.setWeight(request.getWeight());
        }
        if (request.getTargetWeight() != null) {
            profile.setTargetWeight(request.getTargetWeight());
        }
        if (request.getDateOfBirth() != null) {
            profile.setDateOfBirth(request.getDateOfBirth());
        }
        if (request.getGender() != null) {
            profile.setGender(request.getGender());
        }
        if (request.getMedicalConditions() != null) {
            profile.setMedicalConditions(request.getMedicalConditions());
        }
        if (request.getDietaryRestrictions() != null) {
            profile.setDietaryRestrictions(request.getDietaryRestrictions());
        }
        if (request.getWorkoutFrequency() != null) {
            profile.setWorkoutFrequency(request.getWorkoutFrequency());
        }
        if (request.getPreferredWorkoutTime() != null) {
            profile.setPreferredWorkoutTime(request.getPreferredWorkoutTime());
        }
        if (request.getWorkoutDuration() != null) {
            profile.setWorkoutDuration(request.getWorkoutDuration());
        }
        if (request.getExperience() != null) {
            profile.setExperience(request.getExperience());
        }
        if (request.getPreferences() != null) {
            profile.setPreferences(request.getPreferences());
        }
        
        profile.updateTimestamp();
    }
    
    private boolean isProfileComplete(UserProfile profile) {
        return profile.getActivityLevel() != null &&
               profile.getHeight() != null &&
               profile.getWeight() != null &&
               profile.getDateOfBirth() != null &&
               profile.getGender() != null &&
               profile.getExperience() != null &&
               profile.getFitnessGoals() != null && !profile.getFitnessGoals().isEmpty();
    }
    
    private String generateVerificationCode(String userId) {
        // In a real implementation, you would generate a secure verification code
        // and store it in the database with an expiration time
        return UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }
}