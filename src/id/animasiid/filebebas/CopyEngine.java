package id.animasiid.filebebas;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Mesin salin untuk salin-di-background. Murni Java (tanpa Android)
 * agar bisa diuji di komputer.
 *
 * Keamanan: hasil salinan ditulis ke file sementara
 * "<nama>.filebebas-partial" di folder tujuan yang sama, di-sync ke
 * disk, baru diganti namanya menjadi nama akhir. Bila dibatalkan atau
 * gagal di tengah jalan, file sementara dihapus — folder tujuan tidak
 * pernah berisi file setengah jadi dengan nama akhir.
 */
final class CopyEngine {

    interface Progress {
        void onProgress(long doneBytes, long totalBytes);
        boolean isCancelled();
    }

    private CopyEngine() {
    }

    static long sizeOf(File f) {
        if (f == null || !f.exists()) return 0;
        if (!f.isDirectory()) return f.length();
        long total = 0;
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) total += sizeOf(k);
        }
        return total;
    }

    static File partialFor(File dest) {
        File parent = dest.getParentFile();
        String name = dest.getName() + ".filebebas-partial";
        return parent == null ? new File(name) : new File(parent, name);
    }

    /**
     * Salin src (file atau folder) ke dest. Mengembalikan true hanya
     * bila salinan utuh sudah berada di dest dengan nama akhir.
     */
    static boolean copyTree(File src, File dest, Progress progress) {
        if (src == null || dest == null || !src.exists()) return false;
        if (dest.exists()) return false;
        File partial = partialFor(dest);
        deleteRec(partial);
        long total = sizeOf(src);
        long[] done = {0};
        boolean ok = copyInto(src, partial, total, done, progress);
        if (!ok || (progress != null && progress.isCancelled())) {
            deleteRec(partial);
            return false;
        }
        if (progress != null) progress.onProgress(total, total);
        if (!partial.renameTo(dest)) {
            deleteRec(partial);
            return false;
        }
        return true;
    }

    private static boolean copyInto(File src, File dst, long total,
                                    long[] done, Progress progress) {
        if (progress != null && progress.isCancelled()) return false;
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) return false;
            File[] kids = src.listFiles();
            if (kids == null) return false;
            for (File k : kids) {
                if (!copyInto(k, new File(dst, k.getName()), total, done, progress)) {
                    return false;
                }
            }
            return true;
        }
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) return false;
        try (InputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[256 * 1024];
            int n;
            long lastReport = 0;
            while ((n = in.read(buf)) > 0) {
                if (progress != null && progress.isCancelled()) return false;
                out.write(buf, 0, n);
                done[0] += n;
                if (progress != null && done[0] - lastReport >= 1024 * 1024) {
                    lastReport = done[0];
                    progress.onProgress(done[0], total);
                }
            }
            out.flush();
            out.getFD().sync();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    static boolean deleteRec(File f) {
        if (f == null || !f.exists()) return true;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) deleteRec(k);
            }
        }
        return f.delete();
    }
}
