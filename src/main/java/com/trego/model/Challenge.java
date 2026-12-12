package com.trego.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A fitness challenge. Stored in the top-level {@code challenges} collection, written only by the
 * backend. The Flutter {@code RealtimeNotificationManager} listens to this collection with
 * {@code participants array-contains <uid>} and {@code status == "active"} and reads {@code name},
 * {@code lastUpdate} (a plain string) and {@code participants}, so those field names and types are
 * part of the app contract.
 */
public class Challenge {

    public static final String STATUS_UPCOMING = "upcoming";
    public static final String STATUS_ACTIVE = "active";
    public static final String STATUS_COMPLETED = "completed";
    /** Everyone left. Hidden from every endpoint. */
    public static final String STATUS_CANCELLED = "cancelled";

    private String id;
    private String title;
    private String description;
    private String type;
    private int target;
    private int durationDays;
    private Instant startDate;
    private Instant endDate;
    private boolean publicChallenge;
    private Integer maxParticipants;
    private String creatorId;
    private String creatorName;
    /** Participant uids, in join order. */
    private List<String> participants = new ArrayList<>();
    /** Per-participant details keyed by uid. */
    private Map<String, Member> members = new LinkedHashMap<>();
    private String status;
    /** Human-readable note on the latest change, shown by the app's realtime listener. */
    private String lastUpdate;
    /** Present on private challenges only; needed to join one. */
    private String inviteCode;
    private Instant createdAt;
    private Instant updatedAt;

    /** A participant's display name and join time. */
    public static class Member {
        private String name;
        private Instant joinedAt;

        public Member() {}

        public Member(String name, Instant joinedAt) {
            this.name = name;
            this.joinedAt = joinedAt;
        }

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public Instant getJoinedAt() { return joinedAt; }
        public void setJoinedAt(Instant joinedAt) { this.joinedAt = joinedAt; }
    }

    public boolean isParticipant(String uid) {
        return uid != null && participants.contains(uid);
    }

    public void addParticipant(String uid, String name, Instant joinedAt) {
        if (!participants.contains(uid)) {
            participants.add(uid);
        }
        members.put(uid, new Member(name, joinedAt));
    }

    public void removeParticipant(String uid) {
        participants.remove(uid);
        members.remove(uid);
    }

    /** Deep enough copy for the in-memory test repository and transaction retries. */
    public Challenge copy() {
        Challenge c = new Challenge();
        c.id = id;
        c.title = title;
        c.description = description;
        c.type = type;
        c.target = target;
        c.durationDays = durationDays;
        c.startDate = startDate;
        c.endDate = endDate;
        c.publicChallenge = publicChallenge;
        c.maxParticipants = maxParticipants;
        c.creatorId = creatorId;
        c.creatorName = creatorName;
        c.participants = new ArrayList<>(participants);
        c.members = new LinkedHashMap<>();
        members.forEach((uid, m) -> c.members.put(uid, new Member(m.getName(), m.getJoinedAt())));
        c.status = status;
        c.lastUpdate = lastUpdate;
        c.inviteCode = inviteCode;
        c.createdAt = createdAt;
        c.updatedAt = updatedAt;
        return c;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public int getTarget() { return target; }
    public void setTarget(int target) { this.target = target; }

    public int getDurationDays() { return durationDays; }
    public void setDurationDays(int durationDays) { this.durationDays = durationDays; }

    public Instant getStartDate() { return startDate; }
    public void setStartDate(Instant startDate) { this.startDate = startDate; }

    public Instant getEndDate() { return endDate; }
    public void setEndDate(Instant endDate) { this.endDate = endDate; }

    public boolean isPublic() { return publicChallenge; }
    public void setPublic(boolean publicChallenge) { this.publicChallenge = publicChallenge; }

    public Integer getMaxParticipants() { return maxParticipants; }
    public void setMaxParticipants(Integer maxParticipants) { this.maxParticipants = maxParticipants; }

    public String getCreatorId() { return creatorId; }
    public void setCreatorId(String creatorId) { this.creatorId = creatorId; }

    public String getCreatorName() { return creatorName; }
    public void setCreatorName(String creatorName) { this.creatorName = creatorName; }

    public List<String> getParticipants() { return participants; }
    public void setParticipants(List<String> participants) {
        this.participants = participants != null ? participants : new ArrayList<>();
    }

    public Map<String, Member> getMembers() { return members; }
    public void setMembers(Map<String, Member> members) {
        this.members = members != null ? members : new LinkedHashMap<>();
    }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getLastUpdate() { return lastUpdate; }
    public void setLastUpdate(String lastUpdate) { this.lastUpdate = lastUpdate; }

    public String getInviteCode() { return inviteCode; }
    public void setInviteCode(String inviteCode) { this.inviteCode = inviteCode; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
