package com.example.smartcontacts.ui;

import android.content.Intent;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.ContactsContract;
import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;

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
import com.example.smartcontacts.databinding.ActivityDialerBinding;
import com.example.smartcontacts.model.ContactModel;
import com.example.smartcontacts.repository.ContactRepository;
import com.example.smartcontacts.util.PermissionManager;
import com.example.smartcontacts.util.PermissionManager.PermissionState;
import com.example.smartcontacts.util.PermissionManager.PermissionType;

import java.util.ArrayList;
import java.util.List;

/**
 * T9 Smart Dialer supporting DTMF audio feedback, haptic feedback,
 * live device contact matching, and just-in-time direct calling permissions.
 */
public class DialerActivity extends AppCompatActivity
        implements ContactAdapter.OnContactInteractionListener {

    private ActivityDialerBinding binding;
    private ContactRepository repository;
    private ContactAdapter suggestionAdapter;
    private final List<ContactModel> deviceContacts = new ArrayList<>();
    private final StringBuilder dialedBuffer = new StringBuilder();
    private ToneGenerator toneGenerator;
    private Vibrator vibrator;
    private String pendingCallNumber;

    private final ActivityResultLauncher<Intent> contactsPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> loadContactSuggestionsIfGranted()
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
        binding = ActivityDialerBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.main, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        repository = new ContactRepository(this);
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        initToneGenerator();
        setupSuggestions();
        setupKeypad();
        setupActions();
        setupBottomNavigation();
        handleDialIntent(getIntent());
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDialIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        binding.bottomNav.setSelectedItemId(R.id.nav_dialer);
        loadContactSuggestionsIfGranted();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (toneGenerator != null) {
            toneGenerator.release();
            toneGenerator = null;
        }
    }

    private void loadContactSuggestionsIfGranted() {
        boolean hasContacts = repository.hasContactsPermission();
        binding.btnEnableContactSuggestions.setVisibility(hasContacts ? View.GONE : View.VISIBLE);
        if (hasContacts) {
            repository.loadDeviceContacts(contacts -> {
                deviceContacts.clear();
                deviceContacts.addAll(contacts);
                updateDialerState();
            });
        } else {
            deviceContacts.clear();
            updateDialerState();
        }
    }

    private void initToneGenerator() {
        try {
            toneGenerator = new ToneGenerator(AudioManager.STREAM_DTMF, 70);
        } catch (RuntimeException ignored) {
            toneGenerator = null;
        }
    }

    private void handleDialIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        Uri data = intent.getData();
        if (data != null && "tel".equalsIgnoreCase(data.getScheme())) {
            String schemePart = data.getSchemeSpecificPart();
            if (!TextUtils.isEmpty(schemePart)) {
                dialedBuffer.setLength(0);
                dialedBuffer.append(schemePart);
                updateDialerState();
            }
        }
    }

    private void setupSuggestions() {
        suggestionAdapter = new ContactAdapter(this);
        binding.rvDialerSuggestions.setLayoutManager(new LinearLayoutManager(this));
        binding.rvDialerSuggestions.setAdapter(suggestionAdapter);
    }

    private void setupKeypad() {
        bindKey(binding.key1, '1', ToneGenerator.TONE_DTMF_1);
        bindKey(binding.key2, '2', ToneGenerator.TONE_DTMF_2);
        bindKey(binding.key3, '3', ToneGenerator.TONE_DTMF_3);
        bindKey(binding.key4, '4', ToneGenerator.TONE_DTMF_4);
        bindKey(binding.key5, '5', ToneGenerator.TONE_DTMF_5);
        bindKey(binding.key6, '6', ToneGenerator.TONE_DTMF_6);
        bindKey(binding.key7, '7', ToneGenerator.TONE_DTMF_7);
        bindKey(binding.key8, '8', ToneGenerator.TONE_DTMF_8);
        bindKey(binding.key9, '9', ToneGenerator.TONE_DTMF_9);
        bindKey(binding.keyStar, '*', ToneGenerator.TONE_DTMF_S);
        bindKey(binding.key0, '0', ToneGenerator.TONE_DTMF_0);
        bindKey(binding.keyHash, '#', ToneGenerator.TONE_DTMF_P);

        binding.key0.setOnLongClickListener(v -> {
            appendDialChar('+', ToneGenerator.TONE_DTMF_0);
            return true;
        });
    }

    private void bindKey(View keyView, char digit, int dtmfTone) {
        keyView.setOnClickListener(v -> appendDialChar(digit, dtmfTone));
    }

    private void appendDialChar(char digit, int dtmfTone) {
        dialedBuffer.append(digit);
        playFeedback(dtmfTone);
        updateDialerState();
    }

    private void playFeedback(int dtmfTone) {
        if (repository.isDialpadTonesEnabled() && toneGenerator != null) {
            toneGenerator.startTone(dtmfTone, 120);
        }
        if (repository.isVibrateOnKeypressEnabled() && vibrator != null && vibrator.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(20);
            }
        }
    }

    private void setupActions() {
        binding.btnEnableContactSuggestions.setOnClickListener(v -> {
            Intent intent = new Intent(this, PermissionsActivity.class);
            intent.putExtra(PermissionsActivity.EXTRA_PERMISSION_TYPE,
                    PermissionType.READ_CONTACTS.name());
            contactsPermissionLauncher.launch(intent);
        });

        binding.btnBackspace.setOnClickListener(v -> {
            if (dialedBuffer.length() > 0) {
                dialedBuffer.deleteCharAt(dialedBuffer.length() - 1);
                updateDialerState();
            }
        });

        binding.btnBackspace.setOnLongClickListener(v -> {
            if (dialedBuffer.length() > 0) {
                dialedBuffer.setLength(0);
                updateDialerState();
            }
            return true;
        });

        binding.btnSaveToContacts.setOnClickListener(v -> {
            String number = dialedBuffer.toString().trim();
            if (!TextUtils.isEmpty(number)) {
                Intent insertIntent = new Intent(ContactsContract.Intents.Insert.ACTION);
                insertIntent.setType(ContactsContract.RawContacts.CONTENT_TYPE);
                insertIntent.putExtra(ContactsContract.Intents.Insert.PHONE, number);
                startActivity(insertIntent);
            }
        });

        binding.btnCall.setOnClickListener(v ->
                initiateCall(dialedBuffer.toString().trim()));
    }

    private void initiateCall(@NonNull String number) {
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

    private void setupBottomNavigation() {
        binding.bottomNav.setSelectedItemId(R.id.nav_dialer);
        binding.bottomNav.setOnItemSelectedListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.nav_dialer) {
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
            } else if (itemId == R.id.nav_settings) {
                Intent intent = new Intent(this, SettingsActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(intent);
                return true;
            }
            return false;
        });
    }

    private void updateDialerState() {
        String current = dialedBuffer.toString();
        binding.tvDialedNumber.setText(current);
        binding.btnSaveToContacts.setVisibility(
                TextUtils.isEmpty(current) ? View.GONE : View.VISIBLE
        );
        if (TextUtils.isEmpty(current) || deviceContacts.isEmpty()) {
            suggestionAdapter.submitList(new ArrayList<>());
        } else {
            suggestionAdapter.submitList(repository.filterContacts(deviceContacts, current));
        }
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
        initiateCall(contact.getPhoneNumber());
    }
}
