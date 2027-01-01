package com.example.smartcontacts.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.smartcontacts.R;
import com.example.smartcontacts.adapter.ContactAdapter;
import com.example.smartcontacts.databinding.ActivityContactsBinding;
import com.example.smartcontacts.model.ContactModel;
import com.example.smartcontacts.repository.ContactRepository;
import com.example.smartcontacts.util.NavigationHelper;
import com.example.smartcontacts.util.PermissionManager;
import com.example.smartcontacts.util.PermissionManager.PermissionState;
import com.example.smartcontacts.util.PermissionManager.PermissionType;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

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
    private final AtomicInteger searchRequestId = new AtomicInteger(0);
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
        setupRecyclerView();
        setupSearch();
        setupActions();
        setupBottomNavigation();
        NavigationHelper.setupBackToHome(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        NavigationHelper.syncSelectedTab(binding.bottomNav, R.id.nav_contacts);
        adapter.setDisplayOptions(
                repository.isShowContactPhotosEnabled(),
                repository.isShowEmailsInListEnabled()
        );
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
                String query = s != null ? s.toString() : "";
                binding.btnClearSearch.setVisibility(
                        TextUtils.isEmpty(query) ? View.GONE : View.VISIBLE
                );
                applyFilter(query);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        binding.etSearchContacts.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard(v);
                return true;
            }
            return false;
        });

        View.OnClickListener clearListener = v -> {
            binding.etSearchContacts.setText("");
            binding.etSearchContacts.requestFocus();
        };
        binding.btnClearSearch.setOnClickListener(clearListener);
        binding.btnEmptyClearSearch.setOnClickListener(clearListener);
    }

    private void hideKeyboard(@NonNull View view) {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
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
        try {
            startActivity(insertIntent);
        } catch (ActivityNotFoundException ignored) {
            Toast.makeText(this, R.string.msg_no_phone_app, Toast.LENGTH_SHORT).show();
        }
    }

    private void setupBottomNavigation() {
        NavigationHelper.setupBottomNavigation(
                this,
                binding.bottomNav,
                R.id.nav_contacts,
                () -> binding.rvContacts.smoothScrollToPosition(0)
        );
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
            updateEmptyStateUi(true, "", false);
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
        final int requestId = searchRequestId.incrementAndGet();
        final boolean hasPermission = repository.hasContactsPermission();
        if (query.trim().isEmpty()) {
            List<ContactModel> fullCopy = new ArrayList<>(allContacts);
            adapter.submitList(fullCopy, () -> {
                if (requestId == searchRequestId.get() && !fullCopy.isEmpty()) {
                    binding.rvContacts.scrollToPosition(0);
                }
            });
            updateEmptyStateUi(fullCopy.isEmpty(), query, hasPermission);
            return;
        }
        repository.filterContactsAsync(
                allContacts,
                query,
                requestId,
                searchRequestId,
                filtered -> {
                    adapter.submitList(filtered, () -> {
                        if (requestId == searchRequestId.get() && !filtered.isEmpty()) {
                            binding.rvContacts.scrollToPosition(0);
                        }
                    });
                    updateEmptyStateUi(filtered.isEmpty(), query, hasPermission);
                }
        );
    }

    private void updateEmptyStateUi(
            boolean isEmpty,
            @NonNull String query,
            boolean hasPermission
    ) {
        binding.layoutEmptyContacts.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        if (!isEmpty) {
            return;
        }
        String trimmed = query.trim();
        if (hasPermission && !trimmed.isEmpty()) {
            binding.ivEmptyContactsIcon.setImageResource(R.drawable.ic_search);
            binding.tvEmptyContactsTitle.setText(R.string.empty_search_title);
            binding.tvEmptyContactsSubtitle.setText(
                    getString(R.string.empty_search_subtitle, trimmed));
            binding.btnEmptyClearSearch.setVisibility(View.VISIBLE);
        } else {
            binding.ivEmptyContactsIcon.setImageResource(R.drawable.ic_nav_contacts);
            binding.tvEmptyContactsTitle.setText(R.string.empty_contacts_title);
            binding.tvEmptyContactsSubtitle.setText(R.string.empty_contacts_subtitle);
            binding.btnEmptyClearSearch.setVisibility(View.GONE);
        }
    }

    @Override
    public void onContactClick(@NonNull ContactModel contact) {
        Intent intent = new Intent(this, ContactDetailsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(ContactDetailsActivity.EXTRA_CONTACT_ID, contact.getId());
        intent.putExtra(ContactDetailsActivity.EXTRA_LOOKUP_KEY, contact.getLookupKey());
        intent.putExtra(ContactDetailsActivity.EXTRA_CONTACT_NAME, contact.getName());
        intent.putExtra(ContactDetailsActivity.EXTRA_PHONE_NUMBER, contact.getPhoneNumber());
        intent.putExtra(ContactDetailsActivity.EXTRA_CONTACT_EMAIL, contact.getEmail());
        intent.putExtra(ContactDetailsActivity.EXTRA_PHOTO_URI, contact.getPhotoUri());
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
