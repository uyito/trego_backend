package com.trego.repository;

import com.google.api.core.ApiFutures;
import com.google.cloud.firestore.CollectionReference;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.SetOptions;
import com.google.cloud.firestore.WriteResult;
import com.trego.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The app also writes users/{uid}; backend saves must merge, not replace. */
class UserRepositoryMergeTest {

    @SuppressWarnings("unchecked")
    private DocumentReference wire(FirestoreRepository<?> repo, String collection) {
        Firestore firestore = mock(Firestore.class);
        CollectionReference col = mock(CollectionReference.class);
        DocumentReference doc = mock(DocumentReference.class);
        when(firestore.collection(collection)).thenReturn(col);
        when(col.document(any())).thenReturn(doc);
        WriteResult wr = mock(WriteResult.class);
        when(doc.set(anyMap(), any(SetOptions.class))).thenReturn(ApiFutures.immediateFuture(wr));
        when(doc.set(anyMap())).thenReturn(ApiFutures.immediateFuture(wr));
        ReflectionTestUtils.setField(repo, "firestore", firestore);
        return doc;
    }

    @Test
    void userSaveAndUpdateMerge() throws Exception {
        UserRepository repo = new UserRepository();
        DocumentReference doc = wire(repo, "users");
        User u = new User("u1");
        repo.save(u);
        repo.update(u);
        verify(doc, org.mockito.Mockito.times(2)).set(anyMap(), eq(SetOptions.merge()));
        verify(doc, never()).set(anyMap());
    }

    @Test
    void otherCollectionsStillReplace() throws Exception {
        UserProfileRepository repo = new UserProfileRepository();
        DocumentReference doc = wire(repo, "userProfiles");
        com.trego.model.UserProfile p = new com.trego.model.UserProfile();
        p.setId("p1");
        repo.save(p);
        verify(doc).set(anyMap());
        verify(doc, never()).set(anyMap(), any(SetOptions.class));
    }
}
