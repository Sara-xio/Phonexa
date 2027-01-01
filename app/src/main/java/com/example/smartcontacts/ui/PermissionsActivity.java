package com.example.smartcontacts.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.example.smartcontacts.R;
import com.example.smartcontacts.databinding.ActivityPermissionsBinding;
import com.example.smartcontacts.repository.ContactRepository;
import com.example.smartcontacts.util.PermissionManager;
import com.example.smartcontacts.util.PermissionManager.PermissionState;
import com.example.smartcontacts.util.PermissionManager.PermissionType;

/**
 * Dedicated Material 3 permission screen for requesting a single feature-specific
 * runtime permission just-in-time and handling granted, denied, and permanently
 * denied states.
 */
public class PermissionsActivity extends AppCompatActivity {

    public static final String EXTRA_PERMISSION_TYPE = "extra_permission_type";
    public static final int RESULT_FALLBACK_DIAL = 101;

    private ActivityPermissionsBinding binding;
    private ContactRepository repository;
    private PermissionType permissionType;
    private PermissionState currentState = PermissionState.NOT_REQUESTED;

    private final ActivityResultLauncher<String> singlePermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    isGranted -> {
                        if (!isGranted) {
                            PermissionManager.markPermissionRequested(this, permissionType);
                        }
                        refreshPermissionUi();
                        if (isGranted) {
                            if (permissionType == PermissionType.CALL_PHONE) {
                                repository.setDirectCallingEnabled(true);
                            }
                            setResult(RESULT_OK);
                            finish();
                        }
                    }
            );

    private final ActivityResultLauncher<Intent> defaultDialerLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> refreshPermissionUi()
            );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityPermissionsBinding.inflate(getLayoutInflater());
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
        permissionType = PermissionType.fromName(
                getIntent().getStringExtra(EXTRA_PERMISSION_TYPE));

        binding.toolbar.setNavigationOnClickListener(
                v -> getOnBackPressedDispatcher().onBackPressed());
        setupButtons();
        bindPermissionMetadata();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshPermissionUi();
    }

    private void bindPermissionMetadata() {
        switch (permissionType) {
            case WRITE_CONTACTS:
                binding.ivPermissionIcon.setImageResource(R.drawable.ic_edit);
                binding.tvPermissionTitle.setText(R.string.perm_write_contacts_title);
                binding.tvPermissionDescription.setText(R.string.perm_write_contacts_desc);
                binding.btnSecondaryAction.setText(R.string.action_not_now);
                break;
            case READ_CALL_LOG:
                binding.ivPermissionIcon.setImageResource(R.drawable.ic_nav_recents);
                binding.tvPermissionTitle.setText(R.string.perm_call_log_title);
                binding.tvPermissionDescription.setText(R.string.perm_call_log_desc);
                binding.btnSecondaryAction.setText(R.string.action_not_now);
                break;
            case CALL_PHONE:
                binding.ivPermissionIcon.setImageResource(R.drawable.ic_call);
                binding.tvPermissionTitle.setText(R.string.perm_call_phone_title);
                binding.tvPermissionDescription.setText(R.string.perm_call_phone_desc);
                binding.btnSecondaryAction.setText(R.string.action_use_system_dialer);
                break;
            case READ_CONTACTS:
            default:
                binding.ivPermissionIcon.setImageResource(R.drawable.ic_nav_contacts);
                binding.tvPermissionTitle.setText(R.string.perm_read_contacts_title);
                binding.tvPermissionDescription.setText(R.string.perm_read_contacts_desc);
                binding.btnSecondaryAction.setText(R.string.action_not_now);
                break;
        }
    }

    private void setupButtons() {
        binding.btnAllowAccess.setOnClickListener(v -> handlePrimaryAction());

        binding.btnSecondaryAction.setOnClickListener(v -> {
            if (permissionType == PermissionType.CALL_PHONE) {
                repository.setDirectCallingEnabled(false);
                setResult(RESULT_FALLBACK_DIAL);
            } else {
                setResult(RESULT_CANCELED);
            }
            finish();
        });

        binding.btnSetDefaultDialer.setOnClickListener(v -> {
            Intent dialerIntent = PermissionManager.createDefaultDialerIntent(this);
            if (dialerIntent != null) {
                defaultDialerLauncher.launch(dialerIntent);
            } else {
                Toast.makeText(this, R.string.msg_default_dialer_unavailable, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void handlePrimaryAction() {
        if (currentState == PermissionState.GRANTED) {
            if (permissionType == PermissionType.CALL_PHONE) {
                repository.setDirectCallingEnabled(true);
            }
            setResult(RESULT_OK);
            finish();
            return;
        }

        if (permissionType == PermissionType.READ_CALL_LOG
                && !PermissionManager.isEligibleForCallLogAccess(this)) {
            Toast.makeText(this, R.string.perm_call_log_ineligible, Toast.LENGTH_SHORT).show();
            return;
        }

        if (currentState == PermissionState.PERMANENTLY_DENIED) {
            try {
                startActivity(PermissionManager.createAppSettingsIntent(this));
            } catch (ActivityNotFoundException ignored) {
                Toast.makeText(this, R.string.msg_no_phone_app, Toast.LENGTH_SHORT).show();
            }
            return;
        }

        singlePermissionLauncher.launch(permissionType.getManifestPermission());
    }

    private void refreshPermissionUi() {
        currentState = PermissionManager.getPermissionState(this, permissionType);

        switch (currentState) {
            case GRANTED:
                binding.tvPermissionStatus.setText(R.string.perm_status_granted);
                binding.tvPermissionStatus.setTextColor(
                        ContextCompat.getColor(this, R.color.call_green));
                binding.tvPermissionStatus.setBackgroundTintList(ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.call_green_container)));
                binding.btnAllowAccess.setText(R.string.action_continue);
                binding.cardStateNotice.setVisibility(View.VISIBLE);
                binding.tvStateNotice.setText(R.string.perm_rationale_granted);
                binding.btnSetDefaultDialer.setVisibility(View.GONE);
                break;

            case DENIED_CAN_RETRY:
                binding.tvPermissionStatus.setText(R.string.perm_status_denied);
                binding.tvPermissionStatus.setTextColor(
                        ContextCompat.getColor(this, R.color.warning_amber));
                binding.tvPermissionStatus.setBackgroundTintList(ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.warning_amber_container)));
                binding.btnAllowAccess.setText(R.string.action_allow_access);
                binding.cardStateNotice.setVisibility(View.VISIBLE);
                binding.tvStateNotice.setText(R.string.perm_rationale_denied);
                updateCallLogEligibilityNotice();
                break;

            case PERMANENTLY_DENIED:
                binding.tvPermissionStatus.setText(R.string.perm_status_permanently_denied);
                binding.tvPermissionStatus.setTextColor(
                        ContextCompat.getColor(this, R.color.spam_red));
                binding.tvPermissionStatus.setBackgroundTintList(ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.spam_red_container)));
                binding.btnAllowAccess.setText(R.string.action_open_settings);
                binding.cardStateNotice.setVisibility(View.VISIBLE);
                binding.tvStateNotice.setText(R.string.perm_rationale_permanently_denied);
                binding.btnSetDefaultDialer.setVisibility(View.GONE);
                break;

            case NOT_REQUESTED:
            default:
                binding.tvPermissionStatus.setText(R.string.perm_status_required);
                binding.tvPermissionStatus.setTextColor(
                        ContextCompat.getColor(this, R.color.brand_primary));
                binding.tvPermissionStatus.setBackgroundTintList(ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.brand_primary_container)));
                binding.btnAllowAccess.setText(R.string.action_allow_access);
                updateCallLogEligibilityNotice();
                break;
        }
    }

    private void updateCallLogEligibilityNotice() {
        if (permissionType != PermissionType.READ_CALL_LOG) {
            if (currentState == PermissionState.NOT_REQUESTED) {
                binding.cardStateNotice.setVisibility(View.GONE);
            }
            binding.btnSetDefaultDialer.setVisibility(View.GONE);
            return;
        }

        binding.cardStateNotice.setVisibility(View.VISIBLE);
        if (!PermissionManager.isEligibleForCallLogAccess(this)) {
            binding.tvStateNotice.setText(R.string.perm_call_log_ineligible);
            binding.btnSetDefaultDialer.setVisibility(View.VISIBLE);
            binding.btnAllowAccess.setEnabled(false);
            return;
        }

        binding.btnAllowAccess.setEnabled(true);
        if (PermissionManager.isDefaultDialer(this)) {
            if (currentState == PermissionState.NOT_REQUESTED) {
                binding.tvStateNotice.setText(R.string.perm_call_log_eligible_active);
            }
            binding.btnSetDefaultDialer.setVisibility(View.GONE);
        } else {
            if (currentState == PermissionState.NOT_REQUESTED) {
                binding.tvStateNotice.setText(R.string.perm_call_log_default_dialer_hint);
            }
            binding.btnSetDefaultDialer.setVisibility(View.VISIBLE);
        }
    }
}
