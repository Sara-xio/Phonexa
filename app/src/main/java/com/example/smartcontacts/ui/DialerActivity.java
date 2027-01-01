package com.example.smartcontacts.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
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
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.smartcontacts.R;
import com.example.smartcontacts.adapter.ContactAdapter;
import com.example.smartcontacts.databinding.ActivityDialerBinding;
import com.example.smartcontacts.model.ContactModel;
import com.example.smartcontacts.repository.ContactRepository;
import com.example.smartcontacts.util.NavigationHelper;
import com.example.smartcontacts.util.PermissionManager.PermissionType;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Modern T9 Smart Dialer with 0-9, star (*), hash (#), long-press 0 (+),
 * auto-sizing number display, backspace with long-press clear, live contact
 * suggestions, DTMF tones, haptic feedback, and ACTION_DIAL call initiation.
 */
public class DialerActivity extends AppCompatActivity
        implements ContactAdapter.OnContactInteractionListener {

    private ActivityDialerBinding binding;
    private ContactRepository repository;
    private ContactAdapter suggestionAdapter;
    private final List<ContactModel> deviceContacts = new ArrayList<>();
    private final AtomicInteger searchRequestId = new AtomicInteger(0);
    private final StringBuilder dialedBuffer = new StringBuilder();
    private ToneGenerator toneGenerator;
    private Vibrator vibrator;

    private final ActivityResultLauncher<Intent> contactsPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> loadContactSuggestionsIfGranted()
            );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityDialerBinding.inflate(getLayoutInflater());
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
        initVibrator();
        initToneGenerator();
        setupSuggestions();
        setupKeypad();
        setupActions();
        setupBottomNavigation();
        NavigationHelper.setupBackToHome(this);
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
        NavigationHelper.syncSelectedTab(binding.bottomNav, R.id.nav_keypad);
        suggestionAdapter.setDisplayOptions(
                repository.isShowContactPhotosEnabled(),
                repository.isShowEmailsInListEnabled()
        );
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

    @SuppressWarnings("deprecation")
    private void initVibrator() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibratorManager manager = getSystemService(VibratorManager.class);
            vibrator = manager != null ? manager.getDefaultVibrator() : null;
        } else {
            vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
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
        playFeedback(dtmfTone, 18);
        updateDialerState();
    }

    private void playFeedback(int dtmfTone, long vibrateMs) {
        if (dtmfTone >= 0 && repository.isDialpadTonesEnabled() && toneGenerator != null) {
            toneGenerator.startTone(dtmfTone, 110);
        }
        vibrateBriefly(vibrateMs);
    }

    @SuppressWarnings("deprecation")
    private void vibrateBriefly(long durationMs) {
        if (repository.isVibrateOnKeypressEnabled() && vibrator != null && vibrator.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(
                        durationMs, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(durationMs);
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
                vibrateBriefly(12);
                updateDialerState();
            }
        });

        binding.btnBackspace.setOnLongClickListener(v -> {
            if (dialedBuffer.length() > 0) {
                dialedBuffer.setLength(0);
                vibrateBriefly(35);
                updateDialerState();
                Toast.makeText(this, R.string.msg_dialer_cleared, Toast.LENGTH_SHORT).show();
            }
            return true;
        });

        binding.btnSaveToContacts.setOnClickListener(v -> {
            String number = dialedBuffer.toString().trim();
            if (!TextUtils.isEmpty(number)) {
                Intent insertIntent = new Intent(ContactsContract.Intents.Insert.ACTION);
                insertIntent.setType(ContactsContract.RawContacts.CONTENT_TYPE);
                insertIntent.putExtra(ContactsContract.Intents.Insert.PHONE, number);
                try {
                    startActivity(insertIntent);
                } catch (ActivityNotFoundException ignored) {
                    Toast.makeText(this, R.string.msg_no_phone_app, Toast.LENGTH_SHORT).show();
                }
            }
        });

        binding.btnCall.setOnClickListener(v ->
                initiateCall(dialedBuffer.toString().trim()));
    }

    /**
     * Uses Android ACTION_DIAL by default so calls open the system dialer safely
     * without requiring CALL_PHONE permission. Uses direct calling only if the
     * user explicitly enables Direct One-Tap Calling in Settings and grants CALL_PHONE.
     */
    private void initiateCall(@NonNull String number) {
        if (TextUtils.isEmpty(number)) {
            Toast.makeText(this, R.string.msg_enter_valid_number, Toast.LENGTH_SHORT).show();
            return;
        }
        if (repository.isAutoGuardBlockedEnabled() && repository.isBlockedNumber(number)) {
            Toast.makeText(this, R.string.msg_blocked_call_warning, Toast.LENGTH_SHORT).show();
            return;
        }
        if (repository.isDirectCallingEnabled() && repository.hasCallPhonePermission()) {
            repository.placeCall(this, number);
            return;
        }
        launchSystemDialer(number);
    }

    private void launchSystemDialer(@NonNull String number) {
        Intent dialIntent = new Intent(
                Intent.ACTION_DIAL,
                Uri.parse("tel:" + Uri.encode(number))
        );
        try {
            startActivity(dialIntent);
        } catch (ActivityNotFoundException ignored) {
            Toast.makeText(this, R.string.msg_no_phone_app, Toast.LENGTH_SHORT).show();
        }
    }

    private void setupBottomNavigation() {
        NavigationHelper.setupBottomNavigation(
                this,
                binding.bottomNav,
                R.id.nav_keypad,
                () -> binding.rvDialerSuggestions.smoothScrollToPosition(0)
        );
    }

    private void updateDialerState() {
        String current = dialedBuffer.toString();
        boolean hasInput = !TextUtils.isEmpty(current);

        binding.tvDialedNumber.setText(current);
        binding.btnBackspace.setVisibility(hasInput ? View.VISIBLE : View.INVISIBLE);
        binding.btnSaveToContacts.setVisibility(hasInput ? View.VISIBLE : View.GONE);

        if (!hasInput) {
            searchRequestId.incrementAndGet();
            suggestionAdapter.submitList(new ArrayList<>());
            binding.tvSuggestionsCount.setVisibility(View.GONE);
            binding.tvNoMatches.setVisibility(View.GONE);
            return;
        }

        if (!repository.hasContactsPermission()) {
            searchRequestId.incrementAndGet();
            suggestionAdapter.submitList(new ArrayList<>());
            binding.tvSuggestionsCount.setVisibility(View.GONE);
            binding.tvNoMatches.setVisibility(View.GONE);
            return;
        }

        final int requestId = searchRequestId.incrementAndGet();
        repository.filterContactsAsync(
                deviceContacts,
                current,
                requestId,
                searchRequestId,
                matches -> {
                    suggestionAdapter.submitList(matches, () -> {
                        if (requestId == searchRequestId.get() && !matches.isEmpty()) {
                            binding.rvDialerSuggestions.scrollToPosition(0);
                        }
                    });
                    if (matches.isEmpty()) {
                        binding.tvSuggestionsCount.setVisibility(View.GONE);
                        binding.tvNoMatches.setVisibility(View.VISIBLE);
                    } else {
                        binding.tvSuggestionsCount.setVisibility(View.VISIBLE);
                        binding.tvSuggestionsCount.setText(getResources().getQuantityString(
                                R.plurals.dialer_matches_count, matches.size(), matches.size()));
                        binding.tvNoMatches.setVisibility(View.GONE);
                    }
                }
        );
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
        initiateCall(contact.getPhoneNumber());
    }
}
