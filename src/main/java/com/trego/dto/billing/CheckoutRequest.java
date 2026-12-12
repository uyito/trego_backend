package com.trego.dto.billing;

/** Body of POST /billing/checkout. clubId is required when plan is CLUB. */
public class CheckoutRequest {
    private String plan;
    private String clubId;

    public String getPlan() { return plan; }
    public void setPlan(String plan) { this.plan = plan; }
    public String getClubId() { return clubId; }
    public void setClubId(String clubId) { this.clubId = clubId; }
}
