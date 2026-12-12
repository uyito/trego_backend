package com.trego.service;

import com.trego.config.BillingProperties;
import com.trego.dto.billing.ClubDto;
import com.trego.model.Club;
import com.trego.model.User;
import com.trego.repository.ClubRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Clubs: an owner creates one, shares its join code, and members join with the code.
 * While the owner's Club plan is active, every member has premium features.
 */
@Service
public class ClubService {

    static final int MIN_NAME = 2;
    static final int MAX_NAME = 80;
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // no 0/O, 1/I
    private static final int CODE_LENGTH = 8;

    private final ClubRepository clubRepository;
    private final PremiumAccessService premiumAccessService;
    private final BillingProperties props;
    private final SecureRandom random = new SecureRandom();

    public ClubService(ClubRepository clubRepository, PremiumAccessService premiumAccessService,
                       BillingProperties props) {
        this.clubRepository = clubRepository;
        this.premiumAccessService = premiumAccessService;
        this.props = props;
    }

    public ClubDto create(User owner, String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.length() < MIN_NAME || trimmed.length() > MAX_NAME) {
            throw new BillingException(HttpStatus.BAD_REQUEST, "INVALID_CLUB_NAME",
                    "Club name must be between " + MIN_NAME + " and " + MAX_NAME + " characters");
        }
        Club club = new Club();
        club.setName(trimmed);
        club.setOwnerId(owner.getId());
        club.setMemberIds(new ArrayList<>(List.of(owner.getId())));
        club.setJoinCode(newUniqueCode());
        return toDto(clubRepository.create(club), owner.getId());
    }

    public List<ClubDto> listMine(User user) {
        return clubRepository.findByMember(user.getId()).stream()
                .map(c -> toDto(c, user.getId()))
                .toList();
    }

    public ClubDto get(User user, String clubId) {
        return toDto(requireMembership(user, clubId), user.getId());
    }

    public ClubDto join(User user, String code) {
        String normalized = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        Club club = normalized.isEmpty() ? null : clubRepository.findByJoinCode(normalized).orElse(null);
        if (club == null) {
            throw new BillingException(HttpStatus.NOT_FOUND, "INVALID_JOIN_CODE", "No club matches that code");
        }
        if (!club.isMember(user.getId())) {
            if (!clubRepository.addMember(club.getId(), user.getId(), props.getClubMaxMembers())) {
                throw new BillingException(HttpStatus.CONFLICT, "CLUB_FULL",
                        "This club has reached its limit of " + props.getClubMaxMembers() + " members");
            }
            club.getMemberIds().add(user.getId());
        }
        return toDto(club, user.getId());
    }

    /** The owner replaces the join code, so the old one stops working. */
    public ClubDto rotateJoinCode(User caller, String clubId) {
        Club club = requireMembership(caller, clubId);
        if (!club.isOwner(caller.getId())) {
            throw new BillingException(HttpStatus.FORBIDDEN, "NOT_CLUB_OWNER", "Only the club owner can change the join code");
        }
        String code = newUniqueCode();
        clubRepository.setJoinCode(clubId, code);
        club.setJoinCode(code);
        return toDto(club, caller.getId());
    }

    /** The owner removes a member, or a member removes themself (leaves). */
    public void removeMember(User caller, String clubId, String memberId) {
        Club club = requireMembership(caller, clubId);
        boolean self = caller.getId().equals(memberId);
        if (club.isOwner(memberId)) {
            throw new BillingException(HttpStatus.BAD_REQUEST, "OWNER_CANNOT_LEAVE",
                    "The owner cannot leave their own club");
        }
        if (!self && !club.isOwner(caller.getId())) {
            throw new BillingException(HttpStatus.FORBIDDEN, "NOT_CLUB_OWNER", "Only the club owner can remove members");
        }
        if (!club.isMember(memberId)) {
            throw new BillingException(HttpStatus.NOT_FOUND, "MEMBER_NOT_FOUND", "That user is not in this club");
        }
        clubRepository.removeMember(clubId, memberId);
        if (!self) {
            // A removed member still knows the code; replace it so they cannot rejoin.
            clubRepository.setJoinCode(clubId, newUniqueCode());
        }
    }

    private Club requireMembership(User user, String clubId) {
        // 404 rather than 403 for clubs the caller is not in, so club IDs cannot be probed.
        return clubRepository.findById(clubId)
                .filter(c -> c.isMember(user.getId()) || c.isOwner(user.getId()))
                .orElseThrow(() -> new BillingException(HttpStatus.NOT_FOUND, "CLUB_NOT_FOUND", "Club not found"));
    }

    private String newUniqueCode() {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder sb = new StringBuilder(CODE_LENGTH);
            for (int i = 0; i < CODE_LENGTH; i++) {
                sb.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
            }
            String code = sb.toString();
            if (clubRepository.findByJoinCode(code).isEmpty()) {
                return code;
            }
        }
        throw new IllegalStateException("Could not generate a unique club join code");
    }

    private ClubDto toDto(Club c, String viewerId) {
        boolean owner = c.isOwner(viewerId);
        List<String> members = c.getMemberIds() == null ? List.of() : c.getMemberIds();
        return new ClubDto(c.getId(), c.getName(), c.getOwnerId(), owner ? "OWNER" : "MEMBER", members.size(),
                owner ? List.copyOf(members) : null, owner ? c.getJoinCode() : null,
                premiumAccessService.isClubActive(c.getId()), c.getCreatedAt());
    }
}
