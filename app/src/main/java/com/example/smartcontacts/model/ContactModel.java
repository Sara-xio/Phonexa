package com.example.smartcontacts.model;

import android.text.TextUtils;

/**
 * Represents a real device contact enriched with local caller protection metadata.
 */
public class ContactModel {
    private final long id;
    private final String lookupKey;
    private final String name;
    private final String phoneNumber;
    private final String photoUri;
    private boolean starred;
    private boolean spam;
    private boolean blocked;

    public ContactModel(
            long id,
            String lookupKey,
            String name,
            String phoneNumber,
            String photoUri,
            boolean starred,
            boolean spam,
            boolean blocked
    ) {
        this.id = id;
        this.lookupKey = lookupKey != null ? lookupKey : "";
        this.name = name != null ? name : "";
        this.phoneNumber = phoneNumber != null ? phoneNumber : "";
        this.photoUri = photoUri;
        this.starred = starred;
        this.spam = spam;
        this.blocked = blocked;
    }

    public long getId() {
        return id;
    }

    public String getLookupKey() {
        return lookupKey;
    }

    public String getName() {
        return name;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public String getPhotoUri() {
        return photoUri;
    }

    public boolean isStarred() {
        return starred;
    }

    public void setStarred(boolean starred) {
        this.starred = starred;
    }

    public boolean isSpam() {
        return spam;
    }

    public void setSpam(boolean spam) {
        this.spam = spam;
    }

    public boolean isBlocked() {
        return blocked;
    }

    public void setBlocked(boolean blocked) {
        this.blocked = blocked;
    }

    public String getInitials() {
        if (TextUtils.isEmpty(name)) {
            return "#";
        }
        String trimmed = name.trim();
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
