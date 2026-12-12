package com.trego.repository;

import java.util.Map;

/** Exposes package-private helpers of FirestoreRepository to tests in other packages. */
public final class FirestoreRepositoryTestAccess {
    private FirestoreRepositoryTestAccess() {}

    public static Map<String, Object> withDocumentId(Map<String, Object> data, String id) {
        return FirestoreRepository.withDocumentId(data, id);
    }
}
