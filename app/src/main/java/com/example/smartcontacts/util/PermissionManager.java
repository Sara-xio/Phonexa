package com.example.smartcontacts.util;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.telecom.TelecomManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

/**
 * Centralized helper for evaluating runtime permission states (granted, denied,
 * permanently denied), checking call log eligibility, and launching system settings
 * or default dialer role prompts.
 */
public final class PermissionManager {

    public enum PermissionType {
        READ_CONTACTS(Manifest.permission.READ_CONTACTS),
        WRITE_CONTACTS(Manifest.permission.WRITE_CONTACTS),
        READ_CALL_LOG(Manifest.permission.READ_CALL_LOG),
        CALL_PHONE(Manifest.permission.CALL_PHONE);

        private final String manifestPermission;

        PermissionType(String manifestPermission) {
            this.manifestPermission = manifestPermission;
        }

        @NonNull
        public String getManifestPermission() {
            return manifestPermission;
        }

        @NonNull
        public static PermissionType fromName(@Nullable String name) {
            if (name != null) {
                for (PermissionType type : values()) {
                    if (type.name().equals(name)) {
                        return type;
                    }
                }
            }
            return READ_CONTACTS;
        }
    }

    public enum PermissionState {
        GRANTED,
        NOT_REQUESTED,
        DENIED_CAN_RETRY,
        PERMANENTLY_DENIED
    }

    private static final String PREFS_NAME = "smart_contacts_permission_prefs";
    private static final String KEY_REQUESTED_PREFIX = "requested_";

    private PermissionManager() {
    }

    public static boolean isGranted(@NonNull Context context, @NonNull PermissionType type) {
        return ContextCompat.checkSelfPermission(context, type.getManifestPermission())
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean isPermissionDeclaredInManifest(
            @NonNull Context context,
            @NonNull PermissionType type
    ) {
        try {
            PackageInfo info;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                info = context.getPackageManager().getPackageInfo(
                        context.getPackageName(),
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS)
                );
            } else {
                info = context.getPackageManager().getPackageInfo(
                        context.getPackageName(),
                        PackageManager.GET_PERMISSIONS
                );
            }
            if (info.requestedPermissions != null) {
                String target = type.getManifestPermission();
                for (String perm : info.requestedPermissions) {
                    if (target.equals(perm)) {
                        return true;
                    }
                }
            }
        } catch (PackageManager.NameNotFoundException ignored) {
            return false;
        }
        return false;
    }

    public static boolean isDefaultDialer(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = context.getSystemService(RoleManager.class);
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                return roleManager.isRoleHeld(RoleManager.ROLE_DIALER);
            }
        }
        TelecomManager telecomManager = context.getSystemService(TelecomManager.class);
        if (telecomManager != null) {
            return context.getPackageName().equals(telecomManager.getDefaultDialerPackage());
        }
        return false;
    }

    /**
     * Call log access is eligible when the app declares READ_CALL_LOG and acts as a
     * dialer / caller-ID handler (holds ROLE_DIALER or exposes ACTION_DIAL).
     */
    public static boolean isEligibleForCallLogAccess(@NonNull Context context) {
        return isPermissionDeclaredInManifest(context, PermissionType.READ_CALL_LOG)
                && (isDefaultDialer(context) || canHandleDialIntent(context));
    }

    private static boolean canHandleDialIntent(@NonNull Context context) {
        Intent dialIntent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:123"));
        dialIntent.setPackage(context.getPackageName());
        return dialIntent.resolveActivity(context.getPackageManager()) != null;
    }

    public static void markPermissionRequested(
            @NonNull Context context,
            @NonNull PermissionType type
    ) {
        getPrefs(context).edit()
                .putBoolean(KEY_REQUESTED_PREFIX + type.getManifestPermission(), true)
                .apply();
    }

    public static boolean wasPermissionRequested(
            @NonNull Context context,
            @NonNull PermissionType type
    ) {
        return getPrefs(context).getBoolean(
                KEY_REQUESTED_PREFIX + type.getManifestPermission(), false);
    }

    @NonNull
    public static PermissionState getPermissionState(
            @NonNull Activity activity,
            @NonNull PermissionType type
    ) {
        if (isGranted(activity, type)) {
            return PermissionState.GRANTED;
        }
        if (ActivityCompat.shouldShowRequestPermissionRationale(
                activity, type.getManifestPermission())) {
            return PermissionState.DENIED_CAN_RETRY;
        }
        if (wasPermissionRequested(activity, type)) {
            return PermissionState.PERMANENTLY_DENIED;
        }
        return PermissionState.NOT_REQUESTED;
    }

    @NonNull
    public static Intent createAppSettingsIntent(@NonNull Context context) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.fromParts("package", context.getPackageName(), null));
        return intent;
    }

    @Nullable
    public static Intent createDefaultDialerIntent(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = context.getSystemService(RoleManager.class);
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                return roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER);
            }
        }
        Intent intent = new Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER);
        intent.putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME,
                context.getPackageName());
        if (intent.resolveActivity(context.getPackageManager()) != null) {
            return intent;
        }
        return null;
    }

    private static SharedPreferences getPrefs(@NonNull Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}
