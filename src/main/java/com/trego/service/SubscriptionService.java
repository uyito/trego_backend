package com.trego.service;

import com.stripe.exception.EventDataObjectDeserializationException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.StripeObject;
import com.stripe.model.Subscription;
import com.stripe.model.SubscriptionItem;
import com.trego.config.BillingProperties;
import com.trego.dto.billing.CheckoutSessionDto;
import com.trego.dto.billing.ClubSubscriptionDto;
import com.trego.dto.billing.PlanDto;
import com.trego.dto.billing.PortalSessionDto;
import com.trego.dto.billing.SubscriptionInfoDto;
import com.trego.dto.billing.SubscriptionStatusDto;
import com.trego.model.BillingOwnerType;
import com.trego.model.BillingRecord;
import com.trego.model.Club;
import com.trego.model.Plan;
import com.trego.model.User;
import com.trego.repository.BillingRepository;
import com.trego.repository.ClubRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Subscriptions: Stripe Checkout to start one, the Stripe customer portal to manage or
 * cancel one, and the Stripe webhook to keep Firestore in step with Stripe.
 * Firestore (billing/{OWNERTYPE}_{ownerId}) is only ever changed to an active state by a
 * signature-verified webhook, never by the app.
 */
@Service
public class SubscriptionService {

    private static final Logger logger = LoggerFactory.getLogger(SubscriptionService.class);

    static final String META_OWNER_TYPE = "ownerType";
    static final String META_OWNER_ID = "ownerId";
    static final String META_PLAN = "plan";
    static final String META_USER_ID = "userId";

    public enum WebhookOutcome { APPLIED, IGNORED }

    private final BillingProperties props;
    private final StripeGateway stripe;
    private final BillingRepository billingRepository;
    private final ClubRepository clubRepository;
    private final PremiumAccessService premiumAccessService;

    public SubscriptionService(BillingProperties props, StripeGateway stripe, BillingRepository billingRepository,
                               ClubRepository clubRepository, PremiumAccessService premiumAccessService) {
        this.props = props;
        this.stripe = stripe;
        this.billingRepository = billingRepository;
        this.clubRepository = clubRepository;
        this.premiumAccessService = premiumAccessService;
    }

    // ---------------------------------------------------------------- plans

    public List<PlanDto> listPlans() {
        return Arrays.stream(Plan.values())
                .map(p -> new PlanDto(p.name(), p.getDisplayName(), p.getUnitAmountCents(), p.getCurrency(),
                        p.getInterval(), p.getOwnerType().name(),
                        props.isCheckoutConfigured() && notBlank(props.priceIdFor(p))))
                .toList();
    }

    // ---------------------------------------------------------------- checkout

    public CheckoutSessionDto startCheckout(User caller, String planName, String clubId) {
        Plan plan = Plan.fromString(planName);
        if (plan == null) {
            throw new BillingException(HttpStatus.BAD_REQUEST, "INVALID_PLAN",
                    "plan must be one of " + Arrays.toString(Plan.values()));
        }
        String priceId = props.priceIdFor(plan);
        if (!props.isCheckoutConfigured() || !notBlank(priceId)) {
            throw new BillingException(HttpStatus.SERVICE_UNAVAILABLE, "BILLING_NOT_CONFIGURED",
                    "Payments are not set up yet");
        }

        BillingOwnerType ownerType = plan.getOwnerType();
        String ownerId;
        String customerName;
        if (ownerType == BillingOwnerType.CLUB) {
            Club club = requireOwnedClub(caller, clubId);
            ownerId = club.getId();
            customerName = club.getName();
        } else {
            ownerId = caller.getId();
            customerName = displayName(caller);
        }

        BillingRecord existing = billingRepository.find(ownerType, ownerId)
                .orElse(new BillingRecord(ownerType, ownerId));
        if (existing.isEntitled()) {
            throw new BillingException(HttpStatus.CONFLICT, "ALREADY_SUBSCRIBED",
                    "This subscription is already active. Use the billing portal to manage it.");
        }

        Map<String, String> metadata = Map.of(
                META_OWNER_TYPE, ownerType.name(),
                META_OWNER_ID, ownerId,
                META_PLAN, plan.name(),
                META_USER_ID, caller.getId());

        try {
            closePendingCheckout(existing);
            String customerId = ensureCustomer(existing, caller.getEmail(), customerName, metadata);
            StripeGateway.CheckoutSession session = stripe.createCheckoutSession(new StripeGateway.CheckoutRequest(
                    customerId, priceId, ownerType.name() + ":" + ownerId, metadata,
                    withSessionIdParam(props.getSuccessUrl()), props.getCancelUrl(), props.isAllowPromotionCodes()));
            rememberPendingCheckout(ownerType, ownerId, session.id());
            logger.info("Checkout session {} created for {} {} plan {}", session.id(), ownerType, ownerId, plan);
            return new CheckoutSessionDto(session.id(), session.url());
        } catch (StripeException e) {
            throw stripeFailure("checkout", e);
        }
    }

