package com.example.smartcontacts;

import com.example.smartcontacts.model.ContactModel;
import com.example.smartcontacts.repository.ContactRepository;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ContactSearchTest {

    private List<ContactModel> sampleList;

    @Before
    public void setUp() {
        sampleList = Arrays.asList(
                new ContactModel(1L, "k1", "Alice Morgan", "+1 (555) 234-5678",
                        Arrays.asList("+1 (555) 234-5678", "+1 555 999 0000"),
                        "alice@example.org", null, false, false, false),
                new ContactModel(2L, "k2", "Bob Carter", "+44 7700 900123",
                        "bob@example.org", null, true, false, false),
                new ContactModel(3L, "k3", "José\u00A0\u00A0García", "987-654-3210",
                        "", null, false, false, false),
                new ContactModel(4L, "k4", "John A. Smith", "+91 98765 43210",
                        "", null, false, false, false)
        );
    }

    @Test
    public void blankOrClearedQueryReturnsCompleteList() {
        assertEquals(4, ContactRepository.filterContacts(sampleList, "").size());
        assertEquals(4, ContactRepository.filterContacts(sampleList, "   ").size());

        // Simulate typing then clearing search
        List<ContactModel> narrowed = ContactRepository.filterContacts(sampleList, "alice");
        assertEquals(1, narrowed.size());
        List<ContactModel> restored = ContactRepository.filterContacts(sampleList, "");
        assertEquals(4, restored.size());
    }

    @Test
    public void searchByFullFirstLastAndReversedMultiTokenName() {
        assertEquals(1, ContactRepository.filterContacts(sampleList, "Alice Morgan").size());
        assertEquals(1, ContactRepository.filterContacts(sampleList, "alice").size());
        assertEquals(1, ContactRepository.filterContacts(sampleList, "MORGAN").size());
        assertEquals(1, ContactRepository.filterContacts(sampleList, "Morgan Alice").size());
        assertEquals(1, ContactRepository.filterContacts(sampleList, "John Smith").size());
    }

    @Test
    public void searchByPartialNameAndAccentsAndExtraSpaces() {
        assertEquals(1, ContactRepository.filterContacts(sampleList, "ali").size());
        assertEquals(1, ContactRepository.filterContacts(sampleList, "jose garcia").size());
        assertEquals(1, ContactRepository.filterContacts(sampleList, "garc").size());
    }

    @Test
    public void searchByCompleteAndPartialPhoneNumberIgnoresFormatting() {
        List<ContactModel> complete = ContactRepository.filterContacts(sampleList, "15552345678");
        assertEquals(1, complete.size());
        assertEquals(1L, complete.get(0).getId());

        List<ContactModel> partial = ContactRepository.filterContacts(sampleList, "555234");
        assertEquals(1, partial.size());
        assertEquals("Alice Morgan", partial.get(0).getName());

        List<ContactModel> spaced = ContactRepository.filterContacts(sampleList, "(555) 234");
        assertEquals(1, spaced.size());
        assertEquals("Alice Morgan", spaced.get(0).getName());
    }

    @Test
    public void multiplePhoneNumbersPerContactMatchWithoutDuplicates() {
        // Searching by name returns ONE contact row (no duplicate)
        List<ContactModel> byName = ContactRepository.filterContacts(sampleList, "Alice");
        assertEquals(1, byName.size());
        assertEquals(2, byName.get(0).getPhoneNumbers().size());

        // Searching by secondary phone number matches Alice and surfaces that number
        List<ContactModel> bySecondary = ContactRepository.filterContacts(sampleList, "9990000");
        assertEquals(1, bySecondary.size());
        assertEquals(1L, bySecondary.get(0).getId());
        assertEquals("+1 555 999 0000", bySecondary.get(0).getPhoneNumber());
    }

    @Test
    public void searchByEmailMatchesContact() {
        List<ContactModel> results = ContactRepository.filterContacts(sampleList, "bob@example");
        assertEquals(1, results.size());
        assertEquals(2L, results.get(0).getId());
    }

    @Test
    public void searchByT9MatchesName() {
        // "254" -> ALI -> Alice
        List<ContactModel> results = ContactRepository.filterContacts(sampleList, "254");
        assertEquals(1, results.size());
        assertEquals("Alice Morgan", results.get(0).getName());
    }

    @Test
    public void nonMatchingMixedQueryReturnsNoResults() {
        List<ContactModel> results = ContactRepository.filterContacts(sampleList, "zzz1");
        assertTrue(results.isEmpty());
    }

    @Test
    public void largeContactListFiltersAllMatchesAccurately() {
        List<ContactModel> large = new ArrayList<>(2500);
        for (int i = 0; i < 2500; i++) {
            String name = (i % 250 == 0) ? ("Target Contact " + i) : ("Person " + i);
            String phone = String.format("+1 555 %03d %04d", (i / 1000), i % 10000);
            large.add(new ContactModel(i + 100L, "k" + i, name, phone, "", null, false, false, false));
        }

        List<ContactModel> targetMatches = ContactRepository.filterContacts(large, "target contact");
        assertEquals(10, targetMatches.size());

        List<ContactModel> phoneMatch = ContactRepository.filterContacts(large, "002 2450");
        assertEquals(1, phoneMatch.size());
        assertEquals("Person 2450", phoneMatch.get(0).getName());

        List<ContactModel> cleared = ContactRepository.filterContacts(large, "");
        assertEquals(2500, cleared.size());
    }
}
