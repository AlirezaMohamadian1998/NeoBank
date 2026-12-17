package com.neobank.neobank.application;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = "Where an Application stands:\n"
        + "- `PENDING`: waiting for an Admin to decide it.\n"
        + "- `APPROVED`: an Admin approved it and it was carried out.\n"
        + "- `DECLINED`: it was declined, with a reason.\n"
        + "- `CANCELLED`: the customer cancelled it while it was pending.\n"
        + "- `EXPIRED`: nobody decided it before `expiresAt`; it can no longer be approved, declined or cancelled.")
// EXPIRED is shown, never stored: the column stays PENDING and Application.getStatus(now) works it out from expiresAt
public enum ApplicationStatus {
    PENDING,
    APPROVED,
    DECLINED,
    CANCELLED,
    EXPIRED
}
