package org.kelvinizer.charter;

import com.badlogic.gdx.Gdx;
import org.kelvinizer.library.Difficulty;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * 「同步到游戏」（Kelvin 2026-12-23；Kelvin 2026-12-24：「放进谱面里面，单独同步一张谱，不和整个歌曲绑定」）：把正在编辑的这一张谱放进同一台
 * 设备上的游戏，这首歌的其他难度不动。只认 {@link CharterApp#GAME_VERSION}；游戏自带的、写了音符的谱面换不掉，会说明原因。
 * The editor's 同步到游戏: hands the open chart, and only it, to the game on this device ({@link Library#packChart},
 * the game's {@code SongImporter}). Another game version cannot take it, and the game keeps its own charts with notes
 * whatever is imported, so those are refused here with the reason.
 */
final class GameSync {
    /**
     * The charts with notes that the package of the game of {@link CharterApp#GAME_VERSION} brings itself, by song
     * folder: every Deep and Abyss but 氷点 Deep (Kelvin 2026-12-27). Same as {@code packagedCharts} in the game's
     * build.gradle.
     */
    private static final Map<String, String> GAME_CHARTS = new HashMap<>();

    static {
        GAME_CHARTS.put("Confusion", "Deep Abyss");
        GAME_CHARTS.put("Dash from my eyes", "Deep Abyss");
        GAME_CHARTS.put("Devouring Loop", "Deep Abyss");
        GAME_CHARTS.put("𝕄𝕖𝕞𝕠𝕣𝕚𝕒 ℙ𝕝ū𝕧𝕚æ short ver", "Deep Abyss");
        GAME_CHARTS.put("My Soul", "Deep Abyss");
        GAME_CHARTS.put("氷点", "Abyss");
    }

    private final CharterApp app;
    private final Session s;
    /** One chart on its way to the game at a time. */
    private boolean busy;

    GameSync(CharterApp app, Session s) {
        this.app = app;
        this.s = s;
    }

    /** @return why the game cannot take this chart as {title, text}, or null when it can */
    private String[] refused() {
        String v = app.platform.gameVersion();
        if (!CharterApp.GAME_VERSION.equals(v)) {
            return new String[]{"无法使用该功能", "同步到游戏需要游戏 " + CharterApp.GAME_VERSION + "，"
                + (v == null ? "这台设备上没有找到游戏。" : "这台设备上的游戏是 " + v + "。")};
        }
        String name = Gfx.diffName(s.diff);
        if (ownedByGame(s.song, s.diff)) {
            return new String[]{"这张谱不能同步", "「" + s.song.name() + "」的 " + name
                + " 是游戏自带的谱面，游戏一直用它自己的那份，同步过去也不会变。游戏里空着的难度才能放进去。"};
        }
        if (s.doc.notes.isEmpty()) return new String[]{"这张谱还是空的", name + " 里还没有音符，写了再同步。"};
        return null;
    }

    private static boolean ownedByGame(Library.Song song, Difficulty d) {
        String own = song.tutorial ? "" : GAME_CHARTS.getOrDefault(song.id, "");
        return own.contains(d.fileName().substring(0, d.fileName().length() - 5));
    }

    /** Asks, then sends the chart as it is saved: call it with nothing unsaved. */
    void ask() {
        if (busy) return;
        String[] no = refused();
        if (no != null) {
            app.im.open(new Im.Modal(no[0], no[1], new String[]{"好"}, (b, t) -> { }));
            return;
        }
        String name = Gfx.diffName(s.diff);
        app.im.open(new Im.Modal("同步到游戏？", "只把「" + s.song.name() + "」的 " + name + " 放进游戏，以前同步过的这一张会换成现在这份，"
            + "别的难度不变。" + (s.song.tutorial || GAME_CHARTS.containsKey(s.song.id) ? ""
            : "游戏里还没有这首歌时，音乐和曲绘会一起放进去。"), new String[]{"同步", "取消"}, (b, t) -> {
                if (b == 0) send(name);
            }));
    }

    private void send(String name) {
        busy = true;
        app.im.toast("正在同步到游戏 …");
        new Thread(() -> {
            File zip = null;
            String error = null;
            try {
                zip = s.lib.packChart(s.song, s.diff);
            } catch (IOException | RuntimeException e) {
                error = String.valueOf(e.getMessage());
            }
            File f = zip;
            String bad = error;
            Gdx.app.postRunnable(() -> {
                if (f == null) sent(name, bad);
                else app.platform.syncToGame(f, e -> sent(name, e));
            });
        }, "charter-sync").start();
    }

    private void sent(String name, String error) {
        busy = false;
        String what = "「" + s.song.name() + "」的 " + name;
        if (error == null) app.im.toast("已同步" + what + "，在游戏里就能玩到");
        else app.im.open(new Im.Modal("同步失败", what + " 没有放进游戏：" + error, new String[]{"好"}, (b, t) -> { }));
    }
}
