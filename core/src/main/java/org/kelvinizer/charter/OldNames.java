package org.kelvinizer.charter;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 把旧文件名的歌改成现在的文件名（Kelvin 2026-12-24：「所有surface都改成shallow」）：有 Surface.json 的文件夹里，Shallow.json 其实是
 * Medium，所以先把它改成 Medium.json，再把 Surface.json 改成 Shallow.json。改之前每份谱面都进备份，旧备份的名字一起改，「回溯」才找得到。
 * Gives a song folder with the old chart names today's: where there is a Surface.json, the Shallow.json is the Medium,
 * so that one becomes Medium.json first, then Surface.json becomes Shallow.json. Every chart it touches is copied to
 * backups before, and the older backups are renamed along, or 回溯 would list them under the wrong difficulty. A folder
 * without Surface.json is left alone, so each is changed once. Plain Java, so it runs without a device.
 */
public final class OldNames {
    private static final String SURFACE = "Surface.json", SHALLOW = "Shallow.json", MEDIUM = "Medium.json";

    private OldNames() {
    }

    /** {@link #fix} for every song folder of the Charter's folder {@code home}. */
    public static void fixAll(File home) throws IOException {
        List<File> songs = new ArrayList<>();
        for (String parent : new String[]{OfficialCharts.CHARTS, Library.PRACTICE_DIR}) {
            File[] dirs = new File(home, parent).listFiles();
            if (dirs != null) for (File d : dirs) if (d.isDirectory()) songs.add(d);
        }
        songs.add(new File(home, OfficialCharts.TUTORIAL));
        for (File d : songs) fix(home, d);
    }

    /**
     * @param home the Charter's folder, with {@code backups} and the record of the package's charts
     * @param dir  a song folder
     * @return whether it had the old names
     */
    static boolean fix(File home, File dir) throws IOException {
        File surface = find(dir, SURFACE), shallow = find(dir, SHALLOW), medium = find(dir, MEDIUM);
        if (surface == null) return false;
        Map<String, String> record = OfficialCharts.record(home);
        String key = OfficialCharts.key(home, new File(dir, SHALLOW));
        // 4.0 brought its charts under today's names into such folders too: that Shallow.json is no Medium
        boolean brought = shallow != null && key != null && md5(shallow).equals(record.get(key)) && !empty(shallow);
        // what the Charter showed stays, except that a blank chart gives way to one with notes
        File toMedium = shallow == null || brought || medium != null && empty(shallow) && !empty(medium)
            ? medium : shallow;
        File toShallow = brought && empty(surface) ? shallow : surface;

        List<File> older = backups(home, dir);
        if (medium != null) OfficialCharts.backup(home, dir, medium.getName(), MEDIUM);
        if (shallow != null) OfficialCharts.backup(home, dir, shallow.getName(), brought ? SHALLOW : MEDIUM);
        OfficialCharts.backup(home, dir, surface.getName(), SHALLOW);

        if (key != null) {
            String mediumKey = OfficialCharts.key(home, new File(dir, MEDIUM));
            String a = record.remove(key), b = record.remove(mediumKey);
            note(record, key, toShallow, a, b);
            note(record, mediumKey, toMedium, a, b);
            OfficialCharts.save(home, record);
        }
        if (toMedium != null) move(toMedium, new File(dir, MEDIUM));
        if (toShallow == surface) move(surface, new File(dir, SHALLOW));
        else Files.delete(surface.toPath());                            // blank, and in backups

        rename(older, "Shallow-", "Medium-");
        rename(older, "Surface-", "Shallow-");
        return true;
    }

    /** Keeps {@code f} known as the package's chart when it is one of the two noted before. */
    private static void note(Map<String, String> record, String key, File f, String a, String b) throws IOException {
        if (f == null) return;
        String m = md5(f);
        if (m.equals(a) || m.equals(b)) record.put(key, m);
    }

    private static void move(File from, File to) throws IOException {
        if (!from.equals(to)) Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** @return the file {@code name} (any case) in {@code dir}, or null */
    private static File find(File dir, String name) {
        String[] names = dir.list();
        if (names != null) for (String n : names) if (n.equalsIgnoreCase(name)) return new File(dir, n);
        return null;
    }

    private static List<File> backups(File home, File dir) {
        List<File> out = new ArrayList<>();
        File[] files = new File(new File(home, "backups"), dir.getName()).listFiles();
        if (files != null) for (File f : files) {
            if (f.getName().matches("(Surface|Shallow)-\\d{8}-\\d{6}(\\.song)?\\.json")) out.add(f);
        }
        return out;
    }

    private static void rename(List<File> files, String from, String to) throws IOException {
        for (File f : files) {
            if (!f.getName().startsWith(from)) continue;
            File t = new File(f.getParentFile(), to + f.getName().substring(from.length()));
            if (!t.exists()) Files.move(f.toPath(), t.toPath());
        }
    }

    private static boolean empty(File f) throws IOException {
        return OfficialCharts.empty(OfficialCharts.read(f));
    }

    private static String md5(File f) throws IOException {
        return OfficialCharts.md5(OfficialCharts.read(f));
    }
}
