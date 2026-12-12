package com.trego.service;

import com.google.cloud.firestore.Firestore;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.trego.model.BillingOwnerType;
import com.trego.model.Club;
import com.trego.model.Comment;
import com.trego.model.DeviceToken;
import com.trego.model.FriendRequest;
import com.trego.model.Friendship;
import com.trego.model.Notification;
import com.trego.model.PostReport;
import com.trego.model.SocialPost;
import com.trego.model.User;
import com.trego.repository.BillingRepository;
import com.trego.repository.ClubRepository;
import com.trego.repository.DeviceTokenRepository;
import com.trego.repository.FriendGraphRepository;
import com.trego.repository.NotificationRepository;
import com.trego.repository.NutritionEntryRepository;
import com.trego.repository.PantryRepository;
import com.trego.repository.RecipeRepository;
import com.trego.repository.SocialRepository;
import com.trego.repository.UserProfileRepository;
import com.trego.repository.UserRepository;
import com.trego.repository.UsernameDirectory;
import com.trego.repository.WorkoutPlanRepository;
import com.trego.repository.WorkoutSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;

/**
 * Deletes everything Trego stores for a user, then the Firebase Auth account.
 *
 * <p>Data goes first and the Firebase account last, so a failure partway leaves the user
 * able to sign in and retry. Every step is idempotent (deleting what is already gone is a
 * no-op), so a retry finishes the job. Any failure propagates; nothing is swallowed.
 */
@Service
public class AccountDeletionService {

    private static final Logger logger = LoggerFactory.getLogger(AccountDeletionService.class);

    private final FirebaseAuth firebaseAuth;
    private final Firestore firestore;
    private final UserRepository userRepository;
    private final UserProfileRepository userProfileRepository;
    private final UsernameDirectory usernameDirectory;
    private final NutritionEntryRepository nutritionEntryRepository;
    private final PantryRepository pantryRepository;
    private final RecipeRepository recipeRepository;
    private final WorkoutPlanRepository workoutPlanRepository;
    private final WorkoutSessionRepository workoutSessionRepository;
    private final DeviceTokenRepository deviceTokenRepository;
    private final FriendGraphRepository friendGraphRepository;
    private final NotificationRepository notificationRepository;
    private final SocialRepository socialRepository;
    private final ClubRepository clubRepository;
    private final BillingRepository billingRepository;

    public AccountDeletionService(FirebaseAuth firebaseAuth,
                                  Firestore firestore,
                                  UserRepository userRepository,
                                  UserProfileRepository userProfileRepository,
                                  UsernameDirectory usernameDirectory,
                                  NutritionEntryRepository nutritionEntryRepository,
                                  PantryRepository pantryRepository,
                                  RecipeRepository recipeRepository,
                                  WorkoutPlanRepository workoutPlanRepository,
                                  WorkoutSessionRepository workoutSessionRepository,
                                  DeviceTokenRepository deviceTokenRepository,
                                  FriendGraphRepository friendGraphRepository,
                                  NotificationRepository notificationRepository,
                                  SocialRepository socialRepository,
                                  ClubRepository clubRepository,
                                  BillingRepository billingRepository) {
        this.firebaseAuth = firebaseAuth;
        this.firestore = firestore;
        this.userRepository = userRepository;
        this.userProfileRepository = userProfileRepository;
        this.usernameDirectory = usernameDirectory;
        this.nutritionEntryRepository = nutritionEntryRepository;
        this.pantryRepository = pantryRepository;
        this.recipeRepository = recipeRepository;
        this.workoutPlanRepository = workoutPlanRepository;
        this.workoutSessionRepository = workoutSessionRepository;
        this.deviceTokenRepository = deviceTokenRepository;
        this.friendGraphRepository = friendGraphRepository;
        this.notificationRepository = notificationRepository;
        this.socialRepository = socialRepository;
        this.clubRepository = clubRepository;
        this.billingRepository = billingRepository;
    }

