package com.trego.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A group (run club, gym, coach's team) that runs on Trego. The owner pays for the
 * Club plan; while it is active, every member gets premium features.
 * Stored in Firestore at clubs/{id}. The owner is always in memberIds.
 */
public class Club {

    private String id;
    private String name;
    private String ownerId;
    private List<String> memberIds = new ArrayList<>();
    private String joinCode;
    private Instant createdAt;

    public Club() {
    }

    public boolean isOwner(String uid) {
        return uid != null && uid.equals(ownerId);
    }

    public boolean isMember(String uid) {
        return uid != null && memberIds != null && memberIds.contains(uid);
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }
    public List<String> getMemberIds() { return memberIds; }
    public void setMemberIds(List<String> memberIds) { this.memberIds = memberIds; }
    public String getJoinCode() { return joinCode; }
    public void setJoinCode(String joinCode) { this.joinCode = joinCode; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
