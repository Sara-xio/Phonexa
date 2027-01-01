package com.example.smartcontacts.ui;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.example.smartcontacts.R;
import com.example.smartcontacts.databinding.ActivitySettingsBinding;
import com.example.smartcontacts.repository.ContactRepository;
import com.example.smartcontacts.util.NavigationHelper;
import com.example.smartcontacts.util.PermissionManager;
import com.example.smartcontacts.util.PermissionManager.PermissionState;
import com.example.smartcontacts.util.PermissionManager.PermissionType;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Professional Settings screen managing Appearance (Light / Dark / System mode),
 * Blocked Contacts, Calling Preferences, Contact Display Settings, Permission
 * Management, Privacy Information, and About Application details.
 */
public class SettingsActivity extends AppCompatActivity {

    private ActivitySettingsBinding binding;
    private ContactRepository repository;
    private boolean suppressDirectCallListener = false;
    private boolean suppressThemeListener = false;

    private final ActivityResultLauncher<Intent> permissionScreenLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> refreshStatuses()
            );

    private final ActivityResultLauncher<Intent> defaultDialerLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> refreshStatuses()
            );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivitySettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        WindowInsetsControllerCompat insetsController =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        insetsController.setAppearanceLightStatusBars(false);

        final int headerTopBase = binding.headerContainer.getPaddingTop();
        ViewCompat.setOnApplyWindowInsetsListener(binding.main, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.headerContainer.setPadding(
                    binding.headerContainer.getPaddingLeft(),
                    headerTopBase + systemBars.top,
                    binding.headerContainer.getPaddingRight(),
                    binding.headerContainer.getPaddingBottom()
            );
            v.setPadding(systemBars.left, 0, systemBars.right, systemBars.bottom);
            return insets;
        });

        repository = new ContactRepository(this);
        setupThemeToggle();
        setupSwitches();
        setupRows();
        setupBottomNavigation();
        NavigationHelper.setupBackToHome(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        NavigationHelper.syncSelectedTab(binding.bottomNav, R.id.nav_settings);
        refreshStatuses();
    }

    private void setupThemeToggle() {
        suppressThemeListener = true;
        int currentMode = repository.getThemeMode();
        if (currentMode == AppCompatDelegate.MODE_NIGHT_NO) {
            binding.toggleThemeMode.check(R.id.btnThemeLight);
        } else if (currentMode == AppCompatDelegate.MODE_NIGHT_YES) {
            binding.toggleThemeMode.check(R.id.btnThemeDark);
        } else {
            binding.toggleThemeMode.check(R.id.btnThemeSystem);
        }
        suppressThemeListener = false;

        binding.toggleThemeMode.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked || suppressThemeListener) return;
            int targetMode;
            if (checkedId == R.id.btnThemeLight) {
                targetMode = AppCompatDelegate.MODE_NIGHT_NO;
            } else if (checkedId == R.id.btnThemeDark) {
                targetMode = AppCompatDelegate.MODE_NIGHT_YES;
            } else {
                targetMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
            }
            if (repository.getThemeMode() != targetMode) {
                repository.setThemeMode(targetMode);
                AppCompatDelegate.setDefaultNightMode(targetMode);
            }
        });
    }

    private void setupSwitches() {
        binding.switchSpamWarnings.setChecked(repository.isSpamWarningsEnabled());
        binding.switchAutoGuardBlocked.setChecked(repository.isAutoGuardBlockedEnabled());
        binding.switchDialpadTones.setChecked(repository.isDialpadTonesEnabled());
        binding.switchVibrateKeypress.setChecked(repository.isVibrateOnKeypressEnabled());
        binding.switchShowPhotos.setChecked(repository.isShowContactPhotosEnabled());
        binding.switchShowEmails.setChecked(repository.isShowEmailsInListEnabled());
        binding.switchSortLastName.setChecked(repository.isSortByLastNameEnabled());

        binding.switchSpamWarnings.setOnCheckedChangeListener(
                (buttonView, isChecked) -> repository.setSpamWarningsEnabled(isChecked));
        binding.switchAutoGuardBlocked.setOnCheckedChangeListener(
                (buttonView, isChecked) -> repository.setAutoGuardBlockedEnabled(isChecked));
        binding.switchDialpadTones.setOnCheckedChangeListener(
                (buttonView, isChecked) -> repository.setDialpadTonesEnabled(isChecked));
        binding.switchVibrateKeypress.setOnCheckedChangeListener(
                (buttonView, isChecked) -> repository.setVibrateOnKeypressEnabled(isChecked));
        binding.switchShowPhotos.setOnCheckedChangeListener(
                (buttonView, isChecked) -> repository.setShowContactPhotosEnabled(isChecked));
        binding.switchShowEmails.setOnCheckedChangeListener(
                (buttonView, isChecked) -> repository.setShowEmailsInListEnabled(isChecked));
        binding.switchSortLastName.setOnCheckedChangeListener(
                (buttonView, isChecked) -> repository.setSortByLastNameEnabled(isChecked));

        binding.switchDirectCalling.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressDirectCallListener) return;
            repository.setDirectCallingEnabled(isChecked);
            if (isChecked && !repository.hasCallPhonePermission()) {
                openPermissionScreen(PermissionType.CALL_PHONE);
            }
        });
    }

    private void setupRows() {
        binding.rowBlockedList.setOnClickListener(v -> {
            Intent intent = new Intent(this, BlockedContactsActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
        });

        binding.rowPermReadContacts.setOnClickListener(
                v -> openPermissionScreen(PermissionType.READ_CONTACTS));
        binding.rowPermWriteContacts.setOnClickListener(
                v -> openPermissionScreen(PermissionType.WRITE_CONTACTS));
        binding.rowPermCallLog.setOnClickListener(
                v -> openPermissionScreen(PermissionType.READ_CALL_LOG));
        binding.rowPermCallPhone.setOnClickListener(
                v -> openPermissionScreen(PermissionType.CALL_PHONE));

        binding.rowDefaultDialer.setOnClickListener(v -> promptDefaultDialer());

        binding.rowPrivacyInfo.setOnClickListener(v ->
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.dialog_privacy_title)
                        .setMessage(R.string.dialog_privacy_message)
                        .setPositiveButton(R.string.action_close, null)
                        .show());

        binding.rowClearFlags.setOnClickListener(v ->
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.dialog_clear_flags_title)
                        .setMessage(R.string.dialog_clear_flags_message)
                        .setPositiveButton(R.string.action_clear, (dialog, which) -> {
                            repository.clearAllCallerFlags();
                            refreshBlockedCount();
                            Toast.makeText(this, R.string.msg_flags_cleared, Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton(R.string.action_cancel, null)
                        .show());

        binding.rowAboutApp.setOnClickListener(v ->
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.dialog_about_title)
                        .setMessage(R.string.dialog_about_message)
                        .setPositiveButton(R.string.action_close, null)
                        .show());
    }

    private void openPermissionScreen(@NonNull PermissionType type) {
        Intent intent = new Intent(this, PermissionsActivity.class);
        intent.putExtra(PermissionsActivity.EXTRA_PERMISSION_TYPE, type.name());
        permissionScreenLauncher.launch(intent);
    }

    private void promptDefaultDialer() {
        if (PermissionManager.isDefaultDialer(this)) {
            Toast.makeText(this, R.string.msg_already_default_dialer, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = PermissionManager.createDefaultDialerIntent(this);
        if (intent != null) {
            defaultDialerLauncher.launch(intent);
        } else {
            Toast.makeText(this, R.string.msg_default_dialer_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshStatuses() {
        suppressDirectCallListener = true;
        binding.switchDirectCalling.setChecked(
                repository.isDirectCallingEnabled() && repository.hasCallPhonePermission());
        suppressDirectCallListener = false;

        bindStatusLabel(binding.tvPermReadContactsStatus, PermissionType.READ_CONTACTS);
        bindStatusLabel(binding.tvPermWriteContactsStatus, PermissionType.WRITE_CONTACTS);
        if (repository.isEligibleForCallLogAccess()) {
            bindStatusLabel(binding.tvPermCallLogStatus, PermissionType.READ_CALL_LOG);
        } else {
            binding.tvPermCallLogStatus.setText(R.string.perm_call_log_ineligible);
            binding.tvPermCallLogStatus.setTextColor(
                    ContextCompat.getColor(this, R.color.warning_amber));
        }
        bindStatusLabel(binding.tvPermCallPhoneStatus, PermissionType.CALL_PHONE);
        refreshBlockedCount();
    }

    private void refreshBlockedCount() {
        int count = repository.getBlockedCount();
        if (count == 0) {
            binding.tvBlockedListCount.setText(R.string.setting_blocked_list_empty);
        } else {
            binding.tvBlockedListCount.setText(getResources().getQuantityString(
                    R.plurals.setting_blocked_list_count, count, count));
        }
    }

    private void bindStatusLabel(@NonNull TextView label, @NonNull PermissionType type) {
        PermissionState state = PermissionManager.getPermissionState(this, type);
        switch (state) {
            case GRANTED:
                label.setText(R.string.perm_status_granted);
                label.setTextColor(ContextCompat.getColor(this, R.color.call_green));
                break;
            case DENIED_CAN_RETRY:
                label.setText(R.string.perm_status_denied);
                label.setTextColor(ContextCompat.getColor(this, R.color.warning_amber));
                break;
            case PERMANENTLY_DENIED:
                label.setText(R.string.perm_status_permanently_denied);
                label.setTextColor(ContextCompat.getColor(this, R.color.spam_red));
                break;
            case NOT_REQUESTED:
            default:
                label.setText(R.string.perm_status_required);
                label.setTextColor(ContextCompat.getColor(this, R.color.brand_primary));
                break;
        }
    }

    private void setupBottomNavigation() {
        NavigationHelper.setupBottomNavigation(this, binding.bottomNav, R.id.nav_settings);
    }
}
