package org.kelvinizer.charter;

import org.kelvinizer.library.Difficulty;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 导入外部谱面：把一个 zip 或一个文件夹里的歌曲文件夹（音乐、谱面 json、曲绘等）复制进一个 Charts 文件夹。
 * zip 或文件夹里凡是直接放着 Shallow/Medium/Deep/Abyss.json（或旧名 Surface.json）的文件夹都算一首歌；
 * 谱面直接放在最外层时，用 zip 或文件夹的名字当歌名。制谱器曲库的「导入谱面」用它。
 *
 * <p>Imports outside charts (Kelvin 2026-12-13): copies the song folders of a zip or a folder into a Charts
 * folder. Every folder that directly holds a chart file (Shallow/Medium/Deep/Abyss.json, or the old
 * Surface.json naming) is one song; charts at the top level take the zip's or folder's own name. Only the
 * files of a song folder are copied (not its subfolders). Used by the library's 导入谱面 button. Chart formats
 * are not checked here: the Charter reads every format it knows when the song is opened.
 */
public final class ChartPackImporter {
    /** Largest file taken out of a zip (a guard against broken or hostile archives). */
    private static final long MAX_ENTRY = 512L << 20;
    /** How deep song folders are looked for below the top of a pack. */
    private static final int MAX_DEPTH = 4;

    /** What an import did. */
    public static final class Result {
        /** Folder names of the imported songs, in the Charts folder. */
        public final List<String> songs = new ArrayList<>();
        /** Folder names that were already there and were overwritten file by file. */
        public final List<String> replaced = new ArrayList<>();
        /** Imported songs without a music file (they are listed but cannot be played). */
        public final List<String> noMusic = new ArrayList<>();
    }

    private ChartPackImporter() {
    }

    /**
     * Imports a zip read from {@code in} (closed here). The zip is unpacked into a temporary folder first.
     *
     * @param name     the zip's file name (its name without {@code .zip} names a song whose charts sit at the top)
     * @param charts   the Charts folder to copy into (made when missing)
     * @param replace  true: a song folder that exists is overwritten file by file; false: the new one is
     *                 named {@code "name 2"}, {@code "name 3"}…
     * @param reserved folder names that must not be used (e.g. the game's built-in songs), or null
     */
    public static Result importZip(InputStream in, String name, File charts, boolean replace,
                                   Collection<String> reserved) throws IOException {
        File tmp = File.createTempFile("kk-import", ".zip");
        File dir = new File(tmp.getPath() + ".d");
        try {
            try (InputStream src = in; OutputStream out = new FileOutputStream(tmp)) {
                copy(src, out);
            }
            unpack(tmp, dir);
            return importFolder(dir, stripZip(name), charts, replace, reserved);
        } finally {
            deleteTree(dir);
            if (!tmp.delete()) tmp.deleteOnExit();
        }
    }

