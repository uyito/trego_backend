package com.trego.service;

import com.trego.model.Club;
import com.trego.repository.ClubRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class InMemoryClubRepository implements ClubRepository {
    public final Map<String, Club> clubs = new LinkedHashMap<>();

    private static Club copy(Club c) {
        Club o = new Club();
        o.setId(c.getId());
        o.setName(c.getName());
        o.setOwnerId(c.getOwnerId());
        o.setMemberIds(new ArrayList<>(c.getMemberIds()));
        o.setJoinCode(c.getJoinCode());
        o.setCreatedAt(c.getCreatedAt());
        return o;
    }

    @Override
    public synchronized Club create(Club club) {
        if (club.getId() == null) {
            club.setId(UUID.randomUUID().toString());
        }
        if (club.getCreatedAt() == null) {
            club.setCreatedAt(Instant.now());
        }
        clubs.put(club.getId(), copy(club));
        return club;
    }

    @Override
    public synchronized Optional<Club> findById(String clubId) {
        Club c = clubs.get(clubId);
        return Optional.ofNullable(c == null ? null : copy(c));
    }

    @Override
    public synchronized Optional<Club> findByJoinCode(String joinCode) {
        return clubs.values().stream().filter(c -> joinCode.equals(c.getJoinCode())).findFirst().map(InMemoryClubRepository::copy);
    }

    @Override
    public synchronized List<Club> findByMember(String uid) {
        return clubs.values().stream().filter(c -> c.getMemberIds().contains(uid)).map(InMemoryClubRepository::copy).toList();
    }

    @Override
    public synchronized void addMember(String clubId, String uid) {
        Club c = clubs.get(clubId);
        if (c != null && !c.getMemberIds().contains(uid)) {
            c.getMemberIds().add(uid);
        }
    }

    @Override
    public synchronized void removeMember(String clubId, String uid) {
        Club c = clubs.get(clubId);
        if (c != null) {
            c.getMemberIds().remove(uid);
        }
    }
}
