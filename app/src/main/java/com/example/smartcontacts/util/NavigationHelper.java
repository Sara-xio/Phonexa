package com.example.smartcontacts.util;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.example.smartcontacts.R;
import com.example.smartcontacts.ui.ContactsActivity;
import com.example.smartcontacts.ui.DialerActivity;
import com.example.smartcontacts.ui.MainActivity;
import com.example.smartcontacts.ui.SettingsActivity;
import com.google.android.material.bottomnavigation.BottomNavigationView;

/**
 * Centralizes bottom navigation wiring, selected-tab synchronization,
 * duplicate-instance prevention, and predictable back navigation across
 * top-level screens: Home, Contacts, Keypad, and Settings.
 */
public final class NavigationHelper {

    public interface OnTabReselectedListener {
        void onReselected();
    }

    private NavigationHelper() {
    }

    public static void setupBottomNavigation(
            @NonNull Activity activity,
            @NonNull BottomNavigationView bottomNav,
            @IdRes int currentItemId
    ) {
        setupBottomNavigation(activity, bottomNav, currentItemId, null);
    }

    public static void setupBottomNavigation(
            @NonNull Activity activity,
            @NonNull BottomNavigationView bottomNav,
            @IdRes int currentItemId,
            @Nullable OnTabReselectedListener onReselectedListener
    ) {
        syncSelectedTab(bottomNav, currentItemId);

        bottomNav.setOnItemSelectedListener(item -> {
            int targetId = item.getItemId();
            if (targetId == currentItemId) {
                return true;
            }
            return navigateToTab(activity, currentItemId, targetId);
        });

        bottomNav.setOnItemReselectedListener(item -> {
            if (item.getItemId() == currentItemId && onReselectedListener != null) {
                onReselectedListener.onReselected();
            }
        });
    }

    public static void syncSelectedTab(
            @NonNull BottomNavigationView bottomNav,
            @IdRes int currentItemId
    ) {
        if (bottomNav.getSelectedItemId() != currentItemId) {
            bottomNav.setSelectedItemId(currentItemId);
        }
    }

    public static boolean navigateToTab(
            @NonNull Activity activity,
            @IdRes int currentItemId,
            @IdRes int targetItemId
    ) {
        if (targetItemId == currentItemId) {
            return true;
        }
        if (targetItemId == R.id.nav_home) {
            navigateToHome(activity);
            return true;
        }

        Class<?> targetClass = resolveDestination(targetItemId);
        if (targetClass == null) {
            return false;
        }

        Intent intent = new Intent(activity, targetClass);
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        activity.startActivity(intent);
        disableTransition(activity);

        if (!(activity instanceof MainActivity)) {
            activity.finish();
        }
        return true;
    }

    public static void navigateToHome(@NonNull Activity activity) {
        if (activity instanceof MainActivity) {
            return;
        }
        boolean wasTaskRoot = activity.isTaskRoot();
        Intent intent = new Intent(activity, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        activity.startActivity(intent);
        disableTransition(activity);
        if (wasTaskRoot) {
            activity.finish();
        }
    }

    public static void openDialer(@NonNull Activity activity) {
        Intent intent = new Intent(activity, DialerActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        activity.startActivity(intent);
        disableTransition(activity);
    }

    public static void openSettings(@NonNull Activity activity) {
        Intent intent = new Intent(activity, SettingsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        activity.startActivity(intent);
        disableTransition(activity);
    }

    /**
     * Registers predictable back navigation for secondary top-level tabs
     * (Contacts, Keypad, Settings) so pressing Back returns directly to Home
     * rather than stepping through previously visited sibling tabs.
     */
    public static void setupBackToHome(@NonNull AppCompatActivity activity) {
        activity.getOnBackPressedDispatcher().addCallback(
                activity,
                new OnBackPressedCallback(true) {
                    @Override
                    public void handleOnBackPressed() {
                        if (activity.isTaskRoot()) {
                            if (activity instanceof DialerActivity) {
                                activity.finish();
                            } else {
                                navigateToHome(activity);
                            }
                        } else {
                            activity.finish();
                            disableTransition(activity);
                        }
                    }
                }
        );
    }

    @Nullable
    private static Class<?> resolveDestination(@IdRes int itemId) {
        if (itemId == R.id.nav_home) {
            return MainActivity.class;
        } else if (itemId == R.id.nav_contacts) {
            return ContactsActivity.class;
        } else if (itemId == R.id.nav_keypad) {
            return DialerActivity.class;
        } else if (itemId == R.id.nav_settings) {
            return SettingsActivity.class;
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    public static void disableTransition(@NonNull Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0);
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0);
        } else {
            activity.overridePendingTransition(0, 0);
        }
    }
}
