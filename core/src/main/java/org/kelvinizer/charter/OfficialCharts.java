package org.kelvinizer.charter;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import org.kelvinizer.elements.SongInfo;
import org.kelvinizer.library.Difficulty;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 制谱器自带的谱面（2026-12-23，Kelvin：「把制谱器和游戏包体解绑」）：安装包更新后，把这台设备上没动过的自带谱面换成新的；
 * 改过、拉取过、导入过的留着，自带是空谱的难度一直用本地的，删掉的歌不会回来。和设备上装的游戏没有关系。
 * 例外：速度、offset 或音乐变了的歌，以前自带过、没动过的谱现在是空谱的，也跟着变空，不然整首歌都换不了。
 * 换掉的自带谱面和音乐不留备份（2026-12-27，Kelvin：「能不备份吗，我感觉会导致别人手机里的垃圾备份太多了」）；认不出是自带的才先备份。
 * The charts a Charter package brings, kept up to date in the app's own folder: after an update a chart nobody touched
 * here becomes the new one; one that was edited, pulled or imported stays, a difficulty the package has empty is always
 * the local one's, and a deleted song stays away. The exception: when the song's tempo, offset or music changed, an
 * untouched chart of an earlier release that the package now has empty is emptied too, or it would hold the whole song
 * back. The game on the device has no part in it. A chart or music that a release brought is replaced without a copy,
 * which would only fill the device; what is not known as a release's goes to {@code backups/<song>} first, where 回溯
 * lists the charts. Plain Java over a folder and a {@link Source}, so it runs without a device.
 */
public final class OfficialCharts {
    /** Where the package's songs come from: {@code Charts/<song>/<file>} and {@code Introduction/<file>}. */
    public interface Source {
        /** @return the names in a folder; empty for a file or a missing folder */
        String[] list(String path) throws IOException;

        InputStream open(String path) throws IOException;
    }

    static final String TUTORIAL = "Introduction", CHARTS = "Charts";
    /** By file ({@code Charts/<song>/<file>}, a tab): the MD5 of the package's chart or music last seen or put here. */
    private static final String RECORD = "official.txt";
    private static final String SONG = SongInfo.FILE_NAME;
    private static final JsonFactory JSON = new JsonFactory();

    private final File home;
    private final Source source;
    /** The MD5s of the charts and music earlier releases brought: nobody's own, whatever the record says. */
    private final Set<String> shipped;
    private final Map<String, String> official;

    public OfficialCharts(File home, Source source, Set<String> shipped) throws IOException {
        this.home = home;
        this.source = source;
        this.shipped = shipped;
        this.official = record(home);
    }

    /**
     * Brings the package's songs into {@link #home}; for the first start after an install or an update.
     *
     * @param seeded the songs brought before ({@code Charts/<song>}); new ones are added. One that is in it and not
     *               in the folder was deleted here and stays away.
     */
    public void update(List<String> seeded) throws IOException {
        List<String> keys = new ArrayList<>();
        for (String song : source.list(CHARTS)) {
            if (source.list(CHARTS + "/" + song).length > 0) keys.add(CHARTS + "/" + song);
        }
        if (source.list(TUTORIAL).length > 0) keys.add(TUTORIAL);
        for (String key : keys) {
            File dir = new File(home, key);
            if (dir.isDirectory()) refresh(key, dir);
            else if (key.equals(TUTORIAL) || !seeded.contains(key)) bring(key, dir);
            if (!seeded.contains(key)) seeded.add(key);
            save(home, official);
        }
    }

    /** Copies a whole song that is not here. */
    private void bring(String key, File dir) throws IOException {
        for (String name : source.list(key)) {
            byte[] b = bytes(key + "/" + name);
            if (b == null) continue;                                    // a folder inside the song: not ours
            write(new File(dir, name), b);
            if (isJson(name) || isMusic(name)) official.put(key + "/" + name, md5(b));
        }
    }

