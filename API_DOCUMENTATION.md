# Trego Backend API Documentation

## Base URL
All API endpoints are prefixed with `/api` as configured in `application.yml`.

**Development**: `http://localhost:8080/api`
**Production**: `https://your-domain.com/api`

## Authentication

The API uses Firebase Authentication combined with JWT tokens for session management. All authenticated endpoints require the `Authorization` header with a Bearer token.

### Headers
```
Authorization: Bearer <jwt_token>
Content-Type: application/json
```

---

## Authentication Endpoints

### 1. Register New User
**POST** `/api/auth/register`

Register a new user account with email and password.

**Request Body:**
```json
{
  "email": "user@example.com",
  "password": "securePassword123",
  "firstName": "John",
  "lastName": "Doe",
  "phoneNumber": "+1234567890"
}
```

**Response (201 Created):**
```json
{
  "success": true,
  "message": "User registered successfully",
  "data": {
    "userId": "firebase_user_id",
    "email": "user@example.com",
    "firstName": "John",
    "lastName": "Doe",
    "emailVerified": false,
    "accessToken": "jwt_access_token",
    "refreshToken": "jwt_refresh_token",
    "expiresIn": 86400000
  }
}
```

**Error Responses:**
- `400 Bad Request`: Invalid input data or email already exists
- `500 Internal Server Error`: Firebase or server error

---

### 2. User Login
**POST** `/api/auth/login`

Authenticate user and return access tokens.

**Request Body:**
```json
{
  "email": "user@example.com",
  "password": "securePassword123"
}
```

**Response (200 OK):**
```json
{
  "success": true,
  "message": "Login successful",
  "data": {
    "userId": "firebase_user_id",
    "email": "user@example.com",
    "firstName": "John",
    "lastName": "Doe",
    "emailVerified": true,
    "accessToken": "jwt_access_token",
    "refreshToken": "jwt_refresh_token",
    "expiresIn": 86400000,
    "lastLogin": "2023-12-01T10:30:00.000Z"
  }
}
```

**Error Responses:**
- `401 Unauthorized`: Invalid credentials
- `403 Forbidden`: Account disabled or email not verified
- `400 Bad Request`: Invalid input format

---

### 3. Firebase User Sync
**POST** `/api/auth/firebase-sync`

Sync an existing Firebase user with the backend system.

**Request Headers:**
```
Authorization: Bearer <firebase_id_token>
```

**Request Body:**
```json
{
  "firebaseToken": "firebase_id_token"
}
```

**Response (200 OK):**
```json
{
  "success": true,
  "message": "Firebase user synced successfully",
  "data": {
    "userId": "firebase_user_id",
    "email": "user@example.com",
    "accessToken": "jwt_access_token",
    "refreshToken": "jwt_refresh_token",
    "profile": {
      "firstName": "John",
      "lastName": "Doe",
      "preferences": {}
    }
  }
}
```

---

### 4. Refresh Access Token
**POST** `/api/auth/refresh`

Get a new access token using refresh token.

**Request Body:**
```json
{
  "refreshToken": "jwt_refresh_token"
}
```

**Response (200 OK):**
```json
{
  "success": true,
  "message": "Token refreshed successfully",
  "data": {
    "accessToken": "new_jwt_access_token",
    "refreshToken": "new_jwt_refresh_token",
    "expiresIn": 86400000
  }
}
```

**Error Responses:**
- `401 Unauthorized`: Invalid or expired refresh token
- `403 Forbidden`: Refresh token revoked

---

### 5. Get Current User
**GET** `/api/auth/me`

Get authenticated user's profile information.

**Headers:**
```
Authorization: Bearer <jwt_token>
```

**Response (200 OK):**
```json
{
  "success": true,
  "data": {
    "userId": "firebase_user_id",
    "email": "user@example.com",
    "firstName": "John",
    "lastName": "Doe",
    "phoneNumber": "+1234567890",
    "emailVerified": true,
    "createdAt": "2023-11-01T10:00:00.000Z",
    "updatedAt": "2023-12-01T10:30:00.000Z",
    "profile": {
      "fitnessGoals": ["weight_loss", "muscle_gain"],
      "activityLevel": "moderate",
      "preferences": {
        "units": "metric",
        "notifications": {
          "workouts": true,
          "nutrition": true,
          "social": false
        }
      }
    }
  }
}
```

---

### 6. Verify Email Address
**POST** `/api/auth/verify-email`

Verify user's email address using verification code.

**Request Body:**
```json
{
  "email": "user@example.com",
  "verificationCode": "123456"
}
```

**Response (200 OK):**
```json
{
  "success": true,
  "message": "Email verified successfully",
  "data": {
    "emailVerified": true,
    "verifiedAt": "2023-12-01T10:30:00.000Z"
  }
}
```

---

### 7. Forgot Password
**POST** `/api/auth/forgot-password`

Send password reset email to user.

**Request Body:**
```json
{
  "email": "user@example.com"
}
```

**Response (200 OK):**
```json
{
  "success": true,
  "message": "Password reset email sent",
  "data": {
    "email": "user@example.com",
    "resetTokenSent": true
  }
}
```

