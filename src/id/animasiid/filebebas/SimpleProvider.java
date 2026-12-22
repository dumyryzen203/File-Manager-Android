package id.animasiid.filebebas;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.nio.charset.StandardCharsets;
import android.util.Base64;

/** Membagikan file (hanya-baca) ke aplikasi lain saat pengguna menekan "Buka". */
public class SimpleProvider extends ContentProvider {

    static Uri uriFor(File file) {
        String encoded = Base64.encodeToString(
                file.getAbsolutePath().getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        return new Uri.Builder()
                .scheme(Lang.T("content"))
                .authority(Lang.T("id.animasiid.filebebas.provider"))
                .appendPath(encoded)
                .build();
    }

    static String pathFrom(Uri uri) {
        if (uri == null) return null;
        String segment = uri.getLastPathSegment();
        if (segment == null) return null;
        if (segment.startsWith(Lang.T("/"))) return segment; // format lama
        try {
            return new String(Base64.decode(segment,
                    Base64.URL_SAFE | Base64.NO_WRAP), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private File fileFrom(Uri uri) {
        String path = pathFrom(uri);
        return path == null ? null : new File(path);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File f = fileFrom(uri);
        MatrixCursor cursor = new MatrixCursor(
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        if (f != null) cursor.addRow(new Object[]{f.getName(), f.length()});
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        File f = fileFrom(uri);
        if (f == null) return Lang.T("*/*");
        String ext = MimeTypeMap.getFileExtensionFromUrl(f.getName());
        String mime = ext == null ? null
                : MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase());
        return mime == null ? Lang.T("*/*") : mime;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = fileFrom(uri);
        if (f == null || !f.isFile()) throw new FileNotFoundException(Lang.T("File tidak ditemukan"));
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