    private void refresh(String key, File dir) throws IOException {
        List<String> names = new ArrayList<>();
        for (String n : source.list(key)) names.add(n);
        // the charts first: which are the package's to replace, and whether a chart of somebody's own is here
        List<String> replace = new ArrayList<>(), emptied = new ArrayList<>();
        boolean own = false;
        for (Difficulty d : Difficulty.values()) {
            String name = d.fileName(), path = key + "/" + name;
            File f = new File(dir, name);
            byte[] theirs = names.contains(name) ? bytes(path) : null, mine = f.isFile() ? read(f) : null;
            if (theirs == null || empty(theirs) && mine != null) {
                if (mine != null && !empty(mine)) {
                    String m = md5(mine);
                    if (theirs != null && released(path, m)) emptied.add(name);
                    else own = true;
                }
            } else if (mine == null || empty(mine)) {
                replace.add(name);
            } else {
                String m = md5(mine);
                if (m.equals(md5(theirs))) official.put(path, m);
                else if (released(path, m)) replace.add(name);
                else own = true;
            }
        }
        boolean tempo = names.contains(SONG) && !sameTempo(key, dir), music = !sameMusic(key, dir, names);
        // the charts of one song share its tempo and music: with an own chart here and either of them changed in the
        // package, new charts would run beside the music, so the song stays whole as it is
        if (own && (tempo || music)) return;
        if (tempo || music) replace.addAll(emptied);
        for (String name : replace) {
            byte[] theirs = bytes(key + "/" + name);
            put(key, dir, name, theirs);
            official.put(key + "/" + name, md5(theirs));
        }
        if (own) return;
        if (music) {
            for (String n : list(dir)) {
                if (isMusic(n) && !released(key + "/" + n, md5(read(new File(dir, n))))) backup(home, dir, n);
            }
            for (String n : list(dir)) if (isMusic(n) && !names.contains(n)) new File(dir, n).delete();
        }
        for (String name : names) {
            if (isChart(name)) continue;
            File f = new File(dir, name);
            String path = key + "/" + name;
            if (isMusic(name)) {
                if (!music) continue;
                byte[] b = bytes(path);
                write(f, b);
                official.put(path, md5(b));
            } else if (!f.isFile()) {
                if (isJacket(name) && hasJacket(dir)) continue;         // one picked here, under another name
                byte[] b = bytes(path);
                if (b == null) continue;
                write(f, b);
                if (isJson(name)) official.put(path, md5(b));
            } else if (SONG.equals(name)) {
                byte[] b = bytes(path);
                String m = md5(read(f));
                if (!m.equals(md5(b)) && !tempo && !released(path, m)) continue;
                if (!m.equals(md5(b))) put(key, dir, name, b);
                official.put(path, md5(b));
            }
        }
    }

    /**
     * Lets go of what the 谱面库 remembers of a chart that the package replaced: it is not that version any more, nor
     * one with changes nobody uploaded.
     */
    public void forgetPulled() {
        for (Map.Entry<String, String> e : official.entrySet()) {
            String path = e.getKey();
            int slash = path.lastIndexOf('/');
            String name = path.substring(slash + 1), dir = path.substring(0, slash);
            if (!isChart(name)) continue;
            ChartHub.forget(dir.substring(dir.lastIndexOf('/') + 1), name.substring(0, name.length() - 5),
                e.getValue(), new File(home, path));
        }
    }

    // ------------------------------------------------------------------ the record, also for the editor's saves

    /** @return the record's key of a chart file in {@code home}, or null when it is not in there */
    static String key(File home, File f) {
        File song = f.getParentFile(), parent = song == null ? null : song.getParentFile();
        if (parent == null) return null;
        if (parent.equals(home) && song.getName().equals(TUTORIAL)) return TUTORIAL + "/" + f.getName();
        return parent.getName().equals(CHARTS) && home.equals(parent.getParentFile())
            ? CHARTS + "/" + song.getName() + "/" + f.getName() : null;
    }

    /** @return true when {@code f} is the package's chart as it came */
    static boolean is(File home, File f) {
        try {
            String k = key(home, f), m = k == null || !f.isFile() ? null : record(home).get(k);
            return m != null && m.equals(md5(read(f)));
        } catch (IOException e) {
            return false;
        }
    }

    /** The package's chart {@code f} was written again with nothing changed in it: it still counts as untouched. */
    static void still(File home, File f) {
        try {
            Map<String, String> m = record(home);
            m.put(key(home, f), md5(read(f)));
            save(home, m);
        } catch (IOException e) {
            // it then counts as edited, which only keeps it
        }
    }

    static Map<String, String> record(File home) throws IOException {
        Map<String, String> m = new TreeMap<>();
        File f = new File(home, RECORD);
        if (!f.isFile()) return m;
        for (String line : new String(read(f), StandardCharsets.UTF_8).split("\n")) {
            int tab = line.indexOf('\t');
            if (tab > 0) m.put(line.substring(0, tab), line.substring(tab + 1).trim());
        }
        return m;
    }

