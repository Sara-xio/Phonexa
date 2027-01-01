package com.example.smartcontacts.model;

import android.text.TextUtils;

import androidx.annotation.NonNull;

/**
 * Represents a number blocked in the Smart Contacts in-app block list,
 * optionally enriched with a display name and spam report reason.
 */
public class BlockedContactModel {
    private final String phoneNumber;
    private final String displayName;
    private final String reportReason;
    private final long blockedAtMillis;

    public BlockedContactModel(
            @NonNull String phoneNumber,
            String displayName,
            String reportReason,
            long blockedAtMillis
    ) {
        this.phoneNumber = phoneNumber;
        this.displayName = displayName != null ? displayName : "";
        this.reportReason = reportReason != null ? reportReason : "";
        this.blockedAtMillis = blockedAtMillis;
    }

    @NonNull
    public String getPhoneNumber() {
        return phoneNumber;
    }

    @NonNull
    public String getDisplayName() {
        return displayName;
    }

    @NonNull
    public String getTitle() {
        return !TextUtils.isEmpty(displayName) ? displayName : phoneNumber;
    }

    @NonNull
    public String getReportReason() {
        return reportReason;
    }

    public long getBlockedAtMillis() {
        return blockedAtMillis;
    }
}
