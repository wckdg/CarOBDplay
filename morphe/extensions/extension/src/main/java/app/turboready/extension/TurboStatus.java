package app.turboready.extension;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.lang.ref.WeakReference;

/**
 * Runtime part of the "TurboReady engine status" patch, merged into YouTube Music.
 *
 * The patch calls, right before each MediaSession.setMetadata(metadata) of the app:
 *     TurboStatus.onSession(session);
 *     metadata = TurboStatus.decorate(metadata);
 *
 * decorate() appends the engine text from TurboReady to the artist line. When TurboReady sends a
 * new state, the last original metadata is decorated again and set on the same session, so the
 * Android Auto card updates while the song keeps playing. No data or old data: original metadata.
 *
 * No Bluetooth, no network, no audio focus: it only listens to TurboReady's local broadcast.
 */
@SuppressWarnings("unused")
public final class TurboStatus {
    private static final String TAG = "TurboStatus";

    /** Test mode text, shown without TurboReady when the patch option "Test mode" is on. */
    private static final String TEST_TEXT = "TurboReady TEST \u2713";

    /** Text changes that are not a state or countdown change (temperature) wait at least this long. */
    private static final long MIN_TEMP_UPDATE_MS = 15_000L;

    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static boolean started;
    private static WeakReference<MediaSession> session = new WeakReference<>(null);
    private static MediaMetadata original;       // last metadata the app set
    private static MediaMetadata produced;       // last metadata we made (never decorate it twice)
    private static TurboText.Payload payload;    // last state from TurboReady
    private static String appliedEngine;         // engine text in the metadata now (null = none)
    private static String appliedState;
    private static Integer appliedCooldown;
    private static long appliedAt;               // elapsedRealtime of the last change

    private TurboStatus() {
    }

    /** Replaced by the patch to return true when the "Test mode" option is on. */
    public static boolean isTestMode() {
        return false;
    }

    /** Replaced by the patch to return true when the option "Engine text after the artist" is on. */
    public static boolean isEngineAfterArtist() {
        return false;
    }

    /** Injection point: the session the app is about to set metadata on. */
    public static void onSession(MediaSession s) {
        if (s == null) return;
        synchronized (LOCK) {
            if (session.get() != s) session = new WeakReference<>(s);
        }
        start();
    }

    /** Injection point: returns the metadata to set instead of [metadata]. Never throws. */
    public static MediaMetadata decorate(MediaMetadata metadata) {
        if (metadata == null) return null;
        try {
            synchronized (LOCK) {
                if (metadata == produced) return metadata;
                original = metadata;
                String engine = currentEngine();
                remember(engine);
                return produced = withEngine(metadata, engine);
            }
        } catch (Throwable t) {
            Log.e(TAG, "decorate failed", t);
            return metadata;
        }
    }

    // ---------------------------------------------------------------------------------------------

    /** Text to append now, or null to leave the metadata unchanged. */
    private static String currentEngine() {
        if (isTestMode()) return TEST_TEXT;
        return TurboText.engine(payload, System.currentTimeMillis());
    }

    private static void remember(String engine) {
        appliedEngine = engine;
        appliedState = payload == null ? null : payload.state;
        appliedCooldown = payload == null ? null : payload.cooldownSec;
        appliedAt = SystemClock.elapsedRealtime();
    }

