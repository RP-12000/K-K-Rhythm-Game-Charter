package org.kelvinizer.charter;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import org.kelvinizer.elements.ChartMapper;
import org.kelvinizer.elements.SongInfo;
import org.kelvinizer.library.Difficulty;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * 「拉取」（Kelvin 2026-12-22：「能不能在本地也做一个类似的push/pull一样的东西」）：把谱面库里一张谱的最新版换到本地。本地没有这首歌时整首
 * 拿下来；有的话只换这一个难度，原来那份先进备份。两边的 BPM 或偏移不一样时先问，因为它们是整首歌共用的。制谱器自带的歌只差偏移时
 * 不问，一直用自带的偏移（Kelvin 2026-12-27：「这个信息经常出现，有什么解决方法吗」）：音乐是同一个文件，谱面按拍存，旧偏移只是没更新。
 * One 拉取: puts the library's newest version of a chart in place of the local one. A song that is not here comes as
 * a whole; else only this difficulty changes and the old file goes to backups first. Asks before it drops changes
 * nobody uploaded, and when the two songs' tempo or offset differ, because all of a song's difficulties share them.
 * A song of the package that differs only in the offset is not asked about and runs at the package's: the music is the
 * same file and notes are stored in beats, so another offset is one from before it was corrected.
 */
final class ChartPull {
    private final CharterApp app;
    private final ChartHub.Entry e;
    private final Consumer<String> status;
    private final Consumer<Library.Song> done;
    private final Consumer<String> failed;
    private Library.Song song;
    private File tmp, dir;

    /**
     * @param song   the local song, or null when there is none
     * @param status progress texts (from any thread)
     * @param done   GL thread: the song after the pull
     * @param failed GL thread: why not; "" when the person said no
     */
    ChartPull(CharterApp app, ChartHub.Entry e, Library.Song song, Consumer<String> status, Consumer<Library.Song> done,
              Consumer<String> failed) {
        this.app = app;
        this.e = e;
        this.song = song;
        this.status = status;
        this.done = done;
        this.failed = failed;
    }

    /** @return the local song that {@code e} is a chart of, or null */
    static Library.Song local(Library lib, ChartHub.Entry e) {
        for (Library.Song s : lib.songs) if (ChartHub.clean(s.name()).equalsIgnoreCase(e.song)) return s;
        return null;
    }

    /** Starts it (GL thread). */
    void start() {
        boolean here = song != null && song.diffs[e.diff.ordinal()].exists();
        if (!here || ChartHub.have(song, e.diff) > 0 && !ChartHub.edited(song, e.diff)) {
            fetch();
            return;
        }
        String why = ChartHub.have(song, e.diff) > 0 ? "本地这份有没上传的修改。" : "本地已经有一份，不是从谱面库来的。";
        Im.Modal m = new Im.Modal("换掉本地的 " + Gfx.diffName(e.diff) + "？", why + "拉取会换成谱面库的 v" + e.version
            + "，本地这份进备份，在编辑界面「回溯」里能找回。", new String[]{"拉取", "取消"}, (b, t) -> {
                if (b == 0) fetch();
                else failed.accept("");
            });
        m.primary = 1;
        app.im.open(m);
    }

    private void fetch() {
        status.accept("正在下载…");
        work(() -> {
            tmp = File.createTempFile("kk-pull", "." + e.ext);
            ChartHub.download(e, tmp, status);
            if (song == null) {
                if (!e.ext.equals("zip")) throw new ChartHub.Refused("这一版只有谱面、没有音乐，本地得先有这首歌。");
                ChartPackImporter.Result r = app.lib.importPack(tmp, e.song + ".zip");
                Gdx.app.postRunnable(() -> guarded(() -> {
                    app.lib.scan();
                    song = app.lib.song(r.songs.get(0));
                    if (song == null) throw new IOException("这首歌没有出现在曲库里");
                    SongInfo came = SongInfo.in(song.dir), ours = packaged(song.id);
                    if (came != null && ours != null && sameTempo(came, ours) && !same(came, ours)) {
                        FileHandle sj = song.dir.child(SongInfo.FILE_NAME);
                        takeOffset(came, ours);
                        sj.writeString(came.mergeInto(sj.readString("UTF-8")), false, "UTF-8");
                        song = app.lib.rescan(song);
                    }
                    finish();
                }));
                return;
            }
            FileHandle chart = unpacked();
            try {
                ChartMapper.read(chart, null, null);
            } catch (Exception x) {                         // a file that does not read stays out
                Gdx.app.error("Charter", "pulled chart unreadable: " + x.getMessage());
                throw new ChartHub.Refused("谱面库里这一版读不出来，本地的没有换。");
            }
            SongInfo theirs = SongInfo.in(chart.parent()), mine = SongInfo.in(song.dir);
            SongInfo ours = packaged(song.id);
            // a library version from before the package's offset was corrected does not bring the old one back
            if (theirs != null && ours != null && sameTempo(theirs, ours)) takeOffset(theirs, ours);
            // and neither side's is worth a question while all three run at the package's tempo
            boolean known = mine != null && ours != null && sameTempo(mine, ours)
                && (theirs == null || sameTempo(theirs, ours));
            boolean stale = known && !same(mine, ours);
            if (stale) takeOffset(mine, ours);
            boolean differs = theirs != null && (mine == null || !same(theirs, mine));
            Gdx.app.postRunnable(() -> guarded(() -> {
                if (!differs) put(chart, stale ? mine : null);
                else if (mine == null) put(chart, theirs);
                else askTempo(chart, theirs, mine);
            }));
        });
    }

