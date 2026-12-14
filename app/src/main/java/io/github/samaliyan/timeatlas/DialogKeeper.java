package io.github.samaliyan.timeatlas;

import android.app.Dialog;
import android.os.Bundle;

import java.util.function.Supplier;

/**
 * Keeps the open dialog of a screen across a rotation or a theme change: its content (typed text, chosen
 * values) is saved with the screen and the screen opens it again. Each screen has one keeper.
 */
final class DialogKeeper {
    private static final String KEY = "open_dialog";
    private Dialog dialog;
    private Supplier<Bundle> state;

    /** Call right after showing a dialog; {@code state} gives "type" plus whatever is needed to reopen it. */
    <T extends Dialog> T track(T d, Supplier<Bundle> state) {
        dialog = d;
        this.state = state;
        return d;
    }

    void save(Bundle out) {
        if (dialog != null && dialog.isShowing() && state != null) {
            try {
                out.putBundle(KEY, state.get());
            } catch (RuntimeException ignored) {
                // not worth losing the screen's own state over
            }
        }
    }

    /** The dialog to reopen after the screen was rebuilt, or null. */
    static Bundle restored(Bundle saved) {
        return saved == null ? null : saved.getBundle(KEY);
    }

    /** Closes the dialog when the screen goes (avoids a leaked window); its content was saved before. */
    void close() {
        if (dialog != null && dialog.isShowing()) {
            try {
                dialog.dismiss();
            } catch (RuntimeException ignored) {
                // window already gone
            }
        }
        dialog = null;
    }

    static Bundle of(String type) {
        Bundle b = new Bundle();
        b.putString("type", type);
        return b;
    }
}
