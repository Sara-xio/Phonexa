package com.example.smartcontacts.util;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight asynchronous loader for ContactsContract photo URIs with
 * in-memory LRU caching, downsampling, and safe RecyclerView tag validation.
 */
public final class ContactPhotoLoader {

    private static final int CACHE_SIZE_BYTES = 4 * 1024 * 1024;
    private static final int TARGET_SIZE_PX = 192;

    private static final LruCache<String, Bitmap> MEMORY_CACHE =
            new LruCache<String, Bitmap>(CACHE_SIZE_BYTES) {
                @Override
                protected int sizeOf(@NonNull String key, @NonNull Bitmap value) {
                    return value.getByteCount();
                }
            };

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2);
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private ContactPhotoLoader() {
    }

    public static void evict(@Nullable String photoUriString) {
        if (!TextUtils.isEmpty(photoUriString)) {
            MEMORY_CACHE.remove(photoUriString);
        }
    }

    public static void evictAll() {
        MEMORY_CACHE.evictAll();
    }

    public static void load(
            @NonNull Context context,
            @Nullable String photoUriString,
            @NonNull ImageView photoView,
            @NonNull View fallbackInitialsView
    ) {
        if (TextUtils.isEmpty(photoUriString)) {
            photoView.setTag(null);
            photoView.setImageDrawable(null);
            photoView.setVisibility(View.GONE);
            fallbackInitialsView.setVisibility(View.VISIBLE);
            return;
        }

        photoView.setTag(photoUriString);
        Bitmap cached = MEMORY_CACHE.get(photoUriString);
        if (cached != null && !cached.isRecycled()) {
            photoView.setImageBitmap(cached);
            photoView.setVisibility(View.VISIBLE);
            fallbackInitialsView.setVisibility(View.INVISIBLE);
            return;
        }

        // Show initials while decoding in the background
        photoView.setImageDrawable(null);
        photoView.setVisibility(View.GONE);
        fallbackInitialsView.setVisibility(View.VISIBLE);

        final Context appContext = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            Bitmap decoded = decodeDownsampledBitmap(appContext.getContentResolver(), photoUriString);
            if (decoded != null) {
                MEMORY_CACHE.put(photoUriString, decoded);
            }
            MAIN_HANDLER.post(() -> {
                Object currentTag = photoView.getTag();
                if (!photoUriString.equals(currentTag)) {
                    return;
                }
                if (decoded != null) {
                    photoView.setImageBitmap(decoded);
                    photoView.setVisibility(View.VISIBLE);
                    fallbackInitialsView.setVisibility(View.INVISIBLE);
                } else {
                    photoView.setImageDrawable(null);
                    photoView.setVisibility(View.GONE);
                    fallbackInitialsView.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    @Nullable
    private static Bitmap decodeDownsampledBitmap(
            @NonNull ContentResolver resolver,
            @NonNull String uriString
    ) {
        Uri uri;
        try {
            uri = Uri.parse(uriString);
        } catch (RuntimeException ignored) {
            return null;
        }

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream boundsStream = resolver.openInputStream(uri)) {
            if (boundsStream == null) {
                return null;
            }
            BitmapFactory.decodeStream(boundsStream, null, bounds);
        } catch (IOException | SecurityException ignored) {
            return null;
        }

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight);
        try (InputStream decodeStream = resolver.openInputStream(uri)) {
            if (decodeStream == null) {
                return null;
            }
            return BitmapFactory.decodeStream(decodeStream, null, options);
        } catch (IOException | SecurityException | OutOfMemoryError ignored) {
            return null;
        }
    }

    private static int calculateInSampleSize(int rawWidth, int rawHeight) {
        int inSampleSize = 1;
        int halfHeight = rawHeight / 2;
        int halfWidth = rawWidth / 2;
        while ((halfHeight / inSampleSize) >= TARGET_SIZE_PX
                && (halfWidth / inSampleSize) >= TARGET_SIZE_PX) {
            inSampleSize *= 2;
        }
        return inSampleSize;
    }
}
