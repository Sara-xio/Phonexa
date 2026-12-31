package com.example.smartcontacts.repository;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.example.smartcontacts.R;
import com.example.smartcontacts.model.CallHistoryModel;
import com.example.smartcontacts.model.ContactModel;
import com.example.smartcontacts.util.PermissionManager;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Central repository for querying real device contacts, call history,
 * and persisting caller-protection flags and dialer preferences.
 */
public class ContactRepository {

    public interface ContactsCallback {
        void onResult(@NonNull List<ContactModel> contacts);
    }

    public interface CallHistoryCallback {
        void onResult(@NonNull List<CallHistoryModel> history);
    }

    public interface SingleContactCallback {
        void onResult(ContactModel contact);
    }

    public interface DeleteContactCallback {
        void onComplete(boolean deleted);
    }

    private static final String PREFS_NAME = "smart_contacts_prefs";
    private static final String KEY_SPAM_NUMBERS = "spam_numbers";
    private static final String KEY_BLOCKED_NUMBERS = "blocked_numbers";
    private static final String KEY_FAVORITE_NUMBERS = "favorite_numbers";

    private static final String PREF_SPAM_WARNINGS = "pref_spam_warnings";
    private static final String PREF_AUTO_GUARD_BLOCKED = "pref_auto_guard_blocked";
    private static final String PREF_DIRECT_CALLING = "pref_direct_calling";
    private static final String PREF_DIALPAD_TONES = "pref_dialpad_tones";
    private static final String PREF_VIBRATE_KEYPRESS = "pref_vibrate_keypress";

    private static final int MAX_CALL_LOG_ENTRIES = 150;

    private final Context appContext;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public ContactRepository(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public boolean hasContactsPermission() {
        return ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED;
    }

    public boolean hasWriteContactsPermission() {
        return ContextCompat.checkSelfPermission(appContext, Manifest.permission.WRITE_CONTACTS)
                == PackageManager.PERMISSION_GRANTED;
    }

    public boolean hasCallLogPermission() {
        return ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CALL_LOG)
                == PackageManager.PERMISSION_GRANTED;
    }

    public boolean isEligibleForCallLogAccess() {
        return PermissionManager.isEligibleForCallLogAccess(appContext);
    }

    public boolean hasCallPhonePermission() {
        return ContextCompat.checkSelfPermission(appContext, Manifest.permission.CALL_PHONE)
                == PackageManager.PERMISSION_GRANTED;
    }

    public boolean hasAllCorePermissions() {
        return hasContactsPermission()
                && hasWriteContactsPermission()
                && hasCallLogPermission()
                && hasCallPhonePermission();
    }

    public void loadDeviceContacts(@NonNull ContactsCallback callback) {
        if (!hasContactsPermission()) {
            mainHandler.post(() -> callback.onResult(new ArrayList<>()));
            return;
        }
        executor.execute(() -> {
            List<ContactModel> result = queryDeviceContactsSync();
            mainHandler.post(() -> callback.onResult(result));
        });
    }

    public void deleteContact(
            long contactId,
            String lookupKey,
            @NonNull DeleteContactCallback callback
    ) {
        if (!hasWriteContactsPermission() || contactId <= 0 || TextUtils.isEmpty(lookupKey)) {
            mainHandler.post(() -> callback.onComplete(false));
            return;
        }
        executor.execute(() -> {
            boolean deleted = false;
            try {
                Uri lookupUri = ContactsContract.Contacts.getLookupUri(contactId, lookupKey);
                if (lookupUri != null) {
                    int rows = appContext.getContentResolver().delete(lookupUri, null, null);
                    deleted = rows > 0;
                }
            } catch (SecurityException ignored) {
                deleted = false;
            }
            boolean finalDeleted = deleted;
            mainHandler.post(() -> callback.onComplete(finalDeleted));
        });
    }

    public void loadCallHistory(@NonNull CallHistoryCallback callback) {
        if (!isEligibleForCallLogAccess() || !hasCallLogPermission()) {
            mainHandler.post(() -> callback.onResult(new ArrayList<>()));
            return;
        }
        executor.execute(() -> {
            List<CallHistoryModel> result = queryCallHistorySync(null);
            mainHandler.post(() -> callback.onResult(result));
        });
    }

