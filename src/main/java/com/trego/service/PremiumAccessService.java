package com.trego.service;

import com.trego.model.BillingOwnerType;
import com.trego.model.BillingRecord;
import com.trego.model.Club;
import com.trego.model.User;
import com.trego.repository.BillingRepository;
import com.trego.repository.ClubRepository;
import org.springframework.stereotype.Service;

/**
 * Decides whether a user has premium features. A user has premium if any of these hold:
 * their own Individual Premium subscription is active; they belong to a club whose Club
 * plan is active; they are inside the 7-day trial new accounts get; or they are an admin.
 * Paid access is read only from billing/* records, which only the verified Stripe webhook
 * writes, never from users/{uid}.subscriptionStatus (a display mirror).
 */
@Service
public class PremiumAccessService {

    public enum Source { INDIVIDUAL, CLUB, TRIAL, ADMIN }

    private final BillingRepository billingRepository;
    private final ClubRepository clubRepository;

    public PremiumAccessService(BillingRepository billingRepository, ClubRepository clubRepository) {
        this.billingRepository = billingRepository;
        this.clubRepository = clubRepository;
    }

    public boolean hasPremium(User user) {
        return premiumSource(user) != null;
    }

    /** The reason this user has premium, or null if they don't. */
    public Source premiumSource(User user) {
        if (user == null || user.getId() == null) {
            return null;
        }
        if (billingRepository.find(BillingOwnerType.USER, user.getId())
                .map(BillingRecord::isEntitled).orElse(false)) {
            return Source.INDIVIDUAL;
        }
        for (Club club : clubRepository.findByMember(user.getId())) {
            if (isClubActive(club.getId())) {
                return Source.CLUB;
            }
        }
        if (user.isTrialActive()) {
            return Source.TRIAL;
        }
        if (user.getRoles() != null && user.getRoles().contains("ADMIN")) {
            return Source.ADMIN;
        }
        return null;
    }

    public boolean isClubActive(String clubId) {
        return billingRepository.find(BillingOwnerType.CLUB, clubId)
                .map(BillingRecord::isEntitled).orElse(false);
    }
}