    /**
     * Only one Checkout session per owner may be open, so a double tap or two devices cannot
     * produce two paid subscriptions. An open earlier session is expired; a completed one whose
     * webhook has not arrived yet blocks a new checkout until it does.
     */
    private void closePendingCheckout(BillingRecord existing) throws StripeException {
        String pending = existing.getPendingCheckoutSessionId();
        if (!notBlank(pending)) {
            return;
        }
        String status = stripe.checkoutSessionStatus(pending);
        if ("open".equals(status)) {
            stripe.expireCheckoutSession(pending);
        } else if ("complete".equals(status)) {
            throw new BillingException(HttpStatus.CONFLICT, "CHECKOUT_IN_PROGRESS",
                    "A payment for this plan is already being processed. Try again in a minute.");
        }
    }

    /** Records the new session; if another request recorded one in the meantime, expire that one. */
    private void rememberPendingCheckout(BillingOwnerType ownerType, String ownerId, String sessionId) {
        String[] replaced = {null};
        billingRepository.update(ownerType, ownerId, r -> {
            replaced[0] = r.getPendingCheckoutSessionId();
            r.setPendingCheckoutSessionId(sessionId);
            return r;
        });
        String other = replaced[0];
        if (notBlank(other) && !other.equals(sessionId)) {
            try {
                if ("open".equals(stripe.checkoutSessionStatus(other))) {
                    stripe.expireCheckoutSession(other);
                }
            } catch (StripeException e) {
                logger.warn("Could not expire superseded checkout session {}: {}", other, e.getMessage());
            }
        }
    }

    // ---------------------------------------------------------------- portal

    public PortalSessionDto openPortal(User caller, String clubId) {
        if (!notBlank(props.getStripeSecretKey())) {
            throw new BillingException(HttpStatus.SERVICE_UNAVAILABLE, "BILLING_NOT_CONFIGURED",
                    "Payments are not set up yet");
        }
        BillingOwnerType ownerType;
        String ownerId;
        if (notBlank(clubId)) {
            ownerType = BillingOwnerType.CLUB;
            ownerId = requireOwnedClub(caller, clubId).getId();
        } else {
            ownerType = BillingOwnerType.USER;
            ownerId = caller.getId();
        }
        String customerId = billingRepository.find(ownerType, ownerId)
                .map(BillingRecord::getStripeCustomerId)
                .filter(SubscriptionService::notBlank)
                .orElseThrow(() -> new BillingException(HttpStatus.NOT_FOUND, "NO_BILLING_ACCOUNT",
                        "There is no billing account yet. Start a subscription first."));
        try {
            return new PortalSessionDto(stripe.createPortalSession(customerId, props.getPortalReturnUrl()));
        } catch (StripeException e) {
            throw stripeFailure("portal", e);
        }
    }

    // ---------------------------------------------------------------- status

