package com.example.smartcontacts.repository;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.OperationApplicationException;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.exifinterface.media.ExifInterface;

import com.example.smartcontacts.R;
import com.example.smartcontacts.model.BlockedContactModel;
import com.example.smartcontacts.model.CallHistoryModel;
import com.example.smartcontacts.model.ContactModel;
import com.example.smartcontacts.util.PermissionManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.Collator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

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

    public interface UpdateContactCallback {
        void onComplete(boolean updated);
    }

    public interface PhotoUpdateCallback {
        void onComplete(boolean success);
    }

    private static final String PREFS_NAME = "smart_contacts_prefs";
    private static final String KEY_SPAM_NUMBERS = "spam_numbers";
    private static final String KEY_BLOCKED_NUMBERS = "blocked_numbers";
    private static final String KEY_BLOCKED_METADATA = "blocked_metadata_json";
    private static final String KEY_REPORT_REASONS = "report_reasons_json";
    private static final String KEY_FAVORITE_NUMBERS = "favorite_numbers";

    private static final String PREF_SPAM_WARNINGS = "pref_spam_warnings";
    private static final String PREF_AUTO_GUARD_BLOCKED = "pref_auto_guard_blocked";
    private static final String PREF_DIRECT_CALLING = "pref_direct_calling";
    private static final String PREF_DIALPAD_TONES = "pref_dialpad_tones";
    private static final String PREF_VIBRATE_KEYPRESS = "pref_vibrate_keypress";
    private static final String PREF_THEME_MODE = "pref_theme_mode";
    private static final String PREF_SHOW_CONTACT_PHOTOS = "pref_show_contact_photos";
    private static final String PREF_SHOW_CONTACT_EMAILS = "pref_show_contact_emails";
    private static final String PREF_SORT_BY_LAST_NAME = "pref_sort_by_last_name";

    private static final int MAX_CALL_LOG_ENTRIES = 150;
    private static final Pattern DIACRITICS_PATTERN =
            Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern WHITESPACE_PATTERN = Pattern.compile("\\s+");

    private final Context appContext;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ExecutorService searchExecutor = Executors.newSingleThreadExecutor();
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

    /**
     * Updates an existing device contact's name, phone number, and email in place
     * using the selected contact ID without creating a duplicate RawContact.
     */
    public void updateDeviceContact(
            long contactId,
            String originalPhone,
            String originalEmail,
            @NonNull String newName,
            @NonNull String newPhone,
            @NonNull String newEmail,
            @NonNull UpdateContactCallback callback
    ) {
        if (!hasWriteContactsPermission() || contactId <= 0) {
            mainHandler.post(() -> callback.onComplete(false));
            return;
        }
        final String trimmedName = newName.trim();
        final String trimmedPhone = newPhone.trim();
        final String trimmedEmail = newEmail.trim();
        final String origPhoneDigits = normalizeDigits(originalPhone);
        final String origEmailLower = originalEmail != null
                ? originalEmail.trim().toLowerCase(Locale.getDefault())
                : "";

        executor.execute(() -> {
            boolean success = false;
            ContentResolver resolver = appContext.getContentResolver();
            try {
                long rawContactId = findExistingRawContactId(resolver, contactId);
                if (rawContactId <= 0) {
                    mainHandler.post(() -> callback.onComplete(false));
                    return;
                }

                ArrayList<ContentProviderOperation> ops = new ArrayList<>();

                // 1. Update or insert StructuredName row on the existing contact
                long nameRowId = findExistingDataRowId(
                        resolver,
                        contactId,
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
                        null,
                        null
                );
                if (nameRowId > 0) {
                    ops.add(ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                            .withSelection(ContactsContract.Data._ID + "=?",
                                    new String[]{String.valueOf(nameRowId)})
                            .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, null)
                            .withValue(ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME, null)
                            .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, null)
                            .withValue(ContactsContract.CommonDataKinds.StructuredName.PREFIX, null)
                            .withValue(ContactsContract.CommonDataKinds.StructuredName.SUFFIX, null)
                            .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, trimmedName)
                            .build());
                } else if (!trimmedName.isEmpty()) {
                    ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                            .withValue(ContactsContract.Data.MIMETYPE,
                                    ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, trimmedName)
                            .build());
                }

                // 2. Update, delete, or insert Phone row matching the selected number
                long phoneRowId = findExistingDataRowId(
                        resolver,
                        contactId,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        origPhoneDigits
                );
                if (phoneRowId > 0) {
                    if (trimmedPhone.isEmpty()) {
                        ops.add(ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
                                .withSelection(ContactsContract.Data._ID + "=?",
                                        new String[]{String.valueOf(phoneRowId)})
                                .build());
                    } else {
                        ops.add(ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                                .withSelection(ContactsContract.Data._ID + "=?",
                                        new String[]{String.valueOf(phoneRowId)})
                                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, trimmedPhone)
                                .withValue(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER, null)
                                .build());
                    }
                } else if (!trimmedPhone.isEmpty()) {
                    ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                            .withValue(ContactsContract.Data.MIMETYPE,
                                    ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, trimmedPhone)
                            .withValue(ContactsContract.CommonDataKinds.Phone.TYPE,
                                    ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                            .build());
                }

                // 3. Update, delete, or insert Email row on the existing contact
                long emailRowId = findExistingDataRowId(
                        resolver,
                        contactId,
                        ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.Email.ADDRESS,
                        origEmailLower
                );
                if (emailRowId > 0) {
                    if (trimmedEmail.isEmpty()) {
                        ops.add(ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
                                .withSelection(ContactsContract.Data._ID + "=?",
                                        new String[]{String.valueOf(emailRowId)})
                                .build());
                    } else {
                        ops.add(ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                                .withSelection(ContactsContract.Data._ID + "=?",
                                        new String[]{String.valueOf(emailRowId)})
                                .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, trimmedEmail)
                                .build());
                    }
                } else if (!trimmedEmail.isEmpty()) {
                    ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                            .withValue(ContactsContract.Data.MIMETYPE,
                                    ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, trimmedEmail)
                            .withValue(ContactsContract.CommonDataKinds.Email.TYPE,
                                    ContactsContract.CommonDataKinds.Email.TYPE_WORK)
                            .build());
                }

                if (!ops.isEmpty()) {
                    resolver.applyBatch(ContactsContract.AUTHORITY, ops);
                    success = true;
                }
            } catch (SecurityException | RemoteException | OperationApplicationException ignored) {
                success = false;
            }
            boolean finalSuccess = success;
            mainHandler.post(() -> callback.onComplete(finalSuccess));
        });
    }

    /**
     * Reads, rotates (EXIF), downsamples, compresses, and saves a selected photo
     * directly onto the existing device contact via ContactsContract.Data.
     */
    public void updateContactPhoto(
            long contactId,
            @NonNull Uri imageUri,
            @NonNull PhotoUpdateCallback callback
    ) {
        if (!hasWriteContactsPermission() || contactId <= 0) {
            mainHandler.post(() -> callback.onComplete(false));
            return;
        }
        executor.execute(() -> {
            boolean success = false;
            ContentResolver resolver = appContext.getContentResolver();
            try {
                long rawContactId = findExistingRawContactId(resolver, contactId);
                if (rawContactId <= 0) {
                    mainHandler.post(() -> callback.onComplete(false));
                    return;
                }
                byte[] jpegBytes = compressContactPhotoBytes(resolver, imageUri, 512);
                if (jpegBytes == null || jpegBytes.length == 0) {
                    mainHandler.post(() -> callback.onComplete(false));
                    return;
                }

                long existingPhotoRowId = findExistingDataRowId(
                        resolver,
                        contactId,
                        ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE,
                        null,
                        null
                );

                ArrayList<ContentProviderOperation> ops = new ArrayList<>();
                if (existingPhotoRowId > 0) {
                    ops.add(ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                            .withSelection(ContactsContract.Data._ID + "=?",
                                    new String[]{String.valueOf(existingPhotoRowId)})
                            .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, jpegBytes)
                            .withValue(ContactsContract.Data.IS_SUPER_PRIMARY, 1)
                            .build());
                } else {
                    ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                            .withValue(ContactsContract.Data.MIMETYPE,
                                    ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, jpegBytes)
                            .withValue(ContactsContract.Data.IS_SUPER_PRIMARY, 1)
                            .build());
                }
                resolver.applyBatch(ContactsContract.AUTHORITY, ops);
                success = true;
            } catch (SecurityException | RemoteException | OperationApplicationException ignored) {
                success = false;
            }
            boolean finalSuccess = success;
            mainHandler.post(() -> callback.onComplete(finalSuccess));
        });
    }

    /**
     * Removes all photo rows attached to the specified device contact.
     */
    public void removeContactPhoto(long contactId, @NonNull PhotoUpdateCallback callback) {
        if (!hasWriteContactsPermission() || contactId <= 0) {
            mainHandler.post(() -> callback.onComplete(false));
            return;
        }
        executor.execute(() -> {
            boolean success = false;
            try {
                String selection = ContactsContract.Data.CONTACT_ID + "=? AND "
                        + ContactsContract.Data.MIMETYPE + "=?";
                String[] args = new String[]{
                        String.valueOf(contactId),
                        ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE
                };
                appContext.getContentResolver().delete(ContactsContract.Data.CONTENT_URI, selection, args);
                success = true;
            } catch (SecurityException ignored) {
                success = false;
            }
            boolean finalSuccess = success;
            mainHandler.post(() -> callback.onComplete(finalSuccess));
        });
    }

    private byte[] compressContactPhotoBytes(
            @NonNull ContentResolver resolver,
            @NonNull Uri imageUri,
            int maxDimPx
    ) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream is = resolver.openInputStream(imageUri)) {
            if (is == null) return null;
            BitmapFactory.decodeStream(is, null, bounds);
        } catch (IOException | SecurityException ignored) {
            return null;
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }

        int inSampleSize = 1;
        while ((bounds.outWidth / inSampleSize) > maxDimPx * 2
                || (bounds.outHeight / inSampleSize) > maxDimPx * 2) {
            inSampleSize *= 2;
        }

        BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
        decodeOpts.inSampleSize = inSampleSize;
        Bitmap bitmap;
        try (InputStream is = resolver.openInputStream(imageUri)) {
            if (is == null) return null;
            bitmap = BitmapFactory.decodeStream(is, null, decodeOpts);
        } catch (IOException | SecurityException | OutOfMemoryError ignored) {
            return null;
        }
        if (bitmap == null) {
            return null;
        }

        int rotationDegrees = readExifRotationDegrees(resolver, imageUri);
        Bitmap transformed = bitmap;
        if (rotationDegrees != 0) {
            Matrix matrix = new Matrix();
            matrix.postRotate(rotationDegrees);
            Bitmap rotated = Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (rotated != bitmap) {
                bitmap.recycle();
                transformed = rotated;
            }
        }

        int width = transformed.getWidth();
        int height = transformed.getHeight();
        if (width > maxDimPx || height > maxDimPx) {
            float scale = Math.min((float) maxDimPx / width, (float) maxDimPx / height);
            int targetW = Math.max(1, Math.round(width * scale));
            int targetH = Math.max(1, Math.round(height * scale));
            Bitmap scaled = Bitmap.createScaledBitmap(transformed, targetW, targetH, true);
            if (scaled != transformed) {
                transformed.recycle();
                transformed = scaled;
            }
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        boolean compressed = transformed.compress(Bitmap.CompressFormat.JPEG, 85, out);
        transformed.recycle();
        return compressed ? out.toByteArray() : null;
    }

    private int readExifRotationDegrees(@NonNull ContentResolver resolver, @NonNull Uri imageUri) {
        try (InputStream is = resolver.openInputStream(imageUri)) {
            if (is == null) return 0;
            ExifInterface exif = new ExifInterface(is);
            int orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    return 90;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    return 180;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    return 270;
                default:
                    return 0;
            }
        } catch (IOException | SecurityException ignored) {
            return 0;
        }
    }

    private long findExistingRawContactId(@NonNull ContentResolver resolver, long contactId) {
        String[] projection = new String[]{ContactsContract.RawContacts._ID};
        String selection = ContactsContract.RawContacts.CONTACT_ID + "=? AND "
                + ContactsContract.RawContacts.DELETED + "=0";
        try (Cursor cursor = resolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                projection,
                selection,
                new String[]{String.valueOf(contactId)},
                null
        )) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getLong(cursor.getColumnIndexOrThrow(ContactsContract.RawContacts._ID));
            }
        } catch (SecurityException ignored) {
            return -1L;
        }
        return -1L;
    }

    private long findExistingDataRowId(
            @NonNull ContentResolver resolver,
            long contactId,
            @NonNull String mimeType,
            String valueColumn,
            String preferredMatch
    ) {
        boolean isPhone = ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE.equals(mimeType);
        String[] projection = valueColumn != null
                ? new String[]{ContactsContract.Data._ID, valueColumn, ContactsContract.Data.IS_PRIMARY}
                : new String[]{ContactsContract.Data._ID};
        String selection = ContactsContract.Data.CONTACT_ID + "=? AND "
                + ContactsContract.Data.MIMETYPE + "=?";
        String[] args = new String[]{String.valueOf(contactId), mimeType};

        long firstRowId = -1L;
        long primaryRowId = -1L;
        try (Cursor cursor = resolver.query(
                ContactsContract.Data.CONTENT_URI,
                projection,
                selection,
                args,
                null
        )) {
            if (cursor == null) {
                return -1L;
            }
            int idIdx = cursor.getColumnIndexOrThrow(ContactsContract.Data._ID);
            int valIdx = valueColumn != null ? cursor.getColumnIndexOrThrow(valueColumn) : -1;
            int primaryIdx = valueColumn != null
                    ? cursor.getColumnIndexOrThrow(ContactsContract.Data.IS_PRIMARY) : -1;
            while (cursor.moveToNext()) {
                long rowId = cursor.getLong(idIdx);
                if (firstRowId < 0) {
                    firstRowId = rowId;
                }
                if (valIdx >= 0 && primaryIdx >= 0 && cursor.getInt(primaryIdx) == 1 && primaryRowId < 0) {
                    primaryRowId = rowId;
                }
                if (valIdx >= 0 && !TextUtils.isEmpty(preferredMatch)) {
                    String rawVal = cursor.getString(valIdx);
                    if (!TextUtils.isEmpty(rawVal)) {
                        if (isPhone && numbersMatch(preferredMatch, normalizeDigits(rawVal))) {
                            return rowId;
                        } else if (!isPhone && rawVal.trim().toLowerCase(Locale.getDefault()).equals(preferredMatch)) {
                            return rowId;
                        }
                    }
                }
            }
        } catch (SecurityException ignored) {
            return -1L;
        }
        return primaryRowId > 0 ? primaryRowId : firstRowId;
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
                for (String num : contact.getPhoneNumbers()) {
                    if (numbersMatch(target, normalizeDigits(num))) {
                        found = contact.withDisplayPhone(num);
                        break;
                    }
                }
                if (found != null) {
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

    private static final class ContactAccumulator {
        final long id;
        String lookupKey;
        String name;
        String photoUri;
        boolean starred;
        String primaryNumber;
        final List<String> numbers = new ArrayList<>();
        final List<String> numberDigits = new ArrayList<>();

        ContactAccumulator(long id, String lookupKey, String name, String photoUri, boolean starred) {
            this.id = id;
            this.lookupKey = lookupKey != null ? lookupKey : "";
            this.name = name != null ? name : "";
            this.photoUri = photoUri;
            this.starred = starred;
        }

        void addNumber(@NonNull String rawNumber, boolean isPrimary) {
            String trimmed = rawNumber.trim();
            if (trimmed.isEmpty()) {
                return;
            }
            String digits = normalizeDigits(trimmed);
            for (int i = 0; i < numbers.size(); i++) {
                String existingDigits = numberDigits.get(i);
                boolean exactMatch = digits.isEmpty()
                        ? numbers.get(i).equalsIgnoreCase(trimmed)
                        : digits.equals(existingDigits);
                boolean equivalentMatch = !digits.isEmpty()
                        && !existingDigits.isEmpty()
                        && numbersMatch(digits, existingDigits);
                if (exactMatch || equivalentMatch) {
                    // Prefer the more complete formatted number (e.g. with country code)
                    if (digits.length() > existingDigits.length()) {
                        numbers.set(i, trimmed);
                        numberDigits.set(i, digits);
                    }
                    if (isPrimary) {
                        primaryNumber = numbers.get(i);
                    }
                    return;
                }
            }
            if (isPrimary) {
                numbers.add(0, trimmed);
                numberDigits.add(0, digits);
                primaryNumber = trimmed;
            } else {
                numbers.add(trimmed);
                numberDigits.add(digits);
                if (primaryNumber == null) {
                    primaryNumber = trimmed;
                }
            }
        }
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
                ContactsContract.CommonDataKinds.Phone.STARRED,
                ContactsContract.CommonDataKinds.Phone.IS_PRIMARY,
                ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY
        };

        Map<Long, ContactAccumulator> groupedByContactId = new LinkedHashMap<>();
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
                int primaryIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.IS_PRIMARY);
                int superPrimaryIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY);

                while (cursor.moveToNext()) {
                    long contactId = cursor.getLong(idIdx);
                    String lookupKey = cursor.getString(lookupIdx);
                    String name = cursor.getString(nameIdx);
                    String number = cursor.getString(numberIdx);
                    String photoUri = cursor.getString(photoIdx);
                    boolean systemStarred = cursor.getInt(starredIdx) == 1;
                    boolean isPrimary = cursor.getInt(primaryIdx) == 1
                            || cursor.getInt(superPrimaryIdx) == 1;

                    if (TextUtils.isEmpty(number)) {
                        continue;
                    }

                    ContactAccumulator acc = groupedByContactId.get(contactId);
                    if (acc == null) {
                        acc = new ContactAccumulator(contactId, lookupKey, name, photoUri, systemStarred);
                        groupedByContactId.put(contactId, acc);
                    } else {
                        if (TextUtils.isEmpty(acc.name) && !TextUtils.isEmpty(name)) {
                            acc.name = name;
                        }
                        if (TextUtils.isEmpty(acc.lookupKey) && !TextUtils.isEmpty(lookupKey)) {
                            acc.lookupKey = lookupKey;
                        }
                        if (TextUtils.isEmpty(acc.photoUri) && !TextUtils.isEmpty(photoUri)) {
                            acc.photoUri = photoUri;
                        }
                        acc.starred = acc.starred || systemStarred;
                    }
                    acc.addNumber(number, isPrimary);
                }
            }
        } catch (SecurityException ignored) {
            return new ArrayList<>();
        }

        boolean spamWarningsEnabled = isSpamWarningsEnabled();
        for (ContactAccumulator acc : groupedByContactId.values()) {
            if (acc.numbers.isEmpty()) {
                continue;
            }
            String displayPhone = acc.primaryNumber != null ? acc.primaryNumber : acc.numbers.get(0);
            String email = emailByContactId.get(acc.id);
            boolean isSpam = false;
            boolean isBlocked = false;
            boolean isFavorite = acc.starred;
            for (String num : acc.numbers) {
                if (spamWarningsEnabled && isSpamNumber(num)) {
                    isSpam = true;
                }
                if (isBlockedNumber(num)) {
                    isBlocked = true;
                }
                if (isFavoriteNumber(num)) {
                    isFavorite = true;
                }
            }
            contacts.add(new ContactModel(
                    acc.id,
                    acc.lookupKey,
                    acc.name,
                    displayPhone,
                    acc.numbers,
                    email,
                    acc.photoUri,
                    isFavorite,
                    isSpam,
                    isBlocked
            ));
        }

        // 2. Include email-only contacts that have no phone number
        if (!emailByContactId.isEmpty()) {
            appendEmailOnlyContacts(resolver, emailByContactId, groupedByContactId.keySet(), contacts);
        }

        // 3. Locale-aware, case-insensitive alphabetical sort (first or last name)
        sortContactsAlphabetically(contacts, isSortByLastNameEnabled());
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
        sortContactsAlphabetically(contacts, false);
    }

    public static void sortContactsAlphabetically(
            @NonNull List<ContactModel> contacts,
            boolean byLastName
    ) {
        Collator collator = Collator.getInstance(Locale.getDefault());
        collator.setStrength(Collator.PRIMARY);
        contacts.sort((a, b) -> {
            String keyA = byLastName ? extractLastNameKey(a.getDisplayName()) : a.getDisplayName();
            String keyB = byLastName ? extractLastNameKey(b.getDisplayName()) : b.getDisplayName();
            int nameCompare = collator.compare(keyA, keyB);
            if (nameCompare != 0) {
                return nameCompare;
            }
            int fullCompare = collator.compare(a.getDisplayName(), b.getDisplayName());
            if (fullCompare != 0) {
                return fullCompare;
            }
            int phoneCompare = collator.compare(a.getPhoneNumber(), b.getPhoneNumber());
            if (phoneCompare != 0) {
                return phoneCompare;
            }
            return Long.compare(a.getId(), b.getId());
        });
    }

    @NonNull
    private static String extractLastNameKey(@NonNull String displayName) {
        String trimmed = displayName.trim();
        int lastSpace = trimmed.lastIndexOf(' ');
        if (lastSpace >= 0 && lastSpace + 1 < trimmed.length()) {
            return trimmed.substring(lastSpace + 1);
        }
        return trimmed;
    }

    private List<CallHistoryModel> queryCallHistorySync(String filterDigits) {
        List<CallHistoryModel> history = new ArrayList<>();
        ContentResolver resolver = appContext.getContentResolver();

        Map<String, ContactModel> contactLookup = new HashMap<>();
        if (hasContactsPermission()) {
            for (ContactModel contact : queryDeviceContactsSync()) {
                for (String num : contact.getPhoneNumbers()) {
                    String digits = normalizeDigits(num);
                    if (!TextUtils.isEmpty(digits) && !contactLookup.containsKey(digits)) {
                        contactLookup.put(digits, contact.withDisplayPhone(num));
                    }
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

    /**
     * Filters the complete contact list asynchronously on a dedicated background
     * thread and discards stale results using a monotonically increasing request ID.
     */
    public void filterContactsAsync(
            @NonNull List<ContactModel> completeList,
            @NonNull String query,
            int requestId,
            @NonNull AtomicInteger latestRequestId,
            @NonNull ContactsCallback callback
    ) {
        final List<ContactModel> snapshot = new ArrayList<>(completeList);
        searchExecutor.execute(() -> {
            if (requestId != latestRequestId.get()) {
                return;
            }
            List<ContactModel> filtered = filterContacts(snapshot, query);
            mainHandler.post(() -> {
                if (requestId == latestRequestId.get()) {
                    callback.onResult(filtered);
                }
            });
        });
    }

    public static List<ContactModel> filterContacts(
            @NonNull List<ContactModel> source,
            @NonNull String query
    ) {
        String trimmed = normalizeSearchText(query);
        if (trimmed.isEmpty()) {
            return new ArrayList<>(source);
        }
        String queryDigits = normalizeDigits(trimmed);
        boolean isPhoneLikeQuery = !queryDigits.isEmpty() && trimmed.matches("[0-9+*#()\\s.-]+");
        boolean isNumericQuery = !queryDigits.isEmpty() && trimmed.matches("[0-9+*#\\s-]+");
        String[] tokens = WHITESPACE_PATTERN.split(trimmed);

        List<ContactModel> filtered = new ArrayList<>();
        Set<Long> matchedContactIds = new HashSet<>();

        for (ContactModel contact : source) {
            if (matchedContactIds.contains(contact.getId())) {
                continue;
            }

            // 1. Check all phone numbers belonging to this contact
            String matchedPhone = findMatchingPhoneNumber(
                    contact.getPhoneNumbers(), trimmed, queryDigits, isPhoneLikeQuery);
            if (matchedPhone != null) {
                matchedContactIds.add(contact.getId());
                filtered.add(contact.withDisplayPhone(matchedPhone));
                continue;
            }

            // 2. Check normalized name (full, first, last, middle, partial, multi-token, accents)
            String nameNorm = normalizeSearchText(contact.getName());
            String emailNorm = normalizeSearchText(contact.getEmail());

            boolean nameOrEmailMatch = nameNorm.contains(trimmed) || emailNorm.contains(trimmed);
            if (!nameOrEmailMatch && tokens.length > 1) {
                nameOrEmailMatch = allTokensMatch(nameNorm, emailNorm, tokens);
            }

            if (nameOrEmailMatch || (isNumericQuery && matchesT9(nameNorm, queryDigits))) {
                matchedContactIds.add(contact.getId());
                filtered.add(contact);
            }
        }
        return filtered;
    }

    private static String findMatchingPhoneNumber(
            @NonNull List<String> phoneNumbers,
            @NonNull String trimmedQuery,
            @NonNull String queryDigits,
            boolean isPhoneLikeQuery
    ) {
        for (String num : phoneNumbers) {
            if (num == null || num.isEmpty()) {
                continue;
            }
            String numLower = num.toLowerCase(Locale.getDefault());
            if (numLower.contains(trimmedQuery)) {
                return num;
            }
            if (isPhoneLikeQuery && normalizeDigits(num).contains(queryDigits)) {
                return num;
            }
        }
        return null;
    }

    private static boolean allTokensMatch(
            @NonNull String nameNorm,
            @NonNull String emailNorm,
            @NonNull String[] tokens
    ) {
        for (String token : tokens) {
            if (token.isEmpty()) {
                continue;
            }
            if (!nameNorm.contains(token) && !emailNorm.contains(token)) {
                return false;
            }
        }
        return true;
    }

    @NonNull
    public static String normalizeSearchText(String input) {
        if (input == null) {
            return "";
        }
        String replaced = input.replace('\u00A0', ' ');
        String decomposed = Normalizer.normalize(replaced, Normalizer.Form.NFD);
        String stripped = DIACRITICS_PATTERN.matcher(decomposed).replaceAll("");
        return WHITESPACE_PATTERN.matcher(stripped.toLowerCase(Locale.getDefault())).replaceAll(" ").trim();
    }

    public static List<CallHistoryModel> filterCallHistory(
            @NonNull List<CallHistoryModel> source,
            @NonNull String query
    ) {
        String trimmed = query.trim().toLowerCase(Locale.getDefault());
        if (trimmed.isEmpty()) {
            return new ArrayList<>(source);
        }
        String queryDigits = normalizeDigits(trimmed);
        boolean isPhoneLikeQuery = !queryDigits.isEmpty() && trimmed.matches("[0-9+*#()\\s.-]+");
        List<CallHistoryModel> filtered = new ArrayList<>();
        for (CallHistoryModel item : source) {
            String nameLower = item.getContactName().toLowerCase(Locale.getDefault());
            String numberLower = item.getPhoneNumber().toLowerCase(Locale.getDefault());
            String numberDigits = normalizeDigits(item.getPhoneNumber());

            if (nameLower.contains(trimmed)
                    || numberLower.contains(trimmed)
                    || (isPhoneLikeQuery && numberDigits.contains(queryDigits))) {
                filtered.add(item);
            }
        }
        return filtered;
    }

    public static List<CallHistoryModel> filterMissedCallHistory(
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

    private static boolean matchesT9(@NonNull String nameLower, @NonNull String queryDigits) {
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

    private static char charToT9Digit(char c) {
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
        if (!spam) {
            clearReport(phoneNumber);
        }
    }

    public void reportNumber(String phoneNumber, @NonNull String reason) {
        String digits = normalizeDigits(phoneNumber);
        if (TextUtils.isEmpty(digits)) {
            return;
        }
        updateNormalizedSet(KEY_SPAM_NUMBERS, phoneNumber, true);
        JSONObject reasons = readJsonObject(KEY_REPORT_REASONS);
        try {
            reasons.put(digits, reason);
            prefs.edit().putString(KEY_REPORT_REASONS, reasons.toString()).apply();
        } catch (JSONException ignored) {
            // Keep spam flag even if metadata write fails
        }
    }

    @NonNull
    public String getReportReason(String phoneNumber) {
        String digits = normalizeDigits(phoneNumber);
        if (TextUtils.isEmpty(digits)) {
            return "";
        }
        JSONObject reasons = readJsonObject(KEY_REPORT_REASONS);
        String direct = reasons.optString(digits, "");
        if (!TextUtils.isEmpty(direct)) {
            return direct;
        }
        JSONArray keys = reasons.names();
        if (keys != null) {
            for (int i = 0; i < keys.length(); i++) {
                String key = keys.optString(i, "");
                if (numbersMatch(digits, key)) {
                    return reasons.optString(key, "");
                }
            }
        }
        return "";
    }

    public void clearReport(String phoneNumber) {
        String digits = normalizeDigits(phoneNumber);
        if (TextUtils.isEmpty(digits)) {
            return;
        }
        JSONObject reasons = readJsonObject(KEY_REPORT_REASONS);
        List<String> toRemove = new ArrayList<>();
        JSONArray keys = reasons.names();
        if (keys != null) {
            for (int i = 0; i < keys.length(); i++) {
                String key = keys.optString(i, "");
                if (numbersMatch(digits, key)) {
                    toRemove.add(key);
                }
            }
        }
        for (String key : toRemove) {
            reasons.remove(key);
        }
        prefs.edit().putString(KEY_REPORT_REASONS, reasons.toString()).apply();
        updateNormalizedSet(KEY_SPAM_NUMBERS, phoneNumber, false);
    }

    public boolean isBlockedNumber(String phoneNumber) {
        return containsNormalized(KEY_BLOCKED_NUMBERS, phoneNumber);
    }

    public void setBlockedNumber(String phoneNumber, boolean blocked) {
        if (blocked) {
            blockNumber(phoneNumber, "");
        } else {
            unblockNumber(phoneNumber);
        }
    }

    public void blockNumber(String phoneNumber, String displayName) {
        String digits = normalizeDigits(phoneNumber);
        if (TextUtils.isEmpty(digits)) {
            return;
        }
        updateNormalizedSet(KEY_BLOCKED_NUMBERS, phoneNumber, true);
        JSONArray existing = readJsonArray(KEY_BLOCKED_METADATA);
        JSONArray updated = new JSONArray();
        try {
            JSONObject entry = new JSONObject();
            entry.put("digits", digits);
            entry.put("phone", phoneNumber.trim());
            entry.put("name", displayName != null ? displayName.trim() : "");
            entry.put("timestamp", System.currentTimeMillis());
            updated.put(entry);

            for (int i = 0; i < existing.length(); i++) {
                JSONObject item = existing.optJSONObject(i);
                if (item != null && !numbersMatch(digits, item.optString("digits", ""))) {
                    updated.put(item);
                }
            }
            prefs.edit().putString(KEY_BLOCKED_METADATA, updated.toString()).apply();
        } catch (JSONException ignored) {
            // Keep blocked set even if metadata write fails
        }
    }

    public void unblockNumber(String phoneNumber) {
        String digits = normalizeDigits(phoneNumber);
        if (TextUtils.isEmpty(digits)) {
            return;
        }
        updateNormalizedSet(KEY_BLOCKED_NUMBERS, phoneNumber, false);
        JSONArray existing = readJsonArray(KEY_BLOCKED_METADATA);
        JSONArray updated = new JSONArray();
        for (int i = 0; i < existing.length(); i++) {
            JSONObject item = existing.optJSONObject(i);
            if (item != null && !numbersMatch(digits, item.optString("digits", ""))) {
                updated.put(item);
            }
        }
        prefs.edit().putString(KEY_BLOCKED_METADATA, updated.toString()).apply();
    }

    @NonNull
    public List<BlockedContactModel> getBlockedContacts() {
        List<BlockedContactModel> list = new ArrayList<>();
        Set<String> coveredDigits = new HashSet<>();
        JSONArray metadata = readJsonArray(KEY_BLOCKED_METADATA);
        for (int i = 0; i < metadata.length(); i++) {
            JSONObject item = metadata.optJSONObject(i);
            if (item == null) continue;
            String digits = item.optString("digits", "");
            String phone = item.optString("phone", digits);
            String name = item.optString("name", "");
            long ts = item.optLong("timestamp", 0L);
            if (!TextUtils.isEmpty(digits)) {
                coveredDigits.add(digits);
                list.add(new BlockedContactModel(phone, name, getReportReason(phone), ts));
            }
        }
        // Include any blocked numbers stored before metadata existed
        Set<String> rawSet = prefs.getStringSet(KEY_BLOCKED_NUMBERS, null);
        if (rawSet != null) {
            for (String digits : rawSet) {
                boolean matched = false;
                for (String covered : coveredDigits) {
                    if (numbersMatch(digits, covered)) {
                        matched = true;
                        break;
                    }
                }
                if (!matched && !TextUtils.isEmpty(digits)) {
                    list.add(new BlockedContactModel(digits, "", getReportReason(digits), 0L));
                }
            }
        }
        list.sort((a, b) -> Long.compare(b.getBlockedAtMillis(), a.getBlockedAtMillis()));
        return list;
    }

    public int getBlockedCount() {
        Set<String> rawSet = prefs.getStringSet(KEY_BLOCKED_NUMBERS, null);
        return rawSet != null ? rawSet.size() : 0;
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
                .remove(KEY_BLOCKED_METADATA)
                .remove(KEY_REPORT_REASONS)
                .remove(KEY_FAVORITE_NUMBERS)
                .apply();
    }

    private JSONArray readJsonArray(@NonNull String key) {
        String raw = prefs.getString(key, "[]");
        try {
            return new JSONArray(raw);
        } catch (JSONException ignored) {
            return new JSONArray();
        }
    }

    private JSONObject readJsonObject(@NonNull String key) {
        String raw = prefs.getString(key, "{}");
        try {
            return new JSONObject(raw);
        } catch (JSONException ignored) {
            return new JSONObject();
        }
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

    // --- Theme & Contact Display Preferences ---

    public int getThemeMode() {
        return prefs.getInt(PREF_THEME_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
    }

    public void setThemeMode(int mode) {
        prefs.edit().putInt(PREF_THEME_MODE, mode).apply();
    }

    public boolean isShowContactPhotosEnabled() {
        return prefs.getBoolean(PREF_SHOW_CONTACT_PHOTOS, true);
    }

    public void setShowContactPhotosEnabled(boolean enabled) {
        prefs.edit().putBoolean(PREF_SHOW_CONTACT_PHOTOS, enabled).apply();
    }

    public boolean isShowEmailsInListEnabled() {
        return prefs.getBoolean(PREF_SHOW_CONTACT_EMAILS, false);
    }

    public void setShowEmailsInListEnabled(boolean enabled) {
        prefs.edit().putBoolean(PREF_SHOW_CONTACT_EMAILS, enabled).apply();
    }

    public boolean isSortByLastNameEnabled() {
        return prefs.getBoolean(PREF_SORT_BY_LAST_NAME, false);
    }

    public void setSortByLastNameEnabled(boolean enabled) {
        prefs.edit().putBoolean(PREF_SORT_BY_LAST_NAME, enabled).apply();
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
        try {
            activity.startActivity(callIntent);
        } catch (SecurityException | ActivityNotFoundException ignored) {
            Intent dialFallback = new Intent(Intent.ACTION_DIAL, telUri);
            try {
                activity.startActivity(dialFallback);
            } catch (ActivityNotFoundException ex) {
                Toast.makeText(activity, R.string.msg_no_phone_app, Toast.LENGTH_SHORT).show();
            }
        }
    }
}