    public void loadCallHistoryForNumber(
            @NonNull String phoneNumber,
            @NonNull CallHistoryCallback callback
    ) {
        if (!hasCallLogPermission() || TextUtils.isEmpty(phoneNumber)) {
            mainHandler.post(() -> callback.onResult(new ArrayList<>()));
            return;
        }
        final String targetNormalized = normalizeDigits(phoneNumber);
        executor.execute(() -> {
            List<CallHistoryModel> result = queryCallHistorySync(targetNormalized);
            mainHandler.post(() -> callback.onResult(result));
        });
    }

    public void findContactByNumber(
            @NonNull String phoneNumber,
            @NonNull SingleContactCallback callback
    ) {
        if (!hasContactsPermission() || TextUtils.isEmpty(phoneNumber)) {
            mainHandler.post(() -> callback.onResult(null));
            return;
        }
        final String target = normalizeDigits(phoneNumber);
        executor.execute(() -> {
            ContactModel found = null;
            List<ContactModel> contacts = queryDeviceContactsSync();
            for (ContactModel contact : contacts) {
                if (numbersMatch(target, normalizeDigits(contact.getPhoneNumber()))) {
                    found = contact;
                    break;
                }
            }
            ContactModel finalFound = found;
            mainHandler.post(() -> callback.onResult(finalFound));
        });
    }

    public void findContactById(long contactId, @NonNull SingleContactCallback callback) {
        if (!hasContactsPermission() || contactId <= 0) {
            mainHandler.post(() -> callback.onResult(null));
            return;
        }
        executor.execute(() -> {
            ContactModel found = null;
            List<ContactModel> contacts = queryDeviceContactsSync();
            for (ContactModel contact : contacts) {
                if (contact.getId() == contactId) {
                    found = contact;
                    break;
                }
            }
            ContactModel finalFound = found;
            mainHandler.post(() -> callback.onResult(finalFound));
        });
    }

