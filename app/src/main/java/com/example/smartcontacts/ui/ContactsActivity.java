package com.example.smartcontacts.ui;

import android.content.Intent;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.smartcontacts.R;
import com.example.smartcontacts.adapter.ContactAdapter;
import com.example.smartcontacts.databinding.ActivityContactsBinding;
import com.example.smartcontacts.model.ContactModel;
import com.example.smartcontacts.repository.ContactRepository;
import com.example.smartcontacts.util.PermissionManager;
import com.example.smartcontacts.util.PermissionManager.PermissionState;
import com.example.smartcontacts.util.PermissionManager.PermissionType;

import java.util.ArrayList;
import java.util.List;

/**
 * Displays real contacts stored on the user's device with live search, quick call,
 * and just-in-time READ_CONTACTS / WRITE_CONTACTS permission requests.
 */
public class ContactsActivity extends AppCompatActivity
        implements ContactAdapter.OnContactInteractionListener {

    private ActivityContactsBinding binding;
    private ContactRepository repository;
    private ContactAdapter adapter;
    private final List<ContactModel> allContacts = new ArrayList<>();
    private String pendingCallNumber;

    private final ActivityResultLauncher<Intent> readContactsPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> refreshContacts()
            );

    private final ActivityResultLauncher<Intent> writeContactsPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (result.getResultCode() == RESULT_OK
                                && repository.hasWriteContactsPermission()) {
                            launchSystemAddContact();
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
        binding = ActivityContactsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.main, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        repository = new ContactRepository(this);
        setupRecyclerView();
        setupSearch();
        setupActions();
        setupBottomNavigation();
    }

    @Override
    protected void onResume() {
        super.onResume();
        binding.bottomNav.setSelectedItemId(R.id.nav_contacts);
        refreshContacts();
    }

    private void setupRecyclerView() {
        adapter = new ContactAdapter(this);
        binding.rvContacts.setLayoutManager(new LinearLayoutManager(this));
        binding.rvContacts.setAdapter(adapter);
    }

    private void setupSearch() {
        binding.etSearchContacts.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                applyFilter(s != null ? s.toString() : "");
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void setupActions() {
        binding.btnGrantContactsPermission.setOnClickListener(v -> {
            Intent intent = new Intent(this, PermissionsActivity.class);
            intent.putExtra(PermissionsActivity.EXTRA_PERMISSION_TYPE,
                    PermissionType.READ_CONTACTS.name());
            readContactsPermissionLauncher.launch(intent);
        });

        binding.swipeRefresh.setOnRefreshListener(this::refreshContacts);

        binding.fabAddContact.setOnClickListener(v -> {
            if (repository.hasWriteContactsPermission()) {
                launchSystemAddContact();
            } else {
                Intent intent = new Intent(this, PermissionsActivity.class);
                intent.putExtra(PermissionsActivity.EXTRA_PERMISSION_TYPE,
                        PermissionType.WRITE_CONTACTS.name());
                writeContactsPermissionLauncher.launch(intent);
            }
        });
    }

    private void launchSystemAddContact() {
        Intent insertIntent = new Intent(ContactsContract.Intents.Insert.ACTION);
        insertIntent.setType(ContactsContract.RawContacts.CONTENT_TYPE);
        startActivity(insertIntent);
    }

    private void setupBottomNavigation() {
        binding.bottomNav.setSelectedItemId(R.id.nav_contacts);
        binding.bottomNav.setOnItemSelectedListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.nav_contacts) {
                return true;
            } else if (itemId == R.id.nav_recents) {
                Intent intent = new Intent(this, MainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(intent);
                return true;
            } else if (itemId == R.id.nav_dialer) {
                Intent intent = new Intent(this, DialerActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(intent);
                return true;
            } else if (itemId == R.id.nav_settings) {
                Intent intent = new Intent(this, SettingsActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(intent);
                return true;
            }
            return false;
        });
    }

    private void refreshContacts() {
        PermissionState readState =
                PermissionManager.getPermissionState(this, PermissionType.READ_CONTACTS);

        if (readState != PermissionState.GRANTED) {
            binding.cardPermissionBanner.setVisibility(View.VISIBLE);
            binding.tvContactsPermTitle.setText(R.string.permission_contacts_title);
            if (readState == PermissionState.PERMANENTLY_DENIED) {
                binding.tvContactsPermMessage.setText(R.string.perm_rationale_permanently_denied);
                binding.btnGrantContactsPermission.setText(R.string.action_open_settings);
            } else if (readState == PermissionState.DENIED_CAN_RETRY) {
                binding.tvContactsPermMessage.setText(R.string.perm_rationale_denied);
                binding.btnGrantContactsPermission.setText(R.string.action_allow_access);
            } else {
                binding.tvContactsPermMessage.setText(R.string.permission_contacts_message);
                binding.btnGrantContactsPermission.setText(R.string.action_allow_access);
            }

            allContacts.clear();
            adapter.submitList(new ArrayList<>());
            binding.swipeRefresh.setRefreshing(false);
            binding.layoutEmptyContacts.setVisibility(View.VISIBLE);
            return;
        }

        binding.cardPermissionBanner.setVisibility(View.GONE);
        repository.loadDeviceContacts(contacts -> {
            allContacts.clear();
            allContacts.addAll(contacts);
            binding.swipeRefresh.setRefreshing(false);
            String query = binding.etSearchContacts.getText() != null
                    ? binding.etSearchContacts.getText().toString()
                    : "";
            applyFilter(query);
        });
    }

    private void applyFilter(@NonNull String query) {
        List<ContactModel> filtered = repository.filterContacts(allContacts, query);
        adapter.submitList(filtered);
        binding.layoutEmptyContacts.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onContactClick(@NonNull ContactModel contact) {
        Intent intent = new Intent(this, ContactDetailsActivity.class);
        intent.putExtra(ContactDetailsActivity.EXTRA_CONTACT_ID, contact.getId());
        intent.putExtra(ContactDetailsActivity.EXTRA_LOOKUP_KEY, contact.getLookupKey());
        intent.putExtra(ContactDetailsActivity.EXTRA_CONTACT_NAME, contact.getName());
        intent.putExtra(ContactDetailsActivity.EXTRA_PHONE_NUMBER, contact.getPhoneNumber());
        startActivity(intent);
    }

    @Override
    public void onQuickCallClick(@NonNull ContactModel contact) {
        if (repository.isDirectCallingEnabled()
                && PermissionManager.getPermissionState(this, PermissionType.CALL_PHONE)
                == PermissionState.NOT_REQUESTED) {
            pendingCallNumber = contact.getPhoneNumber();
            Intent intent = new Intent(this, PermissionsActivity.class);
            intent.putExtra(PermissionsActivity.EXTRA_PERMISSION_TYPE,
                    PermissionType.CALL_PHONE.name());
            callPermissionLauncher.launch(intent);
            return;
        }
        repository.placeCall(this, contact.getPhoneNumber());
    }
}
