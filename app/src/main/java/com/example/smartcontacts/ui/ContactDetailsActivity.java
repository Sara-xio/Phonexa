package com.example.smartcontacts.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.text.TextUtils;
import android.util.Patterns;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.smartcontacts.R;
import com.example.smartcontacts.adapter.CallHistoryAdapter;
import com.example.smartcontacts.databinding.ActivityContactDetailsBinding;
import com.example.smartcontacts.model.CallHistoryModel;
import com.example.smartcontacts.repository.ContactRepository;
import com.example.smartcontacts.util.ContactPhotoLoader;
import com.example.smartcontacts.util.PermissionManager;
import com.example.smartcontacts.util.PermissionManager.PermissionState;
import com.example.smartcontacts.util.PermissionManager.PermissionType;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Individual contact profile screen displaying contact photo/initials, name,
 * phone number, email, Call and Message actions, in-app Edit Name/Number/Email
 * saving directly to the selected contact ID without creating duplicates,
 * caller-protection switches, and call history where permitted.
 */
public class ContactDetailsActivity extends AppCompatActivity
        implements CallHistoryAdapter.OnCallHistoryInteractionListener {

    public static final String EXTRA_CONTACT_ID = "extra_contact_id";
    public static final String EXTRA_LOOKUP_KEY = "extra_lookup_key";
    public static final String EXTRA_CONTACT_NAME = "extra_contact_name";
    public static final String EXTRA_PHONE_NUMBER = "extra_phone_number";
    public static final String EXTRA_CONTACT_EMAIL = "extra_contact_email";
    public static final String EXTRA_PHOTO_URI = "extra_photo_uri";

    private enum PendingWriteAction {
        NONE,
        EDIT,
        DELETE,
        SAVE_PHOTO
    }

    private enum PendingPhotoAction {
        NONE,
        SET,
        REMOVE
    }

    private ActivityContactDetailsBinding binding;
    private ContactRepository repository;
    private CallHistoryAdapter historyAdapter;

    private long contactId = -1L;
    private String lookupKey = "";
    private String contactName = "";
    private String phoneNumber = "";
    private String contactEmail = "";
    private String photoUri = "";
    private boolean suppressSwitchListeners = false;
    private boolean isEditing = false;
    private PendingWriteAction pendingWriteAction = PendingWriteAction.NONE;
    private PendingPhotoAction pendingPhotoAction = PendingPhotoAction.NONE;
    private Uri pendingPhotoUri;
    private String pendingCallNumber;
    private OnBackPressedCallback editModeBackCallback;

    private final ActivityResultLauncher<PickVisualMediaRequest> photoPickerLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.PickVisualMedia(),
                    uri -> {
                        if (uri == null) {
                            Toast.makeText(this, R.string.msg_photo_pick_cancelled,
                                    Toast.LENGTH_SHORT).show();
                            return;
                        }
                        showPhotoPreview(uri);
                    }
            );

    private final ActivityResultLauncher<Intent> writeContactsPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        PendingWriteAction action = pendingWriteAction;
                        pendingWriteAction = PendingWriteAction.NONE;
                        if (result.getResultCode() == RESULT_OK
                                && repository.hasWriteContactsPermission()) {
                            if (action == PendingWriteAction.EDIT) {
                                openEditMode();
                            } else if (action == PendingWriteAction.DELETE) {
                                confirmAndDeleteContact();
                            } else if (action == PendingWriteAction.SAVE_PHOTO) {
                                commitPendingPhotoChange();
                            }
                        }
                    }
            );

    private final ActivityResultLauncher<Intent> callLogPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> loadCallHistorySection()
            );

    private final ActivityResultLauncher<Intent> callPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (pendingCallNumber != null) {
                            String number = pendingCallNumber;
                            pendingCallNumber = null;
                            repository.placeCall(this, number);
                        }
                    }
            );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityContactDetailsBinding.inflate(getLayoutInflater());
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
        readExtras();
        setupToolbar();
        setupBackNavigation();
        setupRecyclerView();
        setupButtons();
        setupEditForm();
        setupProtectionSwitches();
        bindHeader();
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        closeEditMode();
        clearPhotoPreviewState();
        readExtras();
        bindHeader();
        refreshCallerDetails();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!isEditing && pendingPhotoAction == PendingPhotoAction.NONE) {
            refreshCallerDetails();
        } else {
            loadCallHistorySection();
        }
    }

    private void readExtras() {
        Intent intent = getIntent();
        contactId = intent.getLongExtra(EXTRA_CONTACT_ID, -1L);
        String extraLookup = intent.getStringExtra(EXTRA_LOOKUP_KEY);
        String extraName = intent.getStringExtra(EXTRA_CONTACT_NAME);
        String extraPhone = intent.getStringExtra(EXTRA_PHONE_NUMBER);
        String extraEmail = intent.getStringExtra(EXTRA_CONTACT_EMAIL);
        String extraPhoto = intent.getStringExtra(EXTRA_PHOTO_URI);

        lookupKey = extraLookup != null ? extraLookup : "";
        contactName = extraName != null ? extraName : "";
        phoneNumber = extraPhone != null ? extraPhone : "";
        contactEmail = extraEmail != null ? extraEmail : "";
        photoUri = extraPhoto != null ? extraPhoto : "";
    }

    private void setupToolbar() {
        binding.toolbar.setNavigationOnClickListener(
                v -> getOnBackPressedDispatcher().onBackPressed());
    }

    private void setupBackNavigation() {
        editModeBackCallback = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                closeEditMode();
            }
        };
        getOnBackPressedDispatcher().addCallback(this, editModeBackCallback);
    }

    private void setupRecyclerView() {
        historyAdapter = new CallHistoryAdapter(this);
        binding.rvContactCallHistory.setLayoutManager(new LinearLayoutManager(this));
        binding.rvContactCallHistory.setAdapter(historyAdapter);
    }

    private void setupButtons() {
        View.OnClickListener openPhotoPicker = v -> launchPhotoPicker();
        binding.avatarContainer.setOnClickListener(openPhotoPicker);
        binding.btnChangePhoto.setOnClickListener(openPhotoPicker);
        binding.btnRemovePhoto.setOnClickListener(v -> previewRemovePhoto());
        binding.btnCancelPhoto.setOnClickListener(v -> cancelPhotoPreview());
        binding.btnSavePhoto.setOnClickListener(v -> savePendingPhotoChange());

        binding.btnActionCall.setOnClickListener(v -> dispatchCall(phoneNumber));

        binding.tvDetailEmail.setOnClickListener(v -> {
            if (!TextUtils.isEmpty(contactEmail)) {
                Intent emailIntent = new Intent(Intent.ACTION_SENDTO,
                        Uri.parse("mailto:" + Uri.encode(contactEmail)));
                try {
                    startActivity(emailIntent);
                } catch (ActivityNotFoundException ignored) {
                    // No email handler installed
                }
            }
        });

        binding.btnActionMessage.setOnClickListener(v -> {
            if (TextUtils.isEmpty(phoneNumber)) {
                Toast.makeText(this, R.string.msg_enter_valid_number, Toast.LENGTH_SHORT).show();
                return;
            }
            Intent smsIntent = new Intent(Intent.ACTION_SENDTO,
                    Uri.parse("smsto:" + Uri.encode(phoneNumber)));
            try {
                startActivity(smsIntent);
            } catch (ActivityNotFoundException ignored) {
                Toast.makeText(this, R.string.msg_no_phone_app, Toast.LENGTH_SHORT).show();
            }
        });

        binding.btnActionEditOrSave.setOnClickListener(v -> {
            if (contactId > 0) {
                if (repository.hasWriteContactsPermission()) {
                    if (isEditing) {
                        closeEditMode();
                    } else {
                        openEditMode();
                    }
                } else {
                    pendingWriteAction = PendingWriteAction.EDIT;
                    requestWriteContactsPermission();
                }
            } else {
                launchCreateNewContact();
            }
        });

        binding.btnActionDelete.setOnClickListener(v -> {
            if (repository.hasWriteContactsPermission()) {
                confirmAndDeleteContact();
            } else {
                pendingWriteAction = PendingWriteAction.DELETE;
                requestWriteContactsPermission();
            }
        });

        binding.btnActionShare.setOnClickListener(v -> {
            StringBuilder shareBuilder = new StringBuilder();
            if (!TextUtils.isEmpty(contactName)) {
                shareBuilder.append(contactName);
            }
            if (!TextUtils.isEmpty(phoneNumber)) {
                if (shareBuilder.length() > 0) shareBuilder.append(" - ");
                shareBuilder.append(phoneNumber);
            }
            if (!TextUtils.isEmpty(contactEmail)) {
                if (shareBuilder.length() > 0) shareBuilder.append("\n");
                shareBuilder.append(contactEmail);
            }
            if (shareBuilder.length() == 0) {
                Toast.makeText(this, R.string.msg_nothing_to_share, Toast.LENGTH_SHORT).show();
                return;
            }
            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("text/plain");
            shareIntent.putExtra(Intent.EXTRA_TEXT, shareBuilder.toString());
            try {
                startActivity(Intent.createChooser(shareIntent, getString(R.string.action_share)));
            } catch (ActivityNotFoundException ignored) {
                Toast.makeText(this, R.string.msg_nothing_to_share, Toast.LENGTH_SHORT).show();
            }
        });

        binding.btnManageBlockedList.setOnClickListener(v -> {
            Intent intent = new Intent(this, BlockedContactsActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
        });

        binding.btnAllowHistoryAccess.setOnClickListener(v -> {
            Intent intent = new Intent(this, PermissionsActivity.class);
            intent.putExtra(PermissionsActivity.EXTRA_PERMISSION_TYPE,
                    PermissionType.READ_CALL_LOG.name());
            callLogPermissionLauncher.launch(intent);
        });
    }

    private void setupEditForm() {
        binding.btnCancelEdit.setOnClickListener(v -> closeEditMode());
        binding.btnSaveChanges.setOnClickListener(v -> saveEditedContact());
    }

    private void openEditMode() {
        if (contactId <= 0) {
            Toast.makeText(this, R.string.msg_contact_id_missing, Toast.LENGTH_SHORT).show();
            return;
        }
        isEditing = true;
        editModeBackCallback.setEnabled(true);
        binding.tilEditName.setError(null);
        binding.tilEditPhone.setError(null);
        binding.tilEditEmail.setError(null);

        binding.etEditName.setText(contactName);
        binding.etEditPhone.setText(phoneNumber);
        binding.etEditEmail.setText(contactEmail);
        binding.cardEditContact.setVisibility(View.VISIBLE);
        binding.etEditName.requestFocus();

        binding.scrollView.post(() ->
                binding.scrollView.smoothScrollTo(0, binding.cardEditContact.getTop()));
    }

    private void closeEditMode() {
        isEditing = false;
        if (editModeBackCallback != null) {
            editModeBackCallback.setEnabled(false);
        }
        binding.cardEditContact.setVisibility(View.GONE);
        hideKeyboard(binding.cardEditContact);
    }

    private void saveEditedContact() {
        binding.tilEditName.setError(null);
        binding.tilEditPhone.setError(null);
        binding.tilEditEmail.setError(null);

        String newName = binding.etEditName.getText() != null
                ? binding.etEditName.getText().toString().trim()
                : "";
        String newPhone = binding.etEditPhone.getText() != null
                ? binding.etEditPhone.getText().toString().trim()
                : "";
        String newEmail = binding.etEditEmail.getText() != null
                ? binding.etEditEmail.getText().toString().trim()
                : "";

        if (TextUtils.isEmpty(newName) && TextUtils.isEmpty(newPhone)) {
            binding.tilEditName.setError(getString(R.string.error_name_or_phone_required));
            return;
        }
        if (!TextUtils.isEmpty(newEmail) && !Patterns.EMAIL_ADDRESS.matcher(newEmail).matches()) {
            binding.tilEditEmail.setError(getString(R.string.error_invalid_email));
            return;
        }

        binding.btnSaveChanges.setEnabled(false);
        final String origPhone = phoneNumber;
        final String origEmail = contactEmail;

        repository.updateDeviceContact(
                contactId,
                origPhone,
                origEmail,
                newName,
                newPhone,
                newEmail,
                updated -> {
                    binding.btnSaveChanges.setEnabled(true);
                    if (updated) {
                        contactName = newName;
                        phoneNumber = newPhone;
                        contactEmail = newEmail;
                        closeEditMode();
                        bindHeader();
                        loadCallHistorySection();
                        Toast.makeText(this, R.string.msg_contact_updated,
                                Toast.LENGTH_SHORT).show();
                        // Re-sync directly from device provider using the same contact ID
                        refreshCallerDetails();
                    } else {
                        Toast.makeText(this, R.string.msg_contact_update_failed,
                                Toast.LENGTH_SHORT).show();
                    }
                }
        );
    }

    private void hideKeyboard(@NonNull View view) {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    private void requestWriteContactsPermission() {
        Intent intent = new Intent(this, PermissionsActivity.class);
        intent.putExtra(PermissionsActivity.EXTRA_PERMISSION_TYPE,
                PermissionType.WRITE_CONTACTS.name());
        writeContactsPermissionLauncher.launch(intent);
    }

    private void launchCreateNewContact() {
        Intent insertIntent = new Intent(ContactsContract.Intents.Insert.ACTION);
        insertIntent.setType(ContactsContract.RawContacts.CONTENT_TYPE);
        if (!TextUtils.isEmpty(phoneNumber)) {
            insertIntent.putExtra(ContactsContract.Intents.Insert.PHONE, phoneNumber);
        }
        if (!TextUtils.isEmpty(contactName)) {
            insertIntent.putExtra(ContactsContract.Intents.Insert.NAME, contactName);
        }
        if (!TextUtils.isEmpty(contactEmail)) {
            insertIntent.putExtra(ContactsContract.Intents.Insert.EMAIL, contactEmail);
        }
        try {
            startActivity(insertIntent);
        } catch (ActivityNotFoundException ignored) {
            Toast.makeText(this, R.string.msg_no_phone_app, Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmAndDeleteContact() {
        if (contactId <= 0 || TextUtils.isEmpty(lookupKey)) {
            return;
        }
        String label = !TextUtils.isEmpty(contactName) ? contactName : phoneNumber;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_delete_contact_title)
                .setMessage(getString(R.string.dialog_delete_contact_message, label))
                .setPositiveButton(R.string.action_delete, (dialog, which) ->
                        repository.deleteContact(contactId, lookupKey, deleted -> {
                            if (deleted) {
                                Toast.makeText(this, R.string.msg_contact_deleted,
                                        Toast.LENGTH_SHORT).show();
                                finish();
                            } else {
                                Toast.makeText(this, R.string.msg_contact_delete_failed,
                                        Toast.LENGTH_SHORT).show();
                            }
                        }))
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void dispatchCall(String number) {
        if (TextUtils.isEmpty(number)) {
            Toast.makeText(this, R.string.msg_enter_valid_number, Toast.LENGTH_SHORT).show();
            return;
        }
        if (repository.isDirectCallingEnabled()
                && PermissionManager.getPermissionState(this, PermissionType.CALL_PHONE)
                == PermissionState.NOT_REQUESTED) {
            pendingCallNumber = number;
            Intent intent = new Intent(this, PermissionsActivity.class);
            intent.putExtra(PermissionsActivity.EXTRA_PERMISSION_TYPE,
                    PermissionType.CALL_PHONE.name());
            callPermissionLauncher.launch(intent);
            return;
        }
        repository.placeCall(this, number);
    }

    private void setupProtectionSwitches() {
        binding.switchFavorite.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressSwitchListeners) return;
            repository.setFavoriteNumber(phoneNumber, isChecked);
            updateStatusBadge();
        });

        binding.switchSpam.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressSwitchListeners) return;
            if (TextUtils.isEmpty(phoneNumber)) {
                Toast.makeText(this, R.string.msg_enter_valid_number, Toast.LENGTH_SHORT).show();
                suppressSwitchListeners = true;
                binding.switchSpam.setChecked(false);
                suppressSwitchListeners = false;
                return;
            }
            if (isChecked) {
                showReportReasonDialog();
            } else {
                repository.clearReport(phoneNumber);
                Toast.makeText(this, R.string.msg_report_cleared, Toast.LENGTH_SHORT).show();
                updateStatusBadge();
            }
        });

        binding.switchBlock.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressSwitchListeners) return;
            if (TextUtils.isEmpty(phoneNumber)) {
                Toast.makeText(this, R.string.msg_enter_valid_number, Toast.LENGTH_SHORT).show();
                suppressSwitchListeners = true;
                binding.switchBlock.setChecked(false);
                suppressSwitchListeners = false;
                return;
            }
            if (isChecked) {
                repository.blockNumber(phoneNumber, contactName);
                Toast.makeText(this, R.string.msg_number_blocked, Toast.LENGTH_SHORT).show();
            } else {
                repository.unblockNumber(phoneNumber);
                Toast.makeText(this, R.string.msg_number_unblocked, Toast.LENGTH_SHORT).show();
            }
            updateStatusBadge();
        });
    }

    private void showReportReasonDialog() {
        String[] reasons = getResources().getStringArray(R.array.report_reasons);
        final int[] selectedIndex = {0};

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_report_title)
                .setSingleChoiceItems(reasons, 0, (dialog, which) -> selectedIndex[0] = which)
                .setPositiveButton(R.string.dialog_report_confirm, (dialog, which) -> {
                    String reason = reasons[selectedIndex[0]];
                    repository.reportNumber(phoneNumber, reason);
                    Toast.makeText(this, getString(R.string.msg_contact_reported, reason),
                            Toast.LENGTH_SHORT).show();
                    updateStatusBadge();
                })
                .setNegativeButton(R.string.action_cancel, (dialog, which) -> revertSpamSwitch())
                .setOnCancelListener(dialog -> revertSpamSwitch())
                .show();
    }

    private void revertSpamSwitch() {
        suppressSwitchListeners = true;
        binding.switchSpam.setChecked(repository.isSpamNumber(phoneNumber));
        suppressSwitchListeners = false;
    }

    private void refreshCallerDetails() {
        if (contactId > 0) {
            // Prefer exact lookup by the selected contact ID to avoid mixing contacts
            repository.findContactById(contactId, contact -> {
                if (contact != null) {
                    contactId = contact.getId();
                    lookupKey = contact.getLookupKey();
                    contactName = contact.getName();
                    if (!TextUtils.isEmpty(contact.getPhoneNumber()) || TextUtils.isEmpty(phoneNumber)) {
                        phoneNumber = contact.getPhoneNumber();
                    }
                    contactEmail = contact.getEmail();
                    photoUri = contact.getPhotoUri() != null ? contact.getPhotoUri() : "";
                }
                bindHeader();
                loadCallHistorySection();
            });
        } else if (!TextUtils.isEmpty(phoneNumber)) {
            repository.findContactByNumber(phoneNumber, contact -> {
                if (contact != null) {
                    contactId = contact.getId();
                    lookupKey = contact.getLookupKey();
                    contactName = contact.getName();
                    contactEmail = contact.getEmail();
                    photoUri = contact.getPhotoUri() != null ? contact.getPhotoUri() : "";
                }
                bindHeader();
                loadCallHistorySection();
            });
        } else {
            bindHeader();
            loadCallHistorySection();
        }
    }

    private void loadCallHistorySection() {
        if (TextUtils.isEmpty(phoneNumber)) {
            binding.cardCallHistoryPermission.setVisibility(View.GONE);
            historyAdapter.submitList(java.util.Collections.emptyList());
            binding.tvEmptyContactHistory.setVisibility(View.VISIBLE);
            return;
        }
        if (!repository.isEligibleForCallLogAccess() || !repository.hasCallLogPermission()) {
            binding.cardCallHistoryPermission.setVisibility(View.VISIBLE);
            binding.btnAllowHistoryAccess.setEnabled(repository.isEligibleForCallLogAccess());
            historyAdapter.submitList(java.util.Collections.emptyList());
            binding.tvEmptyContactHistory.setVisibility(View.GONE);
            return;
        }
        binding.cardCallHistoryPermission.setVisibility(View.GONE);
        repository.loadCallHistoryForNumber(phoneNumber, history -> {
            historyAdapter.submitList(history);
            binding.tvEmptyContactHistory.setVisibility(
                    history.isEmpty() ? View.VISIBLE : View.GONE
            );
        });
    }

    private void launchPhotoPicker() {
        if (contactId <= 0) {
            Toast.makeText(this, R.string.msg_contact_id_missing, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            photoPickerLauncher.launch(new PickVisualMediaRequest.Builder()
                    .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                    .build());
        } catch (ActivityNotFoundException ignored) {
            Toast.makeText(this, R.string.msg_photo_update_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void showPhotoPreview(@NonNull Uri selectedUri) {
        pendingPhotoAction = PendingPhotoAction.SET;
        pendingPhotoUri = selectedUri;
        binding.tvPhotoPreviewHint.setText(R.string.photo_preview_set_hint);
        binding.layoutPhotoPreviewActions.setVisibility(View.VISIBLE);
        binding.btnRemovePhoto.setVisibility(View.VISIBLE);
        ContactPhotoLoader.evict(selectedUri.toString());
        ContactPhotoLoader.load(this, selectedUri.toString(),
                binding.ivDetailPhoto, binding.tvAvatarInitials);
    }

    private void previewRemovePhoto() {
        if (contactId <= 0) {
            Toast.makeText(this, R.string.msg_contact_id_missing, Toast.LENGTH_SHORT).show();
            return;
        }
        if (pendingPhotoAction == PendingPhotoAction.SET) {
            // Undo unsaved preview without deleting any device photo if none existed
            if (TextUtils.isEmpty(photoUri)) {
                cancelPhotoPreview();
                return;
            }
        }
        pendingPhotoAction = PendingPhotoAction.REMOVE;
        pendingPhotoUri = null;
        binding.tvPhotoPreviewHint.setText(R.string.photo_preview_remove_hint);
        binding.layoutPhotoPreviewActions.setVisibility(View.VISIBLE);
        binding.ivDetailPhoto.setTag(null);
        binding.ivDetailPhoto.setImageDrawable(null);
        binding.ivDetailPhoto.setVisibility(View.GONE);
        binding.tvAvatarInitials.setVisibility(View.VISIBLE);
    }

    private void cancelPhotoPreview() {
        clearPhotoPreviewState();
        bindHeader();
    }

    private void clearPhotoPreviewState() {
        pendingPhotoAction = PendingPhotoAction.NONE;
        pendingPhotoUri = null;
        binding.layoutPhotoPreviewActions.setVisibility(View.GONE);
        binding.btnSavePhoto.setEnabled(true);
    }

    private void savePendingPhotoChange() {
        if (pendingPhotoAction == PendingPhotoAction.NONE) {
            return;
        }
        if (contactId <= 0) {
            Toast.makeText(this, R.string.msg_contact_id_missing, Toast.LENGTH_SHORT).show();
            cancelPhotoPreview();
            return;
        }
        if (!repository.hasWriteContactsPermission()) {
            pendingWriteAction = PendingWriteAction.SAVE_PHOTO;
            requestWriteContactsPermission();
            return;
        }
        commitPendingPhotoChange();
    }

    private void commitPendingPhotoChange() {
        if (pendingPhotoAction == PendingPhotoAction.NONE || contactId <= 0) {
            return;
        }
        binding.btnSavePhoto.setEnabled(false);
        final String oldPhotoUri = photoUri;

        if (pendingPhotoAction == PendingPhotoAction.REMOVE) {
            repository.removeContactPhoto(contactId, success -> {
                binding.btnSavePhoto.setEnabled(true);
                if (success) {
                    ContactPhotoLoader.evict(oldPhotoUri);
                    photoUri = "";
                    clearPhotoPreviewState();
                    Toast.makeText(this, R.string.msg_photo_removed, Toast.LENGTH_SHORT).show();
                    refreshCallerDetails();
                } else {
                    Toast.makeText(this, R.string.msg_photo_update_failed, Toast.LENGTH_SHORT).show();
                    bindHeader();
                }
            });
        } else if (pendingPhotoUri != null) {
            final Uri targetUri = pendingPhotoUri;
            repository.updateContactPhoto(contactId, targetUri, success -> {
                binding.btnSavePhoto.setEnabled(true);
                if (success) {
                    ContactPhotoLoader.evict(oldPhotoUri);
                    ContactPhotoLoader.evict(targetUri.toString());
                    clearPhotoPreviewState();
                    Toast.makeText(this, R.string.msg_photo_updated, Toast.LENGTH_SHORT).show();
                    refreshCallerDetails();
                } else {
                    Toast.makeText(this, R.string.msg_photo_update_failed, Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            clearPhotoPreviewState();
            Toast.makeText(this, R.string.msg_photo_update_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void bindHeader() {
        String displayName = !TextUtils.isEmpty(contactName)
                ? contactName
                : (!TextUtils.isEmpty(phoneNumber)
                ? phoneNumber
                : getString(R.string.unknown_caller));

        binding.tvDetailName.setText(displayName);
        binding.tvDetailPhone.setVisibility(TextUtils.isEmpty(phoneNumber) ? View.GONE : View.VISIBLE);
        binding.tvDetailPhone.setText(phoneNumber);

        boolean hasEmail = !TextUtils.isEmpty(contactEmail);
        binding.tvDetailEmail.setVisibility(View.VISIBLE);
        binding.tvDetailEmail.setText(hasEmail ? contactEmail : getString(R.string.label_no_email_added));
        binding.tvDetailEmail.setTextColor(ContextCompat.getColor(
                this, hasEmail ? R.color.brand_primary : R.color.on_surface_variant));
        binding.tvDetailEmail.setClickable(hasEmail);

        binding.tvAvatarInitials.setText(extractInitials(contactName, contactEmail));
        if (pendingPhotoAction == PendingPhotoAction.NONE) {
            ContactPhotoLoader.load(this, photoUri, binding.ivDetailPhoto, binding.tvAvatarInitials);
        }

        boolean isSavedContact = contactId > 0 && !TextUtils.isEmpty(lookupKey);
        boolean hasSavedPhoto = !TextUtils.isEmpty(photoUri);
        binding.ivCameraBadge.setVisibility(isSavedContact ? View.VISIBLE : View.GONE);
        binding.avatarContainer.setEnabled(isSavedContact);
        binding.layoutPhotoButtons.setVisibility(isSavedContact ? View.VISIBLE : View.GONE);
        binding.btnChangePhoto.setText(
                (hasSavedPhoto || pendingPhotoAction == PendingPhotoAction.SET)
                        ? R.string.action_change_photo
                        : R.string.action_add_photo
        );
        binding.btnRemovePhoto.setVisibility(
                (hasSavedPhoto || pendingPhotoAction == PendingPhotoAction.SET)
                        ? View.VISIBLE
                        : View.GONE
        );

        boolean hasPhone = !TextUtils.isEmpty(phoneNumber);
        binding.btnActionCall.setEnabled(hasPhone);
        binding.btnActionMessage.setEnabled(hasPhone);

        binding.btnActionEditOrSave.setText(
                isSavedContact ? R.string.action_edit : R.string.action_save_to_contacts
        );
        binding.btnActionDelete.setVisibility(isSavedContact ? View.VISIBLE : View.GONE);

        suppressSwitchListeners = true;
        binding.switchFavorite.setChecked(repository.isFavoriteNumber(phoneNumber));
        binding.switchSpam.setChecked(repository.isSpamNumber(phoneNumber));
        binding.switchBlock.setChecked(repository.isBlockedNumber(phoneNumber));
        suppressSwitchListeners = false;

        updateStatusBadge();
    }

    private void updateStatusBadge() {
        String reportReason = repository.getReportReason(phoneNumber);
        if (repository.isSpamNumber(phoneNumber) && !TextUtils.isEmpty(reportReason)) {
            binding.tvReportReason.setVisibility(View.VISIBLE);
            binding.tvReportReason.setText(getString(R.string.reported_reason_format, reportReason));
        } else {
            binding.tvReportReason.setVisibility(View.GONE);
        }

        if (repository.isBlockedNumber(phoneNumber)) {
            binding.tvDetailBadge.setVisibility(View.VISIBLE);
            binding.tvDetailBadge.setText(R.string.badge_blocked);
            binding.tvDetailBadge.setTextColor(ContextCompat.getColor(this, R.color.spam_red));
        } else if (repository.isSpamNumber(phoneNumber)) {
            binding.tvDetailBadge.setVisibility(View.VISIBLE);
            binding.tvDetailBadge.setText(R.string.badge_spam);
            binding.tvDetailBadge.setTextColor(ContextCompat.getColor(this, R.color.spam_red));
        } else if (repository.isFavoriteNumber(phoneNumber)) {
            binding.tvDetailBadge.setVisibility(View.VISIBLE);
            binding.tvDetailBadge.setText(R.string.badge_vip);
            binding.tvDetailBadge.setTextColor(ContextCompat.getColor(this, R.color.vip_gold));
        } else {
            binding.tvDetailBadge.setVisibility(View.GONE);
        }
    }

    private String extractInitials(String name, String email) {
        if (!TextUtils.isEmpty(name)) {
            String[] parts = name.trim().split("\\s+");
            if (parts.length == 1) {
                return String.valueOf(Character.toUpperCase(parts[0].charAt(0)));
            }
            return "" + Character.toUpperCase(parts[0].charAt(0))
                    + Character.toUpperCase(parts[parts.length - 1].charAt(0));
        }
        if (!TextUtils.isEmpty(email)) {
            return String.valueOf(Character.toUpperCase(email.trim().charAt(0)));
        }
        return "#";
    }

    @Override
    public void onCallItemClick(@NonNull CallHistoryModel callItem) {
        dispatchCall(callItem.getPhoneNumber());
    }

    @Override
    public void onCallBackClick(@NonNull CallHistoryModel callItem) {
        dispatchCall(callItem.getPhoneNumber());
    }
}