    public SubscriptionStatusDto getStatus(User user) {
        PremiumAccessService.Source source = premiumAccessService.premiumSource(user);
        SubscriptionInfoDto individual = billingRepository.find(BillingOwnerType.USER, user.getId())
                .filter(r -> r.getPlan() != null || !BillingRecord.STATUS_NONE.equals(r.getStatus()))
                .map(SubscriptionService::toInfo)
                .orElse(null);
        List<ClubSubscriptionDto> clubs = new ArrayList<>();
        for (Club club : clubRepository.findByMember(user.getId())) {
            SubscriptionInfoDto info = billingRepository.find(BillingOwnerType.CLUB, club.getId())
                    .map(SubscriptionService::toInfo).orElse(null);
            clubs.add(new ClubSubscriptionDto(club.getId(), club.getName(),
                    club.isOwner(user.getId()) ? "OWNER" : "MEMBER", info));
        }
        return new SubscriptionStatusDto(source != null, source == null ? null : source.name(), individual, clubs);
    }

    // ---------------------------------------------------------------- webhook

    public WebhookOutcome handleWebhook(String payload, String signatureHeader) {
        if (!props.isWebhookConfigured()) {
            throw new BillingException(HttpStatus.SERVICE_UNAVAILABLE, "WEBHOOK_NOT_CONFIGURED",
                    "Webhook signing secret is not set");
        }
        if (payload == null || !notBlank(signatureHeader)) {
            throw new BillingException(HttpStatus.BAD_REQUEST, "INVALID_SIGNATURE", "Missing Stripe-Signature");
        }
        Event event;
        try {
            event = stripe.parseWebhookEvent(payload, signatureHeader);
        } catch (SignatureVerificationException e) {
            logger.warn("Rejected Stripe webhook with bad signature");
            throw new BillingException(HttpStatus.BAD_REQUEST, "INVALID_SIGNATURE", "Signature verification failed");
        } catch (RuntimeException e) {
            throw new BillingException(HttpStatus.BAD_REQUEST, "INVALID_PAYLOAD", "Could not parse webhook payload");
        }

        String type = event.getType();
        logger.info("Stripe webhook {} ({})", event.getId(), type);
        return switch (type) {
            case "checkout.session.completed" -> onCheckoutCompleted(event);
            case "customer.subscription.created",
                 "customer.subscription.updated",
                 "customer.subscription.deleted" -> onSubscriptionChanged(event);
            default -> WebhookOutcome.IGNORED;
        };
    }

    private WebhookOutcome onCheckoutCompleted(Event event) {
        Optional<com.stripe.model.checkout.Session> obj = dataObject(event, com.stripe.model.checkout.Session.class);
        if (obj.isEmpty()) {
            return WebhookOutcome.IGNORED;
        }
        com.stripe.model.checkout.Session session = obj.get();
        if (!"subscription".equals(session.getMode())) {
            return WebhookOutcome.IGNORED;
        }
        Owner owner = ownerFrom(session.getMetadata());
        if (owner == null) {
            logger.warn("checkout.session.completed {} has no Trego owner metadata; ignored", session.getId());
            return WebhookOutcome.IGNORED;
        }
        Plan plan = Plan.fromString(session.getMetadata().get(META_PLAN));
        billingRepository.update(owner.type(), owner.id(), r -> {
            if (r.getStripeCustomerId() == null) {
                r.setStripeCustomerId(session.getCustomer());
            }
            if (session.getId() != null && session.getId().equals(r.getPendingCheckoutSessionId())) {
                r.setPendingCheckoutSessionId(null);
            }
            // Link the new subscription unless a different one is already active.
            if (!r.isEntitled() || r.getStripeSubscriptionId() == null) {
                r.setStripeSubscriptionId(session.getSubscription());
                if (plan != null && plan.getOwnerType() == owner.type()) {
                    r.setPlan(plan);
                }
            }
            return r;
        });
        return WebhookOutcome.APPLIED;
    }

