package com.trego.repository;

import com.trego.model.Comment;
import org.springframework.stereotype.Repository;

@Repository
public class CommentRepository extends FirestoreRepository<Comment> {
    static final String COLLECTION = "social_comments";

    public CommentRepository() {
        super(COLLECTION, Comment::fromFirestoreMap);
    }
}
