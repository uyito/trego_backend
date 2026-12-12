package com.trego.repository;

import com.trego.model.Club;

import java.util.List;
import java.util.Optional;

/** Storage for clubs. Production: FirestoreClubRepository. Tests: InMemoryClubRepository. */
public interface ClubRepository {

    /** Creates the club, assigning an id if it has none. */
    Club create(Club club);

    Optional<Club> findById(String clubId);

    Optional<Club> findByJoinCode(String joinCode);

    /** Clubs whose memberIds contain uid (owners are members of their own clubs). */
    List<Club> findByMember(String uid);

    /**
     * Atomically add a member unless the club already has maxMembers. Returns true if uid is a
     * member afterwards (added now or already there), false if the club is full or gone.
     */
    boolean addMember(String clubId, String uid, int maxMembers);

    /** Replace the club's join code. */
    void setJoinCode(String clubId, String joinCode);

    /** Atomically remove a member; no-op if absent. */
    void removeMember(String clubId, String uid);

    /** Delete the club document; no-op if absent. */
    void delete(String clubId);
}
