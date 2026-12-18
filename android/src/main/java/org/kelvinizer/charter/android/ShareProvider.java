package org.kelvinizer.charter.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * 分享用的文件出口（Kelvin 2026-12-17：「分享至QQ/微信」）：把应用文件夹 share/ 里打好的 zip 只读地交给分享到的应用。
 * Hands the zips in the app's {@code share/} folder (written by the editor's 分享) to the app a share goes to, read
 * only and by file name, so QQ / 微信 can read a file in the app's own folder.
 */
public final class ShareProvider extends ContentProvider {
    static final String AUTHORITY = "org.kelvinizer.charter.share";

    /** @return the address a share passes on for {@code zip} (a file in the share folder) */
    static Uri uriFor(File zip) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(zip.getName()).build();
    }

    private File fileOf(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        File home = getContext().getExternalFilesDir(null);
        if (home == null) home = getContext().getFilesDir();
        File f = name == null ? null : new File(new File(home, "share"), name);
        if (f == null || name.contains("/") || name.startsWith(".") || !f.isFile()) {
            throw new FileNotFoundException(String.valueOf(uri));
        }
        return f;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(fileOf(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        File f;
        try {
            f = fileOf(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] cols = projection != null ? projection
            : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = f.getName();
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.length();
        }
        c.addRow(row);
        return c;
    }

    @Override
    public String getType(Uri uri) {
        return "application/zip";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException("read only");
    }
}
