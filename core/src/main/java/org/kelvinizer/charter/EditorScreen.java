package org.kelvinizer.charter;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Cursor;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Rectangle;
import org.kelvinizer.elements.Chart;
import org.kelvinizer.elements.LaneLayout;
import org.kelvinizer.elements.Line;
import org.kelvinizer.elements.Note;
import org.kelvinizer.elements.NoteOrbit;
import org.kelvinizer.elements.NoteType;
import org.kelvinizer.elements.Sea;
import org.kelvinizer.elements.Veil;
import org.kelvinizer.gameplay.CharterPreview;
import org.kelvinizer.gameplay.Field;
import org.kelvinizer.gameplay.GameEngine;
import org.kelvinizer.gameplay.NoteShapes;
import org.kelvinizer.library.Difficulty;
import org.kelvinizer.profile.Settings;
import org.kelvinizer.ui.JacketBlur;
import org.kelvinizer.ui.Theme;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * 谱面编辑器主界面：顶栏（播放、吸附、保存）、左边工具栏、中间的游戏预览、下面的时间轴和右边的属性面板。
 * The editor screen: the top bar (transport, snap, speed, save), the tool rail,
 * the live game preview where notes are placed and dragged, the timeline (waveform, tempo
 * markers, note rows, field events; 假键 only with 时间轴假键 on), the status bar and the {@link Inspector} on the
 * right. On a tablet
 * ({@link Gfx#TABLET}) the same parts sit on the 1344 × 840 canvas, with a row of buttons under the preview in place
 * of the keyboard shortcuts. The preview sits over the song's blurred jacket, as in a game ({@link #pvJacket()}).
 */
final class EditorScreen implements CharterApp.View {
    // ---- layout (top-left based on the 1920 × 1080 canvas, or the tablet's 1344 × 840)
    private static final boolean TAB = Gfx.TABLET;
    /**
     * The preview: the game's 16 : 10 reference frame (1920 × 1200, Kelvin 2026-10-19) at scale {@link #K},
     * from (92, 68) where the 16 : 9 preview started; the inspector takes the width the narrower frame frees.
     * On a tablet it is 744 × 465, so that the inspector keeps the desktop's 518 width.
     */
    static final float PH = TAB ? 465f : 801f, PW = PH * 1.6f, PX = TAB ? 72f : 92f, PY = TAB ? 64f : 68f,
        K = PW / 1920f;
    /**
     * World y of the preview's top edge: the preview fits the game's field to a 1920 × 1200 world centred at
     * (960, 540) as a 16 : 10 screen does, so reference y is world y + 60 ({@link Field#refY}).
     */
    static final float WTOP = Field.WORLD_CY + Field.REF_H * 0.5f;
    /**
     * The timeline and status bar end at {@link #TR}, where the inspector starts, 28 px right of the preview (1402;
     * 826 on a tablet, under the touch bar {@link #AB_Y}, with taller rows for fingers).
     */
    static final float TX = TAB ? 136f : 150f, TR = Math.round(PX + PW) + (TAB ? 10f : 28f), TW = TR - TX,
        TL_TOP = TAB ? 589f : 882f, TL_BOTTOM = TAB ? 836f : 1052f;
    static final float R_AUDIO = TL_TOP + 4f, R_UP = R_AUDIO + 34f, R_UP_H = TAB ? 64f : 38f,
        R_LOW = R_UP + R_UP_H + 4f, R_LOW_H = TAB ? 68f : 42f;
    static final float R_FIELD = R_LOW + R_LOW_H + 2f, R_FIELD_H = TAB ? 34f : 22f, R_RULER = R_FIELD + R_FIELD_H + 2f;
    /** The tablet's touch bar under the preview (undo, copy, delete, …: what the keyboard does on the desktop). */
    private static final float AB_Y = PY + PH + 8f, AB_H = 44f;
    /** Hit distances grow this much for a finger. */
    private static final float TOUCH = TAB ? 2.5f : 1f;
    /** 统计: in the status bar, or at the end of the tablet's touch bar. */
    private static final float SB_X = TAB ? TR - 66f : TR - 64f, SB_Y = TAB ? AB_Y : TL_BOTTOM + 4f,
        SB_W = 56f, SB_H = TAB ? AB_H : 20f;

    /**
     * Tools (Kelvin 2026-11-01): select (N), the eight note kinds (keys 1–8), 漩涡 (9) and 水帘 (0); lanes and
     * lines live in the 场地 tab.
     */
    static final int T_SELECT = 0, T_TAP = 1, T_HOLD = 2, T_MINE = 3, T_LMINE = 4, T_TIDE = 5, T_TSTREAM = 6,
        T_TMINE = 7, T_TSMINE = 8, T_VEIL = 9, T_CURTAIN = 10, T_DRAG = 11;
    private static final String[] TOOL_NAMES = {"选择", "水滴", "水流", "水雷", "轨道水雷", "浪花", "潮汐", "浪花水雷",
        "潮汐水雷", "漩涡", "水帘", "Drag"};
    private static final String[] TOOL_KEYS = {"N", "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "G"};
    /** By tool: the Drag (the 2D route) sits third on the rail, under 水流. */
    private static final float[] TOOL_Y = {64f, 124f, 172f, 268f, 316f, 364f, 412f, 460f, 508f, 568f, 616f, 220f};
    private static final float TOOL_H = 46f;
    static final int[] SNAPS = {1, 2, 3, 4, 6, 8, 12, 16, 0};
    static final String[] SNAP_LABELS = {"1/1", "1/2", "1/3", "1/4", "1/6", "1/8", "1/12", "1/16", "关"};
    static final float[] SPEEDS = {0.25f, 0.5f, 0.75f, 1f};
    static final String[] SPEED_LABELS = {"0.25×", "0.5×", "0.75×", "1.0×"};
    private static final Color PV_BG = Gfx.c(0x050920), UP_INK = Gfx.c(0xE6ECFF), DRAG_INK = Gfx.c(0xC3ADFF);
    private static final float AUTOSAVE_S = 120f;
    /** The game's own defaults, for JACKET BACKGROUND and BACKGROUND DIM under the preview. */
    private static final Settings GAME = new Settings();

    /** Copied notes; static so they can be pasted into another difficulty. */
    private static final ArrayList<Doc.DNote> clipboard = new ArrayList<>();

    final CharterApp app;
    final Gfx g;
    final Im im;
    Session s;
    final Playback pb;
    final Waveform wave;
    final CharterPreview pv;
    final Checks checks = new Checks();
    final Inspector insp;
    /** 关键帧 (Kelvin 2026-12-04): K, the timeline row, the preview handles. */
    final Keyframes kf = new Keyframes(this);
    int tool = T_SELECT;
    /** The tool N goes back to from 选择: the last other tool picked, 水滴 at first. */
    private int lastTool = T_TAP;
    int snapIdx = 3, speedIdx = 3;
    /** The editor's marks over the preview; off is 实机, the game's HUD and hit effects (Kelvin 2026-10-27). */
    boolean overlays = true;
    boolean zone = false;   // strong judgement zones in the preview, off by default (Kelvin 2026-12-03)
    /** Where a finger catches the notes at the playhead, inverted over the preview (Kelvin 2026-12-04). */
    boolean ranges = false;
    /** Shows 假键 on the timeline (Kelvin 2026-11-02: off by default, they crowd the rows). */
    boolean timelineFakes;
    /** The song's blurred jacket under the preview ({@link #pvJacket()}), or null; made on the first frame. */
    private Texture jacketArt;
    private boolean jacketTried;
    private final Color jacketTint = new Color();
    /** Preview sync hint, in the order of the game's Settings.syncHint values (高亮 is the game default). */
    static final String[] SYNC_LABELS = {"sync：高亮", "sync：增强", "sync：关"};
    /** The four preview buttons sit in a 2 × 2 grid of equal cells (Kelvin 2026-11-02). */
    static final float PV_BTN_W = 118f, PV_BTN_GAP = 6f, PV_GRID_W = PV_BTN_W * 2f + PV_BTN_GAP;
    /**
     * 「导出预览视频」 (Kelvin 2026-12-04 「优先把导出视频写出来」, as the 3D editor's of 2026-11-22: 「从开头3/2/1开始倒计时，
     * 可以选择屏幕比例」): the video being made, a few pictures each frame ({@link #exportStep}); it owns the preview
     * and the window meanwhile.
     */
    private VideoExport export;
    /** 「视频比例」: the screens a preview video can be made for, each as a game screen in pixels; 16:10 at first. */
    static final String[] RATIOS = {"4:3", "3:2", "16:10", "16:9", "2:1", "20:9"};
    private static final int[] RATIO_W = {1600, 1800, 1920, 1920, 2160, 2400};
    private static final int[] RATIO_H = {1200, 1200, 1200, 1080, 1080, 1080};
    int ratio = 2;
    /** Timeline view: first visible beat and visible span in beats. */
    double tlStart = -4.0, tlSpan = 16.0;
    /** Playhead beat this frame. */
    float beat;
    private float autosaveT, wheelAcc, diskCheckT;
    boolean mantleCurtain;
    /** The tablet's 多选 button: a tap adds to (or takes from) the selection, as Ctrl / Shift + click does. */
    private boolean multi;
    /** The statistics panel above the status bar's 统计 button (Kelvin 2026-10-13). */
    final StatsPanel stats = new StatsPanel();
    boolean statsOpen;
    private static final float STATS_X = (TAB ? SB_X : TR) - 8f - StatsPanel.W, STATS_Y = TL_BOTTOM - 6f - StatsPanel.H;
    private final Matrix4 pvMatrix = new Matrix4();
    /** Rectangles of the preview's world as clips of the canvas (the 实机 corner HUD around the pause control). */
    private final CharterPreview.Clip pvClip = new CharterPreview.Clip() {
        @Override
        public void push(float x0, float y0, float x1, float y1) {
            im.pushClip(ux(x0), uy(y1), (x1 - x0) * K, (y1 - y0) * K);
        }

        @Override
        public void pop() {
            im.popClip();
        }
    };
    private final Rectangle box = new Rectangle();
    /** The last {@link #noteBox} turned as the note is drawn: centre, half width, half height, angle (° CCW). */
    private float obX, obY, obW, obH, obDeg;
    private final float[] obPt = new float[2];
    private final com.badlogic.gdx.math.Vector2 obPiv = new com.badlogic.gdx.math.Vector2();
    /**
     * The last {@link #seaFrame}: the 浪花's pivot (world), angle (° CCW, 0 upright), height (world y) and, in
     * reference units from the lanes' axis, its middle and half its length.
     */
    private float sfPx, sfPy, sfDeg, sfY, sfMid, sfHalf;
    // how far the 浪花 of the last seaFrame is slid sideways: its keys ride along (Note.seaSlideAt)
    private float sfSlide;
    /** The last {@link #seaLocal}: the point in the 浪花's upright frame (world units). */
    private float slX, slY;

    // ---- drag state
    private static final int D_NONE = 0, D_PLACE = 1, D_PRESS_NOTE = 2, D_MOVE = 3, D_LENGTH = 4, D_SEEK = 7, D_BOX = 8,
        D_TL_PRESS = 9, D_TL_MOVE = 10, D_PAN = 11,
        D_PV_START = 12, D_PV_END = 13, D_VEIL = 14, D_VEIL_PT = 15, D_KF = 16;
    /** Veil handles: a polygon point's index, the circle's radius dot, or none. */
    private static final int H_NONE = -1, H_RADIUS = -2;
    private int drag;
    /** Audio-row grab: playhead and view at the press, whether it moved, whether it was playing. */
    private double dPanBeat, dPanStart;
    private boolean dPanMoved, dPanPlay;
    /** Preview-band edge drag: the window in beats while dragging (written to song.json on release). */
    private float dPv0, dPv1;
    private boolean dMarked;
    private float dBeat, dApplied, dPressRx, dPressRy;
    private int dLane, dLaneApplied;
    /** The key being placed: how far from {@link #dLane} toward the next lane ({@code Doc.DNote.frac}). */
    private float dFrac;
    private Line dLine;
    private Doc.DNote dNote;
    /** The dragged veil, its handle and the centre shift applied so far (reference units). */
    private Doc.DVeil dVeil;
    private int dHandle;
    private float dVx, dVy;
    /** The veil frame {@link #veilFrame} last set: screen centre, cos / sin of the angle, pixels per unit. */
    private float vcx, vcy, vco, vsn, vks;
    private final ArrayList<Doc.DNote> dSel = new ArrayList<>();
    private final HashMap<Integer, Integer> dLanes = new HashMap<>();
    /** How far toward the next lane the moved keys were when the move began, by uid ({@code Doc.DNote.frac}). */
    private final HashMap<Integer, Float> dFracs = new HashMap<>();
    /** The x the moved bound keys had when the move began, by uid. */
    private final HashMap<Integer, Float> dXs = new HashMap<>();
    private float dXApplied;
    /** A key being placed on a 浪花: the 浪花's uid (0 = in a lane), its x, and how far the 浪花 is from the line. */
    private int dBound;
    private float dX, dShift;
    /**
     * uid of the 浪花 whose 「绑定按键」 is on (Kelvin 2026-11-28), 0 when off: a click on a key in the preview binds
     * it to that 浪花, and the 水滴 / 水流 / Drag tools place keys on it.
     */
    int bindUid;
    /** Field-row bars of this frame: {x0, x1, lane id or LINE_BAR − line channel}. */
    static final int LINE_BAR = -1000;
    private final ArrayList<float[]> bars = new ArrayList<>();
    private final com.badlogic.gdx.math.Vector2 pivot = new com.badlogic.gdx.math.Vector2();
    /** Where a bound key lands, turned with its 浪花 (preview world). */
    private final float[] landPt = new float[2];

    EditorScreen(CharterApp app, Session s) {
        this.app = app;
        this.g = app.g;
        this.im = app.im;
        this.s = s;
        pb = new Playback(app.platform);
        pb.load(s.song.audio);
        if (pb.durationMs() <= 0f) pb.setDurationMs((float) Math.max(30000.0, s.beatToMs(s.doc.lastBeat() + 8f)));
        pb.setSpeed(SPEEDS[speedIdx]);
        wave = new Waveform(s.song.audio);
        pv = app.preview;
        pv.setChart(s.chart);
        insp = new Inspector(this);
        insp.tab = Inspector.NOTE;
    }

    // ================================================================== helpers

    static float ux(float rx) {
        return PX + rx * K;
    }

    static float uy(float ry) {
        return PY + (WTOP - ry) * K;
    }

    static float rxOf(float x) {
        return (x - PX) / K;
    }

    static float ryOf(float y) {
        return WTOP - (y - PY) / K;
    }

    float bx(double b) {
        return (float) (TX + (b - tlStart) / tlSpan * TW);
    }

    double beatAtX(float x) {
        return tlStart + (x - TX) / TW * tlSpan;
    }

    /** @return the snap step in beats (0 when snapping is off). */
    float step() {
        int d = SNAPS[snapIdx];
        return d > 0 ? 1f / d : 0f;
    }

    float snap(float b) {
        float st = step();
        return st > 0f ? Math.round(b / st) * st : Math.round(b * 1000f) / 1000f;
    }

    void seekBeat(float b) {
        pb.seek(s.beatToMs(b));
    }

    static String laneName(int id) {
        return id > 0 ? "+" + id : Integer.toString(id);
    }

    static String lineZh(Line l) {
        return l == Line.UPPER ? "上线" : "下线";
    }

    static String fmtTime(double ms) {
        boolean neg = ms < 0;
        long t = Math.round(Math.abs(ms));
        return (neg ? "-" : "") + String.format(Locale.ROOT, "%02d:%02d.%03d", t / 60000, (t / 1000) % 60, t % 1000);
    }

    // ================================================================== frame

    @Override
    public void frame(float dt) {
        if (export != null) {
            exportStep();
            if (export != null) {                                   // its window alone until it is over
                export.panel(im, g);
                return;
            }
        }
        pb.update();
        if (!Double.isNaN(listenTo) && (!pb.playing() || pb.pos() >= listenTo)) {
            pb.pause();
            listenTo = Double.NaN;
        }
        s.update();
        Chart shown = overlays ? s.chart : s.liveChart();
        if (pv.chart() != shown) pv.setChart(shown);
        checks.update(s, pv);
        double pos = pb.pos();
        beat = (float) s.msToBeat(pos);
        pv.setLive(!overlays, s.diff);
        pv.seek(pos, dt, pb.playing());
        follow();
        keys();
        diskCheckT += dt;
        if (diskCheckT >= 1f && !im.modalOpen()) {
            diskCheckT = 0f;
            if (s.changedOnDisk()) askReload();
        }
        if (s.dirty) {
            autosaveT += dt;
            if (autosaveT >= AUTOSAVE_S) {
                autosaveT = 0f;
                s.lib.autosave(s.song, s.diff, s.doc.toJson());
            }
        }
        if (statsOpen) im.block(STATS_X, STATS_Y, StatsPanel.W, StatsPanel.H);
        preview();
        timeline();
        rail();
        if (TAB) touchBar();
        else statusBar();
        insp.draw();
        topBar();
        if (statsOpen) {
            stats.draw(g, s, STATS_X, STATS_Y);
            // a press anywhere else closes it (the 统计 button toggles it itself)
            if (im.pressed && !im.inside(STATS_X, STATS_Y, StatsPanel.W, StatsPanel.H)
                && !im.inside(SB_X, SB_Y, SB_W, SB_H)) statsOpen = false;
        }
        if (im.released || !im.down) endDrag();
    }

    /** End of the preview window being listened to ({@link #listenPreview}), else NaN. */
    private double listenTo = Double.NaN;

    /** Plays the song's preview window once, like the game's song list (without its fades), then pauses. */
    void listenPreview() {
        pb.pause();
        pb.seek(s.beatToMs(pvBeat(false)));
        pb.play();
        listenTo = s.beatToMs(pvBeat(true));
    }

    /**
     * @return the preview window's start or end in beats: song.json's beat, else its ms (or the game's default) on this
     * tempo.
     */
    float pvBeat(boolean end) {
        float b = end ? s.song.previewEndBeat : s.song.previewStartBeat;
        if (!Float.isNaN(b)) return b;
        return (float) (Math.round(s.msToBeat(end ? s.song.previewEnd() : s.song.previewStart()) * 1000.0) / 1000.0);
    }

    /** Writes the preview window to song.json by beat (Kelvin 2026-10-21); NaN keeps that end where it is shown. */
    void previewTo(float startBeat, float endBeat) {
        float a = Float.isNaN(startBeat) ? pvBeat(false) : startBeat, b = Float.isNaN(endBeat) ? pvBeat(true) : endBeat;
        if (b <= a) im.toast("预览终点要在起点之后");
        else if (!s.lib.setPreview(s.song, a, b, s::beatToMs)) im.toast("song.json 写不进去");
    }

    /** Keeps the playhead inside the timeline view. */
    private void follow() {
        if (pb.playing() && beat > tlStart + tlSpan * 0.85) tlStart = beat - tlSpan * 0.15;
        if (beat < tlStart || beat > tlStart + tlSpan) tlStart = beat - tlSpan * 0.25;
    }

    private void keys() {
        if (im.modalOpen() || im.textFocus()) return;
        boolean c = im.ctrl;
        if (c) {
            if (im.key(Input.Keys.S)) save(null);
            else if (im.key(Input.Keys.Z)) {
                if (im.shift) redo();
                else undo();
            } else if (im.key(Input.Keys.Y)) redo();
            else if (im.key(Input.Keys.C)) copy(false);
            else if (im.key(Input.Keys.X)) copy(true);
            else if (im.key(Input.Keys.V)) paste();
            else if (im.key(Input.Keys.A)) {
                s.sel.clear();
                for (Doc.DNote n : s.doc.notes) s.sel.add(n.uid);
            }
            return;
        }
        if (im.key(Input.Keys.SPACE)) pb.toggle();
        if (im.key(Input.Keys.N)) setTool(tool == T_SELECT ? lastTool : T_SELECT);
        for (int t = T_TAP; t <= T_VEIL; t++) {
            if (im.key(Input.Keys.NUM_0 + t) || im.key(Input.Keys.NUMPAD_0 + t)) setTool(t);
        }
        if (im.key(Input.Keys.NUM_0) || im.key(Input.Keys.NUMPAD_0)) setTool(T_CURTAIN);
        if (im.key(Input.Keys.G)) setTool(T_DRAG);
        if (im.key(Input.Keys.TAB)) s.placeLine = s.placeLine == Line.UPPER ? Line.LOWER : Line.UPPER;
        if (im.key(Input.Keys.FORWARD_DEL) || im.key(Input.Keys.DEL)) {
            if (veilTab() && s.veilSel != 0) deleteVeil();
            else deleteSel();
        }
        if (im.key(Input.Keys.M)) {
            if (im.shift) mirrorUpDown();
            else mirror();
        }
        if (im.key(Input.Keys.D)) insp.applyTemplate(s, s.selected(), 0);
        if (im.key(Input.Keys.K)) kf.toggle();
        if (im.key(Input.Keys.ESCAPE) && statsOpen) statsOpen = false;
        else if (im.key(Input.Keys.ESCAPE) && !im.popupOpen()) {
            if (bindUid != 0) bindUid = 0;
            else if (!s.sel.isEmpty()) s.sel.clear();
            else tool = T_SELECT;
        }
        if (im.key(Input.Keys.LEFT)) stepTime(-1);
        if (im.key(Input.Keys.RIGHT)) stepTime(1);
        if (im.key(Input.Keys.UP)) nudge(1);
        if (im.key(Input.Keys.DOWN)) nudge(-1);
        if (im.key(Input.Keys.HOME)) pb.seek(0);
        if (im.key(Input.Keys.BACK)) back();
    }

    /** Writes the crash-safety copy now (the app goes to the background, where Android may close it). */
    void autosaveNow() {
        if (s.dirty) s.lib.autosave(s.song, s.diff, s.doc.toJson());
    }

    /** Ctrl or Shift held, or the tablet's 多选 on: a click adds to the selection. */
    private boolean adding() {
        return im.shift || im.ctrl || multi;
    }

    /** Moves the playhead to the previous / next snap line. */
    void stepTime(int dir) {
        float st = step() > 0f ? step() : 0.25f;
        float b = Math.round(beat / st) * st;
        if (dir > 0 && b <= beat + 1e-4f) b += st;
        if (dir < 0 && b >= beat - 1e-4f) b -= st;
        seekBeat(b);
    }

    private void wheelTime() {
        if (im.ctrl) {
            float f = (float) Math.pow(1.25, im.wheel);
            double px = (beat - tlStart) / tlSpan;
            tlSpan = Math.max(2.0, Math.min(512.0, tlSpan * f));
            tlStart = beat - px * tlSpan;
            return;
        }
        wheelAcc += im.wheel;
        while (wheelAcc >= 1f) {
            stepTime(1);
            wheelAcc -= 1f;
        }
        while (wheelAcc <= -1f) {
            stepTime(-1);
            wheelAcc += 1f;
        }
    }

    // ================================================================== commands

    void undo() {
        if (s.undo()) im.toast("撤销");
    }

    void redo() {
        if (s.redo()) im.toast("重做");
    }

    void save(Runnable after) {
        if (s.changedOnDisk()) {
            Im.Modal m = new Im.Modal("谱面文件在编辑器外被改过", "现在保存会盖掉别的程序（比如写谱辅助）对「" + s.file.name() + "」的改动。",
                new String[]{"重新载入", "仍然保存", "取消"}, (b, t) -> {
                    if (b == 0) reload();
                    else if (b == 1) {
                        s.keepMine();
                        save(after);
                    }
                });
            m.danger = 1;
            im.open(m);
            return;
        }
        try {
            s.save();
            autosaveT = 0f;
            im.toast(checks.problems > 0 ? "已保存 · 有 " + checks.problems + " 项检查提示（见「谱面」页）" : "已保存");
            if (after != null) after.run();
        } catch (RuntimeException e) {
            im.open(new Im.Modal("保存失败", String.valueOf(e.getMessage()), new String[]{"好"}, (b, t) -> { }));
        }
    }

    /** The chart file changed outside the editor (Kelvin 2026-10-13): reload it or keep the editor's version. */
    void askReload() {
        String msg = "「" + s.file.name() + "」被别的程序改过（比如写谱辅助）。"
            + (s.dirty ? "重新载入会换成文件里的版本，你没保存的改动按 Ctrl+Z 能找回，也存在自动保存里。" : "重新载入就能看到新的内容。");
        im.open(new Im.Modal("谱面文件在编辑器外被改过", msg, new String[]{"重新载入", "保留编辑器里的"}, (b, t) -> {
            if (b == 0) reload();
            else s.keepMine();
        }));
    }

    /** The top bar's 重新载入: asks first when there are unsaved changes. */
    void reloadButton() {
        if (!s.dirty) {
            reload();
            return;
        }
        im.open(new Im.Modal("重新载入谱面文件", "会换成文件里的版本。你没保存的改动按 Ctrl+Z 能找回，也存在自动保存里。",
            new String[]{"重新载入", "取消"}, (b, t) -> {
                if (b == 0) reload();
            }));
    }

    void reload() {
        try {
            s.reload();
            autosaveT = 0f;
            im.toast("已重新载入 " + s.file.name());
        } catch (Exception e) {
            im.open(new Im.Modal("载入失败", String.valueOf(e.getMessage()), new String[]{"好"}, (b, t) -> { }));
        }
    }

    void copy(boolean cut) {
        ArrayList<Doc.DNote> sel = s.selected();
        if (sel.isEmpty()) return;
        clipboard.clear();
        for (Doc.DNote n : sel) clipboard.add(n.copy(false));
        if (cut) deleteSel();
        im.toast((cut ? "已剪切 " : "已复制 ") + sel.size() + " 个音符");
    }

    /**
     * Pastes the copied notes so that the earliest lands on the snap line at (or after) the playhead.
     * Like moving a judgement, relative events follow and absolute events keep their beats (Kelvin 2026-10-13).
     */
    void paste() {
        if (clipboard.isEmpty()) return;
        float base = Float.MAX_VALUE;
        for (Doc.DNote n : clipboard) base = Math.min(base, n.judgement);
        float at = snap(beat);
        if (at < beat - 1e-4f && step() > 0f) at += step();
        s.mark();
        s.sel.clear();
        for (Doc.DNote c : clipboard) {
            Doc.DNote n = c.copy(false);
            n.retime(at - base);
            if (n.inLane() && s.doc.lane(n.lane) == null) {
                if (s.doc.laneCount == 0) s.doc.ensureLane(n.lane);
                else n.lane = s.doc.lanes.get(s.doc.lanes.size() / 2).id;
            }
            s.doc.notes.add(n);
            s.sel.add(n.uid);
        }
        s.changed(false);
        im.toast("已粘贴 " + clipboard.size() + " 个音符");
    }

    void deleteSel() {
        if (s.sel.isEmpty()) return;
        s.mark();
        s.doc.notes.removeIf(n -> s.sel.contains(n.uid));
        s.sel.clear();
        s.changed(false);
    }

    /** Deletes the selected veil or curtain (漩涡 / 水帘 page). */
    void deleteVeil() {
        Doc.DVeil v = selVeil();
        if (v == null) return;
        s.mark();
        if (!s.doc.veils.remove(v)) s.doc.curtains.remove(v);
        s.veilSel = 0;
        s.changed(false);
    }

    /** Mirrors the selected notes left ↔ right (lane order, rotation and the pivot's x). */
    void mirror() {
        ArrayList<Doc.DNote> sel = s.selected();
        if (sel.isEmpty()) {
            im.toast("先选中音符");
            return;
        }
        s.mark();
        int count = s.doc.lanes.size();
        for (Doc.DNote n : sel) {
            if (n.inLane()) {
                int i = s.doc.laneIndex(n.lane);
                if (i >= 0 && n.frac > 0f && i + 1 < count) {       // between lanes i and i + 1: mirrored between them
                    n.lane = s.doc.lanes.get(count - 2 - i).id;
                    n.frac = 1f - n.frac;
                } else if (i >= 0) n.lane = s.doc.lanes.get(count - 1 - i).id;
            } else if (n.bound != 0) n.seaX = -n.seaX;
            n.spanX = -n.spanX;                                  // a 浪花 of its own length (8.16)
            for (Doc.Ev e : n.rot) {
                e.from = -e.from;
                e.to = -e.to;
            }
            for (Doc.Ev e : n.offEv) {
                e.from = -e.from;
                e.to = -e.to;
            }
            // the orbit centre is a point of the 1920-wide reference frame
            n.orbitX = Field.REF_W - n.orbitX;
            for (Doc.Ev e : n.orbXEv) {
                e.from = Field.REF_W - e.from;
                e.to = Field.REF_W - e.to;
            }
            // the orbit's angle (0° right, counter-clockwise) mirrors to 180° − a
            if (!Float.isNaN(n.orbitAngle)) n.orbitAngle = 180f - n.orbitAngle;
            for (Doc.Ev e : n.orbAngEv) {
                e.from = 180f - e.from;
                e.to = 180f - e.to;
            }
            n.pivotX = -n.pivotX;
            n.waveSpeed = -n.waveSpeed;
            n.offsetX = -n.offsetX;
        }
        s.changed(false);
    }

    /**
     * Mirrors the selected notes top ↔ bottom (Kelvin 2026-10-22): sky ↔ ground with the same lane, beat and fall.
     * A sky note's frame is the ground one turned 180°, so the rotation and the pivot's x change sign as well.
     */
    void mirrorUpDown() {
        ArrayList<Doc.DNote> sel = s.selected();
        if (sel.isEmpty()) {
            im.toast("先选中音符");
            return;
        }
        s.mark();
        for (Doc.DNote n : sel) {
            n.line = n.line == Line.UPPER ? Line.LOWER : Line.UPPER;
            for (Doc.Ev e : n.rot) {
                e.from = -e.from;
                e.to = -e.to;
            }
            n.pivotX = -n.pivotX;
            // the orbit centre is a point of the 1200-high reference frame
            n.orbitY = Field.REF_H - n.orbitY;
            for (Doc.Ev e : n.orbYEv) {
                e.from = Field.REF_H - e.from;
                e.to = Field.REF_H - e.to;
            }
            if (!Float.isNaN(n.orbitAngle)) n.orbitAngle = -n.orbitAngle;
            for (Doc.Ev e : n.orbAngEv) {
                e.from = -e.from;
                e.to = -e.to;
            }
        }
        s.changed(false);
    }

    /** Moves the selected notes by one snap step in time. */
    private void nudge(int dir) {
        ArrayList<Doc.DNote> sel = s.selected();
        if (sel.isEmpty()) return;
        float st = step() > 0f ? step() : 0.25f;
        s.mark();
        for (Doc.DNote n : sel) n.retime(dir * st);
        s.changed(false);
    }

    void jump(Checks.Item it) {
        if (!it.uids.isEmpty()) {
            s.sel.clear();
            s.sel.addAll(it.uids);
        }
        if (it.veil != 0) {
            s.veilSel = it.veil;
            insp.tab = Inspector.VEIL;
        }
        if (!Float.isNaN(it.beat)) {
            pb.pause();
            seekBeat(it.beat - 0.5f);
        }
    }

    // ================================================================== leaving

    void back() {
        confirmLeave(() -> app.show(new LibraryScreen(app, s.song)));
    }

    /** Runs {@code go} now, or after asking what to do with unsaved changes. */
    void confirmLeave(Runnable go) {
        if (!s.dirty) {
            go.run();
            return;
        }
        Im.Modal m = new Im.Modal("还没保存", "「" + s.song.name() + " · " + Gfx.diffName(s.diff) + "」有没保存的修改。",
            new String[]{"保存", "不保存", "取消"}, (b, t) -> {
                if (b == 0) save(go);
                else if (b == 1) {
                    s.lib.autosave(s.song, s.diff, s.doc.toJson());
                    go.run();
                }
            });
        m.danger = 1;
        im.open(m);
    }

    @Override
    public void close(Runnable quit) {
        confirmLeave(quit);
    }

    /** Switches to another difficulty of the song (offers to create a missing one). */
    void switchDiff(Difficulty d) {
        if (d == s.diff) return;
        confirmLeave(() -> {
            if (s.song.diffs[d.ordinal()].exists()) {
                openDiff(d);
                return;
            }
            Im.Modal m = new Im.Modal("新建 " + Gfx.diffName(d), "这首歌还没有 " + Gfx.diffName(d) + " 难度，要新建一个吗？",
                new String[]{"空白", "复制 " + Gfx.diffName(s.diff), "取消"}, (b, t) -> {
                    if (b != 0 && b != 1) return;
                    try {
                        s.lib.createDiff(s.song, d, b == 1 ? s.diff : null);
                        openDiff(d);
                    } catch (Exception e) {
                        im.toast("新建失败：" + e.getMessage());
                    }
                });
            m.primary = 1;
            im.open(m);
        });
    }

    private void openDiff(Difficulty d) {
        try {
            s = Session.open(s.lib, s.song, d);
            pv.setChart(s.chart);
            im.unfocus();
        } catch (Exception e) {
            im.open(new Im.Modal("打不开", d.fileName() + "：" + e.getMessage(), new String[]{"好"}, (b, t) -> { }));
        }
    }

    @Override
    public void dispose() {
        if (export != null) export.dispose();
        pb.dispose();
        if (jacketArt != null) jacketArt.dispose();
    }

    // ================================================================== preview

    /**
     * @return the note's box at beat {@code b} in preview world coordinates (y up, reference y − 60), or false when not
     * on screen: the upright box around it, turned as drawn in {@link #obX} and the rest ({@link #orient}).
     */
    private boolean noteBox(Doc.DNote d, float b, Rectangle r) {
        Note n = s.note(d);
        if (n == null || s.chart == null) return false;
        if (!(b < d.judgement || (d.sustained() && b < d.end()))) return false;
        float pos = b < d.judgement ? n.positionAt(b) : Math.max(0f, n.positionAt(b)); // a held one: as the game
        if (pos >= Note.HIDDEN_POSITION - 1f || pos < -16000f / 9f) return false;
        GameEngine e = pv.engine();
        LaneLayout lay = e.layout();
        boolean up = d.line == Line.UPPER;
        float ly = e.landY(n), dp = pos - pv.drawShift(d.type), far = dp + pv.bodyShift(d.type, dp);
        float y = up ? ly - far : ly + far;
        float x0, w;
        if (n.free()) {                                         // bound to a 浪花: no lane, its own x
            w = Math.max(pv.headWidth(lay.keyWidth(n)), 30f);
            x0 = lay.keyCentre(n) - w * 0.5f;
        } else if (d.inLane()) {
            int i = lay.indexOf(d.lane);
            if (i < 0) return false;
            w = Math.max(pv.headWidth(lay.width(i)), 30f);
            x0 = (d.frac > 0f ? lay.keyCentre(n) : lay.centre(i)) + n.offsetXAt(b) * Field.kx() - w * 0.5f;
        } else if (n.spanned()) {                              // a 浪花 of its own length (8.16), slid by 横移
            w = Math.max(n.spanWidth() * Field.kx(), 30f);
            x0 = lay.axis() + (n.spanX() + n.offsetXAt(b)) * Field.kx() - w * 0.5f;
        } else {
            x0 = lay.fieldLeft();
            w = lay.fieldRight() - x0;
        }
        float h = Math.max(pv.noteHeight(), 28f);
        float tail = d.sustained() ? n.tailHeightAt(b) : 0f;
        // the head sits on the far side of its drawn position (like the game draws it), the tail beyond it
        float lo = up ? y - h - tail : y;
        float hi = up ? y : y + h + tail;
        r.set(x0, lo, w, hi - lo);
        NoteOrbit o = n.orbit();
        if (o != null && o.polar()) {
            // 公转 with a radius: while it lasts the head's centre is the radius from the centre at the orbit's angle
            if (n.inOrbitSpan(b)) {
                float r0 = o.radiusAt(b), a0 = o.angleAt(b);
                float cx = Field.x(o.xAt(b)) + r0 * MathUtils.cosDeg(a0) * Field.kx();
                float cy = o.conflict() == NoteOrbit.CONFLICT_MOVE ? r.y + r.height * 0.5f
                    : Field.y(o.yAt(b)) + r0 * MathUtils.sinDeg(a0) * Field.ky();
                r.setPosition(cx - w * 0.5f, cy - r.height * 0.5f);
            }
        } else if (o != null) {
            // 公转: the box's centre turns about the orbit's starting centre and moves with it (NoteShapes.anchorX)
            float vx = (r.x + w * 0.5f - Field.x(o.x())) / Field.kx(), vy = (r.y + r.height * 0.5f - Field.y(o.y()))
                / Field.ky();
            float a = n.angleAt(b), cos = MathUtils.cosDeg(a), sin = MathUtils.sinDeg(a);
            r.setPosition(Field.x(o.xAt(b)) + (cos * vx - sin * vy) * Field.kx() - w * 0.5f,
                Field.y(o.yAt(b)) + (sin * vx + cos * vy) * Field.ky() - r.height * 0.5f);
        }
        orient(d, n, b, r);
        return true;
    }

    /**
     * The box of note {@code n} at beat {@code b} for the keyframe marks.
     *
     * @param out {centre x, centre y, half width, half height} in UI px and the angle in degrees
     * @return false when the preview does not draw the note then
     */
    boolean kfBox(Doc.DNote n, float b, float[] out) {
        if (!noteBox(n, b, box)) return false;
        out[0] = ux(obX);
        out[1] = uy(obY);
        out[2] = obW * K;
        out[3] = obH * K;
        out[4] = obDeg;
        return true;
    }

    /**
     * Turns the last {@link #noteBox} as the game draws the note (Kelvin 2026-12-02: 「他们的碰撞箱--所有物件的碰撞箱--能不能也
     * 跟着旋转角度变啊」): from upright box {@code r} into {@link #obX} and the rest, by the note's angle about its pivot (a
     * turned 浪花 about its bar's middle, a 公转 key about its own centre), a key on a turned 浪花 also with the 浪花
     * (8.14); {@code r} becomes the upright box around it.
     */
    private void orient(Doc.DNote d, Note n, float b, Rectangle r) {
        obW = r.width * 0.5f;
        obH = r.height * 0.5f;
        obX = r.x + obW;
        obY = r.y + obH;
        obDeg = 0f;
        float a = n.angleAt(b);
        boolean tide = !n.free() && !d.inLane();
        if (tide && !NoteShapes.turned(a)) a = 0f;
        if (a != 0f) {
            if (n.orbit() == null && pivotPoint(d, b, obPiv)) turnBox(obPiv.x, obPiv.y, a);
            else turnBox(obX, obY, a);
            // a 浪花 across the window is drawn longer turned, to cross it (NoteShapes.TIDE_TURN_MIN_COS)
            if (tide && !n.spanned()) obW /= Math.max(Math.abs(MathUtils.cosDeg(a)), NoteShapes.TIDE_TURN_MIN_COS);
        }
        if (n.free()) {                                         // on a turned 浪花 the key turns with it (8.14)
            float x0 = obX, y0 = obY;
            obPt[0] = x0 + 100f;
            obPt[1] = y0;
            if (pv.seaPoint(n, b, obPt)) {
                float ex = obPt[0], ey = obPt[1];
                obPt[0] = x0;
                obPt[1] = y0;
                pv.seaPoint(n, b, obPt);
                obX = obPt[0];
                obY = obPt[1];
                obDeg += MathUtils.atan2(ey - obY, ex - obX) * MathUtils.radiansToDegrees;
            }
        }
        float c = Math.abs(MathUtils.cosDeg(obDeg)), sn = Math.abs(MathUtils.sinDeg(obDeg));
        float hx = c * obW + sn * obH, hy = sn * obW + c * obH;
        if (obDeg != 0f) r.set(obX - hx, obY - hy, 2f * hx, 2f * hy);
    }

    /** Turns the {@link #orient} box {@code a} degrees about world point {@code (px, py)}. */
    private void turnBox(float px, float py, float a) {
        float c = MathUtils.cosDeg(a), sn = MathUtils.sinDeg(a), dx = obX - px, dy = obY - py;
        obX = px + c * dx - sn * dy;
        obY = py + sn * dx + c * dy;
        obDeg += a;
    }

    /** @return whether world point {@code (x, y)} is in the last {@link #noteBox} as turned, grown by {@code pad}. */
    private boolean inBox(float x, float y, float pad) {
        float c = MathUtils.cosDeg(obDeg), sn = MathUtils.sinDeg(obDeg), dx = x - obX, dy = y - obY;
        return Math.abs(c * dx + sn * dy) <= obW + pad && Math.abs(c * dy - sn * dx) <= obH + pad;
    }

    /** @return true when the last {@link #noteBox} is drawn slanted (not a multiple of 90°). */
    private boolean slanted() {
        return Math.abs(MathUtils.sinDeg(obDeg) * MathUtils.cosDeg(obDeg)) > 1e-3f;
    }

    /**
     * Outlines the last {@link #noteBox} grown by {@code grow} UI px: a rounded box ({@code x, y, w, h} in UI px)
     * upright, else the turned box.
     */
    private void outline(float x, float y, float w, float h, float grow, float width, Color c, float a) {
        if (!slanted()) {
            g.stroke(x - grow, y - grow, w + 2f * grow, h + 2f * grow, 5f, width, c, a);
            return;
        }
        float cs = MathUtils.cosDeg(obDeg), sn = MathUtils.sinDeg(obDeg), gw = obW + grow / K, gh = obH + grow / K;
        for (int k = 0; k < 4; k++) { // corners (−,−) (+,−) (+,+) (−,+), each to the next
            int j = (k + 1) & 3;
            float lx0 = k == 0 || k == 3 ? -gw : gw, ly0 = k < 2 ? -gh : gh;
            float lx1 = j == 0 || j == 3 ? -gw : gw, ly1 = j < 2 ? -gh : gh;
            g.line(ux(obX + cs * lx0 - sn * ly0), uy(obY + sn * lx0 + cs * ly0), ux(obX + cs * lx1 - sn * ly1),
                uy(obY + sn * lx1 + cs * ly1), width, c, a);
        }
    }

    /** Sets {@link #obPt} to the world point of the last {@link #noteBox}'s sustain handle: the far end's middle. */
    private void handlePt(Doc.DNote n) {
        float ly = n.line == Line.UPPER ? -obH : obH;
        obPt[0] = obX - MathUtils.sinDeg(obDeg) * ly;
        obPt[1] = obY + MathUtils.cosDeg(obDeg) * ly;
    }

    /**
     * @return whether the point note {@code d} turns about (its pivot, CHART_FORMAT §6.1.1) is on screen at beat
     *         {@code b}, set into {@code out} in preview world coordinates (y up): its origin (head centre, MINE
     *         body or LANE MINE base centre, a TIDE bar's middle on screen) plus the pivot in its frame, turned
     *         180° on the sky line, as the game places it at note size 1
     */
    private boolean pivotPoint(Doc.DNote d, float b, com.badlogic.gdx.math.Vector2 out) {
        Note n = s.note(d);
        if (n == null || s.chart == null) return false;
        if (!(b < d.judgement || (d.sustained() && b < d.end()))) return false;
        float pos = b < d.judgement ? n.positionAt(b) : Math.max(0f, n.positionAt(b)); // a held one: as the game
        if (pos >= Note.HIDDEN_POSITION - 1f || pos < -16000f / 9f) return false;
        GameEngine e = pv.engine();
        LaneLayout lay = e.layout();
        float x, h;
        if (n.free()) {
            x = lay.keyCentre(n);
            h = pv.noteHeight();
        } else if (d.inLane()) {
            int i = lay.indexOf(d.lane);
            if (i < 0) return false;
            x = (d.frac > 0f ? lay.keyCentre(n) : lay.centre(i)) + n.offsetXAt(b) * Field.kx();
            h = d.type == NoteType.MINE ? pv.mineHeight() : pv.noteHeight();
        } else if (n.spanned()) {                              // a 浪花 of its own length turns about its middle
            x = lay.axis() + (n.spanX() + n.offsetXAt(b)) * Field.kx();
            h = pv.tideHeight();
        } else {
            float l = Math.max(lay.fieldLeft(), LaneLayout.VIEW_LEFT),
                r = Math.min(lay.fieldRight(), LaneLayout.VIEW_RIGHT);
            x = l < r ? 0.5f * (l + r) : 0.5f * (lay.fieldLeft() + lay.fieldRight());
            h = pv.tideHeight();
        }
        NoteOrbit o = n.orbit();
        if (o != null) {
            out.set(Field.x(o.xAt(b)), Field.y(o.yAt(b)));
            return true;
        }
        boolean up = d.line == Line.UPPER;
        float ly = e.landY(n), dp = pos - pv.drawShift(d.type), off = dp + pv.bodyShift(d.type, dp) + h * 0.5f + d.pivotY;
        out.set(up ? x - d.pivotX : x + d.pivotX, up ? ly - off : ly + off);
        return true;
    }

    /**
     * @return the note under the preview world point (smallest box wins), or null; with {@code seen} only a note drawn
     *         at this beat counts, so a placing tool clicks through a transparent one (Kelvin 2026-12-03
     *         「现在无法正常放置普通浪花」: in My Soul 352~410 a 浪花水雷 at opacity 0 held its 2000-high band over the
     *         whole preview and took every click and right-click); the 选择 tool still picks it
     */
    private Doc.DNote noteAt(float rx, float ry, boolean seen) {
        Doc.DNote best = null;
        float bestArea = Float.MAX_VALUE, pad = 6f * TOUCH / K;
        for (Doc.DNote n : s.doc.notes) {
            if (!noteBox(n, beat, box) || !inBox(rx, ry, pad)) continue;
            if (seen && !drawn(n)) continue;
            float area = obW * obH;
            if (area < bestArea) {
                best = n;
                bestArea = area;
            }
        }
        return best;
    }

    /** @return true when note {@code d} is drawn at all at the preview beat (its opacity above 0). */
    private boolean drawn(Doc.DNote d) {
        Note n = s.note(d);
        return n != null && n.shownOpacityAt(beat) > 0f;
    }

    /** @return distance from {@code line} towards where its notes come from. */
    private float dist(Line line, float ry) {
        float ly = pv.engine().lineY(line);
        return line == Line.UPPER ? ly - ry : ry - ly;
    }

    /** @return the beat a default-approach note at {@code ry} has (the placement mapping). */
    private float beatAtRef(Line line, float ry) {
        return beat + Math.max(0f, dist(line, ry)) / spd();
    }

    /** @return the 浪花 whose 「绑定按键」 is on, or null. */
    private Doc.DNote bindTide() {
        Doc.DNote t = bindUid != 0 ? s.doc.byUid(bindUid) : null;
        return t != null && Doc.carrier(t.type) ? t : null;
    }

    /** @return true while the tool in hand places keys on the 浪花 whose 「绑定按键」 is on. */
    private boolean bindPlacing() {
        return bindTide() != null && (tool == T_TAP || tool == T_HOLD || tool == T_DRAG);
    }

    /** @return how far the 浪花 {@code tide} is now from {@code line} in preview world y (0 when it is not built). */
    private float seaShift(Doc.DNote tide, Line line) {
        Note gn = tide != null ? s.note(tide) : null;
        if (gn == null || s.chart == null) return 0f;
        return Field.y(new Sea(gn, s.chart.lineEvents()).yAt(beat)) - pv.engine().lineY(line);
    }

    /** @return the x a bound key gets at preview world x {@code rx}: from the lanes' axis, in steps of 10. */
    private static float freeX(LaneLayout lay, float rx) {
        return MathUtils.clamp(Math.round((rx - lay.axis()) / Field.kx() / 10f) * 10f, -960f, 960f);
    }

    /**
     * Binds key {@code n} to the 浪花 {@code tide}; a lane key keeps where it is on screen, taken into the 浪花's own
     * frame ({@link #seaFrame}) and snapped to it.
     */
    private void bind(Doc.DNote n, Doc.DNote tide, LaneLayout lay) {
        Note gn = s.note(n);
        s.mark();
        if (n.bound == 0) {
            if (seaFrame(tide) && noteBox(n, beat, box)) {
                seaLocal(obX, obY);
                n.seaX = seaX(slX);
            } else {
                n.seaX = gn != null ? freeX(lay, lay.keyCentre(gn)) : 0f;
            }
        }
        n.bound = tide.uid;
        n.frac = 0f;
        s.select(n, false);
        s.changed(false);
    }

    // ---- the 浪花's own frame (Kelvin 2026-12-02: 「对于绑线类的按键，生成一个属于这个浪花自己的坐标系，绑线过程中吸附到浪花
    // 自己的坐标系上」)

    /**
     * Sets the 浪花 {@code tide}'s own frame at the playhead, the one its keys are drawn in before they turn with it
     * (NoteRenderer.seaTurn): x along its bar, y its keys' fall, turned by its angle about its pivot (its bar's middle,
     * half its thickness in, moved by its pivot); upright when it is not turned.
     *
     * @return false when it is not built
     */
    private boolean seaFrame(Doc.DNote tide) {
        Note t = tide != null ? s.note(tide) : null;
        if (t == null || s.chart == null) return false;
        LaneLayout lay = pv.engine().layout();
        float a = t.angleAt(beat);
        sfDeg = NoteShapes.turned(a) ? a : 0f;
        sfY = Field.y(new Sea(t, s.chart.lineEvents()).yAt(beat));
        sfSlide = t.offsetXAt(beat);
        float ox;
        if (t.spanned()) {
            sfMid = t.spanX();
            sfHalf = t.spanWidth() * 0.5f;
            ox = lay.axis() + (t.spanX() + t.offsetXAt(beat)) * Field.kx();
        } else {
            float l = Math.max(lay.fieldLeft(), LaneLayout.VIEW_LEFT),
                r = Math.min(lay.fieldRight(), LaneLayout.VIEW_RIGHT);
            ox = l < r ? 0.5f * (l + r) : 0.5f * (lay.fieldLeft() + lay.fieldRight());
            sfMid = 0f;
            sfHalf = Math.round((lay.fieldRight() - lay.fieldLeft()) * 0.5f / Field.kx());
            // drawn longer turned, to cross the window (NoteShapes.TIDE_TURN_MIN_COS)
            if (sfDeg != 0f) sfHalf /= Math.max(Math.abs(MathUtils.cosDeg(sfDeg)), NoteShapes.TIDE_TURN_MIN_COS);
        }
        boolean up = t.isUpper();
        // where the 浪花 is drawn: its leading edge (its keys' midlines land tideShift, half its bar, past it), half its bar in
        float edge = up ? sfY + pv.tideShift() : sfY - pv.tideShift();
        float oy = up ? edge - pv.tideHeight() * 0.5f : edge + pv.tideHeight() * 0.5f;
        float vx = t.pivotX() * Field.kx(), vy = t.pivotY() * Field.ky();
        sfPx = up ? ox - vx : ox + vx;
        sfPy = up ? oy - vy : oy + vy;
        return true;
    }

    /** Sets {@link #slX}, {@link #slY} to world point {@code (x, y)} in the last {@link #seaFrame}, upright. */
    private void seaLocal(float x, float y) {
        if (sfDeg == 0f) {
            slX = x;
            slY = y;
            return;
        }
        float c = MathUtils.cosDeg(sfDeg), sn = MathUtils.sinDeg(sfDeg), dx = x - sfPx, dy = y - sfPy;
        slX = sfPx + c * dx + sn * dy;
        slY = sfPy + c * dy - sn * dx;
    }

    /** Sets {@link #obPt} to where point {@code (x, y)} of the last {@link #seaFrame}, upright, is in the world. */
    private void seaWorld(float x, float y) {
        float c = MathUtils.cosDeg(sfDeg), sn = MathUtils.sinDeg(sfDeg), dx = x - sfPx, dy = y - sfPy;
        obPt[0] = sfDeg == 0f ? x : sfPx + c * dx - sn * dy;
        obPt[1] = sfDeg == 0f ? y : sfPy + sn * dx + c * dy;
    }

    /**
     * @return the x a key on the last {@link #seaFrame}'s 浪花 gets at upright x {@code ux}: from the lanes' axis, in
     *         steps of 10 from the 浪花's middle, on its bar
     */
    private float seaX(float ux) {
        float x = (ux - pv.engine().layout().axis()) / Field.kx() - sfSlide; // less the 浪花's slide
        return MathUtils.clamp(sfMid + Math.round((x - sfMid) / 10f) * 10f, sfMid - sfHalf, sfMid + sfHalf);
    }

    /** A line between upright points of the last {@link #seaFrame}, turned with it. */
    private void seaLine(float x0, float y0, float x1, float y1, float w, Color c, float a, boolean dash) {
        seaWorld(x0, y0);
        float u0 = ux(obPt[0]), v0 = uy(obPt[1]);
        seaWorld(x1, y1);
        if (dash) g.dashed(u0, v0, ux(obPt[0]), uy(obPt[1]), w, 6f, c, a);
        else g.line(u0, v0, ux(obPt[0]), uy(obPt[1]), w, c, a);
    }

    /**
     * The 浪花 {@code tide}'s own frame, turned with it: its snap lines along its bar for keys coming from
     * {@code line}, lines across it every 100 from its middle (the middle brighter) and its middle marked.
     */
    private void seaGrid(Doc.DNote tide, Line line) {
        if (!seaFrame(tide)) return;
        float st = step() > 0f ? step() : 0.25f, axis = pv.engine().layout().axis(), kx = Field.kx();
        boolean up = line == Line.UPPER;
        float mid = sfMid + sfSlide; // where its middle is slid to
        float x0 = axis + (mid - sfHalf) * kx, x1 = axis + (mid + sfHalf) * kx;
        int k0 = (int) Math.ceil(beat / st - 1e-4), k1 = (int) Math.floor((beat + 2.2f) / st);
        if (k1 - k0 > 80) k1 = k0 + 80;
        for (int k = k0; k <= k1; k++) {
            float b = k * st, d = (b - beat) * spd(), y = up ? sfY - d : sfY + d;
            boolean whole = Math.abs(b - Math.round(b)) < 1e-3f;
            seaLine(x0, y, x1, y, 1f, Gfx.WAVE, whole ? 0.32f : 0.13f, false);
        }
        float reach = (k1 * st - beat) * spd(), yFar = up ? sfY - reach : sfY + reach;
        for (int j = -(int) (sfHalf / 100f); j <= (int) (sfHalf / 100f); j++) {
            float x = axis + (mid + j * 100f) * kx;
            seaLine(x, sfY, x, yFar, 1f, Gfx.WAVE, j == 0 ? 0.5f : 0.12f, false);
        }
        seaWorld(axis + mid * kx, sfY);
        g.disc(ux(obPt[0]), uy(obPt[1]), 4f, Gfx.WAVE);
    }

    /**
     * @return the default fall's speed at the playhead (ref units per beat; slower under 统一流速 with a lower flow BPM).
     */
    private float spd() {
        return s.doc.speed(beat);
    }

    private void laneMark(LaneLayout lay, int id, float upY, float lowY, float fill) {
        int i = lay.indexOf(id);
        if (i < 0) return;
        float x0 = ux(lay.left(i)), w = lay.width(i) * K;
        float yt = uy(Math.max(upY, lowY)), yb = uy(Math.min(upY, lowY));
        g.rect(x0, yt, w, yb - yt, Gfx.GND, fill);
        g.line(x0, yt, x0, yb, 2f, Gfx.GND, 0.8f);
        g.line(x0 + w, yt, x0 + w, yb, 2f, Gfx.GND, 0.8f);
    }

    /** Picks a tool; 漩涡 / 水帘 also open their tab, whose list and card they work with. */
    void setTool(int t) {
        tool = t;
        if (t != T_SELECT) lastTool = t;
        if (t == T_VEIL || t == T_CURTAIN) {
            mantleCurtain = t == T_CURTAIN;
            insp.tab = Inspector.VEIL;
        }
    }

    /** @return true for the 漩涡 and 水帘 tools. */
    private boolean veilTool() {
        return tool == T_VEIL || tool == T_CURTAIN;
    }

    private NoteType placeType() {
        switch (tool) {
            case T_TAP: return NoteType.TAP;
            case T_HOLD: return NoteType.HOLD;
            case T_DRAG: return NoteType.DRAG;
            case T_MINE:
            case T_LMINE: return NoteType.MINE;
            case T_TMINE:
            case T_TSMINE: return NoteType.TIDE_MINE;
            default: return NoteType.UNIVERSAL;
        }
    }

    /** @return true for the tools that place a long note (水流 and the three long kinds); drag sets the length. */
    private boolean longTool() {
        return tool == T_HOLD || tool == T_LMINE || tool == T_TSTREAM || tool == T_TSMINE;
    }

    private boolean placing() {
        return (tool >= T_TAP && tool <= T_TSMINE) || tool == T_DRAG;
    }

    /**
     * Steps per lane of a 水滴, 水流, Drag, 水雷 or 轨道水雷 placed or moved on a judgement line: they go anywhere, not
     * only into a lane (Kelvin 2026-12-03 「直接把下面的这个判定线也允许放置无轨按键吧，drag和drop分开处理太麻烦了」;
     * Drags took quarters before; 水雷 since 2026-12-04), a twentieth of the way from one lane's centre to the next.
     */
    static final int SPOTS = 20;

    /** @return true for the tools whose keys go anywhere along the line ({@link #SPOTS}): 水滴, 水流, Drag, 水雷, 轨道水雷 */
    private boolean spotTool() {
        return tool == T_TAP || tool == T_HOLD || tool == T_DRAG || tool == T_MINE || tool == T_LMINE;
    }

    /**
     * The place under x (reference units) of a key placed or moved along the line: the lane at or below it and how
     * far toward the next lane, in {@link #SPOTS} steps, as the game places a decimal lane.
     *
     * @return lane index × {@link #SPOTS} + steps, −1 outside the lanes
     */
    private static int keySpot(LaneLayout lay, float rx) {
        int i = lay.indexAtX(rx);
        if (i < 0) return -1;
        int best = i * SPOTS, last = (lay.count() - 1) * SPOTS;
        float bd = Float.MAX_VALUE;
        for (int q = Math.max(0, i * SPOTS - SPOTS / 2); q <= Math.min(last, i * SPOTS + SPOTS / 2); q++) {
            float d = Math.abs(dragX(lay, q / SPOTS, (q % SPOTS) / (float) SPOTS) - rx);
            if (d < bd) {
                bd = d;
                best = q;
            }
        }
        return best;
    }

    /** @return the centre of a key in lane index {@code i}, {@code f} of the way to the next lane (the game's rule) */
    private static float dragX(LaneLayout lay, int i, float f) {
        if (f <= 0f || i + 1 >= lay.count()) return lay.centre(i);
        float border = (lay.right(i) + lay.left(i + 1)) * 0.5f;
        if (f <= 0.5f) return lay.centre(i) + (border - lay.centre(i)) * f * 2f;
        return border + (lay.centre(i + 1) - border) * (f - 0.5f) * 2f;
    }

    /** @return true for the tools whose notes take a line's whole zone (the four 浪花 kinds), not a lane. */
    private boolean laneless() {
        return tool >= T_TIDE && tool <= T_TSMINE;
    }

    /**
     * The song's blurred jacket ({@link JacketBlur}) over the preview's ground and the dim over it, as the game draws
     * them behind a song with no background of its own (Kelvin 2026-12-03 17:17: 「制谱器也顺便改了」): cover-cropped,
     * tinted towards the play field, at the game's default JACKET BACKGROUND and BACKGROUND DIM.
     */
    private void pvJacket() {
        if (!jacketTried) {
            jacketTried = true;
            jacketArt = JacketBlur.make(s.song.jacket, s.song.jacketWide);
        }
        if (jacketArt == null) return;
        float ta = (float) jacketArt.getWidth() / jacketArt.getHeight(), pa = PW / PH, cu = 0f, cv = 0f;
        if (ta > pa) cu = (1f - pa / ta) * 0.5f;
        else cv = (1f - ta / pa) * 0.5f;
        Theme.mix(Theme.WHITE, Theme.PLAY_MID, 0.45f, jacketTint);
        g.batch.setColor(jacketTint.r, jacketTint.g, jacketTint.b, GAME.jacketOpacity);
        g.batch.draw(jacketArt, PX, Gfx.H - PY - PH, PW, PH, cu, 1f - cv, 1f - cu, cv); // v = 1 is the bottom row
        g.batch.setColor(Color.WHITE);
        g.rect(PX, PY, PW, PH, Theme.ABYSS_BLACK, GAME.backgroundDim);
    }

    private void preview() {
        g.rect(PX, PY, PW, PH, PV_BG);
        pvJacket();
        boolean ready = s.chart != null;
        im.pushClip(PX, PY, PW, PH);
        if (ready) {
            pvMatrix.set(app.cam.combined).translate(PX, Gfx.H - PY - PH, 0f).scale(K, K, 1f)
                .translate(0f, Field.REF_H - WTOP, 0f);
            g.batch.setProjectionMatrix(pvMatrix);
            pv.setAreas(ranges);
            pv.draw(g.batch, zone ? 4f : 1f);
            pv.drawCorners(g.batch, pvClip);
            pv.drawCurtains(g.batch);
            g.batch.setProjectionMatrix(app.cam.combined);
        }
        float bTagX = PX + PW - 12f - PV_GRID_W, bTagY = PY + 12f, bCol2 = bTagX + PV_BTN_W + PV_BTN_GAP;
        float bCol0 = bTagX - PV_BTN_W - PV_BTN_GAP;                 // the video's two buttons, left of the grid
        float bColA = TAB ? bCol0 : bCol0 - PV_BTN_W - PV_BTN_GAP;   // the judgement areas' button, left of those
        boolean overUi = im.inside(bColA, bTagY, PX + PW - 12f - bColA, 54f)
            || overlays && im.inside(PX + 12f, PY + 12f, 260f, 54f);
        boolean inCanvas = im.hover(PX, PY, PW, PH) && !overUi;
        float rx = rxOf(im.mx), ry = ryOf(im.my);
        GameEngine e = pv.engine();
        LaneLayout lay = e.layout();
        Doc.DNote hot = ready && inCanvas && drag == D_NONE ? noteAt(rx, ry, placing()) : null;
        if (ready && inCanvas && drag == D_NONE && veilPage() && (handleAt() != H_NONE || veilAt(rx, ry) != 0)) {
            hot = null;                                         // on the 漩涡 page the veil is on top
            im.cursor(Cursor.SystemCursor.Hand);
        }

        if (ready) {
            float upY = e.lineY(Line.UPPER), lowY = e.lineY(Line.LOWER);
            // selected lane
            if (insp.tab == Inspector.FIELD) {
                for (int id : s.lanePick) if (id != s.laneSel) laneMark(lay, id, upY, lowY, 0.05f);
                if (s.laneSel != Session.NO_LANE) laneMark(lay, s.laneSel, upY, lowY, 0.07f);
            }
            if (overlays) {
                for (int i = 0; i < lay.count(); i++) {
                    if (!lay.active(i)) continue;
                    int id = lay.idAt(i);
                    g.text(laneName(id), ux(lay.centre(i)), uy(Field.y(100f)), 14,
                        id == s.laneSel || s.lanePick.contains(id) ? Gfx.GND : Gfx.INK3, 1);
                }
                float rEdge = PX + PW - 12f;
                g.text("上线 upper · y " + Math.round(Field.refY(upY)), rEdge, uy(upY) + 15f, 12, Gfx.INK1, 2);
                g.text("下线 lower · y " + Math.round(Field.refY(lowY)), rEdge, uy(lowY) - 12f, 12, Gfx.GND, 2);
                // binding, or dragging a bound key: the 浪花's own frame instead of the lanes' grid
                Doc.DNote ft = bindTide() != null ? bindTide()
                    : drag == D_MOVE && dNote != null && dNote.bound != 0 ? s.doc.byUid(dNote.bound) : null;
                if (ft != null) seaGrid(ft, drag == D_MOVE ? dNote.line : s.placeLine);
                else {
                    laneHints(lay, upY, lowY);
                    if (placing()) grid(e, lay);
                }
            }
            noteOverlays(hot);
            kf.overlay();
            if (veilTab() && overlays) veilOverlays();
            if (placing() && overlays && (drag == D_PLACE || (inCanvas && hot == null && drag == D_NONE))) {
                if (drag == D_PLACE) {
                    float py = ry;
                    if (dBound != 0 && seaFrame(s.doc.byUid(dBound))) {
                        seaLocal(rx, ry);
                        py = slY;
                    }
                    float t1 = snap(beatAtRef(dLine, py - dShift));
                    float dur = longTool() ? Math.max(0f, t1 - dBeat) : 0f;
                    ghost(dBeat, dur, dLane, dFrac, dLine, dBound != 0 ? dX : Float.NaN);
                } else if (bindPlacing() && seaFrame(bindTide())) {       // in the 浪花's own frame
                    seaLocal(rx, ry);
                    float tb = snap(beatAtRef(s.placeLine, slY - seaShift(bindTide(), s.placeLine)));
                    ghost(tb, 0f, 0, 0f, s.placeLine, seaX(slX));
                } else {
                    int i = lay.indexAtX(rx), q = spotTool() ? keySpot(lay, rx) : -1;
                    float tb = snap(beatAtRef(s.placeLine, ry));
                    if (q >= 0) ghost(tb, 0f, lay.idAt(q / SPOTS), (q % SPOTS) / (float) SPOTS, s.placeLine, Float.NaN);
                    else if (i >= 0 || laneless()) {
                        ghost(tb, 0f, i >= 0 ? lay.idAt(i) : 0, 0f, s.placeLine, Float.NaN);
                    }
                }
            }
        } else {
            g.text("谱面暂时无法预览：" + s.buildError, PX + PW * 0.5f, PY + PH * 0.5f, 14, Gfx.BAD, 1);
        }
        im.popClip();
        g.stroke(PX, PY, PW, PH, 6f, 1f, Gfx.LINE);

        // tag (not in 实机, whose score is there) and view buttons
        if (overlays) {
            String tag = "预览 · 第 " + String.format(Locale.ROOT, "%.2f", beat) + " 拍";
            if (s.laneSel != Session.NO_LANE && insp.tab == Inspector.FIELD && lay.indexOf(s.laneSel) >= 0) {
                tag += " · 轨道 " + laneName(s.laneSel) + " 宽 " + Math.round(lay.width(lay.indexOf(s.laneSel)));
            }
            float tw = g.width(tag, 12) + 20f;
            g.box(PX + 12f, PY + 12f, tw, 24f, 4f, Gfx.BAR, Gfx.LINE);
            g.text(tag, PX + 22f, PY + 24f, 12, Gfx.INK3);
        }
        if (bindUid != 0 && bindTide() == null) bindUid = 0;       // the 浪花 is gone
        if (bindUid != 0) {
            String tip = "绑定按键：点一个键把它绑到这条浪花上；拿水滴 / 水流 / Drag 工具点空处直接放 · Esc 结束";
            float tw = g.width(tip, 13) + 24f, tx = PX + (PW - tw) * 0.5f;
            g.box(tx, PY + 44f, tw, 28f, 4f, Gfx.BAR, Gfx.WAVE);
            g.text(tip, tx + 12f, PY + 58f, 13, Gfx.INK1);
        }
        if (im.button("pv-sync", bTagX, bTagY, PV_BTN_W, 24f, SYNC_LABELS[pv.syncHint()], Im.NORMAL, 12)) {
            pv.setSyncHint((pv.syncHint() + 1) % SYNC_LABELS.length);
        }
        if (im.button("pv-view", bCol2, bTagY, PV_BTN_W, 24f, "⇆ 实机", overlays ? Im.NORMAL : Im.ON, 12)) {
            overlays = !overlays;
        }
        if (im.button("pv-zone", bTagX, bTagY + 30f, PV_BTN_W, 24f, "显示：判定区 " + (zone ? "✓" : "×"), Im.NORMAL, 12)) {
            zone = !zone;
        }
        if (im.button("pv-fake", bCol2, bTagY + 30f, PV_BTN_W, 24f, "时间轴假键 " + (timelineFakes ? "✓" : "×"),
            Im.NORMAL, 12)) {
            timelineFakes = !timelineFakes;
        }
        if (im.button("pv-range", bColA, bTagY + 30f, PV_BTN_W, 24f, "判定范围 " + (ranges ? "✓" : "×"),
            ranges ? Im.ON : Im.NORMAL, 12)) {
            ranges = !ranges;
        }
        if (!TAB) {                                             // no ffmpeg on a tablet
            ratio = im.dropdown("pv-ratio", bCol0, bTagY, PV_BTN_W, 24f, "视频比例 " + RATIOS[ratio], RATIOS, ratio);
            if (im.button("pv-export", bCol0, bTagY + 30f, PV_BTN_W, 24f, "导出预览视频", Im.NORMAL, 12)) askExport();
        }
        if (overlays && im.button("pv-snap", bColA, bTagY, PV_BTN_W, 24f,
            s.sel.isEmpty() ? "定轨对齐（全谱）" : "定轨对齐（选中的）", Im.NORMAL, 12)) {
            snapLanes();
        }

        if (!ready || im.modalOpen()) return;
        if (inCanvas && im.wheel != 0f) wheelTime();
        if (inCanvas && hot != null) im.cursor(Cursor.SystemCursor.Hand);
        if (im.pressed && inCanvas && drag == D_NONE && !im.popupOpen()) pressPreview(rx, ry, hot);
        if (im.rightPressed && inCanvas && hot != null) {
            s.mark();
            s.doc.notes.remove(hot);
            s.sel.remove(hot.uid);
            s.changed(false);
        }
        if (im.down) dragPreview(rx, ry);
    }

    /** What the video will be and where it goes, then {@link #startExport}; how to get ffmpeg when it is missing. */
    private void askExport() {
        File ff = VideoExport.ffmpeg();
        if (s.chart == null) {
            im.toast("这张谱还放不出来");
        } else if (ff == null) {
            im.open(new Im.Modal("需要 ffmpeg", "导出视频要用免费的 ffmpeg：在开始菜单打开「终端」，输入 winget install ffmpeg 回车，"
                + "装好后重开编辑器再点导出。", new String[]{"好"}, (b, t) -> { }));
        } else {
            File out = VideoExport.target(s.song, s.diff, RATIOS[ratio]);
            String msg = "比例 " + RATIOS[ratio] + "（" + VideoExport.width(RATIO_W[ratio], RATIO_H[ratio]) + " × "
                + VideoExport.HEIGHT + "，每秒 " + VideoExport.FPS + " 帧，换比例先在「视频比例」里选）：开场 3、2、1 倒数，"
                + "自动播放打完全谱到结尾横幅，带音乐和打击音。存到 " + out.getPath();
            im.open(new Im.Modal("导出预览视频", msg, new String[]{"导出", "取消"}, (b, t) -> {
                if (b == 0) startExport(ff, out);
            }));
        }
    }

    /** Starts the video of the chart as 实机 plays it, into {@code out}, on the 「视频比例」 screen. */
    void startExport(File ffmpeg, File out) {
        pb.pause();
        export = new VideoExport(ffmpeg, out, pv, g.batch, PV_BG, s.song, s.diff, s.liveChart(), RATIO_W[ratio],
            RATIO_H[ratio], RATIOS[ratio], s.song.audio != null ? pb.durationMs() : 0.0);
        Theme.mix(Theme.WHITE, Theme.PLAY_MID, 0.45f, jacketTint);
        export.backdrop(jacketArt, jacketTint, GAME.jacketOpacity, GAME.backgroundDim);
    }

    /** @return true while a preview video is being made. */
    boolean exporting() {
        return export != null;
    }

    /** A few of the video's pictures (outside the editor's batch), then its window closes once it is over. */
    private void exportStep() {
        g.batch.end();
        boolean going = export.step(30f);
        app.vp.apply();
        g.batch.setProjectionMatrix(app.cam.combined);
        g.batch.begin();
        if (going) return;
        VideoExport e = export;
        export = null;
        e.dispose();
        pv.endRun();
        pv.setScreen(1920, 1200);
        if (e.done()) {
            im.open(new Im.Modal("预览视频导出好了", "存在 " + e.out.getPath(), new String[]{"打开文件夹", "好"}, (b, t) -> {
                if (b == 0) app.platform.openFolder(e.out.getParentFile());
            }));
        } else if (e.error() != null) {
            im.open(new Im.Modal("导出没有成功", e.error(), new String[]{"好"}, (b, t) -> { }));
        } else {
            im.toast("已取消导出");
        }
    }

    /**
     * 轨道中线 (Kelvin 2026-12-03 「每条轨道正中央画一个淡淡的提示」): a faint dashed line down each lane's centre, where
     * 定轨对齐 ({@link #snapLanes}) puts the keys near it.
     */
    private void laneHints(LaneLayout lay, float upY, float lowY) {
        for (int i = 0; i < lay.count(); i++) {
            if (!lay.active(i)) continue;
            float x = ux(lay.centre(i));
            g.dashed(x, uy(upY), x, uy(lowY), 1.5f, 8f, Gfx.INK1, 0.22f);
        }
    }

    /**
     * 定轨对齐 (Kelvin 2026-12-03 「加上一个一键定轨对齐按钮，如果说按键离每条轨道正中间小于等于1/4轨道距离就自动吸附到
     * 轨道正中央」): every 水滴, 水流 and Drag between two lanes (the selected ones; all of them with none selected)
     * within a quarter of the way from a lane's centre to the next goes onto that centre. One undo step.
     */
    void snapLanes() {
        ArrayList<Doc.DNote> pool = s.sel.isEmpty() ? s.doc.notes : s.selected();
        int count = s.doc.lanes.size(), c = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (Doc.DNote n : pool) {
                if (!n.inLane() || n.frac <= 0f) continue;
                int i = s.doc.laneIndex(n.lane);
                if (i < 0) continue;
                boolean next = n.frac >= 0.75f - 1e-4f && i + 1 < count;
                if (n.frac > 0.25f + 1e-4f && !next) continue;
                if (pass == 0) {
                    c++;
                    continue;
                }
                if (next) n.lane = s.doc.lanes.get(i + 1).id;
                n.frac = 0f;
            }
            if (pass == 0) {
                if (c == 0) {
                    im.toast((s.sel.isEmpty() ? "" : "选中的") + "没有离轨道中线 1/4 轨道以内的键");
                    return;
                }
                s.mark();
            }
        }
        s.changed(false);
        im.toast("已把 " + c + " 个键对齐到轨道中线");
    }

    /** Placement grid: snap lines along the approach of the placement line. */
    private void grid(GameEngine e, LaneLayout lay) {
        float st = step() > 0f ? step() : 0.25f;
        float ly = e.lineY(s.placeLine);
        boolean up = s.placeLine == Line.UPPER;
        float x0 = ux(lay.fieldLeft()), x1 = ux(lay.fieldRight());
        Color c = up ? UP_INK : Gfx.GND;
        int k0 = (int) Math.ceil(beat / st - 1e-4), k1 = (int) Math.floor((beat + 2.2f) / st);
        if (k1 - k0 > 80) k1 = k0 + 80;
        for (int k = k0; k <= k1; k++) {
            float b = k * st;
            float d = (b - beat) * spd();
            float y = uy(up ? ly - d : ly + d);
            boolean whole = Math.abs(b - Math.round(b)) < 1e-3f;
            g.line(x0, y, x1, y, 1f, c, whole ? 0.22f : 0.09f);
        }
    }

    private void noteOverlays(Doc.DNote hot) {
        Doc.DNote one = s.single();
        // the 浪花 whose bound keys are marked: the one binding, else the one selected
        Doc.DNote host = bindUid != 0 ? bindTide() : one != null && Doc.carrier(one.type) ? one : null;
        for (Doc.DNote n : s.doc.notes) {
            boolean sel = s.sel.contains(n.uid);
            Note gn = s.note(n);
            boolean warn = gn != null && gn.usesDefaultApproach() && overlays;
            boolean kin = host != null && n.bound == host.uid;
            if (!sel && !warn && n != hot && !kin) continue;
            if (!noteBox(n, beat, box)) continue;
            float x = ux(box.x), y = uy(box.y + box.height), w = box.width * K, h = box.height * K;
            if (gn != null && gn.free() && (sel || kin)) {          // a bound key: a dashed line to where it lands
                landPt[0] = pv.engine().layout().keyCentre(gn);
                landPt[1] = pv.engine().landY(gn);
                pv.seaPoint(gn, beat, landPt);
                float lx = ux(landPt[0]), sy = uy(landPt[1]);
                g.dashed(ux(obX), uy(obY), lx, sy, 1.5f, 6f, Gfx.WAVE, 0.9f);
                g.disc(lx, sy, 4f, Gfx.WAVE);
                if (!sel) outline(x, y, w, h, 3f, 1.5f, Gfx.WAVE, 0.9f);
            }
            if (sel) outline(x, y, w, h, 4f, 2f, Color.WHITE, 1f);
            // the rotation pivot of a selected note that turns or has one (Kelvin 10-16)
            if (sel && (!n.rot.isEmpty() || n.pivotX != 0f || n.pivotY != 0f || n.orbit)
                && pivotPoint(n, beat, pivot)) {
                float cx = ux(pivot.x), cy = uy(pivot.y);
                g.rect(cx - 9f, cy - 1f, 18f, 2f, Color.WHITE);
                g.rect(cx - 1f, cy - 9f, 2f, 18f, Color.WHITE);
                g.disc(cx, cy, 3.5f, Gfx.SYNC);
            }
            if (n == hot && !sel) outline(x, y, w, h, 3f, 1.5f, Color.WHITE, 0.45f);
            if (warn) {
                g.disc(x + w + 2f, y - 2f, 8f, Gfx.SYNC);
                g.text("!", x + w + 2f, y - 2f, 12, Gfx.PRI_INK, 1);
            }
            if (n == one) {
                String lane = n.frac > 0f ? Doc.num(s.doc.lanePos(n)) : laneName(n.lane);
                String at = n.inLane() ? " · 轨 " + lane : n.bound != 0 ? " · 浪花上 x " + Doc.num(n.seaX) : "";
                String tip = n.nameZh() + at + " · 拍 "
                    + Im.fmt(n.judgement);
                float tw = g.width(tip, 12) + 18f;
                float tx = x + w + 14f > PX + PW - tw ? x - tw - 14f : x + w + 14f;
                if (slanted()) tx = MathUtils.clamp(tx, PX + 4f, PX + PW - tw - 4f); // a long turned 浪花 fills the view
                g.box(tx, y + h * 0.5f - 13f, tw, 26f, 4f, Gfx.BAR, Gfx.SEL_LINE);
                g.text(tip, tx + 9f, y + h * 0.5f, 12, Gfx.INK1);
                if (n.sustained()) {
                    handlePt(n);
                    float fx = ux(obPt[0]), fy = uy(obPt[1]);
                    g.disc(fx, fy, 6f, Color.WHITE);
                    g.text("拖动改时长", fx + 12f, fy, 12, Gfx.INK1);
                }
            }
        }
    }

    // ---- 漩涡 page (Kelvin 2026-10-23)

    /** @return true when the preview edits veils: the 漩涡 or 水帘 tab with the select tool. */
    private boolean veilPage() {
        return veilTab() && tool == T_SELECT || veilTool();
    }

    /** @return true on the 漩涡 or 水帘 tab. */
    private boolean veilTab() {
        return insp.tab == Inspector.VEIL || insp.tab == Inspector.CURTAIN;
    }

    /** @return the selected veil when it belongs to the open tab, else null. */
    private Doc.DVeil selVeil() {
        Doc.DVeil v = s.doc.veilByUid(s.veilSel);
        return v != null && veilList().contains(v) ? v : null;
    }

    /** @return the objects shown by the open veil or curtain tab. */
    List<Doc.DVeil> veilList() {
        return insp.tab == Inspector.CURTAIN ? s.doc.curtains : s.doc.veils;
    }

    /**
     * The exact outline (what blocks) of every veil showing at the playhead; the selected one in the accent colour,
     * dimmed outside its time, with its centre and the handles to drag.
     */
    private void veilOverlays() {
        List<Doc.DVeil> list = veilList();
        for (int i = 0; i < list.size(); i++) {
            Doc.DVeil dv = list.get(i);
            Veil v = s.veil(dv);
            boolean sel = dv.uid == s.veilSel, shows = v != null && v.existsAt(beat);
            if (v == null || !sel && !shows) continue;
            Color c = !shows ? Gfx.INK3 : sel ? Gfx.GND : Gfx.INK2;
            float w = sel ? 2f : 1.5f;
            veilFrame(v);
            if (v.shape() == Veil.Shape.CIRCLE) {
                g.circle(vcx, vcy, v.radius() * vks, w, c);
                if (sel) dot(hx(v.radius(), 0f), hy(v.radius(), 0f));
            } else {
                for (int k = 0, n = v.pointCount(); k < n; k++) {
                    int j = (k + 1) % n;
                    g.line(hx(v.pointX(k), v.pointY(k)), hy(v.pointX(k), v.pointY(k)), hx(v.pointX(j), v.pointY(j)),
                        hy(v.pointX(j), v.pointY(j)), w, c);
                }
                for (int k = 0; sel && k < v.pointCount(); k++) {
                    dot(hx(v.pointX(k), v.pointY(k)), hy(v.pointX(k), v.pointY(k)));
                }
            }
            if (sel) {
                g.rect(vcx - 9f, vcy - 1f, 18f, 2f, Color.WHITE);
                g.rect(vcx - 1f, vcy - 9f, 2f, 18f, Color.WHITE);
            }
            g.text((s.doc.curtains.contains(dv) ? "水帘" : "漩涡") + (i + 1), vcx, vcy + 20f, 12, c, 1);
        }
    }

    private void dot(float x, float y) {
        g.disc(x, y, 6f, Gfx.GND);
        g.disc(x, y, 3.5f, Color.WHITE);
    }

    /** Sets the screen frame of veil {@code v} at the playhead for {@link #hx} / {@link #hy}. */
    private void veilFrame(Veil v) {
        vcx = ux(Field.x(v.xAt(beat)));
        vcy = uy(Field.y(v.yAt(beat)));
        double a = Math.toRadians(v.rotationAt(beat));
        vco = (float) Math.cos(a);
        vsn = (float) Math.sin(a);
        vks = Field.shapeScale() * K;
    }

    /** @return the screen x of point (lx, ly) of the veil {@link #veilFrame} set (units from its centre, y up). */
    private float hx(float lx, float ly) {
        return vcx + (lx * vco - ly * vsn) * vks;
    }

    private float hy(float lx, float ly) {
        return vcy - (lx * vsn + ly * vco) * vks;
    }

    /** @return the selected veil's handle under the pointer: a point's index, {@link #H_RADIUS} or {@link #H_NONE}. */
    private int handleAt() {
        Doc.DVeil dv = selVeil();
        Veil v = dv != null ? s.veil(dv) : null;
        if (v == null) return H_NONE;
        veilFrame(v);
        if (v.shape() == Veil.Shape.CIRCLE) return near(hx(v.radius(), 0f), hy(v.radius(), 0f)) ? H_RADIUS : H_NONE;
        for (int k = v.pointCount() - 1; k >= 0; k--) {
            if (near(hx(v.pointX(k), v.pointY(k)), hy(v.pointX(k), v.pointY(k)))) return k;
        }
        return H_NONE;
    }

    private boolean near(float x, float y) {
        return Math.abs(im.mx - x) < 10f * TOUCH && Math.abs(im.my - y) < 10f * TOUCH;
    }

    /** @return the uid of the veil under world point (wx, wy), the selected one first, else one showing; 0 = none. */
    private int veilAt(float wx, float wy) {
        Doc.DVeil sel = selVeil();
        if (sel != null && inVeil(sel, wx, wy)) return sel.uid;
        List<Doc.DVeil> list = veilList();
        for (int i = list.size() - 1; i >= 0; i--) {
            Doc.DVeil dv = list.get(i);
            Veil v = s.veil(dv);
            if (v != null && v.existsAt(beat) && inVeil(dv, wx, wy)) return dv.uid;
        }
        return 0;
    }

    /** @return true when world point (wx, wy) lies inside the veil's outline at the playhead. */
    private boolean inVeil(Doc.DVeil dv, float wx, float wy) {
        Veil v = s.veil(dv);
        if (v == null) return false;
        float k = Field.shapeScale();
        float dx = (wx - Field.x(v.xAt(beat))) / k, dy = (wy - Field.y(v.yAt(beat))) / k;
        double a = Math.toRadians(v.rotationAt(beat));
        float c = (float) Math.cos(a), sn = (float) Math.sin(a);
        return v.contains(dx * c + dy * sn, dy * c - dx * sn);
    }

    /** A press on a handle of the selected veil or inside a veil selects it and starts a drag; false = neither. */
    private boolean pressVeil(float rx, float ry) {
        int h = handleAt();
        int uid = h != H_NONE ? s.veilSel : veilAt(rx, ry);
        if (uid == 0) return false;
        s.veilSel = uid;
        dVeil = s.doc.veilByUid(uid);
        dHandle = h;
        drag = h != H_NONE ? D_VEIL_PT : D_VEIL;
        dPressRx = rx;
        dPressRy = ry;
        dVx = 0f;
        dVy = 0f;
        return true;
    }

    /** 漩涡 / 水帘 tool: a click off the others adds a round one centred there, from the playhead for 8 beats. */
    private void placeVeil(float rx, float ry) {
        s.mark();
        Doc.DVeil v = new Doc.DVeil();
        v.x = Math.round(Field.refX(rx));
        v.y = Math.round(Field.refY(ry));
        v.start = snap(beat);
        v.end = v.start + 8f;
        (mantleCurtain ? s.doc.curtains : s.doc.veils).add(v);
        s.veilSel = v.uid;
        insp.tab = Inspector.VEIL;
        s.changed(false);
    }

    /** Moves the dragged veil with the pointer in whole reference units, its x / y events too. */
    private void veilTo(float rx, float ry) {
        float dx = Math.round(Field.refX(rx) - Field.refX(dPressRx));
        float dy = Math.round(Field.refY(ry) - Field.refY(dPressRy));
        if (dx == dVx && dy == dVy) return;
        lazyMark();
        dVeil.shift(dx - dVx, dy - dVy);
        dVx = dx;
        dVy = dy;
        s.changed(true);
    }

    /** Puts the dragged point of a polygon, or the edge of a circle, under the pointer (in the veil's own frame). */
    private void handleTo(float rx, float ry) {
        Veil v = s.veil(dVeil);
        if (v == null) return;
        float k = Field.shapeScale();
        float dx = (rx - Field.x(v.xAt(beat))) / k, dy = (ry - Field.y(v.yAt(beat))) / k;
        if (dHandle == H_RADIUS) {
            float r = Math.max(Veil.MIN_SIZE, Math.min(Veil.MAX_SIZE, Math.round((float) Math.hypot(dx, dy))));
            if (r == dVeil.radius) return;
            lazyMark();
            dVeil.radius = r;
        } else {
            if (2 * dHandle + 1 >= dVeil.points.length) return;
            double a = Math.toRadians(v.rotationAt(beat));
            float c = (float) Math.cos(a), sn = (float) Math.sin(a);
            float lx = Math.max(-Veil.MAX_SIZE, Math.min(Veil.MAX_SIZE, Math.round(dx * c + dy * sn)));
            float ly = Math.max(-Veil.MAX_SIZE, Math.min(Veil.MAX_SIZE, Math.round(dy * c - dx * sn)));
            if (lx == dVeil.points[2 * dHandle] && ly == dVeil.points[2 * dHandle + 1]) return;
            lazyMark();
            dVeil.points[2 * dHandle] = lx;
            dVeil.points[2 * dHandle + 1] = ly;
        }
        s.changed(true);
    }

    private boolean handleHit(Doc.DNote n, float rx, float ry) {
        if (!noteBox(n, beat, box)) return false;
        handlePt(n);
        return Math.abs(rx - obPt[0]) * K < 14f * TOUCH && Math.abs(ry - obPt[1]) * K < 14f * TOUCH;
    }

    /** @return lane {@code id} {@code frac} of the way to the next lane as the file writes it: "+2", or "1.35" */
    private String lanePosName(int id, float frac) {
        int i = s.doc.laneIndex(id);
        if (frac <= 0f || i < 0 || i + 1 >= s.doc.lanes.size()) return laneName(id);
        return Doc.num(Math.round((id + frac * (s.doc.lanes.get(i + 1).id - id)) * 1e4f) / 1e4f);
    }

    /** The dashed box of the note about to be placed; {@code bx} is its x on the binding 浪花, NaN in a lane. */
    private void ghost(float tb, float dur, int laneId, float frac, Line line, float bx) {
        GameEngine e = pv.engine();
        LaneLayout lay = e.layout();
        NoteType type = placeType();
        boolean up = line == Line.UPPER;
        boolean bound = !Float.isNaN(bx);
        float ly = e.lineY(line) + (bound ? seaShift(drag == D_PLACE ? s.doc.byUid(dBound) : bindTide(), line) : 0f);
        float pos = (tb - beat) * spd() - pv.drawShift(type);
        float y = up ? ly - pos : ly + pos;
        float x0, w;
        if (bound) {
            w = Math.max(pv.headWidth(Note.FREE_WIDTH * Field.kx()), 30f);
            // slid with its 浪花, as the key will be drawn (Note.seaSlideAt)
            float slide = seaFrame(drag == D_PLACE ? s.doc.byUid(dBound) : bindTide()) ? sfSlide : 0f;
            x0 = lay.axis() + (bx + slide) * Field.kx() - w * 0.5f;
        } else if (!type.inLane()) {
            x0 = lay.fieldLeft();
            w = lay.fieldRight() - x0;
        } else {
            int i = lay.indexOf(laneId);
            if (i < 0) return;
            w = Math.max(pv.headWidth(lay.width(i)), 30f);
            x0 = dragX(lay, i, frac) - w * 0.5f;
        }
        float h = Math.max(pv.noteHeight(), 28f), tail = dur * spd();
        float lo = up ? y - h - tail : y, hi = up ? y : y + h + tail;
        float gx = ux(x0), gy = uy(hi), gw = w * K, gh = (hi - lo) * K;
        String name = type.displayZh(longTool() && type != NoteType.HOLD);
        String tip = (drag == D_PLACE ? "松开放置" : "点击放置") + name + "（" + lineZh(line) + "）"
            + (bound ? " · x " + Doc.num(bx) : type.inLane() ? " · 轨道 " + lanePosName(laneId, frac) : "");
        if (bound && seaFrame(drag == D_PLACE ? s.doc.byUid(dBound) : bindTide()) && sfDeg != 0f) {
            // turned with the 浪花, as the key will be drawn
            seaLine(x0, lo, x0 + w, lo, 1.5f, Color.WHITE, 0.85f, true);
            seaLine(x0 + w, lo, x0 + w, hi, 1.5f, Color.WHITE, 0.85f, true);
            seaLine(x0 + w, hi, x0, hi, 1.5f, Color.WHITE, 0.85f, true);
            seaLine(x0, hi, x0, lo, 1.5f, Color.WHITE, 0.85f, true);
            seaWorld(x0 + w * 0.5f, 0.5f * (lo + hi));
            g.text(tip, ux(obPt[0]), uy(obPt[1]) + (hi - lo) * K * 0.5f + 22f, 12, Gfx.INK2, 1);
            return;
        }
        g.dashedRect(gx, gy, gw, gh, Color.WHITE, 0.85f);
        g.text(tip, gx + gw * 0.5f, gy + gh + 16f, 12, Gfx.INK2, 1);
    }

    private void pressPreview(float rx, float ry, Doc.DNote hot) {
        LaneLayout lay = pv.engine().layout();
        dMarked = false;
        if (veilPage() && pressVeil(rx, ry)) return;
        if (veilTool()) {
            placeVeil(rx, ry);
            return;
        }
        if (kf.press(rx, ry)) {
            drag = D_KF;
            return;
        }
        Doc.DNote one = s.single();
        if (one != null && one.sustained() && handleHit(one, rx, ry)) {
            drag = D_LENGTH;
            dNote = one;
            return;
        }
        Doc.DNote tide = bindTide();
        if (tide != null && hot != null && hot != tide && Doc.bindable(hot.type) && hot.bound != tide.uid) {
            bind(hot, tide, lay);
            return;
        }
        if (hot != null) {
            if (adding()) s.select(hot, true);
            else if (!s.sel.contains(hot.uid)) s.select(hot, false);
            insp.tab = Inspector.NOTE;
            drag = D_PRESS_NOTE;
            dNote = hot;
            dPressRx = rx;
            dPressRy = ry;
            return;
        }
        if (tool == T_SELECT) {
            if (!adding()) s.sel.clear();
            int i = lay.indexAtX(rx);
            if (i >= 0) s.laneSel = lay.idAt(i);
            return;
        }
        dBound = 0;
        dShift = 0f;
        if (bindPlacing()) {                                    // a key on the 浪花: any x, timed from where it is
            drag = D_PLACE;
            dLine = s.placeLine;
            dBound = tide.uid;
            dShift = seaShift(tide, dLine);
            seaFrame(tide);                                     // in the 浪花's own frame
            seaLocal(rx, ry);
            dBeat = snap(beatAtRef(dLine, slY - dShift));
            dLane = s.doc.lanes.get(0).id;
            dFrac = 0f;
            dX = seaX(slX);
            return;
        }
        int i = lay.indexAtX(rx);
        if (i < 0 && !laneless()) return;
        drag = D_PLACE;
        dLine = s.placeLine;
        dBeat = snap(beatAtRef(dLine, ry));
        dLane = i >= 0 ? lay.idAt(i) : s.doc.lanes.get(0).id;
        dFrac = 0f;
        int q = spotTool() ? keySpot(lay, rx) : -1;
        if (q >= 0) {
            dLane = lay.idAt(q / SPOTS);
            dFrac = (q % SPOTS) / (float) SPOTS;
        }
    }

    private void dragPreview(float rx, float ry) {
        switch (drag) {
            case D_PRESS_NOTE:
                if (Math.abs(rx - dPressRx) * K > 4f || Math.abs(ry - dPressRy) * K > 4f) startMove();
                break;
            case D_MOVE:
                moveTo(rx, ry);
                break;
            case D_LENGTH:
                lengthTo(ry);
                break;
            case D_VEIL:
                veilTo(rx, ry);
                break;
            case D_VEIL_PT:
                handleTo(rx, ry);
                break;
            case D_KF:
                kf.drag(rx, ry);
                break;
            default:
        }
    }

    private void lazyMark() {
        if (!dMarked) {
            s.mark();
            dMarked = true;
        }
    }

    private void startMove() {
        drag = D_MOVE;
        dApplied = 0f;
        dLaneApplied = 0;
        dXApplied = 0f;
        dSel.clear();
        dSel.addAll(s.selected());
        dXs.clear();
        for (Doc.DNote n : dSel) if (n.bound != 0) dXs.put(n.uid, n.seaX);
        dLanes.clear();
        dFracs.clear();
        for (Doc.DNote n : dSel) {
            dLanes.put(n.uid, s.doc.laneIndex(n.lane));
            dFracs.put(n.uid, n.frac);
        }
        dLane = keySpot(pv.engine().layout(), dPressRx);              // in steps along the line (SPOTS)
    }

    private void moveTo(float rx, float ry) {
        int li = keySpot(pv.engine().layout(), rx);
        float px = dPressRx, py = dPressRy;
        if (dNote.bound != 0 && seaFrame(s.doc.byUid(dNote.bound))) { // a key on a 浪花: in the 浪花's own frame
            seaLocal(px, py);
            px = slX;
            py = slY;
            seaLocal(rx, ry);
            rx = slX;
            ry = slY;
        }
        float db = snapDelta((dist(dNote.line, ry) - dist(dNote.line, py)) / spd());
        // steps along the line by SPOTS (水雷 too since 8.26); all stay within the lanes
        int dl = li >= 0 && dLane >= 0 ? li - dLane : dLaneApplied;
        int count = s.doc.lanes.size();
        for (Doc.DNote n : dSel) {
            Integer o = dLanes.get(n.uid);
            if (!n.inLane() || o == null || o < 0) continue;
            float p = (o + dFracs.getOrDefault(n.uid, 0f)) * SPOTS;
            dl = Math.max(dl, (int) Math.ceil(-p - 1e-3f));
            dl = Math.min(dl, (int) Math.floor((count - 1) * SPOTS - p + 1e-3f));
        }
        applyMove(db, dl, Math.round((rx - px) / Field.kx() / 10f) * 10f);
    }

    private void applyMove(float db, int dl) {
        applyMove(db, dl, dXApplied);
    }

    /**
     * Moves the dragged notes to {@code db} beats, {@code dl} steps along the line ({@link #SPOTS} a lane) and (bound
     * keys) {@code dx} from the start.
     */
    private void applyMove(float db, int dl, float dx) {
        if (db == dApplied && dl == dLaneApplied && dx == dXApplied) return;
        lazyMark();
        for (Doc.DNote n : dSel) {
            n.retime(db - dApplied);
            Integer o = dLanes.get(n.uid);
            if (n.inLane() && o != null && o >= 0) placeAlong(n, o, dFracs.getOrDefault(n.uid, 0f), dl);
            Float ox = dXs.get(n.uid);
            if (n.bound != 0 && ox != null) {
                float lo = -960f, hi = 960f;
                if (seaFrame(s.doc.byUid(n.bound))) {                 // on its 浪花's bar
                    lo = sfMid - sfHalf;
                    hi = sfMid + sfHalf;
                }
                n.seaX = MathUtils.clamp(ox + dx, lo, hi);
            }
        }
        dApplied = db;
        dLaneApplied = dl;
        dXApplied = dx;
        s.changed(true);
    }

    /** Puts a moved lane note {@code dl} steps ({@link #SPOTS} a lane) from lane index {@code o}, {@code f0} on. */
    private void placeAlong(Doc.DNote n, int o, float f0, int dl) {
        ArrayList<Doc.DLane> lanes = s.doc.lanes;
        int last = lanes.size() - 1;
        if (dl == 0 || !Doc.betweenable(n.type)) {
            int i = MathUtils.clamp(o + Math.round(dl / (float) SPOTS), 0, last);
            n.lane = lanes.get(i).id;
            n.frac = Doc.betweenable(n.type) && i == o ? f0 : 0f;
            return;
        }
        float p = MathUtils.clamp(o + f0 + dl / (float) SPOTS, 0f, last);
        int i = Math.min(last, (int) Math.floor(p + 1e-4f));
        float f = i >= last ? 0f : Math.max(0f, Math.round((p - i) * 1e4f) / 1e4f);
        n.lane = lanes.get(i).id;
        n.frac = f;
    }

    float snapDelta(float d) {
        float st = step();
        return st > 0f ? Math.round(d / st) * st : Math.round(d * 1000f) / 1000f;
    }

    private void lengthTo(float ry) {
        float st = step() > 0f ? step() : 0.05f;
        float end = snap(beat + dist(dNote.line, ry) / spd());
        float dur = Math.max(st, end - dNote.judgement);
        if (dur == dNote.duration) return;
        lazyMark();
        boolean auto = dNote.height > 0f && s.doc.autoTail(dNote);
        dNote.duration = dur;
        if (auto) s.doc.setAutoTail(dNote);
        s.changed(true);
    }

    private void endDrag() {
        if (drag == D_NONE) return;
        switch (drag) {
            case D_PLACE:
                if (im.released) commitPlace();
                break;
            case D_BOX:
                if (im.released) commitBox();
                break;
            case D_PAN:
                if (!dPanMoved) seekBeat(snap((float) beatAtX(im.mx)));
                else if (dPanPlay) pb.play();
                break;
            case D_PV_START:
            case D_PV_END:
                if (dPv0 != pvBeat(false) || dPv1 != pvBeat(true)) previewTo(dPv0, dPv1);
                else seekBeat(drag == D_PV_START ? dPv0 : dPv1);
                break;
            case D_MOVE:
            case D_LENGTH:
            case D_TL_MOVE:
            case D_VEIL:
            case D_VEIL_PT:
                if (dMarked) s.changed(false);
                break;
            case D_KF:
                kf.release();
                break;
            default:
        }
        drag = D_NONE;
    }

    private void commitPlace() {
        float st = step() > 0f ? step() : 0.05f;
        float my = ryOf(im.my);
        if (dBound != 0 && seaFrame(s.doc.byUid(dBound))) {
            seaLocal(rxOf(im.mx), my);
            my = slY;
        }
        float t1 = snap(beatAtRef(dLine, my - dShift));
        float dur = longTool() ? t1 - dBeat : 0f;
        if (dur < st * 0.5f) dur = longTool() ? 1f : 0f;
        NoteType type = placeType();
        Doc.DNote n = new Doc.DNote(type, dLine, dLane, dBeat);
        if (Doc.betweenable(type)) n.frac = dFrac;
        if (dBound != 0 && Doc.bindable(type)) {
            n.bound = dBound;
            n.seaX = dX;
            n.frac = 0f;
        }
        n.approach(Note.DEFAULT_APPROACH_BEATS, Doc.SPAWN, 1f);
        if (dur > 0f) {
            n.duration = dur;
            s.doc.setAutoTail(n);
        }
        s.doc.linkFlow(n);
        s.mark();
        s.doc.notes.add(n);
        s.select(n, false);
        s.changed(false);
        insp.tab = Inspector.NOTE;
    }

    // ================================================================== timeline

    /** @return true for a 假键 the timeline leaves out (its 假键 switch is off). */
    private boolean hiddenFake(Doc.DNote n) {
        return !timelineFakes && n.fake && n.canFake();
    }

    private float rowTop(Line l) {
        return l == Line.UPPER ? R_UP : R_LOW;
    }

    private float rowH(Line l) {
        return l == Line.UPPER ? R_UP_H : R_LOW_H;
    }

    private float markerY(Doc.DNote n) {
        float top = rowTop(n.line), h = rowH(n.line);
        if (n.bound != 0) return top + h * MathUtils.clamp(0.5f + n.seaX / 1920f, 0.05f, 0.95f);
        if (!n.inLane()) return top + h * 0.5f;
        int li = Math.max(0, s.doc.laneIndex(n.lane));
        int lc = Math.max(1, s.doc.lanes.size());
        return top + 4f + Math.min(lc - 0.5f, li + 0.5f + n.frac) / lc * (h - 8f);
    }

    private Doc.DNote markerAt(float mx, float my) {
        Doc.DNote best = null;
        float bd = 7f * TOUCH;
        for (Doc.DNote n : s.doc.notes) {
            if (hiddenFake(n)) continue;
            float x = bx(n.judgement), xe = n.sustained() ? bx(n.end()) : x;
            if (xe < TX - 8f || x > TR + 8f) continue;
            float dy = n.inLane() || n.bound != 0 ? Math.abs(my - markerY(n))
                : (my >= rowTop(n.line) && my <= rowTop(n.line) + rowH(n.line) ? 0f : 99f);
            float dx = mx < x ? x - mx : mx > xe ? mx - xe : 0f;
            float dd = Math.max(dx, dy) + (mx >= x - 4f && mx <= x + 4f ? 0f : 1.5f);
            if (dd < bd) {
                bd = dd;
                best = n;
            }
        }
        return best;
    }

    private void timeline() {
        g.rect(64f, TL_TOP, TR - 64f, TL_BOTTOM - TL_TOP, Gfx.BAR2);
        g.line(64f, TL_TOP, TR, TL_TOP, 1f, Gfx.LINE);
        g.text("音频", 76f, R_AUDIO + 15f, 13, Gfx.INK3);
        g.text("上线", 76f, R_UP + R_UP_H * 0.5f, 13, Gfx.INK1);
        g.text("下线", 76f, R_LOW + R_LOW_H * 0.5f, 13, Gfx.GND);
        boolean kfRow = kf.active();                             // the selected notes' keyframes take the 场地 row
        g.text(kfRow ? "关键帧" : "场地", 76f, R_FIELD + R_FIELD_H * 0.5f, 13, kfRow ? Gfx.SYNC : Gfx.INK3);
        if (TAB) zoomButtons();
        g.rect(TX, R_UP, TW, R_UP_H, Gfx.ITEM, 0.45f);
        g.rect(TX, R_LOW, TW, R_LOW_H, Gfx.ITEM, 0.45f);
        im.pushClip(TX, TL_TOP, TW, TL_BOTTOM - TL_TOP);

        // beat grid
        double ppb = TW / tlSpan;
        int b0 = (int) Math.floor(tlStart), b1 = (int) Math.ceil(tlStart + tlSpan);
        float st = step();
        if (st > 0f && ppb * st >= 10.0) {
            for (int k = (int) Math.floor(tlStart / st); k * st <= tlStart + tlSpan; k++) {
                float x = bx(k * st);
                g.line(x, R_UP, x, R_FIELD, 1f, Gfx.LINE2, 0.5f);
            }
        }
        int labelEvery = 1;
        while (ppb * labelEvery < 44.0) labelEvery *= 2;
        for (int b = b0; b <= b1; b++) {
            float x = bx(b);
            boolean bar = Math.floorMod(b, 4) == 0;
            g.line(x, R_UP, x, R_RULER, 1f, Gfx.LINE, bar ? 0.9f : 0.45f);
            if (Math.floorMod(b, labelEvery) == 0) {
                g.line(x, R_RULER, x, R_RULER + 5f, 1f, Gfx.INK3);
                g.text(Integer.toString(b), x + 3f, R_RULER + 11f, 11, Gfx.INK3);
            }
        }

        // waveform
        if (!wave.ready()) g.text("正在读取波形…", TX + 12f, R_AUDIO + 15f, 12, Gfx.INK3);
        else if (s.song.audio != null) {
            for (float x = TX; x < TR; x += 3f) {
                double m0 = s.beatToMs(beatAtX(x)), m1 = s.beatToMs(beatAtX(x + 3f));
                float p = wave.peak(m0, m1);
                float hh = Math.max(1f, p * 13f);
                g.rect(x, R_AUDIO + 15f - hh, 2f, hh * 2f, Gfx.BTN_LINE, 1f);
            }
        } else g.text("这首歌没有音频文件", TX + 12f, R_AUDIO + 15f, 12, Gfx.INK3);

        // the song list's preview window (song.json) over the waveform; its edges drag (Kelvin 2026-10-21)
        if (!s.song.tutorial) {
            boolean dragging = drag == D_PV_START || drag == D_PV_END;
            float w0 = dragging ? dPv0 : pvBeat(false), w1 = dragging ? dPv1 : pvBeat(true);
            float pv0 = bx(w0), pv1 = bx(w1), h = R_UP - 4f - R_AUDIO;
            if (pv1 > TX && pv0 < TR) {
                g.rect(pv0, R_AUDIO, pv1 - pv0, h, Gfx.TIDE, 0.16f);
                for (float x : new float[]{pv0, pv1}) {
                    g.line(x, R_AUDIO, x, R_AUDIO + h, 2f, Gfx.TIDE, 0.9f);
                    g.rrect(x - 4f, R_AUDIO + h * 0.5f - 7f, 8f, 14f, 2f, Gfx.TIDE);
                }
                String l = "预览 " + Im.fmt(w0) + " – " + Im.fmt(w1) + " 拍";
                float lx = Math.max(pv0, TX) + 8f;
                g.rect(lx - 3f, R_UP - 19f, g.width(l, 11) + 6f, 14f, Gfx.BAR2, 0.85f);
                g.text(l, lx, R_UP - 12f, 11, Gfx.TIDE);
            }
        }

        // notes
        for (Doc.DNote n : s.doc.notes) {
            if (hiddenFake(n)) continue;
            float x = bx(n.judgement), xe = n.sustained() ? bx(n.end()) : x;
            if (xe < TX - 8f || x > TR + 8f) continue;
            boolean sel = s.sel.contains(n.uid);
            boolean dup = s.note(n) == null && s.buildError == null;
            boolean up = n.line == Line.UPPER;
            boolean mine = n.type == NoteType.MINE || n.type == NoteType.TIDE_MINE;
            Color c = dup ? Gfx.BAD : mine ? Gfx.MINE : n.type == NoteType.UNIVERSAL ? Gfx.WAVE
                : n.type == NoteType.DRAG ? DRAG_INK : up ? UP_INK : Gfx.GND;
            if (!n.inLane() && n.bound == 0) {
                float top = rowTop(n.line) + 2f, h = rowH(n.line) - 4f;
                if (n.duration > 0f) g.rect(x, top, xe - x, h, c, 0.25f);
                g.rect(x - 1f, top, 2f, h, c);
                if (sel) g.stroke(x - 3f, top - 1f, xe - x + 6f, h + 2f, 2f, 1.5f, Color.WHITE);
                continue;
            }
            float y = markerY(n);
            if (n.sustained()) g.rect(x, y - 1.5f, xe - x, 3f, c, 0.85f);
            if (n.type == NoteType.MINE) g.stroke(x - 3f, y - 3f, 6f, 6f, 1f, 1.3f, c);
            else g.rect(x - 2.5f, y - 2.5f, 5f, 5f, c);
            if (sel) g.stroke(x - 5f, y - 5f, xe - x + 10f, 10f, 2f, 1.5f, Color.WHITE);
        }

        // field events
        bars.clear();
        Doc d = s.doc;
        if (kfRow) kf.row(R_FIELD, R_FIELD_H);
        for (Doc.DLane l : d.lanes) {
            if (kfRow) break;
            if (s.laneSel != Session.NO_LANE && l.id != s.laneSel) continue;
            for (Doc.Ev ev : l.widthEv) fieldBar(ev, "宽 " + laneName(l.id), l.id);
            for (Doc.Ev ev : l.opacityEv) fieldBar(ev, "透 " + laneName(l.id), l.id);
            if (l.insert != null) fieldBar(l.insert, "插入 " + laneName(l.id), l.id);
            if (l.delete != null) fieldBar(l.delete, "删除 " + laneName(l.id), l.id);
        }
        String[] ln = {"上线", "下线", "镜头", "缩放"};
        ArrayList<java.util.List<Doc.Ev>> lists = Checks.lineLists(d);
        for (int i = 0; i < lists.size() && !kfRow; i++) {
            for (Doc.Ev ev : lists.get(i)) fieldBar(ev, ln[i], LINE_BAR - i);
        }

        // tempo markers
        Doc.Seg pinned = d.bpms.get(0);
        for (Doc.Seg sg : d.bpms) if (sg.beat <= tlStart) pinned = sg;
        for (Doc.Seg sg : d.bpms) {
            float x = bx(sg.beat);
            if (sg == pinned && sg.beat <= tlStart) x = TX + 2f;
            else if (x < TX - 70f || x > TR) continue;
            else g.dashed(x, R_AUDIO + 14f, x, R_RULER, 1f, 4f, Gfx.BPM, 0.8f);
            g.rrect(x, R_AUDIO - 2f, 62f, 16f, 3f, Gfx.BPM);
            g.text("♩ " + Im.fmt(sg.bpm), x + 6f, R_AUDIO + 6f, 11, Gfx.PRI_INK);
        }

        // playhead
        float px = bx(beat);
        g.line(px, R_AUDIO - 2f, px, R_RULER + 20f, 2f, Color.WHITE);
        g.tri(px - 6f, R_AUDIO - 4f, px + 6f, R_AUDIO - 4f, px, R_AUDIO + 4f, Color.WHITE, 1f);

        if (drag == D_BOX) {
            float x0 = Math.min(im.pressX, im.mx), y0 = Math.min(im.pressY, im.my);
            g.rect(x0, y0, Math.abs(im.mx - im.pressX), Math.abs(im.my - im.pressY), Gfx.GND, 0.12f);
            g.stroke(x0, y0, Math.abs(im.mx - im.pressX), Math.abs(im.my - im.pressY), 1f, 1f, Gfx.GND);
        }
        im.popClip();
        timelineInput();
    }

    private void fieldBar(Doc.Ev ev, String label, int id) {
        float x0 = bx(ev.start), x1 = Math.max(bx(ev.end), x0 + 3f);
        if (x1 < TX || x0 > TR) return;
        g.rrect(x0, R_FIELD + 4f, x1 - x0, R_FIELD_H - 8f, 3f, Gfx.FX, 0.45f);
        if (x1 - x0 > 36f) g.text(label, Math.max(x0, TX) + 5f, R_FIELD + R_FIELD_H * 0.5f, 10, Gfx.INK1);
        bars.add(new float[]{x0, x1, id});
    }

    private void timelineInput() {
        if (im.modalOpen()) return;
        boolean in = im.hover(TX, TL_TOP, TW, TL_BOTTOM - TL_TOP);
        if (in && im.wheel != 0f) wheelTime();
        boolean onEdge = drag == D_NONE && in && im.my < R_UP - 2f && pvEdge(im.mx) != D_NONE;
        if (onEdge || drag == D_PV_START || drag == D_PV_END) im.cursor(Cursor.SystemCursor.HorizontalResize);
        if (in && im.pressed && drag == D_NONE && !im.popupOpen()) {
            float my = im.my;
            dMarked = false;
            if (my < R_AUDIO + 14f && hitTempo(im.mx)) {
                insp.tab = Inspector.CHART;
            } else if (onEdge) {
                drag = pvEdge(im.mx);
                dPv0 = pvBeat(false);
                dPv1 = pvBeat(true);
            } else if (my < R_UP - 2f) {
                drag = D_PAN;
                dPanBeat = beat;
                dPanStart = tlStart;
                dPanMoved = false;
                dPanPlay = pb.playing();
            } else if (my >= R_RULER) {
                drag = D_SEEK;
            } else if (my < R_FIELD) {
                Doc.DNote hit = markerAt(im.mx, my);
                if (hit != null) {
                    if (adding()) s.select(hit, true);
                    else if (!s.sel.contains(hit.uid)) s.select(hit, false);
                    insp.tab = Inspector.NOTE;
                    drag = D_TL_PRESS;
                    dNote = hit;
                } else {
                    if (!adding()) s.sel.clear();
                    drag = D_BOX;
                }
            } else if (kf.active() && kf.pressRow(im.mx)) {
                drag = D_KF;
            } else {
                drag = D_SEEK;
                for (float[] b : bars) {
                    if (im.mx >= b[0] - 2f && im.mx <= b[1] + 2f) {
                        int id = (int) b[2];
                        if (id > LINE_BAR) s.laneSel = id;
                        insp.tab = Inspector.FIELD;
                        insp.openLine(id);
                        drag = D_NONE;
                        break;
                    }
                }
            }
        }
        if (!im.down) return;
        if (drag == D_PAN) {
            float dx = im.mx - im.pressX;
            if (!dPanMoved && Math.abs(dx) > 3f) {
                dPanMoved = true;
                if (dPanPlay) pb.pause();
            }
            if (dPanMoved) {
                double db = dx * tlSpan / TW;
                tlStart = dPanStart - db;
                seekBeat((float) (dPanBeat - db));
            }
        } else if (drag == D_SEEK) {
            if (im.mx < TX + 24f) tlStart -= tlSpan * 0.02;
            else if (im.mx > TR - 24f) tlStart += tlSpan * 0.02;
            float b = (float) beatAtX(Math.max(TX, Math.min(TR, im.mx)));
            seekBeat(im.shift || pb.playing() ? b : snap(b));
        } else if (drag == D_PV_START || drag == D_PV_END) {
            if (im.mx < TX + 24f) tlStart -= tlSpan * 0.02;
            else if (im.mx > TR - 24f) tlStart += tlSpan * 0.02;
            float b = (float) beatAtX(Math.max(TX, Math.min(TR, im.mx)));
            b = im.shift ? Math.round(b * 1000f) / 1000f : snap(b);
            if (drag == D_PV_START) dPv0 = Math.min(b, dPv1 - 1f);
            else dPv1 = Math.max(b, dPv0 + 1f);
        } else if (drag == D_TL_PRESS && Math.abs(im.mx - im.pressX) > 4f) {
            drag = D_TL_MOVE;
            dApplied = 0f;
            dLaneApplied = 0;
            dSel.clear();
            dSel.addAll(s.selected());
            dLanes.clear();
        } else if (drag == D_TL_MOVE) {
            applyMove(snapDelta((float) (beatAtX(im.mx) - beatAtX(im.pressX))), 0);
        } else if (drag == D_KF) {
            kf.dragRow(im.mx);
        }
    }

    /**
     * @return D_PV_START / D_PV_END when x is within 6 px of that edge of the preview band (the nearer one), else
     * D_NONE.
     */
    private int pvEdge(float x) {
        if (s.song.tutorial) return D_NONE;
        float d0 = Math.abs(x - bx(pvBeat(false))), d1 = Math.abs(x - bx(pvBeat(true)));
        return Math.min(d0, d1) > 6f * TOUCH ? D_NONE : d1 <= d0 ? D_PV_END : D_PV_START;
    }

    private boolean hitTempo(float mx) {
        for (Doc.Seg sg : s.doc.bpms) {
            float x = sg.beat <= tlStart ? TX + 2f : bx(sg.beat);
            if (mx >= x && mx <= x + 62f) return true;
        }
        return false;
    }

    private void commitBox() {
        float x0 = Math.min(im.pressX, im.mx), x1 = Math.max(im.pressX, im.mx);
        float y0 = Math.min(im.pressY, im.my), y1 = Math.max(im.pressY, im.my);
        if (x1 - x0 < 3f && y1 - y0 < 3f) return;
        for (Doc.DNote n : s.doc.notes) {
            if (hiddenFake(n)) continue;
            float x = bx(n.judgement);
            if (x < x0 || x > x1) continue;
            boolean hit;
            if (n.inLane() || n.bound != 0) {
                float y = markerY(n);
                hit = y >= y0 && y <= y1;
            } else {
                hit = y1 >= rowTop(n.line) && y0 <= rowTop(n.line) + rowH(n.line);
            }
            if (hit) s.sel.add(n.uid);
        }
    }

    // ================================================================== bars

    private void topBar() {
        // the tablet's bar holds the same things in 1344 (no reload, no file name), its buttons 38 high
        float by = TAB ? 9f : 11f, bh = TAB ? 38f : 34f, dy = TAB ? 11f : 13f, dh = TAB ? 34f : 30f;
        g.rect(0f, 0f, Gfx.W, 56f, Gfx.BAR);
        g.line(0f, 56f, Gfx.W, 56f, 1f, Gfx.LINE);
        if (im.button("back", 14f, by, TAB ? 86f : 82f, bh, "← 曲库", Im.GHOST, TAB ? 15 : 14)) back();
        float sx = TAB ? 108f : 104f;
        g.line(sx, 14f, sx, 42f, 1f, Gfx.LINE);
        String title = s.doc.title.isEmpty() ? s.song.name() : s.doc.title;
        float x = sx + 16f + g.text(g.fit(title, 18, TAB ? 200f : 300f), sx + 16f, 28f, 18, Gfx.INK1) + 14f;
        Color dc = Gfx.DIFF[s.diff.ordinal()];
        String dl = Theme.difficultyName(s.diff);
        float bw = g.width(dl, 13) + 22f;
        g.rrect(x, 17f, bw, 22f, 4f, dc, 0.14f);
        g.stroke(x, 17f, bw, 22f, 4f, 1.6f, dc);
        g.text(dl, x + bw * 0.5f, 28f, 13, Gfx.INK1, 1);
        if (!TAB) g.text(s.file.name(), x + bw + 12f, 28f, 13, Gfx.INK3);

        float rx = TAB ? 436f : 657f, px = rx + (TAB ? 46f : 48f), pw = TAB ? 52f : 46f;
        if (im.button("rew", rx, by, bh, bh, "", Im.NORMAL)) pb.seek(0);
        g.rewindIcon(rx + bh * 0.5f, 28f, 6f, Gfx.INK1);
        if (im.button("play", px, by, pw, bh, "", Im.PRIMARY)) pb.toggle();
        g.playIcon(px + pw * 0.5f, 28f, 8f, pb.playing(), Gfx.PRI_INK);
        float tx0 = TAB ? 548f : 771f, tx = tx0 + g.text(fmtTime(pb.pos()), tx0, 28f, 18, Gfx.INK1);
        g.text("/ " + fmtTime(pb.durationMs()), tx + 12f, 28f, 14, Gfx.INK3);
        float bx = TAB ? 736f : 997f;
        g.line(bx, 14f, bx, 42f, 1f, Gfx.LINE);
        g.text("拍", bx + (TAB ? 12f : 14f), 28f, 12, Gfx.INK3);
        g.text(String.format(Locale.ROOT, "%.2f", beat), bx + (TAB ? 32f : 40f), 28f, 16, Gfx.INK1);
        g.text("BPM", bx + (TAB ? 90f : 118f), 28f, 12, Gfx.INK3);
        g.text(Im.fmt(s.doc.bpmAt(beat)), bx + (TAB ? 122f : 158f), 28f, 16, Gfx.BPM);

        if (!TAB) {                                             // 关键帧 (K): record one at the playhead, or remove it
            boolean there = kf.atKey();
            if (im.button("kf", 1214f, 13f, 110f, 30f, there ? "◆− 关键帧 K" : "◇+ 关键帧 K",
                there ? Im.ON : Im.NORMAL, 12)) kf.toggle();
        }
        if (!TAB && im.button("reload", 1336f, 13f, 100f, 30f, "重新载入", Im.NORMAL, 12)) reloadButton();
        float sn = TAB ? 906f : 1456f; // 吸附 … 未保存 keep the desktop's spacing
        g.text("吸附", sn, 28f, 12, Gfx.INK3);
        snapIdx = im.dropdown("snap", sn + 30f + (TAB ? 0f : 8f), dy, 58f, dh, SNAP_LABELS[snapIdx], SNAP_LABELS,
            snapIdx);
        float sp0 = TAB ? 1006f : 1564f;
        g.text("速度", sp0, 28f, 12, Gfx.INK3);
        int sp = im.dropdown("speed", sp0 + 30f + (TAB ? 0f : 8f), dy, 70f, dh, SPEED_LABELS[speedIdx], SPEED_LABELS,
            speedIdx);
        if (sp != speedIdx) {
            speedIdx = sp;
            pb.setSpeed(SPEEDS[sp]);
        }
        float wx = TAB ? 1116f : 1683f;
        g.line(wx, 14f, wx, 42f, 1f, Gfx.LINE);
        String w = checks.problems > 0 ? "⚠ " + checks.problems : "✓";
        Color wc = checks.problems > 0 ? Gfx.SYNC : Gfx.OK;
        if (im.click("warn", wx + 9f, 14f, g.width(w, 13) + 12f, 28f)) insp.tab = Inspector.CHART;
        if (im.hover(wx + 9f, 14f, g.width(w, 13) + 12f, 28f)) im.cursor(Cursor.SystemCursor.Hand);
        g.text(w, wx + 15f, 28f, 13, wc);
        Color sc = s.dirty ? Gfx.SYNC : Gfx.OK;
        g.disc(wx + 58f, 28f, 4f, sc);
        g.text(s.dirty ? "未保存" : "已保存", wx + 67f, 28f, 12, sc);
        if (TAB) {
            if (im.button("save", Gfx.W - 108f, by, 96f, bh, "保存", Im.NORMAL, 15)) save(null);
            return;
        }
        if (im.button("save", 1800f, 11f, 104f, 34f, "", Im.NORMAL)) save(null);
        g.text("保存", 1813f, 28f, 14, Gfx.INK1);
        g.text("Ctrl+S", 1892f, 28f, 11, Gfx.INK3, 2);
    }

    private void rail() {
        g.rect(0f, 56f, 64f, Gfx.H - 56f, Gfx.BAR);
        g.line(64f, 56f, 64f, Gfx.H, 1f, Gfx.LINE);
        for (int t = 0; t < TOOL_NAMES.length; t++) {
            float y = TOOL_Y[t];
            boolean on = tool == t;
            boolean hv = im.hover(6f, y, 52f, TOOL_H);
            if (on) g.box(6f, y, 52f, TOOL_H, 8f, Gfx.SEL, Gfx.GND);
            else if (hv) g.rrect(6f, y, 52f, TOOL_H, 8f, Gfx.BTN);
            icon(t, 32f, y + 16f);
            String n = TOOL_NAMES[t];
            g.text(n, 32f, y + 35f, n.length() > 4 ? 8 : n.length() > 3 ? 10 : 11,
                on ? Gfx.INK1 : Gfx.INK2, 1);
            if (!TAB) g.text(TOOL_KEYS[t], 52f, y + 8f, 9, Gfx.INK3, 1);
            if (hv) im.cursor(Cursor.SystemCursor.Hand);
            if (im.click(new Im.Pair("tool", t), 6f, y, 52f, TOOL_H)) setTool(t);
        }
        g.line(14f, 116f, 50f, 116f, 1f, Gfx.LINE);
        g.line(14f, 561f, 50f, 561f, 1f, Gfx.LINE);
        g.line(14f, 669f, 50f, 669f, 1f, Gfx.LINE);
        boolean up = s.placeLine == Line.UPPER;
        if (im.click("rail-line", 6f, 676f, 52f, 36f)) s.placeLine = up ? Line.LOWER : Line.UPPER;
        g.text(up ? "放上线" : "放下线", 32f, 686f, 11, up ? Gfx.INK1 : Gfx.GND, 1);
        g.text(TAB ? "点这里换" : "Tab", 32f, 702f, 10, Gfx.INK3, 1);
    }

    /**
     * The tablet's row of buttons under the preview: what the keyboard does on the desktop (Ctrl+Z / Y / C / V / A,
     * Del, Ctrl / Shift + click, ← →), then the note count and 统计.
     */
    private void touchBar() {
        float x = PX, y = AB_Y, h = AB_H;
        if (im.button("t-undo", x, y, 60f, h, "撤销", Im.NORMAL, 14)) undo();
        if (im.button("t-redo", x + 66f, y, 60f, h, "重做", Im.NORMAL, 14)) redo();
        x += 138f;
        if (im.button("t-copy", x, y, 56f, h, "复制", Im.NORMAL, 14)) copy(false);
        if (im.button("t-paste", x + 62f, y, 56f, h, "粘贴", Im.NORMAL, 14)) paste();
        if (im.button("t-del", x + 124f, y, 56f, h, "删除", Im.DANGER, 14)) {
            if (veilTab() && s.veilSel != 0) deleteVeil();
            else deleteSel();
        }
        if (im.button("t-all", x + 186f, y, 56f, h, "全选", Im.NORMAL, 14)) {
            s.sel.clear();
            for (Doc.DNote n : s.doc.notes) s.sel.add(n.uid);
        }
        if (im.button("t-multi", x + 248f, y, 56f, h, "多选", multi ? Im.ON : Im.NORMAL, 14)) multi = !multi;
        x += 316f;
        if (im.button("t-prev", x, y, 40f, h, "◀", Im.NORMAL, 14)) stepTime(-1);
        if (im.button("t-next", x + 46f, y, 40f, h, "▶", Im.NORMAL, 14)) stepTime(1);
        String n = (s.sel.isEmpty() ? "" : "已选 " + s.sel.size() + " · ") + "共 " + s.doc.notes.size();
        g.text(n, SB_X - 10f, y + h * 0.5f, 12, Gfx.INK3, 2);
        if (im.button("stats", SB_X, SB_Y, SB_W, SB_H, "统计", statsOpen ? Im.ON : Im.NORMAL, 13)) statsOpen = !statsOpen;
    }

    /** The tablet's − / + by the timeline's ruler: zoom about the playhead, as Ctrl + wheel does. */
    private void zoomButtons() {
        float f = 0f;
        if (im.button("t-out", 68f, R_RULER + 2f, 30f, 30f, "−", Im.NORMAL, 16)) f = 1.25f;
        if (im.button("t-in", 102f, R_RULER + 2f, 30f, 30f, "+", Im.NORMAL, 16)) f = 0.8f;
        if (f == 0f) return;
        double px = (beat - tlStart) / tlSpan;
        tlSpan = Math.max(2.0, Math.min(512.0, tlSpan * f));
        tlStart = beat - px * tlSpan;
    }

    private void icon(int t, float cx, float cy) {
        switch (t) {
            case T_SELECT:
                g.tri(cx - 5f, cy - 9f, cx - 5f, cy + 6f, cx + 6f, cy + 2f, Gfx.INK1, 1f);
                g.line(cx - 1f, cy + 2f, cx + 2f, cy + 8f, 2f, Gfx.INK1);
                break;
            case T_TAP:
                g.rect(cx - 12f, cy - 3f, 24f, 6f, Gfx.GND);
                g.rect(cx - 12f, cy - 4f, 24f, 1.5f, Color.WHITE);
                break;
            case T_DRAG:                                            // the light purple pill with its diamond
                g.rrect(cx - 12f, cy - 4f, 24f, 8f, 4f, DRAG_INK);
                g.tri(cx - 4f, cy, cx, cy - 4f, cx + 4f, cy, Color.WHITE, 1f);
                g.tri(cx - 4f, cy, cx, cy + 4f, cx + 4f, cy, Color.WHITE, 1f);
                break;
            case T_HOLD:
                g.rect(cx - 9f, cy - 9f, 18f, 13f, Gfx.GND, 0.55f);
                g.rect(cx - 12f, cy + 3f, 24f, 5f, Gfx.GND);
                break;
            case T_LMINE:                                           // a mine with a long red body
                g.rect(cx - 9f, cy - 10f, 18f, 12f, Gfx.MINE, 0.45f);
                g.stroke(cx - 11f, cy + 1f, 22f, 8f, 3f, 2f, Gfx.MINE);
                break;
            case T_MINE:
                g.stroke(cx - 11f, cy - 5f, 22f, 10f, 3f, 2f, Gfx.MINE);
                for (int i = -1; i <= 1; i++) {
                    g.rect(cx + i * 6f - 1f, cy - 8f, 2f, 3f, Gfx.MINE);
                    g.rect(cx + i * 6f - 1f, cy + 5f, 2f, 3f, Gfx.MINE);
                }
                break;
            case T_TIDE:
            case T_TSTREAM:
            case T_TMINE:                                           // the same wave, in the mine red
            case T_TSMINE: {
                Color c = t == T_TMINE || t == T_TSMINE ? Gfx.MINE : Gfx.WAVE;
                boolean longKind = t == T_TSTREAM || t == T_TSMINE;
                if (longKind) g.rect(cx - 13f, cy - 10f, 26f, 8f, c, 0.4f);
                float wy = longKind ? cy + 3f : cy;
                for (int i = 0; i < 12; i++) {
                    float x0 = cx - 13f + i * 26f / 12f, x1 = x0 + 26f / 12f;
                    g.line(x0, wy + (float) Math.sin(i * 0.9) * 3f, x1, wy + (float) Math.sin((i + 1) * 0.9) * 3f,
                        2.5f, c);
                }
                break;
            }
            case T_VEIL:
                g.disc(cx, cy, 10f, Gfx.TIDE, 0.18f);
                g.circle(cx, cy, 10f, 1.6f, Gfx.TIDE);
                break;
            default:
                for (int i = 3; i >= 1; i--) g.disc(cx, cy, 4f + i * 3f, Gfx.FX, 0.16f);
                g.disc(cx, cy, 5f, Gfx.FX, 0.6f);
                break;
        }
    }

    private void statusBar() {
        g.rect(65f, TL_BOTTOM, TR - 65f, Gfx.H - TL_BOTTOM, Gfx.BAR);
        g.line(64f, TL_BOTTOM, TR, TL_BOTTOM, 1f, Gfx.LINE2);
        float x = 80f;
        x = keycap(x, "空格", "播放");
        x = keycap(x, "点击", "放置");
        x = keycap(x, "拖", "长按/移动");
        x = keycap(x, "滚轮", "走时间");
        x = keycap(x, "Ctrl+滚轮", "缩放");
        x = keycap(x, "Ctrl+C/X/V/Z", "");
        x = keycap(x, "Del", "删除");
        keycap(x, "Tab", "上/下线");
        String right;
        Doc.DLane l = s.doc.lane(s.laneSel);
        if (insp.tab == Inspector.FIELD && l != null) {
            right = "轨道 " + laneName(l.id) + " · 宽度事件 " + l.widthEv.size() + " 段";
        } else {
            right = "共 " + s.doc.notes.size() + " 个音符" + (s.sel.isEmpty() ? "" : " · 已选 " + s.sel.size());
        }
        g.text(right, TR - 74f, TL_BOTTOM + 14f, 12, Gfx.INK3, 2);
        if (im.button("stats", SB_X, SB_Y, SB_W, SB_H, "统计", statsOpen ? Im.ON : Im.NORMAL, 12)) {
            statsOpen = !statsOpen;
        }
    }

    private float keycap(float x, String key, String label) {
        float kw = g.width(key, 12) + 14f;
        g.box(x, TL_BOTTOM + 5f, kw, 18f, 4f, Gfx.BTN, Gfx.BTN_LINE);
        g.text(key, x + kw * 0.5f, TL_BOTTOM + 14f, 12, Gfx.INK2, 1);
        float lw = label.isEmpty() ? 0f : g.text(label, x + kw + 6f, TL_BOTTOM + 14f, 12, Gfx.INK3);
        return x + kw + 6f + lw + 18f;
    }
}
