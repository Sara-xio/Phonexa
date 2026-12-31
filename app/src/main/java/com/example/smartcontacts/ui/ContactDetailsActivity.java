package com.example.smartcontacts.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.text.TextUtils;
import android.view.View;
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
 * Displays caller details, action controls (Call, Message, Edit/Save, Delete, Share),
 * local spam/block/VIP toggles, and recent activity with just-in-time permission requests.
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
        DELETE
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
    private PendingWriteAction pendingWriteAction = PendingWriteAction.NONE;
    private String pendingCallNumber;

    private final ActivityResultLauncher<Intent> writeContactsPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        PendingWriteAction action = pendingWriteAction;
                        pendingWriteAction = PendingWriteAction.NONE;
                        if (result.getResultCode() == RESULT_OK
                                && repository.hasWriteContactsPermission()) {
                            if (action == PendingWriteAction.EDIT) {
                                openSystemContactEditor();
                            } else if (action == PendingWriteAction.DELETE) {
                                confirmAndDeleteContact();
                            }
                        }
                    }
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

        ViewCompat.setOnApplyWindowInsetsListener(binding.main, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        repository = new ContactRepository(this);
        readExtras();
        setupToolbar();
        setupRecyclerView();
        setupButtons();
        setupProtectionSwitches();
        bindHeader();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshCallerDetails();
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

    private void setupRecyclerView() {
        historyAdapter = new CallHistoryAdapter(this);
        binding.rvContactCallHistory.setLayoutManager(new LinearLayoutManager(this));
        binding.rvContactCallHistory.setAdapter(historyAdapter);
    }

    private void setupButtons() {
        binding.btnActionCall.setOnClickListener(v -> dispatchCall(phoneNumber));

        binding.tvDetailEmail.setOnClickListener(v -> {
            if (!TextUtils.isEmpty(contactEmail)) {
                Intent emailIntent = new Intent(Intent.ACTION_SENDTO,
                        Uri.parse("mailto:" + Uri.encode(contactEmail)));
                if (emailIntent.resolveActivity(getPackageManager()) != null) {
                    startActivity(emailIntent);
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
            if (smsIntent.resolveActivity(getPackageManager()) != null) {
                startActivity(smsIntent);
            }
        });

        binding.btnActionEditOrSave.setOnClickListener(v -> {
            if (repository.hasWriteContactsPermission()) {
                openSystemContactEditor();
            } else {
                pendingWriteAction = PendingWriteAction.EDIT;
                requestWriteContactsPermission();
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
            String shareText = TextUtils.isEmpty(contactName)
                    ? phoneNumber
                    : contactName + " - " + phoneNumber;
            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("text/plain");
            shareIntent.putExtra(Intent.EXTRA_TEXT, shareText);
            startActivity(Intent.createChooser(shareIntent, getString(R.string.action_share)));
        });
    }

    private void requestWriteContactsPermission() {
        Intent intent = new Intent(this, PermissionsActivity.class);
        intent.putExtra(PermissionsActivity.EXTRA_PERMISSION_TYPE,
                PermissionType.WRITE_CONTACTS.name());
        writeContactsPermissionLauncher.launch(intent);
    }

    private void openSystemContactEditor() {
        if (contactId > 0 && !TextUtils.isEmpty(lookupKey)) {
            Uri contactUri = ContactsContract.Contacts.getLookupUri(contactId, lookupKey);
            Intent editIntent = new Intent(Intent.ACTION_EDIT);
            editIntent.setDataAndType(contactUri, ContactsContract.Contacts.CONTENT_ITEM_TYPE);
            editIntent.putExtra("finishActivityOnSaveCompleted", true);
            startActivity(editIntent);
        } else {
            Intent insertIntent = new Intent(ContactsContract.Intents.Insert.ACTION);
            insertIntent.setType(ContactsContract.RawContacts.CONTENT_TYPE);
            if (!TextUtils.isEmpty(phoneNumber)) {
                insertIntent.putExtra(ContactsContract.Intents.Insert.PHONE, phoneNumber);
            }
            if (!TextUtils.isEmpty(contactName)) {
                insertIntent.putExtra(ContactsContract.Intents.Insert.NAME, contactName);
            }
            startActivity(insertIntent);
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
            repository.setSpamNumber(phoneNumber, isChecked);
            updateStatusBadge();
        });

        binding.switchBlock.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressSwitchListeners) return;
            repository.setBlockedNumber(phoneNumber, isChecked);
            updateStatusBadge();
        });
    }

    private void refreshCallerDetails() {
        if (!TextUtils.isEmpty(phoneNumber)) {
            repository.findContactByNumber(phoneNumber, contact -> {
                if (contact != null) {
                    contactId = contact.getId();
                    lookupKey = contact.getLookupKey();
                    contactName = contact.getName();
                    contactEmail = contact.getEmail();
                    photoUri = contact.getPhotoUri() != null ? contact.getPhotoUri() : "";
                }
                bindHeader();
            });

            repository.loadCallHistoryForNumber(phoneNumber, history -> {
                historyAdapter.submitList(history);
                binding.tvEmptyContactHistory.setVisibility(
                        history.isEmpty() ? View.VISIBLE : View.GONE
                );
            });
        } else if (contactId > 0) {
            repository.findContactById(contactId, contact -> {
                if (contact != null) {
                    lookupKey = contact.getLookupKey();
                    contactName = contact.getName();
                    phoneNumber = contact.getPhoneNumber();
                    contactEmail = contact.getEmail();
                    photoUri = contact.getPhotoUri() != null ? contact.getPhotoUri() : "";
                }
                bindHeader();
            });
            binding.tvEmptyContactHistory.setVisibility(View.VISIBLE);
        } else {
            bindHeader();
            binding.tvEmptyContactHistory.setVisibility(View.VISIBLE);
        }
    }

    private void bindHeader() {
        String displayName = !TextUtils.isEmpty(contactName)
                ? contactName
                : getString(R.string.unknown_caller);

        binding.tvDetailName.setText(displayName);
        binding.tvDetailPhone.setVisibility(TextUtils.isEmpty(phoneNumber) ? View.GONE : View.VISIBLE);
        binding.tvDetailPhone.setText(phoneNumber);
        binding.tvDetailEmail.setVisibility(TextUtils.isEmpty(contactEmail) ? View.GONE : View.VISIBLE);
        binding.tvDetailEmail.setText(contactEmail);
        binding.tvAvatarInitials.setText(extractInitials(contactName));
        ContactPhotoLoader.load(this, photoUri, binding.ivDetailPhoto, binding.tvAvatarInitials);

        boolean isSavedContact = contactId > 0 && !TextUtils.isEmpty(lookupKey);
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

    private String extractInitials(String name) {
        if (TextUtils.isEmpty(name)) {
            return "#";
        }
        String[] parts = name.trim().split("\\s+");
        if (parts.length == 1) {
            return String.valueOf(Character.toUpperCase(parts[0].charAt(0)));
        }
        return "" + Character.toUpperCase(parts[0].charAt(0))
                + Character.toUpperCase(parts[parts.length - 1].charAt(0));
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
