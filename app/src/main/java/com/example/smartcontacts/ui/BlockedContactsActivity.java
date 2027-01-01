package com.example.smartcontacts.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.smartcontacts.R;
import com.example.smartcontacts.adapter.BlockedContactAdapter;
import com.example.smartcontacts.databinding.ActivityBlockedContactsBinding;
import com.example.smartcontacts.model.BlockedContactModel;
import com.example.smartcontacts.repository.ContactRepository;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.List;

/**
 * In-app Blocked Numbers management screen displaying blocked callers with
 * report reasons, Unblock controls, and manual number blocking.
 */
public class BlockedContactsActivity extends AppCompatActivity
        implements BlockedContactAdapter.OnBlockedActionListener {

    private ActivityBlockedContactsBinding binding;
    private ContactRepository repository;
    private BlockedContactAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityBlockedContactsBinding.inflate(getLayoutInflater());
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
        binding.toolbar.setNavigationOnClickListener(
                v -> getOnBackPressedDispatcher().onBackPressed());

        adapter = new BlockedContactAdapter(this);
        binding.rvBlockedContacts.setLayoutManager(new LinearLayoutManager(this));
        binding.rvBlockedContacts.setAdapter(adapter);

        binding.fabAddBlocked.setOnClickListener(v -> showAddBlockedDialog());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshBlockedList();
    }

    private void refreshBlockedList() {
        List<BlockedContactModel> items = repository.getBlockedContacts();
        adapter.submitList(items);
        binding.layoutEmptyBlocked.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showAddBlockedDialog() {
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad / 2, pad, 0);

        TextInputLayout tilPhone = new TextInputLayout(this);
        tilPhone.setHint(getString(R.string.hint_blocked_number));
        TextInputEditText etPhone = new TextInputEditText(this);
        etPhone.setInputType(InputType.TYPE_CLASS_PHONE);
        tilPhone.addView(etPhone);
        container.addView(tilPhone);

        TextInputLayout tilLabel = new TextInputLayout(this);
        tilLabel.setHint(getString(R.string.hint_blocked_label));
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        labelParams.topMargin = pad / 2;
        tilLabel.setLayoutParams(labelParams);
        TextInputEditText etLabel = new TextInputEditText(this);
        etLabel.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        tilLabel.addView(etLabel);
        container.addView(tilLabel);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_add_blocked_title)
                .setView(container)
                .setPositiveButton(R.string.action_block, (dialog, which) -> {
                    String phone = etPhone.getText() != null
                            ? etPhone.getText().toString().trim()
                            : "";
                    String label = etLabel.getText() != null
                            ? etLabel.getText().toString().trim()
                            : "";
                    if (TextUtils.isEmpty(ContactRepository.normalizeDigits(phone))) {
                        Toast.makeText(this, R.string.msg_enter_valid_number,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    repository.blockNumber(phone, label);
                    Toast.makeText(this, R.string.msg_number_blocked, Toast.LENGTH_SHORT).show();
                    refreshBlockedList();
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    @Override
    public void onBlockedItemClick(@NonNull BlockedContactModel item) {
        Intent intent = new Intent(this, ContactDetailsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(ContactDetailsActivity.EXTRA_CONTACT_NAME, item.getDisplayName());
        intent.putExtra(ContactDetailsActivity.EXTRA_PHONE_NUMBER, item.getPhoneNumber());
        startActivity(intent);
    }

    @Override
    public void onUnblockClick(@NonNull BlockedContactModel item) {
        repository.unblockNumber(item.getPhoneNumber());
        Toast.makeText(this, R.string.msg_number_unblocked, Toast.LENGTH_SHORT).show();
        refreshBlockedList();
    }
}