    private WebhookOutcome onSubscriptionChanged(Event event) {
        Optional<Subscription> obj = dataObject(event, Subscription.class);
        if (obj.isEmpty() || !notBlank(obj.get().getId())) {
            return WebhookOutcome.IGNORED;
        }
        // Store what Stripe has now, not the event's snapshot: events can arrive out of order or
        // in the same second, and endpoints on newer API versions move fields off the subscription.
        // Reading at the library's pinned API version avoids both. A failed read returns 502 so
        // Stripe delivers the event again.
        Subscription sub;
        try {
            sub = stripe.retrieveSubscription(obj.get().getId());
        } catch (StripeException e) {
            throw stripeFailure("subscription read", e);
        }
        Owner owner = ownerFrom(sub.getMetadata());
        if (owner == null) {
            logger.warn("Subscription {} has no Trego owner metadata; ignored", sub.getId());
            return WebhookOutcome.IGNORED;
        }
        Plan plan = props.planForPriceId(firstPriceId(sub));
        if (plan == null) {
            plan = Plan.fromString(sub.getMetadata().get(META_PLAN));
        }
        if (plan != null && plan.getOwnerType() != owner.type()) {
            logger.warn("Subscription {} plan {} does not match owner type {}; ignored", sub.getId(), plan, owner.type());
            return WebhookOutcome.IGNORED;
        }
        String status = "customer.subscription.deleted".equals(event.getType()) ? "canceled" : sub.getStatus();
        boolean incomingEntitled = status != null && BillingRecord.ENTITLED_STATUSES.contains(status);
        long created = event.getCreated() == null ? 0L : event.getCreated();
        final Plan resolvedPlan = plan;
        boolean[] applied = {false};
        String[] duplicateOf = {null};

        BillingRecord stored = billingRepository.update(owner.type(), owner.id(), r -> {
            applied[0] = false; // the store may retry this function
            duplicateOf[0] = null;
            if (created < r.getLastEventCreated()) {
                return null; // an older event; a newer one already stored a fresher read
            }
            boolean otherSubscription = r.getStripeSubscriptionId() != null
                    && !r.getStripeSubscriptionId().equals(sub.getId());
            if (otherSubscription && r.isEntitled() && !incomingEntitled) {
                return null; // an old subscription ending must not cancel the current active one
            }
            if (otherSubscription && r.isEntitled()) {
                duplicateOf[0] = r.getStripeSubscriptionId();
            }
            r.setStripeSubscriptionId(sub.getId());
            if (sub.getCustomer() != null) {
                r.setStripeCustomerId(sub.getCustomer());
            }
            if (resolvedPlan != null) {
                r.setPlan(resolvedPlan);
            }
            r.setStatus(status);
            r.setCurrentPeriodEnd(sub.getCurrentPeriodEnd() == null ? null
                    : Instant.ofEpochSecond(sub.getCurrentPeriodEnd()));
            r.setCancelAtPeriodEnd(Boolean.TRUE.equals(sub.getCancelAtPeriodEnd()));
            r.setLastEventCreated(created);
            applied[0] = true;
            return r;
        });

        if (duplicateOf[0] != null) {
            // Should not happen with one open checkout per owner, but if it does a person pays twice.
            logger.error("DUPLICATE_SUBSCRIPTION {} {} has two active subscriptions: {} (older) and {} (kept). "
                    + "Cancel and refund the older one in Stripe.", owner.type(), owner.id(), duplicateOf[0], sub.getId());
        }
        if (owner.type() == BillingOwnerType.USER && applied[0]) {
            billingRepository.mirrorUserSubscription(owner.id(),
                    stored.isEntitled() ? "PREMIUM" : "FREE",
                    stored.isEntitled() ? stored.getStripeSubscriptionId() : null);
        }
        return applied[0] ? WebhookOutcome.APPLIED : WebhookOutcome.IGNORED;
    }

    // ---------------------------------------------------------------- helpers

