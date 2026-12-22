package id.animasiid.filebebas;

import android.content.Context;
import android.os.Build;
import android.util.Base64;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbPairingRequiredException;
import io.github.muntashirakon.adb.AdbStream;
import io.github.muntashirakon.adb.android.AdbMdns;

/**
 * Mode ADB Langsung: FileBebas membawa klien ADB sendiri (libadb-android,
 * Apache-2.0) dan berpasangan dengan Wireless Debugging HP ini sendiri.
 * Tidak perlu aplikasi Shizuku dan tidak perlu komputer.
 *
 * Yang tetap wajib (aturan Android, tidak bisa di-bypass aplikasi mana pun):
 * pengguna menyalakan Wireless Debugging dan memasukkan kode pairing
 * 6 digit sekali. Setelah itu kunci FileBebas dipercaya adbd dan koneksi
 * berikutnya otomatis. Perintah berjalan sebagai shell (uid 2000), sama
 * seperti `adb shell` dari komputer: bisa Android/data & Android/obb,
 * tetap tidak bisa /data/data aplikasi lain.
 */
final class AdbShell {

    private AdbShell() {
    }

    static class PairingRequired extends Exception {
        PairingRequired() {
            super(Lang.T("Belum pairing"));
        }
    }

    private static class Manager extends AbsAdbConnectionManager {
        private final PrivateKey privateKey;
        private final Certificate certificate;

        Manager(Context context) throws Exception {
            File dir = new File(context.getFilesDir(), Lang.T("adb"));
            if (!dir.exists()) dir.mkdirs();
            File keyFile = new File(dir, Lang.T("key.pkcs8"));
            File certFile = new File(dir, Lang.T("cert.der"));
            if (keyFile.isFile() && certFile.isFile()) {
                byte[] keyBytes = readFileBytes(keyFile);
                privateKey = KeyFactory.getInstance(Lang.T("RSA"))
                        .generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
                certificate = CertificateFactory.getInstance(Lang.T("X.509"))
                        .generateCertificate(new ByteArrayInputStream(readFileBytes(certFile)));
            } else {
                // PENTING: Android sudah punya provider bernama "BC" (versi
                // terpangkas tanpa SHA256withRSA). Memakai nama "BC" akan
                // mengambil provider bawaan itu dan gagal dengan
                // "no such algorithm: SHA256WITHRSA for provider BC".
                // Jadi pakai instance BouncyCastle lengkap secara langsung.
                BouncyCastleProvider bcProvider = new BouncyCastleProvider();
                KeyPairGenerator generator = KeyPairGenerator.getInstance(Lang.T("RSA"));
                generator.initialize(2048);
                KeyPair keyPair = generator.generateKeyPair();
                privateKey = keyPair.getPrivate();
                X500Name name = new X500Name(Lang.T("CN=FileBebas"));
                Date notBefore = new Date(System.currentTimeMillis() - 86400000L);
                Date notAfter = new Date(System.currentTimeMillis()
                        + 10L * 365 * 86400000L);
                X509CertificateHolder holder = new JcaX509v3CertificateBuilder(
                        name, BigInteger.valueOf(System.currentTimeMillis()),
                        notBefore, notAfter, name, keyPair.getPublic())
                        .build(new JcaContentSignerBuilder(Lang.T("SHA256withRSA"))
                                .setProvider(bcProvider)
                                .build(privateKey));
                certificate = new JcaX509CertificateConverter()
                        .setProvider(bcProvider)
                        .getCertificate(holder);
                writeFileBytes(keyFile, privateKey.getEncoded());
                writeFileBytes(certFile, certificate.getEncoded());
            }
            setApi(Build.VERSION.SDK_INT);
            setTimeout(20, TimeUnit.SECONDS);
        }

        @Override
        protected PrivateKey getPrivateKey() {
            return privateKey;
        }

        @Override
        protected Certificate getCertificate() {
            return certificate;
        }

        @Override
        protected String getDeviceName() {
            return Lang.T("FileBebas");
        }
    }