    /** Copy of [m] with the engine text in the artist line (and display subtitle, if the app sets one). */
    private static MediaMetadata withEngine(MediaMetadata m, String engine) {
        if (engine == null) return m;
        MediaMetadata.Builder b = new MediaMetadata.Builder(m);
        CharSequence artist = m.getText(MediaMetadata.METADATA_KEY_ARTIST);
        b.putText(MediaMetadata.METADATA_KEY_ARTIST, TurboText.withArtist(artist, engine, !isEngineAfterArtist()));
        CharSequence subtitle = m.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        if (subtitle != null) {
            b.putText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, TurboText.withArtist(subtitle, engine, !isEngineAfterArtist()));
        }
        return b.build();
    }

    /** New state from TurboReady (main thread). Re-applies the metadata when the text should change. */
    private static void onPayload(TurboText.Payload p) {
        synchronized (LOCK) {
            payload = p;
        }
        refresh(false);
    }

    /**
     * Sets the decorated metadata again when the engine text changed.
     * State or countdown changes go out at once; temperature-only changes at most every 15 s,
     * so Android Auto does not redraw the card for every 1 °C. [force] skips the throttle.
     */
    private static void refresh(boolean force) {
        MediaSession s;
        MediaMetadata out;
        synchronized (LOCK) {
            s = session.get();
            if (s == null || original == null) return;
            String engine = currentEngine();
            if (equal(engine, appliedEngine)) return;

            String state = payload == null ? null : payload.state;
            Integer cooldown = payload == null ? null : payload.cooldownSec;
            boolean important = engine == null || appliedEngine == null
                    || !equal(state, appliedState) || !equal(cooldown, appliedCooldown);
            if (!force && !important && SystemClock.elapsedRealtime() - appliedAt < MIN_TEMP_UPDATE_MS) return;

            remember(engine);
            out = produced = withEngine(original, engine);
        }
        try {
            s.setMetadata(out);
        } catch (Throwable t) {
            Log.w(TAG, "setMetadata failed", t);
        }
        scheduleStaleCheck();
    }

    /** If TurboReady goes silent (killed, phone left the car), remove the text after MAX_AGE_MS. */
    private static final Runnable STALE_CHECK = new Runnable() {
        @Override
        public void run() {
            refresh(true);
        }
    };

    private static void scheduleStaleCheck() {
        MAIN.removeCallbacks(STALE_CHECK);
        MAIN.postDelayed(STALE_CHECK, TurboText.MAX_AGE_MS + 1_000L);
    }

    // ---------------------------------------------------------------------------------------------

    /** Registers the TurboReady receiver once, and reads the current state from its provider. */
    private static void start() {
        synchronized (LOCK) {
            if (started) return;
            started = true;
        }
        final Context ctx = appContext();
        if (ctx == null) {
            Log.w(TAG, "no application context");
            return;
        }
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                register(ctx);
            }
        });
        new Thread(new Runnable() {
            @Override
            public void run() {
                TurboText.Payload p = query(ctx);
                if (p != null) {
                    MAIN.post(new PayloadTask(p));
                }
            }
        }, "TurboStatus-query").start();
    }

    private static void register(Context ctx) {
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                final Bundle extras = intent.getExtras();
                if (extras == null) return;
                TurboText.Payload p = TurboText.read(new TurboText.Getter() {
                    @Override
                    public Object get(String key) {
                        return extras.get(key);
                    }
                });
                if (p != null) onPayload(p);
            }
        };
        IntentFilter filter = new IntentFilter(TurboText.ACTION);
        try {
            // Only senders holding TurboReady's permission (TurboReady itself) are accepted.
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(receiver, filter, TurboText.PERMISSION, MAIN, Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(receiver, filter, TurboText.PERMISSION, MAIN);
            }
            Log.i(TAG, "listening for TurboReady" + (isTestMode() ? " (test mode)" : ""));
        } catch (Throwable t) {
            Log.e(TAG, "registerReceiver failed", t);
        }
    }

    /** One row from TurboReady's provider. SecurityException = TurboReady was installed after this app. */
    private static TurboText.Payload query(Context ctx) {
        try (Cursor c = ctx.getContentResolver().query(Uri.parse(TurboText.URI), null, null, null, null)) {
            if (c == null || !c.moveToFirst()) return null;
            final Cursor row = c;
            return TurboText.read(new TurboText.Getter() {
                @Override
                public Object get(String key) {
                    int i = row.getColumnIndex(key);
                    if (i < 0 || row.isNull(i)) return null;
                    return row.getType(i) == Cursor.FIELD_TYPE_INTEGER ? (Object) row.getLong(i) : row.getString(i);
                }
            });
        } catch (SecurityException e) {
            Log.w(TAG, "no permission: install TurboReady first, then patch/install YouTube Music again");
        } catch (Throwable t) {
            Log.i(TAG, "TurboReady not available: " + t);
        }
        return null;
    }

    /** Application context without needing a context from the app's code. */
    private static Context appContext() {
        try {
            Object app = Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            return app instanceof Context ? (Context) app : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean equal(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    private static final class PayloadTask implements Runnable {
        private final TurboText.Payload p;

        PayloadTask(TurboText.Payload p) {
            this.p = p;
        }

        @Override
        public void run() {
            onPayload(p);
        }
    }
}
