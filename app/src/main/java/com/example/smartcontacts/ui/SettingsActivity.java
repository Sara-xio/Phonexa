package com.example.smartcontacts.ui;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.smartcontacts.R;
import com.example.smartcontacts.databinding.ActivitySettingsBinding;
import com.example.smartcontacts.repository.ContactRepository;
import com.example.smartcontacts.util.PermissionManager;
import com.example.smartcontacts.util.PermissionManager.PermissionState;
import com.example.smartcontacts.util.PermissionManager.PermissionType;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Manages Smart Contacts preferences, individual runtime permissions,
 * default dialer role, and local caller-protection flags.
 */
public class SettingsActivity extends AppCompatActivity {

    private ActivitySettingsBinding binding;
    private ContactRepository repository;
    private boolean suppressDirectCallListener = false;

    private final ActivityResultLauncher<Intent> permissionScreenLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> refreshPermissionStatuses()
            );

    private final ActivityResultLauncher<Intent> defaultDialerLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> refreshPermissionStatuses()
            );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivitySettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.main, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        repository = new ContactRepository(this);
        setupToolbar();
        setupSwitches();
        setupRows();
        setupBottomNavigation();
    }

    @Override
    protected void onResume() {
        super.onResume();
        binding.bottomNav.setSelectedItemId(R.id.nav_settings);
        refreshPermissionStatuses();
    }

    private void setupToolbar() {
        binding.toolbar.setNavigationOnClickListener(v -> finish());
    }

    private void setupSwitches() {
        binding.switchSpamWarnings.setChecked(repository.isSpamWarningsEnabled());
        binding.switchAutoGuardBlocked.setChecked(repository.isAutoGuardBlockedEnabled());
        binding.switchDialpadTones.setChecked(repository.isDialpadTonesEnabled());
        binding.switchVibrateKeypress.setChecked(repository.isVibrateOnKeypressEnabled());

        binding.switchSpamWarnings.setOnCheckedChangeListener(
                (buttonView, isChecked) -> repository.setSpamWarningsEnabled(isChecked));
        binding.switchAutoGuardBlocked.setOnCheckedChangeListener(
                (buttonView, isChecked) -> repository.setAutoGuardBlockedEnabled(isChecked));
        binding.switchDialpadTones.setOnCheckedChangeListener(
                (buttonView, isChecked) -> repository.setDialpadTonesEnabled(isChecked));
        binding.switchVibrateKeypress.setOnCheckedChangeListener(
                (buttonView, isChecked) -> repository.setVibrateOnKeypressEnabled(isChecked));

        binding.switchDirectCalling.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressDirectCallListener) return;
            repository.setDirectCallingEnabled(isChecked);
            if (isChecked && !repository.hasCallPhonePermission()) {
                openPermissionScreen(PermissionType.CALL_PHONE);
            }
        });
    }

    private void setupRows() {
        binding.rowPermReadContacts.setOnClickListener(
                v -> openPermissionScreen(PermissionType.READ_CONTACTS));
        binding.rowPermWriteContacts.setOnClickListener(
                v -> openPermissionScreen(PermissionType.WRITE_CONTACTS));
        binding.rowPermCallLog.setOnClickListener(
                v -> openPermissionScreen(PermissionType.READ_CALL_LOG));
        binding.rowPermCallPhone.setOnClickListener(
                v -> openPermissionScreen(PermissionType.CALL_PHONE));

        binding.rowDefaultDialer.setOnClickListener(v -> promptDefaultDialer());

        binding.rowClearFlags.setOnClickListener(v ->
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.dialog_clear_flags_title)
                        .setMessage(R.string.dialog_clear_flags_message)
                        .setPositiveButton(R.string.action_clear, (dialog, which) -> {
                            repository.clearAllCallerFlags();
                            Toast.makeText(this, R.string.msg_flags_cleared, Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton(R.string.action_cancel, null)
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

    private void refreshPermissionStatuses() {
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
        binding.bottomNav.setSelectedItemId(R.id.nav_settings);
        binding.bottomNav.setOnItemSelectedListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.nav_settings) {
                return true;
            } else if (itemId == R.id.nav_recents) {
                Intent intent = new Intent(this, MainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(intent);
                return true;
            } else if (itemId == R.id.nav_contacts) {
                Intent intent = new Intent(this, ContactsActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(intent);
                return true;
            } else if (itemId == R.id.nav_dialer) {
                Intent intent = new Intent(this, DialerActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(intent);
                return true;
            }
            return false;
        });
    }
}