    public void deleteAccount(String uid) throws ExecutionException, InterruptedException, FirebaseAuthException {
        logger.info("Deleting account data for user: {}", uid);

        // Refuse before touching anything while a subscription could still charge, or an open
        // Checkout could still create one. The controller already checks this; this guards against a race.
        if (billingRepository.find(BillingOwnerType.USER, uid).map(AuthService::blocksDeletion).orElse(false)) {
            throw new LiveBillingException("User " + uid + " still has a live subscription or open checkout");
        }
        for (Club club : clubRepository.findByMember(uid)) {
            if (club.isOwner(uid) && billingRepository.find(BillingOwnerType.CLUB, club.getId())
                    .map(AuthService::blocksDeletion).orElse(false)) {
                throw new LiveBillingException("Club " + club.getId() + " owned by " + uid
                        + " still has a live subscription or open checkout");
            }
        }

        // Before users/{uid} goes, since the name is read from it.
        releaseUsername(uid);
        deleteSocialData(uid);
        deleteFriendGraph(uid);
        for (Notification n : notificationRepository.findForRecipient(uid, 0)) {
            notificationRepository.deleteById(n.getId());
        }
        // Their likes, comments and requests in other people's inboxes.
        for (Notification n : notificationRepository.findByActor(uid)) {
            notificationRepository.deleteById(n.getId());
        }
        for (DeviceToken token : deviceTokenRepository.findByUid(uid)) {
            deviceTokenRepository.deleteByToken(token.getToken());
        }
        deleteClubs(uid);

        nutritionEntryRepository.deleteAllByUserId(uid);
        pantryRepository.deleteAllByUserId(uid);
        recipeRepository.deleteAllByUserId(uid);
        workoutPlanRepository.deleteAllByUserId(uid);
        workoutSessionRepository.deleteAllByUserId(uid);

        billingRepository.delete(BillingOwnerType.USER, uid);
        userProfileRepository.deleteByUserId(uid);
        // The users doc plus every subcollection under it (metrics, runs, and whatever the app writes).
        firestore.recursiveDelete(firestore.collection("users").document(uid)).get();
        logger.info("Account data deleted for user: {}", uid);

        // Last, so a failure above leaves the user able to sign in and retry.
        try {
            firebaseAuth.deleteUser(uid);
            logger.info("Firebase user deleted: {}", uid);
        } catch (FirebaseAuthException e) {
            if (e.getAuthErrorCode() != AuthErrorCode.USER_NOT_FOUND) {
                throw e;
            }
            logger.info("Firebase user already gone: {}", uid);
        }
    }

    private void releaseUsername(String uid) throws ExecutionException, InterruptedException {
        Optional<User> user = userRepository.findById(uid);
        String username = user.map(User::getUsername).orElse(null);
        if (username == null || username.isEmpty()) {
            return;
        }
        // Only release it if it is still ours, never someone else's who claimed it since.
        if (usernameDirectory.resolveUid(username).map(uid::equals).orElse(false)) {
            usernameDirectory.release(username);
        }
    }

    /**
     * Their posts with all comments on them, their comments and likes on other posts, and the
     * reports they filed. Other people's posts get atomic field updates, never a full rewrite,
     * so likes and comments added meanwhile are kept.
     */
    private void deleteSocialData(String uid) {
        for (SocialPost post : socialRepository.findPostsByAuthor(uid)) {
            socialRepository.deleteCommentsByPost(post.getId());
            socialRepository.deletePost(post.getId());
        }
        for (SocialPost post : socialRepository.findPostsLikedBy(uid)) {
            socialRepository.removeLike(post.getId(), uid);
        }

        Map<String, List<String>> commentsByPost = new LinkedHashMap<>();
        for (Comment comment : socialRepository.findCommentsByAuthor(uid)) {
            if (comment.getPostId() == null) {
                socialRepository.deleteComment(comment.getId());
            } else {
                commentsByPost.computeIfAbsent(comment.getPostId(), k -> new ArrayList<>()).add(comment.getId());
            }
        }
        // Deletes the comments and lowers each post's commentsCount by as many, together.
        commentsByPost.forEach(socialRepository::deleteCommentsOnPost);

        for (PostReport report : socialRepository.findReportsByReporter(uid)) {
            socialRepository.deleteReport(report.getId());
        }
    }

    private void deleteFriendGraph(String uid) {
        for (FriendRequest request : friendGraphRepository.findRequestsInvolving(uid)) {
            friendGraphRepository.deleteRequest(request.getId());
        }
        for (Friendship friendship : friendGraphRepository.findFriendshipsFor(uid)) {
            friendGraphRepository.deleteFriendship(friendship.getId());
        }
    }

    /** Clubs they own are deleted (billing was checked above); other clubs just lose them. */
    private void deleteClubs(String uid) {
        for (Club club : clubRepository.findByMember(uid)) {
            if (club.isOwner(uid)) {
                billingRepository.delete(BillingOwnerType.CLUB, club.getId());
                clubRepository.delete(club.getId());
            } else {
                clubRepository.removeMember(club.getId(), uid);
            }
        }
    }

    /** A subscription that can still charge, or an open checkout, blocks deletion; the controller maps it to 409. */
    public static class LiveBillingException extends IllegalStateException {
        public LiveBillingException(String message) {
            super(message);
        }
    }
}
