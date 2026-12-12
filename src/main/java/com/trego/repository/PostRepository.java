package com.trego.repository;

import com.trego.model.SocialPost;
import org.springframework.stereotype.Repository;

@Repository
public class PostRepository extends FirestoreRepository<SocialPost> {
    static final String COLLECTION = "social_posts";

    public PostRepository() {
        super(COLLECTION, SocialPost::fromFirestoreMap);
    }
}
