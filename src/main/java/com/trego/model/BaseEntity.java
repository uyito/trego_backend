package com.trego.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import com.google.cloud.Timestamp;

public abstract class BaseEntity {
    
    @JsonProperty("id")
    protected String id;
    
    @JsonProperty("createdAt")
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
    protected LocalDateTime createdAt;
    
    @JsonProperty("updatedAt")
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
    protected LocalDateTime updatedAt;
    
    public BaseEntity() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }
    
    public BaseEntity(String id) {
        this.id = id;
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }
    
    public void updateTimestamp() {
        this.updatedAt = LocalDateTime.now();
    }
    
    public Map<String, Object> toFirestoreMap() {
        Map<String, Object> map = new HashMap<>();
        map.put("id", this.id);
        map.put("createdAt", this.createdAt);
        map.put("updatedAt", this.updatedAt);
        return map;
    }
    
    // Getters and Setters
    public String getId() {
        return id;
    }
    
    public void setId(String id) {
        this.id = id;
    }
    
    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
    
    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
    
    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
    
    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
    
    /** Like timestampToLocalDateTime, but null (not "now") for a value it can't read. */
    protected static LocalDateTime timestampOrNull(Object timestamp) {
        if (timestamp instanceof Timestamp || timestamp instanceof Long || timestamp instanceof LocalDateTime
                || timestamp instanceof java.util.Map) {
            return timestampToLocalDateTime(timestamp);
        }
        return null;
    }

    private static int numberOr(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }

    protected static LocalDateTime timestampToLocalDateTime(Object timestamp) {
        if (timestamp instanceof Timestamp) {
            return ((Timestamp) timestamp).toDate().toInstant()
                    .atZone(ZoneId.systemDefault())
                    .toLocalDateTime();
        } else if (timestamp instanceof Long) {
            return Instant.ofEpochMilli((Long) timestamp)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDateTime();
        } else if (timestamp instanceof LocalDateTime) {
            return (LocalDateTime) timestamp;
        } else if (timestamp instanceof java.util.Map<?, ?> m && m.get("year") instanceof Number year
                && m.get("monthValue") instanceof Number month && m.get("dayOfMonth") instanceof Number day) {
            // Older backend writes stored LocalDateTime as a bean of its getters.
            return LocalDateTime.of(year.intValue(), month.intValue(), day.intValue(),
                    numberOr(m.get("hour")), numberOr(m.get("minute")), numberOr(m.get("second")),
                    numberOr(m.get("nano")));
        }
        return LocalDateTime.now();
    }
}