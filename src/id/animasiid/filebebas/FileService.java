package id.animasiid.filebebas;

import android.content.Context;
import android.os.Process;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * UserService Shizuku: berjalan sebagai shell (uid 2000) bila Shizuku
 * dinyalakan lewat Wireless Debugging/ADB — tanpa root.
 * Shell boleh membaca/menulis /sdcard/Android/data dan /sdcard/Android/obb,
 * tetapi tetap TIDAK bisa masuk /data/data milik aplikasi lain.
 */
public class FileService extends IFileService.Stub {

    public FileService() {
    }

    // Shizuku v13 mencoba konstruktor ber-Context lebih dulu
    public FileService(Context context) {
    }

    @Override
    public String whoami() {
        return Lang.T("uid=") + Process.myUid();
    }

    @Override
    public void destroy() {
        System.exit(0);
    }

    /** Folder akar yang tidak boleh dihapus/dipindah/diganti nama. */
    private boolean isProtectedRoot(String path) {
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

    @Override
    public String[] list(String path) {
        File dir = new File(path);
        File[] files = dir.listFiles();
        if (files == null) return null;
        List<String> out = new ArrayList<>();
        for (File f : files) {
            boolean isDir = f.isDirectory();
            out.add((isDir ? Lang.T("1") : Lang.T("0")) + Lang.T("\t") + (isDir ? 0 : f.length())
                    + Lang.T("\t") + f.lastModified() + Lang.T("\t") + f.getName());
        }
        return out.toArray(new String[0]);
    }

    @Override
    public String stat(String path) {
        File f = new File(path);
        if (!f.exists()) return null;
        return Lang.T("1,") + (f.isDirectory() ? Lang.T("1") : Lang.T("0")) + Lang.T(",") + f.length() + Lang.T(",")
                + f.lastModified() + Lang.T(",") + (f.canRead() ? Lang.T("1") : Lang.T("0")) + Lang.T(",")
                + (f.canWrite() ? Lang.T("1") : Lang.T("0"));
    }

    @Override
    public boolean mkdir(String path) {
        File f = new File(path);
        return f.exists() ? f.isDirectory() : f.mkdirs();
    }

    @Override
    public boolean createFile(String path, String content) {
        File f = new File(path);
        try {
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (!f.exists() && !f.createNewFile()) return false;
            if (content != null && content.length() > 0) {
                return writeFile(path, content.getBytes(StandardCharsets.UTF_8));
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public boolean rename(String from, String to) {
        if (isProtectedRoot(from)) return false;
        File src = new File(from);
        File dst = new File(to);
        if (!src.exists() || dst.exists()) return false;
        if (src.renameTo(dst)) return true;
        // Beda filesystem: salin lalu hapus
        return copyPath(from, to) && deletePath(from);
    }

    @Override
    public boolean deletePath(String path) {
        if (isProtectedRoot(path)) return false;
        return deleteRec(new File(path));
    }

    private boolean deleteRec(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    if (!deleteRec(k)) return false;
                }
            }
        }
        return !f.exists() || f.delete();
    }

    @Override
    public boolean copyPath(String from, String to) {
        File src = new File(from);
        File dst = new File(to);
        if (!src.exists()) return false;
        // Jangan menyalin folder ke dalam dirinya sendiri
        try {
            String s = src.getCanonicalPath();
            String d = dst.getCanonicalPath();
            if (d.equals(s) || d.startsWith(s + Lang.T("/"))) return false;
        } catch (IOException ignored) {
        }
        return copyRec(src, dst);
    }

    private boolean copyRec(File src, File dst) {
        try {
            if (src.isDirectory()) {
                if (!dst.exists() && !dst.mkdirs()) return false;
                File[] kids = src.listFiles();
                if (kids == null) return false;
                for (File k : kids) {
                    if (!copyRec(k, new File(dst, k.getName()))) return false;
                }
                return true;
            }
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (InputStream in = new FileInputStream(src);
                 OutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            dst.setLastModified(src.lastModified());
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public boolean movePath(String from, String to) {
        if (isProtectedRoot(from)) return false;
        return rename(from, to);
    }

    @Override
    public byte[] readFile(String path, int maxBytes) {
        File f = new File(path);
        if (!f.isFile() || f.length() > maxBytes) return null;
        try (InputStream in = new FileInputStream(f)) {
            byte[] data = new byte[(int) f.length()];
            int off = 0;
            int n;
            while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) {
                off += n;
            }
            return data;
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public boolean writeFile(String path, byte[] data) {
        File f = new File(path);
        try {
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (OutputStream out = new FileOutputStream(f)) {
                if (data != null) out.write(data);
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
