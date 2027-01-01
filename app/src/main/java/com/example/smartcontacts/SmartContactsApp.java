package com.example.smartcontacts;

import android.app.Application;

import androidx.appcompat.app.AppCompatDelegate;

import com.example.smartcontacts.repository.ContactRepository;

/**
 * Application entry point that applies the user's saved Light, Dark, or System
 * theme mode before any Activity is created.
 */
public class SmartContactsApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        ContactRepository repository = new ContactRepository(this);
        AppCompatDelegate.setDefaultNightMode(repository.getThemeMode());
    }
}
