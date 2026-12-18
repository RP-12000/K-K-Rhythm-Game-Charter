package org.kelvinizer.charter.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import java.io.File;
import java.io.FileNotFoundException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 同设备同步到游戏（Kelvin 2026-12-17：「制谱器的改动同步到游戏，单曲里能玩，新导入的曲子默认在单曲」）：把制谱器在这台设备上
 * 改过的歌（edited.txt）和不是 APK 带来的歌（导入、新建）交给同一把钥匙签名的游戏，只读。
 * Offers the game on the same device (signed with the same key) the songs changed here ({@code edited.txt}) and the
 * songs that did not come with the APK (imported or new), read only: {@code files} lists every file of them
 * ({@code path} = {@code <song>/<file>}, {@code size}, {@code mtime}); {@code file/<song>/<file>} opens one.
 */
public final class SongsProvider extends ContentProvider {
    static final String AUTHORITY = "org.kelvinizer.charter.songs";

    private File home() {
        File h = getContext().getExternalFilesDir(null);
        return h != null ? h : getContext().getFilesDir();
    }

    /** Only an app signed like this one (the game) may read. */
    private void check() {
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid()) return;
        if (getContext().getPackageManager().checkSignatures(Process.myUid(), uid) != PackageManager.SIGNATURE_MATCH) {
            throw new SecurityException("not signed like the Charter");
        }
    }

    /** @return the song folders to offer */
    private Set<String> offered() {
        File charts = new File(home(), "Charts");
        Set<String> seeded = lines(new File(home(), "seeded.txt")), edited = lines(new File(home(), "edited.txt"));
        Set<String> out = new HashSet<>();
        File[] dirs = charts.listFiles();
        if (dirs == null) return out;
        for (File d : dirs) {
            if (!d.isDirectory()) continue;
            if (edited.contains(d.getName()) || !seeded.contains("Charts/" + d.getName())) out.add(d.getName());
        }
        return out;
    }

    private static Set<String> lines(File f) {
        Set<String> out = new HashSet<>();
        try {
            List<String> all = Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
            for (String l : all) if (!l.trim().isEmpty()) out.add(l.trim());
        } catch (Exception ignored) {
            // no such file yet
        }
        return out;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        check();
        MatrixCursor c = new MatrixCursor(new String[]{"path", "size", "mtime"});
        File charts = new File(home(), "Charts");
        for (String id : offered()) add(c, new File(charts, id), id);
        return c;
    }

    private static void add(MatrixCursor c, File dir, String rel) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) add(c, f, rel + "/" + f.getName());
            else c.addRow(new Object[]{rel + "/" + f.getName(), f.length(), f.lastModified()});
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        check();
        List<String> seg = uri.getPathSegments();
        if (seg.size() < 3 || !"file".equals(seg.get(0)) || !offered().contains(seg.get(1))) {
            throw new FileNotFoundException(String.valueOf(uri));
        }
        File f = new File(home(), "Charts");
        for (String s : seg.subList(1, seg.size())) {
            if (s.isEmpty() || s.equals("..") || s.equals(".")) throw new FileNotFoundException(String.valueOf(uri));
            f = new File(f, s);
        }
        if (!f.isFile()) throw new FileNotFoundException(String.valueOf(uri));
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/octet-stream";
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
