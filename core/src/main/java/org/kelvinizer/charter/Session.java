package org.kelvinizer.charter;

import com.badlogic.gdx.files.FileHandle;
import org.kelvinizer.elements.Chart;
import org.kelvinizer.elements.ChartFormatV5;
import org.kelvinizer.elements.ChartMapper;
import org.kelvinizer.elements.Line;
import org.kelvinizer.elements.Note;
import org.kelvinizer.elements.NoteType;
import org.kelvinizer.elements.SongInfo;
import org.kelvinizer.elements.Veil;
import org.kelvinizer.library.ChartHeaderReader;
import org.kelvinizer.library.Difficulty;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 一次编辑：正在改的谱面、撤销/重做、选中的音符和轨道，以及保存（第一次覆盖前先备份）。
 * One editing session of one chart file: the document, undo / redo, the selection, the
 * {@link Chart} the preview plays (built by the game's own loader after every change) and saving,
 * with a backup before the file is first overwritten.
 */
public final class Session {
    /** Beat of the invisible mine that keeps the preview engine running past the last note. */
    public static final float SENTINEL = 100000f;
    private static final int UNDO_CAP = 200;
    /** While dragging, rebuilds wait this long (ms) after the previous one. */
    private static final long DRAG_BUILD_MS = 60L;

    public final Library lib;
    public final Library.Song song;
    public final Difficulty diff;
    public final FileHandle file;
    public Doc doc;
    /** What the preview plays (the doc plus the sentinel); the last good build when the doc is broken. */
    public Chart chart;
    public String buildError;
    /** A note about how the file was read (old format, duplicates removed), or null. */
    public String loadNote;
    public boolean dirty;
    /** Bumped on every change, so screens can cache what they derive from the doc. */
    public int version;
    /** {@link #version} when the chart was read or last saved. */
    private int savedVersion;
    /** Selected notes by uid, in selection order. */
    public final LinkedHashSet<Integer> sel = new LinkedHashSet<>();
    /** No lane selected ({@link #laneSel}); 0 is a lane id now (an inserted lane). */
    public static final int NO_LANE = Integer.MIN_VALUE;
    /** Selected lane id ({@link #NO_LANE} = none). */
    public int laneSel = NO_LANE;
    /** The line new notes go to. */
    public Line placeLine = Line.LOWER;
    /** Selected veil (漩涡) or curtain (水帘) by uid (0 = none). */
    public int veilSel;

    private final ArrayDeque<Doc> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private final HashMap<Integer, Note> map = new HashMap<>();
    private final HashMap<Integer, Veil> veilMap = new HashMap<>();
    /** {@link #chart} without the sentinel ({@link #liveChart}) and the build it was made for. */
    private Chart liveChart, liveOf;
    private boolean buildPending;
    private long lastBuild;
    /** The file's modification time when it was read, saved or kept, to notice edits made outside the editor. */
    private long diskStamp;

    private Session(Library lib, Library.Song song, Difficulty diff, FileHandle file, Doc doc) {
        this.lib = lib;
        this.song = song;
        this.diff = diff;
        this.file = file;
        this.doc = doc;
    }

    /**
     * Opens one difficulty of a song; older files arrive converted by the game's loader and are written
     * back as the current version at once (Kelvin 2026-12-09: 「打开旧版本直接转谱完成后销毁旧版本」), so the
     * old file is left only in the editor's backups.
     */
    public static Session open(Library lib, Library.Song song, Difficulty d) throws Exception {
        openNotes = -1;
        openJson = -1;
        // what was in use before this chart was touched: tells a full library apart from a chart that grows
        Runtime rt = Runtime.getRuntime();
        long before = rt.totalMemory() - rt.freeMemory();
        try {
            return read(lib, song, d);
        } catch (OutOfMemoryError e) {
            // refused with its numbers instead of closing the app (2026-12-20: a vivo tablet ran out of its 512 MB
            // while the preview chart was parsed, and the log could not say which chart or how big)
            FileHandle f = song.diffs[d.ordinal()].file;
            throw new Exception("内存不够，这张谱面打不开。请把下面这行和这张谱面发给 Kelvin：\n" + song.id + " / "
                + f.name() + "，文件 " + f.length() / 1024 + " KB，音符 " + openNotes + "，预览文本 "
                + openJson / 1024 + " KB，内存上限 " + rt.maxMemory() / (1 << 20) + " MB，打开前已用 "
                + before / (1 << 20) + " MB", e);
        }
    }

    /** What {@link #open} had reached when it ran out of memory: the doc's notes and the preview text's bytes. */
    private static int openNotes, openJson;

    private static Session read(Library lib, Library.Song song, Difficulty d) throws Exception {
        FileHandle f = song.diffs[d.ordinal()].file;
        ChartHeaderReader.Header h = ChartHeaderReader.read(f);        // the version as the file itself writes it
        Chart c = ChartMapper.read(f, null, null);
        Session s = new Session(lib, song, d, f, Doc.fromChart(c));
        openNotes = s.doc.notes.size();
        s.diskStamp = f.lastModified();
        Doc.readRelFlags(s.doc, f);
        StringBuilder note = new StringBuilder();
        boolean threeD = !h.hasNotes;                                  // a 3D chart carries 「keys」, not 「notes」
        // only older files are rewritten: one written by a newer editor is left exactly as it is
        int eases = ChartMapper.oldEases(f.read());                    // below 1: read as reversed ones (2026-12-26)
        boolean old = threeD || h.format < ChartMapper.FORMAT_VERSION || eases > 0 && h.format == ChartMapper.FORMAT_VERSION;
        if (c.sourceFormat() < 4) {
            note.append("旧格式 v").append(c.sourceFormat())
                .append(" 已换算成现在的坐标（1920×1200，判定线 1080 / 120）。");
        }
        int lost = c.loadReport().veilsDropped();
        if (lost > 0) note.append("读取时丢掉了 ").append(lost).append(" 块水帘或漩涡（多边形能用的点不到 3 个）。");
        int moved = s.doc.reflow();
        if (moved > 0) note.append("按流速 BPM 重新对齐了 ").append(moved).append(" 个下落。");
        s.rebuild();
        s.dirty = moved > 0;
        if (old) s.upgrade(note, threeD, h.format > 0 ? h.format : c.sourceFormat(), eases);
        s.loadNote = note.length() > 0 ? note.toString() : null;
        return s;
    }

    /**
     * Writes an old file back as the current version the moment it is opened. A chart whose notes did not
     * survive the conversion is left on disk untouched, so a reader this build does not understand can
     * never destroy it; one that has none to begin with (a difficulty not written yet) is converted like the rest.
     */
    private void upgrade(StringBuilder note, boolean threeD, int fileFormat, int eases) {
        String was = threeD ? "三维谱面" : fileFormat == 6 ? "谱面版本 3.0"
            : fileFormat == ChartMapper.FORMAT_VERSION ? "谱面版本 4.x" : "旧格式 v" + fileFormat;
        if (doc.notes.isEmpty() && !blank(file)) {
            note.append(was).append("：读不出音符，没有改写文件，请先别保存。");
            return;
        }
        save();
        note.append(was).append(fileFormat == ChartMapper.FORMAT_VERSION && !threeD ? "，打开时已经"
                : "，打开时已经转成 " + ChartFormatV5.VERSION + " ")
            .append("写回文件").append(fileFormat < 5 ? "（歌名、BPM、offset 写进 song.json）" : eases > 0 ? "" : "，谱面的样子不变")
            .append(eases > 0 ? "，" + eases + " 段小于 1 的旧缓动换成了反向（0.5 → 2 反向）" : "")
            .append("，原文件在 backups 文件夹里。");
    }

    /** @return whether the chart file itself holds an empty {@code notes} list (and nothing under older names). */
    private static boolean blank(FileHandle f) {
        String t = f.readString("UTF-8");
        return java.util.regex.Pattern.compile("\"notes\"\\s*:\\s*\\[\\s*]").matcher(t).find()
            && !t.contains("\"keys\"") && !t.contains("\"bubbles\"");
    }

    // ================================================================== outside edits

    /** @return whether the chart file changed outside the editor since it was read, saved, reloaded or kept. */
    public boolean changedOnDisk() {
        return file.exists() && file.lastModified() != diskStamp;
    }

    /** Keeps the editor's version after an outside change; asks again only after the next one. */
    public void keepMine() {
        diskStamp = file.lastModified();
    }

    /**
     * Reads the chart file again, e.g. after another tool changed it (Kelvin 2026-10-13). The editor's
     * version goes to the autosave first and stays one undo step back.
     */
    public void reload() throws Exception {
        Doc d = Doc.fromChart(ChartMapper.read(file, null, null));
        Doc.readRelFlags(d, file);
        int moved = d.reflow();
        lib.autosave(song, diff, doc.toJson());
        mark();
        doc = d;
        diskStamp = file.lastModified();
        afterHistory();
        dirty = moved > 0;
    }

    /**
     * 回溯 / 导进当前难度（Kelvin 2026-12-17）：用另一个谱面文件（备份或外面的谱）换掉现在的谱面，撤销一步就回来，保存时才写进文件。
     * Puts the chart of {@code src} (a backup, or a chart from elsewhere) in place of the doc as one undoable step;
     * nothing is written until the next save. A file with no {@code song.json} beside it reads this song's.
     */
    public void replaceWith(FileHandle src) throws Exception {
        replaceWith(src, SongInfo.besides(src));
    }

    /** {@link #replaceWith(FileHandle)} with the song values {@code info} for the file (null = this song's). */
    void replaceWith(FileHandle src, SongInfo info) throws Exception {
        if (info == null) info = SongInfo.besides(file);
        Doc d = Doc.fromChart(ChartMapper.read(src.read(), src.name(), info));
        Doc.readRelFlags(d, src);
        d.reflow();
        d.iterations = doc.iterations;                          // a count of saves, not part of the copy
        mark();
        doc = d;
        afterHistory();
    }

    // ================================================================== changes

    /** Call before changing the doc: keeps a copy for undo. */
    public void mark() {
        undo.push(doc.copy());
        if (undo.size() > UNDO_CAP) undo.removeLast();
        redo.clear();
    }

    /** Call after changing the doc; rebuilds the preview (at most every 60 ms while {@code dragging}). */
    public void changed(boolean dragging) {
        doc.cleanBindings();
        doc.reflow();
        doc.settleLanes();
        dropBare(doc.curtains, "水帘");
        dropBare(doc.veils, "漩涡");
        dirty = true;
        version++;
        if (dragging && System.currentTimeMillis() - lastBuild < DRAG_BUILD_MS) buildPending = true;
        else rebuild();
    }

    /** 「水帘 2」 just taken away with its last event, for the editor's message; null = none. */
    String gone;

    /** A 水帘 or 漩涡 whose last event was deleted goes too (Kelvin 2026-12-27 「所有事件都没了就删掉」); undo brings it back. */
    private void dropBare(List<Doc.DVeil> list, String name) {
        for (int i = list.size() - 1; i >= 0; i--) {
            Doc.DVeil v = list.get(i);
            boolean bare = v.bare();
            if (bare && v.had) {
                list.remove(i);
                gone = name + " " + (i + 1);
                if (veilSel == v.uid) veilSel = 0;
            }
            v.had = !bare;
        }
    }

    /** Once per frame: runs a rebuild a drag postponed. */
    public void update() {
        if (buildPending && System.currentTimeMillis() - lastBuild >= DRAG_BUILD_MS) rebuild();
    }

    /** @return true when there is a step to undo. */
    public boolean canUndo() {
        return !undo.isEmpty();
    }

    /** @return true when there is a step to redo. */
    public boolean canRedo() {
        return !redo.isEmpty();
    }

    public boolean undo() {
        if (undo.isEmpty()) return false;
        redo.push(doc);
        doc = undo.pop();
        doc.iterations = redo.peek().iterations;               // a count, not an edit: undo keeps it
        afterHistory();
        return true;
    }

    public boolean redo() {
        if (redo.isEmpty()) return false;
        undo.push(doc);
        doc = redo.pop();
        doc.iterations = undo.peek().iterations;
        afterHistory();
        return true;
    }

    private void afterHistory() {
        sel.removeIf(u -> doc.byUid(u) == null);
        if (doc.veilByUid(veilSel) == null) veilSel = 0;
        // unlimited lanes: an undeclared lane is still a lane (default width)
        if (doc.laneCount > 0) {
            if (laneSel != NO_LANE && doc.lane(laneSel) == null) laneSel = NO_LANE;
        }
        dirty = true;
        version++;
        rebuild();
    }

    /** Builds the preview chart from the doc with the game's loader. */
    public void rebuild() {
        buildPending = false;
        lastBuild = System.currentTimeMillis();
        try {
            byte[] json = doc.toJson(SENTINEL).getBytes(StandardCharsets.UTF_8);
            openJson = json.length;
            chart = ChartMapper.read(new ByteArrayInputStream(json), "editor");
            buildError = null;
            mapNotes();
            mapVeils();
        } catch (Exception e) {
            buildError = e.getMessage() != null ? e.getMessage() : e.toString();
        }
    }

    /**
     * @return what the preview plays in 实机: {@link #chart} without the sentinel, so the game's HUD counts the time
     *         and progress to the last note (built on demand; {@link #chart} itself while the doc does not load)
     */
    public Chart liveChart() {
        if (liveOf != chart) {
            liveOf = chart;
            liveChart = chart;
            try {
                byte[] json = doc.toJson().getBytes(StandardCharsets.UTF_8);
                liveChart = ChartMapper.read(new ByteArrayInputStream(json), "editor");
            } catch (Exception e) {
                // keep the last good build
            }
        }
        return liveChart;
    }

    /**
     * Pairs every doc note with the note the game built from it; stacked notes pair in file order, keys bound to a
     * 浪花 by their 浪花 and x (the game files them left to right, the doc keeps the order they were written in).
     */
    private void mapNotes() {
        map.clear();
        HashMap<String, ArrayDeque<Note>> byKey = new HashMap<>();
        for (Note n : chart.notes()) {
            if (n.judgement() >= SENTINEL) continue;
            byKey.computeIfAbsent(key(n.type(), n.line(), n.type().inLane() ? n.laneId() : 0, n.judgement()),
                k -> new ArrayDeque<>()).add(n);
        }
        // the tides first: a bound key pairs by its tide's note
        for (Doc.DNote d : doc.notes) if (!onSea(d)) pair(d, byKey);
        for (Doc.DNote d : doc.notes) if (onSea(d)) pair(d, byKey);
    }

    private static boolean onSea(Doc.DNote d) {
        return d.type.inLane() && d.bound != 0;
    }

    private void pair(Doc.DNote d, HashMap<String, ArrayDeque<Note>> byKey) {
        ArrayDeque<Note> q = byKey.get(key(d.type, d.line, d.inLane() ? d.lane : 0, d.judgement));
        if (q == null || q.isEmpty()) return;
        // Kelvin 2026-12-02: 「如果被绑定的按键形成双押，则只有最左边的那个双押键会被拖动」. A key moved onto a beat, or
        // written right to left, paired with its neighbour's game note: each one's box was the other's.
        boolean free = onSea(d);
        Note tide = free ? map.get(d.bound) : null;
        Note best = null;
        float bestD = Float.MAX_VALUE;
        for (Note n : q) {
            if (n.free() != free) continue;
            if (!free) {
                best = n;
                break;
            }
            float dd = Math.abs(n.x() - d.seaX);
            if (tide != null && (n.sea() == null || n.sea().tide() != tide)) dd += 1e6f;
            if (dd < bestD) {
                best = n;
                bestD = dd;
            }
        }
        if (best == null) best = q.peekFirst();
        q.remove(best);
        map.put(d.uid, best);
    }

    /** Pairs every doc veil and curtain with the one the game built from it (none for a polygon without 3 points). */
    private void mapVeils() {
        veilMap.clear();
        mapVeils(doc.veils, chart.veils());
        mapVeils(doc.curtains, chart.curtains());
    }

    private void mapVeils(List<Doc.DVeil> list, Veil[] built) {
        int k = 0;
        for (Doc.DVeil d : list) {
            if (d.polygon && d.pointCount() < 3) continue;
            if (k < built.length) veilMap.put(d.uid, built[k++]);
        }
    }

    /** @return the game's veil built from {@code d}, or null when the game drops it. */
    public Veil veil(Doc.DVeil d) {
        return veilMap.get(d.uid);
    }

    private static String key(NoteType t, Line l, int lane, float j) {
        return t.ordinal() + "|" + l.ordinal() + "|" + lane + "|" + Float.floatToIntBits(j + 0f);
    }

    /** @return the game's note built from {@code d}, or null when the game drops it (a duplicate). */
    public Note note(Doc.DNote d) {
        return map.get(d.uid);
    }

    // ================================================================== time

    public double beatToMs(double beat) {
        if (chart != null) return chart.beatToMs(beat);
        return doc.offsetMs + beat * 60000.0 / doc.bpms.get(0).bpm;
    }

    public double msToBeat(double ms) {
        if (chart != null) return chart.msToBeat(ms);
        return (ms - doc.offsetMs) * doc.bpms.get(0).bpm / 60000.0;
    }

    // ================================================================== selection

    /** @return the selected notes in time order. */
    public ArrayList<Doc.DNote> selected() {
        ArrayList<Doc.DNote> out = new ArrayList<>();
        if (sel.isEmpty()) return out;
        for (Doc.DNote n : doc.notes) if (sel.contains(n.uid)) out.add(n);
        return out;
    }

    /** @return the one selected note, or null when none or several are selected. */
    public Doc.DNote single() {
        if (sel.size() != 1) return null;
        return doc.byUid(sel.iterator().next());
    }

    public void select(Doc.DNote n, boolean add) {
        if (!add) sel.clear();
        if (n != null) {
            if (add && sel.contains(n.uid)) sel.remove(n.uid);
            else sel.add(n.uid);
        }
    }

    // ================================================================== saving

    /**
     * Writes the chart (after a backup of the old file) and shares the song texts and tempo with the
     * other difficulties. 迭代次数 never drops below the file's own count (写谱辅助 counts its edits
     * there); an ordinary save no longer adds to it (Kelvin 2026-12-21: only a confirmed
     * upload to the chart library is a version).
     */
    public void save() {
        // the package's own chart, opened and written again (an older format is, at once) but not changed
        boolean official = version == savedVersion && OfficialCharts.is(lib.home.file(), file.file());
        doc.iterations = Math.max(doc.iterations, Doc.iterationsIn(file));
        lib.backup(song, file);
        try {
            lib.writeChart(song, file, doc);
        } catch (java.io.IOException e) {
            com.badlogic.gdx.Gdx.app.error("Charter", "v5 save failed, kept as v4: " + e.getMessage());
            file.writeString(doc.toJson(), false, "UTF-8");
        }
        diskStamp = file.lastModified();
        if (official) OfficialCharts.still(lib.home.file(), file.file());
        lib.shareMeta(song, diff, doc.title, doc.artist, doc.illustrator, doc.bpms);
        // the preview window is set by beat: after a tempo or offset change its ms follow
        // (unchanged keys stay as they are)
        if (!Float.isNaN(song.previewStartBeat) || !Float.isNaN(song.previewEndBeat))
            lib.setPreview(song, song.previewStartBeat, song.previewEndBeat, this::beatToMs);
        Library.Diff d = song.diffs[diff.ordinal()];
        d.constant = doc.constant;
        d.notes = doc.notes.size();
        dirty = false;
        savedVersion = version;
    }
}
