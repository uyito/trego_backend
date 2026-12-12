package com.trego.service;

import com.trego.dto.billing.ClubDto;
import com.trego.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClubServiceTest {

    private BillingTestSupport t;
    private User alice;
    private User bob;
    private User carol;

    @BeforeEach
    void setUp() {
        t = new BillingTestSupport();
        alice = BillingTestSupport.user("alice");
        bob = BillingTestSupport.user("bob");
        carol = BillingTestSupport.user("carol");
    }

    private static void assertBillingError(Runnable r, HttpStatus status, String code) {
        assertThatThrownBy(r::run).isInstanceOf(BillingException.class).satisfies(e -> {
            assertThat(((BillingException) e).getStatus()).isEqualTo(status);
            assertThat(((BillingException) e).getCode()).isEqualTo(code);
        });
    }

    @Test
    void createMakesCallerOwnerAndMember() {
        ClubDto club = t.clubService.create(alice, "  Lakeside Runners ");
        assertThat(club.name()).isEqualTo("Lakeside Runners");
        assertThat(club.ownerId()).isEqualTo("alice");
        assertThat(club.role()).isEqualTo("OWNER");
        assertThat(club.memberIds()).containsExactly("alice");
        assertThat(club.joinCode()).hasSize(8).matches("[A-HJ-NP-Z2-9]+");
        assertThat(club.subscriptionActive()).isFalse();
    }

    @Test
    void createRejectsBadNames() {
        assertBillingError(() -> t.clubService.create(alice, " a "), HttpStatus.BAD_REQUEST, "INVALID_CLUB_NAME");
        assertBillingError(() -> t.clubService.create(alice, null), HttpStatus.BAD_REQUEST, "INVALID_CLUB_NAME");
        assertBillingError(() -> t.clubService.create(alice, "x".repeat(81)), HttpStatus.BAD_REQUEST, "INVALID_CLUB_NAME");
    }

    @Test
    void joinWithCodeIsCaseInsensitiveAndIdempotent() {
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        ClubDto joined = t.clubService.join(bob, " " + club.joinCode().toLowerCase() + " ");
        assertThat(joined.role()).isEqualTo("MEMBER");
        assertThat(joined.memberCount()).isEqualTo(2);
        t.clubService.join(bob, club.joinCode());
        assertThat(t.clubService.get(alice, club.id()).memberIds()).containsExactly("alice", "bob");
    }

    @Test
    void membersDoNotSeeJoinCodeOrMemberList() {
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        ClubDto asBob = t.clubService.join(bob, club.joinCode());
        assertThat(asBob.joinCode()).isNull();
        assertThat(asBob.memberIds()).isNull();
    }

    @Test
    void joinWithWrongCodeFails() {
        assertBillingError(() -> t.clubService.join(bob, "NOPE1234"), HttpStatus.NOT_FOUND, "INVALID_JOIN_CODE");
        assertBillingError(() -> t.clubService.join(bob, ""), HttpStatus.NOT_FOUND, "INVALID_JOIN_CODE");
    }

    @Test
    void nonMembersCannotSeeClub() {
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        assertBillingError(() -> t.clubService.get(carol, club.id()), HttpStatus.NOT_FOUND, "CLUB_NOT_FOUND");
        assertBillingError(() -> t.clubService.get(carol, "missing"), HttpStatus.NOT_FOUND, "CLUB_NOT_FOUND");
    }

    @Test
    void listMineReturnsOwnedAndJoinedClubs() {
        ClubDto a = t.clubService.create(alice, "Lakeside Runners");
        ClubDto b = t.clubService.create(carol, "Hill Climbers");
        t.clubService.join(alice, b.joinCode());
        assertThat(t.clubService.listMine(alice)).extracting(ClubDto::id).containsExactlyInAnyOrder(a.id(), b.id());
        assertThat(t.clubService.listMine(bob)).isEmpty();
    }

    @Test
    void ownerRemovesMemberAndMemberCanLeave() {
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        t.clubService.join(bob, club.joinCode());
        t.clubService.join(carol, club.joinCode());

        assertBillingError(() -> t.clubService.removeMember(bob, club.id(), "carol"), HttpStatus.FORBIDDEN, "NOT_CLUB_OWNER");
        t.clubService.removeMember(alice, club.id(), "carol");
        t.clubService.removeMember(bob, club.id(), "bob");
        assertThat(t.clubService.get(alice, club.id()).memberIds()).containsExactly("alice");
    }

    @Test
    void ownerCannotLeaveAndUnknownMemberIsNotFound() {
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        assertBillingError(() -> t.clubService.removeMember(alice, club.id(), "alice"), HttpStatus.BAD_REQUEST, "OWNER_CANNOT_LEAVE");
        assertBillingError(() -> t.clubService.removeMember(alice, club.id(), "zed"), HttpStatus.NOT_FOUND, "MEMBER_NOT_FOUND");
    }

    @Test
    void removedMemberLosesClubPremium() {
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        t.clubService.join(bob, club.joinCode());
        com.trego.model.BillingRecord r = new com.trego.model.BillingRecord(com.trego.model.BillingOwnerType.CLUB, club.id());
        r.setStatus("active");
        t.billing.put(r);
        assertThat(t.premium.hasPremium(bob)).isTrue();
        t.clubService.removeMember(alice, club.id(), "bob");
        assertThat(t.premium.hasPremium(bob)).isFalse();
    }

    @Test
    void removedMemberCannotRejoinWithOldCode() {
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        t.clubService.join(bob, club.joinCode());
        t.clubService.removeMember(alice, club.id(), "bob");

        assertBillingError(() -> t.clubService.join(bob, club.joinCode()), HttpStatus.NOT_FOUND, "INVALID_JOIN_CODE");
        String newCode = t.clubService.get(alice, club.id()).joinCode();
        assertThat(newCode).isNotEqualTo(club.joinCode()).hasSize(8);
    }

    @Test
    void memberLeavingKeepsTheCode() {
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        t.clubService.join(bob, club.joinCode());
        t.clubService.removeMember(bob, club.id(), "bob");
        assertThat(t.clubService.get(alice, club.id()).joinCode()).isEqualTo(club.joinCode());
    }

    @Test
    void ownerRotatesJoinCodeAndMembersCannot() {
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        t.clubService.join(bob, club.joinCode());
        assertBillingError(() -> t.clubService.rotateJoinCode(bob, club.id()), HttpStatus.FORBIDDEN, "NOT_CLUB_OWNER");
        assertBillingError(() -> t.clubService.rotateJoinCode(carol, club.id()), HttpStatus.NOT_FOUND, "CLUB_NOT_FOUND");

        ClubDto rotated = t.clubService.rotateJoinCode(alice, club.id());
        assertThat(rotated.joinCode()).isNotEqualTo(club.joinCode());
        assertBillingError(() -> t.clubService.join(carol, club.joinCode()), HttpStatus.NOT_FOUND, "INVALID_JOIN_CODE");
        assertThat(t.clubService.join(carol, rotated.joinCode()).memberCount()).isEqualTo(3);
    }

    @Test
    void fullClubRejectsNewMembersButNotExistingOnes() {
        t.props.setClubMaxMembers(2);
        ClubDto club = t.clubService.create(alice, "Lakeside Runners");
        t.clubService.join(bob, club.joinCode());
        assertBillingError(() -> t.clubService.join(carol, club.joinCode()), HttpStatus.CONFLICT, "CLUB_FULL");
        assertThat(t.clubService.join(bob, club.joinCode()).memberCount()).isEqualTo(2);
    }
}