    private static Manager manager;

    private static synchronized Manager manager(Context context) throws Exception {
        if (manager == null) manager = new Manager(context.getApplicationContext());
        return manager;
    }

    static boolean isConnected() {
        try {
            return manager != null && manager.isConnected();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Hubungkan otomatis (mDNS) memakai kunci yang sudah pairing. */
    static boolean autoConnect(Context context) throws Exception {
        Manager m = manager(context);
        if (m.isConnected()) return true;
        try {
            return m.autoConnect(context.getApplicationContext(), 10000);
        } catch (AdbPairingRequiredException e) {
            throw new PairingRequired();
        }
    }

    static boolean connectPort(Context context, int port) throws Exception {
        Manager m = manager(context);
        if (m.isConnected()) return true;
        try {
            return m.connect(Lang.T("127.0.0.1"), port);
        } catch (AdbPairingRequiredException e) {
            throw new PairingRequired();
        }
    }

    /**
     * Pairing dengan kode 6 digit. Port pairing dicari otomatis lewat mDNS
     * (dialog "Pair device with pairing code" harus sedang terbuka).
     */
    static boolean pairWithCode(Context context, String code) throws Exception {
        int[] hostPort = discoverPairingDaemon(context, 30000);
        if (hostPort == null) {
            throw new IOException(Lang.T("Port pairing tidak ditemukan. Pastikan dialog ")
                    + Lang.T("\"Pasangkan perangkat dengan kode pemasangan\" masih terbuka ")
                    + Lang.T("dan Wi-Fi menyala."));
        }
        return pair(context, hostPort[0], code);
    }

    static boolean pair(Context context, int pairingPort, String code) throws Exception {
        Manager m = manager(context);
        boolean paired = m.pair(Lang.T("127.0.0.1"), pairingPort, code.trim());
        if (paired) {
            context.getSharedPreferences(Lang.T("filebebas"), Context.MODE_PRIVATE).edit()
                    .putBoolean(Lang.T("adb_paired"), true).apply();
        }
        return paired;
    }

    static boolean wasPaired(Context context) {
        return context.getSharedPreferences(Lang.T("filebebas"), Context.MODE_PRIVATE)
                .getBoolean(Lang.T("adb_paired"), false);
    }

    /** Cari port pairing lewat mDNS; hasil {port} atau null. */
    private static int[] discoverPairingDaemon(Context context, long timeoutMs)
            throws InterruptedException {
        AtomicInteger foundPort = new AtomicInteger(-1);
        AtomicReference<String> foundHost = new AtomicReference<>(null);
        CountDownLatch latch = new CountDownLatch(1);
        AdbMdns mdns = new AdbMdns(context.getApplicationContext(),
                AdbMdns.SERVICE_TYPE_TLS_PAIRING, (InetAddress host, int port) -> {
            foundHost.set(host.getHostAddress());
            foundPort.set(port);
            latch.countDown();
        });
        mdns.start();
        try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } finally {
            mdns.stop();
        }
        return foundPort.get() > 0 ? new int[]{foundPort.get()} : null;
    }

    // ------------------------------------------------------------ Shell

    static class Result {
        String output = Lang.T("");
        int exitCode = -1;

        boolean ok() {
            return exitCode == 0;
        }
    }

    static Result shell(Context context, String command) throws Exception {
        Manager m = manager(context);
        if (!m.isConnected()) {
            if (!autoConnect(context)) throw new IOException(Lang.T("ADB belum terhubung."));
        }
        String full = command + Lang.T("; echo __FB_EXIT__$?");
        try (AdbStream stream = m.openStream(Lang.T("shell:") + full);
             InputStream in = stream.openInputStream()) {
            ByteArrayOutputStreamCompat out = new ByteArrayOutputStreamCompat();
            byte[] buf = new byte[16 * 1024];
            try {
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } catch (IOException e) {
                // libadb-android melempar "Stream closed." saat perintah
                // selesai dan semua output sudah terkirim, alih-alih
                // mengembalikan -1. Itu akhir data yang normal.
                if (e.getMessage() == null
                        || !e.getMessage().startsWith(Lang.T("Stream closed"))) {
                    throw e;
                }
            }
            String text = new String(out.toByteArray(), StandardCharsets.UTF_8)
                    .replace(Lang.T("\r\n"), Lang.T("\n")).replace(Lang.T("\r"), Lang.T("\n"));
            Result result = new Result();
            int marker = text.lastIndexOf(Lang.T("__FB_EXIT__"));
            if (marker >= 0) {
                String tail = text.substring(marker + Lang.T("__FB_EXIT__").length()).trim();
                try {
                    result.exitCode = Integer.parseInt(tail.split(Lang.T("\\s+"))[0]);
                } catch (Exception ignored) {
                }
                result.output = text.substring(0, marker);
            } else {
                result.output = text;
            }
            return result;
        }
    }

    // ByteArrayOutputStream tanpa checked exception tambahan
    private static class ByteArrayOutputStreamCompat extends java.io.ByteArrayOutputStream {
    }

    static boolean shellOk(Context context, String command) {
        try {
            return shell(context, command).ok();
        } catch (Exception e) {
            return false;
        }
    }

    static String quote(String path) {
        return Lang.T("'") + path.replace(Lang.T("'"), Lang.T("'\\''")) + Lang.T("'");
    }

    static boolean isProtectedRoot(String path) {
        if (path == null) return true;
        String p = path;
        while (p.length() > 1 && p.endsWith(Lang.T("/"))) p = p.substring(0, p.length() - 1);
        return p.equals(Lang.T("/")) || p.equals(Lang.T("/storage")) || p.equals(Lang.T("/storage/emulated"))
                || p.equals(Lang.T("/storage/emulated/0")) || p.equals(Lang.T("/sdcard"))
                || p.equals(Lang.T("/storage/emulated/0/Android"))
                || p.equals(Lang.T("/storage/emulated/0/Android/data"))
                || p.equals(Lang.T("/storage/emulated/0/Android/obb"))
                || p.equals(Lang.T("/system")) || p.equals(Lang.T("/data")) || p.equals(Lang.T("/data/data"))
                || p.equals(Lang.T("/data/user")) || p.equals(Lang.T("/data/user/0"));
    }

    /** Format sama seperti FileService.list: isDir \t ukuran \t waktuUbah \t nama */
    static String[] list(Context context, String path) throws Exception {
        // Satu perintah stat untuk SEMUA isi folder. Cara lama menjalankan
        // stat dua kali per file (ratusan proses di Android/data) sehingga
        // folder terasa sangat lambat dibuka.
        String script = Lang.T("cd -- ") + quote(path) + Lang.T(" 2>/dev/null || exit 1; ")
                + Lang.T("stat -L -c '%f\t%s\t%Y\t%n' -- * .[!.]* ..?* 2>/dev/null; ")
                + Lang.T("for f in * .[!.]* ..?*; do [ -d \"$f\" ] || continue; c=0; ")
                + Lang.T("for x in \"$f\"/* \"$f\"/.[!.]*; do ")
                + Lang.T("[ -e \"$x\" ] || [ -L \"$x\" ] && c=$((c+1)); done; ")
                + Lang.T("printf 'COUNT\t%s\t%s\n' \"$c\" \"$f\"; done; true");
        Result r = shell(context, script);
        if (!r.ok()) return null;
        java.util.Map<String, String> counts = new java.util.HashMap<>();
        List<String> statLines = new ArrayList<>();
        for (String line : r.output.split(Lang.T("\n"))) {
            if (line.startsWith(Lang.T("COUNT\t"))) {
                String[] cp = line.split(Lang.T("\t"), 3);
                if (cp.length == 3) counts.put(cp[2], cp[1]);
            } else if (!line.trim().isEmpty()) {
                statLines.add(line);
            }
        }
        List<String> lines = new ArrayList<>();
        for (String line : statLines) {
            String[] parts = line.split(Lang.T("\t"), 4);
            if (parts.length < 4) continue;
            int mode;
            try {
                mode = Integer.parseInt(parts[0].trim(), 16);
            } catch (NumberFormatException e) {
                continue;
            }
            boolean isDir = (mode & 0xF000) == 0x4000;
            lines.add((isDir ? Lang.T("1") : Lang.T("0")) + Lang.T("\t") + parts[1] + Lang.T("\t")
                    + parts[2] + Lang.T("\t") + parts[3] + Lang.T("\t")
                    + counts.getOrDefault(parts[3], Lang.T("-1")));
        }
        return lines.toArray(new String[0]);
    }

    static boolean mkdir(Context context, String path) {
        return shellOk(context, Lang.T("mkdir -p -- ") + quote(path));
    }

    static boolean createFile(Context context, String path, String content) {
        byte[] bytes = content == null ? new byte[0]
                : content.getBytes(StandardCharsets.UTF_8);
        return writeBytes(context, path, bytes);
    }

    static boolean writeBytes(Context context, String path, byte[] data) {
        try {
            String parent = new File(path).getParent();
            if (parent != null) shellOk(context, Lang.T("mkdir -p -- ") + quote(parent));
            String b64 = Base64.encodeToString(data, Base64.NO_WRAP);
            if (b64.isEmpty()) {
                return shellOk(context, Lang.T(": > ") + quote(path));
            }
            // Tulis per potongan agar perintah shell tidak terlalu panjang
            int chunk = 32768;
            for (int i = 0; i < b64.length(); i += chunk) {
                String part = b64.substring(i, Math.min(b64.length(), i + chunk));
                String redirect = i == 0 ? Lang.T(" > ") : Lang.T(" >> ");
                boolean ok = shellOk(context, Lang.T("printf %s ") + quote(part)
                        + Lang.T(" | base64 -d") + redirect + quote(path));
                if (!ok) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static byte[] readBytes(Context context, String path, int maxBytes) {
        try {
            Result size = shell(context,
                    Lang.T("stat -c %s -- ") + quote(path) + Lang.T(" 2>/dev/null"));
            if (!size.ok()) return null;
            long len = Long.parseLong(size.output.trim());
            if (len > maxBytes) return null;
            Result r = shell(context, Lang.T("base64 -- ") + quote(path));
            if (!r.ok()) return null;
            String b64 = r.output.replaceAll(Lang.T("\\s+"), Lang.T(""));
            return Base64.decode(b64, Base64.DEFAULT);
        } catch (Exception e) {
            return null;
        }
    }

    static boolean rename(Context context, String from, String to) {
        if (isProtectedRoot(from)) return false;
        return shellOk(context, Lang.T("mv -- ") + quote(from) + Lang.T(" ") + quote(to));
    }

    static boolean deletePath(Context context, String path) {
        if (isProtectedRoot(path)) return false;
        return shellOk(context, Lang.T("rm -rf -- ") + quote(path));
    }

    static boolean copyPath(Context context, String from, String to) {
        if (to.equals(from) || to.startsWith(from + Lang.T("/"))) return false;
        String parent = new File(to).getParent();
        String cmd = (parent == null ? Lang.T("") : Lang.T("mkdir -p -- ") + quote(parent) + Lang.T(" && "))
                + Lang.T("cp -r -- ") + quote(from) + Lang.T(" ") + quote(to);
        return shellOk(context, cmd);
    }

    static boolean movePath(Context context, String from, String to) {
        if (isProtectedRoot(from)) return false;
        if (to.equals(from) || to.startsWith(from + Lang.T("/"))) return false;
        String parent = new File(to).getParent();
        String cmd = (parent == null ? Lang.T("") : Lang.T("mkdir -p -- ") + quote(parent) + Lang.T(" && "))
                + Lang.T("mv -- ") + quote(from) + Lang.T(" ") + quote(to);
        return shellOk(context, cmd);
    }

    private static byte[] readFileBytes(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static void writeFileBytes(File file, byte[] data) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(data);
        }
    }
}
