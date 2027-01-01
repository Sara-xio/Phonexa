package com.example.smartcontacts.model;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Represents a unique real device contact retrieved from ContactsContract,
 * supporting multiple phone numbers per contact without creating duplicate rows.
 */
public class ContactModel {
    private final long id;
    private final String lookupKey;
    private final String name;
    private final String phoneNumber;
    private final List<String> phoneNumbers;
    private final String email;
    private final String photoUri;
    private boolean starred;
    private boolean spam;
    private boolean blocked;

    public ContactModel(
            long id,
            @Nullable String lookupKey,
            @Nullable String name,
            @Nullable String phoneNumber,
            @Nullable String email,
            @Nullable String photoUri,
            boolean starred,
            boolean spam,
            boolean blocked
    ) {
        this(
                id,
                lookupKey,
                name,
                phoneNumber,
                phoneNumber != null && !phoneNumber.isEmpty()
                        ? Collections.singletonList(phoneNumber)
                        : Collections.emptyList(),
                email,
                photoUri,
                starred,
                spam,
                blocked
        );
    }

    public ContactModel(
            long id,
            @Nullable String lookupKey,
            @Nullable String name,
            @Nullable String phoneNumber,
            @Nullable List<String> phoneNumbers,
            @Nullable String email,
            @Nullable String photoUri,
            boolean starred,
            boolean spam,
            boolean blocked
    ) {
        this.id = id;
        this.lookupKey = lookupKey != null ? lookupKey : "";
        this.name = name != null ? name : "";
        this.phoneNumber = phoneNumber != null ? phoneNumber : "";
        List<String> copy = new ArrayList<>();
        if (phoneNumbers != null) {
            for (String num : phoneNumbers) {
                if (num != null && !num.isEmpty()) {
                    copy.add(num);
                }
            }
        }
        if (copy.isEmpty() && !this.phoneNumber.isEmpty()) {
            copy.add(this.phoneNumber);
        }
        this.phoneNumbers = Collections.unmodifiableList(copy);
        this.email = email != null ? email : "";
        this.photoUri = photoUri;
        this.starred = starred;
        this.spam = spam;
        this.blocked = blocked;
    }

    @NonNull
    public ContactModel withDisplayPhone(@NonNull String matchedPhone) {
        if (matchedPhone.equals(this.phoneNumber)) {
            return this;
        }
        return new ContactModel(
                id,
                lookupKey,
                name,
                matchedPhone,
                phoneNumbers,
                email,
                photoUri,
                starred,
                spam,
                blocked
        );
    }

    public long getId() {
        return id;
    }

    @NonNull
    public String getLookupKey() {
        return lookupKey;
    }

    @NonNull
    public String getName() {
        return name;
    }

    @NonNull
    public String getPhoneNumber() {
        return phoneNumber;
    }

    @NonNull
    public List<String> getPhoneNumbers() {
        return phoneNumbers;
    }

    @NonNull
    public String getEmail() {
        return email;
    }

    @Nullable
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

    @NonNull
    public String getDisplayName() {
        if (!TextUtils.isEmpty(name)) {
            return name;
        }
        if (!TextUtils.isEmpty(phoneNumber)) {
            return phoneNumber;
        }
        if (!TextUtils.isEmpty(email)) {
            return email;
        }
        return "";
    }

    @NonNull
    public String getInitials() {
        String source = !TextUtils.isEmpty(name) ? name.trim() : "";
        if (!source.isEmpty()) {
            String[] parts = source.split("\\s+");
            if (parts.length == 1) {
                return String.valueOf(Character.toUpperCase(parts[0].charAt(0)));
            }
            char first = Character.toUpperCase(parts[0].charAt(0));
            char last = Character.toUpperCase(parts[parts.length - 1].charAt(0));
            return "" + first + last;
        }
        if (!TextUtils.isEmpty(email)) {
            return String.valueOf(Character.toUpperCase(email.trim().charAt(0)));
        }
        return "#";
    }
}