    @SuppressLint("Range")
    private List<ContactModel> queryDeviceContactsSync() {
        List<ContactModel> contacts = new ArrayList<>();
        ContentResolver resolver = appContext.getContentResolver();

        // 1. Pre-load primary/first email address per contact ID
        Map<Long, String> emailByContactId = queryPrimaryEmailsByContactId(resolver);

        String[] phoneProjection = new String[]{
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.PHOTO_URI,
                ContactsContract.CommonDataKinds.Phone.STARRED
        };

        Set<String> seenPairs = new HashSet<>();
        Set<Long> seenContactIds = new HashSet<>();
        try (Cursor cursor = resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                phoneProjection,
                null,
                null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY + " COLLATE NOCASE ASC"
        )) {
            if (cursor != null) {
                int idIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID);
                int lookupIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY);
                int nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY);
                int numberIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER);
                int photoIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.PHOTO_URI);
                int starredIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.STARRED);

                while (cursor.moveToNext()) {
                    long contactId = cursor.getLong(idIdx);
                    String lookupKey = cursor.getString(lookupIdx);
                    String name = cursor.getString(nameIdx);
                    String number = cursor.getString(numberIdx);
                    String photoUri = cursor.getString(photoIdx);
                    boolean systemStarred = cursor.getInt(starredIdx) == 1;

                    if (TextUtils.isEmpty(number)) {
                        continue;
                    }
                    String dedupeKey = contactId + "|" + normalizeDigits(number);
                    if (!seenPairs.add(dedupeKey)) {
                        continue;
                    }
                    seenContactIds.add(contactId);

                    String email = emailByContactId.get(contactId);
                    boolean isSpam = isSpamWarningsEnabled() && isSpamNumber(number);
                    boolean isBlocked = isBlockedNumber(number);
                    boolean isFavorite = systemStarred || isFavoriteNumber(number);

                    contacts.add(new ContactModel(
                            contactId,
                            lookupKey,
                            name,
                            number,
                            email,
                            photoUri,
                            isFavorite,
                            isSpam,
                            isBlocked
                    ));
                }
            }
        } catch (SecurityException ignored) {
            return new ArrayList<>();
        }

        // 2. Include email-only contacts that have no phone number
        if (!emailByContactId.isEmpty()) {
            appendEmailOnlyContacts(resolver, emailByContactId, seenContactIds, contacts);
        }

        // 3. Locale-aware, case-insensitive alphabetical sort
        sortContactsAlphabetically(contacts);
        return contacts;
    }

    private Map<Long, String> queryPrimaryEmailsByContactId(@NonNull ContentResolver resolver) {
        Map<Long, String> emailByContactId = new HashMap<>();
        Set<Long> primaryAssigned = new HashSet<>();
        String[] emailProjection = new String[]{
                ContactsContract.CommonDataKinds.Email.CONTACT_ID,
                ContactsContract.CommonDataKinds.Email.ADDRESS,
                ContactsContract.CommonDataKinds.Email.IS_PRIMARY
        };
        try (Cursor emailCursor = resolver.query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                emailProjection,
                null,
                null,
                null
        )) {
            if (emailCursor == null) {
                return emailByContactId;
            }
            int idIdx = emailCursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.CONTACT_ID);
            int addrIdx = emailCursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.ADDRESS);
            int primaryIdx = emailCursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.IS_PRIMARY);
            while (emailCursor.moveToNext()) {
                long contactId = emailCursor.getLong(idIdx);
                String address = emailCursor.getString(addrIdx);
                boolean isPrimary = emailCursor.getInt(primaryIdx) == 1;
                if (TextUtils.isEmpty(address)) {
                    continue;
                }
                if (isPrimary) {
                    emailByContactId.put(contactId, address.trim());
                    primaryAssigned.add(contactId);
                } else if (!primaryAssigned.contains(contactId) && !emailByContactId.containsKey(contactId)) {
                    emailByContactId.put(contactId, address.trim());
                }
            }
        } catch (SecurityException ignored) {
            return emailByContactId;
        }
        return emailByContactId;
    }

    private void appendEmailOnlyContacts(
            @NonNull ContentResolver resolver,
            @NonNull Map<Long, String> emailByContactId,
            @NonNull Set<Long> seenContactIds,
            @NonNull List<ContactModel> target
    ) {
        String[] contactProjection = new String[]{
                ContactsContract.Contacts._ID,
                ContactsContract.Contacts.LOOKUP_KEY,
                ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                ContactsContract.Contacts.PHOTO_URI,
                ContactsContract.Contacts.STARRED
        };
        try (Cursor cursor = resolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                contactProjection,
                null,
                null,
                null
        )) {
            if (cursor == null) {
                return;
            }
            int idIdx = cursor.getColumnIndexOrThrow(ContactsContract.Contacts._ID);
            int lookupIdx = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.LOOKUP_KEY);
            int nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY);
            int photoIdx = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.PHOTO_URI);
            int starredIdx = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.STARRED);
            while (cursor.moveToNext()) {
                long contactId = cursor.getLong(idIdx);
                if (seenContactIds.contains(contactId)) {
                    continue;
                }
                String email = emailByContactId.get(contactId);
                if (TextUtils.isEmpty(email)) {
                    continue;
                }
                String lookupKey = cursor.getString(lookupIdx);
                String name = cursor.getString(nameIdx);
                String photoUri = cursor.getString(photoIdx);
                boolean systemStarred = cursor.getInt(starredIdx) == 1;

                target.add(new ContactModel(
                        contactId,
                        lookupKey,
                        name,
                        "",
                        email,
                        photoUri,
                        systemStarred,
                        false,
                        false
                ));
            }
        } catch (SecurityException ignored) {
            // Keep previously loaded contacts
        }
    }

    public static void sortContactsAlphabetically(@NonNull List<ContactModel> contacts) {
        Collator collator = Collator.getInstance(Locale.getDefault());
        collator.setStrength(Collator.PRIMARY);
        contacts.sort((a, b) -> {
            String nameA = a.getDisplayName();
            String nameB = b.getDisplayName();
            int nameCompare = collator.compare(nameA, nameB);
            if (nameCompare != 0) {
                return nameCompare;
            }
            int phoneCompare = collator.compare(a.getPhoneNumber(), b.getPhoneNumber());
            if (phoneCompare != 0) {
                return phoneCompare;
            }
            return Long.compare(a.getId(), b.getId());
        });
    }

    private List<CallHistoryModel> queryCallHistorySync(String filterDigits) {
        List<CallHistoryModel> history = new ArrayList<>();
        ContentResolver resolver = appContext.getContentResolver();

        Map<String, ContactModel> contactLookup = new HashMap<>();
        if (hasContactsPermission()) {
            for (ContactModel contact : queryDeviceContactsSync()) {
                String digits = normalizeDigits(contact.getPhoneNumber());
                if (!TextUtils.isEmpty(digits) && !contactLookup.containsKey(digits)) {
                    contactLookup.put(digits, contact);
                }
            }
        }

        String[] projection = new String[]{
                CallLog.Calls._ID,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.NUMBER,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION
        };

        try (Cursor cursor = resolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                CallLog.Calls.DATE + " DESC"
        )) {
            if (cursor == null) {
                return history;
            }
            while (cursor.moveToNext() && history.size() < MAX_CALL_LOG_ENTRIES) {
                long id = cursor.getLong(cursor.getColumnIndexOrThrow(CallLog.Calls._ID));
                String cachedName = cursor.getString(cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME));
                String number = cursor.getString(cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER));
                int type = cursor.getInt(cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE));
                long dateMillis = cursor.getLong(cursor.getColumnIndexOrThrow(CallLog.Calls.DATE));
                long duration = cursor.getLong(cursor.getColumnIndexOrThrow(CallLog.Calls.DURATION));

                String normalized = normalizeDigits(number);
                if (!TextUtils.isEmpty(filterDigits) && !numbersMatch(filterDigits, normalized)) {
                    continue;
                }

                ContactModel matched = findInLookup(contactLookup, normalized);
                long contactId = matched != null ? matched.getId() : -1L;
                String lookupKey = matched != null ? matched.getLookupKey() : "";
                String displayName = !TextUtils.isEmpty(cachedName)
                        ? cachedName
                        : (matched != null ? matched.getName() : "");

                boolean isSpam = isSpamWarningsEnabled() && isSpamNumber(number);
                boolean isBlocked = isBlockedNumber(number)
                        || type == CallLog.Calls.BLOCKED_TYPE;

                history.add(new CallHistoryModel(
                        id,
                        contactId,
                        lookupKey,
                        displayName,
                        number,
                        type,
                        dateMillis,
                        duration,
                        isSpam,
                        isBlocked
                ));
            }
        } catch (SecurityException ignored) {
            return new ArrayList<>();
        }
        return history;
    }

    private ContactModel findInLookup(Map<String, ContactModel> lookup, String digits) {
        if (TextUtils.isEmpty(digits)) {
            return null;
        }
        ContactModel direct = lookup.get(digits);
        if (direct != null) {
            return direct;
        }
        for (Map.Entry<String, ContactModel> entry : lookup.entrySet()) {
            if (numbersMatch(digits, entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    public List<ContactModel> filterContacts(
            @NonNull List<ContactModel> source,
            @NonNull String query
    ) {
        String trimmed = query.trim().toLowerCase(Locale.getDefault());
        if (trimmed.isEmpty()) {
            return new ArrayList<>(source);
        }
        String queryDigits = normalizeDigits(trimmed);
        boolean isNumericQuery = !queryDigits.isEmpty() && trimmed.matches("[0-9+*#\\s-]+");

        List<ContactModel> filtered = new ArrayList<>();
        for (ContactModel contact : source) {
            String nameLower = contact.getName().toLowerCase(Locale.getDefault());
            String emailLower = contact.getEmail().toLowerCase(Locale.getDefault());
            String phoneDigits = normalizeDigits(contact.getPhoneNumber());

            if (nameLower.contains(trimmed)
                    || emailLower.contains(trimmed)
                    || contact.getPhoneNumber().toLowerCase(Locale.getDefault()).contains(trimmed)
                    || (!queryDigits.isEmpty() && phoneDigits.contains(queryDigits))) {
                filtered.add(contact);
            } else if (isNumericQuery && matchesT9(nameLower, queryDigits)) {
                filtered.add(contact);
            }
        }
        return filtered;
    }

    public List<CallHistoryModel> filterCallHistory(
            @NonNull List<CallHistoryModel> source,
            @NonNull String query
    ) {
        String trimmed = query.trim().toLowerCase(Locale.getDefault());
        if (trimmed.isEmpty()) {
            return new ArrayList<>(source);
        }
        String queryDigits = normalizeDigits(trimmed);
        List<CallHistoryModel> filtered = new ArrayList<>();
        for (CallHistoryModel item : source) {
            String nameLower = item.getContactName().toLowerCase(Locale.getDefault());
            String numberLower = item.getPhoneNumber().toLowerCase(Locale.getDefault());
            String numberDigits = normalizeDigits(item.getPhoneNumber());

            if (nameLower.contains(trimmed)
                    || numberLower.contains(trimmed)
                    || (!queryDigits.isEmpty() && numberDigits.contains(queryDigits))) {
                filtered.add(item);
            }
        }
        return filtered;
    }

    public List<CallHistoryModel> filterMissedCallHistory(
            @NonNull List<CallHistoryModel> source,
            @NonNull String query
    ) {
        List<CallHistoryModel> missedOnly = new ArrayList<>();
        for (CallHistoryModel item : source) {
            int type = item.getCallType();
            if (type == CallLog.Calls.MISSED_TYPE || type == CallLog.Calls.REJECTED_TYPE) {
                missedOnly.add(item);
            }
        }
        return filterCallHistory(missedOnly, query);
    }

    private boolean matchesT9(@NonNull String nameLower, @NonNull String queryDigits) {
        StringBuilder t9 = new StringBuilder();
        for (int i = 0; i < nameLower.length(); i++) {
            char c = nameLower.charAt(i);
            char digit = charToT9Digit(c);
            if (digit != 0) {
                t9.append(digit);
            }
        }
        return t9.toString().contains(queryDigits);
    }

    private char charToT9Digit(char c) {
        if (c >= '0' && c <= '9') {
            return c;
        }
        if (c >= 'a' && c <= 'c') return '2';
        if (c >= 'd' && c <= 'f') return '3';
        if (c >= 'g' && c <= 'i') return '4';
        if (c >= 'j' && c <= 'l') return '5';
        if (c >= 'm' && c <= 'o') return '6';
        if (c >= 'p' && c <= 's') return '7';
        if (c >= 't' && c <= 'v') return '8';
        if (c >= 'w' && c <= 'z') return '9';
        return 0;
    }

    @NonNull
    public static String normalizeDigits(String phoneNumber) {
        if (phoneNumber == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < phoneNumber.length(); i++) {
            char c = phoneNumber.charAt(i);
            if (Character.isDigit(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static boolean numbersMatch(String aDigits, String bDigits) {
        if (TextUtils.isEmpty(aDigits) || TextUtils.isEmpty(bDigits)) {
            return false;
        }
        if (aDigits.equals(bDigits)) {
            return true;
        }
        int minCompare = 7;
        if (aDigits.length() >= minCompare && bDigits.length() >= minCompare) {
            String tailA = aDigits.substring(aDigits.length() - minCompare);
            String tailB = bDigits.substring(bDigits.length() - minCompare);
            return tailA.equals(tailB);
        }
        return false;
    }

    // --- Local Caller Protection Flags ---

    public boolean isSpamNumber(String phoneNumber) {
        return containsNormalized(KEY_SPAM_NUMBERS, phoneNumber);
    }

    public void setSpamNumber(String phoneNumber, boolean spam) {
        updateNormalizedSet(KEY_SPAM_NUMBERS, phoneNumber, spam);
    }

    public boolean isBlockedNumber(String phoneNumber) {
        return containsNormalized(KEY_BLOCKED_NUMBERS, phoneNumber);
    }

    public void setBlockedNumber(String phoneNumber, boolean blocked) {
        updateNormalizedSet(KEY_BLOCKED_NUMBERS, phoneNumber, blocked);
    }

    public boolean isFavoriteNumber(String phoneNumber) {
        return containsNormalized(KEY_FAVORITE_NUMBERS, phoneNumber);
    }

    public void setFavoriteNumber(String phoneNumber, boolean favorite) {
        updateNormalizedSet(KEY_FAVORITE_NUMBERS, phoneNumber, favorite);
    }

    public void clearAllCallerFlags() {
        prefs.edit()
                .remove(KEY_SPAM_NUMBERS)
                .remove(KEY_BLOCKED_NUMBERS)
                .remove(KEY_FAVORITE_NUMBERS)
                .apply();
    }

    private boolean containsNormalized(String key, String phoneNumber) {
        String digits = normalizeDigits(phoneNumber);
        if (TextUtils.isEmpty(digits)) {
            return false;
        }
        Set<String> set = prefs.getStringSet(key, null);
        if (set == null) {
            return false;
        }
        for (String stored : set) {
            if (numbersMatch(digits, stored)) {
                return true;
            }
        }
        return false;
    }

    private void updateNormalizedSet(String key, String phoneNumber, boolean add) {
        String digits = normalizeDigits(phoneNumber);
        if (TextUtils.isEmpty(digits)) {
            return;
        }
        Set<String> existing = prefs.getStringSet(key, null);
        Set<String> updated = existing != null ? new HashSet<>(existing) : new HashSet<>();
        if (add) {
            updated.add(digits);
        } else {
            updated.removeIf(stored -> numbersMatch(digits, stored));
        }
        prefs.edit().putStringSet(key, updated).apply();
    }

    // --- App Preferences ---

    public boolean isSpamWarningsEnabled() {
        return prefs.getBoolean(PREF_SPAM_WARNINGS, true);
    }

    public void setSpamWarningsEnabled(boolean enabled) {
        prefs.edit().putBoolean(PREF_SPAM_WARNINGS, enabled).apply();
    }

    public boolean isAutoGuardBlockedEnabled() {
        return prefs.getBoolean(PREF_AUTO_GUARD_BLOCKED, true);
    }

    public void setAutoGuardBlockedEnabled(boolean enabled) {
        prefs.edit().putBoolean(PREF_AUTO_GUARD_BLOCKED, enabled).apply();
    }

    public boolean isDirectCallingEnabled() {
        return prefs.getBoolean(PREF_DIRECT_CALLING, false);
    }

    public void setDirectCallingEnabled(boolean enabled) {
        prefs.edit().putBoolean(PREF_DIRECT_CALLING, enabled).apply();
    }

    public boolean isDialpadTonesEnabled() {
        return prefs.getBoolean(PREF_DIALPAD_TONES, true);
    }

    public void setDialpadTonesEnabled(boolean enabled) {
        prefs.edit().putBoolean(PREF_DIALPAD_TONES, enabled).apply();
    }

    public boolean isVibrateOnKeypressEnabled() {
        return prefs.getBoolean(PREF_VIBRATE_KEYPRESS, true);
    }

    public void setVibrateOnKeypressEnabled(boolean enabled) {
        prefs.edit().putBoolean(PREF_VIBRATE_KEYPRESS, enabled).apply();
    }

    // --- Call Dispatch Helper ---

    public void placeCall(@NonNull Activity activity, String phoneNumber) {
        if (TextUtils.isEmpty(phoneNumber)) {
            Toast.makeText(activity, R.string.msg_enter_valid_number, Toast.LENGTH_SHORT).show();
            return;
        }
        if (isAutoGuardBlockedEnabled() && isBlockedNumber(phoneNumber)) {
            Toast.makeText(activity, R.string.msg_blocked_call_warning, Toast.LENGTH_SHORT).show();
            return;
        }
        Uri telUri = Uri.parse("tel:" + Uri.encode(phoneNumber.trim()));
        boolean useDirectCall = isDirectCallingEnabled() && hasCallPhonePermission();
        Intent callIntent = new Intent(
                useDirectCall ? Intent.ACTION_CALL : Intent.ACTION_DIAL,
                telUri
        );
        if (callIntent.resolveActivity(activity.getPackageManager()) != null) {
            activity.startActivity(callIntent);
        } else {
            Intent dialFallback = new Intent(Intent.ACTION_DIAL, telUri);
            if (dialFallback.resolveActivity(activity.getPackageManager()) != null) {
                activity.startActivity(dialFallback);
            } else {
                Toast.makeText(activity, R.string.msg_no_phone_app, Toast.LENGTH_SHORT).show();
            }
        }
    }
}
