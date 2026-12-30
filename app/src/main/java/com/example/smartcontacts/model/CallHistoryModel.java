package com.example.smartcontacts.model;

import android.text.TextUtils;

/**
 * Represents a real call log entry from the device call history provider.
 */
public class CallHistoryModel {
    private final long id;
    private final long contactId;
    private final String lookupKey;
    private final String contactName;
    private final String phoneNumber;
    private final int callType;
    private final long timestampMillis;
    private final long durationSeconds;
    private final boolean spam;
    private final boolean blocked;

    public CallHistoryModel(
            long id,
            long contactId,
            String lookupKey,
            String contactName,
            String phoneNumber,
            int callType,
            long timestampMillis,
            long durationSeconds,
            boolean spam,
            boolean blocked
    ) {
        this.id = id;
        this.contactId = contactId;
        this.lookupKey = lookupKey != null ? lookupKey : "";
        this.contactName = contactName != null ? contactName : "";
        this.phoneNumber = phoneNumber != null ? phoneNumber : "";
        this.callType = callType;
        this.timestampMillis = timestampMillis;
        this.durationSeconds = Math.max(0L, durationSeconds);
        this.spam = spam;
        this.blocked = blocked;
    }

    public long getId() {
        return id;
    }

    public long getContactId() {
        return contactId;
    }

    public String getLookupKey() {
        return lookupKey;
    }

    public String getContactName() {
        return contactName;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public int getCallType() {
        return callType;
    }

    public long getTimestampMillis() {
        return timestampMillis;
    }

    public long getDurationSeconds() {
        return durationSeconds;
    }

    public boolean isSpam() {
        return spam;
    }

    public boolean isBlocked() {
        return blocked;
    }

    public String getDisplayName(String unknownFallback) {
        if (!TextUtils.isEmpty(contactName)) {
            return contactName;
        }
        if (!TextUtils.isEmpty(phoneNumber)) {
            return phoneNumber;
        }
        return unknownFallback;
    }

    public String getInitials() {
        if (TextUtils.isEmpty(contactName)) {
            return "#";
        }
        String trimmed = contactName.trim();
        if (trimmed.isEmpty()) {
            return "#";
        }
        String[] parts = trimmed.split("\\s+");
        if (parts.length == 1) {
            return String.valueOf(Character.toUpperCase(parts[0].charAt(0)));
        }
        char first = Character.toUpperCase(parts[0].charAt(0));
        char last = Character.toUpperCase(parts[parts.length - 1].charAt(0));
        return "" + first + last;
    }
}