    /**
     * Imports the song folders found in {@code src} (the folder itself when it holds charts).
     *
     * @param topName the song name for charts at the top of {@code src} (null: the folder's name)
     */
    public static Result importFolder(File src, String topName, File charts, boolean replace,
                                      Collection<String> reserved) throws IOException {
        List<File> found = new ArrayList<>();
        findSongs(src, 0, found);
        if (found.isEmpty()) {
            throw new IOException("no chart (Shallow / Medium / Deep / Abyss.json) in " + src.getName());
        }
        if (!charts.isDirectory() && !charts.mkdirs()) throw new IOException("cannot make " + charts);
        Result r = new Result();
        for (File song : found) {
            String id = clean(song.equals(src) ? (topName != null ? topName : src.getName()) : song.getName());
            String target = id;
            File dest = new File(charts, target);
            for (int n = 2; reserved != null && reserved.contains(target) || !replace && dest.exists()
                || r.songs.contains(target); n++) {
                target = id + " " + n;
                dest = new File(charts, target);
            }
            if (dest.exists()) r.replaced.add(target);
            if (!dest.isDirectory() && !dest.mkdirs()) throw new IOException("cannot make " + dest);
            boolean music = false;
            File[] files = song.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (!f.isFile() || f.getName().startsWith(".")) continue;
                try (InputStream i = new FileInputStream(f); OutputStream o = new FileOutputStream(new File(dest,
                    f.getName()))) {
                    copy(i, o);
                }
                String lower = f.getName().toLowerCase(Locale.ROOT);
                music |= (lower.endsWith(".mp3") || lower.endsWith(".ogg") || lower.endsWith(".wav"))
                    && !lower.startsWith("result.") && !lower.startsWith("hit");
            }
            r.songs.add(target);
            if (!music) r.noMusic.add(target);
        }
        return r;
    }

    /** @return true when {@code dir} directly holds a chart file of any naming */
    public static boolean holdsCharts(File dir) {
        String[] names = dir.list();
        if (names == null) return false;
        for (String n : names) {
            for (Difficulty d : Difficulty.values()) {
                if (n.equalsIgnoreCase(d.fileName()) || n.equalsIgnoreCase(d.oldFileName())) return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ helpers

    /** Unpacks {@code zip} into {@code dir}, its names in UTF-8 or GBK. */
    static void unpack(File zip, File dir) throws IOException {
        try {
            unzip(zip, dir, null);
        } catch (IllegalArgumentException e) {
            // names that are not UTF-8: zips made by Windows' own "send to compressed folder" use GBK there
            deleteTree(dir);
            unzip(zip, dir, Charset.forName("GBK"));
        }
    }

    static void findSongs(File dir, int depth, List<File> out) {
        if (holdsCharts(dir)) {
            out.add(dir);
            return;
        }
        if (depth >= MAX_DEPTH) return;
        File[] subs = dir.listFiles();
        if (subs == null) return;
        Arrays.sort(subs);
        for (File s : subs) {
            if (s.isDirectory() && !s.getName().startsWith(".") && !s.getName().equals("__MACOSX")) {
                findSongs(s, depth + 1, out);
            }
        }
    }

    /** Unpacks {@code zip} into {@code dir}; entries that would land outside it are skipped. */
    private static void unzip(File zip, File dir, Charset cs) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot make " + dir);
        String root = dir.getCanonicalPath() + File.separator;
        try (InputStream fin = new FileInputStream(zip);
             ZipInputStream z = cs == null ? new ZipInputStream(fin) : new ZipInputStream(fin, cs)) {
            byte[] buf = new byte[1 << 16];
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                // UTF-8 that does not decode comes back with U+FFFD: unpack again as GBK
                if (cs == null && e.getName().indexOf('\uFFFD') >= 0) throw new IllegalArgumentException("not UTF-8");
                File f = new File(dir, e.getName().replace('\\', '/'));
                if (!f.getCanonicalPath().startsWith(root)) continue;
                if (e.isDirectory()) {
                    f.mkdirs();
                    continue;
                }
                File parent = f.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) continue;
                long total = 0;
                try (OutputStream o = new FileOutputStream(f)) {
                    for (int n; (n = z.read(buf)) > 0; ) {
                        total += n;
                        if (total > MAX_ENTRY) throw new IOException(e.getName() + " is too large");
                        o.write(buf, 0, n);
                    }
                }
            }
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[1 << 16];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
    }

    /** Deletes a temporary tree made by this class (never anything in a Charts folder). */
    static void deleteTree(File f) {
        File[] subs = f.listFiles();
        if (subs != null) for (File s : subs) deleteTree(s);
        if (f.exists() && !f.delete()) f.deleteOnExit();
    }

    private static String stripZip(String name) {
        if (name == null) return null;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        String n = name.substring(slash + 1);
        return n.toLowerCase(Locale.ROOT).endsWith(".zip") ? n.substring(0, n.length() - 4) : n;
    }

    /** A folder name every platform accepts. */
    private static String clean(String id) {
        String c = id == null ? "" : id.replaceAll("[\\\\/:*?\"<>|]", "").trim();
        while (c.endsWith(".")) c = c.substring(0, c.length() - 1).trim();
        return c.isEmpty() ? "Imported Song" : c;
    }

    /** @return the names in {@code list}, joined for a short message */
    public static String join(List<String> list) {
        return String.join("、", list == null ? Collections.<String>emptyList() : list);
    }
}
