package org.kelvinizer.charter;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.files.FileHandle;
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
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * 谱面编辑器主界面：顶栏（播放、吸附、保存）、左边工具栏、中间的游戏预览、下面的时间轴和右边的属性面板。
 * The editor screen: the top bar (transport, snap, speed, save), the tool rail,
 * the live game preview where notes are placed and dragged, the timeline (waveform, tempo
 * markers, note rows, field events; 假键 only with 时间轴假键 on), the status bar and the {@link Inspector} on the
 * right. On a tablet ({@link Gfx#TABLET}, Kelvin 2026-12-17 「移动端的新功能都没有，还是旧版界面」) the same 写谱
 * layout sits on a 1920 × 1200 canvas ({@link CharterApp#canvas}), with a row of buttons under the timeline in place
 * of the keyboard shortcuts. The preview sits over the song's blurred jacket, as in a game ({@link #pvJacket()}).
 */
final class EditorScreen implements CharterApp.View {
    // ---- layout (top-left based on the 1920 × 1080 canvas, or the tablet's 1344 × 840)
    /** The old tablet layout (one big preview on 1344 × 840): off since 2026-12-17, the tablet shows 写谱 too. */
    private static final boolean TAB = Gfx.PHONE;
    /** The phone's canvas height for this screen (the old tablet layout a little bigger: Kelvin 2026-12-19). */
    static final float PHONE_H = 720f;
    /**
     * 左侧工具栏的宽度：手机上 164（Kelvin 2026-12-19「最左侧那一列至少要 1.5cm 的宽度」，Pixel 7 上 720 高的画布
     * 每格约 0.092 mm），平板 88（Kelvin 2026-12-21「平板左侧的按键会不会也小了点」），电脑 64。
     * The tool rail's width: 164 on a phone (at least 1.5 cm on a Pixel 7), 88 on a tablet, 64 on a computer.
     */
    static final float RAIL_W = TAB ? 164f : Gfx.TABLET ? 88f : 64f;
    /** The top bar's height ({@link Gfx#barH}). */
    static final float BAR_H = Gfx.barH();
    /** A touch screen (the Android tablet): buttons for what the keyboard does, bigger hit areas. */
    static final boolean FINGER = Gfx.TABLET;
    /**
     * A phone (Kelvin 2026-12-18: 「强行把移动端兼容电脑版本的制谱器会导致按键过小」): the canvas is 390 high and as
     * wide as the screen, and the screen has its own bars and rails with buttons a finger can hit
     * ({@link #phoneFrame}); the timeline's rows are not shown.
     */
    static final boolean PHONE = false;
    /** The phone's top bar, bottom bar and side rails. */
    private static final float PH_TOP = 44f, PH_BOT = 56f, PH_RAIL = 66f;
    /** The phone's pane right of the preview: 0 = 音符, 1 = 事件 (and a key's settings). 预览 is {@link #full}. */
    static int phPane;
    /**
     * The preview: the game's 16 : 10 reference frame (1920 × 1200, Kelvin 2026-10-19) at scale {@link #K},
     * from (92, 68) where the 16 : 9 preview started; the inspector takes the width the narrower frame frees.
     * On a tablet it is 744 × 465, so that the inspector keeps the desktop's 518 width.
     */
    static float PH, PW, PX, PY, K;
    /**
     * 大预览 (P): the preview fills the middle as it always did; off is 写谱 (Kelvin 2026-12-10 新制谱器): a 768 × 480
     * preview with the line list under it and the note and event areas right of it. A tablet keeps the big one.
     */
    static boolean big;
    /**
     * 大预览 on the desktop (P, Kelvin 2026-12-11 「大预览的状态下，直接把预览窗口放大到整个屏幕，只保留左侧边栏」): the
     * 写谱 layout's preview alone right of the rail, as large as the window allows; a double click on a key or 浪花, or
     * 大预览 again, goes back. ({@link #big} stays the tablet's layout.)
     */
    static boolean full;

    /** Turns the desktop's 大预览 on or off. */
    static void fullView(boolean on) {
        full = on && !TAB;
        layout(false);
    }

    /** 实机 before 大预览 turned it on. */
    private boolean overlaysWas = true;

    /** 大预览 on or off; it plays in 实机 (Kelvin 2026-12-11 「进大预览自动进实机模式」) and leaving gives back the view. */
    void setFull(boolean on) {
        if (TAB || on == full) return;
        if (on) {
            overlaysWas = overlays;
            overlays = false;
        } else {
            overlays = overlaysWas;
        }
        fullView(on);
    }

    /**
     * @return true when the timeline has the 写谱 rows (垂判, 缩放, 镜头): always but in the desktop's 大预览 layout
     *         (a phone too, Kelvin 2026-12-19 「场地这些怎么还是旧版的呢？垂判呢？」)
     */
    static boolean rows() {
        return !big || TAB;
    }

    /** Puts the preview where the 大预览 or the 写谱 layout has it (a tablet always has its own). */
    static void layout(boolean bigOne) {
        if (PHONE) {
            phoneLayout();
            return;
        }
        big = bigOne || TAB;
        PH = TAB ? TAB_PH : big ? 801f : 480f;
        PW = PH * 1.6f;
        PX = TAB ? RAIL_W + 8f : 92f;
        PY = TAB ? BAR_H + 8f : 68f;
        K = PW / 1920f;
        // 写谱: the timeline starts higher for the 缩放 and 镜头 rows under 垂判 (Kelvin 2026-12-10)
        TL_TOP = TAB ? TL_BOTTOM - TAB_TL : big ? 882f : 834f;
        R_AUDIO = TL_TOP + 4f;
        R_UP = R_AUDIO + 34f;
        R_LOW = TAB ? R_UP : R_UP + R_UP_H + 4f;
        R_FIELD = TAB ? R_UP : R_LOW + R_LOW_H + 2f;
        R_SCALE = R_FIELD + R_FIELD_H + 2f;
        R_CAM = R_SCALE + R_FIELD_H + 2f;
        R_RULER = (rows() ? R_CAM : R_FIELD) + R_FIELD_H + 2f;
        // 写谱 has no docked inspector (Kelvin 2026-12-11 「把整个右侧边栏都去掉」): the timeline runs to the edge
        TR = big && !TAB ? 1402f : Gfx.W - 12f;        // a phone: the timeline runs under the panel too
        // 写谱: the inspector takes the event area's place (Kelvin 2026-12-11 「不要弹窗了」)
        Inspector.place(TAB ? PX + PW + 12f : big ? 1402f : PX + PW + 10f + NOTE_W + 8f);
        TW = TR - TX;
        SB_X = TR - SB_W - 8f;
        STATS_X = (TAB ? SB_X : TR) - 8f - StatsPanel.W;
        if (full && !TAB) {                                 // 大预览: the preview takes everything right of the rail
            PY = 60f;
            PH = Gfx.H - PY - 8f;
            PW = PH * 1.6f;
            PX = RAIL_W + (Gfx.W - RAIL_W - PW) * 0.5f;
            K = PW / 1920f;
        }
    }
    /**
     * The phone's layout: the preview left (352 wide beside the note area; narrower beside the 事件 pane, which needs
     * 520 for a key's settings; alone and as tall as it can be in 预览), the inspector over the pane.
     */
    private static void phoneLayout() {
        big = false;
        float mid = Gfx.H - PH_TOP - PH_BOT;
        PY = PH_TOP;
        if (full) {
            PH = mid;
            PW = PH * 1.6f;
            PX = (Gfx.W - PW) * 0.5f;
        } else {
            PW = phPane == 1 ? Math.max(200f, Gfx.W - PH_RAIL - 524f) : 352f;
            PH = PW / 1.6f;
            PX = PH_RAIL;
        }
        K = PW / 1920f;
        TL_TOP = Gfx.H - PH_BOT;
        R_AUDIO = R_UP = R_LOW = R_FIELD = R_SCALE = R_CAM = R_RULER = Gfx.H + 200f;   // no timeline rows
        TR = Gfx.W - 12f;
        TW = TR - TX;
        SB_X = TR - SB_W - 8f;
        STATS_X = SB_X - 8f - StatsPanel.W;
        Inspector.place(Math.max(PH_RAIL, Math.min(PX + PW + 4f, Gfx.W - 530f)));
    }

    /**
     * World y of the preview's top edge: the preview fits the game's field to a 1920 × 1200 world centred at
     * (960, 540) as a 16 : 10 screen does, so reference y is world y + 60 ({@link Field#refY}).
     */
    static final float WTOP = Field.WORLD_CY + Field.REF_H * 0.5f;
    /**
     * The timeline and status bar end at {@link #TR}: where the docked inspector starts, 28 px right of the big
     * preview (1402; 826 on a tablet, under the touch bar {@link #AB_Y}, with taller rows for fingers), or near the
     * window's edge in the 写谱 layout, whose inspector floats ({@link #layout}).
     */
    /**
     * 手机上能点的按钮最小 109 × 54（Kelvin 2026-12-19「所有可按按键高度不小于0.5cm高，1cm长」，Pixel 7 上 1 格 ≈ 0.092 mm）。
     * The smallest button a phone has: 1 cm × 0.5 cm on a Pixel 7.
     */
    static final float PHONE_BW = 109f, PHONE_BH = 54f;
    /** The canvas width (a 20 : 9 screen) whose top bar and touch bar hold every button at {@link #PHONE_BW}. */
    private static final float PHONE_FULL = 1600f;

    /**
     * How far a phone's canvas is short of {@link #PHONE_FULL}: 0 = not at all, 1 = the narrowest (1344). Its two bars
     * then narrow their buttons, so none overlap or leave the screen (Kelvin 2026-12-21 「部分设备右侧的按键会出现排版错位」).
     */
    private static float tight() {
        return TAB ? MathUtils.clamp((PHONE_FULL - Gfx.W) / (PHONE_FULL - 1344f), 0f, 1f) : 0f;
    }

    /** The touch bar's button width on a phone: twelve in a row, 轨道 keeping {@link #PHONE_BW} for its longer text. */
    private static float touchW() {
        return PHONE_BW - Math.max(0f, PHONE_FULL - Gfx.W) / 11f;
    }
    /** The phone's timeline height (音频, 垂判, 缩放, 镜头, the ruler). */
    static final float TAB_TL = 150f;
    /** The phone's preview height: what the top bar, the touch buttons (60) and the timeline leave. */
    static final float TAB_PH = PHONE_H - 4f - TAB_TL - 60f - BAR_H - 14f;
    static final float TX = TAB ? RAIL_W + 72f : 150f, TL_BOTTOM = TAB ? PHONE_H - 4f : 1052f;
    static float TR, TW;
    static final float R_UP_H = TAB ? 0f : 38f, R_LOW_H = TAB ? 0f : 42f, R_FIELD_H = TAB ? 28f : 22f;
    /** Timeline rows, set by {@link #layout}; 写谱 has 垂判 in the 场地 row and 缩放, 镜头 rows under it. */
    static float TL_TOP, R_AUDIO, R_UP, R_LOW, R_FIELD, R_SCALE, R_CAM, R_RULER;

    /** The tablet's touch bar under the timeline (undo, copy, delete, …: what the keyboard does on the desktop). */
    static final float AB_Y = TAB ? PHONE_H - 4f - TAB_TL - 60f : TL_BOTTOM + 40f, AB_H = TAB ? 54f : 68f;
    /** Hit distances grow this much for a finger. */
    private static final float TOUCH = FINGER ? 2.5f : 1f;
    /** 统计: in the status bar, or at the end of the tablet's touch bar. */
    private static final float SB_Y = FINGER ? AB_Y : TL_BOTTOM + 4f, SB_W = FINGER ? 88f : 56f,
        SB_H = FINGER ? AB_H : 20f;
    /** 统计 and its panel, set by {@link #layout}. */
    private static float SB_X, STATS_X;

    static {
        layout(false);                         // after every constant it reads (SB_W was still 0 above it)
    }

    /**
     * Tools (Kelvin 2026-11-01): select (N), the eight note kinds (keys 1–8) and 水帘 (0); lanes and lines live in
     * the 场地 tab. T_VEIL (漩涡, key 9) was removed on 2026-12-12: its slot stays so the other numbers keep their
     * keys, but the rail and the keys skip it.
     */
    static final int T_SELECT = 0, T_TAP = 1, T_HOLD = 2, T_MINE = 3, T_LMINE = 4, T_TIDE = 5, T_TSTREAM = 6,
        T_TMINE = 7, T_TSMINE = 8, T_VEIL = 9, T_CURTAIN = 10, T_DRAG = 11;
    private static final String[] TOOL_NAMES = {"选择", "水滴", "水流", "水雷", "轨道水雷", "浪花", "潮汐", "浪花水雷",
        "潮汐水雷", "漩涡", "水帘", "Drag"};
    private static final String[] TOOL_KEYS = {"N", "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "G"};
    /** By tool: the Drag (the 2D route) sits third on the rail, under 水流. */
    private static final float[] TOOL_Y = {64f, 124f, 172f, 268f, 316f, 364f, 412f, 460f, 508f, 568f, 592f, 220f};
    private static final float TOOL_H = 46f;
    /**
     * 拍数 and 轨道 snap steps (beats, lanes), 0 = 任意; Kelvin 2026-12-11 added 4/5, 2/5, 1/5 and 任意 (was 关) and gave
     * 轨道 the same list.
     */
    static final double[] SNAP_STEPS = {1, 0.8, 0.5, 0.4, 1.0 / 3, 0.25, 0.2, 1.0 / 6, 0.125, 1.0 / 12, 0.0625, 0};
    static final String[] SNAP_LABELS = {"1/1", "4/5", "1/2", "2/5", "1/3", "1/4", "1/5", "1/6", "1/8", "1/12", "1/16",
        "任意"};
    static final float[] SPEEDS = {0.25f, 0.5f, 0.75f, 1f};
    static final String[] SPEED_LABELS = {"0.25×", "0.5×", "0.75×", "1.0×"};
    /** Drag keys are yellow in the timeline and on the rail too (Kelvin 2026-12-11, were light purple). */
    private static final Color PV_BG = Gfx.c(0x050920), UP_INK = Gfx.c(0xE6ECFF), DRAG_INK = Chan.DRAG;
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
    int snapIdx = 5, speedIdx = 3;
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
    /** The view buttons' height and row pitch: finger-sized on a phone (Kelvin 2026-12-19 「部分位置字体小了」). */
    static final float PV_BTN_H = TAB ? 54f : 24f, PV_ROW = PV_BTN_H + 6f;
    /** The four preview buttons sit in a 2 × 2 grid of equal cells (Kelvin 2026-11-02). */
    static final float PV_BTN_W = TAB ? 150f : 118f, PV_BTN_GAP = 6f, PV_GRID_W = PV_BTN_W * 2f + PV_BTN_GAP;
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
    /**
     * The keys' size in the preview and the video, as the game's 按键缩放 (Kelvin 2026-12-14: 「预览可以调按键大小，然后渲染视频的时候
     * 也可以选按键大小」): an index of {@link #KEY_SIZES}, 100 % at first.
     */
    static final String[] KEY_SIZES = {"75%", "80%", "85%", "90%", "95%", "100%", "105%", "110%", "115%", "120%",
        "125%"};
    int keySize = 5;
    /** Timeline view: first visible beat and visible span in beats. */
    double tlStart = -4.0, tlSpan = 16.0;
    /** Playhead beat this frame. */
    float beat;
    private float autosaveT, wheelAcc, diskCheckT;
    /** The tablet's 多选 button: a tap adds to (or takes from) the selection, as Ctrl / Shift + click does. */
    private boolean multi;
    /** The statistics panel above the status bar's 统计 button (Kelvin 2026-10-13). */
    final StatsPanel stats = new StatsPanel();
    boolean statsOpen;
    private static final float STATS_Y = TL_BOTTOM - 6f - StatsPanel.H;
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
        D_PV_START = 12, D_PV_END = 13, D_VEIL = 14, D_VEIL_PT = 15, D_KF = 16, D_LINE = 17, D_VJ = 18;
    /**
     * The key the note area is about to place (beat NaN = none), shown in the preview the next frame too (Kelvin
     * 2026-12-10: 「我在放按键的地方移动的时候，实机画面并没有同步显示」).
     */
    float naBeat = Float.NaN, naDur, naFrac;
    int naLane;
    Line naLine;
    /**
     * The key the preview is about to place (beat NaN = none), drawn in the note area the same frame (Kelvin
     * 2026-12-11: hovering a placing tool over the preview showed nothing there).
     */
    float pgBeat = Float.NaN, pgDur, pgFrac;
    int pgLane;
    Line pgLine;
    /** The 垂判 switch dragged in the bottom row, and the last press there (a second one soon after adds one). */
    private float[] dVj;
    private long vjClick;
    private float vjClickX;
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
    /** The spot ({@link #spotOf}) each moved key had when the move began, by uid; −1 for none. */
    private final HashMap<Integer, Integer> dLanes = new HashMap<>();
    /** The preview's lanes during a move ({@link #laneIds}), and the pulled key's spot, beat and x at its start. */
    private int[] dCols = new int[0];
    private int dLeadSpot;
    private float dLeadBeat, dLeadX;
    /** The x the moved bound keys had when the move began, by uid. */
    private final HashMap<Integer, Float> dXs = new HashMap<>();
    /** How far a dragged 浪花's middle may go from the lanes' axis (reference units). */
    static final float SPAN_X_MAX = 1920f;
    private float dXApplied;
    /** A key being placed on a 浪花: the 浪花's uid (0 = in a lane), its x, and how far the 浪花 is from the line. */
    private int dBound;
    private float dX, dShift;
    /**
     * uid of the 浪花 whose 「绑定按键」 is on (Kelvin 2026-11-28), 0 when off: a click on a key in the preview binds
     * it to that 浪花, and the 水滴 / 水流 / Drag tools place keys on it.
     */
    int bindUid;
    /** The 写谱 layout's parts (Kelvin 2026-12-10 新制谱器): the line list, the vertical note area, the event area. */
    final LinePanel lines;
    final NoteArea notesArea;
    /** The event area's groups: each line the note area shows, one {@link EventArea} each (Kelvin 2026-12-11). */
    private final ArrayList<EventArea> eventAreas = new ArrayList<>();
    /** How many of {@link #eventAreas} were drawn this frame. */
    private int areasDrawn;
    /** Lines shown in the note and event areas: {@link Chan#LINE_UP}, {@link Chan#LINE_LOW} or a 浪花's uid. */
    final ArrayList<Integer> shown = new ArrayList<>();
    /** The event picked in the event area: its line, its channel ({@link Chan}) and its index (−1 = none). */
    int evCode = Chan.LINE_LOW, evKind = Chan.LOW, evIdx = -1;
    /**
     * The event editor over the note area is open (Kelvin 2026-12-11 「点击一个事件单独跳出一个界面来编辑…直接覆盖按键那一
     * 栏」), on events {@link #evLo} … {@link #evHi} (adjacent ones, Shift / Ctrl + click), {@link #evIdx} the one
     * edited.
     */
    boolean evOpen;
    int evLo = -1, evHi = -1;
    /**
     * The selected note's page open in the note area's place ({@link Inspector#keyPage}): 0 none, else
     * {@link Inspector#KP_TRAIL} … {@link Inspector#KP_MORE}.
     */
    int keyPage;

    /**
     * @return the one selected note in the 写谱 layout, whose settings and events the event area shows instead of the
     *         old 音符 page (Kelvin 2026-12-11 「原来的那种编辑界面不要了」), else null
     */
    Doc.DNote keyNote() {
        if (big && !TAB || s.sel.size() != 1 || TAB && multi) return null;   // a phone's 多选 has its own window
        return s.selected().get(0);
    }

    /** Picks event {@code idx} of the current channel alone. */
    void pickEv(int idx) {
        evIdx = evLo = evHi = idx;
    }

    /** @return the picked events {lo, hi} in a list of {@code size}: the range while it holds {@link #evIdx}. */
    int[] evRange(int size) {
        if (evLo >= 0 && evLo <= evIdx && evIdx <= evHi && evHi < size) return new int[]{evLo, evHi};
        return new int[]{evIdx, evIdx};
    }

    /** Opens the event editor over the note area (the inspector, if it covers the event area, gives way). */
    void openEv() {
        evOpen = true;
        if (insp.shown && !insp.pinned) insp.close();
    }

    /** Closes the event editor and lets go of its events (Kelvin 2026-12-11: × left them picked). */
    void closeEv() {
        evOpen = false;
        evIdx = evLo = evHi = -1;
    }

    /** @return true while the event editor is drawn in the note area's place. */
    boolean evShown() {
        if (!evOpen || evKind == Chan.VJ || evIdx < 0) return false;
        java.util.List<Doc.Ev> list = Chan.list(s.doc, evCode, evKind);
        return list != null && evIdx < list.size();
    }
    /**
     * 轨道 snap ({@link #SNAP_LABELS}, the top bar's 轨道 dropdown; A switches 任意 and the last other one; Alt holds it
     * off): 1/1 = lane centres, as 吸附轨道 did (Kelvin 2026-12-10 「可以再加一个吸附轨道的按钮」, 2026-12-11 「和拍数一样的吸附选项」).
     */
    int laneSnapIdx = 2, laneSnapLast = 2;                      // 轨道 1/2 by default (Kelvin 2026-12-13)
    /** 调线模式 (L, Kelvin 2026-12-10): the preview's 上线 and 下线 can be dragged. */
    boolean lineMode;
    /** 判定线抖动的档位 (an index of {@link LineShake#NAMES}): J jolts at it, Shift + J steps it. */
    int shakeLevel = 1;
    /** The note and event areas' time axis: pixels a beat, the body's top and bottom, the playhead's y. */
    float vPpb = 90f, vTop, vBot, vPlay;
    /** 「浪花 n」: each 浪花's number by beat, made once a frame. */
    private final HashMap<Integer, Integer> tideNos = new HashMap<>();
    /** The line dragged in 调线模式 ({@link Chan#UP} or {@link Chan#LOW}). */
    private int dLineKind;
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
        Chan.lane = Chan.NO_LANE;                                   // a chart opens on 母线, no lane ticked
        Chan.view.clear();
        pb = new Playback(app.platform);
        pb.load(s.song.audio);
        if (pb.durationMs() <= 0f) pb.setDurationMs((float) Math.max(30000.0, s.beatToMs(s.doc.lastBeat() + 8f)));
        pb.setSpeed(SPEEDS[speedIdx]);
        wave = new Waveform(s.song.audio);
        pv = app.preview;
        pv.setChart(s.chart);
        insp = new Inspector(this);
        insp.tab = TAB ? Inspector.EVENT : Inspector.NOTE;   // a phone's panel opens on the event area
        lines = new LinePanel(this);
        notesArea = new NoteArea(this);
        shown.add(Chan.LINE_LOW);
        // 「上一次编辑完从哪里退出的，再打开同一张谱就回到哪里」(Kelvin 2026-12-17)
        float[] v = s.lib.lastView(s.song, s.diff);
        if (v != null && v.length >= 3) {
            seekBeat(v[0]);
            vPpb = MathUtils.clamp(v[1], 20f, 480f);
            tlSpan = MathUtils.clamp(v[2], 2f, 512f);
            tlStart = v[0] - tlSpan * 0.25;
        }
    }

    /** Keeps where this chart was left (playhead, note-area and timeline zoom) for the next time it opens. */
    private void keepView() {
        s.lib.saveView(s.song, s.diff, beat, vPpb, (float) tlSpan);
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
        return (float) SNAP_STEPS[snapIdx];
    }

    float snap(float b) {
        double st = SNAP_STEPS[snapIdx];
        return st > 0 ? (float) (Math.round(b / st) * st) : Math.round(b * 1000f) / 1000f;
    }

    void seekBeat(float b) {
        pb.seek(s.beatToMs(b));
    }

    /**
     * 轨道编号的显示（Kelvin 2026-12-10）：轨道是 -3.5 … 3.5，整数是两条轨道之间的线；文件里照旧是 -4 … -1、1 … 4。
     * The number shown for lane {@code id}: lanes read -3.5 … 3.5 and whole numbers are the lines between them; the
     * file keeps the game's ids (-4 … -1, 1 … 4).
     */
    static String laneName(int id) {
        return Doc.num(laneShow(id));
    }

    /** @return lane {@code id} as shown: half a lane in towards the centre line. */
    static float laneShow(int id) {
        return id < 0 ? id + 0.5f : id > 0 ? id - 0.5f : 0f;
    }

    /** @return the file's lane position for a shown one (-0.5 → -1, 1 → 1.5, 0 → the centre line 0). */
    static float laneRaw(float shown) {
        return shown >= 0.5f ? shown + 0.5f : shown <= -0.5f ? shown - 0.5f : 2f * shown;
    }

    /** @return lane {@code id} {@code frac} of the way to the next lane, as shown. */
    static String posName(Doc d, int id, float frac) {
        int i = d.laneIndex(id);
        if (frac <= 0f || i < 0 || i + 1 >= d.lanes.size()) return laneName(id);
        float a = laneShow(id), b = laneShow(d.lanes.get(i + 1).id);
        return Doc.num(Math.round((a + frac * (b - a)) * 1e4f) / 1e4f);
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
        if (hist != null) {                                         // the 回溯 page alone until it is closed
            historyPage();
            return;
        }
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
        if (PHONE) {
            phoneFrame();
            return;
        }
        if (full) {                                         // 大预览: the preview, the rail and the top bar alone
            preview();
            rail();
            topBar();
            if (im.released || !im.down) endDrag();
            return;
        }
        if (TAB && TR != Gfx.W - 12f) layout(false);        // the phone's canvas is as wide as its screen
        insp.tidy();
        if (statsOpen) im.block(STATS_X, STATS_Y, StatsPanel.W, StatsPanel.H);
        float ib = Inspector.bottom();
        boolean popWas = popOpen();
        if (FxEvents.dirty) {                               // a 残影 / 故障 / 扭曲 column's edit reached its segment
            FxEvents.dirty = false;
            s.changed(true);
        }
        boolean mpWas = multiPop();
        if (popWas) im.block(popX(), POP_Y, popW(), POP_H);
        else if (mpWas) im.block(popX(), POP_Y, POP_H, MP_H);
        boolean panelWas = !big && insp.shown;
        if (panelWas) im.block(Inspector.X, BAR_H, Gfx.W - Inspector.X, ib - BAR_H);
        preview();
        if (!big) parts();
        timeline();
        rail();
        if (FINGER) touchBar();
        else statusBar();
        im.unblock();                                       // the 写谱 inspector takes the mouse again
        if (statsOpen) im.block(STATS_X, STATS_Y, StatsPanel.W, StatsPanel.H);
        // opened by this frame's click (an event under it): that click is not the panel's
        if (!big && !panelWas) im.block(Inspector.X, BAR_H, Gfx.W - Inspector.X, ib - BAR_H);
        if (popWas) im.block(popX(), POP_Y, popW(), POP_H);     // the phone's window: eventPane lets go of it
        else if (mpWas) im.block(popX(), POP_Y, POP_H, MP_H);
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
        for (int t = T_TAP; t <= T_TSMINE; t++) {
            if (im.key(Input.Keys.NUM_0 + t) || im.key(Input.Keys.NUMPAD_0 + t)) setTool(t);
        }
        if (im.key(Input.Keys.NUM_0) || im.key(Input.Keys.NUMPAD_0)) setTool(T_CURTAIN);
        if (im.key(Input.Keys.G)) setTool(T_DRAG);
        if (im.key(Input.Keys.TAB)) flipLine();
        if (im.key(Input.Keys.FORWARD_DEL) || im.key(Input.Keys.DEL)) {
            if (veilTab() && s.veilSel != 0) deleteVeil();
            else deleteSel();
        }
        if (im.key(Input.Keys.M)) {
            if (im.shift) mirrorUpDown();
            else mirror();
        }
        if (im.key(Input.Keys.D)) insp.applyTemplate(s, s.selected(), 0);
        if (im.key(Input.Keys.K)) keyframe();
        if (im.key(Input.Keys.J)) {
            if (im.shift) {
                shakeLevel = (shakeLevel + 1) % LineShake.NAMES.length;
                im.toast("判定线抖动换成「" + LineShake.describe(shakeLevel) + "」，按 J 抖");
            } else {
                shake(shakeLevel);
            }
        }
        if (im.key(Input.Keys.P) && !TAB) setFull(!full);
        if (im.key(Input.Keys.A)) {
            int free = SNAP_LABELS.length - 1;
            if (laneSnapIdx != free) laneSnapLast = laneSnapIdx;
            laneSnapIdx = laneSnapIdx != free ? free : laneSnapLast;
            im.toast("轨道吸附：" + SNAP_LABELS[laneSnapIdx] + (laneSnapIdx != free ? "（按住 Alt 临时不吸）" : ""));
        }
        if (im.key(Input.Keys.L)) {
            lineMode = !lineMode;
            im.toast(lineMode ? "调线模式：在预览里拖上线、下线" : "调线模式：关");
        }
        if (im.key(Input.Keys.ENTER) && !im.textFocus() && !s.sel.isEmpty()) insp.show(Inspector.NOTE);
        if (im.key(Input.Keys.ESCAPE) && statsOpen) statsOpen = false;
        else if (im.key(Input.Keys.ESCAPE) && !im.popupOpen()) {
            if (bindUid != 0) bindUid = 0;
            else if (evShown()) closeEv();
            else if (keyPage != 0) keyPage = 0;
            else if (!s.sel.isEmpty()) s.sel.clear();
            else if (!big && insp.shown) insp.close();
            else tool = T_SELECT;
        }
        if (im.key(Input.Keys.LEFT)) {
            if (im.alt) panLane(-1);
            else stepTime(-1);
        }
        if (im.key(Input.Keys.RIGHT)) {
            if (im.alt) panLane(1);
            else stepTime(1);
        }
        if (im.key(Input.Keys.UP)) nudge(1);
        if (im.key(Input.Keys.DOWN)) nudge(-1);
        if (im.key(Input.Keys.HOME)) pb.seek(0);
        if (im.key(Input.Keys.BACK)) back();
    }

    /** Writes the crash-safety copy now (the app goes to the background, where Android may close it). */
    void autosaveNow() {
        if (s.dirty) s.lib.autosave(s.song, s.diff, s.doc.toJson());
        keepView();
    }

    /** Ctrl or Shift held, or the tablet's 多选 on: a click adds to the selection. */
    boolean adding() {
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

    void wheelTime() {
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
     * Like moving a judgement, every event goes along (all absolute since Kelvin 2026-12-11).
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

    /** Deletes the selected curtain (水帘 page). */
    void deleteVeil() {
        Doc.DVeil v = selVeil();
        if (v == null) return;
        s.mark();
        s.doc.curtains.remove(v);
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
            insp.show(Inspector.CURTAIN);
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
        keepView();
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
        float ly = e.landY(n), dp = pos - pv.drawShift(d.type);
        float off = dp + pv.bodyShift(d.type, dp) + h * 0.5f + d.pivotY;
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
        // where the 浪花 is drawn: its leading edge (its keys' midlines land tideShift, half its bar, past it),
        // half its bar in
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
        return snapSeaX(x, sfMid - sfHalf, sfMid + sfHalf);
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

    /** Picks a tool; 水帘 also opens its tab, whose list and card it works with. */
    void setTool(int t) {
        if (t == T_VEIL) return;                                // 漩涡 removed 2026-12-12
        tool = t;
        if (t != T_SELECT) lastTool = t;
        if (t == T_CURTAIN) insp.show(Inspector.CURTAIN);
    }

    /** @return true for the 水帘 tool. */
    private boolean veilTool() {
        return tool == T_CURTAIN;
    }

    NoteType placeType() {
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
    boolean longTool() {
        return tool == T_HOLD || tool == T_LMINE || tool == T_TSTREAM || tool == T_TSMINE;
    }

    boolean placing() {
        return (tool >= T_TAP && tool <= T_TSMINE) || tool == T_DRAG;
    }

    /**
     * Steps per lane of a 水滴, 水流, Drag, 水雷 or 轨道水雷 placed or moved on a judgement line: they go anywhere, not
     * only into a lane (Kelvin 2026-12-03 「直接把下面的这个判定线也允许放置无轨按键吧，drag和drop分开处理太麻烦了」;
     * Drags took quarters before; 水雷 since 2026-12-04): 240 a lane so every 轨道 step is whole (it was 20); 任意
     * keeps the old twentieths ({@link #FREE}).
     */
    static final int SPOTS = 240, FREE = SPOTS / 20;

    /** @return the 轨道 step in spots: the dropdown's, or {@link #FREE} for 任意 and while Alt is held. */
    int laneStep() {
        int st = (int) Math.round(SNAP_STEPS[laneSnapIdx] * SPOTS);
        return st > 0 && !im.alt ? st : FREE;
    }

    /**
     * @return spot {@code q} put on the grid of every {@code st} spots counted from {@code a} (the centre of lane 0.5,
     *         so 4/5 and 2/5 sit evenly about the middle), within 0 … {@code last}
     */
    static int onGrid(int q, int st, int a, int last) {
        return MathUtils.clamp(a + Math.round((q - a) / (float) st) * st, 0, last);
    }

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
        pgBeat = Float.NaN;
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
        float bColK = bColA - PV_BTN_W - PV_BTN_GAP;                 // the key size, left of those
        boolean overUi = TAB ? im.inside(PX + PW - 12f - PV_GRID_W, bTagY, PV_GRID_W, pvMenu ? 5f * PV_ROW : PV_BTN_H)
            : big && im.inside(bColK, bTagY, PX + PW - 12f - bColK, PV_ROW + PV_BTN_H)
            || overlays && im.inside(PX + 12f, PY + 12f, 260f, 54f);
        boolean inCanvas = im.hover(PX, PY, PW, PH) && !overUi;
        float rx = rxOf(im.mx), ry = ryOf(im.my);
        GameEngine e = pv.engine();
        LaneLayout lay = e.layout();
        Doc.DNote hot = ready && inCanvas && drag == D_NONE ? noteAt(rx, ry, placing()) : null;
        if (ready && inCanvas && drag == D_NONE && veilPage() && (handleAt() != H_NONE || veilAt(rx, ry) != 0)) {
            hot = null;                                         // on the 水帘 page the curtain is on top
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
                g.text("上线 · " + Chan.show(Chan.UP, Field.refY(upY)), rEdge, uy(upY) + 15f, 12, Gfx.INK1, 2);
                g.text("下线 · " + Chan.show(Chan.LOW, Field.refY(lowY)), rEdge, uy(lowY) - 12f, 12, Gfx.GND, 2);
                if (lineMode) lineHandles();
                // binding, or dragging a bound key: the 浪花's own frame instead of the lanes' grid
                Doc.DNote ft = bindTide() != null ? bindTide()
                    : drag == D_MOVE && dNote != null && dNote.bound != 0 ? s.doc.byUid(dNote.bound) : null;
                if (ft != null) seaGrid(ft, drag == D_MOVE ? dNote.line : s.placeLine);
                else if (placing()) grid(e, lay);           // no dashed lane centres since 2026-12-11 (Kelvin)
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
                    int i = lay.indexAtX(rx), q = spotTool() ? spot(lay, rx) : -1;
                    float tb = snap(beatAtRef(s.placeLine, ry));
                    if (q >= 0) ghost(tb, 0f, lay.idAt(q / SPOTS), (q % SPOTS) / (float) SPOTS, s.placeLine, Float.NaN);
                    else if (i >= 0 || laneless()) {
                        ghost(tb, 0f, i >= 0 ? lay.idAt(i) : 0, 0f, s.placeLine, Float.NaN);
                    }
                }
            } else if (placing() && overlays && !Float.isNaN(naBeat) && naLine != null) {
                ghost(naBeat, naDur, naLane, naFrac, naLine, Float.NaN);     // the key the note area is placing
            }
            naBeat = Float.NaN;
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
            String tip = PHONE ? "绑定按键：点键绑到这条浪花 ·「取消」结束"
                : "绑定按键：点一个键把它绑到这条浪花上；拿水滴 / 水流 / Drag 工具点空处直接放 · Esc 结束";
            float tw = g.width(tip, 13) + 24f, tx = PX + (PW - tw) * 0.5f;
            g.box(tx, PY + 44f, tw, 28f, 4f, Gfx.BAR, Gfx.WAVE);
            g.text(tip, tx + 12f, PY + 58f, 13, Gfx.INK1);
        }
        // the view buttons: a grid over the preview's top right (tablet), or one row under it (写谱); none in 大预览
        if (!full && !PHONE) viewButtons(bTagX, bTagY, bCol2, bCol0, bColA);
        if (lineMode && overlays && !PHONE) {
            String tip = "调线模式（L）：拖上线、下线 · 没记关键帧时改整首，记了（K）之后改第 "
                + String.format(Locale.ROOT, "%.2f", beat) + " 拍 · 再按 L 退出";
            float tw = g.width(tip, 12) + 20f, tx = PX + (PW - tw) * 0.5f;
            g.box(tx, PY + PH - 34f, tw, 24f, 4f, Gfx.BAR, Gfx.SYNC);
            g.text(tip, tx + 10f, PY + PH - 22f, 12, Gfx.SYNC);
        }

        pvInput(ready, inCanvas, hot, rx, ry);
    }

    /** The preview's view buttons: a grid over its top right (tablet), or one row under it (写谱). */
    /** The phone's 显示 button is on: the view buttons show under it. */
    private boolean pvMenu;

    private void viewButtons(float bTagX, float bTagY, float bCol2, float bCol0, float bColA) {
        float bColK = bColA - PV_BTN_W - PV_BTN_GAP;
        float[] bx = big ? new float[]{bTagX, bCol2, bTagX, bCol2, bColA, bCol0, bCol0, bColA, bColK} : new float[9];
        float r1 = bTagY + PV_ROW;
        float[] by = big ? new float[]{bTagY, bTagY, r1, r1, r1, bTagY, r1, bTagY, bTagY} : new float[9];
        if (TAB) {                                          // a phone: finger-sized, shown by 显示 (pvMenu)
            float mx = PX + PW - 12f - PHONE_BW;
            // see-through while closed, so the lines and their labels under it still show (Kelvin 2026-12-21)
            if (!pvMenu) g.rrect(mx, bTagY, PHONE_BW, PHONE_BH, 6f, Gfx.BTN, 0.3f);
            if (im.button("pv-menu", mx, bTagY, PHONE_BW, PHONE_BH, "显示", pvMenu ? Im.ON : Im.GHOST, 17)) {
                pvMenu = !pvMenu;
            }
            int[] order = {0, 1, 2, 3, 4, 8};               // two columns under 显示; 比例 and 导出 are off
            by[7] = -4000f;                                 // 定轨对齐 is in the 多选 window
            for (int i = 0; i < order.length; i++) {
                bx[order[i]] = PX + PW - 12f - (2 - i % 2) * (PV_BTN_W + PV_BTN_GAP) + PV_BTN_GAP;
                by[order[i]] = pvMenu ? bTagY + (1 + i / 2) * PV_ROW : -4000f;
            }
        }
        float bw = big ? PV_BTN_W : (PW - 32f) / 9f;
        int bs = big ? TAB ? 15 : 12 : 11;
        float bh = big ? PV_BTN_H : 24f;
        if (!big) {
            for (int i = 0; i < 9; i++) {
                bx[i] = PX + i * (bw + 4f);
                by[i] = PY + PH + 8f;
            }
        }
        if (im.button("pv-sync", bx[0], by[0], bw, bh, SYNC_LABELS[pv.syncHint()], Im.NORMAL, bs)) {
            pv.setSyncHint((pv.syncHint() + 1) % SYNC_LABELS.length);
        }
        if (im.button("pv-view", bx[1], by[1], bw, bh, "⇆ 实机", overlays ? Im.NORMAL : Im.ON, bs)) {
            overlays = !overlays;
        }
        if (im.button("pv-zone", bx[2], by[2], bw, bh, (big ? "显示：判定区 " : "判定区 ") + (zone ? "✓" : "×"),
            Im.NORMAL, bs)) {
            zone = !zone;
        }
        if (im.button("pv-fake", bx[3], by[3], bw, bh, (big ? "时间轴假键 " : "假键 ") + (timelineFakes ? "✓" : "×"),
            Im.NORMAL, bs)) {
            timelineFakes = !timelineFakes;
        }
        if (im.button("pv-range", bx[4], by[4], bw, bh, "判定范围 " + (ranges ? "✓" : "×"),
            ranges ? Im.ON : Im.NORMAL, bs)) {
            ranges = !ranges;
        }
        if (!FINGER) {                                          // no ffmpeg on a tablet
            ratio = im.dropdown("pv-ratio", bx[5], by[5], bw, bh, (big ? "视频比例 " : "比例 ") + RATIOS[ratio], RATIOS,
                ratio);
            if (im.button("pv-export", bx[6], by[6], bw, bh, big ? "导出预览视频" : "导出视频", Im.NORMAL, bs)) askExport();
        }
        keySize = im.dropdown("pv-keysize", bx[8], by[8], bw, bh, (big ? "按键大小 " : "按键 ") + KEY_SIZES[keySize],
            KEY_SIZES, keySize);
        pv.setNoteSize(0.75f + keySize * 0.05f);                   // the video uses the preview's
        if (overlays && im.button("pv-snap", bx[7], by[7], bw, bh,
            !big ? "定轨对齐" : s.sel.isEmpty() ? "定轨对齐（全谱）" : "定轨对齐（选中的）", Im.NORMAL, bs)) {
            snapLanes();
        }
    }

    /** The preview's wheel, presses, right-click delete and drags. */
    private void pvInput(boolean ready, boolean inCanvas, Doc.DNote hot, float rx, float ry) {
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
                + VideoExport.HEIGHT + "，每秒 " + VideoExport.FPS + " 帧，换比例先在「视频比例」里选），按键大小 " + KEY_SIZES[keySize]
                + "（在预览的「按键」下拉里换）：开场 3、2、1 倒数，"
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
        tipAvoid.clear();
        if (one != null) {                                 // where the other notes are, for the tip to keep off
            for (Doc.DNote m : s.doc.notes) {
                if (m == one || !noteBox(m, beat, box)) continue;
                tipAvoid.add(ux(box.x), uy(box.y + box.height), box.width * K, box.height * K);
            }
            tipAvoid.add(PX + 12f, PY + 12f, g.width("预览 · 第 000.00 拍 · 轨道 -0.5 宽 000", 12), 24f); // the tag
        }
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
                String lane = posName(s.doc, n.lane, Doc.betweenable(n.type) ? n.frac : 0f);
                String at = n.inLane() ? " · 轨 " + lane : n.bound != 0 ? " · 浪花上 x " + Doc.num(n.seaX) : "";
                String tip = n.nameZh() + at + " · 拍 "
                    + Im.fmt(n.judgement);
                float tw = g.width(tip, 12) + 18f;
                float fx = 0f, fy = 0f;
                if (n.sustained()) {
                    handlePt(n);
                    fx = ux(obPt[0]);
                    fy = uy(obPt[1]);
                    tipAvoid.add(fx - 8f, fy - 10f, g.width("拖动改时长", 12) + 22f, 20f);
                }
                tipSpot(n.uid, x, y, w, h, tw);
                g.box(tipX, tipY, tw, 26f, 4f, Gfx.BAR, Gfx.SEL_LINE);
                g.text(tip, tipX + 9f, tipY + 13f, 12, Gfx.INK1);
                if (n.sustained()) {
                    g.disc(fx, fy, 6f, Color.WHITE);
                    g.text("拖动改时长", fx + 12f, fy, 12, Gfx.INK1);
                }
            }
        }
    }

    /** Screen boxes (x, top, w, h) of the notes on screen besides the selected one, for {@link #tipSpot}. */
    private final com.badlogic.gdx.utils.FloatArray tipAvoid = new com.badlogic.gdx.utils.FloatArray();
    private float tipX, tipY;
    private int tipPick = -1, tipUid;

    /**
     * Places the selected note's tip (Kelvin 2026-12-17 「挡视线的标签，能不能自动规划一下」): of the spots around the
     * note (right, left, above, below, the corners), the one inside the preview that covers the least of the other
     * notes and the 拖动改时长 handle, the earlier spot on a tie; never over the note itself. It stays where it was
     * until another spot is clearly better, so it does not jump about while notes pass.
     */
    private void tipSpot(int uid, float x, float y, float w, float h, float tw) {
        if (uid != tipUid) tipPick = -1;
        tipUid = uid;
        int pick = -1;
        final float th = 26f, gap = 12f, cy = y + h * 0.5f - th * 0.5f, mx = x + w * 0.5f - tw * 0.5f;
        float[] spots = {
            x + w + gap, cy, x - tw - gap, cy, mx, y - th - gap, mx, y + h + gap,
            x + w + gap, y - th - gap * 0.5f, x + w + gap, y + h + gap * 0.5f,
            x - tw - gap, y - th - gap * 0.5f, x - tw - gap, y + h + gap * 0.5f};
        float best = Float.MAX_VALUE;
        for (int i = 0; i < spots.length; i += 2) {
            float sx = MathUtils.clamp(spots[i], PX + 4f, PX + PW - tw - 4f);
            float sy = MathUtils.clamp(spots[i + 1], PY + 4f, PY + PH - th - 4f);
            // its own note counts most; the spot it had wins unless another is clearly clearer
            float cost = overlap(sx, sy, tw, th, x, y, w, h) * 4f + (i == tipPick ? -400f : i);
            float[] a = tipAvoid.items;
            for (int k = 0; k < tipAvoid.size; k += 4) {
                cost += overlap(sx, sy, tw, th, a[k], a[k + 1], a[k + 2], a[k + 3]);
            }
            if (cost < best) {
                best = cost;
                pick = i;
                tipX = sx;
                tipY = sy;
            }
        }
        tipPick = pick;
    }

    /** @return the area two boxes (x, top, w, h) share, each grown by 4 px */
    private static float overlap(float ax, float ay, float aw, float ah, float bx, float by, float bw, float bh) {
        float ox = Math.min(ax + aw, bx + bw) - Math.max(ax, bx) + 8f;
        float oy = Math.min(ay + ah, by + bh) - Math.max(ay, by) + 8f;
        return ox > 0f && oy > 0f ? ox * oy : 0f;
    }

    // ---- 水帘 page (the 漩涡 page of Kelvin 2026-10-23, curtains only since 2026-12-12)

    /** @return true when the preview edits curtains: the 水帘 tab with the select tool, or the 水帘 tool. */
    private boolean veilPage() {
        return veilTab() && tool == T_SELECT || veilTool();
    }

    /** @return true on the 水帘 tab. */
    private boolean veilTab() {
        return insp.tab == Inspector.CURTAIN;
    }

    /** @return the selected veil when it belongs to the open tab, else null. */
    private Doc.DVeil selVeil() {
        Doc.DVeil v = s.doc.veilByUid(s.veilSel);
        return v != null && veilList().contains(v) ? v : null;
    }

    /** @return the curtains the 水帘 tab shows. */
    List<Doc.DVeil> veilList() {
        return s.doc.curtains;
    }

    /**
     * The exact outline of every curtain showing at the playhead; the selected one in the accent colour,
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
            g.text("水帘" + (i + 1), vcx, vcy + 20f, 12, c, 1);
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

    /** 水帘 tool: a click off the others adds a round one centred there, from the playhead for 8 beats. */
    private void placeVeil(float rx, float ry) {
        s.mark();
        Doc.DVeil v = new Doc.DVeil();
        v.x = Math.round(Field.refX(rx));
        v.y = Math.round(Field.refY(ry));
        v.start = snap(beat);
        v.end = v.start + 8f;
        s.doc.curtains.add(v);
        s.veilSel = v.uid;
        insp.show(Inspector.CURTAIN);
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

    /**
     * Sizes the dragged veil: the edge of a circle, or a polygon scaled so the dragged point is as far out as the
     * pointer (the shape stays as it was added, Kelvin 2026-12-11).
     */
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
            float d0 = (float) Math.hypot(dVeil.points[2 * dHandle], dVeil.points[2 * dHandle + 1]);
            float r0 = Inspector.size(dVeil), d = (float) Math.hypot(dx, dy);
            if (d0 < 1f || r0 <= 0f) return;
            float r = Math.max(Veil.MIN_SIZE, Math.min(Veil.MAX_SIZE, Math.round(r0 * d / d0)));
            if (r == Math.round(r0)) return;
            lazyMark();
            Inspector.scale(dVeil, r / r0);
        }
        s.changed(true);
    }

    private boolean handleHit(Doc.DNote n, float rx, float ry) {
        if (!noteBox(n, beat, box)) return false;
        handlePt(n);
        return Math.abs(rx - obPt[0]) * K < 14f * TOUCH && Math.abs(ry - obPt[1]) * K < 14f * TOUCH;
    }

    /** @return lane {@code id} {@code frac} of the way to the next lane, as shown ({@link #posName}). */
    private String lanePosName(int id, float frac) {
        return posName(s.doc, id, frac);
    }

    /** The dashed box of the note about to be placed; {@code bx} is its x on the binding 浪花, NaN in a lane. */
    private void ghost(float tb, float dur, int laneId, float frac, Line line, float bx) {
        GameEngine e = pv.engine();
        LaneLayout lay = e.layout();
        NoteType type = placeType();
        boolean up = line == Line.UPPER;
        boolean bound = !Float.isNaN(bx);
        if (!bound) {
            pgBeat = tb;
            pgDur = dur;
            pgLane = laneId;
            pgFrac = frac;
            pgLine = line;
        }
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
        if (lineMode && pressLine()) return;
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
            long now = com.badlogic.gdx.utils.TimeUtils.millis();
            boolean twice = hot.uid == pvClickUid && now - pvClickT < 400;
            pvClickT = now;
            pvClickUid = hot.uid;
            if (twice && full) {
                backTo(hot);
                return;
            }
            evOpen = false;                                     // the note area comes back for the key
            if (adding()) s.select(hot, true);
            else if (!s.sel.contains(hot.uid)) s.select(hot, false);
            insp.show(Inspector.NOTE);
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
        int q = spotTool() ? spot(lay, rx) : -1;
        if (q >= 0) {
            dLane = lay.idAt(q / SPOTS);
            dFrac = (q % SPOTS) / (float) SPOTS;
        }
    }

    /** The last press on a key in the 大预览 preview, for its double click. */
    private long pvClickT;
    private int pvClickUid;

    /** 大预览: a double click on a key or 浪花 goes back to 写谱 with it picked and its line in the note area. */
    void backTo(Doc.DNote n) {
        setFull(false);
        showLine(n.bound != 0 ? n.bound : n.line == Line.UPPER ? Chan.LINE_UP : Chan.LINE_LOW, false);
        s.select(n, false);
        insp.show(Inspector.NOTE);
    }

    /**
     * Tab (Kelvin 2026-12-11, in place of the rail's 放上线 / 放下线): 天线 ↔ 地线 in the note area and the event area,
     * and keys placed in the preview go on that line.
     */
    void flipLine() {
        showLine(s.placeLine == Line.UPPER ? Chan.LINE_LOW : Chan.LINE_UP, false);
        im.toast(s.placeLine == Line.UPPER ? "天线" : "地线");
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
            case D_LINE:
                lineTo(ry);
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
        for (Doc.DNote n : dSel) {
            if (n.bound != 0 && !dSel.contains(s.doc.byUid(n.bound))) dXs.put(n.uid, n.seaX);
            else if (n.spanned()) dXs.put(n.uid, n.spanX);      // a 浪花 of its own length: its middle moves
        }
        dLanes.clear();
        dCols = laneIds(pv.engine().layout());
        for (Doc.DNote n : dSel) dLanes.put(n.uid, spotOf(dCols, n));
        dLeadSpot = spotOf(dCols, dNote);
        dLeadBeat = dNote.judgement;
        dLeadX = dNote.seaX;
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
        // the pulled key lands as a placed one would: its beat and place on the grids, the rest move with it
        float db = snap(dLeadBeat + (dist(dNote.line, ry) - dist(dNote.line, py)) / spd()) - dLeadBeat;
        int dl = li >= 0 && dLane >= 0 ? moveSpots(dCols, dNote.type, dLeadSpot, li - dLane, dLanes.values())
            : dLaneApplied;
        float raw = (rx - px) / Field.kx(), dx;
        if (dNote.bound != 0 && seaFrame(s.doc.byUid(dNote.bound))) {
            dx = seaMove(dLeadX, raw, sfMid - sfHalf, sfMid + sfHalf);
        } else {
            float st = CELL * laneStep() / SPOTS;
            dx = Math.round(raw / st) * st;
        }
        applyMove(db, dl, dx);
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
            n.shift(db - dApplied);                     // as a whole, absolute events too, as in the note area
            Integer o = dLanes.get(n.uid);
            if (n.inLane() && o != null && o >= 0) putAt(dCols, n, o + dl);
            Float ox = dXs.get(n.uid);
            if (n.bound != 0 && ox != null) {
                float lo = -960f, hi = 960f;
                if (seaFrame(s.doc.byUid(n.bound))) {                 // on its 浪花's bar
                    lo = sfMid - sfHalf;
                    hi = sfMid + sfHalf;
                }
                n.seaX = MathUtils.clamp(ox + dx, lo, hi);
            } else if (n.spanned() && ox != null) {
                n.spanX = MathUtils.clamp(ox + dx, -SPAN_X_MAX, SPAN_X_MAX);
            }
        }
        dApplied = db;
        dLaneApplied = dl;
        dXApplied = dx;
        s.changed(true);
    }

    float snapDelta(float d) {
        double st = SNAP_STEPS[snapIdx];
        return st > 0 ? (float) (Math.round(d / st) * st) : Math.round(d * 1000f) / 1000f;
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
            case D_PRESS_NOTE:                                  // a click without a drag: the note area follows
                if (im.released && dNote != null && !full && !adding()) showNoteLine(dNote);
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
            case D_LINE:
            case D_TL_MOVE:
            case D_VEIL:
            case D_VEIL_PT:
                if (dMarked) s.changed(false);
                break;
            case D_KF:
                kf.release();
                break;
            case D_VJ:
                if (dVj != null) {
                    s.doc.vjudge.sort((p, q) -> Float.compare(p[0], q[0]));
                    evIdx = s.doc.vjudge.indexOf(dVj);
                }
                dVj = null;
                if (dMarked) s.changed(false);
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
        insp.show(Inspector.NOTE);
    }

    // ================================================================== 写谱 layout (Kelvin 2026-12-10 新制谱器)

    /** Width of the 写谱 layout's note area: 1.5 × the first one's 300 (Kelvin 2026-12-11 「音符区原来的1.5倍差不多了」). */
    static final float NOTE_W = 450f;

    /**
     * The 写谱 layout's parts: the line list under the preview, the note area right of it, then the event area to the
     * window's edge: a group for each line the note area shows (Kelvin 2026-12-11 「左上角的天线/地线toggle控制着右侧怎么
     * 显示」), 天线 and 地线 first, each as wide as its columns need.
     */
    private void parts() {
        shown.removeIf(c -> c > 0 && !Chan.tide(s.doc.byUid(c)));
        if (shown.isEmpty()) shown.add(Chan.LINE_LOW);
        tideNos.clear();
        float x = PX + PW + 10f, ex = x + NOTE_W + 8f, bottom = TL_TOP - 8f;
        vTop = PY + 52f;
        vBot = bottom - 4f;
        vPlay = vBot - 110f;
        lines.draw(PX, PY + PH + 40f, PW, bottom - PY - PH - 40f);
        Doc.DNote key = keyNote();
        if (key != null && insp.shown && insp.tab == Inspector.NOTE) insp.close();    // the event area shows it
        if (key == null) {
            keyPage = 0;
            if (evOpen && evCode > 0 && s.doc.byUid(evCode) != null && !Chan.tide(s.doc.byUid(evCode))) closeEv();
        }
        if (evShown()) insp.evPanel(x, PY, NOTE_W, bottom - PY);
        else if (keyPage != 0) insp.keyPage(key, x, PY, NOTE_W, bottom - PY);
        else notesArea.draw(x, PY, NOTE_W, bottom - PY);
        areasDrawn = 0;
        if (insp.shown) return;                             // the inspector has the event area's place
        if (key != null) {                                  // one note: its settings over its own event columns
            if (eventAreas.isEmpty()) eventAreas.add(new EventArea(this));
            float kw = Gfx.W - 8f - ex;
            EventArea a = eventAreas.get(0);
            a.pick = keyKinds(key);
            a.draw(key.uid, ex, PY, kw, bottom - PY, Inspector.KEY_HEAD);
            a.pick = null;
            int[] ks = a.shownKinds();
            for (int i = 0; i < ks.length; i++) {               // 残影 / 故障 / 扭曲: their other settings (长度, 频率 …)
                if (ks[i] < Chan.FX_TRAIL || ks[i] > Chan.FX_DIST) continue;
                float bx = a.colX(i) + a.columnWidth() - 46f;
                if (im.button(new Im.Pair("key-fxp", ks[i]), bx, PY + Inspector.KEY_HEAD + 30f, 44f, 20f, "参数",
                    Im.GHOST, 11)) {
                    keyPage = Inspector.KP_TRAIL + ks[i] - Chan.FX_TRAIL;
                    closeEv();
                }
            }
            insp.keyHead(key, ex + 6f, PY + 28f, kw - 12f);
            if (im.button("key-x", ex + kw - 32f, PY + 3f, 26f, 22f, "×", Im.GHOST, 15)) s.sel.clear();
            areasDrawn = 1;
            return;
        }
        ArrayList<Integer> codes = new ArrayList<>();
        if (shown.contains(Chan.LINE_UP)) codes.add(Chan.LINE_UP);
        if (shown.contains(Chan.LINE_LOW)) codes.add(Chan.LINE_LOW);
        for (int c : shown) if (c > 0) codes.add(c);
        while (eventAreas.size() < codes.size()) eventAreas.add(new EventArea(this));
        int cols = 0;
        for (int c : codes) cols += Math.max(1, Chan.kinds(s.doc, c).length);
        float gap = 6f, ew = Gfx.W - 8f - ex - gap * (codes.size() - 1), gx = ex;
        for (int i = 0; i < codes.size(); i++) {
            int c = codes.get(i);
            float w = ew * Math.max(1, Chan.kinds(s.doc, c).length) / cols;
            eventAreas.get(i).draw(c, gx, PY, w, bottom - PY);
            gx += w + gap;
        }
        areasDrawn = codes.size();
    }

    /** @return the lines whose event groups were drawn this frame, in order. */
    int[] areaCodes() {
        int[] c = new int[areasDrawn];
        for (int i = 0; i < areasDrawn; i++) c[i] = eventAreas.get(i).code();
        return c;
    }

    /** @return the event area group of line {@code code} (the first one if it has none). */
    EventArea area(int code) {
        for (EventArea a : eventAreas) if (a.code() == code) return a;
        return eventAreas.isEmpty() ? new EventArea(this) : eventAreas.get(0);
    }

    /** @return the y of beat {@code b} in the note and event areas (later beats higher). */
    float vy(float b) {
        return vPlay - (b - beat) * vPpb;
    }

    /** @return the beat at y in the note and event areas. */
    float vBeat(float y) {
        return beat + (vPlay - y) / vPpb;
    }

    /** The wheel over the note or event area: time, or with Ctrl the areas' zoom. */
    void wheelV() {
        if (im.ctrl) vPpb = MathUtils.clamp(vPpb * (float) Math.pow(1.2, -im.wheel), 20f, 480f);
        else wheelTime();
    }

    /** Two fingers pinching over the note or event area: the areas' zoom, as Ctrl+wheel. */
    void pinchV() {
        vPpb = MathUtils.clamp(vPpb * im.pinch, 20f, 480f);
    }

    /** @return true while keys snap along the line: 轨道 not 任意 and Alt not held. */
    boolean snapOn() {
        return SNAP_STEPS[laneSnapIdx] > 0 && !im.alt;
    }

    /** @return 「天线」, 「地线」, 「浪花 n」 (n counts the 浪花 by beat, from 1) or a key's name and beat. */
    String lineName(int code) {
        if (code == Chan.LINE_UP) return "天线";
        if (code == Chan.LINE_LOW) return "地线";
        Doc.DNote k = s.doc.byUid(code);
        if (k != null && !Chan.tide(k)) return k.nameZh() + " · 第 " + Im.fmt(k.judgement) + " 拍";
        if (!tideNos.containsKey(code)) {
            ArrayList<Doc.DNote> tides = new ArrayList<>();
            for (Doc.DNote n : s.doc.notes) if (Chan.tide(n)) tides.add(n);
            tides.sort((a, b) -> Float.compare(a.judgement, b.judgement));
            for (int i = 0; i < tides.size(); i++) tideNos.put(tides.get(i).uid, i + 1);
        }
        Integer no = tideNos.get(code);
        return no != null ? "浪花 " + no : "浪花";
    }

    /**
     * The note area follows a click in the preview: a 浪花 (Kelvin 2026-12-11: 「点击浪花以后，中间放按键的那一列就自动
     * 跳转到绑定浪花的模式」) alone, where a click places a key bound to it; a key its line, when not shown yet (a key
     * on the 浪花 shown stays there).
     */
    void showNoteLine(Doc.DNote n) {
        if (n.bound != 0 && shown.contains(n.bound)) return;
        int code = Chan.tide(n) ? n.uid : n.line == Line.UPPER ? Chan.LINE_UP : Chan.LINE_LOW;
        if (!shown.contains(code)) showLine(code, false);
    }

    /** Shows a line in the note and event areas alone, or (adding) beside the others, three at most. */
    void showLine(int code, boolean add) {
        if (!add) {
            shown.clear();
            shown.add(code);
            if (code == Chan.LINE_UP) s.placeLine = Line.UPPER;         // the preview places on the line shown
            if (code == Chan.LINE_LOW) s.placeLine = Line.LOWER;
        } else if (shown.contains(code)) {
            if (shown.size() > 1) shown.remove(Integer.valueOf(code));
        } else if (shown.size() >= 3) {
            im.toast("最多同时看 3 条线");
        } else {
            shown.add(code);
        }
        if (shown.contains(code) && evCode != code) {           // K and 调线 then act on it
            evCode = code;
            evIdx = -1;
        }
    }

    /** @return the beat the first keyframe of a line holds to: a little past the song and the last note. */
    float endBeat() {
        double end = Math.max(s.doc.lastBeat(), s.msToBeat(pb.durationMs()));
        return (float) Math.ceil(end + 4.0);
    }

    /** @return the line of the event group last clicked: K and 调线 act on it when no note is selected. */
    private int evLineCode() {
        return evCode > 0 && !Chan.tide(s.doc.byUid(evCode)) ? Chan.LINE_LOW : evCode;
    }

    /** @return true when K would remove a keyframe at the playhead (of the selection, else of the line). */
    boolean keyHere() {
        if (!s.sel.isEmpty()) return kf.atKey();
        int c = evLineCode();
        if (c > 0) return false;
        return LineKeys.keyed(c == Chan.LINE_UP ? s.doc.upperEv : s.doc.lowerEv, kf.beat());
    }

    /**
     * K: the selected notes' keyframe at the playhead (as before); with nothing selected, the keyframe of the line
     * the event area shows (Kelvin 2026-12-10, feedback 「上下线平移也可以加个关键帧」), a 浪花 being selected for its own.
     */
    void keyframe() {
        if (!s.sel.isEmpty()) {
            kf.toggle();
            return;
        }
        int c = evLineCode();
        if (c > 0) {
            Doc.DNote t = s.doc.byUid(c);
            if (t != null) {
                s.select(t, false);
                kf.toggle();
            }
            return;
        }
        int kind = Chan.kinds(s.doc, c)[0];                         // 高度, or the picked lane's own
        java.util.List<Doc.Ev> list = Chan.list(s.doc, c, kind);
        float b = kf.beat();
        if (pb.playing()) {
            pb.pause();
            b = snap(b);
            seekBeat(b);
        }
        s.mark();
        String name = lineName(c);
        if (LineKeys.keyed(list, b)) {
            LineKeys.unkey(list, b);
            im.toast("删掉了" + name + "第 " + Im.fmt(b) + " 拍的关键帧");
        } else {
            LineKeys.key(list, Chan.base(s.doc, c, kind), b, endBeat());
            im.toast(name + "在第 " + Im.fmt(b) + " 拍记了关键帧；走到别的拍按 L 拖线或在「事件」页改数值，就是下一个");
        }
        s.changed(false);
        evCode = c;
        evKind = kind;
        evIdx = -1;
        for (int i = 0; i < list.size() && evIdx < 0; i++) if (Math.abs(list.get(i).start - b) < 0.002f) evIdx = i;
        pickEv(evIdx);
        if (evIdx >= 0) openEv();
        else evOpen = false;
    }

    /**
     * 判定线抖动 (J, Kelvin 2026-12-13): jolts the judgement line at level {@code level}. With notes selected, at each
     * one's beat on the line it is on (a bound key: its 浪花's line), the whole line; otherwise at the playhead on the
     * lines shown, or on the lit lane's own stretch as K does. Playback goes on, so J can be tapped along with the
     * music (snapped to the 拍数 grid).
     */
    void shake(int level) {
        shakeLevel = level;
        Doc d = s.doc;
        ArrayList<Float> up = new ArrayList<>(), low = new ArrayList<>();
        boolean keys = !s.sel.isEmpty();
        float b = pb.playing() ? snap(beat) : kf.beat();
        if (keys) {
            for (Doc.DNote n : s.selected()) {
                Doc.DNote t = d.tideOf(n);
                ((t != null ? t : n).line == Line.UPPER ? up : low).add(n.judgement);
            }
        } else {
            for (int c : shown) {
                Doc.DNote t = c > 0 ? d.byUid(c) : null;
                Line l = c == Chan.LINE_UP ? Line.UPPER : c == Chan.LINE_LOW ? Line.LOWER : t != null ? t.line : null;
                if (l != null && !(l == Line.UPPER ? up : low).contains(b)) (l == Line.UPPER ? up : low).add(b);
            }
            if (up.isEmpty() && low.isEmpty()) low.add(b);
        }
        Doc.DLane lane = keys ? null : Chan.lane(d);
        s.mark();
        int nu = up.isEmpty() ? 0 : LineShake.apply(lane != null ? lane.upperEv : d.upperEv,
            lane != null ? lane.upper : d.upper, 1f, up, level);
        int nl = low.isEmpty() ? 0 : LineShake.apply(lane != null ? lane.lowerEv : d.lowerEv,
            lane != null ? lane.lower : d.lower, -1f, low, level);
        s.changed(false);
        if (evCode < 0) closeEv();                                  // the line's event indices moved
        String where = lane != null ? "轨道 " + laneName(lane.id) + " 的" : "";
        String what = (nu > 0 ? where + "天线 " + nu + " 下" : "") + (nu > 0 && nl > 0 ? "、" : "")
            + (nl > 0 ? where + "地线 " + nl + " 下" : "");
        im.toast("判定线抖动「" + LineShake.label(level) + "」：" + (keys ? "选中的键那几拍，" : "第 " + Im.fmt(b) + " 拍，")
            + what + "（Shift+J 换档）");
    }

    /** Sets a field channel's value at the playhead: its keyframe there when it has keyframes, else its base. */
    void setAtPlayhead(int kind, float v) {
        java.util.List<Doc.Ev> list = Chan.list(s.doc, 0, kind);
        if (list == null) return;
        float base = Chan.base(s.doc, 0, kind);
        if (kind == Chan.ALPHA) LineKeys.set(list, base, kf.beat(), v, endBeat());     // no base value to change
        else if (!LineKeys.setAt(list, base, kf.beat(), v, endBeat())) Chan.setBase(s.doc, kind, v);
    }

    /** Alt + ← / →: 镜头平移 one lane's width to the left or right (Kelvin 2026-12-10), at the playhead. */
    void panLane(int dir) {
        LaneLayout lay = pv.engine().layout();
        int i = lay.indexOf(1);
        float w = lay.count() > 0 ? lay.width(i >= 0 ? i : 0) : 0f;
        if (w <= 0f) {
            w = org.kelvinizer.elements.Lane.DEFAULT_WIDTH * Doc.lineAt(s.doc.laneScaleEv, s.doc.laneScale, beat);
        }
        float v = Doc.lineAt(s.doc.cameraFrameEv, s.doc.cameraFrame, kf.beat()) + dir * w;
        s.mark();
        boolean keyed = !s.doc.cameraFrameEv.isEmpty();
        setAtPlayhead(Chan.CAM, v);
        s.changed(false);
        im.toast("镜头平移 " + Chan.show(Chan.CAM, v) + "（一条轨道 " + Chan.show(Chan.CAM, w) + "）"
            + (keyed ? "，记在第 " + Im.fmt(kf.beat()) + " 拍" : "，整首"));
    }

    /** {@link #keySpot}, where the key being placed lands ({@link #snapSpot}). */
    private int spot(LaneLayout lay, float rx) {
        int q = keySpot(lay, rx);
        return q < 0 ? q : snapSpot(laneIds(lay), q, placeType());
    }

    // Where a key goes along a line: one rule for placing, dragging (preview and note area) and the ‹ › buttons
    // (Kelvin 2026-12-12: 「拖动是一套逻辑，点轨道箭头是另一套逻辑，直接放又是一套逻辑，吸附全部不一样」).

    /** A lane's width in reference units: the step of the x grid on a 浪花 at 轨道 1/1. */
    static final float CELL = 240f;

    /** @return the ids of the preview's lanes, left to right (its spots count along them). */
    static int[] laneIds(LaneLayout lay) {
        int[] ids = new int[lay.count()];
        for (int i = 0; i < ids.length; i++) ids[i] = lay.idAt(i);
        return ids;
    }

    /** @return the index of lane {@code id} in {@code cols}, −1 if absent. */
    static int indexIn(int[] cols, int id) {
        for (int i = 0; i < cols.length; i++) if (cols[i] == id) return i;
        return -1;
    }

    /** @return note {@code n}'s spot among the lanes {@code cols} (index × {@link #SPOTS} + its frac), −1 if none. */
    static int spotOf(int[] cols, Doc.DNote n) {
        int i = n.inLane() ? indexIn(cols, n.lane) : -1;
        return i < 0 ? -1 : i * SPOTS + Math.round((Doc.betweenable(n.type) ? n.frac : 0f) * SPOTS);
    }

    /**
     * @return spot {@code q} where a key of {@code type} lands among the lanes {@code cols}: on the 轨道 grid for the
     *         keys that may sit between lanes ({@link Doc#betweenable}), on whole lanes for the rest
     */
    int snapSpot(int[] cols, int q, NoteType type) {
        int last = Math.max(0, cols.length - 1) * SPOTS;
        if (!Doc.betweenable(type)) return onGrid(q, SPOTS, 0, last);
        return onGrid(q, laneStep(), Math.max(0, indexIn(cols, 1)) * SPOTS, last);
    }

    /** Puts note {@code n} at spot {@code q} among the lanes {@code cols} (whole lanes unless it may sit between). */
    static void putAt(int[] cols, Doc.DNote n, int q) {
        if (cols.length == 0) return;
        q = MathUtils.clamp(q, 0, (cols.length - 1) * SPOTS);
        boolean between = Doc.betweenable(n.type);
        int i = between ? q / SPOTS : Math.round(q / (float) SPOTS);
        n.lane = cols[i];
        n.frac = between ? Math.round((q - i * SPOTS) / (float) SPOTS * 1e4f) / 1e4f : 0f;
    }

    /**
     * @return the spots to move the notes that started at {@code starts}, so that the one pulled ({@code type}, from
     *         {@code from}, pulled {@code raw} spots) lands where a placed key would ({@link #snapSpot}); none leaves
     *         the lanes. A pulled note in no lane moves the rest by whole 轨道 steps.
     */
    int moveSpots(int[] cols, NoteType type, int from, int raw, Iterable<Integer> starts) {
        int d;
        if (from >= 0) d = snapSpot(cols, from + raw, type) - from;
        else d = Math.round(raw / (float) laneStep()) * laneStep();
        int last = Math.max(0, cols.length - 1) * SPOTS;
        for (int q : starts) {
            if (q < 0) continue;
            d = Math.max(d, -q);
            d = Math.min(d, last - q);
        }
        return d;
    }

    /**
     * @return x (reference units) where a key on a 浪花 lands, within {@code lo} … {@code hi}: on the 轨道 grid with
     *         a lane {@link #CELL} wide, lines through ±CELL / 2 like the lane centres
     */
    float snapSeaX(float x, float lo, float hi) {
        float st = CELL * laneStep() / SPOTS;
        return MathUtils.clamp(CELL * 0.5f + Math.round((x - CELL * 0.5f) / st) * st, lo, hi);
    }

    /** @return the move in x of a key on a 浪花 that started at {@code x0} and was pulled {@code raw}, as placed. */
    float seaMove(float x0, float raw, float lo, float hi) {
        return snapSeaX(x0 + raw, lo, hi) - x0;
    }

    /** 调线模式: a press on (or near) the 上线 or 下线 grabs it (with a lane picked, that lane's stretch of it). */
    private boolean pressLine() {
        float up = Math.abs(uy(grabY(Line.UPPER)) - im.my), low = Math.abs(uy(grabY(Line.LOWER)) - im.my);
        if (Math.min(up, low) > 14f) return false;
        boolean lane = Chan.lane(s.doc) != null;
        dLineKind = up <= low ? (lane ? Chan.LIFT_UP : Chan.UP) : lane ? Chan.LIFT_LOW : Chan.LOW;
        drag = D_LINE;
        return true;
    }

    /** @return world x range of the picked lane ({@link Chan#lane}) in the preview now, null for 母线 or off screen. */
    float[] laneSpan() {
        if (Chan.lane(s.doc) == null) return null;
        LaneLayout lay = pv.engine().layout();
        for (int i = 0; i < lay.count(); i++) {
            if (lay.active(i) && lay.idAt(i) == Chan.lane) return new float[]{lay.left(i), lay.right(i)};
        }
        return null;
    }

    /** @return world y of what 调线 drags on {@code line}: the picked lane's stretch, else the line at the middle. */
    float grabY(Line line) {
        GameEngine e = pv.engine();
        float[] sp = laneSpan();
        return sp != null ? e.lineYAt(line, (sp[0] + sp[1]) * 0.5f) : e.lineY(line);
    }

    /** 调线模式: the grabbed line or lane stretch follows the pointer (whole 0.5 % steps while 吸附轨道 is on). */
    private void lineTo(float ry) {
        float v = Field.refY(ry);
        if (Chan.lift(dLineKind)) {                                 // a lane's own height: over the shared line
            int m = dLineKind == Chan.LIFT_UP ? Chan.UP : Chan.LOW;
            v -= LineKeys.valueAt(Chan.list(s.doc, 0, m), Chan.base(s.doc, 0, m), kf.beat());
        }
        v = snapOn() ? Math.round(v / 6f) * 6f : Math.round(v);
        java.util.List<Doc.Ev> list = Chan.list(s.doc, 0, dLineKind);
        if (list == null || v == LineKeys.valueAt(list, Chan.base(s.doc, 0, dLineKind), kf.beat())) return;
        lazyMark();
        setAtPlayhead(dLineKind, v);
        s.changed(true);
    }

    /** 调线模式: a grip at both ends of each line (or of the picked lane's stretch), the one under the pointer lit. */
    private void lineHandles() {
        float[] sp = laneSpan();
        float x0 = sp != null ? Math.max(PX, ux(sp[0])) : PX, x1 = sp != null ? Math.min(PX + PW, ux(sp[1])) : PX + PW;
        float[] ys = {uy(grabY(Line.UPPER)), uy(grabY(Line.LOWER))};
        for (float y : ys) {
            boolean hot = Math.abs(im.my - y) < 14f && im.hover(PX, PY, PW, PH);
            if (hot && drag == D_NONE) im.cursor(Cursor.SystemCursor.VerticalResize);
            if (hot || drag == D_LINE) g.rect(x0, y - 3f, x1 - x0, 6f, Gfx.SYNC, hot ? 0.25f : 0.1f);
            g.circle(x0 + 16f, y, 6f, 2f, Gfx.SYNC);
            g.circle(x1 - 16f, y, 6f, 2f, Gfx.SYNC);
        }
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
            if (TAB) break;                                 // the phone has no 上线 / 下线 rows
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
        float edge = big ? TR : Gfx.W;
        g.rect(RAIL_W, TL_TOP, edge - RAIL_W, TL_BOTTOM - TL_TOP, Gfx.BAR2);
        g.line(RAIL_W, TL_TOP, edge, TL_TOP, 1f, Gfx.LINE);
        g.text("音频", RAIL_W + 12f, R_AUDIO + 15f, fs(13), Gfx.INK3);
        if (!TAB) {
            g.text("上线", RAIL_W + 12f, R_UP + R_UP_H * 0.5f, 13, Gfx.INK1);
            g.text("下线", RAIL_W + 12f, R_LOW + R_LOW_H * 0.5f, 13, Gfx.GND);
        }
        boolean kfRow = kf.active();                             // the selected notes' keyframes take the 场地 row
        // 写谱 layout: the 场地 row holds 垂判 (Kelvin 2026-12-10); the line events are in the event area
        boolean rows = rows();
        String fieldName = kfRow ? "关键帧" : rows ? "垂判" : "场地";
        g.text(fieldName, RAIL_W + 12f, R_FIELD + R_FIELD_H * 0.5f, fs(13),
            kfRow ? Gfx.SYNC : rows ? Chan.VJ_INK : Gfx.INK3);
        if (rows) {
            g.text("缩放", RAIL_W + 12f, R_SCALE + R_FIELD_H * 0.5f, fs(13), Chan.color(Chan.SCALE));
            g.text("镜头", RAIL_W + 12f, R_CAM + R_FIELD_H * 0.5f, fs(13), Chan.color(Chan.CAM));
        }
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
            if (TAB) break;                                 // the phone has no 上线 / 下线 rows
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
        else if (rows) vjRow();
        for (Doc.DLane l : d.lanes) {
            if (kfRow || rows) break;
            if (s.laneSel != Session.NO_LANE && l.id != s.laneSel) continue;
            for (Doc.Ev ev : l.widthEv) fieldBar(ev, "宽 " + laneName(l.id), l.id, R_FIELD);
            for (Doc.Ev ev : l.opacityEv) fieldBar(ev, "透 " + laneName(l.id), l.id, R_FIELD);
            if (l.insert != null) fieldBar(l.insert, "插入 " + laneName(l.id), l.id, R_FIELD);
            if (l.delete != null) fieldBar(l.delete, "删除 " + laneName(l.id), l.id, R_FIELD);
        }
        String[] ln = {"上线", "下线", "镜头", "缩放"};
        ArrayList<java.util.List<Doc.Ev>> lists = Checks.lineLists(d);
        for (int i = 0; i < lists.size() && !kfRow && !rows; i++) {
            for (Doc.Ev ev : lists.get(i)) fieldBar(ev, ln[i], LINE_BAR - i, R_FIELD);
        }
        if (rows) {                                       // 写谱: one row each (Kelvin 2026-12-10: 「不要叠在一起」)
            for (Doc.Ev ev : lists.get(3)) fieldBar(ev, "缩放", LINE_BAR - 3, R_SCALE);
            for (Doc.Ev ev : lists.get(2)) fieldBar(ev, "镜头", LINE_BAR - 2, R_CAM);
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

    private void fieldBar(Doc.Ev ev, String label, int id, float row) {
        float x0 = bx(ev.start), x1 = Math.max(bx(ev.end), x0 + 3f);
        if (x1 < TX || x0 > TR) return;
        g.rrect(x0, row + 4f, x1 - x0, R_FIELD_H - 8f, 3f, Gfx.FX, 0.45f);
        if (x1 - x0 > 36f) g.text(label, Math.max(x0, TX) + 5f, row + R_FIELD_H * 0.5f, 10, Gfx.INK1);
        bars.add(new float[]{x0, x1, id, row});
    }

    private void timelineInput() {
        if (im.modalOpen()) return;
        boolean in = im.hover(TX, TL_TOP, TW, TL_BOTTOM - TL_TOP);
        if (in && im.wheel != 0f) wheelTime();
        if (in && im.pinch != 1f) {                         // two fingers (Kelvin 2026-12-17 「音频那里也可以双指缩放」)
            double px = (beat - tlStart) / tlSpan;
            tlSpan = Math.max(2.0, Math.min(512.0, tlSpan / im.pinch));
            tlStart = beat - px * tlSpan;
        }
        boolean onEdge = drag == D_NONE && in && im.my < R_UP - 2f && pvEdge(im.mx) != D_NONE;
        if (onEdge || drag == D_PV_START || drag == D_PV_END) im.cursor(Cursor.SystemCursor.HorizontalResize);
        boolean onVj = rows() && !kf.active() && in && im.my >= R_FIELD && im.my < R_FIELD + R_FIELD_H + 1f;
        if (drag == D_VJ || onVj && drag == D_NONE && vjAt(im.mx) >= 0) {
            im.cursor(Cursor.SystemCursor.HorizontalResize);
        }
        if (onVj && im.rightPressed && drag == D_NONE) {                  // right-click deletes a 垂判 switch
            int j = vjAt(im.mx);
            if (j >= 0) {
                s.mark();
                s.doc.vjudge.remove(j);
                evIdx = -1;
                s.changed(false);
            }
        }
        if (in && im.pressed && drag == D_NONE && !im.popupOpen()) {
            float my = im.my;
            dMarked = false;
            if (my < R_AUDIO + 14f && hitTempo(im.mx)) {
                insp.show(Inspector.CHART);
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
                    insp.show(Inspector.NOTE);
                    drag = D_TL_PRESS;
                    dNote = hit;
                } else {
                    if (!adding()) s.sel.clear();
                    drag = D_BOX;
                }
            } else if (kf.active() && my < R_FIELD + R_FIELD_H + 1f && kf.pressRow(im.mx)) {
                drag = D_KF;
            } else if (rows() && !kf.active() && my < R_FIELD + R_FIELD_H + 1f) {
                vjPress();
            } else {
                drag = D_SEEK;
                for (float[] b : bars) {
                    if (im.mx >= b[0] - 2f && im.mx <= b[1] + 2f && my >= b[3] && my < b[3] + R_FIELD_H + 2f) {
                        int id = (int) b[2];
                        if (id > LINE_BAR) s.laneSel = id;
                        insp.show(Inspector.FIELD);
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
        } else if (drag == D_VJ) {
            float nb = snap((float) beatAtX(Math.max(TX, Math.min(TR, im.mx))));
            if (dVj != null && nb != dVj[0]) {
                lazyMark();
                dVj[0] = nb;
                s.changed(true);
            }
        }
    }

    // ================================================================== 垂判 row (写谱 layout, Kelvin 2026-12-10)

    /**
     * 写谱排版底部的「垂判」一行（原来的「场地」行）：粉色是垂判的时段，暗的是无垂判，每个切换点一个把手；细虚线是提前
     * 1 秒出箭头的地方。
     * The 写谱 layout's 垂判 row (where 场地 is): pink while 垂判 is on, dim while it is off, a handle per switch and
     * a dashed tick 1 s before it (where the arrows show).
     */
    private void vjRow() {
        List<float[]> vj = s.doc.vjudge;
        float top = R_FIELD + 4f, h = R_FIELD_H - 8f, mid = R_FIELD + R_FIELD_H * 0.5f;
        for (int j = -1; j < vj.size(); j++) {
            boolean on = j < 0 || vj.get(j)[1] > 0.5f;                  // 垂判 before the first switch
            float x0 = j >= 0 ? Math.max(TX, bx(vj.get(j)[0])) : TX;
            float x1 = j + 1 < vj.size() ? Math.min(TR, bx(vj.get(j + 1)[0])) : TR;
            if (x1 <= x0) continue;
            g.rect(x0, top, x1 - x0, h, on ? Chan.VJ_INK : Gfx.INK3, on ? 0.45f : 0.12f);
            if (x1 - x0 > 48f) g.text(on ? "垂判" : "无垂判", x0 + 9f, mid, 10, on ? Gfx.INK1 : Gfx.INK2);
        }
        for (int j = 0; j < vj.size(); j++) {
            float[] v = vj.get(j);
            boolean sel = evKind == Chan.VJ && evIdx == j;
            float x = bx(v[0]), wx = bx((float) s.msToBeat(s.beatToMs(v[0]) - 1000.0));
            if (wx > TX && wx < TR) g.dashed(wx, R_FIELD + 2f, wx, R_FIELD + R_FIELD_H - 2f, 1f, 3f, Chan.VJ_INK, 0.8f);
            if (x < TX - 6f || x > TR + 6f) continue;
            Color c = sel ? Gfx.SYNC : v[1] > 0.5f ? Chan.VJ_INK : Gfx.INK2;
            g.rrect(x - 3f, R_FIELD + 1f, 6f, R_FIELD_H - 2f, 2f, c);
            if (sel) g.stroke(x - 5f, R_FIELD, 10f, R_FIELD_H, 2f, 1.5f, Color.WHITE);
        }
    }

    /** @return the switch whose handle is under {@code mx} in the 垂判 row, or -1. */
    private int vjAt(float mx) {
        List<float[]> vj = s.doc.vjudge;
        int best = -1;
        float bd = 7f * TOUCH;
        for (int j = 0; j < vj.size(); j++) {
            float dd = Math.abs(mx - bx(vj.get(j)[0]));
            if (dd < bd) {
                bd = dd;
                best = j;
            }
        }
        return best;
    }

    /**
     * A press in the 垂判 row: picks a switch (a drag moves it), or seeks; a second press soon after adds a switch to
     * the other state from that beat.
     */
    private void vjPress() {
        int j = vjAt(im.mx);
        long now = com.badlogic.gdx.utils.TimeUtils.millis();
        boolean twice = now - vjClick < 400 && Math.abs(im.mx - vjClickX) < 6f;
        vjClick = now;
        vjClickX = im.mx;
        if (j >= 0) {
            evKind = Chan.VJ;
            evIdx = j;
            insp.show(Inspector.FIELD);
            dVj = s.doc.vjudge.get(j);
            drag = D_VJ;
        } else if (twice) {
            vjToggle(snap((float) beatAtX(im.mx)));
        } else {
            drag = D_SEEK;
        }
    }

    /** Adds a switch at beat {@code b} to the state that is not on there (垂判 is on before the first switch). */
    void vjToggle(float b) {
        boolean on = true;
        for (float[] v : s.doc.vjudge) {
            if (v[0] > b) break;
            on = v[1] > 0.5f;
        }
        vjAdd(b, !on);
    }

    /** Adds a switch to 垂判 ({@code on}) or 无垂判 from beat {@code b} and picks it. */
    void vjAdd(float b, boolean on) {
        s.mark();
        float[] v = {b, on ? 1f : 0f};
        s.doc.vjudge.add(v);
        s.doc.vjudge.sort((p, q) -> Float.compare(p[0], q[0]));
        evKind = Chan.VJ;
        evIdx = s.doc.vjudge.indexOf(v);
        insp.show(Inspector.FIELD);
        s.changed(false);
        im.toast("第 " + Im.fmt(b) + " 拍起" + (on ? "垂判" : "无垂判"));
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
        if (!s.sel.isEmpty()) insp.show(Inspector.NOTE);          // as a pick: its properties take the event area
    }

    // ================================================================== bars

    /** @return a top-bar font size: 3 bigger on a phone (Kelvin 2026-12-19 「部分位置字体小了」). */
    private static int fs(int n) {
        return TAB ? n + 3 : n;
    }

    private void topBar() {
        // the tablet's bar holds the same things in 1344 (no reload, no file name), its buttons 38 high
        // a phone's bar is 82 high (0.75 cm), its buttons 58; the desktop's values are 11 / 34 / 13 / 30
        float mid = BAR_H * 0.5f, bh = TAB ? 58f : 34f, by = mid - bh * 0.5f;
        float dh = TAB ? 54f : 30f, dy = mid - dh * 0.5f;
        float k = tight(), pbw = PHONE_BW - 25f * k;            // a narrower phone: every button 25 narrower at most
        g.rect(0f, 0f, Gfx.W, BAR_H, Gfx.BAR);
        g.line(0f, BAR_H, Gfx.W, BAR_H, 1f, Gfx.LINE);
        if (im.button("back", 14f, by, TAB ? pbw : 82f, bh, "← 曲库", Im.GHOST, TAB ? 18 : 14)) back();
        float sx = TAB ? 131f - 25f * k : 104f;
        g.line(sx, mid - 14f, sx, mid + 14f, 1f, Gfx.LINE);
        String title = s.doc.title.isEmpty() ? s.song.name() : s.doc.title;
        String shown = g.fit(title, fs(18), TAB ? 170f - 74f * k : 300f);
        float x = sx + 16f + g.text(shown, sx + 16f, mid, fs(18), Gfx.INK1) + 14f;
        Color dc = Gfx.DIFF[s.diff.ordinal()];
        String dl = Theme.difficultyName(s.diff);
        float bw = g.width(dl, 13) + 22f;
        g.rrect(x, mid - 11f, bw, 22f, 4f, dc, 0.14f);
        g.stroke(x, mid - 11f, bw, 22f, 4f, 1.6f, dc);
        g.text(dl, x + bw * 0.5f, mid, fs(13), Gfx.INK1, 1);
        if (TAB) {                                  // as the desktop's (Kelvin 2026-12-19 「谱面信息移动到…上沿」)
            boolean on = insp.tab == Inspector.CHART;
            if (im.button("chart-info", 404f - 99f * k, by, pbw, bh, "谱面信息", on ? Im.ON : Im.NORMAL, 17)) {
                insp.tab = on ? Inspector.EVENT : Inspector.CHART;
            }
        } else if (!big) {                                  // 写谱: the floating inspector's 谱面 page in place of the file
            boolean on = insp.shown && insp.tab == Inspector.CHART;
            if (im.button("chart-info", x + bw + 12f, 13f, 86f, 30f, "谱面信息", on ? Im.ON : Im.NORMAL, 12)) {
                setFull(false);
                panel(Inspector.CHART);
            }
        } else if (!TAB) {
            g.text(s.file.name(), x + bw + 12f, mid, fs(13), Gfx.INK3);
        }

        // a phone: 回到开头 and 播放 are both 1 cm wide (Kelvin 2026-12-19 「高度不小于0.5cm高，1cm长」)
        float rw = TAB ? pbw : bh;
        float rx = TAB ? 524f - 124f * k : 627f, px = rx + (TAB ? rw + 6f : 48f), pw = TAB ? rw : 46f;
        if (im.button("rew", rx, by, rw, bh, "", Im.NORMAL)) pb.seek(0);
        g.rewindIcon(rx + rw * 0.5f, mid, TAB ? 13f : 6f, Gfx.INK1);
        if (im.button("play", px, by, pw, bh, "", Im.PRIMARY)) pb.toggle();
        g.playIcon(px + pw * 0.5f, mid, TAB ? 15f : 8f, pb.playing(), Gfx.PRI_INK);
        float tx0 = TAB ? 762f - 174f * k : 741f, tx = tx0 + g.text(fmtTime(pb.pos()), tx0, mid, fs(18), Gfx.INK1);
        if (!TAB) g.text("/ " + fmtTime(pb.durationMs()), tx + 12f, mid, fs(14), Gfx.INK3);
        float bx = TAB ? 880f - 174f * k : 967f;
        g.line(bx, mid - 14f, bx, mid + 14f, 1f, Gfx.LINE);
        g.text("拍", bx + (TAB ? 12f : 14f), mid, fs(12), Gfx.INK3);
        g.text(String.format(Locale.ROOT, "%.2f", beat), bx + (TAB ? 38f : 40f), mid, fs(16), Gfx.INK1);
        g.text("BPM", bx + (TAB ? 116f : 118f), mid, fs(12), Gfx.INK3);
        g.text(Im.fmt(s.doc.bpmAt(beat)), bx + 158f, mid, fs(16), Gfx.BPM);

        if (!TAB) {                                             // 关键帧 (K): record one at the playhead, or remove it
            boolean there = keyHere();
            if (im.button("kf", 1180f, 13f, 96f, 30f, there ? "◆− 关键帧 K" : "◇+ 关键帧 K",
                there ? Im.ON : Im.NORMAL, 12)) keyframe();
        }
        if (!TAB && im.button("reload", 1284f, 13f, 72f, 30f, "重新载入", Im.NORMAL, 12)) reloadButton();
        float sn = TAB ? 1090f - 174f * k : 1368f; // 吸附 … 未保存 keep the desktop's spacing
        g.text("拍数", sn, mid, TAB ? 18 : 12, TAB ? Gfx.INK2 : Gfx.INK3);
        snapIdx = im.dropdown("snap", sn + 30f + (TAB ? 14f : 8f), dy, TAB ? pbw : 58f, dh, SNAP_LABELS[snapIdx],
            SNAP_LABELS, snapIdx);
        if (!TAB) {                                     // 轨道 snap (A), off the rail since 2026-12-11 (Kelvin)
            g.text("轨道", 1474f, mid, fs(12), Gfx.INK3);
            laneSnapIdx = im.dropdown("lane-snap", 1512f, dy, 58f, dh, SNAP_LABELS[laneSnapIdx], SNAP_LABELS,
                laneSnapIdx);
        }
        float sp0 = TAB ? 1254f - 199f * k : 1586f;
        g.text("速度", sp0, mid, TAB ? 18 : 12, TAB ? Gfx.INK2 : Gfx.INK3);
        int sp = im.dropdown("speed", sp0 + 30f + (TAB ? 14f : 8f), dy, TAB ? pbw : 64f, dh,
            SPEED_LABELS[speedIdx], SPEED_LABELS, speedIdx);
        if (sp != speedIdx) {
            speedIdx = sp;
            pb.setSpeed(SPEEDS[sp]);
        }
        float wx = TAB ? 1410f - 224f * k : 1700f;
        g.line(wx, mid - 14f, wx, mid + 14f, 1f, Gfx.LINE);
        String w = checks.problems > 0 ? "⚠ " + checks.problems : "✓";
        Color wc = checks.problems > 0 ? Gfx.SYNC : Gfx.OK;
        float wy = TAB ? by : 14f, ww = TAB ? 52f : g.width(w, 13) + 12f, wh = TAB ? bh : 28f;
        if (im.click("warn", wx + 9f, wy, ww, wh)) insp.show(Inspector.CHART);
        if (im.hover(wx + 9f, wy, ww, wh)) im.cursor(Cursor.SystemCursor.Hand);
        g.text(w, wx + 15f, mid, fs(13), wc);
        Color sc = s.dirty ? Gfx.SYNC : Gfx.OK;
        if (TAB) {
            // in from the corner (Kelvin 2026-12-19 「保存往内挪」); the button itself says whether it is saved
            if (im.button("save", wx + 62f, by, 116f - 32f * k, bh, s.dirty ? "保存 •" : "已保存",
                s.dirty ? Im.ON : Im.NORMAL, 18)) save(null);
            return;
        }
        g.disc(wx + 58f, mid, 4f, sc);
        g.text(s.dirty ? "未保存" : "已保存", wx + 67f, mid, fs(12), sc);
        if (im.button("save", 1808f, 11f, 96f, 34f, "", Im.NORMAL)) save(null);
        g.text("保存", 1818f, 28f, 14, Gfx.INK1);
        g.text("Ctrl+S", 1894f, 28f, 11, Gfx.INK3, 2);
    }

    private void rail() {
        if (TAB) {
            railWide();
            return;
        }
        if (FINGER) {
            railTablet();
            return;
        }
        g.rect(0f, 56f, 64f, Gfx.H - 56f, Gfx.BAR);
        g.line(64f, 56f, 64f, Gfx.H, 1f, Gfx.LINE);
        for (int t = 0; t < TOOL_NAMES.length; t++) {
            if (t == T_VEIL) continue;                          // 漩涡 removed 2026-12-12
            float y = TOOL_Y[t];
            boolean on = tool == t;
            boolean hv = im.hover(6f, y, 52f, TOOL_H);
            if (on) g.box(6f, y, 52f, TOOL_H, 8f, Gfx.SEL, Gfx.GND);
            else if (hv) g.rrect(6f, y, 52f, TOOL_H, 8f, Gfx.BTN);
            icon(t, 32f, y + 16f);
            String n = TOOL_NAMES[t];
            g.text(n, 32f, y + 35f, n.length() > 4 ? 8 : n.length() > 3 ? 10 : 11,
                on ? Gfx.INK1 : Gfx.INK2, 1);
            g.text(TOOL_KEYS[t], 52f, y + 8f, 9, Gfx.INK3, 1);
            if (hv) im.cursor(Cursor.SystemCursor.Hand);
            if (im.click(new Im.Pair("tool", t), 6f, y, 52f, TOOL_H)) setTool(t);
        }
        g.line(14f, 116f, 50f, 116f, 1f, Gfx.LINE);
        g.line(14f, 561f, 50f, 561f, 1f, Gfx.LINE);
        g.line(14f, 669f, 50f, 669f, 1f, Gfx.LINE);
        fieldButton(676f);
        if (railToggle(1, 728f, "调线", "L", lineMode)) lineMode = !lineMode;
        if (railToggle(2, 780f, "大预览", "P", full)) setFull(!full);
        railActions(840f);
    }

    /**
     * 平板的左侧栏：每格 76 × 57（原来 52 × 46），18 格正好排满，不用滑（Kelvin 2026-12-21）。
     * The tablet's rail: 76 × 57 slots (they were 52 × 46), all 18 in the canvas's height, so nothing slides.
     */
    private void railTablet() {
        float pitch = 62f, y = BAR_H + 6f;
        g.rect(0f, BAR_H, RAIL_W, Gfx.H - BAR_H, Gfx.BAR);
        g.line(RAIL_W, BAR_H, RAIL_W, Gfx.H, 1f, Gfx.LINE);
        for (int t : PH_ORDER) {
            String n = TOOL_NAMES[t].equals("Drag") ? "涟漪" : TOOL_NAMES[t];
            if (tabletSlot(new Im.Pair("tool", t), y, n, tool == t, t)) setTool(t);
            y += pitch;
        }
        if (tabletSlot("rail-field", y, "场地", insp.visible() && insp.tab == Inspector.FIELD, -1)) {
            openField();
        }
        y += pitch;
        if (tabletSlot("rail-lines", y, "调线", lineMode, -1)) lineMode = !lineMode;
        y += pitch;
        if (tabletSlot("rail-full", y, "大预览", full, -1)) setFull(!full);
        y += pitch;
        boolean up = s.placeLine == Line.UPPER;             // the tablet has no Tab key
        if (tabletSlot("rail-line", y, up ? "放上线" : "放下线", false, -1)) s.placeLine = up ? Line.LOWER : Line.UPPER;
        y += pitch;
        if (tabletSlot("rail-hist", y, "回溯", false, -1)) openHistory();
        y += pitch;
        if (tabletSlot("rail-import", y, "导入", false, -1)) importChart();
        y += pitch;
        if (tabletSlot("rail-share", y, "分享", false, -1)) {
            if (s.dirty) save(this::shareSong);
            else shareSong();
        }
        g.text(CharterApp.VERSION, RAIL_W * 0.5f, Gfx.H - 11f, 11, Gfx.INK3, 1);
    }

    /** One slot of {@link #railTablet}: tool {@code t}'s icon over its name, or (t < 0) the name alone. */
    private boolean tabletSlot(Object id, float y, String name, boolean on, int t) {
        float x = 6f, w = RAIL_W - 12f, h = 57f, cx = RAIL_W * 0.5f;
        if (on) g.box(x, y, w, h, 8f, Gfx.SEL, Gfx.GND);
        else g.box(x, y, w, h, 8f, Gfx.BTN, Gfx.BTN_LINE);
        if (t >= 0) icon(t, cx, y + 19f);
        g.text(name, cx, y + (t >= 0 ? 42f : h * 0.5f), t < 0 ? 16 : name.length() > 3 ? 14 : 15,
            on ? Gfx.INK1 : Gfx.INK2, 1);
        return im.click(id, x, y, w, h);
    }

    /**
     * 手机上的左侧栏：样子照旧（图标 + 名字），每格 152 × 58，手指上下滑；工具下面是场地、调线、放上线 / 放下线、回溯、导入、分享。
     * The phone's rail: the same icons and names on 152 × 58 slots a finger slides; under the tools 场地, 调线, the
     * line new notes go on, 回溯, 导入 and 分享.
     */
    private void railWide() {
        float pitch = 62f, top = BAR_H + 6f;
        g.rect(0f, BAR_H, RAIL_W, Gfx.H - BAR_H, Gfx.BAR);
        g.line(RAIL_W, BAR_H, RAIL_W, Gfx.H, 1f, Gfx.LINE);
        phoneSlide(0, 0f, BAR_H + 1f, RAIL_W, Gfx.H - BAR_H + 1f, true, (PH_ORDER.length + 6) * pitch + 34f);
        im.pushClip(0f, BAR_H + 1f, RAIL_W, Gfx.H - BAR_H + 1f);
        float y = top - phScroll[0];
        for (int t : PH_ORDER) {
            String n = TOOL_NAMES[t].equals("Drag") ? "涟漪" : TOOL_NAMES[t];
            if (wideSlot(new Im.Pair("tool", t), y, n, tool == t, t)) setTool(t);
            y += pitch;
        }
        if (wideSlot("rail-field", y, "场地", insp.visible() && insp.tab == Inspector.FIELD, -1)) {
            insp.show(Inspector.FIELD);
        }
        y += pitch;
        if (wideSlot("rail-lines", y, "判定线", lineMode, -1)) lineMode = !lineMode;
        y += pitch;
        boolean up = s.placeLine == Line.UPPER;
        if (wideSlot("rail-line", y, up ? "放上线" : "放下线", false, -1)) s.placeLine = up ? Line.LOWER : Line.UPPER;
        y += pitch;
        if (wideSlot("rail-hist", y, "回溯", false, -1)) openHistory();
        y += pitch;
        if (wideSlot("rail-import", y, "导入", false, -1)) importChart();
        y += pitch;
        if (wideSlot("rail-share", y, "分享", false, -1)) {
            if (s.dirty) save(this::shareSong);
            else shareSong();
        }
        g.text(CharterApp.VERSION, RAIL_W * 0.5f, y + pitch + 10f, 11, Gfx.INK3, 1);
        im.popClip();
    }

    /** One slot of {@link #railWide}: tool {@code t}'s icon left of its name, or (t < 0) the name alone. */
    private boolean wideSlot(Object id, float y, String name, boolean on, int t) {
        float x = 6f, w = RAIL_W - 12f, h = 58f;
        if (on) g.box(x, y, w, h, 8f, Gfx.SEL, Gfx.GND);
        else g.box(x, y, w, h, 8f, Gfx.BTN, Gfx.BTN_LINE);
        if (t >= 0) icon(t, 36f, y + h * 0.5f);
        float tx = t >= 0 ? 64f + (w - 62f) * 0.5f : RAIL_W * 0.5f;
        g.text(name, tx, y + h * 0.5f, name.length() > 3 ? 15 : 17, on ? Gfx.INK1 : Gfx.INK2, 1);
        return im.click(id, x, y, w, h);
    }

    /** The rail's 回溯, 导入 and 分享 (Kelvin 2026-12-17), and the Charter's version at its foot. */
    private void railActions(float y) {
        float h = 46f, gap = h + 6f;
        if (railButton("rail-hist", y, h, "回溯")) openHistory();
        if (railButton("rail-import", y + gap, h, "导入")) importChart();
        if (railButton("rail-share", y + 2f * gap, h, "分享")) {
            if (s.dirty) save(this::shareSong);
            else shareSong();
        }
        g.text(CharterApp.VERSION, 32f, Gfx.H - 14f, 10, Gfx.INK3, 1);
    }

    /** A button on the rail with no state. @return true when clicked */
    private boolean railButton(String id, float y, float h, String name) {
        boolean hv = im.hover(6f, y, 52f, h);
        if (hv) {
            g.rrect(6f, y, 52f, h, 8f, Gfx.BTN);
            im.cursor(Cursor.SystemCursor.Hand);
        }
        g.stroke(6f, y, 52f, h, 8f, 1f, Gfx.LINE, 1f);
        g.text(name, 32f, y + h * 0.5f, 12, Gfx.INK2, 1);
        return im.click(id, 6f, y, 52f, h);
    }

    /**
     * 分享 (Kelvin 2026-12-17: 「分享至QQ/微信，移动端电脑端都做」): the whole song folder as a zip (导入谱面 reads it),
     * handed to the platform: the share sheet on Android, the clipboard (paste into QQ / 微信) on the desktop.
     */
    private void shareSong() {
        im.toast("正在打包「" + s.song.name() + "」…");
        Library.Song song = s.song;
        Thread t = new Thread(() -> {
            File zip = null;
            String err = null;
            try {
                zip = s.lib.packSong(song);
            } catch (Exception e) {
                err = e.getMessage();
            }
            File done = zip;
            String why = err;
            Gdx.app.postRunnable(() -> {
                if (done == null) {
                    im.toast("打包失败：" + why);
                    return;
                }
                String msg = app.platform.share(done);
                if (msg != null) im.toast(msg);
            });
        }, "charter-share");
        t.setDaemon(true);
        t.start();
    }

    // ================================================================== 回溯 / 导入 (Kelvin 2026-12-17)

    /** The 回溯 page's copies, newest first, or null when the page is closed. */
    private List<FileHandle> hist;
    private int histTop;

    /** Opens the 回溯 page: this chart's backups and the autosave of unsaved work, newest first. */
    private void openHistory() {
        hist = new ArrayList<>(s.lib.backups(s.song, s.file.nameWithoutExtension()));
        FileHandle a = s.lib.autosaved(s.song, s.diff);
        if (a != null) hist.add(a);
        hist.sort((x, y) -> Long.compare(copyTime(y), copyTime(x)));
        histTop = 0;
        pb.pause();
    }

    /** @return when a copy was made: the stamp in a backup's name, else the file's time */
    private static long copyTime(FileHandle f) {
        String n = f.nameWithoutExtension();
        if (n.length() > 16) {
            try {
                return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).parse(n.substring(n.length() - 15))
                    .getTime();
            } catch (ParseException ignored) {
                // an autosave, or a name of another shape
            }
        }
        return f.lastModified();
    }

    /** The 回溯 page: each copy with its time and a button that puts it in place of the chart (one undo step). */
    private void historyPage() {
        // a phone's is bigger: rows and buttons over 0.5 cm (Kelvin 2026-12-19 「移动端的回溯界面太小了」)
        float k = Gfx.PHONE ? 1.6f : 1f;
        float w = Math.min(900f * k, Gfx.W - 160f), x = (Gfx.W - w) * 0.5f, top = 150f * k, rowH = 54f * k;
        g.text("回溯 · " + s.song.name() + " · " + Gfx.diffName(s.diff), x, 44f * k, (int) (20 * k), Gfx.INK1);
        g.wrap("每次保存前自动留一份旧谱面（同一张谱 5 分钟最多一份），「没保存的修改」是自动保存的那份。"
            + "点「回到这里」换成那一份：撤销能回来，保存后才写进文件。", x, 74f * k, w, (int) (13 * k), Gfx.INK2);
        if (im.button("hist-close", x + w - 110f * k, 20f * k, 110f * k, 40f * k, "关闭", Im.NORMAL, (int) (14 * k))
            || im.key(Input.Keys.ESCAPE) || im.key(Input.Keys.BACK)) {
            hist = null;
            return;
        }
        int rows = Math.max(1, (int) ((Gfx.H - top - 70f * k) / rowH));
        if (im.wheel != 0f) histTop += im.wheel > 0f ? 3 : -3;
        histTop = MathUtils.clamp(histTop, 0, Math.max(0, hist.size() - rows));
        if (hist.isEmpty()) g.text("这张谱还没有备份。", x, top + 20f * k, (int) (14 * k), Gfx.INK3);
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd  HH:mm:ss", Locale.ROOT);
        for (int i = histTop; i < Math.min(hist.size(), histTop + rows); i++) {
            FileHandle f = hist.get(i);
            float y = top + (i - histTop) * rowH, mid = y + (rowH - 8f) * 0.5f;
            g.box(x, y, w, rowH - 8f, 6f, Gfx.BAR, Gfx.LINE);
            boolean auto = f.parent().name().equals("autosave");
            g.text(fmt.format(new Date(copyTime(f))), x + 16f, mid, (int) (15 * k), Gfx.INK1);
            g.text((auto ? "没保存的修改" : "保存前的版本") + " · " + Math.max(1L, f.length() / 1024L) + " KB",
                x + 260f * k, mid, (int) (13 * k), auto ? Gfx.GND : Gfx.INK3);
            if (im.button(new Im.Pair("hist", i), x + w - 140f * k, y + 6f, 128f * k, rowH - 20f, "回到这里", Im.NORMAL,
                (int) (13 * k))) {
                restoreFrom(f, fmt.format(new Date(copyTime(f))));
            }
        }
        float by = Gfx.H - 60f * k, bw = 120f * k, bh = 40f * k;
        if (histTop > 0 && im.button("hist-up", x, by, bw, bh, "上一页", Im.NORMAL, (int) (14 * k))) histTop -= rows;
        if (histTop + rows < hist.size()
            && im.button("hist-down", x + bw + 12f, by, bw, bh, "下一页", Im.NORMAL, (int) (14 * k))) {
            histTop += rows;
        }
        if (!hist.isEmpty()) {
            g.text("共 " + hist.size() + " 份", x + w, by + bh * 0.5f, (int) (13 * k), Gfx.INK3, 2);
        }
    }

    /** Asks, then puts copy {@code f} (made at {@code when}) in place of the chart. */
    private void restoreFrom(FileHandle f, String when) {
        im.open(new Im.Modal("回到这一份？", "换成 " + when + " 的谱面。现在的谱面撤销一步就回来，保存后才写进文件。",
            new String[]{"回到这里", "取消"}, (b, t) -> {
                if (b != 0) return;
                try {
                    s.replaceWith(f);
                    hist = null;
                    im.toast("已回到 " + when + " 的谱面（撤销能回来）");
                } catch (Exception e) {
                    im.toast("读不出这一份：" + e.getMessage());
                }
            }));
    }

    /**
     * 导入谱面 in the editor (Kelvin 2026-12-17, both ways): a chart file in place of this difficulty (one undo step),
     * or a zip / song folder as new songs, which the library imports.
     */
    private void importChart() {
        im.open(new Im.Modal("导入谱面", "「导进当前难度」选一个谱面 .json，换掉现在的「" + Gfx.diffName(s.diff)
            + "」（撤销能回来，保存后才写进文件）；「导成新歌」选 zip 或歌曲文件夹，回到曲库加成新歌。",
            new String[]{"导进当前难度", "导成新歌", "取消"}, (b, t) -> {
                if (b == 0) {
                    app.platform.pickFile("导进当前难度", new String[]{"json"}, f -> {
                        try {
                            s.replaceWith(Gdx.files.absolute(f.getAbsolutePath()));
                            im.toast("已导进 " + Gfx.diffName(s.diff) + "（撤销能回来）");
                        } catch (Exception e) {
                            im.toast("读不出这个谱面：" + e.getMessage());
                        }
                    });
                } else if (b == 1) {
                    confirmLeave(() -> {
                        LibraryScreen l = new LibraryScreen(app, s.song);
                        app.show(l);
                        l.importPack();
                    });
                }
            }));
    }

    /** The rail's 场地 (Kelvin 2026-12-11, where 吸附轨道 was): opens the 场地 page, or closes it in the 写谱 layout. */
    private void fieldButton(float y) {
        boolean on = insp.visible() && insp.tab == Inspector.FIELD, hv = im.hover(6f, y, 52f, 46f);
        if (on) g.box(6f, y, 52f, 46f, 8f, Gfx.SEL, Gfx.GND);
        else if (hv) g.rrect(6f, y, 52f, 46f, 8f, Gfx.BTN);
        Color c = on ? Gfx.GND : Gfx.INK2;                  // a little field: three lanes over a judgement line
        for (int i = -1; i <= 1; i++) g.line(32f + i * 8f, y + 6f, 32f + i * 8f, y + 22f, 1.5f, c);
        g.line(20f, y + 18f, 44f, y + 18f, 2f, c);
        g.text("场地", 32f, y + 34f, 11, on ? Gfx.INK1 : Gfx.INK2, 1);
        if (hv) im.cursor(Cursor.SystemCursor.Hand);
        if (im.click("rail-field", 6f, y, 52f, 46f)) openField();
    }

    private void openField() {
        if (full) setFull(false);
        if (big || !insp.visible()) insp.show(Inspector.FIELD);
        else panel(Inspector.FIELD);
    }

    /** Opens the floating inspector on tab {@code t}, or closes it when it is already there. */
    private void panel(int t) {
        if (insp.shown && insp.tab == t) insp.close();
        else insp.show(t);
    }

    /** A switch on the rail under the tools: its name, key and state. @return true when clicked */
    private boolean railToggle(int i, float y, String name, String key, boolean on) {
        boolean hv = im.hover(6f, y, 52f, 46f);
        if (on) g.box(6f, y, 52f, 46f, 8f, Gfx.SEL, Gfx.GND);
        else if (hv) g.rrect(6f, y, 52f, 46f, 8f, Gfx.BTN);
        g.text(on ? "✓" : "×", 32f, y + 15f, 13, on ? Gfx.OK : Gfx.INK3, 1);
        g.text(name, 32f, y + 34f, name.length() > 3 ? 9 : 11, on ? Gfx.INK1 : Gfx.INK2, 1);
        g.text(key, 52f, y + 8f, 9, Gfx.INK3, 1);
        if (hv) im.cursor(Cursor.SystemCursor.Hand);
        return im.click(new Im.Pair("rail-t", i), 6f, y, 52f, 46f);
    }

    // ================================================================== the phone's screen

    /** The phone's left rail from the top: slide it for the rest. */
    private static final int[] PH_ORDER = {T_SELECT, T_TAP, T_HOLD, T_DRAG, T_MINE, T_LMINE, T_TIDE, T_TSTREAM, T_TMINE,
        T_TSMINE, T_CURTAIN};
    private static final Object PH_RAIL_DRAG = new Object();
    /** The phone's sliding strips (0 left rail, 1 right rail, 2 under the preview): how far each is slid. */
    private final float[] phScroll = new float[3], phFrom = new float[3];
    /** The strip a finger is on (-1 = none), where it went down, and whether it has slid (then it presses nothing). */
    private int phStrip = -1;
    private float phDown;
    private boolean phSliding;
    /** The 浪花 list over the phone's pane. */
    private boolean phLines;
    /** The audio strip being dragged: where the finger went down, the beat then, and whether it has moved. */
    private float phGrabX, phGrabBeat;
    private boolean phMoved, phResume;

    /** One frame of the phone's screen (see {@link #PHONE}). */
    private void phoneFrame() {
        if (full) {                                         // 预览: the preview alone between the bars and rails
            preview();
            phoneRails();
            phoneBottom();
            phoneTop();
            if (im.released || !im.down) endDrag();
            return;
        }
        insp.tidy();
        float ib = Inspector.bottom(), px = PX + PW + 4f, lw = Math.min(360f, Gfx.W - px - 4f);
        boolean panelWas = insp.shown;
        if (panelWas) im.block(Inspector.X, 56f, Gfx.W - Inspector.X, ib - 56f);
        if (phLines) im.block(px, PH_TOP, lw, ib - PH_TOP);
        preview();
        phoneUnder();
        phoneParts();
        phoneRails();
        phoneBottom();
        im.unblock();
        if (!panelWas) im.block(Inspector.X, 56f, Gfx.W - Inspector.X, ib - 56f);     // opened by this very tap
        insp.draw();
        im.unblock();
        phoneTop();
        if (phLines) {                                      // the 浪花 list, over the pane until a row is picked
            int was = shown.hashCode();
            lines.draw(px, PH_TOP + 2f, lw, ib - PH_TOP - 2f);
            if (shown.hashCode() != was && !multi) phLines = false;
            if (im.pressed && !im.inside(px, PH_TOP, lw, ib - PH_TOP) && !im.inside(PX, PY + PH, PW, ib - PY - PH)) {
                phLines = false;
            }
        }
        if (im.released || !im.down) endDrag();
    }

    /** Shows the phone's 音符 (0) or 事件 (1) pane, or 预览 (2). */
    private void phonePane(int p) {
        phLines = false;
        if (p == 2) {
            setFull(true);
            return;
        }
        if (full) setFull(false);
        phPane = p;
        layout(false);
    }

    /** What Esc does on the desktop: ends binding, closes the open page, drops the selection, back to 选择. */
    private void phoneCancel() {
        if (bindUid != 0) bindUid = 0;
        else if (evShown()) closeEv();
        else if (keyPage != 0) keyPage = 0;
        else if (!s.sel.isEmpty()) s.sel.clear();
        else if (insp.shown) insp.close();
        else if (lineMode) lineMode = false;
        else tool = T_SELECT;
    }

    private void phoneTop() {
        g.rect(0f, 0f, Gfx.W, PH_TOP, Gfx.BAR);
        g.line(0f, PH_TOP, Gfx.W, PH_TOP, 1f, Gfx.LINE);
        float h = 36f, y = 4f;
        if (im.button("back", 4f, y, 62f, h, "‹ 曲库", Im.GHOST, 14)) back();
        float ix = Gfx.W - 4f - 58f - 52f - 52f - 68f, sw = 62f;   // 谱面信息, left of 撤销
        float px = ix - 50f;                                // play / pause, left of 谱面信息
        float sx = Math.min(Gfx.W * 0.5f - 96f, px - 3f * sw - 14f);
        String title = s.doc.title.isEmpty() ? s.song.name() : s.doc.title;
        Color dc = Gfx.DIFF[s.diff.ordinal()];
        String dl = Gfx.diffName(s.diff);
        float dw = g.width(dl, 12) + 6f;
        float tx = 72f + g.text(g.fit(title, 14, sx - 72f - dw - 16f), 72f, PH_TOP * 0.5f, 14, Gfx.INK1) + 8f;
        g.text(dl, tx, PH_TOP * 0.5f, 12, dc);
        int pane = full ? 2 : phPane;
        String[] names = {"音符", "事件", "预览"};
        g.rrect(sx - 2f, y - 2f, 3f * sw + 8f, h + 4f, 8f, Gfx.FIELD);
        for (int i = 0; i < 3; i++) {
            if (im.button(new Im.Pair("ph-pane", i), sx + i * (sw + 2f), y, sw, h, names[i],
                i == pane ? Im.PRIMARY : Im.GHOST, 14) && i != pane) phonePane(i);
        }
        // play sits up here on the phone (白洛洛 2026-12-18: 「能不能把暂停键放到上面」, Kelvin 12-19: 「是」)
        if (im.button("play", px, y, 46f, h, "", Im.PRIMARY)) pb.toggle();
        g.playIcon(px + 23f, y + h * 0.5f, 8f, pb.playing(), Gfx.PRI_INK);
        float x = Gfx.W - 4f - 58f;
        if (im.button("save", x, y, 58f, h, s.dirty ? "保存 •" : "已保存", s.dirty ? Im.ON : Im.NORMAL, 13)) save(null);
        x -= 52f;
        if (im.button("t-redo", x, y, 48f, h, "重做", Im.NORMAL, 13)) redo();
        x -= 52f;
        if (im.button("t-undo", x, y, 48f, h, "撤销", Im.NORMAL, 13)) undo();
        if (im.button("mi-chart", ix, y, 64f, h, "谱面信息", insp.shown && insp.tab == Inspector.CHART ? Im.ON
            : Im.NORMAL, 12)) phonePanel(Inspector.CHART);
        if (checks.problems > 0) g.text("⚠ " + checks.problems, sx - 8f, PH_TOP * 0.5f, 12, Gfx.SYNC, 2);
    }

    /**
     * One of the phone's sliding strips: a finger dragged along it slides it (and presses none of its buttons).
     *
     * @param k which strip ({@link #phScroll}); {@code len} is the length of everything on it
     */
    private void phoneSlide(int k, float x, float y, float w, float h, boolean vertical, float len) {
        float at = vertical ? im.my : im.mx;
        if (im.pressed && im.inside(x, y, w, h) && im.active == null) {
            phStrip = k;
            phDown = at;
            phFrom[k] = phScroll[k];
            phSliding = false;
        }
        if (!im.down) phStrip = -1;
        if (phStrip == k) {
            if (Math.abs(at - phDown) > 8f) phSliding = true;
            if (phSliding) {
                phScroll[k] = phFrom[k] - (at - phDown);
                im.active = PH_RAIL_DRAG;
            }
        }
        if (im.hover(x, y, w, h) && im.wheel != 0f) phScroll[k] += im.wheel * 52f;
        phScroll[k] = Math.max(0f, Math.min(phScroll[k], len - (vertical ? h : w)));
    }

    /** A button of the phone's right rail, 58 × 49 in slot {@code i} from the top. @return true when tapped */
    private boolean phoneSlot(Object id, float x, int i, String label, int style) {
        return phoneSlot(id, x, i, label, style, null);
    }

    /** One slot of the right rail; {@code tint} is its group's colour stripe (edit, timing, mirror, file). */
    private boolean phoneSlot(Object id, float x, int i, String label, int style, Color tint) {
        float y = PH_TOP + 4f + i * 52f - phScroll[1];
        boolean hit = im.button(id, x + 4f, y, PH_RAIL - 8f, 49f, label, style, label.length() > 3 ? 12 : 14);
        if (tint != null) g.rect(x + 6f, y + 7f, 5f, 35f, tint);
        return hit;
    }

    /**
     * 手机侧栏按钮左边的色条（白洛洛 2026-12-18：「至少搞个颜色区分吧」「右边那一栏也是加一点符号或者颜色」）：左栏按工具，
     * 和预览里那种键的颜色一致；右栏按分组（编辑、节奏、镜像、文件）。
     * The colour stripe on the phone's rail buttons: by tool on the left (the note's own colour in the preview),
     * by group on the right.
     */
    private static final Color[] PH_TINT = {Gfx.INK1, Gfx.c(0x4FD8FF), Gfx.c(0x3D7BFF), Gfx.MINE, Gfx.c(0xFF8A94),
        Gfx.TIDE, Gfx.WAVE, Gfx.c(0xFF8A5C), Gfx.BPM, Gfx.FX, Gfx.FX, Gfx.c(0xC9A7FF)};
    private static final Color PH_EDIT = Gfx.c(0x4FD8FF), PH_TIME = Gfx.SYNC, PH_FLIP = Gfx.FX, PH_FILE = Gfx.OK;

    /** The phone's rails, both sliding: every tool and 场地 left; the edit and file buttons right. */
    private void phoneRails() {
        float mid = Gfx.H - PH_TOP - PH_BOT;
        g.rect(0f, PH_TOP, PH_RAIL, mid, Gfx.BAR);
        g.line(PH_RAIL, PH_TOP, PH_RAIL, Gfx.H - PH_BOT, 1f, Gfx.LINE);
        // every tool on one strip a finger slides up and down (Kelvin 2026-12-18: 「侧边栏做成那种可以滑动的」)
        float pitch = 52f, top = PH_TOP + 4f;
        phoneSlide(0, 0f, PH_TOP, PH_RAIL, mid, true, (PH_ORDER.length + 3) * pitch + 5f);
        im.pushClip(0f, PH_TOP + 1f, PH_RAIL, mid - 1f);
        for (int i = 0; i < PH_ORDER.length; i++) {
            int t = PH_ORDER[i];
            float y = top + i * pitch - phScroll[0];
            if (y > Gfx.H - PH_BOT || y + pitch < PH_TOP) continue;
            String n = TOOL_NAMES[t].equals("Drag") ? "涟漪" : TOOL_NAMES[t];
            boolean two = n.length() > 3;                   // a long name on two lines
            if (im.button(new Im.Pair("ph-tool", i), 4f, y, PH_RAIL - 8f, pitch - 3f, two ? "" : n,
                tool == t ? Im.ON : Im.NORMAL, 14)) setTool(t);
            if (two) {
                g.text(n.substring(0, 2), PH_RAIL * 0.5f, y + 16f, 14, Gfx.INK1, 1);
                g.text(n.substring(2), PH_RAIL * 0.5f, y + 33f, 14, Gfx.INK1, 1);
            }
            g.rect(6f, y + 7f, 5f, pitch - 17f, PH_TINT[t]);
        }
        float ey = top + PH_ORDER.length * pitch - phScroll[0], bw = PH_RAIL - 8f, bh = pitch - 3f;
        if (im.button("mi-field", 4f, ey, bw, bh, "场地", insp.shown && insp.tab == Inspector.FIELD ? Im.ON
            : Im.NORMAL, 14)) phonePanel(Inspector.FIELD);
        if (im.button("mi-vj", 4f, ey + pitch, bw, bh, "垂判切换", Im.NORMAL, 12)) vjToggle(snap(beat));
        if (im.button("mi-snap", 4f, ey + 2f * pitch, bw, bh, "定轨对齐", Im.NORMAL, 12)) snapLanes();
        im.popClip();
        if (phPane == 1 && !full) return;                   // the 事件 pane runs to the edge
        float rx = Gfx.W - PH_RAIL;
        g.rect(rx, PH_TOP, PH_RAIL, mid, Gfx.BAR);
        g.line(rx, PH_TOP, rx, Gfx.H - PH_BOT, 1f, Gfx.LINE);
        boolean none = s.sel.isEmpty();
        phoneSlide(1, rx, PH_TOP, PH_RAIL, mid, true, (none ? 10f : 12f) * 52f + 5f);
        im.pushClip(rx, PH_TOP + 1f, PH_RAIL, mid - 1f);
        int k = 0;
        if (phoneSlot("t-multi", rx, k++, "多选", multi ? Im.ON : Im.NORMAL)) multi = !multi;
        if (none) {
            if (phoneSlot("t-paste", rx, k++, "粘贴", Im.NORMAL, PH_EDIT)) paste();
            if (phoneSlot("ph-kf", rx, k++, "关键帧", keyHere() ? Im.ON : Im.NORMAL, PH_TIME)) keyframe();
            if (phoneSlot("ph-shake", rx, k++, "抖动", Im.NORMAL, PH_TIME)) shake(shakeLevel);
            if (phoneSlot("mi-shake", rx, k++, "抖：" + LineShake.NAMES[shakeLevel], Im.NORMAL, PH_TIME)) {
                shakeLevel = (shakeLevel + 1) % LineShake.NAMES.length;
            }
            if (bindUid != 0 || insp.shown || lineMode || tool != T_SELECT) {
                if (phoneSlot("ph-esc", rx, k++, "取消", Im.NORMAL)) phoneCancel();
            } else if (phoneSlot("t-all", rx, k++, "全选", Im.NORMAL)) {
                for (Doc.DNote n : s.doc.notes) s.sel.add(n.uid);
            }
        } else {
            if (phoneSlot("t-copy", rx, k++, "复制", Im.NORMAL, PH_EDIT)) copy(false);
            if (phoneSlot("mi-cut", rx, k++, "剪切", Im.NORMAL, PH_EDIT)) copy(true);
            if (phoneSlot("t-del", rx, k++, "删除", Im.DANGER, Gfx.MINE)) deleteSel();
            if (phoneSlot("ph-prop", rx, k++, "属性", Im.NORMAL, PH_EDIT)) {
                if (full) setFull(false);
                if (s.sel.size() > 1) insp.show(Inspector.NOTE);
                else phonePane(1);
            }
            if (phoneSlot("ph-esc", rx, k++, "取消", Im.NORMAL)) phoneCancel();
            if (phoneSlot("mi-mirror", rx, k++, "左右镜像", Im.NORMAL, PH_FLIP)) mirror();
            if (phoneSlot("mi-flip", rx, k++, "上下镜像", Im.NORMAL, PH_FLIP)) mirrorUpDown();
        }
        // the file's own buttons further down (Kelvin 2026-12-19: 「右侧也做成可滚动的，把文件那些放在那里」)
        if (phoneSlot("mi-hist", rx, k++, "回溯", Im.NORMAL, PH_FILE)) openHistory();
        if (phoneSlot("mi-import", rx, k++, "导入", Im.NORMAL, PH_FILE)) importChart();
        if (phoneSlot("mi-share", rx, k++, "分享", Im.NORMAL, PH_FILE)) {
            if (s.dirty) save(this::shareSong);
            else shareSong();
        }
        if (phoneSlot("mi-reload", rx, k, "重新载入", Im.NORMAL, PH_FILE)) reloadButton();
        im.popClip();
    }

    /** Under the phone's preview: the line the pane shows (天线, 地线, a 浪花) and 调线; with the 事件 pane a row more. */
    private void phoneUnder() {
        float y0 = PY + PH, h = Gfx.H - PH_BOT - y0, bh = 44f, gap = 4f;
        g.rect(PX, y0, PW, h, Gfx.BAR);
        boolean two = h >= 2f * bh + 3f * gap;
        float y = two ? y0 + (h - 2f * bh - gap) * 0.5f : y0 + (h - bh) * 0.5f;
        float w, x = PX + gap;
        // one strip a finger slides sideways (Kelvin 2026-12-19: 「做成横向滚动的侧边栏」「把显示的内容放在那里」)
        ArrayList<Integer> codes = lines.codes();
        float pitch = 84f, cw = pitch - gap;
        int n = codes.size() + 9;                           // 调线, 显示 and 镜头 after 地线, the 浪花, 列表 last
        phoneSlide(2, PX, y, PW, bh, false, n * pitch + gap);
        im.pushClip(PX, y - 1f, PW, bh + 2f);
        for (int i = 0; i < n; i++) {
            float cx = x + i * pitch - phScroll[2];
            if (cx > PX + PW || cx + pitch < PX) continue;
            Object id = new Im.Pair("ph-strip", i);
            if (i < 2 || i >= 10 && i < n - 1) {
                int c = codes.get(i < 2 ? i : i - 8);
                if (im.button(new Im.Pair("ph-code", c), cx, y, cw, bh, lineName(c),
                    shown.contains(c) ? Im.ON : Im.NORMAL, 14)) showLine(c, multi);
            } else if (i == 2) {
                if (im.button(id, cx, y, cw, bh, "调线", lineMode ? Im.ON : Im.NORMAL, 14)) {
                    lineMode = !lineMode;
                    im.toast(lineMode ? "调线模式：在预览里拖天线、地线" : "调线模式：关");
                }
            } else if (i == 3) {
                if (im.button(id, cx, y, cw, bh, "实机", overlays ? Im.NORMAL : Im.ON, 14)) overlays = !overlays;
            } else if (i == 4) {
                if (im.button(id, cx, y, cw, bh, "判定范围", ranges ? Im.ON : Im.NORMAL, 14)) ranges = !ranges;
            } else if (i == 5) {
                if (im.button(id, cx, y, cw, bh, "判定区", zone ? Im.ON : Im.NORMAL, 14)) zone = !zone;
            } else if (i == 6) {
                if (im.button(id, cx, y, cw, bh, SYNC_LABELS[pv.syncHint()], Im.NORMAL, 13)) {
                    pv.setSyncHint((pv.syncHint() + 1) % SYNC_LABELS.length);
                }
            } else if (i == 7) {
                if (im.button(id, cx, y, cw, bh, "按键 " + KEY_SIZES[keySize], Im.NORMAL, 13)) {
                    keySize = (keySize + 1) % KEY_SIZES.length;
                    pv.setNoteSize(0.75f + keySize * 0.05f);
                }
            } else if (i == 8 || i == 9) {
                if (im.button(id, cx, y, cw, bh, i == 8 ? "镜头 ←" : "镜头 →", Im.NORMAL, 14)) panLane(i == 8 ? -1 : 1);
            } else if (im.button(id, cx, y, cw, bh, "浪花列表", phLines ? Im.ON : Im.NORMAL, 14)) {
                phLines = !phLines;
            }
        }
        im.popClip();
        if (!two) return;
        y += bh + gap;
        w = (PW - 4f * gap) / 3f;
        if (im.button("ph-kf", x, y, w, bh, "关键帧", keyHere() ? Im.ON : Im.NORMAL, 14)) keyframe();
        if (im.button("ph-shake", x + w + gap, y, w, bh, "抖动", Im.NORMAL, 14)) shake(shakeLevel);
        if (im.button("ph-esc", x + 2f * (w + gap), y, w, bh, "取消", Im.NORMAL, 14)) phoneCancel();
    }

    /** The phone's pane: the note area, or (事件) the event columns, a key's settings, an event's or a key's page. */
    private void phoneParts() {
        shown.removeIf(c -> c > 0 && !Chan.tide(s.doc.byUid(c)));
        if (shown.isEmpty()) shown.add(Chan.LINE_LOW);
        tideNos.clear();
        boolean ev = phPane == 1;
        float x = PX + PW + 4f, y = PH_TOP + 2f, w = Gfx.W - x - (ev ? 4f : PH_RAIL + 2f);
        float h = Gfx.H - PH_BOT - y - 2f;
        vTop = y + 52f;
        vBot = y + h - 4f;
        vPlay = vBot - 56f;
        Doc.DNote key = keyNote();
        if (key != null && insp.shown && insp.tab == Inspector.NOTE) insp.close();
        if (key == null) {
            keyPage = 0;
            if (evOpen && evCode > 0 && s.doc.byUid(evCode) != null && !Chan.tide(s.doc.byUid(evCode))) closeEv();
        }
        areasDrawn = 0;
        if (!ev) {
            if (evShown() || keyPage != 0) {                // those pages are the 事件 pane's
                phonePane(1);
                return;
            }
            notesArea.draw(x, y, w, h);
            return;
        }
        if (insp.shown) return;                             // the inspector covers the pane
        if (evShown()) {
            insp.evPanel(x, y, w, h);
            return;
        }
        if (key != null && keyPage != 0) {
            insp.keyPage(key, x, y, w, h);
            return;
        }
        if (key != null) {                                  // one key: its settings over its own event columns
            if (eventAreas.isEmpty()) eventAreas.add(new EventArea(this));
            eventAreas.get(0).draw(key.uid, x, y, w, h, Inspector.KEY_HEAD);
            insp.keyHead(key, x + 6f, y + 28f, w - 12f);
            if (im.button("key-x", x + w - 40f, y + 1f, 36f, 26f, "×", Im.GHOST, 16)) s.sel.clear();
            areasDrawn = 1;
            return;
        }
        ArrayList<Integer> codes = new ArrayList<>();
        if (shown.contains(Chan.LINE_UP)) codes.add(Chan.LINE_UP);
        if (shown.contains(Chan.LINE_LOW)) codes.add(Chan.LINE_LOW);
        for (int c : shown) if (c > 0) codes.add(c);
        while (eventAreas.size() < codes.size()) eventAreas.add(new EventArea(this));
        int cols = 0;
        for (int c : codes) cols += Math.max(1, Chan.kinds(s.doc, c).length);
        float gap = 6f, ew = w - gap * (codes.size() - 1), gx = x;
        for (int i = 0; i < codes.size(); i++) {
            int c = codes.get(i);
            float cw = ew * Math.max(1, Chan.kinds(s.doc, c).length) / cols;
            eventAreas.get(i).draw(c, gx, y, cw, h);
            gx += cw + gap;
        }
        areasDrawn = codes.size();
    }

    /**
     * 旧排版右边「事件」页（Kelvin 2026-12-19「在原来手机版本的基础上…把这个第三栏融合进去」「只做事件区」「点击一个事件
     * 以后弹出一个小窗口，就像之前一样的纯数字编辑」）：顶上选看哪条线，下面是它的事件列；点中一段事件弹出只有数字的小窗口。
     * The docked layout's 事件 page: which line on top, its event columns under it, and a small numbers-only window
     * over them for the tapped event.
     */
    void eventPane(float x, float y, float w, float h) {
        shown.removeIf(c -> c > 0 && !Chan.tide(s.doc.byUid(c)));
        if (shown.isEmpty()) shown.add(Chan.LINE_LOW);
        boolean pop = evShown();
        Doc.DNote key = keyNote();
        if (key == null) {
            keyPage = 0;
            keyKind = -1;
        }
        float bw = PHONE_BW, bh = PHONE_BH;
        // the window is over the preview, so what is under it on the right stays live: a picked key can be dragged
        // (Kelvin 2026-12-19 「选中一个按键以后，在按键界面可以直接拖动它」) and another event tapped while one is open
        // (2026-12-20 「编辑段落时能立即点击其他的段落来进行编辑」)
        int[] two = {Chan.LINE_UP, Chan.LINE_LOW};
        for (int i = 0; i < 2; i++) {
            if (im.button(new Im.Pair("ep-line", i), x + i * (bw + 6f), y, bw, bh, lineName(two[i]),
                shown.contains(two[i]) ? Im.ON : Im.NORMAL, 17)) showLine(two[i], false);
        }
        boolean tide = false;
        for (int c : shown) tide |= c > 0;
        if (im.button("ep-tides", x + 2f * (bw + 6f), y, bw + 30f, bh, tide ? lineName(shown.iterator().next())
            : "浪花…", tide || epList ? Im.ON : Im.NORMAL, 17)) epList = !epList;
        float ay = y + bh + 6f, ah = h - bh - 6f;
        vTop = ay + 52f;
        vBot = ay + ah - 4f;
        vPlay = vBot - 56f;
        if (epList) {
            int was = shown.hashCode();
            lines.draw(x, ay, w, ah);
            if (shown.hashCode() != was) epList = false;
        } else if (!lineMode) {
            // the desktop's note area, finger-sized; 判定线 on the rail swaps in the line's events (Kelvin 2026-12-19
            // 「平常右侧不要显示判定线事件了，显示那个电脑的按键的那个版面」)
            float nh = ah / KEY_ZOOM;
            vTop = ay + 26f;
            vBot = ay + nh - 4f;
            vPlay = vBot - 40f;
            im.zoom(x, ay, KEY_ZOOM);
            notesArea.draw(x, ay, w / KEY_ZOOM, nh);
            im.unzoom();
            areasDrawn = 0;
        } else {
            int c = shown.iterator().next();
            if (eventAreas.isEmpty()) eventAreas.add(new EventArea(this));
            eventAreas.get(0).draw(c, x, ay, w, ah);
            areasDrawn = 1;
        }
        if (pop || key != null) {
            im.unblock();
            // the press that opened it is not also a press on what it shows under the finger
            if (!popShown) im.block(0f, 0f, Gfx.W, Gfx.H);
            popup(key, pop);
            if (!popShown) im.unblock();
        }
        popShown = pop || key != null;
        if (multiPop()) {
            im.unblock();
            if (!mpShown) im.block(0f, 0f, Gfx.W, Gfx.H);
            multiPopup();
            if (!mpShown) im.unblock();
            mpShown = true;
        } else {
            mpShown = false;
        }
    }

    private boolean mpShown;
    /** The 多选 window's height on a phone. */
    private static final float MP_H = 324f;

    /** @return true while a phone shows the 多选 window: several keys picked, or 多选 on with one. */
    private boolean multiPop() {
        return TAB && insp.tab == Inspector.EVENT && !evShown() && (s.sel.size() > 1 || multi && !s.sel.isEmpty());
    }

    /**
     * 多选的小窗（Kelvin 2026-12-19「只要多选了，就不必再弹出单个按键的那个界面了。多选的界面也放在左侧盖住一点预览，
     * 跟单选的风格类似，但是只保留少量功能」「定轨对齐这个东西放在多选界面里」）。
     * The phone's window for several picked keys, where the one key's is: 定轨对齐, the two mirrors, copy, cut, delete.
     */
    private void multiPopup() {
        if (im.down && POPMOVE.equals(im.active)) {
            popOff = popX() - RAIL_W - 8f + im.mx - popGrab;
            popGrab = im.mx;
        }
        float px = popX(), py = POP_Y;
        g.rrect(px - 6f, py - 4f, POP_H + 12f, MP_H + 10f, 10f, Gfx.BG, 0.55f);
        g.box(px, py, POP_H, MP_H, 8f, Gfx.BAR, Gfx.SEL_LINE);
        im.zoom(px, py, KEY_ZOOM);
        float kw = POP_H / KEY_ZOOM, bw = (kw - 32f) / 3f, x0 = px + 10f, y0 = py + 30f, d = bw + 6f;
        g.text("多选 · 已选 " + s.sel.size() + " 个键", px + 12f, py + 15f, 14, Gfx.INK1);
        boolean close = im.button("mp-x", px + kw - 36f, py + 1f, 30f, 26f, "×", Im.GHOST, 16);
        // what several keys can change together: 类型, 时长, a move (Kelvin 2026-12-19), then the actions
        ArrayList<Doc.DNote> sel = s.selected();
        if (!sel.isEmpty()) y0 = insp.manyEdit(s, sel, x0, y0, kw - 20f) + 4f;
        if (im.button("mp-snap", x0, y0, bw, 30f, "定轨对齐", Im.NORMAL, 13)) snapLanes();
        if (im.button("mp-mir", x0 + d, y0, bw, 30f, "左右镜像", Im.NORMAL, 13)) mirror();
        if (im.button("mp-flip", x0 + 2f * d, y0, bw, 30f, "上下镜像", Im.NORMAL, 13)) mirrorUpDown();
        if (im.button("mp-copy", x0, y0 + 36f, bw, 30f, "复制", Im.NORMAL, 13)) copy(false);
        if (im.button("mp-cut", x0 + d, y0 + 36f, bw, 30f, "剪切", Im.NORMAL, 13)) copy(true);
        if (im.button("mp-del", x0 + 2f * d, y0 + 36f, bw, 30f, "删除", Im.DANGER, 13)) deleteSel();
        im.unzoom();
        if (close) {
            s.sel.clear();
            multi = false;
        }
        if (im.pressed && !im.rightPressed && im.active == null && im.hover(px, py, POP_H, 44f)) {
            im.active = POPMOVE;
            popGrab = im.mx;
        }
    }

    private boolean popShown;
    /** A phone's 添加事件 is on: a drag in an event column is Ctrl + drag. */

    /** The phone's window over the panel (and a little of the preview): its place. */
    private float popX() {                          // on the left, over some of the preview, or where it was dragged
        float x0 = RAIL_W + 8f;
        return Math.max(x0, Math.min(x0 + popOff, Gfx.W - 12f - popW()));
    }

    /** The phone's windows are square (Kelvin 2026-12-19 「事件界面…太宽了」「按键信息编辑界面也太宽了，收窄」). */
    private float popW() {
        if (keyNote() == null) return POP_H;         // an event's numbers, or the 多选 window
        float w = POP_H;                            // the key's settings, then its page or column, then an event
        if (keyPage != 0) return w + 8f + POP_H;
        if (keyKind >= 0) w += 8f + COL_W;
        return evShown() ? w + 8f + POP_H : w;
    }

    /** One event type's column on a phone: 2.2 cm (Kelvin 2026-12-19 「一列宽2.2cm的事件栏，不是正方形」). */
    private static final float COL_W = 240f;

    private static final float POP_Y = BAR_H + 6f, POP_H = AB_Y - 6f - POP_Y;

    /** @return true while the phone shows {@link #popup}: what is under it gets no taps. */
    private boolean popOpen() {
        return TAB && insp.tab == Inspector.EVENT && evKind != Chan.VJ && (keyNote() != null || evShown());
    }

    /** A key's event types, in the order its head's buttons show them (Kelvin 2026-12-19, as on a phone). */
    static final int[] KEY_KINDS = {Chan.POS, Chan.OFF, Chan.ROT, Chan.NALPHA, Chan.HEIGHT, Chan.FX_TRAIL,
        Chan.FX_GLITCH, Chan.FX_DIST, Chan.WIDTH, Chan.WAVE};
    /** Which of {@link #KEY_KINDS} a computer shows as a selected key's columns; 位置, 轨道, 角度 at first (2026-12-21). */
    static final boolean[] keyCols = {true, true, true, false, false, false, false, false, false, false};

    /** @return true when key {@code n} has event type {@code k}: 长度 and 波速 only on a 浪花 (Kelvin 2026-12-20). */
    static boolean keyHas(Doc.DNote n, int k) {
        return k != Chan.WIDTH && k != Chan.WAVE || n.canSpan();
    }
    /** The lit ones of {@link #keyCols} in the order lit: at most three (Kelvin 2026-12-19), the oldest goes. */
    private static final ArrayList<Integer> keyLit = new ArrayList<>(java.util.Arrays.asList(0, 1, 2));

    /** A press on {@link #KEY_KINDS}[{@code i}]'s button: lights it (a fourth puts out the oldest), or puts it out. */
    static void keyCol(int i) {
        if (keyCols[i]) {
            if (keyLit.size() < 2) return;              // one column stays
            keyCols[i] = false;
            keyLit.remove(Integer.valueOf(i));
            return;
        }
        if (keyLit.size() >= 3) keyCols[keyLit.remove(0)] = false;
        keyCols[i] = true;
        keyLit.add(i);
    }

    /**
     * @return the columns key {@code n} shows on a computer: the picked types, 尾长 only with a length, 角度 as
     *         公转角度 while it orbits (自转 / 公转 are two sets of events sharing the column)
     */
    static int[] keyKinds(Doc.DNote n) {
        int c = 0;
        int[] out = new int[KEY_KINDS.length];
        for (int i = 0; i < KEY_KINDS.length; i++) {
            int k = KEY_KINDS[i];
            if (!keyCols[i] || k == Chan.HEIGHT && !n.sustained() || !keyHas(n, k)) continue;
            out[c++] = k == Chan.ROT && n.inLane() && n.orbit ? Chan.ORBA : k;
        }
        return java.util.Arrays.copyOf(out, c);
    }

    /**
     * 手机上的弹窗（Kelvin 2026-12-19「把这个事件编辑界面作为一个弹窗弹出来」「点击按键以后事件也做为弹窗弹出来，
     * 只在点击了想要修改的事件类型以后，单独弹出这个事件类型的曲线图」）：点中的事件的数字页；或点中的键的设置和它的
     * 事件类型按钮，点一个类型换成那一类自己的事件列。
     * The phone's window: the tapped event's numbers; or the picked key's settings over a button per event type,
     * a tap on one showing that type's column alone.
     */
    private void popup(Doc.DNote key, boolean ev) {
        if (im.down && POPMOVE.equals(im.active)) {         // a finger on a title moves the windows sideways
            popOff = popX() - RAIL_W - 8f + im.mx - popGrab;
            popGrab = im.mx;
        }
        if (keyPage != 0) keyKind = -1;
        float px = popX(), py = POP_Y, ph = POP_H, x0 = px, all = popW();
        if (key != null) {                          // the key's settings, a button per event type under them
            float kw = popBox(px, POP_H, KEY_ZOOM);
            g.text(g.fit(lineName(key.uid), 14, kw - 50f), px + 12f, py + 15f, 14, Gfx.INK1);
            float by = insp.keyHead(key, px + 6f, py + 24f, kw - 12f) + 6f, bx = px + 14f;
            if (im.button("key-x", px + kw - 36f, py + 1f, 30f, 26f, "×", Im.GHOST, 16)) s.sel.clear();
            // four a row (Kelvin 2026-12-19): 位置 轨道 角度 透明, then 尾长 and 残影 故障 扭曲, whose pages open as a
            // type's column does
            // a 浪花 has 长度 and 波速 too (Kelvin 2026-12-20): a third row, the mirrors in its last two places
            boolean tide = key.canSpan();
            int[] kinds = tide ? KEY_KINDS : java.util.Arrays.copyOf(KEY_KINDS, 8);
            String[] fx = {};
            int row = 4;
            float bw = (kw - 20f - 6f * (row - 1)) / row;
            bx = px + 10f;
            for (int i = 0; i < kinds.length + fx.length; i++) {
                boolean kind = i < kinds.length;
                int f = i - kinds.length, k = kind ? kinds[i] : Inspector.KP_TRAIL + f;
                String name = kind ? Chan.name(k) : fx[f];
                if (i > 0 && i % row == 0) {
                    bx = px + 10f;
                    by += 34f;
                }
                boolean on = kind ? keyKind == k && keyPage == 0 : keyPage == k;
                Object id = new Im.Pair(kind ? "key-kind" : "key-fx", k);
                if (im.button(id, bx, by, bw, 30f, name, on ? Im.ON : Im.NORMAL, 13)) {
                    closeEv();
                    keyPage = kind || on ? 0 : k;
                    keyKind = kind && !on ? k : -1;
                    if (keyKind >= 0) {
                        evCode = key.uid;
                        evKind = k == Chan.ROT && key.inLane() && key.orbit ? Chan.ORBA : k;
                        evIdx = -1;
                    }
                }
                if (kind) g.rect(bx + 6f, by + 26f, bw - 12f, 2f, Chan.color(k));
                bx += bw + 6f;
            }
            // 左右 / 上下镜像 (Kelvin 2026-12-19: in 添加事件's place, which is a rest on a column's empty part now)
            float mw = (kw - 26f) * 0.5f;
            if (tide) {
                if (im.button("key-mir", bx, by, bw, 30f, "左右镜像", Im.NORMAL, 12)) mirror();
                if (im.button("key-flip", bx + bw + 6f, by, bw, 30f, "上下镜像", Im.NORMAL, 12)) mirrorUpDown();
            } else {
                if (im.button("key-mir", px + 10f, by + 36f, mw, 30f, "左右镜像 ⇄", Im.NORMAL, 13)) mirror();
                if (im.button("key-flip", px + 16f + mw, by + 36f, mw, 30f, "上下镜像 ⇅", Im.NORMAL, 13)) {
                    mirrorUpDown();
                }
            }
            im.unzoom();
            px += POP_H + 8f;
            if (keyPage != 0) {
                kw = popBox(px, POP_H, Inspector.PHONE_ZOOM);
                insp.keyPage(key, px, py, kw, ph / Inspector.PHONE_ZOOM);
                im.unzoom();
                px += POP_H + 8f;
            } else if (keyKind >= 0) {              // one type's column
                kw = popBox(px, COL_W, KEY_ZOOM);
                float kh = ph / KEY_ZOOM;
                vTop = py + 52f;
                // 自转 / 公转 under the 角度 column (Kelvin 2026-12-19 「自转/公转是不是能放进"角度"界面里」)
                boolean orb = keyKind == Chan.ROT && key.inLane();
                boolean fxp = keyKind >= Chan.FX_TRAIL && keyKind <= Chan.FX_DIST;
                vBot = py + kh - (orb || fxp ? 38f : 4f);
                vPlay = vBot - 40f;
                if (eventAreas.isEmpty()) eventAreas.add(new EventArea(this));
                EventArea a = eventAreas.get(0);
                a.only = orb && key.orbit ? Chan.ORBA : keyKind;   // 公转 has its own events, shown here in turn
                a.draw(key.uid, px, py, kw, kh);
                a.only = -1;
                areasDrawn = 1;
                if (fxp && im.button("key-fxp", px + 6f, vBot + 4f, kw - 12f, 30f, "其他参数", Im.NORMAL, 13)) {
                    keyPage = Inspector.KP_TRAIL + keyKind - Chan.FX_TRAIL;     // the old page: 长度, 频率 …
                    closeEv();
                }
                if (orb && insp.orbitSwitch(key, px + 6f, vBot + 4f, kw - 12f)) {
                    closeEv();
                    evKind = key.orbit ? Chan.ORBA : keyKind;
                }
                if (im.button("key-back", px + kw - 42f, py + 2f, 38f, 36f, "×", Im.GHOST, 18)) {
                    keyKind = -1;
                    closeEv();
                }
                im.unzoom();
                px += COL_W + 8f;
            }
        }
        if (ev && evShown()) {                      // the tapped event's numbers
            float kw = popBox(px, POP_H, Inspector.PHONE_ZOOM);
            insp.evPlain = true;
            insp.evPanel(px, py, kw, ph / Inspector.PHONE_ZOOM);
            insp.evPlain = false;
            im.unzoom();
        }
        if (im.pressed && !im.rightPressed && im.active == null && im.hover(x0, py, all, 44f)) {
            im.active = POPMOVE;
            popGrab = im.mx;
        }
    }

    /** One of the phone's windows at x, {@code w} wide, its content magnified {@code z}: @return its width inside. */
    private float popBox(float x, float w, float z) {
        g.rrect(x - 6f, POP_Y - 4f, w + 12f, POP_H + 10f, 10f, Gfx.BG, 0.55f);
        g.box(x, POP_Y, w, POP_H, 8f, Gfx.BAR, Gfx.SEL_LINE);
        im.zoom(x, POP_Y, z);
        return w / z;
    }

    /** How far right of its place a finger on its title has dragged the phone's window. */
    private float popOff, popGrab;
    private static final Object POPMOVE = "pop-move";
    /** The event type whose column the phone's key window shows, −1 = the key's settings. */
    private int keyKind = -1;
    private boolean epList;
    /** A phone magnifies a selected key's settings and events this much. */
    private static final float KEY_ZOOM = 1.5f;

    /** The phone's bottom bar: play, a step back and on (held: steps on), the beat, the audio strip, the snaps. */
    private void phoneBottom() {
        float y0 = Gfx.H - PH_BOT, y = y0 + 5f, h = 46f;
        g.rect(0f, y0, Gfx.W, PH_BOT, Gfx.BAR);
        g.line(0f, y0, Gfx.W, y0, 1f, Gfx.LINE);
        float bx = 6f, bw = 46f;
        boolean back = im.button("t-prev", bx, y, bw, h, "◀", Im.NORMAL, 16);
        boolean fwd = im.button("t-next", bx + bw + 4f, y, bw, h, "▶", Im.NORMAL, 16);
        int dir = !im.down ? 0 : "t-prev".equals(im.active) && im.hover(bx, y, bw, h) ? -1
            : "t-next".equals(im.active) && im.hover(bx + bw + 4f, y, bw, h) ? 1 : 0;
        if (dir == 0) {
            stepHeld = 0f;
        } else {
            stepHeld += Gdx.graphics.getDeltaTime();
            for (; stepHeld >= 0.4f; stepHeld -= 0.08f) {
                stepTime(dir);
                stepRan = true;
            }
        }
        if ((back || fwd) && !stepRan) stepTime(back ? -1 : 1);
        if (!im.down) stepRan = false;
        float nx = bx + 2f * bw + 8f;
        float nb = im.num("ph-beat", nx, y, 78f, h, Math.round(beat * 100f) / 100f, "拍");
        if (!Float.isNaN(nb)) seekBeat(nb);
        float dw = 70f, dx = Gfx.W - 6f - 3f * dw - 8f, wx = nx + 82f;
        phoneWave(wx, y, dx - 4f - wx, h);
        snapIdx = im.dropdown("snap", dx, y, dw, h, "拍 " + SNAP_LABELS[snapIdx], SNAP_LABELS, snapIdx);
        laneSnapIdx = im.dropdown("lane-snap", dx + dw + 4f, y, dw, h, "轨 " + SNAP_LABELS[laneSnapIdx], SNAP_LABELS,
            laneSnapIdx);
        int sp = im.dropdown("speed", dx + 2f * (dw + 4f), y, dw, h, SPEED_LABELS[speedIdx], SPEED_LABELS, speedIdx);
        if (sp != speedIdx) {
            speedIdx = sp;
            pb.setSpeed(SPEEDS[sp]);
        }
    }

    /**
     * The phone's audio strip: the waveform around the playhead (35 % in). A drag walks the time, a tap jumps there,
     * two fingers zoom ({@link #tlSpan}, the timeline's own).
     */
    private void phoneWave(float x, float y, float w, float h) {
        g.box(x, y, w, h, 8f, Gfx.FIELD, Gfx.BTN_LINE);
        double span = tlSpan, start = beat - span * 0.35;
        float ppb = (float) (w / span), cy = y + h * 0.5f;
        im.pushClip(x, y, w, h);
        if (wave.ready() && s.song.audio != null) {
            for (float px = 2f; px < w - 2f; px += 3f) {
                double m0 = s.beatToMs(start + px / ppb), m1 = s.beatToMs(start + (px + 3f) / ppb);
                float hh = Math.max(1f, wave.peak(m0, m1) * (h * 0.5f - 6f));
                g.rect(x + px, cy - hh, 2f, hh * 2f, Gfx.BTN_LINE, 1f);
            }
        }
        int every = ppb >= 24f ? 1 : ppb >= 6f ? 4 : 16;
        for (int b = (int) Math.ceil(start / every) * every; b < start + span; b += every) {
            float lx = x + (float) ((b - start) * ppb);
            boolean bar = b % (every * 4) == 0;
            g.line(lx, y + h - (bar ? 12f : 6f), lx, y + h - 1f, 1f, bar ? Gfx.INK3 : Gfx.SEL_LINE);
            if (bar) g.text(String.valueOf(b), lx + 3f, y + 9f, 10, Gfx.INK3);
        }
        float px = x + w * 0.35f;
        g.line(px, y + 1f, px, y + h - 1f, 2f, Color.WHITE);
        im.popClip();
        boolean in = im.hover(x, y, w, h);
        if (in && im.pinch != 1f) tlSpan = Math.max(2.0, Math.min(512.0, tlSpan / im.pinch));
        if (in && im.wheel != 0f) wheelTime();
        if (im.pressed && in && im.active == null) {
            im.active = "ph-wave";
            phGrabX = im.mx;
            phGrabBeat = beat;
            phMoved = false;
            // the music waits while the finger scrubs: a seek per frame restarts Android's player every time
            phResume = pb.playing();
            if (phResume) pb.pause();
        }
        if (!"ph-wave".equals(im.active)) {
            if (phResume) pb.play();
            phResume = false;
            return;
        }
        float dxp = im.mx - phGrabX;
        if (Math.abs(dxp) > 6f) phMoved = true;
        if (im.down && phMoved) seekBeat(Math.max(0f, phGrabBeat - dxp / ppb));
        if (im.released && !phMoved) seekBeat(Math.max(0f, snap((float) (start + (im.mx - x) / ppb))));
    }

    /** Opens an inspector page from the phone's bars, over the pane. */
    private void phonePanel(int tab) {
        if (full) setFull(false);
        insp.show(tab);
    }

    /** How long 一格 has been held, and whether holding it already stepped (so letting go adds none). */
    private float stepHeld;
    private boolean stepRan;

    /**
     * The tablet's row of buttons under the preview: what the keyboard does on the desktop (Ctrl+Z / Y / C / V / A,
     * Del, Ctrl / Shift + click, ← →), then the note count and 统计.
     */
    private void touchBar() {
        if (!TAB) {
            g.rect(RAIL_W + 1f, TL_BOTTOM, Gfx.W - RAIL_W - 1f, Gfx.H - TL_BOTTOM, Gfx.BAR);
            g.line(RAIL_W, TL_BOTTOM, Gfx.W, TL_BOTTOM, 1f, Gfx.LINE2);
        }
        float x = RAIL_W + (TAB ? 8f : 16f), y = AB_Y, h = AB_H, w = TAB ? touchW() : 96f, d = w + (TAB ? 6f : 8f);
        float sep = TAB ? 14f : 24f;
        if (im.button("t-undo", x, y, w, h, "撤销", Im.NORMAL, 18)) undo();
        if (im.button("t-redo", x + d, y, w, h, "重做", Im.NORMAL, 18)) redo();
        // grey with nothing to undo / redo (Kelvin 2026-12-19 「没有可撤销/重做的了就让按钮变灰」)
        if (!s.canUndo()) g.rrect(x, y, w, h, 6f, Gfx.BAR, 0.65f);
        if (!s.canRedo()) g.rrect(x + d, y, w, h, 6f, Gfx.BAR, 0.65f);
        x += 2f * d + sep;
        if (im.button("t-copy", x, y, w, h, "复制", Im.NORMAL, 18)) copy(false);
        if (im.button("t-paste", x + d, y, w, h, "粘贴", Im.NORMAL, 18)) paste();
        if (im.button("t-del", x + 2f * d, y, w, h, "删除", Im.DANGER, 18)) {
            if (veilTab() && s.veilSel != 0) deleteVeil();
            else deleteSel();
        }
        // grey with nothing picked / nothing copied (Kelvin 2026-12-19 「复制粘贴删除也一样」)
        boolean veil = veilTab() && s.veilSel != 0;
        if (s.sel.isEmpty()) g.rrect(x, y, w, h, 6f, Gfx.BAR, 0.65f);
        if (clipboard.isEmpty()) g.rrect(x + d, y, w, h, 6f, Gfx.BAR, 0.65f);
        if (s.sel.isEmpty() && !veil) g.rrect(x + 2f * d, y, w, h, 6f, Gfx.BAR, 0.65f);
        if (im.button("t-all", x + 3f * d, y, w, h, "全选", Im.NORMAL, 18)) {
            s.sel.clear();
            for (Doc.DNote n : s.doc.notes) s.sel.add(n.uid);
        }
        if (im.button("t-multi", x + 4f * d, y, w, h, "多选", multi ? Im.ON : Im.NORMAL, 18)) multi = !multi;
        x += 5f * d + sep;
        boolean back = im.button("t-prev", x, y, w, h, TAB ? "◀" : "◀ 一格", Im.NORMAL, 18);
        boolean fwd = im.button("t-next", x + d, y, w, h, TAB ? "▶" : "一格 ▶", Im.NORMAL, 18);
        // held down (Kelvin 2026-12-17 「平板端长按"一格"可以持续前进」): after 0.4 s a step every 0.08 s
        int dir = !im.down ? 0 : "t-prev".equals(im.active) && im.hover(x, y, w, h) ? -1
            : "t-next".equals(im.active) && im.hover(x + d, y, w, h) ? 1 : 0;
        if (dir == 0) {
            stepHeld = 0f;
        } else {
            stepHeld += Gdx.graphics.getDeltaTime();
            for (; stepHeld >= 0.4f; stepHeld -= 0.08f) {
                stepTime(dir);
                stepRan = true;
            }
        }
        if ((back || fwd) && !stepRan) stepTime(back ? -1 : 1);   // a tap: one step on letting go
        if (!im.down) stepRan = false;
        if (TAB) {                                  // 轨道 snap (Kelvin 2026-12-19 「轨道吸附也没见着」); no 统计
            laneSnapIdx = im.dropdown("lane-snap", x + 2f * d + sep, y, PHONE_BW, h, "轨道 " + SNAP_LABELS[laneSnapIdx],
                SNAP_LABELS, laneSnapIdx);
            return;
        }
        if (FINGER) zoomButtons();
        String n = (s.sel.isEmpty() ? "" : "已选 " + s.sel.size() + " · ") + "共 " + s.doc.notes.size() + " 个音符";
        g.text(n, SB_X - 14f, y + h * 0.5f, 15, Gfx.INK3, 2);
        if (im.button("stats", SB_X, SB_Y, SB_W, SB_H, "统计", statsOpen ? Im.ON : Im.NORMAL, 18)) statsOpen = !statsOpen;
    }

    /** The touch screens' 缩 − / 放 + on the touch bar: zoom about the playhead, as Ctrl + wheel does. */
    private void zoomButtons() {
        float f = 0f;
        if (TAB) {                                          // a phone: at the touch bar's end, finger-sized
            float zw = touchW(), zx = Gfx.W - 12f - 2f * zw - 6f;
            if (im.button("t-out", zx, AB_Y, zw, AB_H, "缩 −", Im.NORMAL, 18)) f = 1.25f;
            if (im.button("t-in", zx + zw + 6f, AB_Y, zw, AB_H, "放 +", Im.NORMAL, 18)) f = 0.8f;
        } else {
            float zx = RAIL_W + 16f + 9f * 104f + 72f;      // a tablet: after 一格 ▶, as big (30 × 30 by the ruler before)
            if (im.button("t-out", zx, AB_Y, 96f, AB_H, "缩 −", Im.NORMAL, 18)) f = 1.25f;
            if (im.button("t-in", zx + 104f, AB_Y, 96f, AB_H, "放 +", Im.NORMAL, 18)) f = 0.8f;
        }
        if (f == 0f) return;
        // a phone's − / + zoom the note and event areas too (Kelvin 2026-12-21 「这个缩放可以同步到事件调整」)
        if (TAB) vPpb = MathUtils.clamp(vPpb / f, 20f, 480f);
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
            case T_DRAG:                                            // the yellow pill with its diamond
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
            default:
                for (int i = 3; i >= 1; i--) g.disc(cx, cy, 4f + i * 3f, Gfx.FX, 0.16f);
                g.disc(cx, cy, 5f, Gfx.FX, 0.6f);
                break;
        }
    }

    private void statusBar() {
        float edge = big ? TR : Gfx.W;
        g.rect(65f, TL_BOTTOM, edge - 65f, Gfx.H - TL_BOTTOM, Gfx.BAR);
        g.line(64f, TL_BOTTOM, edge, TL_BOTTOM, 1f, Gfx.LINE2);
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
