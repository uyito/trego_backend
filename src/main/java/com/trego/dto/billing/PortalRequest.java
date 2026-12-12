package com.trego.dto.billing;

/** Body of POST /billing/portal. Leave clubId empty for your own subscription. */
public class PortalRequest {
    private String clubId;

    public String getClubId() { return clubId; }
    public void setClubId(String clubId) { this.clubId = clubId; }
}