    /** @return the downloaded chart file, unpacked when it came in a zip */
    private FileHandle unpacked() throws IOException {
        dir = new File(tmp.getPath() + ".d");
        if (!e.ext.equals("zip")) {
            FileHandle to = Gdx.files.absolute(dir.getPath()).child(e.diff.fileName());
            Gdx.files.absolute(tmp.getPath()).copyTo(to);
            return to;
        }
        ChartPackImporter.unpack(tmp, dir);
        List<File> songs = new ArrayList<>();
        ChartPackImporter.findSongs(dir, 0, songs);
        for (File s : songs) {
            String[] names = s.list();
            String name = e.diff.fileName(Difficulty.oldNames(Arrays.asList(names)));
            for (String n : names) if (n.equalsIgnoreCase(name)) return Gdx.files.absolute(s.getPath()).child(n);
        }
        throw new ChartHub.Refused("谱面库里这个 zip 没有 " + e.diff.fileName() + "。");
    }

    /**
     * @return the song values of the package's own copy of song {@code id}, or null for a song that people added.
     *         Its {@code song.json} is in the APK with the charts and in the desktop jar by itself (build.gradle).
     */
    private static SongInfo packaged(String id) {
        try {
            return SongInfo.in(Gdx.files.internal("seed/Charts/" + id));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void takeOffset(SongInfo to, SongInfo from) {
        to.hasOffset = from.hasOffset;
        to.offsetMs = from.offsetMs;
    }

    /** @return whether two songs run at the same tempo and offset */
    static boolean same(SongInfo a, SongInfo b) {
        return Math.abs(a.offsetMs - b.offsetMs) <= 0.01f && sameTempo(a, b);
    }

    private static boolean sameTempo(SongInfo a, SongInfo b) {
        if (!near(a.bpm, b.bpm)) return false;
        int n = a.bpmList == null ? 0 : a.bpmList.size();
        if (n != (b.bpmList == null ? 0 : b.bpmList.size())) return false;
        for (int i = 0; i < n; i++) {
            float[] x = a.bpmList.get(i), y = b.bpmList.get(i);
            if (!near(x[0], y[0]) || !near(x[1], y[1])) return false;
        }
        return true;
    }

    private static boolean near(float a, float b) {
        return Float.isNaN(a) && Float.isNaN(b) || Math.abs(a - b) < 0.001f;
    }

    private void askTempo(FileHandle chart, SongInfo theirs, SongInfo mine) {
        app.im.open(new Im.Modal("BPM 或偏移不一样", "谱面库：" + tempo(theirs) + "；本地：" + tempo(mine)
            + "。这两样整首歌共用，不一起换的话拉下来的谱对不上音乐；一起换的话，这首歌别的难度也会跟着变。",
            new String[]{"一起换", "只换谱面", "取消"}, (b, t) -> guarded(() -> {
                if (b == 0 || b == 1) {
                    put(chart, b == 0 ? theirs : null);
                    return;
                }
                clean();
                failed.accept("");
            })));
    }

    static String tempo(SongInfo s) {
        float[] r = s.bpmRange();
        String bpm = !(r[1] > 0f) ? "?" : r[0] == r[1] ? Im.fmt(r[0]) : Im.fmt(r[0]) + "–" + Im.fmt(r[1]);
        return "BPM " + bpm + "，偏移 " + Im.fmt(s.offsetMs) + " ms";
    }

    private void put(FileHandle chart, SongInfo tempo) throws IOException {
        app.lib.replaceChart(song, e.diff, chart, tempo);
        song = app.lib.rescan(song);
        finish();
    }

    private void finish() {
        ChartHub.mark(song, e.diff, e.version);
        clean();
        done.accept(song);
    }

    private void clean() {
        if (dir != null) ChartPackImporter.deleteTree(dir);
        if (tmp != null && !tmp.delete()) tmp.deleteOnExit();
    }

    // ------------------------------------------------------------------ helpers

    private interface Step {
        void run() throws Exception;
    }

    /** Runs {@code step} on its own thread; what goes wrong is told on the GL thread. */
    private void work(Step step) {
        Thread t = new Thread(() -> {
            try {
                step.run();
            } catch (Exception x) {
                Gdx.app.postRunnable(() -> fail(x));
            }
        }, "charter-pull");
        t.setDaemon(true);
        t.start();
    }

    private void guarded(Step step) {
        try {
            step.run();
        } catch (Exception x) {
            fail(x);
        }
    }

    private void fail(Exception x) {
        clean();
        Gdx.app.error("Charter", "pull failed: " + x);
        failed.accept(x instanceof ChartHub.Refused ? x.getMessage() : "拉取失败：" + x.getMessage());
    }
}
