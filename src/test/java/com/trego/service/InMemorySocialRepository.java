package com.trego.service;

import com.trego.model.Comment;
import com.trego.model.PostReport;
import com.trego.model.SocialPost;
import com.trego.repository.SocialRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * In-memory {@link SocialRepository} for unit tests. Posts are returned
 * newest-first by insertion order (deterministic, independent of wall-clock).
 * Posts are copied on the way in and out, like a real store, so a change only
 * sticks if it is written back.
 */
public class InMemorySocialRepository implements SocialRepository {

    final List<SocialPost> posts = new ArrayList<>();   // oldest-first insertion order
    final List<Comment> comments = new ArrayList<>();
    final List<PostReport> reports = new ArrayList<>();

    @Override
    public SocialPost savePost(SocialPost post) {
        if (post.getId() == null) {
            post.setId(UUID.randomUUID().toString());
            posts.add(copy(post));
        } else {
            replace(posts, copy(post), post.getId());
            if (posts.stream().noneMatch(p -> p.getId().equals(post.getId()))) {
                posts.add(copy(post));
            }
        }
        return post;
    }

    @Override
    public Optional<SocialPost> findPost(String id) {
        return posts.stream().filter(p -> id.equals(p.getId())).findFirst().map(InMemorySocialRepository::copy);
    }

    @Override
    public List<SocialPost> findAllPostsNewestFirst() {
        List<SocialPost> out = new ArrayList<>();
        for (SocialPost p : posts) out.add(copy(p));
        java.util.Collections.reverse(out);
        return out;
    }

    @Override
    public void deletePost(String id) {
        posts.removeIf(p -> id.equals(p.getId()));
    }

    @Override
    public List<SocialPost> findPostsByAuthor(String authorId) {
        List<SocialPost> out = new ArrayList<>();
        for (SocialPost p : posts) {
            if (authorId.equals(p.getAuthorId())) out.add(copy(p));
        }
        return out;
    }

    @Override
    public List<SocialPost> findPostsLikedBy(String uid) {
        List<SocialPost> out = new ArrayList<>();
        for (SocialPost p : posts) {
            if (p.getLikedBy().contains(uid)) out.add(copy(p));
        }
        return out;
    }

    @Override
    public void removeLike(String postId, String uid) {
        for (SocialPost p : posts) {
            if (postId.equals(p.getId())) p.getLikedBy().removeIf(uid::equals);
        }
    }

    @Override
    public Comment saveComment(Comment comment) {
        if (comment.getId() == null) {
            comment.setId(UUID.randomUUID().toString());
        }
        comments.add(comment);
        return comment;
    }

    @Override
    public List<Comment> findCommentsByPost(String postId) {
        List<Comment> out = new ArrayList<>();
        for (Comment c : comments) {
            if (postId.equals(c.getPostId())) out.add(c);
        }
        return out;
    }

    @Override
    public void deleteCommentsByPost(String postId) {
        comments.removeIf(c -> postId.equals(c.getPostId()));
    }

    @Override
    public List<Comment> findCommentsByAuthor(String authorId) {
        List<Comment> out = new ArrayList<>();
        for (Comment c : comments) {
            if (authorId.equals(c.getAuthorId())) out.add(c);
        }
        return out;
    }

    @Override
    public void deleteComment(String id) {
        comments.removeIf(c -> id.equals(c.getId()));
    }

    @Override
    public void deleteCommentsOnPost(String postId, List<String> commentIds) {
        int removed = 0;
        for (String id : commentIds) {
            if (comments.removeIf(c -> id.equals(c.getId()))) removed++;
        }
        for (SocialPost p : posts) {
            if (postId.equals(p.getId())) p.setCommentsCount(p.getCommentsCount() - removed);
        }
    }

    @Override
    public PostReport saveReport(PostReport report) {
        if (report.getId() == null) {
            report.setId(UUID.randomUUID().toString());
        }
        reports.add(report);
        return report;
    }

    @Override
    public List<PostReport> findReportsByReporter(String reporterId) {
        List<PostReport> out = new ArrayList<>();
        for (PostReport r : reports) {
            if (reporterId.equals(r.getReporterId())) out.add(r);
        }
        return out;
    }

    @Override
    public void deleteReport(String id) {
        reports.removeIf(r -> id.equals(r.getId()));
    }

    private static SocialPost copy(SocialPost post) {
        SocialPost c = SocialPost.fromFirestoreMap(post.toFirestoreMap());
        c.setCreatedAt(post.getCreatedAt());
        c.setUpdatedAt(post.getUpdatedAt());
        return c;
    }

    private static void replace(List<SocialPost> list, SocialPost post, String id) {
        for (int i = 0; i < list.size(); i++) {
            if (id.equals(list.get(i).getId())) {
                list.set(i, post);
                return;
            }
        }
    }
}
