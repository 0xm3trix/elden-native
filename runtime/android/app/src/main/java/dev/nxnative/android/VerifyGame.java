package dev.nxnative.android;

import android.app.AlertDialog;
import android.os.SystemClock;
import android.text.format.Formatter;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;

/** A read-only scan tied to the lifetime of its progress dialog. */
final class VerifyGame {
    static void beforeImport(MainActivity a, File file, Runnable add) {
        new PadFocus.Builder(a).setTitle(Tx.s(R.string.er_verify_ask))
                .setMessage(Tx.s(R.string.er_verify_before))
                .setPositiveButton(Tx.s(R.string.er_verify_continue), (d, w) -> show(a, file, add))
                .setNegativeButton(Tx.s(R.string.game_check_skip), (d, w) -> add.run())
                .setOnCancelListener(d -> releaseUnused(a, file))
                .show();
    }

    private static void releaseUnused(MainActivity a, File file) {
        if (!Nup.picked(file)) return;
        for (Game g : Game.load(a)) if (file.getPath().equals(g.gameDir)) return;
        PickedNup.forget(a, file);
    }

    static void show(MainActivity a, File file) {
        show(a, file, null);
    }

    private static void show(MainActivity a, File file, Runnable afterVerification) {
        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(a, 22);
        content.setPadding(pad, pad, pad, 0);
        TextView status = Ui.body(a, Tx.s(R.string.er_verify_index));
        content.addView(status);
        ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setIndeterminate(true);
        Ui.add(content, bar, 12);
        Ui.add(content, Ui.small(a, Tx.s(R.string.er_verify_wait)), 10);
        AlertDialog dialog = new PadFocus.Builder(a).setTitle(Tx.s(R.string.er_verify))
                .setView(content).setNegativeButton(Tx.s(R.string.common_cancel), null).show();
        dialog.setCanceledOnTouchOutside(false);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // The dialog and its dismiss listener run on the UI thread. Only a verified import
        // hands the picker permission over to the normal Add game flow.
        boolean[] continuing = {false};
        Thread worker = new Thread(() -> {
            int title;
            String detail;
            try {
                long[] last = {0};
                long count = Nup.verifyAll(file, (bytes, total, index, files) -> {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    long now = SystemClock.elapsedRealtime();
                    if (now - last[0] < 250) return;
                    last[0] = now;
                    int value = total == 0 ? 0 : (int)(1000.0 * bytes / total);
                    a.runOnUiThread(() -> {
                        if (!dialog.isShowing()) return;
                        bar.setIndeterminate(false);
                        bar.setProgress(value);
                        status.setText(Tx.s(R.string.er_verify_progress, value / 10, index, files,
                                Formatter.formatFileSize(a, bytes), Formatter.formatFileSize(a, total)));
                    });
                });
                title = R.string.er_verify_ok;
                detail = Tx.s(R.string.er_verify_ok_note, count);
            } catch (Nup.Damaged e) {
                title = R.string.er_verify_bad;
                detail = Tx.s(R.string.er_verify_bad_note, e.getMessage());
            } catch (IOException | RuntimeException e) {
                title = R.string.er_verify_failed;
                detail = Tx.s(R.string.er_verify_failed_note, e.getMessage());
            }
            if (Thread.currentThread().isInterrupted()) return;
            int result = title;
            String message = detail;
            a.runOnUiThread(() -> {
                if (!dialog.isShowing() || a.isFinishing() || a.isDestroyed()) return;
                continuing[0] = afterVerification != null && result == R.string.er_verify_ok;
                dialog.dismiss();
                if (continuing[0]) {
                    Toast.makeText(a, Tx.s(result), Toast.LENGTH_SHORT).show();
                    afterVerification.run();
                    return;
                }
                new PadFocus.Builder(a).setTitle(Tx.s(result)).setMessage(message)
                        .setPositiveButton(android.R.string.ok, null).show();
            });
        }, "verify-game");
        dialog.setOnDismissListener(d -> {
            worker.interrupt();
            if (afterVerification != null && !continuing[0]) releaseUnused(a, file);
        });
        worker.start();
    }
}
