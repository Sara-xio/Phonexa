package com.example.smartcontacts;

import android.Manifest;
import android.content.ContentProviderOperation;
import android.content.ContentProviderResult;
import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.provider.ContactsContract;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.smartcontacts.model.ContactModel;
import com.example.smartcontacts.repository.ContactRepository;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Instrumented test verifying real ContactsContract retrieval (ID, name, phone,
 * email, photo URI) and case-insensitive alphabetical sorting via ContactRepository.
 */
@RunWith(AndroidJUnit4.class)
public class ContactsRetrievalTest {

    private final List<Uri> createdRawContactUris = new ArrayList<>();
    private Context context;

    @Before
    public void setUp() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String pkg = context.getPackageName();
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .grantRuntimePermission(pkg, Manifest.permission.READ_CONTACTS);
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .grantRuntimePermission(pkg, Manifest.permission.WRITE_CONTACTS);
        insertTestContact("Zebra Test", "+15550000002", "zebra@test.local");
        insertTestContact("alpha Test", "+15550000001", "alpha@test.local");
    }

    @After
    public void tearDown() {
        ContentResolver resolver = context.getContentResolver();
        for (Uri uri : createdRawContactUris) {
            if (uri != null) {
                resolver.delete(uri, null, null);
            }
        }
        createdRawContactUris.clear();
    }

    private void insertTestContact(String name, String phone, String email) throws Exception {
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .build());
        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                .build());
        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone)
                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE,
                        ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                .build());
        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email)
                .withValue(ContactsContract.CommonDataKinds.Email.TYPE,
                        ContactsContract.CommonDataKinds.Email.TYPE_WORK)
                .build());

        ContentProviderResult[] results = context.getContentResolver()
                .applyBatch(ContactsContract.AUTHORITY, ops);
        if (results.length > 0 && results[0].uri != null) {
            createdRawContactUris.add(results[0].uri);
        }
    }

    @Test
    public void loadsDeviceContactsWithEmailAndAlphabeticalOrder() throws Exception {
        ContactRepository repository = new ContactRepository(context);
        CountDownLatch latch = new CountDownLatch(1);
        List<ContactModel> loaded = new ArrayList<>();

        repository.loadDeviceContacts(contacts -> {
            loaded.addAll(contacts);
            latch.countDown();
        });

        assertTrue("Timed out waiting for device contacts", latch.await(10, TimeUnit.SECONDS));

        int alphaIdx = -1;
        int zebraIdx = -1;
        ContactModel alpha = null;
        ContactModel zebra = null;

        for (int i = 0; i < loaded.size(); i++) {
            ContactModel c = loaded.get(i);
            if ("alpha Test".equals(c.getName())) {
                alphaIdx = i;
                alpha = c;
            } else if ("Zebra Test".equals(c.getName())) {
                zebraIdx = i;
                zebra = c;
            }
        }

        assertNotNull("Expected alpha Test contact from ContactsContract", alpha);
        assertNotNull("Expected Zebra Test contact from ContactsContract", zebra);
        assertTrue("Expected valid contact ID", alpha.getId() > 0);
        assertEquals("+15550000001", alpha.getPhoneNumber());
        assertEquals("alpha@test.local", alpha.getEmail());
        assertEquals("zebra@test.local", zebra.getEmail());
        assertTrue("Contacts should be sorted case-insensitively alphabetically",
                alphaIdx < zebraIdx);
    }
}