    private Club requireOwnedClub(User caller, String clubId) {
        if (!notBlank(clubId)) {
            throw new BillingException(HttpStatus.BAD_REQUEST, "CLUB_ID_REQUIRED", "clubId is required for the Club plan");
        }
        Club club = clubRepository.findById(clubId)
                .filter(c -> c.isMember(caller.getId()) || c.isOwner(caller.getId()))
                .orElseThrow(() -> new BillingException(HttpStatus.NOT_FOUND, "CLUB_NOT_FOUND", "Club not found"));
        if (!club.isOwner(caller.getId())) {
            throw new BillingException(HttpStatus.FORBIDDEN, "NOT_CLUB_OWNER", "Only the club owner can manage billing");
        }
        return club;
    }

    private String ensureCustomer(BillingRecord existing, String email, String name, Map<String, String> metadata)
            throws StripeException {
        if (notBlank(existing.getStripeCustomerId())) {
            return existing.getStripeCustomerId();
        }
        // Same key for the same owner, so two racing requests get one Stripe customer.
        String created = stripe.createCustomer(email, name, metadata,
                "trego-customer-" + existing.getOwnerType().name() + "-" + existing.getOwnerId());
        // Keep whichever customer was stored first if two checkouts raced.
        BillingRecord stored = billingRepository.update(existing.getOwnerType(), existing.getOwnerId(), r -> {
            if (notBlank(r.getStripeCustomerId())) {
                return null;
            }
            r.setStripeCustomerId(created);
            return r;
        });
        return stored.getStripeCustomerId();
    }

    private static <T extends StripeObject> Optional<T> dataObject(Event event, Class<T> type) {
        EventDataObjectDeserializer d = event.getDataObjectDeserializer();
        StripeObject obj = d.getObject().orElse(null);
        if (obj == null) {
            // The event's API version differs from stripe-java's; fall back to a lenient parse.
            try {
                obj = d.deserializeUnsafe();
            } catch (EventDataObjectDeserializationException e) {
                logger.warn("Could not deserialize Stripe event {}: {}", event.getId(), e.getMessage());
                return Optional.empty();
            }
        }
        return type.isInstance(obj) ? Optional.of(type.cast(obj)) : Optional.empty();
    }

    private static String firstPriceId(Subscription sub) {
        if (sub.getItems() == null || sub.getItems().getData() == null || sub.getItems().getData().isEmpty()) {
            return null;
        }
        SubscriptionItem item = sub.getItems().getData().get(0);
        return item.getPrice() == null ? null : item.getPrice().getId();
    }

    private record Owner(BillingOwnerType type, String id) {
    }

    private static Owner ownerFrom(Map<String, String> metadata) {
        if (metadata == null) {
            return null;
        }
        String type = metadata.get(META_OWNER_TYPE);
        String id = metadata.get(META_OWNER_ID);
        if (!notBlank(type) || !notBlank(id)) {
            return null;
        }
        try {
            return new Owner(BillingOwnerType.valueOf(type), id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static SubscriptionInfoDto toInfo(BillingRecord r) {
        return new SubscriptionInfoDto(r.getPlan() == null ? null : r.getPlan().name(), r.getStatus(),
                r.isEntitled(), r.getCurrentPeriodEnd(), r.isCancelAtPeriodEnd());
    }

    static String withSessionIdParam(String url) {
        if (url.contains("{CHECKOUT_SESSION_ID}")) {
            return url;
        }
        return url + (url.contains("?") ? "&" : "?") + "session_id={CHECKOUT_SESSION_ID}";
    }

    private static String displayName(User u) {
        String first = u.getFirstName() == null ? "" : u.getFirstName();
        String last = u.getLastName() == null ? "" : u.getLastName();
        String full = (first + " " + last).trim();
        return full.isEmpty() ? null : full;
    }

    private static BillingException stripeFailure(String what, StripeException e) {
        logger.error("Stripe {} call failed: {} ({})", what, e.getMessage(), e.getCode());
        return new BillingException(HttpStatus.BAD_GATEWAY, "EXT_002", "Payment provider error", e);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
