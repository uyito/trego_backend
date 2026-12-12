package com.trego.service;

import com.google.api.core.ApiFutures;
import com.google.cloud.firestore.CollectionReference;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.Firestore;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.trego.model.BillingOwnerType;
import com.trego.model.BillingRecord;
import com.trego.model.Club;
import com.trego.model.Comment;
import com.trego.model.DeviceToken;
import com.trego.model.FriendRequest;
import com.trego.model.Friendship;
import com.trego.model.Notification;
import com.trego.model.PostReport;
import com.trego.model.SocialPost;
import com.trego.model.User;
import com.trego.repository.NutritionEntryRepository;
import com.trego.repository.PantryRepository;
import com.trego.repository.RecipeRepository;
import com.trego.repository.UserProfileRepository;
import com.trego.repository.UserRepository;
import com.trego.repository.WorkoutPlanRepository;
import com.trego.repository.WorkoutSessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccountDeletionServiceTest {

    private static final String UID = "alice";

    private FirebaseAuth firebaseAuth;
    private Firestore firestore;
    private DocumentReference userDoc;
    private UserRepository userRepository;
    private UserProfileRepository userProfileRepository;
    private NutritionEntryRepository nutrition;
    private PantryRepository pantry;
    private RecipeRepository recipes;
    private WorkoutPlanRepository workoutPlans;
    private WorkoutSessionRepository workoutSessions;
    private InMemoryUsernameDirectory usernames;
    private InMemoryDeviceTokenRepository tokens;
    private InMemoryFriendGraphRepository friends;
    private InMemoryNotificationRepository notifications;
    private InMemorySocialRepository social;
    private InMemoryClubRepository clubs;
    private InMemoryBillingRepository billing;
    private AccountDeletionService service;

    @BeforeEach
    void setUp() throws Exception {
        firebaseAuth = mock(FirebaseAuth.class);
        firestore = mock(Firestore.class);
        CollectionReference users = mock(CollectionReference.class);
        userDoc = mock(DocumentReference.class);
        when(firestore.collection("users")).thenReturn(users);
        when(users.document(UID)).thenReturn(userDoc);
        when(firestore.recursiveDelete(userDoc)).thenReturn(ApiFutures.immediateFuture(null));

        userRepository = mock(UserRepository.class);
        User user = new User(UID);
        user.setUsername("alice_runs");
        when(userRepository.findById(UID)).thenReturn(Optional.of(user));
        userProfileRepository = mock(UserProfileRepository.class);
        nutrition = mock(NutritionEntryRepository.class);
        pantry = mock(PantryRepository.class);
        recipes = mock(RecipeRepository.class);
        workoutPlans = mock(WorkoutPlanRepository.class);
        workoutSessions = mock(WorkoutSessionRepository.class);

        usernames = new InMemoryUsernameDirectory();
        tokens = new InMemoryDeviceTokenRepository();
        friends = new InMemoryFriendGraphRepository();
        notifications = new InMemoryNotificationRepository();
        social = new InMemorySocialRepository();
        clubs = new InMemoryClubRepository();
        billing = new InMemoryBillingRepository();

        service = new AccountDeletionService(firebaseAuth, firestore, userRepository, userProfileRepository,
                usernames, nutrition, pantry, recipes, workoutPlans, workoutSessions,
                tokens, friends, notifications, social, clubs, billing);
    }

    private static Club club(String id, String owner, String... members) {
        Club c = new Club();
        c.setId(id);
        c.setName(id);
        c.setOwnerId(owner);
        c.setMemberIds(new ArrayList<>(List.of(members)));
        return c;
    }

    private static SocialPost post(String author, String... likedBy) {
        SocialPost p = new SocialPost();
        p.setAuthorId(author);
        p.setLikedBy(new ArrayList<>(List.of(likedBy)));
        return p;
    }

    private static Comment comment(String postId, String author) {
        Comment c = new Comment();
        c.setPostId(postId);
        c.setAuthorId(author);
        return c;
    }

    private static PostReport report(String postId, String reporter) {
        PostReport r = new PostReport();
        r.setPostId(postId);
        r.setReporterId(reporter);
        r.setReason("spam");
        return r;
    }

    private static FriendRequest request(String from, String to, String status) {
        FriendRequest r = new FriendRequest();
        r.setFromUid(from);
        r.setToUid(to);
        r.setStatus(status);
        return r;
    }

    private static Notification notification(String recipient) {
        Notification n = new Notification();
        n.setRecipientUid(recipient);
        return n;
    }

    private static DeviceToken token(String token, String uid) {
        DeviceToken t = new DeviceToken();
        t.setToken(token);
        t.setUid(uid);
        return t;
    }

    private static FirebaseAuthException firebaseError(AuthErrorCode code) {
        FirebaseAuthException e = mock(FirebaseAuthException.class);
        when(e.getAuthErrorCode()).thenReturn(code);
        return e;
    }

    @Test
    void deletesEveryCollectionThenTheFirebaseUserLast() throws Exception {
        usernames.tryClaim("alice_runs", UID);
        usernames.tryClaim("bob", "bob");

        SocialPost own = social.savePost(post(UID));
        SocialPost bobs = post("bob", UID, "carol");
        bobs.setCommentsCount(3);
        bobs = social.savePost(bobs);
        SocialPost carols = social.savePost(post("carol", "bob"));
        social.saveComment(comment(own.getId(), "bob"));
        social.saveComment(comment(bobs.getId(), UID));
        social.saveComment(comment(bobs.getId(), UID));
        social.saveComment(comment(bobs.getId(), "carol"));
        social.saveReport(report(carols.getId(), UID));
        social.saveReport(report(carols.getId(), "bob"));

        friends.saveRequest(request(UID, "bob", FriendRequest.STATUS_PENDING));
        friends.saveRequest(request("carol", UID, FriendRequest.STATUS_ACCEPTED));
        friends.saveRequest(request("bob", "carol", FriendRequest.STATUS_PENDING));
        friends.saveFriendship(Friendship.of(UID, "carol"));
        friends.saveFriendship(Friendship.of("bob", "carol"));

        notifications.save(notification(UID));
        notifications.save(notification("bob"));
        Notification aliceLikedBobs = notification("bob");
        aliceLikedBobs.setActorUid(UID);
        notifications.save(aliceLikedBobs);
        tokens.save(token("t-alice", UID));
        tokens.save(token("t-bob", "bob"));

        BillingRecord canceled = new BillingRecord(BillingOwnerType.USER, UID);
        canceled.setStatus("canceled");
        billing.put(canceled);

        service.deleteAccount(UID);

        assertThat(usernames.byName).containsOnlyKeys("bob");
        assertThat(social.posts).extracting(SocialPost::getId).containsExactly(bobs.getId(), carols.getId());
        SocialPost bobsNow = social.findPost(bobs.getId()).orElseThrow();
        assertThat(bobsNow.getLikedBy()).containsExactly("carol");
        assertThat(social.comments).extracting(Comment::getAuthorId).containsExactly("carol");
        assertThat(bobsNow.getCommentsCount()).isEqualTo(1);
        assertThat(social.findPost(carols.getId()).orElseThrow().getLikedBy()).containsExactly("bob");
        assertThat(social.reports).extracting(PostReport::getReporterId).containsExactly("bob");
        assertThat(friends.requests).extracting(FriendRequest::getFromUid).containsExactly("bob");
        assertThat(friends.friendships).noneMatch(f -> f.getUsers().contains(UID)).hasSize(1);
        assertThat(notifications.items).extracting(Notification::getRecipientUid).containsExactly("bob");
        assertThat(notifications.items).noneMatch(n -> UID.equals(n.getActorUid()));
        assertThat(tokens.byToken).containsOnlyKeys("t-bob");
        assertThat(billing.find(BillingOwnerType.USER, UID)).isEmpty();

        InOrder order = inOrder(nutrition, pantry, recipes, workoutPlans, workoutSessions,
                userProfileRepository, firestore, firebaseAuth);
        order.verify(nutrition).deleteAllByUserId(UID);
        order.verify(pantry).deleteAllByUserId(UID);
        order.verify(recipes).deleteAllByUserId(UID);
        order.verify(workoutPlans).deleteAllByUserId(UID);
        order.verify(workoutSessions).deleteAllByUserId(UID);
        order.verify(userProfileRepository).deleteByUserId(UID);
        order.verify(firestore).recursiveDelete(userDoc);
        order.verify(firebaseAuth).deleteUser(UID);
    }

    @Test
    void ownedClubIsDeletedWhileOtherClubsOnlyLoseTheMember() throws Exception {
        clubs.create(club("mine", UID, UID, "bob"));
        clubs.create(club("theirs", "bob", "bob", UID, "carol"));
        BillingRecord lapsed = new BillingRecord(BillingOwnerType.CLUB, "mine");
        lapsed.setStatus("canceled");
        billing.put(lapsed);

        service.deleteAccount(UID);

        assertThat(clubs.clubs).containsOnlyKeys("theirs");
        assertThat(clubs.clubs.get("theirs").getMemberIds()).containsExactly("bob", "carol");
        assertThat(billing.find(BillingOwnerType.CLUB, "mine")).isEmpty();
    }

    @Test
    void ownedClubWithLiveBillingStopsBeforeAnythingIsDeleted() throws Exception {
        clubs.create(club("mine", UID, UID, "bob"));
        BillingRecord live = new BillingRecord(BillingOwnerType.CLUB, "mine");
        live.setStatus("active");
        billing.put(live);
        notifications.save(notification(UID));

        assertThatThrownBy(() -> service.deleteAccount(UID)).isInstanceOf(AccountDeletionService.LiveBillingException.class);

        assertThat(clubs.clubs).containsKey("mine");
        assertThat(notifications.items).hasSize(1);
        verify(nutrition, never()).deleteAllByUserId(anyString());
        verify(firebaseAuth, never()).deleteUser(anyString());
    }

    @Test
    void failingDataStepPropagatesAndKeepsTheFirebaseUser() throws Exception {
        doThrow(new ExecutionException("firestore down", null)).when(workoutPlans).deleteAllByUserId(UID);

        assertThatThrownBy(() -> service.deleteAccount(UID)).isInstanceOf(ExecutionException.class);

        verify(firestore, never()).recursiveDelete(userDoc);
        verify(firebaseAuth, never()).deleteUser(anyString());
    }

    @Test
    void failingRecursiveDeleteKeepsTheFirebaseUser() throws Exception {
        when(firestore.recursiveDelete(userDoc))
                .thenReturn(ApiFutures.immediateFailedFuture(new RuntimeException("firestore down")));

        assertThatThrownBy(() -> service.deleteAccount(UID)).isInstanceOf(ExecutionException.class);

        verify(firebaseAuth, never()).deleteUser(anyString());
    }

    @Test
    void firebaseUserAlreadyGoneCountsAsDone() throws Exception {
        FirebaseAuthException notFound = firebaseError(AuthErrorCode.USER_NOT_FOUND);
        doThrow(notFound).when(firebaseAuth).deleteUser(UID);

        service.deleteAccount(UID);

        verify(firestore).recursiveDelete(userDoc);
    }

    @Test
    void otherFirebaseErrorsPropagate() throws Exception {
        FirebaseAuthException other = firebaseError(AuthErrorCode.CONFIGURATION_NOT_FOUND);
        doThrow(other).when(firebaseAuth).deleteUser(UID);

        assertThatThrownBy(() -> service.deleteAccount(UID)).isSameAs(other);
    }

    @Test
    void retryAfterUserDocIsGoneStillSucceeds() throws Exception {
        usernames.tryClaim("alice_runs", UID);
        SocialPost bobs = social.savePost(post("bob", UID));
        social.saveComment(comment(bobs.getId(), UID));
        SocialPost counted = social.findPost(bobs.getId()).orElseThrow();
        counted.setCommentsCount(1);
        social.savePost(counted);
        // The first attempt removes users/{uid}, then the Firebase delete fails.
        User user = userRepository.findById(UID).orElseThrow();
        when(userRepository.findById(UID)).thenReturn(Optional.of(user), Optional.empty());
        FirebaseAuthException transientError = firebaseError(AuthErrorCode.CONFIGURATION_NOT_FOUND);
        doThrow(transientError).doNothing().when(firebaseAuth).deleteUser(UID);

        assertThatThrownBy(() -> service.deleteAccount(UID)).isSameAs(transientError);
        assertThat(usernames.byName).doesNotContainKey("alice_runs");
        // Someone claims the name between the attempts; the retry must not release it.
        usernames.tryClaim("alice_runs", "someone-else");

        service.deleteAccount(UID);

        assertThat(usernames.byName).containsEntry("alice_runs", "someone-else");
        SocialPost after = social.findPost(bobs.getId()).orElseThrow();
        assertThat(after.getLikedBy()).isEmpty();
        assertThat(after.getCommentsCount()).isZero();
        assertThat(social.comments).isEmpty();
        verify(firestore, times(2)).recursiveDelete(userDoc);
        verify(firebaseAuth, times(2)).deleteUser(UID);
    }

    @Test
    void openCheckoutStopsBeforeAnythingIsDeleted() throws Exception {
        BillingRecord checkout = new BillingRecord(BillingOwnerType.USER, UID);
        checkout.setPendingCheckoutSessionId("cs_open");
        checkout.setUpdatedAt(Instant.now().minus(Duration.ofHours(1)));
        billing.put(checkout);
        notifications.save(notification(UID));

        assertThatThrownBy(() -> service.deleteAccount(UID)).isInstanceOf(AccountDeletionService.LiveBillingException.class);

        assertThat(notifications.items).hasSize(1);
        assertThat(billing.find(BillingOwnerType.USER, UID)).isPresent();
        verify(firebaseAuth, never()).deleteUser(anyString());
    }

    @Test
    void openCheckoutForAnOwnedClubStopsDeletion() throws Exception {
        clubs.create(club("mine", UID, UID));
        BillingRecord checkout = new BillingRecord(BillingOwnerType.CLUB, "mine");
        checkout.setPendingCheckoutSessionId("cs_open");
        billing.put(checkout);   // no updatedAt: cannot tell its age, so it blocks

        assertThatThrownBy(() -> service.deleteAccount(UID)).isInstanceOf(AccountDeletionService.LiveBillingException.class);

        assertThat(clubs.clubs).containsKey("mine");
        verify(firebaseAuth, never()).deleteUser(anyString());
    }

    @Test
    void checkoutOlderThanStripesExpiryDoesNotBlock() throws Exception {
        BillingRecord stale = new BillingRecord(BillingOwnerType.USER, UID);
        stale.setPendingCheckoutSessionId("cs_abandoned");
        stale.setUpdatedAt(Instant.now().minus(Duration.ofHours(25)));
        billing.put(stale);

        service.deleteAccount(UID);

        assertThat(billing.find(BillingOwnerType.USER, UID)).isEmpty();
        verify(firebaseAuth).deleteUser(UID);
    }

    @Test
    void usernameNowHeldBySomeoneElseIsNotReleased() throws Exception {
        usernames.tryClaim("alice_runs", "mallory");

        service.deleteAccount(UID);

        assertThat(usernames.byName).containsEntry("alice_runs", "mallory");
    }
}
