package com.example.smartcontacts.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;

import androidx.activity.OnBackPressedCallback;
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
import com.example.smartcontacts.adapter.CallHistoryAdapter;
import com.example.smartcontacts.adapter.ContactAdapter;
import com.example.smartcontacts.databinding.ActivityMainBinding;
import com.example.smartcontacts.model.CallHistoryModel;
import com.example.smartcontacts.model.ContactModel;
import com.example.smartcontacts.repository.ContactRepository;
import com.example.smartcontacts.util.NavigationHelper;
import com.example.smartcontacts.util.PermissionManager;
import com.example.smartcontacts.util.PermissionManager.PermissionState;
import com.example.smartcontacts.util.PermissionManager.PermissionType;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Smart Contacts Home Screen inspired by Truecaller, featuring the brand header,
 * Profile and Settings actions, live search, All / Missed / Contacts tabs,
 * call direction indicators, and bottom navigation.
 */
public class MainActivity extends AppCompatActivity
        implements CallHistoryAdapter.OnCallHistoryInteractionListener,
        ContactAdapter.OnContactInteractionListener {

    private static final int TAB_ALL = 0;
    private static final int TAB_MISSED = 1;
    private static final int TAB_CONTACTS = 2;

    private ActivityMainBinding binding;
    private ContactRepository repository;
    private CallHistoryAdapter callHistoryAdapter;
    private ContactAdapter contactAdapter;
    private final List<CallHistoryModel> allHistory = new ArrayList<>();
    private final List<ContactModel> allContacts = new ArrayList<>();
    private final AtomicInteger searchRequestId = new AtomicInteger(0);
    private int activeTab = TAB_ALL;
    private String pendingCallNumber;
    private OnBackPressedCallback homeTabBackCallback;

    private final ActivityResultLauncher<Intent> permissionScreenLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> refreshActiveTab()
            );

    private final ActivityResultLauncher<Intent> callPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (pendingCallNumber != null) {
                            String numberToCall = pendingCallNumber;
                            pendingCallNumber = null;
                            repository.placeCall(this, numberToCall);
                        }
                    }
            );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        WindowInsetsControllerCompat insetsController =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        insetsController.setAppearanceLightStatusBars(false);

        final int headerTopBasePadding = binding.headerContainer.getPaddingTop();
        ViewCompat.setOnApplyWindowInsetsListener(binding.main, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.headerContainer.setPadding(
                    binding.headerContainer.getPaddingLeft(),
                    headerTopBasePadding + systemBars.top,
                    binding.headerContainer.getPaddingRight(),
                    binding.headerContainer.getPaddingBottom()
            );
            v.setPadding(systemBars.left, 0, systemBars.right, systemBars.bottom);
            return insets;
        });

        repository = new ContactRepository(this);
        setupRecyclerView();
        setupSearch();
        setupTabs();
        setupActions();
        setupBottomNavigation();
        setupBackNavigation();
    }

    @Override
    protected void onResume() {
        super.onResume();
        NavigationHelper.syncSelectedTab(binding.bottomNav, R.id.nav_home);
        contactAdapter.setDisplayOptions(
                repository.isShowContactPhotosEnabled(),
                repository.isShowEmailsInListEnabled()
        );
        refreshActiveTab();
    }

    private void setupRecyclerView() {
        callHistoryAdapter = new CallHistoryAdapter(this);
        contactAdapter = new ContactAdapter(this);
        binding.rvCallHistory.setLayoutManager(new LinearLayoutManager(this));
        binding.rvCallHistory.setAdapter(callHistoryAdapter);
    }

    private void setupSearch() {
        binding.etSearchRecents.addTextChangedListener(new TextWatcher() {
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

        binding.etSearchRecents.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
                }
                return true;
            }
            return false;
        });

        View.OnClickListener clearListener = v -> {
            binding.etSearchRecents.setText("");
            binding.etSearchRecents.requestFocus();
        };
        binding.btnClearSearch.setOnClickListener(clearListener);
        binding.btnEmptyClearSearch.setOnClickListener(clearListener);
    }

    private void setupTabs() {
        binding.tabLayoutHome.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                activeTab = tab.getPosition();
                if (homeTabBackCallback != null) {
                    homeTabBackCallback.setEnabled(activeTab != TAB_ALL);
                }
                refreshActiveTab();
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
                binding.rvCallHistory.smoothScrollToPosition(0);
            }
        });
    }

    private void setupActions() {
        binding.btnProfile.setOnClickListener(v -> showProfileSummaryDialog());
        binding.btnSettings.setOnClickListener(v -> openSettingsScreen());
        binding.btnGrantPermissions.setOnClickListener(v -> openContextualPermissionScreen());
        binding.swipeRefresh.setOnRefreshListener(this::refreshActiveTab);
        binding.fabOpenDialer.setOnClickListener(v -> NavigationHelper.openDialer(this));
    }

    private void setupBottomNavigation() {
        NavigationHelper.setupBottomNavigation(
                this,
                binding.bottomNav,
                R.id.nav_home,
                () -> binding.rvCallHistory.smoothScrollToPosition(0)
        );
    }

    private void setupBackNavigation() {
        homeTabBackCallback = new OnBackPressedCallback(activeTab != TAB_ALL) {
            @Override
            public void handleOnBackPressed() {
                TabLayout.Tab allTab = binding.tabLayoutHome.getTabAt(TAB_ALL);
                if (allTab != null) {
                    allTab.select();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        };
        getOnBackPressedDispatcher().addCallback(this, homeTabBackCallback);
    }

    private void openSettingsScreen() {
        NavigationHelper.openSettings(this);
    }

    private void openContextualPermissionScreen() {
        PermissionType targetType = activeTab == TAB_CONTACTS
                ? PermissionType.READ_CONTACTS
                : PermissionType.READ_CALL_LOG;
        Intent intent = new Intent(this, PermissionsActivity.class);
        intent.putExtra(PermissionsActivity.EXTRA_PERMISSION_TYPE, targetType.name());
        permissionScreenLauncher.launch(intent);
    }

    private void showProfileSummaryDialog() {
        String spamStatus = getString(repository.isSpamWarningsEnabled()
                ? R.string.profile_status_active
                : R.string.profile_status_paused);
        String defaultDialerStatus = getString(PermissionManager.isDefaultDialer(this)
                ? R.string.profile_status_yes
                : R.string.profile_status_no);
        String contactsSummary = repository.hasContactsPermission()
                ? String.valueOf(allContacts.size())
                : getString(R.string.profile_status_locked);
        String recentsSummary = repository.hasCallLogPermission()
                ? String.valueOf(allHistory.size())
                : getString(R.string.profile_status_locked);

        String message = getString(
                R.string.profile_summary_body,
                spamStatus,
                defaultDialerStatus,
                contactsSummary,
                recentsSummary
        );

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.profile_dialog_title)
                .setMessage(message)
                .setPositiveButton(R.string.nav_settings, (dialog, which) -> openSettingsScreen())
                .setNegativeButton(R.string.action_close, null)
                .show();
    }

    private void refreshActiveTab() {
        if (activeTab == TAB_CONTACTS) {
            refreshContactsTab();
        } else {
            refreshCallHistoryTab();
        }
    }

    private void refreshCallHistoryTab() {
        if (binding.rvCallHistory.getAdapter() != callHistoryAdapter) {
            binding.rvCallHistory.setAdapter(callHistoryAdapter);
        }

        boolean eligible = repository.isEligibleForCallLogAccess();
        PermissionState callLogState =
                PermissionManager.getPermissionState(this, PermissionType.READ_CALL_LOG);

        if (!eligible) {
            binding.cardPermissionBanner.setVisibility(View.VISIBLE);
            binding.tvRecentsPermTitle.setText(R.string.permission_recents_title);
            binding.tvRecentsPermMessage.setText(R.string.perm_call_log_ineligible);
            binding.btnGrantPermissions.setEnabled(false);
            showEmptyHistory();
            return;
        }

        binding.btnGrantPermissions.setEnabled(true);
        if (callLogState != PermissionState.GRANTED) {
            binding.cardPermissionBanner.setVisibility(View.VISIBLE);
            binding.tvRecentsPermTitle.setText(R.string.permission_recents_title);
            if (callLogState == PermissionState.PERMANENTLY_DENIED) {
                binding.tvRecentsPermMessage.setText(R.string.perm_rationale_permanently_denied);
                binding.btnGrantPermissions.setText(R.string.action_open_settings);
            } else if (callLogState == PermissionState.DENIED_CAN_RETRY) {
                binding.tvRecentsPermMessage.setText(R.string.perm_rationale_denied);
                binding.btnGrantPermissions.setText(R.string.action_allow_access);
            } else {
                binding.tvRecentsPermMessage.setText(R.string.permission_recents_message);
                binding.btnGrantPermissions.setText(R.string.action_allow_access);
            }
            showEmptyHistory();
            return;
        }

        binding.cardPermissionBanner.setVisibility(View.GONE);
        repository.loadCallHistory(history -> {
            allHistory.clear();
            allHistory.addAll(history);
            binding.swipeRefresh.setRefreshing(false);
            applyFilter(getCurrentSearchQuery());
        });
    }

    private void refreshContactsTab() {
        if (binding.rvCallHistory.getAdapter() != contactAdapter) {
            binding.rvCallHistory.setAdapter(contactAdapter);
        }

        PermissionState contactsState =
                PermissionManager.getPermissionState(this, PermissionType.READ_CONTACTS);

        binding.btnGrantPermissions.setEnabled(true);
        if (contactsState != PermissionState.GRANTED) {
            binding.cardPermissionBanner.setVisibility(View.VISIBLE);
            binding.tvRecentsPermTitle.setText(R.string.permission_contacts_title);
            if (contactsState == PermissionState.PERMANENTLY_DENIED) {
                binding.tvRecentsPermMessage.setText(R.string.perm_rationale_permanently_denied);
                binding.btnGrantPermissions.setText(R.string.action_open_settings);
            } else if (contactsState == PermissionState.DENIED_CAN_RETRY) {
                binding.tvRecentsPermMessage.setText(R.string.perm_rationale_denied);
                binding.btnGrantPermissions.setText(R.string.action_allow_access);
            } else {
                binding.tvRecentsPermMessage.setText(R.string.permission_contacts_message);
                binding.btnGrantPermissions.setText(R.string.action_allow_access);
            }
            showEmptyContacts();
            return;
        }

        binding.cardPermissionBanner.setVisibility(View.GONE);
        repository.loadDeviceContacts(contacts -> {
            allContacts.clear();
            allContacts.addAll(contacts);
            binding.swipeRefresh.setRefreshing(false);
            applyFilter(getCurrentSearchQuery());
        });
    }

    private void showEmptyHistory() {
        allHistory.clear();
        callHistoryAdapter.submitList(new ArrayList<>());
        binding.swipeRefresh.setRefreshing(false);
        updateEmptyStateUi(true);
    }

    private void showEmptyContacts() {
        allContacts.clear();
        contactAdapter.submitList(new ArrayList<>());
        binding.swipeRefresh.setRefreshing(false);
        updateEmptyStateUi(true);
    }

    @NonNull
    private String getCurrentSearchQuery() {
        return binding.etSearchRecents.getText() != null
                ? binding.etSearchRecents.getText().toString()
                : "";
    }

    private void applyFilter(@NonNull String query) {
        if (activeTab == TAB_CONTACTS) {
            final int requestId = searchRequestId.incrementAndGet();
            if (query.trim().isEmpty()) {
                List<ContactModel> fullCopy = new ArrayList<>(allContacts);
                contactAdapter.submitList(fullCopy, () -> {
                    if (requestId == searchRequestId.get() && !fullCopy.isEmpty()) {
                        binding.rvCallHistory.scrollToPosition(0);
                    }
                });
                updateEmptyStateUi(fullCopy.isEmpty());
                return;
            }
            repository.filterContactsAsync(
                    allContacts,
                    query,
                    requestId,
                    searchRequestId,
                    filtered -> {
                        if (activeTab != TAB_CONTACTS) {
                            return;
                        }
                        contactAdapter.submitList(filtered, () -> {
                            if (requestId == searchRequestId.get() && !filtered.isEmpty()) {
                                binding.rvCallHistory.scrollToPosition(0);
                            }
                        });
                        updateEmptyStateUi(filtered.isEmpty());
                    }
            );
        } else if (activeTab == TAB_MISSED) {
            searchRequestId.incrementAndGet();
            List<CallHistoryModel> filtered = ContactRepository.filterMissedCallHistory(allHistory, query);
            callHistoryAdapter.submitList(filtered, () -> {
                if (!filtered.isEmpty()) {
                    binding.rvCallHistory.scrollToPosition(0);
                }
            });
            updateEmptyStateUi(filtered.isEmpty());
        } else {
            searchRequestId.incrementAndGet();
            List<CallHistoryModel> filtered = ContactRepository.filterCallHistory(allHistory, query);
            callHistoryAdapter.submitList(filtered, () -> {
                if (!filtered.isEmpty()) {
                    binding.rvCallHistory.scrollToPosition(0);
                }
            });
            updateEmptyStateUi(filtered.isEmpty());
        }
    }

    private void updateEmptyStateUi(boolean isEmpty) {
        binding.layoutEmptyState.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        if (!isEmpty) {
            return;
        }
        boolean hasPermission = activeTab == TAB_CONTACTS
                ? repository.hasContactsPermission()
                : (repository.isEligibleForCallLogAccess() && repository.hasCallLogPermission());
        String trimmedQuery = getCurrentSearchQuery().trim();

        if (hasPermission && !trimmedQuery.isEmpty()) {
            binding.ivEmptyIcon.setImageResource(R.drawable.ic_search);
            binding.tvEmptyTitle.setText(R.string.empty_search_title);
            binding.tvEmptySubtitle.setText(
                    getString(R.string.empty_search_subtitle, trimmedQuery));
            binding.btnEmptyClearSearch.setVisibility(View.VISIBLE);
            return;
        }

        binding.btnEmptyClearSearch.setVisibility(View.GONE);
        if (activeTab == TAB_CONTACTS) {
            binding.ivEmptyIcon.setImageResource(R.drawable.ic_nav_contacts);
            binding.tvEmptyTitle.setText(R.string.empty_contacts_title);
            binding.tvEmptySubtitle.setText(R.string.empty_contacts_subtitle);
        } else if (activeTab == TAB_MISSED) {
            binding.ivEmptyIcon.setImageResource(R.drawable.ic_call_missed);
            binding.tvEmptyTitle.setText(R.string.empty_missed_title);
            binding.tvEmptySubtitle.setText(R.string.empty_missed_subtitle);
        } else {
            binding.ivEmptyIcon.setImageResource(R.drawable.ic_nav_recents);
            binding.tvEmptyTitle.setText(R.string.empty_recents_title);
            binding.tvEmptySubtitle.setText(R.string.empty_recents_subtitle);
        }
    }

    private void dispatchCallWithJustInTimePermission(@NonNull String phoneNumber) {
        if (repository.isDirectCallingEnabled()
                && PermissionManager.getPermissionState(this, PermissionType.CALL_PHONE)
                == PermissionState.NOT_REQUESTED) {
            pendingCallNumber = phoneNumber;
            Intent intent = new Intent(this, PermissionsActivity.class);
            intent.putExtra(PermissionsActivity.EXTRA_PERMISSION_TYPE,
                    PermissionType.CALL_PHONE.name());
            callPermissionLauncher.launch(intent);
            return;
        }
        repository.placeCall(this, phoneNumber);
    }

    @Override
    public void onCallItemClick(@NonNull CallHistoryModel callItem) {
        Intent intent = new Intent(this, ContactDetailsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(ContactDetailsActivity.EXTRA_CONTACT_ID, callItem.getContactId());
        intent.putExtra(ContactDetailsActivity.EXTRA_LOOKUP_KEY, callItem.getLookupKey());
        intent.putExtra(ContactDetailsActivity.EXTRA_CONTACT_NAME, callItem.getContactName());
        intent.putExtra(ContactDetailsActivity.EXTRA_PHONE_NUMBER, callItem.getPhoneNumber());
        startActivity(intent);
    }

    @Override
    public void onCallBackClick(@NonNull CallHistoryModel callItem) {
        dispatchCallWithJustInTimePermission(callItem.getPhoneNumber());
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
        dispatchCallWithJustInTimePermission(contact.getPhoneNumber());
    }
}