    static void save(File home, Map<String, String> m) throws IOException {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) {
            b.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        write(new File(home, RECORD), b.toString().getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------ files

    /** @return true when a file with the MD5 {@code m} at {@code path} is a release's, as it came */
    private boolean released(String path, String m) {
        return m.equals(official.get(path)) || shipped.contains(m);
    }

    /** Replaces {@code dir/name}; one that is neither a release's nor blank goes to the backups first. */
    private void put(String key, File dir, String name, byte[] b) throws IOException {
        File f = new File(dir, name);
        if (f.isFile()) {
            byte[] old = read(f);
            if (!released(key + "/" + name, md5(old)) && !(isChart(name) && blank(old))) backup(home, dir, name);
        }
        write(f, b);
    }

    /**
     * Copies {@code dir/name} into {@code backups/<song>} under the name {@link Library#backups} looks for
     * (name-yyyyMMdd-HHmmss.ext, a later second when that one is taken); beside a chart's goes the {@code song.json} it
     * was written on ({@link Library#TEMPO_EXT}).
     */
    private static void backup(File home, File dir, String name) throws IOException {
        backup(home, dir, name, name);
    }

    /** The same with the copy named after {@code as} instead: a chart under its old file name ({@link OldNames}). */
    static void backup(File home, File dir, String name, String as) throws IOException {
        File to = new File(new File(home, "backups"), dir.getName()), f = new File(dir, name), out;
        if (!to.isDirectory() && !to.mkdirs()) throw new IOException("cannot make " + to);
        int dot = as.lastIndexOf('.');
        long t = System.currentTimeMillis();
        String base;
        do {
            base = as.substring(0, dot) + "-"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date(t));
            out = new File(to, base + as.substring(dot));
            t += 1000L;
        } while (out.exists());
        Files.copy(f.toPath(), out.toPath());
        File song = new File(dir, SONG);
        if (isChart(as) && song.isFile()) write(new File(to, base + Library.TEMPO_EXT), read(song));
    }

    /** Writes a file whole or not at all: a start cut short leaves the old one. */
    private static void write(File f, byte[] b) throws IOException {
        File dir = f.getParentFile(), part = new File(dir, f.getName() + ".part");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot make " + dir);
        try (OutputStream out = new FileOutputStream(part)) {
            out.write(b);
        }
        Files.move(part.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    static byte[] read(File f) throws IOException {
        return Files.readAllBytes(f.toPath());
    }

    /** @return a file of the package, or null when it is a folder */
    private byte[] bytes(String path) throws IOException {
        if (source.list(path).length > 0) return null;
        try (InputStream in = source.open(path)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static String[] list(File dir) {
        String[] n = dir.list();
        return n == null ? new String[0] : n;
    }

    static String md5(byte[] b) throws IOException {
        try {
            StringBuilder s = new StringBuilder();
            for (byte x : MessageDigest.getInstance("MD5").digest(b)) s.append(String.format(Locale.ROOT, "%02x", x));
            return s.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    // ------------------------------------------------------------------ what a file is

    private static boolean isJson(String name) {
        return isChart(name) || SONG.equals(name);
    }

    private static boolean isChart(String name) {
        for (Difficulty d : Difficulty.values()) if (d.fileName().equals(name)) return true;
        return false;
    }

    private static boolean isMusic(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".mp3") || n.endsWith(".ogg") || n.endsWith(".wav");
    }

    private static boolean isJacket(String name) {
        return name.toLowerCase(Locale.ROOT).startsWith("jacket.");
    }

    private static boolean hasJacket(File dir) {
        for (String n : list(dir)) if (isJacket(n)) return true;
        return false;
    }

    /** @return true when the package's music files are here, byte for byte */
    private boolean sameMusic(String key, File dir, List<String> names) throws IOException {
        for (String n : names) {
            if (!isMusic(n)) continue;
            File f = new File(dir, n);
            String m = f.isFile() ? md5(read(f)) : null;
            if (m == null || !m.equals(md5(bytes(key + "/" + n)))) return false;
            official.put(key + "/" + n, m);
        }
        return true;
    }

    /** @return true when the song here runs at the package's tempo and offset */
    private boolean sameTempo(String key, File dir) throws IOException {
        SongInfo mine = info(new File(dir, SONG));
        return mine != null && ChartPull.same(SongInfo.read(new ByteArrayInputStream(bytes(key + "/" + SONG))), mine);
    }

    private static SongInfo info(File song) {
        if (!song.isFile()) return null;
        try (InputStream in = new FileInputStream(song)) {
            return SongInfo.read(in);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** @return true for a chart that reads and has no notes */
    static boolean empty(byte[] chart) {
        try (JsonParser p = JSON.createParser(chart)) {
            if (p.nextToken() != JsonToken.START_OBJECT) return false;
            while (p.nextToken() == JsonToken.FIELD_NAME) {
                String name = p.currentName();
                JsonToken v = p.nextToken();
                if (("notes".equals(name) || "keys".equals(name)) && v == JsonToken.START_ARRAY) {
                    return p.nextToken() == JsonToken.END_ARRAY;
                }
                p.skipChildren();
            }
            return p.currentToken() == JsonToken.END_OBJECT;
        } catch (IOException e) {
            return false;
        }
    }

    /** @return true for a chart with nothing in it: no notes, and no lines, curtains or events either */
    static boolean blank(byte[] chart) {
        try (JsonParser p = JSON.createParser(chart)) {
            if (p.nextToken() != JsonToken.START_OBJECT) return false;
            while (p.nextToken() == JsonToken.FIELD_NAME) {
                boolean editor = "editor".equals(p.currentName());      // the editor's own settings, in every chart
                if (p.nextToken().isStructStart() && !editor) {
                    if (!p.nextToken().isStructEnd()) return false;
                } else {
                    p.skipChildren();
                }
            }
            return p.currentToken() == JsonToken.END_OBJECT;
        } catch (IOException e) {
            return false;
        }
    }

    /** @return the MD5s in the lines of {@code text} (the first word of each) */
    public static Set<String> md5s(String text) {
        Set<String> s = new HashSet<>();
        for (String line : text.split("\n")) {
            String w = line.trim().split("\\s+")[0];
            if (w.length() == 32) s.add(w);
        }
        return s;
    }
}
