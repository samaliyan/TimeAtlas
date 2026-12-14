package io.github.samaliyan.timeatlas;

import android.content.BroadcastReceiver;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runs a receiver's work off the main thread (reading weather files and city data can take a moment on a
 * slow phone). goAsync() keeps the receiver alive until the work is done.
 */
final class Background {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "receiver-work");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });

    private Background() { }

    static void run(BroadcastReceiver receiver, Runnable work) {
        final BroadcastReceiver.PendingResult result = receiver.goAsync();
        WORKER.execute(() -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                android.util.Log.w("TimeAtlas", "receiver work failed", e);
            } finally {
                if (result != null) result.finish();
            }
        });
    }
}
