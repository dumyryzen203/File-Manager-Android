package id.animasiid.filebebas;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Layanan salin di background (foreground service).
 *
 * Penyalinan berjalan di layanan ini, bukan di layar aplikasi, jadi
 * pengguna bebas berpindah folder, membuka aplikasi lain, atau
 * mematikan layar: proses tetap berjalan aman dengan notifikasi
 * progres dan tombol Batal. Hasil ditulis ke file sementara dulu
 * (lihat CopyEngine) sehingga tidak ada file setengah jadi.
 */
public class CopyService extends Service {

    static final String ACTION_DONE = "id.animasiid.filebebas.COPY_DONE";
    private static final String ACTION_CANCEL = "id.animasiid.filebebas.COPY_CANCEL";
    private static final String CHANNEL_ID = "filebebas-copy";
    private static final int NOTIF_ID = 4201;
    private static final int NOTIF_DONE_ID = 4202;

    private static class Job {
        List<String> srcs;
        List<String> dests;
        long totalBytes;
        boolean privileged;
        String label;
    }

    private final LinkedBlockingQueue<Job> queue = new LinkedBlockingQueue<>();
    private volatile boolean cancelled;
    private volatile boolean workerRunning;
    private PowerManager.WakeLock wakeLock;

    static void start(Context context, List<String> srcs, List<String> dests,
                      long totalBytes, boolean privileged, String label) {
        Intent intent = new Intent(context, CopyService.class);
        intent.putStringArrayListExtra("srcs", new ArrayList<>(srcs));
        intent.putStringArrayListExtra("dests", new ArrayList<>(dests));
        intent.putExtra("total", totalBytes);
        intent.putExtra("privileged", privileged);
        intent.putExtra("label", label);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ensureChannel();
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            cancelled = true;
            return START_NOT_STICKY;
        }
        Job job = new Job();
        job.srcs = intent == null ? null : intent.getStringArrayListExtra("srcs");
        job.dests = intent == null ? null : intent.getStringArrayListExtra("dests");
        job.totalBytes = intent == null ? 0 : intent.getLongExtra("total", 0);
        job.privileged = intent != null && intent.getBooleanExtra("privileged", false);
        job.label = intent == null ? "" : intent.getStringExtra("label");
        if (job.label == null) job.label = "";
        if (job.srcs == null || job.dests == null || job.srcs.isEmpty()
                || job.srcs.size() != job.dests.size()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        queue.add(job);
        // Foreground segera agar Android tidak membunuh layanan.
        startForegroundWith(progressNotification(job.label, 0, job.totalBytes, true));
        if (!workerRunning) {
            workerRunning = true;
            new Thread(this::runQueue, "filebebas-copy").start();
        }
        return START_NOT_STICKY;
    }

    private void runQueue() {
        acquireWakeLock();
        try {
            Job job;
            while ((job = queue.poll()) != null) {
                cancelled = false;
                runJob(job);
            }
        } finally {
            releaseWakeLock();
            workerRunning = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void runJob(Job job) {
        boolean ok = true;
        long doneBefore = 0;
        for (int i = 0; i < job.srcs.size() && ok; i++) {
            if (cancelled) {
                ok = false;
                break;
            }
            String src = job.srcs.get(i);
            String dest = job.dests.get(i);
            String name = new File(dest).getName();
            if (job.privileged) {
                ok = copyPrivileged(src, dest, name, job);
                doneBefore += Math.max(0, job.totalBytes / Math.max(1, job.srcs.size()));
            } else {
                final long base = doneBefore;
                final long total = job.totalBytes;
                ok = CopyEngine.copyTree(new File(src), new File(dest),
                        new CopyEngine.Progress() {
                            @Override
                            public void onProgress(long done, long fileTotal) {
                                notifyProgress(name, base + done, total);
                            }

                            @Override
                            public boolean isCancelled() {
                                return cancelled;
                            }
                        });
                doneBefore += CopyEngine.sizeOf(new File(src));
            }
        }
        boolean wasCancelled = cancelled;
        notifyFinished(job.label, ok && !wasCancelled, wasCancelled);
        Intent done = new Intent(ACTION_DONE);
        done.setPackage(getPackageName());
        done.putExtra("ok", ok && !wasCancelled);
        done.putExtra("cancelled", wasCancelled);
        done.putExtra("label", job.label);
        sendBroadcast(done);
    }

    /** Salin folder terbatas lewat ADB: ke nama sementara dulu, lalu
     *  ganti nama. Pembatalan berlaku setelah perintah cp selesai,
     *  lalu hasil sementaranya dihapus. */
    private boolean copyPrivileged(String src, String dest, String name, Job job) {
        notifyProgress(name, 0, 0);
        String partial = dest + ".filebebas-partial";
        AdbShell.deletePath(this, partial);
        boolean ok = AdbShell.copyPath(this, src, partial);
        if (ok && !cancelled) {
            ok = AdbShell.rename(this, partial, dest);
        }
        if (!ok || cancelled) {
            AdbShell.deletePath(this, partial);
            return false;
        }
        return true;
    }

    // -------------------------------------------------------- Notifikasi

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null || nm.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                Lang.T("Penyalinan FileBebas"), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(Lang.T("Progres salin di background"));
        nm.createNotificationChannel(channel);
    }

    private Notification progressNotification(String name, long done, long total,
                                              boolean indeterminate) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent cancel = new Intent(this, CopyService.class);
        cancel.setAction(ACTION_CANCEL);
        PendingIntent cancelPi = PendingIntent.getService(this, 1, cancel,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        int pct = total > 0 ? (int) Math.min(100, done * 100 / total) : 0;
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(Lang.T("Menyalin di background: ") + name)
                .setContentText(indeterminate || total <= 0
                        ? Lang.T("Sedang menyalin…")
                        : pct + "% • " + formatBytes(done) + " / " + formatBytes(total))
                .setProgress(100, pct, indeterminate || total <= 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openPi)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                        Lang.T("Batal"), cancelPi)
                .build();
    }

    private void notifyProgress(String name, long done, long total) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIF_ID, progressNotification(name, done, total, false));
        }
    }

    private void notifyFinished(String label, boolean ok, boolean wasCancelled) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        String title = wasCancelled
                ? Lang.T("Penyalinan dibatalkan")
                : ok ? Lang.T("Penyalinan selesai") : Lang.T("Penyalinan gagal");
        nm.notify(NOTIF_DONE_ID, b
                .setSmallIcon(ok ? android.R.drawable.stat_sys_download_done
                        : android.R.drawable.stat_notify_error)
                .setContentTitle(title)
                .setContentText(label)
                .setAutoCancel(true)
                .setContentIntent(openPi)
                .build());
    }

    private void startForegroundWith(Notification notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_ID, notification);
        }
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = getSystemService(PowerManager.class);
            if (pm == null) return;
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                    "FileBebas:copy");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(6 * 60 * 60 * 1000L);
        } catch (Exception ignored) {
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {
        }
        wakeLock = null;
    }

    private static String formatBytes(long bytes) {
        if (bytes >= 1024L * 1024 * 1024) {
            return String.format(java.util.Locale.US, "%.2f GB",
                    bytes / (1024.0 * 1024 * 1024));
        }
        if (bytes >= 1024L * 1024) {
            return String.format(java.util.Locale.US, "%.0f MB",
                    bytes / (1024.0 * 1024));
        }
        if (bytes >= 1024) {
            return String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0);
        }
        return bytes + " B";
    }
}
