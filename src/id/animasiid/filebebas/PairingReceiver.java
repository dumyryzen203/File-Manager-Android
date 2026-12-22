package id.animasiid.filebebas;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;

/**
 * Pairing ADB lewat notifikasi: dialog kode di Pengaturan tertutup kalau
 * pengguna pindah aplikasi, jadi kode 6 digit dimasukkan lewat notifikasi
 * sambil dialog Pengaturan tetap terbuka (cara yang sama dipakai Shizuku).
 */
public class PairingReceiver extends BroadcastReceiver {

    static final String ACTION_PAIR_CODE = Lang.T("id.animasiid.filebebas.PAIR_CODE");
    private static final String KEY_CODE = Lang.T("pair_code");
    private static final String CHANNEL_ID = Lang.T("pairing");
    private static final int NOTIF_ID = 1001;

    static void showPairingNotification(Context context) {
        Lang.load(context);
        NotificationManager nm = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    Lang.T("Pairing ADB"), NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(channel);
        }
        RemoteInput remoteInput = new RemoteInput.Builder(KEY_CODE)
                .setLabel(Lang.T("Kode pairing 6 digit"))
                .build();
        Intent intent = new Intent(context, PairingReceiver.class)
                .setAction(ACTION_PAIR_CODE);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context, 0, intent, flags);
        Notification.Action action = new Notification.Action.Builder(
                android.R.drawable.ic_dialog_info, Lang.T("Masukkan kode"), pendingIntent)
                .addRemoteInput(remoteInput)
                .build();
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);
        Notification notification = builder
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(Lang.T("Pairing FileBebas dengan Wireless Debugging"))
                .setContentText(Lang.T("Buka Pengaturan > Wireless debugging > ")
                        + Lang.T("\"Pasangkan perangkat dengan kode pemasangan\", lalu ")
                        + Lang.T("masukkan kode 6 digitnya di sini. Jangan tutup dialognya."))
                .setStyle(new Notification.BigTextStyle().bigText(
                        Lang.T("Buka Pengaturan > Opsi pengembang > Wireless debugging > ")
                        + Lang.T("\"Pasangkan perangkat dengan kode pemasangan\". Dialog akan ")
                        + Lang.T("menampilkan kode 6 digit. Tarik panel notifikasi ke bawah ")
                        + Lang.T("dan masukkan kodenya di notifikasi ini, tanpa menutup dialog.")))
                .addAction(action)
                .setOngoing(true)
                .build();
        nm.notify(NOTIF_ID, notification);
    }

    private static void showResult(Context context, String title, String text,
                                   boolean openApp) {
        NotificationManager nm = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);
        builder.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true);
        if (openApp) {
            Intent launch = new Intent(context, MainActivity.class)
                    .putExtra(Lang.T("adb_connected"), true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            builder.setContentIntent(PendingIntent.getActivity(context, 1, launch, flags));
        }
        nm.notify(NOTIF_ID, builder.build());
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        Lang.load(context);
        if (!ACTION_PAIR_CODE.equals(intent.getAction())) return;
        Bundle results = RemoteInput.getResultsFromIntent(intent);
        CharSequence code = results == null ? null : results.getCharSequence(KEY_CODE);
        if (code == null || code.toString().trim().length() < 6) {
            showResult(context, Lang.T("Kode tidak lengkap"),
                    Lang.T("Masukkan kode pairing 6 digit dari dialog Wireless Debugging."), false);
            return;
        }
        final String pairingCode = code.toString().trim();
        final Context appContext = context.getApplicationContext();
        showResult(context, Lang.T("Sedang pairing…"),
                Lang.T("FileBebas sedang berpasangan dengan Wireless Debugging. ")
                        + Lang.T("Biarkan dialog kode tetap terbuka."), false);
        final PendingResult pendingResult = goAsync();
        new Thread(() -> {
            try {
                boolean paired = AdbShell.pairWithCode(appContext, pairingCode);
                if (!paired) {
                    showResult(appContext, Lang.T("Pairing gagal"),
                            Lang.T("Kode ditolak. Pastikan kode 6 digitnya benar dan dialog ")
                                    + Lang.T("masih terbuka, lalu coba lagi dari FileBebas."), false);
                    pendingResult.finish();
                    return;
                }
                boolean connected = false;
                try {
                    connected = AdbShell.autoConnect(appContext);
                } catch (Exception ignored) {
                }
                showResult(appContext, Lang.T("Pairing berhasil"),
                        connected
                                ? Lang.T("Ketuk untuk membuka FileBebas. Mode ADB Langsung ")
                                        + Lang.T("sudah aktif, Android/data bisa dibuka.")
                                : Lang.T("Pairing tersimpan. Buka FileBebas lalu tekan baris ")
                                        + Lang.T("Android/data (ADB) untuk menghubungkan."),
                        true);
                pendingResult.finish();
            } catch (Throwable t) {
                showResult(appContext, Lang.T("Pairing gagal"),
                        Lang.T("Penyebab: ") + t.getMessage()
                                + Lang.T("\nPastikan Wi-Fi menyala, Wireless Debugging aktif, ")
                                + Lang.T("dan dialog kode masih terbuka saat memasukkan kode."),
                        false);
                pendingResult.finish();
            }
        }).start();
    }
}
