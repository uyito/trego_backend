package com.trego.service;

import com.google.cloud.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;
import com.trego.dto.RegisterRequest;
import com.trego.model.BillingOwnerType;
import com.trego.model.BillingRecord;
import com.trego.model.Club;
import com.trego.model.User;
import com.trego.repository.UserProfileRepository;
import com.trego.repository.UserRepository;
import com.trego.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    private AuthService service;
    private FirebaseAuth firebaseAuth;
    private UserRepository userRepository;
    private JwtUtil jwtUtil;
    private InMemoryBillingRepository billing;
    private InMemoryClubRepository clubs;

    @BeforeEach
    void setUp() {
        service = new AuthService();
        firebaseAuth = mock(FirebaseAuth.class);
        userRepository = mock(UserRepository.class);
        jwtUtil = mock(JwtUtil.class);
        billing = new InMemoryBillingRepository();
        clubs = new InMemoryClubRepository();
        ReflectionTestUtils.setField(service, "firebaseAuth", firebaseAuth);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "userProfileRepository", mock(UserProfileRepository.class));
        ReflectionTestUtils.setField(service, "jwtUtil", jwtUtil);
        ReflectionTestUtils.setField(service, "billingRepository", billing);
        ReflectionTestUtils.setField(service, "clubRepository", clubs);
        when(jwtUtil.isSecretUsable()).thenReturn(true);
    }

    private static User user(String id, boolean active) {
        User u = new User();
        u.setId(id);
        u.setEmail(id + "@test.example");
        u.setActive(active);
        u.setRoles(new ArrayList<>(List.of("USER")));
        return u;
    }

    @Test
    void invalidFirebaseTokenNeverIssuesTokens() throws Exception {
        when(firebaseAuth.verifyIdToken("bad")).thenThrow(mock(FirebaseAuthException.class));
        assertThatThrownBy(() -> service.loginWithFirebaseToken("bad")).isInstanceOf(FirebaseAuthException.class);
        verify(jwtUtil, never()).generateToken(anyString(), any(), any());
    }

    @Test
    void validFirebaseTokenIssuesTokensForThatUser() throws Exception {
        FirebaseToken token = mock(FirebaseToken.class);
        when(token.getUid()).thenReturn("alice");
        when(firebaseAuth.verifyIdToken("good")).thenReturn(token);
        when(userRepository.findById("alice")).thenReturn(Optional.of(user("alice", true)));
        when(jwtUtil.generateToken("alice", "alice@test.example", "USER")).thenReturn("access");
        when(jwtUtil.generateRefreshToken("alice")).thenReturn("refresh");

        var response = service.loginWithFirebaseToken("good");
        assertThat(response.getAccessToken()).isEqualTo("access");
        assertThat(response.getUserId()).isEqualTo("alice");
    }

    @Test
    void disabledUserCannotLogIn() throws Exception {
        FirebaseToken token = mock(FirebaseToken.class);
        when(token.getUid()).thenReturn("bob");
        when(firebaseAuth.verifyIdToken("good")).thenReturn(token);
        when(userRepository.findById("bob")).thenReturn(Optional.of(user("bob", false)));
        assertThatThrownBy(() -> service.loginWithFirebaseToken("good")).isInstanceOf(IllegalArgumentException.class);
        verify(jwtUtil, never()).generateToken(anyString(), any(), any());
    }

    @Test
    void registerRefusesBeforeCreatingAnythingWhenTokensCantBeIssued() throws Exception {
        when(jwtUtil.isSecretUsable()).thenReturn(false);
        RegisterRequest request = new RegisterRequest();
        request.setEmail("new@test.example");
        request.setPassword("Password123!");
        assertThatThrownBy(() -> service.registerUser(request)).isInstanceOf(IllegalStateException.class);
        verify(firebaseAuth, never()).createUser(any());
        verify(userRepository, never()).save(any());
    }

    @Test
    void paidPlanCountsOwnIndividualPlanAndOwnedClubsOnly() {
        assertThat(service.hasPaidPlan("alice")).isFalse();

        BillingRecord own = new BillingRecord(BillingOwnerType.USER, "alice");
        own.setStatus("active");
        billing.records.put(own.documentId(), own);
        assertThat(service.hasPaidPlan("alice")).isTrue();

        // Bob is a member, not owner, of a paid club: deleting his account orphans nothing.
        Club club = new Club();
        club.setId("club1");
        club.setOwnerId("carol");
        club.setMemberIds(new ArrayList<>(List.of("carol", "bob")));
        clubs.create(club);
        BillingRecord clubPlan = new BillingRecord(BillingOwnerType.CLUB, "club1");
        clubPlan.setStatus("active");
        billing.records.put(clubPlan.documentId(), clubPlan);
        assertThat(service.hasPaidPlan("bob")).isFalse();
        assertThat(service.hasPaidPlan("carol")).isTrue();
    }

    @Test
    void refreshRefusesWhenTokensCantBeIssued() {
        when(jwtUtil.isSecretUsable()).thenReturn(false);
        assertThatThrownBy(() -> service.refreshToken("anything")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void openCheckoutBlocksDeletionUntilStripeWouldHaveExpiredIt() {
        BillingRecord checkout = new BillingRecord(BillingOwnerType.USER, "erin");
        checkout.setPendingCheckoutSessionId("cs_1");
        checkout.setUpdatedAt(Instant.now().minus(Duration.ofHours(23)));
        billing.records.put(checkout.documentId(), checkout);
        assertThat(service.hasPaidPlan("erin")).isTrue();

        checkout.setUpdatedAt(Instant.now().minus(Duration.ofHours(25)));
        assertThat(service.hasPaidPlan("erin")).isFalse();

        // No timestamp: the session's age is unknown, so it still blocks.
        checkout.setUpdatedAt(null);
        assertThat(service.hasPaidPlan("erin")).isTrue();

        checkout.setPendingCheckoutSessionId(null);
        assertThat(service.hasPaidPlan("erin")).isFalse();
    }

    @Test
    void openCheckoutForAnOwnedClubBlocksDeletion() {
        Club club = new Club();
        club.setId("club2");
        club.setOwnerId("frank");
        club.setMemberIds(new ArrayList<>(List.of("frank", "gina")));
        clubs.create(club);
        BillingRecord checkout = new BillingRecord(BillingOwnerType.CLUB, "club2");
        checkout.setPendingCheckoutSessionId("cs_2");
        checkout.setUpdatedAt(Instant.now());
        billing.records.put(checkout.documentId(), checkout);

        assertThat(service.hasPaidPlan("frank")).isTrue();
        assertThat(service.hasPaidPlan("gina")).isFalse();
    }

    @Test
    void unpaidSubscriptionStillBlocksDeletion() {
        BillingRecord unpaid = new BillingRecord(BillingOwnerType.USER, "dan");
        unpaid.setStatus("unpaid");
        unpaid.setStripeSubscriptionId("sub_1");
        billing.records.put(unpaid.documentId(), unpaid);
        assertThat(service.hasPaidPlan("dan")).isTrue();

        unpaid.setStatus("canceled");
        assertThat(service.hasPaidPlan("dan")).isFalse();
    }

    @Test
    void oldBeanStyleDatesAndUnknownTypesAreHandled() {
        Map<String, Object> doc = new HashMap<>();
        doc.put("id", "erin");
        doc.put("lastLogin", Map.of("year", 2026, "monthValue", 3, "dayOfMonth", 4, "hour", 5, "minute", 6));
        doc.put("trialEndDate", "2026-01-01T00:00:00");
        User u = User.fromFirestoreMap(doc);
        assertThat(u.getLastLogin()).isEqualTo(java.time.LocalDateTime.of(2026, 3, 4, 5, 6));
        assertThat(u.getTrialEndDate()).isNull();
    }

    @Test
    void laterSyncReplacesPlaceholderNameWithTokenName() throws Exception {
        User existing = user("newbie", true);
        existing.setFirstName("User");
        existing.setLastName("");
        when(userRepository.findById("newbie")).thenReturn(Optional.of(existing));
        FirebaseToken token = mock(FirebaseToken.class);
        when(token.getUid()).thenReturn("newbie");
        when(token.getName()).thenReturn("Ada  Lovelace");

        service.syncFirebaseUser(token);

        assertThat(existing.getFirstName()).isEqualTo("Ada");
        assertThat(existing.getLastName()).isEqualTo("Lovelace");
        verify(userRepository).update(existing);
    }

    @Test
    void laterSyncKeepsARealName() throws Exception {
        User existing = user("named", true);
        existing.setFirstName("Grace");
        existing.setLastName("Hopper");
        when(userRepository.findById("named")).thenReturn(Optional.of(existing));
        FirebaseToken token = mock(FirebaseToken.class);
        when(token.getUid()).thenReturn("named");
        when(token.getName()).thenReturn("Someone Else");

        service.syncFirebaseUser(token);

        assertThat(existing.getFirstName()).isEqualTo("Grace");
        assertThat(existing.getLastName()).isEqualTo("Hopper");
    }

    @Test
    void userWrittenByTheAppDeserializes() {
        // users/{uid} as the Flutter app writes it on sign-up: server Timestamp, no "id" field.
        Map<String, Object> doc = new HashMap<>();
        doc.put("email", "alice@test.example");
        doc.put("createdAt", Timestamp.ofTimeSecondsAndNanos(1_700_000_000L, 0));
        doc.put("updatedAt", Timestamp.ofTimeSecondsAndNanos(1_700_000_000L, 0));
        User u = User.fromFirestoreMap(com.trego.repository.FirestoreRepositoryTestAccess.withDocumentId(doc, "alice"));
        assertThat(u.getId()).isEqualTo("alice");
        assertThat(u.getCreatedAt()).isNotNull();
    }
}