---

### 8. Reset Password
**POST** `/api/auth/reset-password`

Reset user password using reset token.

**Request Body:**
```json
{
  "email": "user@example.com",
  "resetToken": "reset_token_from_email",
  "newPassword": "newSecurePassword123"
}
```

**Response (200 OK):**
```json
{
  "success": true,
  "message": "Password reset successfully",
  "data": {
    "passwordResetAt": "2023-12-01T10:30:00.000Z"
  }
}
```

---

### 9. Logout User
**POST** `/api/auth/logout`

Logout user and invalidate tokens.

**Headers:**
```
Authorization: Bearer <jwt_token>
```

**Request Body:**
```json
{
  "refreshToken": "jwt_refresh_token"
}
```

**Response (200 OK):**
```json
{
  "success": true,
  "message": "Logout successful",
  "data": {
    "loggedOut": true,
    "tokensRevoked": true
  }
}
```

---

### 10. Update User Profile
**PUT** `/api/auth/profile`

Update user's profile information.

**Headers:**
```
Authorization: Bearer <jwt_token>
```

**Request Body:**
```json
{
  "firstName": "John",
  "lastName": "Smith",
  "phoneNumber": "+1234567890",
  "profile": {
    "fitnessGoals": ["weight_loss", "strength"],
    "activityLevel": "high",
    "height": 175,
    "weight": 70,
    "dateOfBirth": "1990-05-15",
    "preferences": {
      "units": "metric",
      "notifications": {
        "workouts": true,
        "nutrition": true,
        "social": false
      },
      "privacy": {
        "shareWorkouts": true,
        "shareProgress": false
      }
    }
  }
}
```

**Response (200 OK):**
```json
{
  "success": true,
  "message": "Profile updated successfully",
  "data": {
    "userId": "firebase_user_id",
    "firstName": "John",
    "lastName": "Smith",
    "phoneNumber": "+1234567890",
    "updatedAt": "2023-12-01T10:30:00.000Z",
    "profile": {
      "fitnessGoals": ["weight_loss", "strength"],
      "activityLevel": "high",
      "height": 175,
      "weight": 70,
      "bmi": 22.9,
      "preferences": {
        "units": "metric",
        "notifications": {
          "workouts": true,
          "nutrition": true,
          "social": false
        }
      }
    }
  }
}
```

---

### 11. Delete Account
**DELETE** `/api/auth/account`

Permanently delete user account and all associated data.

**Headers:**
```
Authorization: Bearer <jwt_token>
```

**Request Body:**
```json
{
  "password": "currentPassword123",
  "confirmDeletion": true
}
```

**Response (200 OK):**
```json
{
  "success": true,
  "message": "Account deleted successfully",
  "data": {
    "deletedAt": "2023-12-01T10:30:00.000Z",
    "accountDeleted": true
  }
}
```

---

## Billing & Club Endpoints

Trego sells two plans through Stripe Checkout:

| Plan | `plan` value | Price | Who pays | What it unlocks |
|------|--------------|-------|----------|-----------------|
| Individual Premium | `INDIVIDUAL_PREMIUM` | $7.99 / month | one user | premium features for that user |
| Club | `CLUB` | $99 / month | a club's owner | premium features for every member of the club |

Premium features are endpoints marked `@PremiumRequired` (today: everything under `/api/ai-coach/**`).
A user has premium while any of these hold: their Individual Premium subscription is `active`,
`trialing` or `past_due`; they belong to a club whose Club subscription is in one of those states;
they are inside the 7-day trial new accounts get; or they are an admin. Otherwise those endpoints
return `403` with error code `PREMIUM_REQUIRED`.

Paid state lives in Firestore at `billing/{USER|CLUB}_{ownerId}` and is written only by the
signature-verified Stripe webhook. For individual plans the webhook also copies
`subscriptionStatus` (`PREMIUM`/`FREE`) and `subscriptionId` onto `users/{uid}`, but other
profile writes can overwrite that copy and premium checks never read it: apps must use
`GET /api/billing/subscription` for anything that decides access. Clubs live at `clubs/{clubId}`.
Apps must not be able to read or write either collection, or change `roles`,
`subscriptionStatus`, `subscriptionId` or `trialEndDate` on a user: `firestore.rules` in this
repository enforces that and has to be deployed to the Firebase project before real payments
(`firebase deploy --only firestore:rules`).

### Payment flow
1. App calls `POST /api/billing/checkout` and opens the returned `url` (Stripe-hosted checkout).
2. Buyer pays; Stripe redirects to `BILLING_SUCCESS_URL?session_id=...`.
3. Stripe calls `POST /api/billing/webhook`; the subscription becomes active in Firestore.
4. App polls `GET /api/billing/subscription` until `premium` is `true` (usually a few seconds).
5. To change card, see invoices or cancel, the app calls `POST /api/billing/portal` and opens the `url`.

### 1. List Plans
**GET** `/api/billing/plans` (authenticated)

