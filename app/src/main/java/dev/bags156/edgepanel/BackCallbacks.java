package dev.bags156.edgepanel;

import android.annotation.TargetApi;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/**
 * Back handling for Android 13 and newer. The app targets API 36, so on Android 16+ the system
 * no longer delivers the Back key; it calls registered callbacks instead.
 */
@TargetApi(33)
final class BackCallbacks {
    private final OnBackInvokedDispatcher dispatcher;
    private final OnBackInvokedCallback callback;

    private BackCallbacks(OnBackInvokedDispatcher dispatcher, Runnable action) {
        this.dispatcher = dispatcher;
        this.callback = action::run;
        dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
    }

    /** Returns null when there is no dispatcher yet (for example, a view not attached to a window). */
    static BackCallbacks register(OnBackInvokedDispatcher dispatcher, Runnable action) {
        return dispatcher == null ? null : new BackCallbacks(dispatcher, action);
    }

    void unregister() {
        try { dispatcher.unregisterOnBackInvokedCallback(callback); }
        catch (RuntimeException ignored) {
            // The window may already be gone, which removes its callbacks anyway.
        }
    }
}
