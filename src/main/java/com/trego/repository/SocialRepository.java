package com.trego.repository;

import com.trego.model.Comment;
import com.trego.model.PostReport;
import com.trego.model.SocialPost;

import java.util.List;
import java.util.Optional;

/**
 * Storage abstraction for the social feed.
 * Production impl: {@link FirestoreSocialRepository}.
 * Test impl: InMemorySocialRepository (test sources).
 */
public interface SocialRepository {

    SocialPost savePost(SocialPost post);

    Optional<SocialPost> findPost(String id);

    /** All posts, most-recent first. Visibility filtering happens in the service. */
    List<SocialPost> findAllPostsNewestFirst();

    void deletePost(String id);

    /** Every post written by [authorId]. */
    List<SocialPost> findPostsByAuthor(String authorId);

    /** Posts whose likedBy contains [uid]. */
    List<SocialPost> findPostsLikedBy(String uid);

    /** Atomically removes [uid] from the post's likedBy, leaving other likes untouched. */
    void removeLike(String postId, String uid);

    Comment saveComment(Comment comment);

    /** Comments for a post, oldest first. */
    List<Comment> findCommentsByPost(String postId);

    void deleteCommentsByPost(String postId);

    /** Every comment written by [authorId], on any post. */
    List<Comment> findCommentsByAuthor(String authorId);

    void deleteComment(String id);

    /**
     * Deletes these comments on [postId] and lowers its commentsCount by the number that still
     * existed, in one transaction: concurrent comments keep their count and a retry never
     * decrements twice. If the post is already gone the comments are still deleted.
     */
    void deleteCommentsOnPost(String postId, List<String> commentIds);

    PostReport saveReport(PostReport report);

    /** Reports filed by [reporterId]. */
    List<PostReport> findReportsByReporter(String reporterId);

    void deleteReport(String id);
}