**Response (200 OK):**
```json
{
  "success": true,
  "message": "Plans retrieved",
  "data": [
    {"plan": "INDIVIDUAL_PREMIUM", "name": "Trego Premium", "unitAmountCents": 799, "currency": "usd",
     "interval": "month", "ownerType": "USER", "available": true},
    {"plan": "CLUB", "name": "Trego Club", "unitAmountCents": 9900, "currency": "usd",
     "interval": "month", "ownerType": "CLUB", "available": true}
  ]
}
```
`available` is `false` until the server has that plan's Stripe price configured.

### 2. Start Checkout
**POST** `/api/billing/checkout` (authenticated)

**Request Body:**
```json
{ "plan": "INDIVIDUAL_PREMIUM" }
```
or, for a club (caller must be the club's owner):
```json
{ "plan": "CLUB", "clubId": "club_id" }
```

**Response (200 OK):**
```json
{
  "success": true,
  "message": "Checkout session created",
  "data": { "sessionId": "cs_test_...", "url": "https://checkout.stripe.com/c/pay/cs_test_..." }
}
```
Only one checkout per user or club stays open: starting a new one expires the previous unpaid
one, so a double tap or a second device cannot lead to two subscriptions.

**Error Responses:**
- `400 INVALID_PLAN`: `plan` missing or unknown
- `400 CLUB_ID_REQUIRED`: `plan` is `CLUB` and no `clubId`
- `403 NOT_CLUB_OWNER`: caller is a member, not the owner
- `404 CLUB_NOT_FOUND`: no such club, or caller is not in it
- `409 ALREADY_SUBSCRIBED`: that user or club already has an active subscription (use the portal)
- `409 CHECKOUT_IN_PROGRESS`: an earlier checkout for the same user or club was paid and its
  webhook has not arrived yet; try again shortly
- `502 EXT_002`: Stripe returned an error
- `503 BILLING_NOT_CONFIGURED`: Stripe keys, price or redirect URLs not set on the server

### 3. Open Customer Portal
**POST** `/api/billing/portal` (authenticated)

**Request Body** (optional; omit or send `{}` for your own subscription):
```json
{ "clubId": "club_id" }
```

**Response (200 OK):**
```json
{ "success": true, "message": "Billing portal session created",
  "data": { "url": "https://billing.stripe.com/p/session/..." } }
```

**Error Responses:** `403 NOT_CLUB_OWNER`, `404 CLUB_NOT_FOUND`, `404 NO_BILLING_ACCOUNT`
(never started checkout), `502 EXT_002`, `503 BILLING_NOT_CONFIGURED`.

### 4. Current Subscription
**GET** `/api/billing/subscription` (authenticated)

**Response (200 OK):**
```json
{
  "success": true,
  "message": "Subscription status retrieved",
  "data": {
    "premium": true,
    "premiumSource": "INDIVIDUAL",
    "individual": {
      "plan": "INDIVIDUAL_PREMIUM", "status": "active", "active": true,
      "currentPeriodEnd": "2027-01-12T04:00:00Z", "cancelAtPeriodEnd": false
    },
    "clubs": [
      { "clubId": "club_id", "name": "Lakeside Runners", "role": "OWNER",
        "subscription": { "plan": "CLUB", "status": "active", "active": true,
                          "currentPeriodEnd": "2027-01-12T04:00:00Z", "cancelAtPeriodEnd": false } }
    ]
  }
}
```
`premiumSource` is `INDIVIDUAL`, `CLUB`, `TRIAL` or `ADMIN`, or absent when `premium` is `false`.
`individual` is absent if the user never had an Individual subscription; a club's `subscription`
is absent if the club never subscribed. `status` is Stripe's subscription status.

### 5. Stripe Webhook
**POST** `/api/billing/webhook` (public; called by Stripe only)

Requires the `Stripe-Signature` header; the raw body is verified against `STRIPE_WEBHOOK_SECRET`
(5-minute tolerance). Handles `checkout.session.completed` and
`customer.subscription.created|updated|deleted`; other events are acknowledged and ignored.
For subscription events the server reads the subscription from Stripe and stores that, not the
event's copy, so events that arrive late, out of order or in the same second all end in Stripe's
current state. If two subscriptions for the same user or club are ever active at once, the newer
one is kept and the server logs `DUPLICATE_SUBSCRIPTION` with both IDs so the older one can be
refunded.

**Response (200 OK):**
```json
{ "success": true, "message": "Webhook received", "data": { "outcome": "APPLIED" },
  "timestamp": "2026-12-12T04:00:00" }
```
`outcome` is `APPLIED` or `IGNORED`.

**Error Responses:** `400 INVALID_SIGNATURE`, `400 INVALID_PAYLOAD`, `502 EXT_002` (could not read
the subscription from Stripe), `503 WEBHOOK_NOT_CONFIGURED`. Stripe retries non-2xx responses.

### 6. Create Club
**POST** `/api/clubs` (authenticated) — body `{ "name": "Lakeside Runners" }` (2 to 80 characters).
The caller becomes owner and first member.

**Response (201 Created):**
```json
{ "success": true, "message": "Club created",
  "data": { "id": "club_id", "name": "Lakeside Runners", "ownerId": "uid", "role": "OWNER",
            "memberCount": 1, "memberIds": ["uid"], "joinCode": "K7QX2MPA",
            "subscriptionActive": false, "createdAt": "2026-12-12T04:00:00Z" } }
```
`memberIds` and `joinCode` are only returned to the owner; members see `ownerId` and the member
count. Errors: `400 INVALID_CLUB_NAME`.

### 7. My Clubs
**GET** `/api/clubs/mine` (authenticated) — clubs the caller owns or belongs to (array of the club object above).

### 8. Get Club
**GET** `/api/clubs/{clubId}` (authenticated, members only) — errors: `404 CLUB_NOT_FOUND`.

### 9. Join Club
**POST** `/api/clubs/join` (authenticated) — body `{ "code": "K7QX2MPA" }` (case-insensitive).
Errors: `404 INVALID_JOIN_CODE`, `409 CLUB_FULL` (club has `CLUB_MAX_MEMBERS` members, default 200).

### 10. Remove Member / Leave Club
**DELETE** `/api/clubs/{clubId}/members/{memberId}` (authenticated). The owner can remove any
member; a member can remove themself. When the owner removes someone, the join code changes so
the removed member cannot rejoin with it. Errors: `400 OWNER_CANNOT_LEAVE`, `403 NOT_CLUB_OWNER`,
`404 CLUB_NOT_FOUND`, `404 MEMBER_NOT_FOUND`.

### 11. Change Join Code
**POST** `/api/clubs/{clubId}/join-code` (authenticated, owner only). Replaces the join code; the
old one stops working. Returns the club object with the new `joinCode`.
Errors: `403 NOT_CLUB_OWNER`, `404 CLUB_NOT_FOUND`.

### Errors on billing and club endpoints
Every error uses the standard envelope (`success: false`, `error.code`). Besides the codes above:
`400 INVALID_REQUEST` (body is not valid JSON), `415 UNSUPPORTED_MEDIA_TYPE` (send
`application/json`), `503 FB_003` (storage unavailable, retry), `500 SERVER_ERROR`.
Premium endpoints return `401 AUTH_REQUIRED` without a signed-in user and `403 PREMIUM_REQUIRED`
without premium.

### Billing configuration (server environment)

| Variable | Example | Notes |
|----------|---------|-------|
| `STRIPE_SECRET_KEY` | `sk_test_...` | Test-mode key until launch |
| `STRIPE_WEBHOOK_SECRET` | `whsec_...` | Signing secret of the webhook endpoint below |
| `STRIPE_PRICE_INDIVIDUAL_MONTHLY` | `price_...` | Recurring $7.99/month price |
| `STRIPE_PRICE_CLUB_MONTHLY` | `price_...` | Recurring $99/month price |
| `BILLING_SUCCESS_URL` | `https://app.example/billing/success` | `session_id={CHECKOUT_SESSION_ID}` is appended if absent |
| `BILLING_CANCEL_URL` | `https://app.example/billing/cancel` | |
| `BILLING_PORTAL_RETURN_URL` | `https://app.example/settings/billing` | |
| `BILLING_ALLOW_PROMOTION_CODES` | `false` | Optional. `true` shows Stripe's promo-code box in Checkout; any 100%-off code in Stripe then gives free premium |
| `CLUB_MAX_MEMBERS` | `200` | Optional. Most members per club, owner included |

In Stripe: create the two recurring prices, add a webhook endpoint at
`https://<backend>/api/billing/webhook` for `checkout.session.completed` and
`customer.subscription.created`, `customer.subscription.updated`, `customer.subscription.deleted`,
and turn on the customer portal (Settings → Billing → Customer portal). Create the webhook
endpoint at API version `2023-10-16` (the version this server's Stripe library uses); the server
re-reads each subscription at that version anyway, but a matching endpoint avoids surprises.

---

## Challenge Endpoints

Challenges are group goals ("10 workouts in 30 days") under `/api/social/challenges`. Like the
other `/api/social/*` endpoints, and unlike billing, responses use flat top-level keys
(`success`, `challenge`, `challenges`, `leaderboard`) because the Flutter `SocialService` reads
them straight off the response body. Errors are `{ "success": false, "message": "...", "code": "..." }`.
Every endpoint returns `401 AUTH_REQUIRED` without a signed-in user.

Challenges are stored at `challenges/{id}` and written only by the backend; the app's realtime
listener reads the `name`, `participants`, `status` and `lastUpdate` fields of challenges the user
is in (`firestore.rules` on the rules branch lets participants read them and nobody write them).
Self-reported progress is stored at `challenge_progress/{challengeId}_{uid}` (backend only).

**Types and progress.** `type` is one of `workouts`, `steps`, `distance`, `calories`,
`weight_loss` (units: workouts, steps, km, calories, kg lost). Progress counts only activity
between `startDate` and `endDate`:
- `workouts` and `distance` come from activity the backend already has (`progressSource:
  "activity"`): each GPS run in `users/{uid}/runs` and each completed logged session in
  `workoutSessions` counts as one workout, and their `distance` values (km) add up for distance.
- `steps`, `calories` and `weight_loss` (`progressSource: "self_reported"`): the app does not send
  this data to the backend, so each participant reports their own running total with
  `POST /progress` below.

**Status** is `upcoming` (before `startDate`), `active`, or `completed` (from `endDate`). Status
changes are written back to the challenge document, with a `lastUpdate` note ("Challenge has
started" / "Challenge has ended"), so the realtime listener sees them. They are written when an
endpoint reads the challenge and also by a scheduled sweep, so they happen even if nobody opens
the challenge: every `challenges.status-sweep-interval` (ISO-8601 duration, env
`CHALLENGE_STATUS_SWEEP_INTERVAL`, default `PT15M`) the backend moves on `upcoming` challenges whose
`startDate` has passed and `active` ones whose `endDate` has passed (completed and cancelled ones
are never read). `CHALLENGE_STATUS_SWEEP_ENABLED=false` turns it off. Running several instances
is safe: each change is a transaction that re-checks the status.

**Firestore indexes.** The public list and the sweep need composite indexes on `challenges`:
`(isPublic, endDate)`, `(status, startDate)` and `(status, endDate)`. The app's realtime listener
(`participants array-contains` + `status ==`) uses `(participants, status)`. All four are in
`firestore.indexes.json` at the repo root, referenced from `firebase.json`; deploy them with
`firebase deploy --only firestore:indexes` before this backend goes live, otherwise those queries
fail with `FAILED_PRECONDITION` (the list answers `503 STORAGE_UNAVAILABLE`).

**Visibility.** A challenge is visible to its participants, to everyone if `isPublic` is `true`,
and to anyone who has its `inviteCode` if it is private. Otherwise every endpoint answers
`404 CHALLENGE_NOT_FOUND`, so private challenges don't reveal that they exist. An `{id}` that
can't name a challenge (blank, containing `/`, or otherwise rejected by Firestore) is also
`404 CHALLENGE_NOT_FOUND`.

### Challenge object
```json
{
  "id": "challenge_id",
  "title": "10 workouts in December",
  "description": "Log ten sessions",
  "type": "workouts",
  "unit": "workouts",
  "target": 10,
  "duration": 30,
  "startDate": "2026-12-01T12:00:00Z",
  "endDate": "2026-12-31T12:00:00Z",
  "status": "active",
  "isPublic": false,
  "maxParticipants": 20,
  "participantsCount": 3,
  "creatorId": "uid",
  "creatorName": "Alex Doe",
  "isCreator": true,
  "isParticipating": true,
  "progressSource": "activity",
  "userProgress": 4.0,
  "isCompleted": false,
  "inviteCode": "K7QX2MPA",
  "createdAt": "2026-12-01T12:00:00Z"
}
```
`userProgress` is the caller's progress, `null` when they are not participating. `isCompleted`
means the caller reached `target`. `inviteCode` is only returned to participants of a private
challenge. Names are the user's first and last name, else their username; never their email.

### 1. Create Challenge
**POST** `/api/social/challenges` (authenticated)

**Request Body:**
```json
{
  "title": "10 workouts in December",
  "description": "Log ten sessions",
  "type": "workouts",
  "target": 10,
  "duration": 30,
  "isPublic": true,
  "maxParticipants": null,
  "startDate": "2026-12-01"
}
```
- `title`: required, 3 to 80 characters. `description`: optional, up to 500.
- `type`: one of the five types above. `target`: whole number from 1 to 10,000,000.
- `duration`: whole number of days, 1 to 365. `endDate` is `startDate` + `duration` days.
- `startDate`: optional ISO-8601 date or date-time (a bare date means 00:00 UTC); defaults to now;
  from yesterday up to 90 days ahead.
- `isPublic`: optional, default `true`. Private challenges get an 8-character `inviteCode`.
- `maxParticipants`: optional, 2 to 100. Every challenge holds at most 100 participants.

The creator joins automatically.

**Response (200 OK):** `{ "success": true, "challenge": { ...challenge object... } }`

**Error Responses:** `400 INVALID_TITLE`, `400 INVALID_DESCRIPTION`, `400 INVALID_TYPE`,
`400 INVALID_TARGET`, `400 INVALID_DURATION`, `400 INVALID_START_DATE`, `400 INVALID_VISIBILITY`,
`400 INVALID_MAX_PARTICIPANTS`, `400 INVALID_REQUEST` (body is not valid JSON).

### 2. List Challenges
**GET** `/api/social/challenges?isPublic=false` (authenticated)

- `isPublic` missing or `true`: the challenges the caller is in, in any status (so ended ones show
  as `completed`), plus public challenges the caller can still join (`upcoming` or `active`; the
  100 ending soonest, so ended ones never crowd them out). Missing defaults to `true` because the
  app's ChallengesScreen calls this without `isPublic` and builds its "Available" tab from public
  challenges with `isParticipating: false`.
- `isPublic=false`: only the challenges the caller is in.

Newest first.

**Response (200 OK):** `{ "success": true, "challenges": [ ...challenge objects... ] }`

### 3. Get Challenge
**GET** `/api/social/challenges/{id}?code=K7QX2MPA` (authenticated)

`code` is only needed to preview a private challenge you have not joined yet.

**Response (200 OK):** `{ "success": true, "challenge": { ... } }`

**Error Responses:** `404 CHALLENGE_NOT_FOUND`.

### 4. Join Challenge
**POST** `/api/social/challenges/{id}/join` (authenticated)

No body is needed for a public challenge. For a private one send the invite code, either as
`{ "inviteCode": "K7QX2MPA" }` or as `?code=K7QX2MPA` (case-insensitive). Joining is allowed while
the challenge is `upcoming` or `active`. Joining a challenge you are already in succeeds and
changes nothing.

**Response (200 OK):** `{ "success": true, "challenge": { ... } }`

**Error Responses:** `404 CHALLENGE_NOT_FOUND` (unknown, or private and no valid code),
`409 CHALLENGE_ENDED`, `409 CHALLENGE_FULL`.

### 5. Leave Challenge
**POST** `/api/social/challenges/{id}/leave` (authenticated)

Leaving a challenge you are not in succeeds with `left: false`. Nobody can leave after the end
date, so final standings stay intact. If the creator leaves, the participant who joined earliest
becomes the creator. If the last participant leaves, the challenge is cancelled and disappears
from every endpoint. Leaving deletes the leaver's self-reported progress, so rejoining starts
from 0.

**Response (200 OK):** `{ "success": true, "left": true }`

**Error Responses:** `404 CHALLENGE_NOT_FOUND` (unknown, or private and you are not in it),
`409 CHALLENGE_ENDED`.

### 6. Challenge Leaderboard
**GET** `/api/social/challenges/{id}/leaderboard` (authenticated, participants only)

**Response (200 OK):**
```json
{
  "success": true,
  "challenge": { "...": "challenge object" },
  "leaderboard": [
    { "rank": 1, "userId": "uid_b", "name": "Sam Lee", "progress": 6.0, "percent": 60,
      "isCompleted": false, "isMe": false, "joinedAt": "2026-12-01T13:00:00Z" },
    { "rank": 2, "userId": "uid_a", "name": "Alex Doe", "progress": 4.0, "percent": 40,
      "isCompleted": false, "isMe": true, "joinedAt": "2026-12-01T12:00:00Z" },
    { "rank": 2, "userId": "uid_c", "name": "Kim Park", "progress": 4.0, "percent": 40,
      "isCompleted": false, "isMe": false, "joinedAt": "2026-12-02T09:00:00Z" }
  ]
}
```
Sorted by `progress` (highest first); equal progress shares a rank and the earlier joiner is
listed first. `percent` is capped at 100.

**Error Responses:** `403 NOT_A_PARTICIPANT` (public challenge you have not joined),
`404 CHALLENGE_NOT_FOUND`.

### 7. Report Progress
**POST** `/api/social/challenges/{id}/progress` (authenticated, participants only)

For `steps`, `calories` and `weight_loss` challenges. Sends the caller's running total, which
replaces the previous value (so retries are safe):
```json
{ "value": 12000 }
```

**Response (200 OK):** `{ "success": true, "challenge": { ... } }` with the new `userProgress`.

**Error Responses:** `400 INVALID_PROGRESS` (`value` missing, not a number, below 0 or above
10,000,000), `400 PROGRESS_FROM_ACTIVITY` (workouts and distance challenges track progress
automatically), `403 NOT_A_PARTICIPANT`, `404 CHALLENGE_NOT_FOUND`, `409 CHALLENGE_NOT_ACTIVE`.

### Errors on challenge endpoints
Besides the codes above: `400 INVALID_REQUEST` (malformed JSON or request),
`503 STORAGE_UNAVAILABLE` (Firestore unavailable, retry), `500 SERVER_ERROR`.

---

## Health & Monitoring Endpoints

### 1. Application Health
**GET** `/actuator/health`

Check overall application health status.

**Response (200 OK):**
```json
{
  "status": "UP",
  "components": {
    "firebase": {
      "status": "UP",
      "details": {
        "projectId": "trego-app",
        "connected": true
      }
    },
    "diskSpace": {
      "status": "UP",
      "details": {
        "total": 499963174912,
        "free": 91462209536,
        "threshold": 10485760,
        "path": "/Users/osahumenaghasomwan/trego_backend/."
      }
    }
  }
}
```

---

### 2. Application Information
**GET** `/actuator/info`

Get application build and configuration information.

**Response (200 OK):**
```json
{
  "app": {
    "name": "Trego Backend",
    "version": "1.0.0",
    "description": "Trego fitness app backend API"
  },
  "build": {
    "artifact": "trego-backend",
    "name": "Trego Backend",
    "time": "2023-12-01T10:30:00.000Z",
    "version": "1.0.0"
  },
  "java": {
    "version": "17.0.8",
    "vendor": {
      "name": "Eclipse Adoptium"
    }
  }
}
```

---

### 3. Application Metrics
**GET** `/actuator/metrics`

Get list of available application metrics.

**Response (200 OK):**
```json
{
  "names": [
    "application.ready.time",
    "application.started.time",
    "disk.free",
    "disk.total",
    "executor.active",
    "executor.completed",
    "executor.pool.core",
    "executor.pool.max",
    "executor.pool.size",
    "executor.queue.remaining",
    "executor.queued",
    "http.server.requests",
    "jvm.buffer.count",
    "jvm.buffer.memory.used",
    "jvm.buffer.total.capacity",
    "jvm.classes.loaded",
    "jvm.classes.unloaded",
    "jvm.gc.live.data.size",
    "jvm.gc.max.data.size",
    "jvm.gc.memory.allocated",
    "jvm.gc.memory.promoted",
    "jvm.gc.overhead",
    "jvm.gc.pause",
    "jvm.memory.committed",
    "jvm.memory.max",
    "jvm.memory.used",
    "jvm.threads.daemon",
    "jvm.threads.live",
    "jvm.threads.peak",
    "logback.events",
    "process.cpu.usage",
    "process.start.time",
    "process.uptime",
    "system.cpu.count",
    "system.cpu.usage",
    "tomcat.sessions.active.current",
    "tomcat.sessions.active.max",
    "tomcat.sessions.alive.max",
    "tomcat.sessions.created",
    "tomcat.sessions.expired",
    "tomcat.sessions.rejected"
  ]
}
```

---

### 4. Prometheus Metrics
**GET** `/actuator/prometheus`

Get metrics in Prometheus format for monitoring.

**Response (200 OK):**
```
# HELP application_ready_seconds Time taken (ms) for the application to be ready to service requests
# TYPE application_ready_seconds gauge
application_ready_seconds{main_class="com.trego.TregoApplication"} 2.514
# HELP application_started_seconds Time taken (ms) to start the application
# TYPE application_started_seconds gauge
application_started_seconds{main_class="com.trego.TregoApplication"} 2.459
# HELP disk_free_bytes Usable space for path
# TYPE disk_free_bytes gauge
disk_free_bytes{path="/Users/osahumenaghasomwan/trego_backend/."} 9.1462209536E10
# HELP disk_total_bytes Total space for path
# TYPE disk_total_bytes gauge
disk_total_bytes{path="/Users/osahumenaghasomwan/trego_backend/."} 4.99963174912E11
```

---

## Request/Response Formats

### Standard Success Response
```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    // Response data specific to the endpoint
  },
  "timestamp": "2023-12-01T10:30:00.000Z"
}
```

### Standard Error Response
```json
{
  "success": false,
  "error": {
    "code": "ERROR_CODE",
    "message": "Human readable error message",
    "details": "Additional error details if available"
  },
  "timestamp": "2023-12-01T10:30:00.000Z",
  "path": "/api/auth/login"
}
```

---

## Rate Limiting

The API implements rate limiting using bucket4j:
- **Default**: 60 requests per minute per IP
- **Burst**: Up to 10 additional requests
- **Headers**: Rate limit information included in response headers

**Rate Limit Headers:**
```
X-RateLimit-Limit: 60
X-RateLimit-Remaining: 45
X-RateLimit-Reset: 1701429600
```

---

## Authentication Flow

### 1. Registration/Login Flow
```mermaid
sequenceDiagram
    participant Client
    participant API
    participant Firebase
    
    Client->>API: POST /api/auth/register
    API->>Firebase: Create user account
    Firebase->>API: User created + Firebase token
    API->>API: Generate JWT tokens
    API->>Client: Access + Refresh tokens
```

### 2. Authenticated Request Flow
```mermaid
sequenceDiagram
    participant Client
    participant API
    participant Firebase
    
    Client->>API: Request with JWT token
    API->>API: Validate JWT
    API->>Firebase: Verify Firebase user
    Firebase->>API: User valid
    API->>Client: Protected resource
```

---

## Data Models

### User Model
```json
{
  "userId": "string",
  "email": "string",
  "firstName": "string",
  "lastName": "string",
  "phoneNumber": "string",
  "emailVerified": "boolean",
  "createdAt": "ISO 8601 timestamp",
  "updatedAt": "ISO 8601 timestamp",
  "lastLogin": "ISO 8601 timestamp"
}
```

### User Profile Model
```json
{
  "userId": "string",
  "fitnessGoals": ["weight_loss", "muscle_gain", "endurance", "strength"],
  "activityLevel": "sedentary | low | moderate | high | very_high",
  "height": "number (cm)",
  "weight": "number (kg)",
  "dateOfBirth": "ISO 8601 date",
  "gender": "male | female | other",
  "medicalConditions": ["string"],
  "preferences": {
    "units": "metric | imperial",
    "timezone": "string",
    "notifications": {
      "workouts": "boolean",
      "nutrition": "boolean",
      "social": "boolean",
      "reminders": "boolean"
    },
    "privacy": {
      "shareWorkouts": "boolean",
      "shareProgress": "boolean",
      "shareNutrition": "boolean"
    }
  },
  "createdAt": "ISO 8601 timestamp",
  "updatedAt": "ISO 8601 timestamp"
}
```

---

## Error Codes

### Authentication Errors
- `AUTH_001`: Invalid credentials
- `AUTH_002`: Account disabled
- `AUTH_003`: Email not verified
- `AUTH_004`: Token expired
- `AUTH_005`: Invalid token format
- `AUTH_006`: User not found
- `AUTH_007`: Email already exists

### Validation Errors
- `VAL_001`: Required field missing
- `VAL_002`: Invalid email format
- `VAL_003`: Password too weak
- `VAL_004`: Invalid phone number
- `VAL_005`: Invalid date format

### Firebase Errors
- `FB_001`: Firebase connection failed
- `FB_002`: Firebase authentication failed
- `FB_003`: Firestore operation failed
- `FB_004`: Firebase storage error

### External API Errors
- `EXT_001`: OpenAI API error
- `EXT_002`: Stripe payment error
- `EXT_003`: Email service error

### Billing Errors
- `PREMIUM_REQUIRED`: Endpoint needs an active subscription, club membership or trial
- `AUTH_REQUIRED`: Premium endpoint reached without a signed-in user
- `INVALID_PLAN`, `CLUB_ID_REQUIRED`, `ALREADY_SUBSCRIBED`, `CHECKOUT_IN_PROGRESS`, `NO_BILLING_ACCOUNT`: Checkout / portal request problems
- `INVALID_REQUEST`, `UNSUPPORTED_MEDIA_TYPE`, `SERVER_ERROR`: Malformed request or unexpected failure
- `BILLING_NOT_CONFIGURED`, `WEBHOOK_NOT_CONFIGURED`: Stripe settings missing on the server
- `INVALID_SIGNATURE`, `INVALID_PAYLOAD`: Webhook rejected
- `CLUB_NOT_FOUND`, `NOT_CLUB_OWNER`, `INVALID_CLUB_NAME`, `INVALID_JOIN_CODE`, `CLUB_FULL`, `OWNER_CANNOT_LEAVE`, `MEMBER_NOT_FOUND`: Club requests

### Challenge Errors
- `AUTH_REQUIRED`: No signed-in user
- `INVALID_TITLE`, `INVALID_DESCRIPTION`, `INVALID_TYPE`, `INVALID_TARGET`, `INVALID_DURATION`, `INVALID_START_DATE`, `INVALID_VISIBILITY`, `INVALID_MAX_PARTICIPANTS`: Create request problems
- `CHALLENGE_NOT_FOUND`: Unknown challenge, or private and not visible to the caller
- `NOT_A_PARTICIPANT`: Leaderboard or progress for a challenge the caller has not joined
- `CHALLENGE_ENDED`, `CHALLENGE_FULL`, `CHALLENGE_NOT_ACTIVE`: Join, leave or progress not allowed right now
- `INVALID_PROGRESS`, `PROGRESS_FROM_ACTIVITY`: Progress report problems
- `INVALID_REQUEST`, `STORAGE_UNAVAILABLE`, `SERVER_ERROR`: Malformed request or server failure

---

## Testing Examples

### cURL Examples

**Register User:**
```bash
curl -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "email": "test@example.com",
    "password": "securePassword123",
    "firstName": "Test",
    "lastName": "User"
  }'
```

**Login:**
```bash
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{
    "email": "test@example.com",
    "password": "securePassword123"
  }'
```

**Get Current User:**
```bash
curl -X GET http://localhost:8080/api/auth/me \
  -H "Authorization: Bearer YOUR_JWT_TOKEN"
```

**Check Health:**
```bash
curl http://localhost:8080/actuator/health
```

---

## Development Environment Setup

### Prerequisites
1. Firebase project configured with Authentication and Firestore
2. Service account key placed at `config/firebase-credentials.json`
3. Environment variables configured (see README.md)

### Quick Start
```bash
# Ensure Firebase credentials exist
ls config/firebase-credentials.json

# Start the application
./mvnw spring-boot:run

# Test basic endpoint
curl http://localhost:8080/actuator/health
```

### Environment Variables for Development
```bash
export FIREBASE_PROJECT_ID="your-firebase-project"
export JWT_SECRET="your-256-bit-secret-key"
export OPENAI_API_KEY="sk-your-openai-key"
export STRIPE_SECRET_KEY="sk_test_your-stripe-key"
export STRIPE_WEBHOOK_SECRET="whsec_your-webhook-secret"
export STRIPE_PRICE_INDIVIDUAL_MONTHLY="price_test_individual"
export STRIPE_PRICE_CLUB_MONTHLY="price_test_club"
export BILLING_SUCCESS_URL="http://localhost:3000/billing/success"
export BILLING_CANCEL_URL="http://localhost:3000/billing/cancel"
export BILLING_PORTAL_RETURN_URL="http://localhost:3000/settings/billing"
```