package org.kelvinizer.charter;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Cursor;
import org.kelvinizer.elements.Chart;
import org.kelvinizer.elements.ChartMapper;
import org.kelvinizer.elements.Lane;
import org.kelvinizer.elements.LaneLayout;
import org.kelvinizer.elements.Line;
import org.kelvinizer.elements.Note;
import org.kelvinizer.elements.NoteDistortion;
import org.kelvinizer.elements.NoteGlitch;
import org.kelvinizer.elements.NoteOrbit;
import org.kelvinizer.elements.NoteTrail;
import org.kelvinizer.elements.NoteType;
import org.kelvinizer.elements.Veil;
import org.kelvinizer.gameplay.GameEngine;
import org.kelvinizer.library.Difficulty;

import java.util.ArrayList;
import java.util.List;

/**
 * 右边的属性面板：「谱面」（歌曲信息、难度、变速、检查）、「音符」（类型、时间、运动事件、拖拽残影、故障、扭曲）、
 * 「场地」（轨道、缩放、镜头平移、判定线）、「水帘」和「事件」（事件区选中的那段事件或时间轴上的垂判切换）。滚轮、滚动条或
 * 按住空白处拖动都能滚动。写谱排版里没有右侧栏（Kelvin 2026-12-11）：选中音符、事件、垂判切换点或水帘时，它
 * 占到事件区的位置上（不是浮窗，「选中按键…原来判定线的事件位置被按键弹窗所替代，不要弹窗了」），选中的东西没了就换回
 * 事件区；点右上角的图钉钉住后一直留着，× 或 Esc 关掉。写谱排版里没有顶上那排页签（Kelvin 2026-12-11：「有谱面信息这个按钮了…不要上面的
 * 那一行了」）：「谱面」页从顶栏「谱面信息」打开，「场地」页从左边栏「场地」打开，其它页跟着选中的东西出来。大预览和平板
 * 照旧是右侧栏，带页签。水帘只调出现、消失、位置（和它的移动事件）、大小；形状在新建时定好，之后不能改（Kelvin
 * 2026-12-11「减少自由度」），旧谱里已有的角度、透明、模糊、故障、扭曲照样保留。漩涡页已在 2026-12-12 去掉。
 * The inspector on the right with five tabs: 谱面 (song texts, difficulty, tempo
 * map, offset, checks), 音符 (type, line, lane, timing, 假键, events, 不跟判定线, trail, glitch and distortion segments),
 * 场地 (lanes, global scale, camera frame, judgement lines), 水帘 (curtains: when they show,
 * where, their x / y events and how big; the shape is fixed when one is added) and 事件 (the event picked in the
 * event area or the 垂判 switch picked in the timeline). Every edit goes through the session's undo. The
 * panel scrolls with the wheel, its scrollbar or a drag on empty space. In the 写谱 layout it takes the event area's
 * place when something is picked and gives it back when that is gone, unless pinned (× or Esc close it); there it
 * has no tab row: 谱面 opens from the top bar's 谱面信息, 场地 from the rail. The 漩涡 (veil) tab was removed on
 * 2026-12-12.
 */
final class Inspector {
    static final int CHART = 0, NOTE = 1, FIELD = 2, CURTAIN = 3, EVENT = 4;
    private static final String[] TABS = {"\u8c31\u9762", "\u97f3\u7b26", "\u573a\u5730", "\u6c34\u5e18",
        "\u4e8b\u4ef6"};
    private static final String[] LINES = {"上线", "下线"}, LINES2 = {"天线", "地线"};
    /** The selected note's settings over its event columns ({@link #keyHead}): their height. */
    static final float KEY_HEAD = 146f;
    /** The selected note's pages in the note area's place ({@link #keyPage}). */
    static final int KP_TRAIL = 1, KP_GLITCH = 2, KP_DIST = 3, KP_MORE = 4;
    private static final String[] KEY_PAGES = {"", "残影", "故障", "扭曲", "关键帧"};
    private float kpScroll;
    /** The note types in {@link NoteType} order: 类型 of one note and of a whole selection. */
    private static final String[] TYPES = {"水滴", "水流", "水雷", "浪花", "浪花水雷", "Drag"};
    /** The editor's top bar ends here ({@link Gfx#barH}); the docked panel's tabs are the 46 under it. */
    static final float BAR_Y = Gfx.barH();
    /** A phone magnifies the pages this much: a 30-high field becomes 54 (0.5 cm on a Pixel 7). */
    static final float PHONE_ZOOM = 1.8f;
    /** The tab row's height (finger-sized on a phone). */
    static final float TAB_H = Gfx.PHONE ? 54f : 46f;
    static final float TOP = BAR_Y + TAB_H;
    /** 写谱 layout: 钉 and × over the content's top-right corner (there is no tab row). */
    private static final float PIN_Y = 67f, PIN_W = 28f, PIN_H = 26f;
    /** The panel's left edge and its columns, set by {@link #place}. */
    static float X, CX, CW, FX, FW;

    static {
        place(Gfx.TABLET ? 826f : 1402f);
    }

    /** Puts the panel's left edge at {@code x}: 1402 docked, the event area's left in the 写谱 layout. */
    static void place(float x) {
        X = x;
        CX = X + 19f;
        CW = Gfx.W - 18f - CX;
        FX = X + 101f;
        FW = Gfx.W - 18f - FX;
    }
    private static final int CH_MOVE = 0, CH_ROT = 1, CH_ALPHA = 2, CH_HEIGHT = 3, CH_LANE = 4, CH_LINE = 5,
        CH_VEIL = 6, CH_OFFX = 7, CH_ORBX = 8, CH_ORBY = 9, CH_ORBR = 10, CH_ORBA = 11;
    private static final String[] LINE_IDS = {"f-up", "f-low", "f-cam", "f-scale"};
    /** Start distance of 先快后慢: 1.44 × the default fall, 1555.56 (1400 in the old 1080-high frame). */
    private static final float FAST_SLOW = Doc.SPAWN * 1400f / 972f;
    private static final String[] TEMPLATES = {"正常下落：2 拍内 " + dist(Doc.SPAWN) + " → 0",
        "快速下落：1 拍内 " + dist(Doc.SPAWN) + " → 0", "慢速下落：4 拍内 " + dist(Doc.SPAWN) + " → 0",
        "先快后慢：2 拍内 " + dist(FAST_SLOW) + " → 0", "先慢后快：2 拍内 " + dist(Doc.SPAWN) + " → 0（指数 2）",
        "淡入：接近的前一半透明 0 → 1", "无接近：判定时直接出现在线上"};
    private static final String[] FALL_BY = {"统一拍数", "统一流速"};

    /**
     * Note event beats are shown and typed relative to the judgement, and follow the note when its
     * judgement moves (like the old editor's default); false = absolute beats that stay put.
     */

    private final EditorScreen ed;
    private final Gfx g;
    private final Im im;
    int tab = NOTE;
    /** 写谱 layout: the floating panel is open; pinned keeps it open when its subject goes. */
    boolean shown, pinned;
    /** Whether the open tab's subject (the selection, the picked event) was there last frame. */
    private boolean had;
    final float[] scroll = new float[TABS.length];
    private float contentH;
    /** Panel drag: the thumb's grab offset (BAR) or the last pointer y (PAN). */
    private float grab;
    private static final Object BAR = "insp-bar", PAN = "insp-pan", EVPAN = "insp-evpan", KPPAN = "insp-kppan";
    private static final float BAR_W = 14f;
    /** The 事件 page's event whose settings are open under its row, as last drawn. */
    private Doc.Ev shownEv;
    /** The expanded event list (one at a time) and its selected event. */
    private String open;
    private int evSel = -1;
    private final ArrayList<Long> taps = new ArrayList<>();
    private float tapBpm;
    /** Layout cursor: screen y of the next row. */
    private float y;

    Inspector(EditorScreen ed) {
        this.ed = ed;
        this.g = ed.g;
        this.im = ed.im;
    }

    /** Opens the event list of a field-row bar (a lane id, or {@code LINE_BAR − line channel}). */
    void openLine(int id) {
        open = id > EditorScreen.LINE_BAR ? "f-wev"
            : LINE_IDS[Math.max(0, Math.min(LINE_IDS.length - 1, EditorScreen.LINE_BAR - id))];
        evSel = 0;
    }

    /** @return true in the 写谱 layout, where the panel takes the event area's place instead of being docked. */
    static boolean floating() {
        return !EditorScreen.big;
    }

    /** @return the panel's bottom: above the timeline in the 写谱 layout, else the window's. */
    static float bottom() {
        return floating() ? EditorScreen.TL_TOP - 6f : Gfx.PHONE ? EditorScreen.AB_Y - 6f : Gfx.H;
    }

    /** @return the content's top: under the tab row when docked, just under the panel's edge in the 写谱 layout. */
    static float top() {
        return floating() ? 58f : TOP;
    }

    /** @return true when the panel is drawn (always when docked). */
    boolean visible() {
        return !floating() || shown;
    }

    /** Opens the panel on tab {@code t}; one note in the 写谱 layout shows in the event area ({@link #keyHead}). */
    void show(int t) {
        if (t == NOTE && floating() && ed.s.sel.size() == 1) {
            if (tab == NOTE || !pinned) close();
            return;
        }
        if (t == NOTE && Gfx.PHONE) t = EVENT;      // a phone: the key's own window, or the 多选 one
        tab = t;
        shown = true;
        had = subject();
    }

    void close() {
        shown = false;
        pinned = false;
    }

    /** @return true while the open tab's subject is there: notes selected, an event or 垂判 switch picked. */
    private boolean subject() {
        if (tab == NOTE) return !ed.s.sel.isEmpty();
        if (tab == EVENT || tab == FIELD && ed.evKind == Chan.VJ) return ed.evIdx >= 0;
        return true;
    }

    /** Start of a frame: a 写谱 panel whose subject just went away closes (unless pinned). */
    void tidy() {
        boolean has = subject();
        if (shown && !pinned && had && !has) shown = false;
        had = has;
    }

    void draw() {
        if (!visible()) return;
        boolean fl = floating();
        float bottom = bottom(), top = top();
        if (fl) {
            g.rect(X, BAR_Y, Gfx.W - X, bottom - BAR_Y, Gfx.BAR);
            g.stroke(X, BAR_Y, Gfx.W - X, bottom - BAR_Y, 4f, 1f, Gfx.SEL_LINE, 1f);
        } else {
            g.rect(X, BAR_Y, Gfx.W - X, bottom - BAR_Y, Gfx.BAR);
            g.line(X, BAR_Y, X, bottom, 1f, Gfx.LINE);
            tabs();
        }
        // 写谱: the content under 钉 and × gets no mouse
        float pinX = Gfx.W - 18f - PIN_W * 2f - 4f;
        boolean onPin = fl && im.inside(pinX, PIN_Y, PIN_W * 2f + 4f, PIN_H), barOk = !onPin;
        if (Gfx.PHONE && !fl && tab == EVENT) top = BAR_Y + 2f;         // a phone's event page has no row above it
        if (tab == EVENT && !fl && ed.evKind != Chan.VJ) {  // docked: the event columns, a tapped event's numbers
            ed.eventPane(X + 6f, top + 4f, Gfx.W - X - 12f, bottom - top - 8f);
            return;
        }
        // a phone: the pages as the desktop has them, magnified to finger size (Kelvin 2026-12-19)
        boolean zoomed = Gfx.PHONE && !fl;
        float realW = Gfx.W;
        if (zoomed) {
            im.zoom(X, top, PHONE_ZOOM);
            Gfx.W = X + (realW - X) / PHONE_ZOOM;
            bottom = top + (bottom - top) / PHONE_ZOOM;
            place(X);
        }
        if (tab == EVENT) {                                 // 事件: its head stays put, only the list scrolls
            float mx0 = im.mx;
            if (onPin) im.mx = -1e4f;
            y = top + 14f;
            eventHead();
            im.mx = mx0;
            if (y > top + 14f) {
                top = y;
                g.line(X + 12f, top - 1f, Gfx.W - 12f, top - 1f, 1f, Gfx.LINE);
            }
        }
        bodyTop = top;
        float viewH = bottom - top, maxS = Math.max(0f, contentH - viewH);
        if (im.hover(X, top, Gfx.W - X, viewH) && im.wheel != 0f) scroll[tab] += im.wheel * 60f;
        // drag the scrollbar (a press on its track centres the thumb there), or the content from empty space
        float bh = maxS > 0f ? viewH * viewH / contentH : viewH;
        boolean onBar = barOk && maxS > 0f && im.hover(Gfx.W - BAR_W, top, BAR_W, viewH);
        if (onBar) im.cursor(Cursor.SystemCursor.Hand);
        if (onBar && im.pressed && !im.rightPressed) {
            float by = top + (viewH - bh) * scroll[tab] / maxS;
            im.active = BAR;
            grab = im.my >= by && im.my < by + bh ? im.my - by : bh * 0.5f;
        }
        if (im.down && BAR.equals(im.active)) {
            if (maxS > 0f) scroll[tab] = (im.my - grab - top) / (viewH - bh) * maxS;
        } else if (im.down && PAN.equals(im.active)) {
            scroll[tab] -= im.my - grab;
            grab = im.my;
        }
        scroll[tab] = Math.max(0f, Math.min(scroll[tab], maxS));
        im.pushClip(X, top, Gfx.W - X, viewH);
        float y0 = top + 14f - scroll[tab], mx = im.mx;
        if (onPin) im.mx = -1e4f;
        y = y0;
        if (tab == CHART) chartTab();
        else if (tab == NOTE) noteTab();
        else if (tab == FIELD) fieldTab();
        else if (tab == CURTAIN) veilTab();
        else if (tab == EVENT) eventTab();
        contentH = y - y0 + 30f;
        im.popClip();
        im.mx = mx;
        if (fl) {
            g.rrect(pinX - 4f, PIN_Y - 3f, PIN_W * 2f + 12f, PIN_H + 6f, 6f, Gfx.BAR);
            if (im.button("insp-pin", pinX, PIN_Y, PIN_W, PIN_H, "", pinned ? Im.ON : Im.GHOST)) pinned = !pinned;
            pinIcon(pinX + PIN_W * 0.5f, PIN_Y + PIN_H * 0.5f, pinned ? Gfx.GND : Gfx.INK2);
            if (im.button("insp-x", pinX + PIN_W + 4f, PIN_Y, PIN_W, PIN_H, "×", Im.GHOST, 15)) close();
        }
        // a press no widget took drags the panel
        if (im.pressed && !im.rightPressed && im.active == null && im.hover(X, top, Gfx.W - X, viewH)) {
            im.active = PAN;
            grab = im.my;
        }
        if (contentH > viewH) {
            float nh = viewH * viewH / contentH, by = top + (viewH - nh) * scroll[tab] / (contentH - viewH);
            boolean hot = onBar || BAR.equals(im.active);
            g.rrect(Gfx.W - (hot ? 8f : 6f), by, hot ? 5f : 3f, nh, hot ? 2.5f : 1.5f, hot ? Gfx.INK3 : Gfx.SEL_LINE);
        }
        if (zoomed) {
            im.unzoom();
            Gfx.W = realW;
            place(X);
        }
    }

    /** A push pin centred on (x, y): cap, body, collar and needle (Kelvin 2026-12-11: an icon, not the word 钉). */
    private void pinIcon(float x, float y, Color c) {
        g.rect(x - 4.5f, y - 8f, 9f, 2.5f, c);
        g.rect(x - 2.5f, y - 6f, 5f, 6.5f, c);
        g.rect(x - 6f, y + 0.5f, 12f, 2.5f, c);
        g.line(x, y + 3f, x, y + 9f, 1.5f, c);
    }

    /** The docked panel's tab row (the 写谱 layout has none). */
    private void tabs() {
        if (Gfx.PHONE) {                            // no tabs (Kelvin 2026-12-19): the page's name, a way back
            if (tab == EVENT) return;
            g.text(TABS[tab], X + 18f, BAR_Y + TAB_H * 0.5f, 18, Gfx.INK1);
            if (im.button("tab-back", Gfx.W - 12f - 150f, BAR_Y, 150f, TAB_H, "‹ 返回事件", Im.NORMAL, 17)) {
                tab = EVENT;
                had = subject();
            }
            g.line(X, TOP, Gfx.W, TOP, 1f, Gfx.LINE);
            return;
        }
        int i0 = Gfx.PHONE ? 1 : 0;                 // a phone: 谱面 is the top bar's 谱面信息
        float tw = (Gfx.W - X) / (TABS.length - i0);
        for (int i = i0; i < TABS.length; i++) {
            float tx = X + (i - i0) * tw;
            boolean hv = im.hover(tx, BAR_Y, tw, TAB_H);
            if (hv) im.cursor(Cursor.SystemCursor.Hand);
            if (im.click(new Im.Pair("tab", i), tx, BAR_Y, tw, TAB_H)) {
                tab = i;
                had = subject();
            }
            g.text(TABS[i], tx + tw * 0.5f, BAR_Y + TAB_H * 0.5f, Gfx.PHONE ? 17 : 14,
                tab == i ? Gfx.INK1 : Gfx.INK2, 1);
            if (tab == i) g.rect(tx, BAR_Y + TAB_H - 3f, tw, 2f, Gfx.GND);
        }
        g.line(X, TOP, Gfx.W, TOP, 1f, Gfx.LINE);
    }

    // ================================================================== layout helpers

    private void title(String t, String right) {
        g.text(t, CX, y + 8f, 12, Gfx.INK3);
        // 写谱: the first row's right text keeps clear of 钉 and ×
        float rx = CX + CW - (floating() && y < PIN_Y + PIN_H ? PIN_W * 2f + 12f : 0f);
        if (right != null) g.text(right, rx, y + 8f, 12, Gfx.INK3, 2);
        y += 26f;
    }

    private void divider() {
        y += 10f;
        g.line(X, y, Math.min(Gfx.W, CX + CW + 18f), y, 1f, Gfx.LINE2);
        y += 18f;
    }

    private void label(String t) {
        g.text(t, CX, y + 15f, 13, Gfx.INK2);
    }

    private void caption(String t) {
        y += g.wrap(t, CX, y, CW, 12, Gfx.INK3) + 8f;
    }

    private String text(Object id, String label, String value) {
        label(label);
        String r = im.field(id, FX, y, FW, 30f, value, "", false);
        y += 38f;
        return r;
    }

    private float num(Object id, String label, float value, String unit) {
        label(label);
        float r = im.num(id, FX, y, FW, 30f, value, unit);
        y += 38f;
        return r;
    }

    private static float parseOrNaN(String s) {
        try {
            return s.trim().isEmpty() ? Float.NaN : Float.parseFloat(s.trim());
        } catch (NumberFormatException e) {
            return Float.NaN;
        }
    }

    // ================================================================== 谱面

    private void chartTab() {
        Session s = ed.s;
        Doc d = s.doc;
        title("歌曲（四个难度共用）", null);
        String v;
        if ((v = text("c-title", "曲名", d.title)) != null) {
            s.mark();
            d.title = v.trim();
            s.changed(false);
        }
        if ((v = text("c-artist", "曲师", d.artist)) != null) {
            s.mark();
            d.artist = v.trim();
            s.changed(false);
        }
        if ((v = text("c-ill", "画师", d.illustrator)) != null) {
            s.mark();
            d.illustrator = v.trim();
            s.changed(false);
        }
        if (!s.song.tutorial) preview(s);
        divider();
        title("本难度", null);
        String[] labels = new String[Difficulty.count()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = (s.song.diffs[i].exists() ? "" : "+ ") + Gfx.diffName(Difficulty.byOrdinal(i));
        }
        int di = im.segmented("c-diff", CX, y, CW, 32f, labels, s.diff.ordinal());
        y += 42f;
        if ((v = text("c-charter", "谱师", d.charter)) != null) {
            s.mark();
            d.charter = v.trim();
            s.changed(false);
        }
        if ((v = text("c-const", "定数", d.constant)) != null) {
            s.mark();
            d.constant = v.trim().isEmpty() ? "1" : v.trim();
            s.changed(false);
        }
        label("迭代次数");
        g.text(String.valueOf(d.iterations), FX, y + 15f, 13, Gfx.INK1);
        y += 30f;
        caption("保存前编辑器会备份旧谱面，每备份一次 +1，也就是打开编辑器后第一次保存这张谱的时候。游戏不读这个数。");
        divider();
        tempo(s, d);
        divider();
        flow(s, d);
        divider();
        checks(s);
        if (di != s.diff.ordinal()) ed.switchDiff(Difficulty.byOrdinal(di));
    }

    /** The song list's preview window by beat (written to song.json at once, not with the chart; Kelvin 2026-10-21). */
    private void preview(Session s) {
        Library.Song so = s.song;
        float a = num("c-pvs", "预览起点", ed.pvBeat(false), "拍");
        if (!Float.isNaN(a)) ed.previewTo(a, Float.NaN);
        float b = num("c-pve", "预览终点", ed.pvBeat(true), "拍");
        if (!Float.isNaN(b)) ed.previewTo(Float.NaN, b);
        float bw = (CW - 16f) / 3f, now = ed.snap((float) s.msToBeat(ed.pb.pos()));
        if (im.button("pv-in", CX, y, bw, 30f, "起点设为播放头", Im.NORMAL, 12)) ed.previewTo(now, Float.NaN);
        if (im.button("pv-out", CX + bw + 8f, y, bw, 30f, "终点设为播放头", Im.NORMAL, 12)) ed.previewTo(Float.NaN, now);
        if (im.button("pv-play", CX + 2f * (bw + 8f), y, bw, 30f, "▶ 试听预览", Im.NORMAL, 12)) ed.listenPreview();
        y += 38f;
        boolean set = !Float.isNaN(so.previewStartMs) || !Float.isNaN(so.previewEndMs);
        if (set && im.button("pv-def", CX + CW - 76f, y, 76f, 24f, "恢复默认", Im.NORMAL, 12)
            && !s.lib.setPreview(so, Float.NaN, Float.NaN, null)) im.toast("song.json 写不进去");
        String c = set ? "已按拍写进歌曲文件夹的 song.json：改了 BPM 或偏移，保存后预览也跟着拍走。游戏的歌曲列表按这段试听。"
            : "默认：从整首歌 30% 处开始，放 20 秒。改了就按拍写进 song.json。";
        y += g.wrap(c + "也可以在时间轴的音频条上拖预览框的两条边（按住 Shift 不吸附）。起点可以在音乐开始之前（先静音），终点可以超过音乐结尾。",
            CX, y, set ? CW - 88f : CW, 12, Gfx.INK3) + 8f;
    }

    private void tempo(Session s, Doc d) {
        title("节奏 · 变速", d.bpms.size() + " 段");
        int cur = segRows(s, d.bpms, "seg", "BPM", true);
        float bw = CW - 112f;
        if (im.button("seg-add", CX, y, bw, 32f, "+ 在当前拍变速", Im.NORMAL, 13)) addSeg(s, d);
        String tl = tapBpm > 0f ? "♪ " + Im.fmt(Math.round(tapBpm * 10f) / 10f) : "♪ 敲拍测速";
        if (im.button("tap", CX + bw + 8f, y, 104f, 32f, tl, Im.NORMAL, 13)) tap();
        y += 40f;
        if (tapBpm > 0f) {
            g.text("敲了 " + taps.size() + " 下 · 约 " + Im.fmt(Math.round(tapBpm * 10f) / 10f) + " BPM", CX,
                y + 14f, 12, Gfx.INK2);
            if (im.button("tap-use", CX + CW - 104f, y, 104f, 28f, "用到当前段", Im.NORMAL, 12)) {
                s.mark();
                d.bpms.get(Math.min(cur, d.bpms.size() - 1)).bpm = Math.round(tapBpm * 10f) / 10f;
                s.changed(false);
                taps.clear();
                tapBpm = 0f;
            }
            y += 36f;
        }
        float off = num("c-off", "偏移", d.offsetMs, "ms");
        if (!Float.isNaN(off)) {
            s.mark();
            d.offsetMs = off;
            s.changed(false);
        }
        caption("时间仍以拍为单位，变速只改每拍多长");
    }

    /**
     * Rows of a {@code beat → bpm} list (the tempo, or the flow BPM); the first starts at beat 0 and,
     * with {@code keepFirst}, cannot be removed. @return the row in force at the playhead
     */
    private int segRows(Session s, ArrayList<Doc.Seg> list, String id, String label, boolean keepFirst) {
        int cur = 0;
        for (int i = 0; i < list.size(); i++) if (list.get(i).beat <= ed.beat) cur = i;
        int remove = -1;
        for (int i = 0; i < list.size(); i++) {
            Doc.Seg sg = list.get(i);
            boolean on = i == cur && list.size() > 1;
            g.box(CX, y, CW, 38f, 6f, on ? Gfx.ITEM_ON : Gfx.ITEM, on ? Gfx.SEL_LINE : Gfx.ITEM_LINE);
            g.text("#" + (i + 1), CX + 12f, y + 19f, 12, Gfx.INK3);
            g.text("从拍", CX + 40f, y + 19f, 12, Gfx.INK2);
            if (i == 0) {
                g.box(CX + 74f, y + 5f, 86f, 28f, 5f, Gfx.FIELD, Gfx.BTN_LINE);
                g.text("0", CX + 84f, y + 19f, 13, Gfx.INK3);
            } else {
                float b = im.num(new Im.Pair(id + "-b", i), CX + 74f, y + 5f, 86f, 28f, sg.beat, "");
                if (!Float.isNaN(b)) setSegBeat(s, list, sg, b);
            }
            g.text(label, CX + 172f, y + 19f, 12, Gfx.INK2);
            float bpm = im.num(new Im.Pair(id + "-v", i), CX + 206f, y + 5f, 84f, 28f, sg.bpm, "");
            if (!Float.isNaN(bpm)) {
                if (bpm > 0f && bpm < 10000f) {
                    s.mark();
                    sg.bpm = bpm;
                    s.changed(false);
                } else im.toast("BPM 要大于 0");
            }
            if ((i > 0 || !keepFirst)
                && im.button(new Im.Pair(id + "-x", i), CX + CW - 32f, y + 7f, 24f, 24f, "×", Im.GHOST, 14)) remove = i;
            y += 44f;
        }
        if (remove >= 0) {
            s.mark();
            list.remove(remove);
            if (!keepFirst && !list.isEmpty()) list.get(0).beat = 0f;
            s.changed(false);
        }
        return cur;
    }

    private void setSegBeat(Session s, ArrayList<Doc.Seg> list, Doc.Seg sg, float b) {
        if (!(b > 0f)) {
            im.toast("变速的拍要大于 0");
            return;
        }
        for (Doc.Seg o : list) {
            if (o != sg && Math.abs(o.beat - b) < 1e-4f) {
                im.toast("这一拍已经有变速了");
                return;
            }
        }
        s.mark();
        sg.beat = b;
        list.sort((p, q) -> Float.compare(p.beat, q.beat));
        s.changed(false);
    }

    /** 流速 BPM and 统一拍数 / 统一流速 (Kelvin 2026-10-15): a fast song need not fall fast. */
    private void flow(Session s, Doc d) {
        title("流速", d.flows.isEmpty() ? "跟拍号 BPM 一样" : d.flows.size() + " 段");
        int by = im.segmented("c-fall", CX, y, CW, 32f, FALL_BY, d.flowFall ? 1 : 0);
        y += 40f;
        if ((by == 1) != d.flowFall) {
            s.mark();
            int k = d.setFallBy(by == 1);
            s.changed(false);
            im.toast(FALL_BY[by] + "：改了 " + k + " 个音符的下落（可以撤销）");
        }
        segRows(s, d.flows, "flw", "流速", false);
        if (im.button("flw-add", CX, y, CW, 32f, d.flows.isEmpty() ? "+ 设流速 BPM" : "+ 在当前拍改流速", Im.NORMAL, 13)) {
            addFlow(s, d);
        }
        y += 40f;
        caption("统一流速：正常下落等按流速 BPM 的拍数算时间，比如 BPM 240、流速 120 时是 4 拍内 " + dist(Doc.SPAWN) + " → 0，"
            + "看起来和 120 BPM 一样快；改 BPM、流速或挪音符后自动对齐，长条尾巴也跟着变。统一拍数 = 按拍下落，BPM 越高越快。只影响画面，不影响判定。");
    }

    private void addFlow(Session s, Doc d) {
        float b = d.flows.isEmpty() ? 0f : ed.snap(ed.beat);
        if (!d.flows.isEmpty()) {
            if (!(b > 0f)) {
                im.toast("先把播放头移到要改流速的地方（第 0 拍之后）");
                return;
            }
            for (Doc.Seg o : d.flows) {
                if (Math.abs(o.beat - b) < 1e-4f) {
                    im.toast("这一拍已经改过流速了");
                    return;
                }
            }
        }
        s.mark();
        d.flows.add(new Doc.Seg(b, Math.round(d.flowAt(b) * 10f) / 10f));
        d.sortFlows();
        s.changed(false);
        im.toast(b == 0f ? "流速 BPM 先和拍号一样，改成想要的数就行" : "在第 " + Im.fmt(b) + " 拍改流速，改它的 BPM 就行");
    }

    private void addSeg(Session s, Doc d) {
        float b = ed.snap(ed.beat);
        if (!(b > 0f)) {
            im.toast("先把播放头移到要变速的地方（第 0 拍之后）");
            return;
        }
        for (Doc.Seg o : d.bpms) {
            if (Math.abs(o.beat - b) < 1e-4f) {
                im.toast("这一拍已经有变速了");
                return;
            }
        }
        s.mark();
        d.bpms.add(new Doc.Seg(b, d.bpmAt(b)));
        d.sortBpms();
        s.changed(false);
        im.toast("在第 " + Im.fmt(b) + " 拍加了变速，改它的 BPM 就行");
    }

    /** Tap tempo: the average interval of the recent taps (a pause of 2.5 s starts over). */
    private void tap() {
        long now = System.nanoTime();
        if (!taps.isEmpty() && now - taps.get(taps.size() - 1) > 2_500_000_000L) taps.clear();
        taps.add(now);
        while (taps.size() > 12) taps.remove(0);
        tapBpm = taps.size() >= 3 ? (float) (60e9 * (taps.size() - 1) / (taps.get(taps.size() - 1) - taps.get(0))) : 0f;
    }

    private void checks(Session s) {
        title("检查", "保存前自动检查");
        Checks c = ed.checks;
        for (int i = 0; i < c.items.size(); i++) {
            Checks.Item it = c.items.get(i);
            g.box(CX, y, CW, 36f, 6f, Gfx.ITEM, Gfx.ITEM_LINE);
            Color ic = it.level == Checks.OK ? Gfx.OK : it.level == Checks.WARN ? Gfx.SYNC
                : it.level == Checks.INFO ? Gfx.INK2 : Gfx.BAD;
            String icon = it.level == Checks.OK ? "✓" : it.level == Checks.WARN ? "⚠"
                : it.level == Checks.INFO ? "○" : "×";
            g.text(icon, CX + 16f, y + 18f, 13, ic, 1);
            boolean jump = !Float.isNaN(it.beat);
            g.text(g.fit(it.text, 13, CW - (jump ? 112f : 48f)), CX + 32f, y + 18f, 13, Gfx.INK1);
            if (jump
                && im.button(new Im.Pair("chk", i), CX + CW - 66f, y + 6f, 60f, 24f, "跳到 ›", Im.GHOST, 12)) ed.jump(it);
            y += 42f;
        }
        g.text(c.summary(), CX, y + 6f, 12, Gfx.INK3);
        y += 24f;
        if (s.loadNote != null) caption(s.loadNote);
    }

    // ================================================================== 音符

    private void noteTab() {
        Session s = ed.s;
        ArrayList<Doc.DNote> sel = s.selected();
        if (sel.isEmpty()) {
            noNotes(s);
            return;
        }
        if (sel.size() > 1) {
            manyNotes(s, sel);
            return;
        }
        Doc.DNote n = sel.get(0);
        title("类型", null);
        int ti = n.type.ordinal();
        int nt = im.segmented("n-type", CX, y, CW, 32f, TYPES, ti);
        if (nt != ti) {
            s.mark();
            setType(s, n, NoteType.of(nt));
            s.changed(false);
        }
        y += 40f;
        int li = n.line == Line.UPPER ? 0 : 1;
        boolean lineRow = EditorScreen.big;             // 写谱 layout: the note area's column is the line (2026-12-10)
        int nl = lineRow ? im.segmented("n-line", CX, y, 148f, 32f, LINES, li) : li;
        if (nl != li) {
            s.mark();
            n.line = nl == 0 ? Line.UPPER : Line.LOWER;
            s.changed(false);
        }
        Note gn = s.note(n);
        boolean sync = gn != null && gn.isSync();
        float sx = lineRow ? CX + 162f : CX;
        if (sync) {
            g.rect(sx, y + 11f, 10f, 10f, Gfx.SYNC);
            g.text("同拍 " + gn.syncSize() + " 键（sync）", sx + 16f, y + 16f, 12, Gfx.SYNC);
        }
        if (lineRow || sync) y += 40f;
        if (n.canFake()) fake(s, sel, n);
        if (Doc.carrier(n.type)) binding(s, n);
        divider();
        title("位置与时间", null);
        label(n.bound != 0 ? "位置 x" : "轨道");
        if (n.inLane()) {
            if (im.button("n-lane-l", FX, y, 30f, 30f, "‹", Im.GHOST, 16)) stepLane(s, n, -1);
            String v = im.field("n-lane", FX + 34f, y, FW - 68f, 30f,
                EditorScreen.posName(s.doc, n.lane, Doc.betweenable(n.type) ? n.frac : 0f), "id", true);
            if (im.button("n-lane-r", FX + FW - 30f, y, 30f, 30f, "›", Im.GHOST, 16)) stepLane(s, n, 1);
            if (v != null) setLane(s, sel, v);
        } else if (n.bound != 0) {
            String v = im.field("n-x", FX, y, FW - 64f, 30f, Doc.num(n.seaX), "x", true);
            if (im.button("n-unbind", FX + FW - 58f, y, 58f, 30f, "解绑", Im.GHOST, 13)) {
                s.mark();
                for (Doc.DNote x : sel) if (x.bound != 0) s.doc.unbind(x);
                s.changed(false);
            } else if (v != null) setX(s, sel, v);
        } else {
            g.text(n.spanned() ? "一段（不分轨道，长度和中点在下面）"
                : n.type == NoteType.TIDE_MINE ? "整条线（浪花水雷不分轨道）" : "整条线（浪花不分轨道）", FX + 10f, y + 15f, 13, Gfx.INK3);
        }
        y += 38f;
        if (n.canSpan()) span(s, sel, n);
        Doc.DNote host = s.doc.tideOf(n);
        if (host != null) {
            caption("绑在第 " + Im.fmt(host.judgement) + " 拍的" + (host.type == NoteType.TIDE_MINE ? "红色浪花上（强制严判，"
                + "只有共鸣或迷失）" : "浪花上") + "：落到浪花当时的高度，不分轨道，x 是离中轴多远。");
        }
        float j = num("n-j", "判定拍", n.judgement, "拍");
        if (!Float.isNaN(j) && j != n.judgement) {
            s.mark();
            n.retime(j - n.judgement);
            s.changed(false);
        }
        if (n.type == NoteType.TAP) {
            caption("水滴没有时长；改成水流后出现「时长 / 尾长」");
        } else if (n.type == NoteType.DRAG) {
            caption("Drag 没有时长：手指在它这一列就算接住");
        } else {
            float du = num("n-dur", "时长", n.duration, "拍");
            if (!Float.isNaN(du) && du != n.duration) setDuration(s, n, du);
            if (n.sustained()) {
                boolean mine = n.type == NoteType.MINE || n.type == NoteType.TIDE_MINE;
                float h = num("n-h", mine ? "红区长度" : "尾长", n.height,
                    "建议 " + Im.fmt(Math.round(s.doc.autoHeight(n))));
                if (!Float.isNaN(h) && h >= 0f) {
                    s.mark();
                    n.height = h;
                    n.autoH = s.doc.flowFall && Math.abs(h - s.doc.autoHeight(n)) < 1f ? h : Float.NaN;
                    s.changed(false);
                }
            }
            if (n.type == NoteType.MINE) {
                caption(n.duration > 0f
                    ? "轨道水雷：时长 = 封锁这条轨道多久；碰到判定线后底部不再动，红区长度可以用下面的「红区长度」事件随时改（只影响画面）"
                    : "时长 0 = 水雷；大于 0 = 轨道水雷（整段封锁这条轨道）");
            }
            else if (n.type == NoteType.UNIVERSAL) caption("时长 0 = 浪花；大于 0 = 潮汐");
            else if (n.type == NoteType.TIDE_MINE) {
                caption("时长 0 = 浪花水雷（在这条线的判定区里按下就算碰到）；大于 0 = 潮汐水雷（整段封锁这条线的判定区）");
            }
        }
        if (!n.type.inLane()) {
            float ws = num("n-wave", "波动速度", n.waveSpeed, "波/拍");
            if (Float.isFinite(ws) && ws != n.waveSpeed) {
                s.mark();
                n.waveSpeed = ws;
                s.changed(false);
            }
            caption("每拍移动几个波：0 = 不动，0.5 = 每拍半个波，负数往左。地上是波往旁边流，天上是珍珠串往旁边移（一个波 = 两颗珍珠）。只影响画面。");
        }
        divider();
        keyframes(s, sel);
        title("运动（只影响画面）", null);
        evGroup("n-move", "移动 Movement", Gfx.GND, n.move, n, CH_MOVE, 0f);
        evGroup("n-rot", "旋转 Rotation", Gfx.INK2, n.rot, n, CH_ROT, 0f);
        if (n.inLane()) {
            offsetX(s, sel, n);
            evGroup("n-offx-ev", "横移 OffsetX", Gfx.INK2, n.offEv, n, CH_OFFX, n.offsetX);
        } else if (n.slides()) {                                 // a 浪花 with a length slides its bar (game 8.16)
            caption("横移：这段浪花离「中点 x」往右挪多少（负数往左），可以让它从屏幕外滑进来；事件外回到中点。");
            evGroup("n-offx-ev", "横移 OffsetX", Gfx.INK2, n.offEv, n, CH_OFFX, n.offsetX);
        }
        pivot(s, sel, n);
        evGroup("n-alpha", "透明 Opacity", Gfx.INK2, n.alpha, n, CH_ALPHA, 1f);
        boolean redZone = n.type == NoteType.MINE || n.type == NoteType.TIDE_MINE;
        if (n.sustained()) evGroup("n-height", redZone ? "红区长度 Height" : "尾长 Height", Gfx.FX,
            n.heightEv, n, CH_HEIGHT, n.height);
        templates(s, sel);
        divider();
        stillLine(s, sel);
        divider();
        trail(s, n);
        divider();
        glitch(s, n.glitches, "n", n.judgement - 2f, n.judgement, "只影响画面，不影响判定。");
        divider();
        distortion(s, n.distortions, "n", n.judgement - 2f, n.judgement, NoteDistortion.DEFAULT_INTENSITY,
            "键平常不扭曲（0）；1 = 默认强度，2 = 两倍，最多 " + Im.fmt(NoteDistortion.MAX_INTENSITY) + "。");
        divider();
        actions();
    }

    private void noNotes(Session s) {
        title("没有选中音符", null);
        caption("用左边的工具在画面上点一下就能放音符；长的几种（水流、轨道水雷、潮汐、潮汐水雷）按住往远处拖出长度。"
            + "用「选择」点音符来编辑，在时间轴上拖动可以框选。");
        divider();
        title("新音符放在", null);
        int li = s.placeLine == Line.UPPER ? 0 : 1;
        int nl = im.segmented("p-line", CX, y, 160f, 32f, LINES, li);
        if (nl != li) s.placeLine = nl == 0 ? Line.UPPER : Line.LOWER;
        g.text("Tab 切换", CX + 172f, y + 16f, 12, Gfx.INK3);
        y += 40f;
        caption("新音符自带接近运动：2 拍内从 " + dist(Doc.SPAWN) + " 落到线上（和游戏默认一样）。");
    }

    private void manyNotes(Session s, ArrayList<Doc.DNote> sel) {
        title("已选 " + sel.size() + " 个音符", null);
        int[] c = new int[NoteType.count()];
        for (Doc.DNote n : sel) c[n.type.ordinal()]++;
        StringBuilder counts = new StringBuilder();
        for (int i = 0; i < c.length && i < TYPES.length; i++) {
            if (c[i] == 0) continue;
            if (counts.length() > 0) counts.append(" · ");
            counts.append(TYPES[i]).append(' ').append(c[i]);
        }
        g.text(counts.toString(), CX, y + 8f, 13, Gfx.INK2);
        y += 30f;
        y = manyEdit(s, sel, CX, y, CW);           // only 类型, 时长 and moving them (Kelvin 2026-12-19)
        float bw = (CW - 8f) * 0.5f;                // and the mirrors (Kelvin 2026-12-19 「还有上下镜像/左右镜像之类的」)
        if (im.button("m-mir", CX, y, bw, 30f, "左右镜像 ⇄", Im.NORMAL, 12)) ed.mirror();
        if (im.button("m-flip", CX + bw + 8f, y, bw, 30f, "上下镜像 ⇅", Im.NORMAL, 12)) ed.mirrorUpDown();
        y += 38f;
    }

    /**
     * 关键帧 (Kelvin 2026-12-04, {@link Keyframes}): the card that turns the keyframe marks on. Open, it lists the
     * first selected note's keyframes (a click jumps there) and edits the playhead's: the four values (a typed one
     * records a keyframe on every selected note), the easing of the span that starts there, and K.
     */
    private void keyframes(Session s, ArrayList<Doc.DNote> sel) {
        Keyframes kf = ed.kf;
        Doc.DNote n = sel.get(0);
        float[] ks = Keyframes.beats(n);
        if (ed.keyPage == KP_MORE) {                // the 关键帧 page is all of it: open, no fold (Kelvin 2026-12-19)
            kf.on = true;
            g.text("◆", CX + 6f, y + 12f, 12, Gfx.SYNC, 1);
            g.text("关键帧 · " + ks.length + " 个", CX + 20f, y + 12f, 13, Gfx.INK1);
            y += 30f;
        } else {
            keyframesFold(kf, ks);
        }
        if (!kf.on) {
            divider();
            return;
        }
        keyframesOpen(s, sel, n, kf, ks);
    }

    /** The 关键帧 row that opens and shuts the card, elsewhere than the key's own 关键帧 page. */
    private void keyframesFold(Keyframes kf, float[] ks) {
        boolean hv = im.hover(CX, y, CW, 36f);
        if (hv) im.cursor(Cursor.SystemCursor.Hand);
        g.box(CX, y, CW, 36f, 6f, kf.on ? Gfx.ITEM_ON : Gfx.ITEM,
            kf.on ? Gfx.SYNC : hv ? Gfx.SEL_LINE : Gfx.ITEM_LINE);
        g.text("◆", CX + 14f, y + 18f, 12, Gfx.SYNC, 1);
        g.text("关键帧 Keyframes", CX + 28f, y + 18f, 13, Gfx.INK1);
        g.text(ks.length + (kf.on ? " 个 ▼" : " 个 ›"), CX + CW - 12f, y + 18f, 12, Gfx.INK3, 2);
        if (im.click("n-kf", CX, y, CW, 36f)) kf.on = !kf.on;
        y += 42f;
    }

    /** The open 关键帧 card: how it works, the keyed beats, the values at the playhead. */
    private void keyframesOpen(Session s, ArrayList<Doc.DNote> sel, Doc.DNote n, Keyframes kf, float[] ks) {
        caption("按 K 在播放头记一个关键帧；走到别的拍，拖预览里的 ◆（位置、横移）和 ○（旋转），或改下面的数，就又记一个。"
            + "两个关键帧之间自动过渡，最后一个之后回到平常的样子。");
        float b = kf.beat();
        for (int i = 0; i < ks.length; i++) {
            boolean here = Math.abs(ks[i] - b) < 0.002f;
            g.box(CX + 2f, y, CW - 4f, 28f, 5f, here ? Gfx.ITEM_ON : Gfx.FIELD, here ? Gfx.SYNC : Gfx.ITEM_LINE);
            StringBuilder t = new StringBuilder(Keyframes.pill(i)).append("  ").append(Im.fmt(ks[i])).append(" 拍");
            for (int ch = 0; ch < Keyframes.CHANNELS; ch++) {
                if (!Keyframes.keyed(Keyframes.list(n, ch), ks[i])) continue;
                float v = Math.round(Keyframes.valueAt(n, ch, ks[i]) * 100f) / 100f;
                t.append("   ").append(Keyframes.NAMES[ch]).append(' ').append(Im.fmt(v));
            }
            g.text(g.fit(t.toString(), 12, CW - 24f), CX + 12f, y + 14f, 12, here ? Gfx.INK1 : Gfx.INK2);
            if (im.click(new Im.Pair("n-kf-r", i), CX + 2f, y, CW - 4f, 28f)) ed.seekBeat(ks[i]);
            y += 32f;
        }
        g.text("播放头（第 " + Im.fmt(b) + " 拍）的值，改了就记在这一拍", CX, y + 7f, 11, Gfx.INK3);
        y += 18f;
        float w4 = (CW - 24f) / 4f;
        for (int ch = 0; ch < Keyframes.CHANNELS; ch++) {
            if (!Keyframes.applies(n, ch)) continue;
            float v = im.num(new Im.Pair("n-kf-v", ch), CX + ch * (w4 + 8f), y, w4, 30f,
                Math.round(Keyframes.valueAt(n, ch, b) * 100f) / 100f, Keyframes.NAMES[ch]);
            if (Float.isNaN(v)) continue;
            if (ch == Keyframes.ALPHA) v = clamp(v, 0f, 1f);
            s.mark();
            for (Doc.DNote m : sel) if (Keyframes.applies(m, ch)) Keyframes.set(m, ch, b, v);
            s.changed(false);
        }
        y += 38f;
        float ease = Keyframes.easeAt(n, b);
        if (!Float.isNaN(ease)) {
            g.text("从这个关键帧到下一个，这一段怎么走（最右边自己填指数，1 = 匀速）", CX, y + 7f, 11, Gfx.INK3);
            y += 18f;
            float w6 = (CW - 40f) / 6f, pick = Float.NaN;
            for (int i = 0; i < Keyframes.EASES.length; i++) {
                boolean cur = Math.abs(ease - Keyframes.EASES[i]) < 1e-3f;
                if (im.button(new Im.Pair("n-kf-e", i), CX + i * (w6 + 8f), y, w6, 30f, Keyframes.EASE_NAMES[i],
                    cur ? Im.ON : Im.NORMAL, 11)) pick = Keyframes.EASES[i];
            }
            float ex = im.num("n-kf-ex", CX + 5f * (w6 + 8f), y, w6, 30f, ease, "");
            if (ex > 0f) pick = ex;
            else if (!Float.isNaN(ex)) im.toast("指数要大于 0");
            y += 38f;
            if (!Float.isNaN(pick)) {
                s.mark();
                for (Doc.DNote m : sel) Keyframes.setEase(m, b, pick);
                s.changed(false);
            }
        }
        boolean there = kf.atKey();
        if (im.button("n-kf-k", CX, y, CW, 30f, there ? "◆− 删除播放头的关键帧（K）" : "◇+ 在播放头记关键帧（K）",
            there ? Im.NORMAL : Im.PRIMARY, 13)) kf.toggle();
        y += 40f;
        divider();
    }

    /** The 不跟判定线 range being typed, NaN = the selection's default; reset when the selection changes. */
    private float stillFrom = Float.NaN, stillTo = Float.NaN;
    private String stillFor = "";

    /**
     * 不跟判定线 (Kelvin 2026-11-03): over a range of beats the selected keys keep still while their line moves,
     * by added movement events ({@link Doc#holdStill}). The range starts as the selection's earliest fall and its
     * last judgement.
     */
    private void stillLine(Session s, List<Doc.DNote> sel) {
        String key = sel.size() + ":" + sel.get(0).uid + ":" + sel.get(sel.size() - 1).uid;
        if (!key.equals(stillFor)) {
            stillFor = key;
            stillFrom = stillTo = Float.NaN;
        }
        float a = Float.POSITIVE_INFINITY, b = Float.NEGATIVE_INFINITY;
        for (Doc.DNote n : sel) {
            float first = n.judgement - Note.DEFAULT_APPROACH_BEATS;
            if (!n.move.isEmpty()) {
                first = Float.POSITIVE_INFINITY;
                for (Doc.Ev e : n.move) first = Math.min(first, e.start);
            }
            a = Math.min(a, first);
            b = Math.max(b, n.judgement);
        }
        if (!Float.isNaN(stillFrom)) a = stillFrom;
        if (!Float.isNaN(stillTo)) b = stillTo;
        title("不跟判定线", null);
        caption("这段时间里选中的键不跟着判定线上下动，判定线按「从」那一拍的位置算（自动加抵消用的运动事件，可以撤销）。");
        float v = num("st-from", "从", a, "拍");
        if (!Float.isNaN(v)) {
            stillFrom = v;
            stillTo = b;
        }
        v = num("st-to", "到", b, "拍");
        if (!Float.isNaN(v)) {
            stillTo = v;
            stillFrom = a;
        }
        if (im.button("st-go", CX, y, CW, 34f, "抵消判定线运动（" + sel.size() + " 个键）", Im.NORMAL)) {
            if (!(b > a)) {
                im.toast("「到」要比「从」晚");
            } else {
                s.mark();
                int[] r = s.doc.holdStill(sel, a, b);
                s.changed(false);
                im.toast(r[0] == 0 ? "这段时间判定线没有动，键不用改"
                    : "已抵消 " + r[0] + " 个键" + (r[1] > 0 ? "（" + r[1] + " 个按公转半径 / 角度走的没改）" : ""));
            }
        }
        y += 46f;
    }

    private void setType(Session s, Doc.DNote n, NoteType t) {
        if (t == NoteType.TAP || t == NoteType.DRAG) {
            n.duration = 0f;
            n.heightEv.clear();
        }
        if (t == NoteType.HOLD && n.duration <= 0f) {
            n.duration = 1f;
            s.doc.setAutoTail(n);
        }
        if (t.inLane() && s.doc.lane(n.lane) == null) n.lane = s.doc.lanes.get(s.doc.lanes.size() / 2).id;
        if (!Doc.betweenable(t)) n.frac = 0f;                       // a 浪花 / 浪花水雷 is in no lane
        if (!Doc.bindable(t)) n.bound = 0;                          // only a 水滴, 水流 or Drag can be bound
        n.type = t;
    }

    private void setX(Session s, ArrayList<Doc.DNote> sel, String v) {
        float x;
        try {
            x = Float.parseFloat(v.trim());
        } catch (NumberFormatException e) {
            im.toast("x 要填数字，比如 -300");
            return;
        }
        if (!Float.isFinite(x)) return;
        s.mark();
        for (Doc.DNote n : sel) if (n.bound != 0) n.seaX = x;
        s.changed(false);
    }

    private void setLane(Session s, ArrayList<Doc.DNote> sel, String v) {
        float pos;
        try {
            pos = EditorScreen.laneRaw(Float.parseFloat(v.trim()));   // shown as -3.5 … 3.5 (Kelvin 2026-12-10)
        } catch (NumberFormatException e) {
            im.toast("轨道要填编号，比如 -0.5 或 1.5（整数是两条轨道之间的线）");
            return;
        }
        boolean drags = true;
        for (Doc.DNote n : sel) drags &= !n.inLane() || Doc.betweenable(n.type);
        // a decimal, or 0 with no lane 0 (the centre line): keys between two lanes (水雷 too since 8.26)
        if (pos != Math.rint(pos) || (pos == 0f && s.doc.lane(0) == null && drags)) {
            setBetween(s, sel, pos, drags);
            return;
        }
        int id = (int) pos;
        if (id == 0 && s.doc.lane(0) == null) {
            im.toast("没有 0 号轨道（可以在「场地」页插入）");
            return;
        }
        if (s.doc.lane(id) == null && s.doc.laneCount > 0) {
            im.toast("有限轨（" + s.doc.laneCount + " 条）里没有 " + EditorScreen.laneName(id));
            return;
        }
        s.mark();
        if (s.doc.lane(id) == null) {
            s.doc.ensureLane(id);
            im.toast("已加轨道 " + EditorScreen.laneName(id));
        }
        for (Doc.DNote n : sel) {
            if (!n.inLane()) continue;
            n.lane = id;
            n.frac = 0f;
        }
        s.changed(false);
    }

    /**
     * Puts the selected keys between two lanes: {@code pos} as the file writes it, a decimal between two lane ids
     * (2.5 = the border of lanes 2 and 3; 0 with no lane 0 = the centre line).
     */
    private void setBetween(Session s, ArrayList<Doc.DNote> sel, float pos, boolean drags) {
        Doc d = s.doc;
        if (!drags) {
            im.toast("这种音符不能放在两条轨道之间（小数轨道）");
            return;
        }
        int i = -1;
        while (i + 1 < d.lanes.size() && d.lanes.get(i + 1).id <= pos) i++;
        if (i < 0 || i + 1 >= d.lanes.size()) {
            im.toast("小数轨道要落在两条轨道之间");
            return;
        }
        int lo = d.lanes.get(i).id, hi = d.lanes.get(i + 1).id;
        s.mark();
        for (Doc.DNote n : sel) {
            if (!n.inLane()) continue;
            n.lane = lo;
            n.frac = (pos - lo) / (hi - lo);
        }
        s.changed(false);
    }

    /**
     * Moves the selected lane notes one 轨道 step left / right, {@code n} to the next place a placed key could take
     * ({@link EditorScreen#snapSpot}) and the rest with it; past the edge adds a lane when lanes are unlimited.
     */
    private void stepLane(Session s, Doc.DNote n, int dir) {
        Doc d = s.doc;
        int[] cols = new int[d.lanes.size()];
        for (int i = 0; i < cols.length; i++) cols[i] = d.lanes.get(i).id;
        int from = EditorScreen.spotOf(cols, n);
        if (from < 0) return;
        int st = Doc.betweenable(n.type) ? ed.laneStep() : EditorScreen.SPOTS;
        int g = ed.snapSpot(cols, from, n.type);
        int to = dir > 0 ? (g > from ? g : ed.snapSpot(cols, g + st, n.type))
            : (g < from ? g : ed.snapSpot(cols, g - st, n.type));
        if (to == from) {                                     // at the edge: a new lane there (unlimited lanes)
            if (d.laneCount > 0 || d.lanes.isEmpty()) return;
            int id = dir < 0 ? d.lanes.get(0).id - 1 : d.lanes.get(d.lanes.size() - 1).id + 1;
            if (id == 0) id = dir;
            setLane(s, s.selected(), EditorScreen.laneName(id));   // the field's numbering (-3.5 … 3.5)
            return;
        }
        ArrayList<Integer> starts = new ArrayList<>();
        ArrayList<Doc.DNote> sel = s.selected();
        for (Doc.DNote m : sel) starts.add(EditorScreen.spotOf(cols, m));
        int dl = to - from, last = (cols.length - 1) * EditorScreen.SPOTS;
        for (int q : starts) {
            if (q < 0) continue;
            dl = Math.max(dl, -q);
            dl = Math.min(dl, last - q);
        }
        if (dl == 0) return;
        s.mark();
        for (int k = 0; k < sel.size(); k++) {
            if (starts.get(k) >= 0) EditorScreen.putAt(cols, sel.get(k), starts.get(k) + dl);
        }
        s.changed(false);
    }

    private void setDuration(Session s, Doc.DNote n, float du) {
        if (du < 0f) {
            im.toast("时长不能小于 0");
            return;
        }
        s.mark();
        lengthen(s, n, du);
        s.changed(false);
    }

    /** Gives {@code n} length {@code du} (no undo step of its own); a Drag has none. */
    private void lengthen(Session s, Doc.DNote n, float du) {
        if (n.type == NoteType.DRAG) return;
        // a 水流 has a length: 0 makes it a 水滴, a 水滴 given one becomes a 水流 (Kelvin 2026-12-19)
        if (n.type == NoteType.HOLD && du == 0f) {
            setType(s, n, NoteType.TAP);
        } else if (n.type == NoteType.TAP) {
            n.duration = du;
            setType(s, n, NoteType.HOLD);
            s.doc.setAutoTail(n);
        } else {
            boolean auto = s.doc.autoTail(n) || !n.sustained();     // a 浪花 / 水雷 given a length: its tail too
            n.duration = du;
            if (auto) s.doc.setAutoTail(n);
        }
    }

    /**
     * What several picked notes can change together (Kelvin 2026-12-19 「多选的时候，只能改这几个：1. 按键种类 2. 时长
     * 3. 时间/位置上整体平移」), on a computer's 音符 page and in a phone's 多选 window: 类型, 时长 and a move in beats
     * and in lanes, each one undo step. A field is blank where the picked notes differ. @return the y under it.
     */
    float manyEdit(Session s, ArrayList<Doc.DNote> sel, float x, float yy, float w) {
        int same = sel.get(0).type.ordinal();
        float du = sel.get(0).duration;
        Doc.DNote lane = null;
        for (Doc.DNote n : sel) {
            if (n.type.ordinal() != same) same = -1;
            if (n.duration != du) du = Float.NaN;
            if (lane == null && n.inLane()) lane = n;
        }
        float lw = 40f, fw = w - lw;
        g.text("类型", x, yy + 15f, 13, Gfx.INK2);
        int nt = im.dropdown("m-type", x + lw, yy, fw, 30f, same >= 0 ? TYPES[same] : "（不一样）", TYPES, same);
        if (nt != same && nt >= 0) {
            s.mark();
            for (Doc.DNote n : sel) setType(s, n, NoteType.of(nt));
            s.changed(false);
            im.toast("已把 " + sel.size() + " 个音符改成「" + TYPES[nt] + "」（可以撤销）");
        }
        yy += 36f;
        g.text("时长", x, yy + 15f, 13, Gfx.INK2);
        float d = im.num("m-dur", x + lw, yy, fw, 30f, du, "拍");
        if (!Float.isNaN(d) && d != du) {
            if (d < 0f) {
                im.toast("时长不能小于 0");
            } else {
                s.mark();
                for (Doc.DNote n : sel) lengthen(s, n, d);
                s.changed(false);
            }
        }
        yy += 36f;
        g.text("平移", x, yy + 15f, 13, Gfx.INK2);
        float bw = lane != null ? (fw - 8f) * 0.5f : fw;
        float sh = im.num("m-shift", x + lw, yy, bw, 30f, 0f, "拍");
        if (!Float.isNaN(sh) && sh != 0f) {
            s.mark();
            for (Doc.DNote n : sel) n.shift(sh);
            s.changed(false);
        }
        if (lane != null) {                         // a lane (or a snap step) to either side, all together
            float lx = x + lw + bw + 8f, hw = (bw - 4f) * 0.5f;
            if (im.button("m-lane-l", lx, yy, hw, 30f, "‹ 轨道", Im.NORMAL, 12)) stepLane(s, lane, -1);
            if (im.button("m-lane-r", lx + hw + 4f, yy, hw, 30f, "轨道 ›", Im.NORMAL, 12)) stepLane(s, lane, 1);
        }
        return yy + 36f;
    }

    private void templates(Session s, ArrayList<Doc.DNote> sel) {
        if (im.button("n-fall", CX, y, 128f, 32f, "正常下落  D", Im.NORMAL, 13)) applyTemplate(s, sel, 0);
        int tp = im.dropdown("n-tpl", CX + 136f, y, CW - 136f, 32f, "更多快捷运动", TEMPLATES, -1);
        y += 40f;
        caption(s.doc.flowFall ? "正常下落 = 流速 BPM 的 2 拍内从 " + dist(Doc.SPAWN) + " 落到判定线（统一流速，换掉移动事件）"
            : "正常下落 = 2 拍内从 " + dist(Doc.SPAWN) + " 落到判定线（换掉移动事件）");
        if (tp >= 0) applyTemplate(s, sel, tp);
        title("判定线抖动  J", "Shift+J 换档");
        shakeRow();
        caption("在选中的键那几拍把它们所在的线整条顶一下再弹回来（天线往上、地线往下，绑定的键算浪花那条线），一步撤销。"
            + "数字是幅度（屏幕高 1200）。");
    }

    /**
     * 判定线抖动 (Kelvin 2026-12-13): a button per level, doing what J does ({@link EditorScreen#shake}) at that level;
     * the level last used is lit, and J uses it.
     */
    private void shakeRow() {
        int n = LineShake.NAMES.length;
        float bw = (CW - 6f * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            if (im.button(new Im.Pair("shake", i), CX + i * (bw + 6f), y, bw, 30f, LineShake.label(i),
                i == ed.shakeLevel ? Im.ON : Im.NORMAL, 12)) ed.shake(i);
        }
        y += 38f;
    }

    /** The 场地 page's 判定线抖动 card: {@link #shakeRow} at the playhead on the lines shown. */
    private void shakeCard() {
        title("判定线抖动  J", "Shift+J 换档");
        shakeRow();
        caption("点一档 = 在播放头这一拍把事件区显示的天线 / 地线整条顶一下再弹回来（天线往上、地线往下）；事件区上面点亮了"
            + "某条轨道，就只抖那条轨道那一段。亮着的那档是 J 用的。选中键时 = 在这些键那几拍抖它们所在的线。播放时也能按 J "
            + "跟着音乐打（吸附到拍数格）。数字是幅度（屏幕高 1200）：轻、中、重 0.42 拍回来，重音 0.8 拍内回弹两下。"
            + "和原来的事件拼在一起，只改抖动那一小段；已经有抖动的地方会叠上去（按错了 Ctrl+Z）。");
    }

    /** @return a distance for a label: at most 2 decimals, no trailing zeros (1080, 1555.56). */
    private static String dist(float v) {
        return String.format(java.util.Locale.ROOT, "%.2f", v).replaceAll("\\.?0+$", "");
    }

    /** Applies quick motion {@code tp} (an index of {@link #TEMPLATES}) to {@code sel} as one undo step. */
    void applyTemplate(Session s, List<Doc.DNote> sel, int tp) {
        if (sel.isEmpty()) return;
        s.mark();
        for (Doc.DNote n : sel) {
            switch (tp) {
                case 0: n.approach(2f, Doc.SPAWN, 1f); break;
                case 1: n.approach(1f, Doc.SPAWN, 1f); break;
                case 2: n.approach(4f, Doc.SPAWN, 1f); break;
                case 3: n.approach(2f, FAST_SLOW, 0.5f); break;
                case 4: n.approach(2f, Doc.SPAWN, 2f); break;
                case 5: {
                    float from = n.judgement - 2f;
                    for (Doc.Ev e : n.move) from = Math.min(from, e.start);
                    n.alpha.clear();
                    Doc.Ev fade = new Doc.Ev(from, from + (n.judgement - from) * 0.5f, 0f, 1f, 1f);
                    n.alpha.add(fade);
                    break;
                }
                default:
                    n.move.clear();
                    n.appearance = n.judgement;
            }
            if (tp <= 4) s.doc.linkFlow(n);
        }
        s.changed(false);
        String t = TEMPLATES[tp];
        im.toast("已套用" + t.substring(0, t.indexOf('：')) + "（" + sel.size() + " 个音符）");
    }

    /**
     * 浪花长度 (game 8.16, Kelvin 2026-12-02: 「4个轨道长的红色浪花判定线」): a bar that long about its middle x; none
     * written shows as the default 3840 (across the screen), and 0 is a 浪花 of no length (game §8.69, Kelvin
     * 2026-12-12: 「浪花默认长度为3840，不要那个0了，0长度浪花可以被允许」). Applies to every selected 浪花 / 潮汐 and
     * their mines; only changes the picture.
     */
    private void span(Session s, List<Doc.DNote> sel, Doc.DNote n) {
        float shown = n.spanned() ? n.spanW : Doc.DNote.DEFAULT_SPAN;
        float w = num("n-span-w", "长度", shown, n.spanned() ? "一段" : "默认 = 整条线");
        if (Float.isFinite(w) && w >= 0f && w != shown) {
            s.mark();
            for (Doc.DNote x : sel) if (x.canSpan()) x.spanW = w;
            s.changed(false);
        }
        if (n.spanned()) {
            float cx = num("n-span-x", "中点 x", n.spanX, "离中轴");
            if (Float.isFinite(cx) && cx != n.spanX) {
                s.mark();
                for (Doc.DNote x : sel) if (x.canSpan()) x.spanX = cx;
                s.changed(false);
            }
        }
        if (n.spanned() && im.button("n-span-def", CX, y, 120f, 28f, "回到默认长度", Im.GHOST, 12)) {
            s.mark();
            for (Doc.DNote x : sel) if (x.canSpan()) x.spanW = Doc.DNote.NO_SPAN;
            s.changed(false);
        }
        if (n.spanned()) y += 36f;
        caption("默认 3840 = 横贯整个画面（不写进文件）；改了就只画这么长（一条轨道 240），中点在 x（离中轴多远，向右为正），"
            + "旋转绕这段的中点；0 = 0 长度（不画、照常判定）。只影响画面，判定照旧整条线。");
    }

    /** 假键 (game 7.167 / 7.169): a key that is only drawn; applies to every selected note that can be one. */
    private void fake(Session s, List<Doc.DNote> sel, Doc.DNote n) {
        g.text("假键 fake（只显示到判定时刻，不判定、不计分、不响）", CX, y + 12f, 12, Gfx.INK3);
        boolean t = im.toggle("n-fake", CX + CW, y + 12f, n.fake);
        if (t != n.fake) {
            s.mark();
            for (Doc.DNote x : sel) if (x.canFake()) x.fake = t;
            s.changed(false);
        }
        y += 30f;
    }

    /**
     * 绑定按键 (Kelvin 2026-11-28: 「所有的浪花都带一个"绑定按键"的参数」): the keys bound to this 浪花 land on it,
     * wherever it is then, in no lane.
     */
    private void binding(Session s, Doc.DNote n) {
        ArrayList<Doc.DNote> keys = s.doc.boundTo(n);
        boolean on = ed.bindUid == n.uid;
        g.text("绑定按键 " + keys.size() + " 个（键落在这条浪花上，不分轨道）", CX, y + 12f, 12, Gfx.INK3);
        y += 28f;
        if (n.type == NoteType.TIDE_MINE) {
            caption(keys.isEmpty() ? "红色浪花绑了键就是强制严判的判定线：键只有共鸣或迷失，它自己不再是水雷。"
                : "强制严判的判定线：绑定的键只有共鸣或迷失；它自己不是水雷，按到不扣分。");
        }
        if (im.button("n-bind", CX, y, 196f, 30f, on ? "结束绑定  Esc" : "在预览里点键来绑定", on ? Im.ON : Im.NORMAL,
            13)) {
            ed.bindUid = on ? 0 : n.uid;
        }
        if (!keys.isEmpty() && im.button("n-unbind-all", CX + 204f, y, 96f, 30f, "全部解绑", Im.GHOST, 13)) {
            s.mark();
            for (Doc.DNote k : keys) s.doc.unbind(k);
            s.changed(false);
        }
        y += 38f;
    }

    /** 拖拽残影: one or more segments, each with its own window (§6.8). */
    private void trail(Session s, Doc.DNote n) {
        g.text("拖拽残影 trail", CX, y + 12f, 12, Gfx.INK3);
        boolean on = !n.trails.isEmpty();
        boolean t = im.toggle("n-trail", CX + CW, y + 12f, on);
        if (t != on) {
            s.mark();
            n.trails.clear();
            if (t) n.trails.add(new Doc.DTrail());
            s.changed(false);
        }
        y += 34f;
        if (!on) return;
        for (int k = 0; k < n.trails.size(); k++) {
            if (n.trails.size() > 1 && segHeader("t-del", k)) {
                s.mark();
                n.trails.remove(k);
                s.changed(false);
                return;
            }
            trailSeg(s, n, k);
        }
        if (im.button("t-add", CX, y, 160f, 30f, "+ 加一段残影", Im.GHOST, 12)) {
            s.mark();
            Doc.DTrail nt = n.trails.get(n.trails.size() - 1).copy();
            nt.from = nextStart(nt.to);
            nt.to = nt.from + 2f;
            n.trails.add(nt);
            s.changed(false);
        }
        y += 38f;
        caption("残影数 = 长度 × 密度（每段最多 " + NoteTrail.MAX_TRAIL_COPIES + " 个）；范围空着 = 不限。分成几段时，每段只在自己的范围里出现，段和段之间没有残影。");
    }

    private void trailSeg(Session s, Doc.DNote n, int k) {
        Doc.DTrail tr = n.trails.get(k);
        float w2 = (FW - 8f) / 2f;
        label("长度/密度");
        float a = im.num(new Im.Pair("t-len", k), FX, y, w2, 30f, tr.length, "拍");
        float b = im.num(new Im.Pair("t-den", k), FX + w2 + 8f, y, w2, 30f, tr.density, "/拍");
        y += 38f;
        label("透明/衰减");
        float c = im.num(new Im.Pair("t-a", k), FX, y, w2, 30f, tr.alpha, "");
        float f = im.num(new Im.Pair("t-f", k), FX + w2 + 8f, y, w2, 30f, tr.fade, "");
        y += 38f;
        label("模式");
        int m = im.segmented(new Im.Pair("t-mode", k), FX, y, FW, 30f, new String[]{"沿路径 path", "同高 level"},
            tr.level ? 1 : 0);
        y += 38f;
        label("范围");
        String fs = im.field(new Im.Pair("t-from", k), FX, y, w2, 30f,
            Float.isNaN(tr.from) ? "" : Im.fmt(tr.from), "从", true);
        String ts = im.field(new Im.Pair("t-to", k), FX + w2 + 8f, y, w2, 30f,
            Float.isNaN(tr.to) ? "" : Im.fmt(tr.to), "到", true);
        y += 38f;
        Doc.DTrail nt = tr.copy();
        boolean ch = false;
        if (!Float.isNaN(a) && a >= 0f) {
            nt.length = a;
            ch = true;
        }
        if (!Float.isNaN(b) && b > 0f) {
            nt.density = b;
            ch = true;
        }
        if (!Float.isNaN(c)) {
            nt.alpha = clamp(c, 0f, 1f);
            ch = true;
        }
        if (!Float.isNaN(f)) {
            nt.fade = clamp(f, NoteTrail.MIN_FADE, NoteTrail.MAX_FADE);
            ch = true;
        }
        if (m != (tr.level ? 1 : 0)) {
            nt.level = m == 1;
            ch = true;
        }
        if (fs != null) {
            nt.from = parseOrNaN(fs);
            ch = true;
        }
        if (ts != null) {
            nt.to = parseOrNaN(ts);
            ch = true;
        }
        if (!ch) return;
        if (nt.from > nt.to) { // the game swaps them too
            float x = nt.from;
            nt.from = nt.to;
            nt.to = x;
        }
        s.mark();
        n.trails.set(k, nt);
        s.changed(false);
    }

    /**
     * 故障: the glitch segments of a note or a veil (§6.9, visual only). {@code p} keeps the widget ids apart,
     * {@code from}/{@code to} is the window of the first segment and {@code lead} starts the caption.
     */
    private void glitch(Session s, List<Doc.DGlitch> list, String p, float from, float to, String lead) {
        g.text("故障 glitch", CX, y + 12f, 12, Gfx.INK3);
        boolean on = !list.isEmpty();
        boolean t = im.toggle(p + "-glitch", CX + CW, y + 12f, on);
        if (t != on) {
            s.mark();
            list.clear();
            if (t) {
                Doc.DGlitch x = new Doc.DGlitch();
                x.from = from;
                x.to = to;
                list.add(x);
            }
            s.changed(false);
        }
        y += 34f;
        if (!on) return;
        for (int k = 0; k < list.size(); k++) {
            if (list.size() > 1 && segHeader(p + "g-del", k)) {
                s.mark();
                list.remove(k);
                s.changed(false);
                return;
            }
            glitchSeg(s, list, p, k);
        }
        if (im.button(p + "g-add", CX, y, 160f, 30f, "+ 加一段故障", Im.GHOST, 12)) {
            s.mark();
            Doc.DGlitch x = list.get(list.size() - 1).copy();
            x.from = nextStart(x.to);
            x.to = x.from + 2f;
            list.add(x);
            sortGlitches(list);
            s.changed(false);
        }
        y += 38f;
        caption(lead + "强度 0–1，填了「结束」就从开始强度渐变过去（指数 = 缓动）；速度 = 每拍换几次花样（0 = 不换）；"
            + "色散 / 错位 / 闪断是比重 0–2。两段重叠时，后开始的那段起作用；开了「减少闪烁」没有闪断，花样换得慢一半。");
    }

    private void glitchSeg(Session s, List<Doc.DGlitch> list, String p, int k) {
        Doc.DGlitch x = list.get(k);
        float w2 = (FW - 8f) / 2f, w3 = (FW - 16f) / 3f;
        label("范围");
        String fs = im.field(new Im.Pair(p + "g-from", k), FX, y, w2, 30f,
            Float.isNaN(x.from) ? "" : Im.fmt(x.from), "从", true);
        String ts = im.field(new Im.Pair(p + "g-to", k), FX + w2 + 8f, y, w2, 30f,
            Float.isNaN(x.to) ? "" : Im.fmt(x.to), "到", true);
        y += 38f;
        label("强度");
        float i0 = im.num(new Im.Pair(p + "g-i0", k), FX, y, w2, 30f, x.intensity, "开始");
        String i1 = im.field(new Im.Pair(p + "g-i1", k), FX + w2 + 8f, y, w2, 30f,
            Float.isNaN(x.intensityEnd) ? "" : Im.fmt(x.intensityEnd), "结束", true);
        y += 38f;
        label("缓动/速度");
        float ex = im.num(new Im.Pair(p + "g-ex", k), FX, y, w2, 30f, x.exponent, "指数");
        float ra = im.num(new Im.Pair(p + "g-ra", k), FX + w2 + 8f, y, w2, 30f, x.rate, "次/拍");
        y += 38f;
        label("比重");
        float sp = im.num(new Im.Pair(p + "g-sp", k), FX, y, w3, 30f, x.split, "色散");
        float sl = im.num(new Im.Pair(p + "g-sl", k), FX + w3 + 8f, y, w3, 30f, x.slice, "错位");
        float fl = im.num(new Im.Pair(p + "g-fl", k), FX + 2f * (w3 + 8f), y, w3, 30f, x.flicker, "闪断");
        y += 38f;
        Doc.DGlitch nx = x.copy();
        boolean ch = false;
        if (fs != null) {
            nx.from = parseOrNaN(fs);
            ch = true;
        }
        if (ts != null) {
            nx.to = parseOrNaN(ts);
            ch = true;
        }
        if (!Float.isNaN(i0)) {
            nx.intensity = clamp(i0, 0f, 1f);
            ch = true;
        }
        if (i1 != null) {
            float v = parseOrNaN(i1);
            nx.intensityEnd = Float.isNaN(v) ? Float.NaN : clamp(v, 0f, 1f);
            ch = true;
        }
        if (!Float.isNaN(ex)) {
            nx.exponent = clamp(ex, NoteGlitch.MIN_EXPONENT, NoteGlitch.MAX_EXPONENT);
            ch = true;
        }
        if (!Float.isNaN(ra)) {
            nx.rate = clamp(ra, 0f, NoteGlitch.MAX_RATE);
            ch = true;
        }
        if (!Float.isNaN(sp)) {
            nx.split = clamp(sp, 0f, NoteGlitch.MAX_WEIGHT);
            ch = true;
        }
        if (!Float.isNaN(sl)) {
            nx.slice = clamp(sl, 0f, NoteGlitch.MAX_WEIGHT);
            ch = true;
        }
        if (!Float.isNaN(fl)) {
            nx.flicker = clamp(fl, 0f, NoteGlitch.MAX_WEIGHT);
            ch = true;
        }
        if (!ch) return;
        if (nx.from > nx.to) { // the game swaps them too
            float v = nx.from;
            nx.from = nx.to;
            nx.to = v;
        }
        s.mark();
        list.set(k, nx);
        sortGlitches(list);
        s.changed(false);
    }

    /**
     * 扭曲: the distortion segments of a note or a veil (§6.11, visual only, Kelvin 2026-10-23). {@code p} keeps the
     * widget ids apart; the first segment covers {@code from}/{@code to} at {@code strength}; {@code lead} says what
     * the strength is outside the segments.
     */
    private void distortion(Session s, List<Doc.DDist> list, String p, float from, float to, float strength,
                            String lead) {
        g.text("扭曲 distortion", CX, y + 12f, 12, Gfx.INK3);
        boolean on = !list.isEmpty();
        boolean t = im.toggle(p + "-dist", CX + CW, y + 12f, on);
        if (t != on) {
            s.mark();
            list.clear();
            if (t) {
                Doc.DDist x = new Doc.DDist();
                x.from = from;
                x.to = to;
                x.intensity = strength;
                list.add(x);
            }
            s.changed(false);
        }
        y += 34f;
        if (!on) {
            caption(lead);
            return;
        }
        for (int k = 0; k < list.size(); k++) {
            if (list.size() > 1 && segHeader(p + "d-del", k)) {
                s.mark();
                list.remove(k);
                s.changed(false);
                return;
            }
            distSeg(s, list, p, k);
        }
        if (im.button(p + "d-add", CX, y, 160f, 30f, "+ 加一段扭曲", Im.GHOST, 12)) {
            s.mark();
            Doc.DDist x = list.get(list.size() - 1).copy();
            x.from = nextStart(x.to);
            x.to = x.from + 2f;
            list.add(x);
            sortDistortions(list);
            s.changed(false);
        }
        y += 38f;
        caption(lead + "只影响画面。填了「结束」就从开始强度渐变过去（指数 = 缓动）；范围空着 = 不限，段外回到平常；"
            + "两段重叠时，后开始的那段起作用。");
    }

    private void distSeg(Session s, List<Doc.DDist> list, String p, int k) {
        Doc.DDist x = list.get(k);
        float w2 = (FW - 8f) / 2f, max = NoteDistortion.MAX_INTENSITY;
        label("范围");
        String fs = im.field(new Im.Pair(p + "d-from", k), FX, y, w2, 30f,
            Float.isNaN(x.from) ? "" : Im.fmt(x.from), "从", true);
        String ts = im.field(new Im.Pair(p + "d-to", k), FX + w2 + 8f, y, w2, 30f,
            Float.isNaN(x.to) ? "" : Im.fmt(x.to), "到", true);
        y += 38f;
        label("强度");
        float i0 = im.num(new Im.Pair(p + "d-i0", k), FX, y, w2, 30f, x.intensity, "开始");
        String i1 = im.field(new Im.Pair(p + "d-i1", k), FX + w2 + 8f, y, w2, 30f,
            Float.isNaN(x.intensityEnd) ? "" : Im.fmt(x.intensityEnd), "结束", true);
        y += 38f;
        label("缓动");
        float ex = im.num(new Im.Pair(p + "d-ex", k), FX, y, w2, 30f, x.exponent, "指数");
        y += 38f;
        Doc.DDist nx = x.copy();
        boolean ch = false;
        if (fs != null) {
            nx.from = parseOrNaN(fs);
            ch = true;
        }
        if (ts != null) {
            nx.to = parseOrNaN(ts);
            ch = true;
        }
        if (!Float.isNaN(i0)) {
            nx.intensity = clamp(i0, 0f, max);
            ch = true;
        }
        if (i1 != null) {
            float v = parseOrNaN(i1);
            nx.intensityEnd = Float.isNaN(v) ? Float.NaN : clamp(v, 0f, max);
            ch = true;
        }
        if (!Float.isNaN(ex)) {
            nx.exponent = clamp(ex, NoteGlitch.MIN_EXPONENT, NoteGlitch.MAX_EXPONENT); // the game clamps it so
            ch = true;
        }
        if (!ch) return;
        if (nx.from > nx.to) {
            float v = nx.from;
            nx.from = nx.to;
            nx.to = v;
        }
        s.mark();
        list.set(k, nx);
        sortDistortions(list);
        s.changed(false);
    }

    /** Keeps the segments in the game's order: by start, unbounded first (stable). */
    private static void sortGlitches(List<Doc.DGlitch> list) {
        list.sort((a, b) -> Float.compare(Doc.fromKey(a.from), Doc.fromKey(b.from)));
    }

    private static void sortDistortions(List<Doc.DDist> list) {
        list.sort((a, b) -> Float.compare(Doc.fromKey(a.from), Doc.fromKey(b.from)));
    }

    /** A segment's title row with its delete button; true when the button was pressed. */
    private boolean segHeader(String id, int k) {
        g.text("第 " + (k + 1) + " 段", CX, y + 12f, 12, Gfx.INK2);
        boolean del = im.button(new Im.Pair(id, k), CX + CW - 56f, y, 56f, 24f, "删除", Im.GHOST, 12);
        y += 30f;
        return del;
    }

    /** Where an added segment starts: right after the last one when it has an end, else at the playhead. */
    private float nextStart(float lastTo) {
        return Float.isFinite(lastTo) ? lastTo : ed.snap(ed.beat);
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private void actions() {
        if (im.button("n-copy", CX, y, 70f, 34f, "复制", Im.NORMAL)) ed.copy(false);
        if (im.button("n-mirror", CX + 78f, y, 104f, 34f, "左右镜像 ⇄", Im.NORMAL)) ed.mirror();
        if (im.button("n-flip", CX + 190f, y, 104f, 34f, "上下镜像 ⇅", Im.NORMAL)) ed.mirrorUpDown();
        if (im.button("n-del", CX + CW - 70f, y, 70f, 34f, "删除", Im.DANGER)) ed.deleteSel();
        y += 46f;
    }

    // ================================================================== events

    private void evGroup(String id, String title, Color dot, List<Doc.Ev> list, Doc.DNote n, int ch, float base) {
        boolean isOpen = id.equals(open);
        boolean hv = im.hover(CX, y, CW, 36f);
        if (hv) im.cursor(Cursor.SystemCursor.Hand);
        g.box(CX, y, CW, 36f, 6f, isOpen ? Gfx.ITEM_ON : Gfx.ITEM,
            isOpen ? Gfx.GND : hv ? Gfx.SEL_LINE : Gfx.ITEM_LINE);
        g.disc(CX + 14f, y + 18f, 3.5f, list.isEmpty() ? Gfx.INK3 : dot);
        g.text(title, CX + 28f, y + 18f, 13, Gfx.INK1);
        g.text(list.isEmpty() ? "0 ›" : list.size() + (isOpen ? " 段 ▼" : " 段 ›"), CX + CW - 12f, y + 18f,
            12, Gfx.INK3, 2);
        if (im.click(id, CX, y, CW, 36f)) {
            open = isOpen ? null : id;
            evSel = list.isEmpty() ? -1 : 0;
        }
        y += 42f;
        if (id.equals(open)) evEditor(id, list, n, ch, base);
    }

    private void evEditor(String id, List<Doc.Ev> list, Doc.DNote n, int ch, float base) {
        evEditor(id, list, n, ch, base, 1f);
    }

    /** The event list and card; values show multiplied by {@code sc} (e.g. heights in % of the screen). */
    private void evEditor(String id, List<Doc.Ev> list, Doc.DNote n, int ch, float base, float sc) {
        Session s = ed.s;
        if (evSel >= list.size()) evSel = list.size() - 1;
        if (evSel < 0 && !list.isEmpty()) evSel = 0;
        if (!list.isEmpty()) graph(list);
        for (int i = 0; i < list.size(); i++) {
            Doc.Ev e = list.get(i);
            boolean on = i == evSel, rel = n != null && e.rel;
            float off = rel ? n.judgement : 0f;
            g.box(CX + 2f, y, CW - 4f, 30f, 5f, on ? Gfx.ITEM_ON : Gfx.FIELD, on ? Gfx.GND : Gfx.ITEM_LINE);
            g.text("#" + (i + 1), CX + 12f, y + 15f, 12, Gfx.INK3);
            g.text(beatText(e.start - off, rel) + " → " + beatText(e.end - off, rel) + "   "
                + Im.fmt(round2(e.from * sc)) + " → " + Im.fmt(round2(e.to * sc)), CX + 40f, y + 15f, 12, Gfx.INK1);
            if (!Float.isNaN(e.flow)) g.text("流速", CX + CW - 112f, y + 15f, 11, Gfx.INK3, 1);
            g.text("exp " + Im.fmt(e.exp), CX + CW - 40f, y + 15f, 12, Gfx.INK3, 2);
            if (im.button(new Im.Pair(id + "-x", i), CX + CW - 32f, y + 3f, 26f, 24f, "×", Im.GHOST, 14)) {
                s.mark();
                list.remove(i);
                s.changed(false);
                evSel = Math.min(evSel, list.size() - 1);
                break;
            }
            if (im.click(new Im.Pair(id + "-r", i), CX + 2f, y, CW - 40f, 30f)) evSel = i;
            y += 34f;
        }
        if (evSel >= 0 && evSel < list.size()) {
            Doc.Ev e = list.get(evSel);
            boolean rel = n != null && e.rel;
            float off = rel ? n.judgement : 0f;
            float w2 = (CW - 8f) / 2f, w3 = (CW - 16f) / 3f;
            String unit = rel ? "距判定" : "拍";
            float a = im.num(new Im.Pair(id + "-s", evSel), CX, y, w2, 30f, e.start - off, unit);
            float b = im.num(new Im.Pair(id + "-e", evSel), CX + w2 + 8f, y, w2, 30f, e.end - off, unit);
            y += 36f;
            float f0 = im.num(new Im.Pair(id + "-a", evSel), CX, y, w3, 30f, round2(e.from * sc), sc != 1f ? "%" : "");
            float f1 = im.num(new Im.Pair(id + "-b", evSel), CX + w3 + 8f, y, w3, 30f, round2(e.to * sc),
                sc != 1f ? "%" : "");
            float ex = im.num(new Im.Pair(id + "-p", evSel), CX + 2f * (w3 + 8f), y, w3, 30f, e.exp, "");
            y += 34f;
            g.text(unit.equals("拍") ? "开始拍 · 结束拍 / 起始值 · 结束值 · 指数" : "开始 · 结束（距判定几拍，负数在判定前）/ 起始值 · 结束值 · 指数",
                CX, y + 7f, 11, Gfx.INK3);
            y += 22f;
            if (!Float.isNaN(a) || !Float.isNaN(b) || !Float.isNaN(f0) || !Float.isNaN(f1) || !Float.isNaN(ex)) {
                s.mark();
                if (!Float.isNaN(a)) e.start = a + off;
                if (!Float.isNaN(b)) e.end = b + off;
                if (!Float.isNaN(a) || !Float.isNaN(b)) e.flow = Float.NaN;   // timed by hand now
                if (!Float.isNaN(f0)) e.from = f0 / sc;
                if (!Float.isNaN(f1)) e.to = f1 / sc;
                if (!Float.isNaN(ex)) {
                    if (ex > 0f) e.exp = ex;
                    else im.toast("指数要大于 0");
                }
                if (e.end < e.start) {
                    float t = e.start;
                    e.start = e.end;
                    e.end = t;
                }
                s.changed(false);
                evSel = list.indexOf(e);
            }
        }
        // every event is in absolute beats (Kelvin 2026-12-11)
        if (im.button(id + "-add", CX, y, CW, 30f, "+ 添加一段", Im.NORMAL, 13)) {
            s.mark();
            Doc.Ev ne = newEvent(list, n, ch, base);
            ne.rel = false;
            list.add(ne);
            s.changed(false);
            evSel = list.indexOf(ne);
        }
        y += 40f;
    }

    /** 横移 (CHART_FORMAT §3, Kelvin 2026-10-28): body offset from the lane centre; set on every selected lane note. */
    private void offsetX(Session s, List<Doc.DNote> sel, Doc.DNote n) {
        float v = num("n-offx", "横移", n.offsetX, "向右");
        caption("键身离轨道中心往右挪多少（负数往左，天上地上都是屏幕的右），先挪再绕旋转中心转，可以拼成绕自己中心转的图形。"
            + "下面的「横移」事件让它随时间左右滑（有事件时，事件外回到轨道中心）。判定和打击效果还在原来的轨道。");
        if (!Float.isFinite(v) || v == n.offsetX) return;
        s.mark();
        for (Doc.DNote x : sel) if (x.inLane()) x.offsetX = v;
        s.changed(false);
    }

    /**
     * 旋转中心: 自转 is fixed at the key's centre (Kelvin 2026-10-29 20:55, a pivot an older chart wrote is kept), or,
     * for lane notes, 公转 about an absolute point of the screen (§3, 10-29 19:04); set on every selected note.
     */
    private void pivot(Session s, List<Doc.DNote> sel, Doc.DNote n) {
        float fw = (CX + CW - FX - 8f) / 2f;
        if (n.inLane()) {
            int mode = im.segmented("n-orb", CX, y, CW, 30f, new String[]{"自转", "公转"}, n.orbit ? 1 : 0);
            y += 38f;
            if ((mode == 1) != n.orbit) {
                s.mark();
                for (Doc.DNote x : sel) if (x.inLane()) x.orbit = mode == 1;
                s.changed(false);
            }
            if (n.orbit) {
                orbit(s, sel, n, fw);
                return;
            }
        }
        boolean old = n.pivotX != 0f || n.pivotY != 0f;
        caption(old ? "自转中心是旧谱写的 (" + Im.fmt(n.pivotX) + ", " + Im.fmt(n.pivotY) + ")，照旧保留；新写的自转都绕键中心。"
            : "自转固定在键中心（长条是底部那块的中心）。");
        if (old && im.button("n-pv0", CX, y, CW, 28f, "改回键中心", Im.NORMAL, 12)) {
            s.mark();
            for (Doc.DNote x : sel) {
                x.pivotX = 0f;
                x.pivotY = 0f;
            }
            s.changed(false);
        }
        if (old) y += 36f;
    }

    /**
     * The phone's 自转 / 公转 switch under a key's 角度 column, which then shows that one's events (Kelvin 2026-12-19
     * 「自转/公转是两套旋转事件，可以相互切换，只是公用一个显示的界面」); 公转's centre and radius stay in 更多.
     * @return true when it was switched
     */
    boolean orbitSwitch(Doc.DNote n, float x, float yy, float w) {
        Session s = ed.s;
        int mode = im.segmented("k-orb", x, yy, w, 30f, new String[]{"自转", "公转"}, n.orbit ? 1 : 0);
        if ((mode == 1) == n.orbit) return false;
        s.mark();
        for (Doc.DNote k : s.selected()) if (k.inLane()) k.orbit = mode == 1;
        s.changed(false);
        return true;
    }

    /**
     * 公转: the absolute centre (reference frame, y up) shared by the selected lane notes and its moves, then the
     * radius and the angle (Kelvin 2026-10-29 20:55, 21:13) and which wins a 物件坐标冲突.
     */
    private void orbit(Session s, List<Doc.DNote> sel, Doc.DNote n, float fw) {
        g.text("公转中心", CX, y + 15f, 13, Gfx.INK2);
        float ox = im.num("n-ox", FX, y, fw, 30f, n.orbitX, "x");
        float oy = im.num("n-oy", FX + fw + 8f, y, fw, 30f, n.orbitY, "y");
        y += 36f;
        boolean mid = im.button("n-om", CX, y, CW, 28f, "画面中心 (960, 600)", Im.NORMAL, 12);
        y += 36f;
        caption("画面上的绝对坐标：1920 × 1200，x 向右，y 从下往上。不写半径和角度时，键按自己的「旋转」角度绕这一点转，几个键填同一个点就整体转。"
            + "中心的事件让它移动，键跟着平移；事件结束后中心停在终点。选中后预览里的十字就是公转中心。");
        if (mid || Float.isFinite(ox) || Float.isFinite(oy)) {
            s.mark();
            for (Doc.DNote x : sel) {
                if (!x.inLane()) continue;
                x.orbit = true;
                if (mid) {
                    x.orbitX = 960f;
                    x.orbitY = 600f;
                }
                if (Float.isFinite(ox)) x.orbitX = ox;
                if (Float.isFinite(oy)) x.orbitY = oy;
            }
            s.changed(false);
        }
        evGroup("n-orbx", "公转中心 x", Gfx.INK2, n.orbXEv, n, CH_ORBX, n.orbitX);
        evGroup("n-orby", "公转中心 y", Gfx.INK2, n.orbYEv, n, CH_ORBY, n.orbitY);
        g.text("半径 / 角度", CX, y + 15f, 13, Gfx.INK2);
        float r = im.num("n-or", FX, y, fw, 30f, n.orbitRadius, "半径");
        float a = im.num("n-oa", FX + fw + 8f, y, fw, 30f, n.orbitAngle, "度");
        y += 36f;
        caption("写了半径或角度，键头中心就在离公转中心「半径」远、「角度」方向上（0° 朝右，逆时针为正；半径为负伸到另一边），键自己的「旋转」只绕键中心转。"
            + "公转只在中心、半径、角度这几组事件的时段里起作用（一个事件都没有就一直起作用），时段外键回到轨道按「移动」落下。事件结束后停在终点。");
        if (Float.isFinite(r) || Float.isFinite(a)) {
            s.mark();
            for (Doc.DNote x : sel) {
                if (!x.inLane()) continue;
                if (Float.isFinite(r)) x.orbitRadius = r;
                if (Float.isFinite(a)) x.orbitAngle = a;
            }
            s.changed(false);
        }
        evGroup("n-orbr", "公转半径", Gfx.INK2, n.orbRadEv, n, CH_ORBR, Float.isNaN(n.orbitRadius) ? 0f : n.orbitRadius);
        evGroup("n-orba", "公转角度", Gfx.INK2, n.orbAngEv, n, CH_ORBA, Float.isNaN(n.orbitAngle) ? 0f : n.orbitAngle);
        if (!n.polar()) return;
        g.text("半径等比（屏幕不是 16:10 时圆也不变形）", CX, y + 12f, 12, Gfx.INK3);
        boolean rg = im.toggle("n-orig", CX + CW, y + 12f, n.orbitRigid);
        if (rg != n.orbitRigid) {
            s.mark();
            for (Doc.DNote x : sel) if (x.polar()) x.orbitRigid = rg;
            s.changed(false);
        }
        y += 30f;
        if (im.button("n-onp", CX, y, CW, 28f, "不用半径和角度（回到绕中心整体转）", Im.NORMAL, 12)) {
            s.mark();
            for (Doc.DNote x : sel) {
                x.orbitRadius = Float.NaN;
                x.orbitAngle = Float.NaN;
                x.orbRadEv.clear();
                x.orbAngEv.clear();
                x.orbitConflict = NoteOrbit.CONFLICT_UNSET;
                x.orbitRigid = false;
            }
            s.changed(false);
            return;
        }
        y += 36f;
        label("坐标冲突时");
        int c = im.segmented("n-ocf", FX, y, FW, 30f, new String[]{"还没选", "以公转为准", "以移动为准"}, n.orbitConflict);
        y += 38f;
        caption("公转和「移动」算出的键高度不同时（检查列表里的「物件坐标冲突」），看预览后选一个；以移动为准时高度用移动，横坐标仍用公转。没选之前游戏按公转画。");
        if (c != n.orbitConflict) {
            s.mark();
            for (Doc.DNote x : sel) if (x.polar()) x.orbitConflict = c;
            s.changed(false);
        }
    }

    /** @return a beat for the event rows: signed when relative to the judgement. */
    private static String beatText(float v, boolean rel) {
        return rel && v > 0f ? "+" + Im.fmt(v) : Im.fmt(v);
    }

    private Doc.Ev newEvent(List<Doc.Ev> list, Doc.DNote n, int ch, float base) {
        if (!list.isEmpty()) {
            Doc.Ev last = list.get(list.size() - 1);
            return new Doc.Ev(last.end, last.end + 1f, last.to, last.to, 1f);
        }
        float b = ed.snap(ed.beat);
        switch (ch) {
            case CH_MOVE: return new Doc.Ev(n.judgement - 2f, n.judgement, Doc.SPAWN, 0f, 1f);
            case CH_ROT: return new Doc.Ev(n.judgement - 2f, n.judgement, 0f, 0f, 1f);
            case CH_OFFX: return new Doc.Ev(n.judgement - 2f, n.judgement, n.offsetX, n.offsetX, 1f);
            case CH_ORBX: return new Doc.Ev(n.judgement - 2f, n.judgement, n.orbitX, n.orbitX, 1f);
            case CH_ORBY: return new Doc.Ev(n.judgement - 2f, n.judgement, n.orbitY, n.orbitY, 1f);
            case CH_ORBR: {
                float r = Float.isNaN(n.orbitRadius) ? 0f : n.orbitRadius;
                return new Doc.Ev(n.judgement - 2f, n.judgement, r, r, 1f);
            }
            case CH_ORBA: {
                float a = Float.isNaN(n.orbitAngle) ? 0f : n.orbitAngle;
                return new Doc.Ev(n.judgement - 2f, n.judgement, a, a + 360f, 1f);
            }
            case CH_ALPHA: return new Doc.Ev(n.judgement - 2f, n.judgement, 1f, 1f, 1f);
            case CH_HEIGHT: return new Doc.Ev(n.judgement, n.end(), n.height, 0f, 1f);
            default: return new Doc.Ev(b, b + 4f, base, base, 1f);
        }
    }

    /** A small plot of the events' eased curves. */
    private void graph(List<Doc.Ev> list) {
        float gx = CX + 2f, gw = CW - 4f, gh = 64f;
        g.box(gx, y, gw, gh, 5f, Gfx.FIELD, Gfx.ITEM_LINE);
        for (int k = 1; k < 4; k++) g.line(gx + gw * k / 4f, y + 2f, gx + gw * k / 4f, y + gh - 2f, 1f, Gfx.LINE2);
        float t0 = Float.MAX_VALUE, t1 = -Float.MAX_VALUE, v0 = Float.MAX_VALUE, v1 = -Float.MAX_VALUE;
        for (Doc.Ev e : list) {
            t0 = Math.min(t0, e.start);
            t1 = Math.max(t1, e.end);
            v0 = Math.min(v0, Math.min(e.from, e.to));
            v1 = Math.max(v1, Math.max(e.from, e.to));
        }
        if (t1 - t0 < 1e-3f) t1 = t0 + 1f;
        if (v1 - v0 < 1e-3f) {
            v0 -= 1f;
            v1 += 1f;
        }
        for (int i = 0; i < list.size(); i++) {
            Doc.Ev e = list.get(i);
            Color c = i == evSel ? Gfx.GND : Gfx.INK2;
            float px = 0f, py = 0f;
            for (int k = 0; k <= 16; k++) {
                float t = e.start + (e.end - e.start) * k / 16f;
                float sx = gx + 6f + (t - t0) / (t1 - t0) * (gw - 12f);
                float sy = y + gh - 6f - (e.valueAt(t) - v0) / (v1 - v0) * (gh - 12f);
                if (k > 0) g.line(px, py, sx, sy, 1.6f, c);
                px = sx;
                py = sy;
            }
        }
        y += gh + 8f;
    }

    // ================================================================== 事件

    /** 钩定 (首尾同步): while on, the event card's start and end values move together. */
    private boolean hook;

    private static float round2(float v) {
        return Math.round(v * 100f) / 100f;
    }

    /**
     * 「事件」页（新制谱器，Kelvin 2026-12-10，照 rpe-next 的事件编辑）：事件区里点中的那段事件（或者按 K 记的关键帧），
     * 开始拍、结束拍、起始值、结束值（显示成屏幕的百分比）、缓动，以及粘合前一事件、切割、首尾交换、钩定、数值缩放、删除；
     * 底部时间轴「垂判」一行点中的切换点：哪一拍起、垂判还是无垂判。
     * The 事件 tab: the event picked in the event area (or keyed with K) with its beats, values (in screen percent)
     * and ease, plus glue / cut / swap / hook / scale / delete; a 垂判 switch picked in the timeline shows its beat
     * and state.
     */
    /** Set by {@link #eventHead} for {@link #eventTab}: the channel's events (null when there are none to list). */
    private List<Doc.Ev> evList;
    private int evKindNow;
    private float evSc;
    private String evUnit;
    /** Where the 事件 page's list starts under its fixed head. */
    private float bodyTop;

    /**
     * The 事件 page's head, which does not scroll (Kelvin 2026-12-11 「顶上的事件全局预览固定住不要滚动」): the channel
     * buttons, the value at the playhead and the whole song's curve.
     */
    private void eventHead() {
        evList = null;
        Session s = ed.s;
        Doc d = s.doc;
        if (ed.evKind == Chan.VJ) return;                          // 垂判: its card scrolls as a whole
        int code = ed.evCode;
        int[] kinds = Chan.kinds(d, code);
        title(ed.lineName(code) + " 的事件", null);
        if (kinds.length == 0) {
            caption("这条线已经不在了：在左下的判定线列表里点一条线，再在事件区点一段事件。");
            return;
        }
        float cw = (CW - 6f * (kinds.length - 1)) / kinds.length;
        for (int i = 0; i < kinds.length; i++) {
            boolean cur = kinds[i] == ed.evKind;
            if (im.button(new Im.Pair("e-ch", i), CX + i * (cw + 6f), y, cw, 28f, Chan.name(kinds[i]),
                cur ? Im.ON : Im.GHOST, 12) && !cur) {
                ed.evKind = kinds[i];
                ed.evIdx = -1;
            }
        }
        y += 36f;
        int kind = ed.evKind;
        boolean ok = false;
        for (int k : kinds) ok |= k == kind;
        if (!ok) kind = ed.evKind = kinds[0];
        g.text(Chan.longName(kind), CX, y + 7f, 12, Chan.color(kind));
        y += 24f;
        List<Doc.Ev> list = Chan.list(d, code, kind);
        if (list == null) return;
        float sc = Chan.scale(kind), b = ed.kf.beat();
        String unit = Chan.unit(kind);
        Doc.DNote n = Chan.field(kind) ? null : d.byUid(code);
        float base = Chan.base(d, code, kind);
        // the value at the playhead (the base while a field channel has no keyframe)
        float now = n != null ? Keyframes.valueAt(n, kind - Chan.POS, b) : LineKeys.valueAt(list, base, b);
        boolean whole = n == null && list.isEmpty() && kind != Chan.ALPHA;
        label(whole ? "整首" : "第 " + Im.fmt(b) + " 拍");
        float v = im.num("e-now", FX, y, FW, 30f, round2(now * sc), unit);
        y += 38f;
        if (!Float.isNaN(v)) {
            v = fit(kind, v / sc);
            if (!Float.isNaN(v)) {
                s.mark();
                if (n != null) Keyframes.set(n, kind - Chan.POS, b, v);
                else ed.setAtPlayhead(kind, v);
                s.changed(false);
            }
        }
        caption(whole ? "还没有关键帧，改的是整首。按 K 或在事件区这一列双击，在播放头记关键帧，之后改的就是那一拍。"
            : "改这个数 = 在播放头这一拍记关键帧（已经有就改它）。两个关键帧之间自动过渡。");
        evSel = ed.evIdx < list.size() ? ed.evIdx : -1;
        if (!list.isEmpty()) songGraph(list, n, kind, base);
        evList = list;
        evKindNow = kind;
        evSc = sc;
        evUnit = unit;
    }

    /**
     * The whole song's curve of one channel: the value at every beat as the game plays it, so the stretches without an
     * event show the value held there (Kelvin 2026-12-11 「没有事件的时间也填充default事件」); the picked event lit, the
     * playhead a thin line.
     */
    private void songGraph(List<Doc.Ev> list, Doc.DNote n, int kind, float base) {
        float gx = CX + 2f, gw = CW - 4f, gh = 64f;
        g.box(gx, y, gw, gh, 5f, Gfx.FIELD, Gfx.ITEM_LINE);
        for (int k = 1; k < 4; k++) g.line(gx + gw * k / 4f, y + 2f, gx + gw * k / 4f, y + gh - 2f, 1f, Gfx.LINE2);
        float t0 = 0f, t1 = ed.endBeat();
        for (Doc.Ev e : list) {
            t0 = Math.min(t0, e.start);
            t1 = Math.max(t1, e.end);
        }
        int steps = Math.max(2, Math.round(gw - 12f));
        float[] vs = new float[steps + 1];
        float v0 = Float.MAX_VALUE, v1 = -Float.MAX_VALUE;
        for (int k = 0; k <= steps; k++) {
            float t = t0 + (t1 - t0) * k / steps;
            vs[k] = n != null ? Keyframes.valueAt(n, kind - Chan.POS, t) : LineKeys.valueAt(list, base, t);
            v0 = Math.min(v0, vs[k]);
            v1 = Math.max(v1, vs[k]);
        }
        if (v1 - v0 < 1e-3f) {
            v0 -= 1f;
            v1 += 1f;
        }
        Doc.Ev pick = evSel >= 0 ? list.get(evSel) : null;
        float px = 0f, py = 0f;
        for (int k = 0; k <= steps; k++) {
            float t = t0 + (t1 - t0) * k / steps;
            float sx = gx + 6f + (gw - 12f) * k / steps, sy = y + gh - 6f - (vs[k] - v0) / (v1 - v0) * (gh - 12f);
            boolean lit = pick != null && t >= pick.start && t <= pick.end;
            if (k > 0) g.line(px, py, sx, sy, lit ? 2.2f : 1.6f, lit ? Gfx.GND : Gfx.INK2);
            px = sx;
            py = sy;
        }
        float hx = gx + 6f + (ed.kf.beat() - t0) / (t1 - t0) * (gw - 12f);
        if (hx >= gx && hx <= gx + gw) g.line(hx, y + 2f, hx, y + gh - 2f, 1f, Gfx.INK1);
        y += gh + 8f;
    }

    /** The 事件 page under its head: the events, the picked one's settings under its row; or the 垂判 card. */
    private void eventTab() {
        Session s = ed.s;
        if (ed.evKind == Chan.VJ) {                                // picked in the timeline's 垂判 row: the whole song's
            title("垂判 / 无垂判（全场）", null);
            vjCard(s, s.doc);
            return;
        }
        List<Doc.Ev> list = evList;
        if (list == null || list.isEmpty()) return;
        int kind = evKindNow;
        int idx = ed.evIdx < list.size() ? ed.evIdx : -1;
        evSel = idx;
        if (idx < 0) caption("点列表里的一段事件（或在事件区点它），它的设置就在那一行下面展开。事件区里双击空白处加关键帧，"
            + "拖动挪时间，右键删除。");
        // the picked event's settings open under its row (Kelvin 2026-12-11: they were under the whole list, out of
        // sight: 「我点击这个右侧…什么反应都没有」); picked in the event area, its row is scrolled into view
        Doc.Ev pick = idx >= 0 ? list.get(idx) : null;
        boolean jump = pick != null && pick != shownEv;
        shownEv = pick;
        for (int i = 0; i < list.size(); i++) {
            Doc.Ev e = list.get(i);
            boolean on = i == idx, hv = im.hover(CX + 2f, y, CW - 4f, 28f);
            if (hv) im.cursor(Cursor.SystemCursor.Hand);
            g.box(CX + 2f, y, CW - 4f, 28f, 5f, on ? Gfx.ITEM_ON : Gfx.FIELD,
                on ? Gfx.SYNC : hv ? Gfx.SEL_LINE : Gfx.ITEM_LINE);
            g.text("#" + (i + 1), CX + 12f, y + 14f, 12, Gfx.INK3);
            g.text(Im.fmt(e.start) + " → " + Im.fmt(e.end) + " 拍    " + Chan.show(kind, e.from) + " → "
                + Chan.show(kind, e.to), CX + 44f, y + 14f, 12, on ? Gfx.INK1 : Gfx.INK2);
            if (on) g.caret(CX + CW - 18f, y + 14f, 4f, Gfx.SYNC);           // open: its settings are below
            if (im.click(new Im.Pair("e-row", i), CX + 2f, y, CW - 4f, 28f)) {
                ed.evIdx = idx = i;
                shownEv = e;
            }
            if (on && jump) scroll[EVENT] += y - (bodyTop + 20f);
            y += 32f;
            if (!on) continue;
            int size = list.size();
            eventCard(s, list, e, kind, evSc, evUnit);
            y += 6f;
            if (list.size() != size || list.get(i) != e) return;     // cut, removed or re-sorted: the rest next frame
        }
    }

    // ================================================================== 事件编辑页

    private float evScroll;
    /** The docked 事件 page's small window: the tapped event's numbers alone, no curve and no templates. */
    boolean evPlain;
    private String trajName = "";

    // ================================================================== one selected note (写谱)

    /**
     * The selected note's own settings over its event columns (Kelvin 2026-12-11: 「现在选中一个按键，同样有位置，透明度和
     * 角度三个选项，和判定线一样的信息，原来的那种编辑界面不要了，但是你依旧要保留残影啊之类的」): 类型, line and
     * judgement; lane (or x on a 浪花), length, tail and wave speed; then 残影, 故障, 扭曲 and 更多, which open in the
     * note area's place ({@link #keyPage}), and 假键.
     */
    float keyHead(Doc.DNote n, float x, float top, float w) {
        Session s = ed.s;
        ArrayList<Doc.DNote> sel = s.selected();
        boolean nar = w < 420f;                     // the phone's square window: the same things on more rows
        if (!nar) g.box(x, top, w, KEY_HEAD - 6f, 6f, Gfx.FIELD, Gfx.LINE);
        float yy = top + 6f, cx = x + 8f, lim = x + w - 8f;
        g.text("类型", cx, yy + 13f, 12, Gfx.INK2);
        int ti = n.type.ordinal();
        int nt = im.dropdown("k-type", cx + 32f, yy, 104f, 26f, TYPES[ti], TYPES, ti);
        if (nt != ti) {
            s.mark();
            setType(s, n, NoteType.of(nt));
            s.changed(false);
        }
        int li = n.line == Line.UPPER ? 0 : 1;
        int nl = im.segmented("k-line", cx + 148f, yy, nar ? 96f : 110f, 26f, LINES2, li);
        if (nl != li) {
            s.mark();
            n.line = nl == 0 ? Line.UPPER : Line.LOWER;
            s.changed(false);
        }
        float jx = nar ? cx : cx + 272f;
        if (nar) yy += 34f;
        g.text("判定拍", jx, yy + 13f, 12, Gfx.INK2);
        float j = im.num("k-j", jx + 44f, yy, 90f, 26f, n.judgement, "拍");
        if (!Float.isNaN(j) && j != n.judgement) {
            s.mark();
            n.retime(j - n.judgement);
            s.changed(false);
        }
        Note gn = s.note(n);
        if (gn != null && gn.isSync()) g.text("同拍 " + gn.syncSize() + " 键", jx + 146f, yy + 13f, 12, Gfx.SYNC);
        yy += 34f;
        float rx = cx;
        if (n.inLane()) {
            g.text("轨道", rx, yy + 13f, 12, Gfx.INK2);
            if (im.button("k-lane-l", rx + 32f, yy, 24f, 26f, "‹", Im.GHOST, 15)) stepLane(s, n, -1);
            String v = im.field("k-lane", rx + 58f, yy, 54f, 26f,
                EditorScreen.posName(s.doc, n.lane, Doc.betweenable(n.type) ? n.frac : 0f), "", true);
            if (im.button("k-lane-r", rx + 114f, yy, 24f, 26f, "›", Im.GHOST, 15)) stepLane(s, n, 1);
            if (v != null) setLane(s, sel, v);
            rx += 150f;
        } else if (n.bound != 0) {
            g.text("x", rx, yy + 13f, 12, Gfx.INK2);
            String v = im.field("k-x", rx + 14f, yy, 72f, 26f, Doc.num(n.seaX), "", true);
            if (im.button("k-unbind", rx + 90f, yy, 48f, 26f, "解绑", Im.GHOST, 12)) {
                s.mark();
                for (Doc.DNote k : sel) if (k.bound != 0) s.doc.unbind(k);
                s.changed(false);
            } else if (v != null) {
                setX(s, sel, v);
            }
            rx += 150f;
        } else {
            // 长度 (Kelvin 2026-12-20 「浪花现在不能改长度了」), in lanes: 16 = across the window; its curve is the 长度 column
            g.text("长度", rx, yy + 13f, 12, Gfx.INK2);
            float cell = EditorScreen.CELL, was = round2((n.spanned() ? n.spanW : Doc.DNote.DEFAULT_SPAN) / cell);
            float v = im.num("k-span", rx + 30f, yy, 70f, 26f, was, "轨"), sw = v * cell;     // in lanes (2026-12-21)
            if (Float.isFinite(v) && v >= 0f && v != was) {
                s.mark();
                for (Doc.DNote k : sel) if (k.canSpan()) k.spanW = sw;
                s.changed(false);
            }
            rx += 112f;
        }
        if (n.type == NoteType.TAP || n.type == NoteType.HOLD) {
            // 时长 and 尾长 always there; a 水滴 given either becomes a 水流 (Kelvin 2026-12-19, a phone first, then a
            // computer too 「水滴的时长也和移动端的一样」)
            boolean tap = n.type == NoteType.TAP;
            g.text("时长", rx, yy + 13f, 12, Gfx.INK2);
            float du = im.num("k-dur", rx + 30f, yy, 70f, 26f, tap ? 0f : n.duration, "拍");
            if (!Float.isNaN(du) && du != (tap ? 0f : n.duration)) setDuration(s, n, du);
            if (nar) {
                rx = cx;
                yy += 34f;
            } else {
                rx += 112f;
            }
            g.text("尾长", rx, yy + 13f, 12, Gfx.INK2);
            float h = im.num("k-h", rx + 30f, yy, 70f, 26f, tap ? 0f : n.height, "");
            if (!Float.isNaN(h) && h >= 0f && (!tap || h > 0f) && n.type == (tap ? NoteType.TAP : NoteType.HOLD)) {
                s.mark();
                if (tap) {
                    n.duration = h / Doc.APPROACH;
                    setType(s, n, NoteType.HOLD);
                }
                n.height = h;
                n.autoH = s.doc.flowFall && Math.abs(h - s.doc.autoHeight(n)) < 1f ? h : Float.NaN;
                s.changed(false);
            }
            rx += 112f;
        } else if (n.type == NoteType.TAP || n.type == NoteType.DRAG) {
            g.text(n.type == NoteType.TAP ? "水滴没有时长" : "Drag 没有时长", rx, yy + 13f, 12, Gfx.INK3);
        } else {
            g.text("时长", rx, yy + 13f, 12, Gfx.INK2);
            float du = im.num("k-dur", rx + 30f, yy, 70f, 26f, n.duration, "拍");
            if (!Float.isNaN(du) && du != n.duration) setDuration(s, n, du);
            rx += 112f;
            // 浪花 / 潮汐, 水雷 / 轨道水雷, 浪花水雷 / 潮汐水雷 as 水滴 / 水流 (Kelvin 2026-12-19 「都是同一套逻辑」): 尾长 (红区)
            // always there, given on the one without a length it gets one; 时长 0 takes it away
            boolean pair = n.type == NoteType.MINE || n.type == NoteType.UNIVERSAL || n.type == NoteType.TIDE_MINE;
            if (n.sustained() || pair) {
                if (nar && rx + 100f > lim) {
                    rx = cx;
                    yy += 34f;
                }
                boolean mine = n.type == NoteType.MINE || n.type == NoteType.TIDE_MINE, len = n.sustained();
                g.text(mine ? "红区" : "尾长", rx, yy + 13f, 12, Gfx.INK2);
                float h = im.num("k-h", rx + 30f, yy, 70f, 26f, len ? n.height : 0f, "");
                if (!Float.isNaN(h) && h >= 0f && (len || h > 0f)) {
                    s.mark();
                    if (!len) n.duration = h / Doc.APPROACH;
                    n.height = h;
                    n.autoH = s.doc.flowFall && Math.abs(h - s.doc.autoHeight(n)) < 1f ? h : Float.NaN;
                    s.changed(false);
                }
                rx += 112f;
            }
            // a phone's window has no room for it: there the 波速 column is the wave speed (Kelvin 2026-12-20)
            if (!n.type.inLane() && !nar) {
                g.text("波动", rx, yy + 13f, 12, Gfx.INK2);
                float ws = im.num("k-wave", rx + 30f, yy, 70f, 26f, n.waveSpeed, "波/拍");
                if (Float.isFinite(ws) && ws != n.waveSpeed) {
                    s.mark();
                    n.waveSpeed = ws;
                    s.changed(false);
                }
                rx += 112f;                             // 假键 / 关键帧 after it, not over it
            }
        }
        // the phone's window: 假键 and 更多 after a key's 尾长 or 波动 when they fit, 残影 … beside the event types
        boolean same = nar && rx > cx && rx + 122f <= lim && n.type != NoteType.DRAG;
        if (!same) yy += 34f;
        float bx = same ? rx - 8f : cx;
        if (!nar) {
            // a computer as a phone (Kelvin 2026-12-19 「把电脑版本的同步优化一下」): a button per event type, lit = its
            // column shows; 残影 / 故障 / 扭曲 are event columns too, their other settings under 「参数」 on the column
            int nk = n.canSpan() ? EditorScreen.KEY_KINDS.length : 8;        // 长度, 波速: a 浪花's
            float tw = (lim - cx - 6f * (nk - 1)) / nk;
            for (int i = 0; i < nk; i++) {
                int k = EditorScreen.KEY_KINDS[i];
                boolean on = EditorScreen.keyCols[i];
                float tx = cx + i * (tw + 6f);
                if (im.button(new Im.Pair("k-col", k), tx, yy, tw, 26f, Chan.name(k), on ? Im.ON : Im.GHOST, 12)) {
                    EditorScreen.keyCol(i);             // at most three side by side (Kelvin 2026-12-19)
                    ed.closeEv();
                }
                g.rect(tx + 6f, yy + 23f, tw - 12f, 2f, Chan.color(k));
            }
            yy += 32f;
            bx = cx;
        }
        if (n.canFake()) {
            String f = "假键";                          // lit is enough (Kelvin 2026-12-19)
            float fw = g.width(f, 12) + 22f;
            if (nar && bx + fw > lim) {
                bx = cx;
                yy += 32f;
            }
            if (im.button("k-fake", bx, yy, fw, 26f, f, n.fake ? Im.ON : Im.GHOST, 12)) {
                s.mark();
                for (Doc.DNote k : sel) if (k.canFake()) k.fake = !n.fake;
                s.changed(false);
            }
            bx += fw + 8f;
        }
        if (nar && bx + 50f > lim) {
            bx = cx;
            yy += 32f;
        }
        if (!nar) {
            if (im.button("k-mir", bx, yy, 92f, 26f, "左右镜像 ⇄", Im.NORMAL, 12)) ed.mirror();
            if (im.button("k-flip", bx + 100f, yy, 92f, 26f, "上下镜像 ⇅", Im.NORMAL, 12)) ed.mirrorUpDown();
            bx += 200f;
        }
        chip("k-more", bx, yy, "关键帧", 0, KP_MORE);
        if (!nar && n.inLane() && orbitSwitch(n, lim - 132f, yy - 2f, 132f)) ed.closeEv();
        return yy + 30f;
    }

    /** One of {@link #keyHead}'s page buttons, lit while its page is open, its count after the name. @return next x. */
    private float chip(String id, float x, float yy, String name, int count, int page) {
        String label = count > 0 ? name + " " + count : name;
        float w = g.width(label, 12) + 22f;
        boolean on = ed.keyPage == page;
        if (im.button(id, x, yy, w, 26f, label, on ? Im.ON : count > 0 || page == KP_MORE ? Im.NORMAL : Im.GHOST, 12)) {
            ed.closeEv();
            ed.keyPage = on ? 0 : page;
            kpScroll = 0f;
        }
        return x + w + 8f;
    }

    /**
     * The selected note's 残影, 故障, 扭曲 or 更多 page over the note area, as the event editor is: the same settings
     * the old 音符 page had, scrolled with the wheel; × or Esc closes it.
     */
    void keyPage(Doc.DNote n, float x, float top, float w, float h) {
        Session s = ed.s;
        int page = ed.keyPage;
        g.box(x, top, w, h, 6f, Gfx.BAR, Gfx.SEL_LINE);
        String pn = KEY_PAGES[page];
        g.text(g.fit(ed.lineName(n.uid) + " · " + pn, 13, w - 60f), x + 12f, top + 16f, 13, Gfx.INK1);
        if (im.button("kp-x", x + w - 34f, top + 4f, 26f, 24f, "×", Im.GHOST, 15)) {
            ed.keyPage = 0;
            return;
        }
        float bt = top + 32f, bh = top + h - bt - 4f;
        float x0 = X, cx = CX, cw = CW, fx = FX, fw = FW, y0 = y;
        X = x;
        CX = x + 12f;
        CW = w - 24f;
        FX = CX + 82f;
        FW = CX + CW - FX;
        try {
            if (im.hover(x, bt, w, bh) && im.wheel != 0f) kpScroll += im.wheel * 60f;
            if (im.down && KPPAN.equals(im.active)) {       // a finger has no wheel: it drags the page
                kpScroll -= im.my - grab;
                grab = im.my;
            }
            im.pushClip(x, bt, w, bh);
            y = bt + 6f - kpScroll;
            float yStart = y;
            if (page == KP_TRAIL) {
                trail(s, n);
            } else if (page == KP_GLITCH) {
                glitch(s, n.glitches, "n", n.judgement - 2f, n.judgement, "只影响画面，不影响判定。");
            } else if (page == KP_DIST) {
                distortion(s, n.distortions, "n", n.judgement - 2f, n.judgement, NoteDistortion.DEFAULT_INTENSITY,
                    "键平常不扭曲（0）；1 = 默认强度，2 = 两倍，最多 " + Im.fmt(NoteDistortion.MAX_INTENSITY) + "。");
            } else {
                more(s, s.selected(), n);
            }
            if (im.pressed && !im.rightPressed && im.active == null && im.hover(x, bt, w, bh)) {
                im.active = KPPAN;
                grab = im.my;
            }
            float maxS = Math.max(0f, y + kpScroll - yStart - bh + 12f);
            kpScroll = Math.max(0f, Math.min(kpScroll, maxS));
            im.popClip();
        } finally {
            X = x0;
            CX = cx;
            CW = cw;
            FX = fx;
            FW = fw;
            y = y0;
        }
    }

    /** {@link #keyPage}'s 更多: what the old 音符 page had besides the columns, 残影, 故障 and 扭曲. */
    private void more(Session s, ArrayList<Doc.DNote> sel, Doc.DNote n) {
        if (Doc.carrier(n.type)) {
            binding(s, n);
            divider();
        }
        if (n.canSpan()) {
            span(s, sel, n);
            divider();
        }
        Doc.DNote host = s.doc.tideOf(n);
        if (host != null) {
            caption("绑在第 " + Im.fmt(host.judgement) + " 拍的" + (host.type == NoteType.TIDE_MINE ? "红色浪花上（强制严判）"
                : "浪花上") + "：落到浪花当时的高度，不分轨道，x 是离中轴多远。");
        }
        keyframes(s, sel);
        // the 关键帧 page (Kelvin 2026-12-19, a phone first, then a computer too): 横移 is an event type, 自转 / 公转 goes
        // with 角度, 左右 / 上下镜像 are by the key's settings; 快捷运动, 判定线抖动 and 抵消判定线运动 are not offered here
        if (n.inLane() && n.orbit) {
            title("公转", null);
            orbit(s, sel, n, (CX + CW - FX - 8f) / 2f);
        }
    }

    /**
     * 事件编辑页（Kelvin 2026-12-11「点击一个事件单独跳出一个界面来编辑那个事件…不要做成弹窗形式的，直接覆盖按键那一栏，
     * 上半部分是这个事件的轨迹放大后的样子，下半部分提供一些参数和保存轨迹的东西」）：在事件区点中事件时盖在音符区上。上半是
     * 选中的那几段（Shift / Ctrl 点相邻的）放大后的轨迹，前后的样子淡淡地画着；下半是点中那一段的拍、数值、缓动和工具，
     * 再下面是轨迹模板（存成模板、在播放头套用）。
     * The event editor over the note area: the picked events' curve magnified on top (adjacent ones picked together),
     * the clicked one's beats, values, ease and tools under it, then the trajectory templates.
     */
    void evPanel(float x, float top, float w, float h) {
        Session s = ed.s;
        Doc d = s.doc;
        int code = ed.evCode, kind = ed.evKind;
        List<Doc.Ev> list = Chan.list(d, code, kind);
        if (list == null || ed.evIdx < 0 || ed.evIdx >= list.size()) return;
        int[] r = ed.evRange(list.size());
        g.box(x, top, w, h, 6f, Gfx.BAR, Gfx.SEL_LINE);
        String head = ed.lineName(code) + " · " + Chan.longName(kind) + " · #" + (r[0] + 1)
            + (r[1] > r[0] ? " – #" + (r[1] + 1) : "");
        g.text(g.fit(head, 13, w - 60f), x + 12f, top + 16f, 13, Gfx.INK1);
        if (im.button("ev-x", x + w - 34f, top + 4f, 26f, 24f, "×", Im.GHOST, 15)) {
            ed.closeEv();
            return;
        }
        // the phone's panel is short: a small curve, so the fields under it are on screen
        float zt = top + 32f, zh = Gfx.PHONE ? Math.max(84f, (h - 32f) * 0.36f) : Math.max(200f, (h - 32f) * 0.42f);
        if (evPlain) zh = -6f;                              // numbers only
        Doc.DNote n = Chan.field(kind) ? null : d.byUid(code);
        if (!evPlain) zoom(list, r, n, kind, Chan.base(d, code, kind), x + 8f, zt, w - 16f, zh);
        float bt = zt + zh + 6f, bh = top + h - bt - 4f;
        float cx = CX, cw = CW, fx = FX, fw = FW, y0 = y;
        CX = x + 12f;
        CW = w - 24f;
        FX = CX + 82f;
        FW = CX + CW - FX;
        try {
            if (im.hover(x, bt, w, bh) && im.wheel != 0f) evScroll += im.wheel * 60f;
            if (im.down && EVPAN.equals(im.active)) {
                evScroll -= im.my - grab;
                grab = im.my;
            }
            im.pushClip(x, bt, w, bh);
            y = bt + 4f - evScroll;
            float yStart = y;
            Doc.Ev e = list.get(ed.evIdx);
            if (r[1] > r[0]) {
                caption("选了相邻的 " + (r[1] - r[0] + 1) + " 段（第 " + Im.fmt(list.get(r[0]).start) + " → "
                    + Im.fmt(list.get(r[1]).end) + " 拍），下面改的是 #" + (ed.evIdx + 1) + "。");
            } else if (!Gfx.PHONE && !evPlain) {
                caption("Shift 点事件区里的事件 = 一直选到那一段，Ctrl 点 = 加上紧挨着的一段，上面一起放大。");
            }
            int size = list.size();
            eventCard(s, list, e, kind, Chan.scale(kind), Chan.unit(kind));
            if (!evPlain && list.size() == size && list.indexOf(e) >= 0) trajectories(s, list, r, kind);
            // a press no widget took drags the page (a finger has no wheel)
            if (im.pressed && !im.rightPressed && im.active == null && im.hover(x, bt, w, bh)) {
                im.active = EVPAN;
                grab = im.my;
            }
            float maxS = Math.max(0f, y + evScroll - yStart - bh + 12f);
            evScroll = Math.max(0f, Math.min(evScroll, maxS));
            im.popClip();
        } finally {
            CX = cx;
            CW = cw;
            FX = fx;
            FW = fw;
            y = y0;
        }
    }

    /**
     * The picked events magnified, time going right and the value up (Kelvin 2026-12-11 「xy坐标反过来」): beat lines
     * numbered along the bottom, values on the left, the channel's value around them faint, the picked ones bright with
     * a dot at each end, the playhead.
     */
    private void zoom(List<Doc.Ev> list, int[] r, Doc.DNote n, int kind, float base, float zx, float zy, float zw,
                      float zh) {
        g.box(zx, zy, zw, zh, 5f, Gfx.FIELD, Gfx.ITEM_LINE);
        float t0 = list.get(r[0]).start, t1 = t0;
        for (int i = r[0]; i <= r[1]; i++) t1 = Math.max(t1, list.get(i).end);
        if (t1 - t0 < 0.25f) {
            t0 -= 0.5f;
            t1 += 0.5f;
        }
        float pad = (t1 - t0) * 0.06f, a = t0 - pad, b = t1 + pad;
        float px0 = zx + 52f, pw = zw - 64f, py0 = zy + 10f, ph = zh - 36f;
        int steps = Math.max(2, Math.round(pw / 3f));
        float[] vs = new float[steps + 1];
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (int k = 0; k <= steps; k++) {
            float t = a + (b - a) * k / steps;
            vs[k] = n != null ? Keyframes.valueAt(n, kind - Chan.POS, t) : LineKeys.valueAt(list, base, t);
            lo = Math.min(lo, vs[k]);
            hi = Math.max(hi, vs[k]);
        }
        for (int i = r[0]; i <= r[1]; i++) {
            Doc.Ev e = list.get(i);
            lo = Math.min(lo, Math.min(e.from, e.to));
            hi = Math.max(hi, Math.max(e.from, e.to));
        }
        if (hi - lo < 1e-3f) {                                     // flat: a few percent either side
            float d = Math.max(Math.abs(lo) * 0.25f, 5f / Chan.scale(kind));
            lo -= d;
            hi += d;
        }
        float vpad = (hi - lo) * 0.08f;
        lo -= vpad;
        hi += vpad;
        // beat lines: the snap step, wider until they are 14 px apart, numbered where 48 px apart; whole beats brighter
        float st = ed.step() > 0f ? ed.step() : 0.25f;
        while (st * pw / (b - a) < 14f) st *= 2f;
        float lst = st;
        while (lst * pw / (b - a) < 48f) lst *= 2f;
        for (float t = (float) Math.ceil(a / st) * st; t <= b; t += st) {
            float xx = zoomX(t, a, b, px0, pw);
            boolean whole = Math.abs(t - Math.round(t)) < 1e-3f, num = Math.abs(t / lst - Math.round(t / lst)) < 1e-3f;
            g.line(xx, py0, xx, py0 + ph, 1f, whole ? Gfx.SEL_LINE : Gfx.LINE2);
            if (num) g.text(Im.fmt(t), xx, py0 + ph + 14f, 10, whole ? Gfx.INK2 : Gfx.INK3, 1);
        }
        for (int k = 0; k <= 4; k++) {                             // values up the left
            float v = lo + vpad + (hi - lo - 2f * vpad) * k / 4f, vy = valY(v, lo, hi, py0, ph);
            g.line(px0, vy, px0 + pw, vy, 1f, Gfx.LINE2);
            g.text(Chan.show(kind, v), px0 - 5f, vy, 10, Gfx.INK3, 2);
        }
        float qx = 0f, qy = 0f;
        for (int k = 0; k <= steps; k++) {                         // the channel around them, faint
            float nx = zoomX(a + (b - a) * k / steps, a, b, px0, pw), ny = valY(vs[k], lo, hi, py0, ph);
            if (k > 0) g.line(qx, qy, nx, ny, 1.2f, Gfx.INK3);
            qx = nx;
            qy = ny;
        }
        for (int i = r[0]; i <= r[1]; i++) {                       // the picked ones
            Doc.Ev e = list.get(i);
            Color c = i == ed.evIdx ? Gfx.SYNC : Chan.color(kind);
            float sx = zoomX(e.start, a, b, px0, pw), sy = valY(e.from, lo, hi, py0, ph);
            for (int k = 1; k <= 48 && e.end > e.start; k++) {
                float t = e.start + (e.end - e.start) * k / 48f;
                float nx = zoomX(t, a, b, px0, pw), ny = valY(e.valueAt(t), lo, hi, py0, ph);
                g.line(sx, sy, nx, ny, 2.6f, c);
                sx = nx;
                sy = ny;
            }
            g.disc(zoomX(e.start, a, b, px0, pw), valY(e.from, lo, hi, py0, ph), 4.5f, c);
            g.disc(zoomX(e.end, a, b, px0, pw), valY(e.to, lo, hi, py0, ph), 4.5f, c);
        }
        float pb = ed.kf.beat();
        if (pb >= a && pb <= b) {
            float xx = zoomX(pb, a, b, px0, pw);
            g.line(xx, py0, xx, py0 + ph, 1.4f, Gfx.INK1);
        }
    }

    private static float zoomX(float t, float a, float b, float px0, float pw) {
        return px0 + (t - a) / (b - a) * pw;
    }

    private static float valY(float v, float lo, float hi, float py0, float ph) {
        return py0 + (hi - v) / (hi - lo) * ph;
    }

    /**
     * 轨迹模板 (Kelvin 2026-12-11, the card's 「存成轨迹模板」): the picked events saved under a name; each saved one put
     * on this channel from the playhead, continuing from the value there.
     */
    private void trajectories(Session s, List<Doc.Ev> list, int[] r, int kind) {
        y += 6f;
        g.line(CX, y, CX + CW, y, 1f, Gfx.LINE2);
        y += 12f;
        g.text("轨迹模板", CX, y + 7f, 12, Gfx.INK2);
        y += 22f;
        List<Trajectories.T> all = Trajectories.all();
        String def = "轨迹 " + (all.size() + 1);
        float bw = 120f;
        String nm = im.field("ev-tname", CX, y, CW - bw - 8f, 30f, trajName.isEmpty() ? def : trajName, "", false);
        if (nm != null) trajName = nm.trim();
        if (im.button("ev-tsave", CX + CW - bw, y, bw, 30f, "保存", Im.PRIMARY, 13)) {
            Trajectories.add(trajName.isEmpty() ? def : trajName, list, r[0], r[1]);
            im.toast("存好了：" + (trajName.isEmpty() ? def : trajName));
            trajName = "";
        }
        y += 38f;
        if (all.isEmpty()) {
            caption("还没有存过轨迹。存好之后在任何一条线的任何一列，走到想开始的拍，点「套用」：从播放头开始，接着那一拍"
                + "当时的数值；盖住的旧事件删掉，跨过两头的在那一拍截断。");
            return;
        }
        caption("套用 = 从播放头（第 " + Im.fmt(ed.kf.beat()) + " 拍）开始，放到这一列，接着那一拍当时的数值。");
        Trajectories.T apply = null, drop = null;
        for (int i = 0; i < all.size(); i++) {
            Trajectories.T t = all.get(i);
            g.box(CX, y, CW, 30f, 5f, Gfx.FIELD, Gfx.ITEM_LINE);
            g.text(g.fit(t.name, 12, CW - 220f), CX + 10f, y + 15f, 12, Gfx.INK1);
            g.text(t.segs.size() + " 段 · " + Im.fmt(t.length()) + " 拍", CX + CW - 150f, y + 15f, 11, Gfx.INK3, 2);
            if (im.button(new Im.Pair("ev-tapply", i), CX + CW - 140f, y + 3f, 100f, 24f, "套用", Im.NORMAL, 12)) {
                apply = t;
            }
            if (im.button(new Im.Pair("ev-tdel", i), CX + CW - 34f, y + 3f, 28f, 24f, "×", Im.GHOST, 14)) drop = t;
            y += 34f;
        }
        if (drop != null) Trajectories.remove(drop);
        if (apply != null) {
            Doc d = s.doc;
            float b = ed.kf.beat();
            Doc.DNote n = Chan.field(kind) ? null : d.byUid(ed.evCode);
            float v0 = n != null ? Keyframes.valueAt(n, kind - Chan.POS, b)
                : LineKeys.valueAt(list, Chan.base(d, ed.evCode, kind), b);
            s.mark();
            List<Doc.Ev> made = Trajectories.apply(apply, list, b, v0);
            for (Doc.Ev e : made) {
                float f = fit(kind, e.from), z = fit(kind, e.to);
                if (!Float.isNaN(f)) e.from = f;
                if (!Float.isNaN(z)) e.to = z;
            }
            ed.evIdx = list.indexOf(made.get(0));
            ed.evLo = ed.evIdx;
            ed.evHi = list.indexOf(made.get(made.size() - 1));
            s.changed(false);
            im.toast("套用了「" + apply.name + "」，从第 " + Im.fmt(b) + " 拍起");
        }
    }

    /** @return {@code v} made valid for the channel (opacity 0–1), NaN with a toast when it cannot be. */
    private float fit(int kind, float v) {
        if (kind == Chan.ALPHA || kind == Chan.NALPHA || kind == Chan.FX_TRAIL) return clamp(v, 0f, 1f);
        if (kind == Chan.FX_GLITCH || kind == Chan.FX_DIST || kind == Chan.WIDTH) return Math.max(0f, v);
        if (kind == Chan.SCALE && v <= 0f) {
            im.toast("倍数要大于 0");
            return Float.NaN;
        }
        return v;
    }

    /** The picked event's beats, values, ease and the rpe-next tools. */
    private void eventCard(Session s, List<Doc.Ev> list, Doc.Ev e, int kind, float sc, String unit) {
        int idx = list.indexOf(e);
        if (evPlain) {
            eventColumn(s, list, e, kind, sc, unit, idx);
            return;
        }
        float w2 = (CW - 8f) / 2f, w3 = (CW - 16f) / 3f;
        g.text("开始拍 · 结束拍", CX, y + 7f, 11, Gfx.INK3);
        y += 18f;
        float a = im.num(new Im.Pair("e-s", idx), CX, y, w2, 30f, e.start, "拍");
        float z = im.num(new Im.Pair("e-e", idx), CX + w2 + 8f, y, w2, 30f, e.end, "拍");
        y += 38f;
        g.text("起始值 · 结束值", CX, y + 7f, 11, Gfx.INK3);
        y += 18f;
        float f0 = im.num(new Im.Pair("e-a", idx), CX, y, w2, 30f, round2(e.from * sc), unit);
        float f1 = im.num(new Im.Pair("e-b", idx), CX + w2 + 8f, y, w2, 30f, round2(e.to * sc), unit);
        y += 38f;
        g.text("缓动（最右边自己填指数，1 = 匀速）", CX, y + 7f, 11, Gfx.INK3);
        y += 18f;
        float w6 = (CW - 40f) / 6f, ex = Float.NaN;
        for (int i = 0; i < Keyframes.EASES.length; i++) {
            boolean cur = Math.abs(e.exp - Keyframes.EASES[i]) < 1e-3f;
            if (im.button(new Im.Pair("e-ease", i), CX + i * (w6 + 8f), y, w6, 30f, Keyframes.EASE_NAMES[i],
                cur ? Im.ON : Im.NORMAL, 11)) ex = Keyframes.EASES[i];
        }
        float tx = im.num(new Im.Pair("e-exp", idx), CX + 5f * (w6 + 8f), y, w6, 30f, e.exp, "");
        if (tx > 0f) ex = tx;
        else if (!Float.isNaN(tx)) im.toast("指数要大于 0");
        y += 40f;
        if (!Float.isNaN(f0)) f0 = fit(kind, f0 / sc);
        if (!Float.isNaN(f1)) f1 = fit(kind, f1 / sc);
        if (!Float.isNaN(a) || !Float.isNaN(z) || !Float.isNaN(f0) || !Float.isNaN(f1) || !Float.isNaN(ex)) {
            s.mark();
            if (!Float.isNaN(a)) e.start = a;
            if (!Float.isNaN(z)) e.end = z;
            if (!Float.isNaN(a) || !Float.isNaN(z)) e.flow = Float.NaN;
            if (!Float.isNaN(f0)) e.from = f0;
            if (!Float.isNaN(f1)) e.to = f1;
            if (hook && !Float.isNaN(f0)) e.to = f0;
            else if (hook && !Float.isNaN(f1)) e.from = f1;
            if (!Float.isNaN(ex)) e.exp = ex;
            if (e.end < e.start) {
                float t = e.start;
                e.start = e.end;
                e.end = t;
            }
            resort(s, list, e);
        }
        String act = null;
        if (im.button("e-glue", CX, y, w3, 30f, "粘合前一事件", Im.NORMAL, 12)) act = "glue";
        if (im.button("e-cut", CX + w3 + 8f, y, w3, 30f, "切割", Im.NORMAL, 12)) act = "cut";
        if (im.button("e-swap", CX + 2f * (w3 + 8f), y, w3, 30f, "首尾交换", Im.NORMAL, 12)) act = "swap";
        y += 38f;
        if (im.button("e-hook", CX, y, w3, 30f, hook ? "钩定 ✓" : "钩定", hook ? Im.ON : Im.NORMAL, 12)) hook = !hook;
        float f = im.num(new Im.Pair("e-mul", idx), CX + w3 + 8f, y, w3, 30f, 1f, "数值 ×");
        if (im.button("e-del", CX + 2f * (w3 + 8f), y, w3, 30f, "删除", Im.DANGER, 12)) act = "del";
        y += 40f;
        // a phone has no room for it (Kelvin 2026-12-19 「底下的这一行字可以不要了」)
        if (!Gfx.PHONE) caption("粘合：开头接到前一段的结尾（时间和数值）。切割：在播放头切成两段。钩定：起始值和结束值一起改。"
            + "数值 ×：两个值都乘这个数。");
        float nf = Float.isNaN(f) ? f : fit(kind, e.from * f), nt = Float.isNaN(f) ? f : fit(kind, e.to * f);
        if (!Float.isNaN(nf) && !Float.isNaN(nt)) {
            s.mark();
            e.from = nf;
            e.to = nt;
            s.changed(false);
        }
        eventAct(s, list, e, idx, act);
    }

    /**
     * 手机弹窗里的事件数字页（Kelvin 2026-12-19「开始拍/结束/起始值这些放在一竖列」）：每个数一行，缓动三个一行，
     * 工具两个一行。
     * The phone window's numbers page: one number a row, the eases three a row, the tools two a row.
     */
    private void eventColumn(Session s, List<Doc.Ev> list, Doc.Ev e, int kind, float sc, String unit, int idx) {
        float lw = 58f, fx = CX + lw, fw = CW - lw;
        g.text("开始拍", CX, y + 15f, 12, Gfx.INK2);
        float a = im.num(new Im.Pair("e-s", idx), fx, y, fw, 30f, e.start, "拍");
        y += 36f;
        g.text("结束拍", CX, y + 15f, 12, Gfx.INK2);
        float z = im.num(new Im.Pair("e-e", idx), fx, y, fw, 30f, e.end, "拍");
        y += 36f;
        g.text("起始值", CX, y + 15f, 12, Gfx.INK2);
        float f0 = im.num(new Im.Pair("e-a", idx), fx, y, fw, 30f, round2(e.from * sc), unit);
        y += 36f;
        g.text("结束值", CX, y + 15f, 12, Gfx.INK2);
        float f1 = im.num(new Im.Pair("e-b", idx), fx, y, fw, 30f, round2(e.to * sc), unit);
        y += 38f;
        g.text("缓动（最后一格自己填指数）", CX, y + 7f, 11, Gfx.INK3);
        y += 18f;
        float w3 = (CW - 12f) / 3f, w2 = (CW - 6f) / 2f, ex = Float.NaN;
        for (int i = 0; i < Keyframes.EASES.length; i++) {
            boolean cur = Math.abs(e.exp - Keyframes.EASES[i]) < 1e-3f;
            if (im.button(new Im.Pair("e-ease", i), CX + i % 3 * (w3 + 6f), y + i / 3 * 36f, w3, 30f,
                Keyframes.EASE_NAMES[i], cur ? Im.ON : Im.NORMAL, 11)) ex = Keyframes.EASES[i];
        }
        int last = Keyframes.EASES.length;
        float tx = im.num(new Im.Pair("e-exp", idx), CX + last % 3 * (w3 + 6f), y + last / 3 * 36f, w3, 30f, e.exp, "");
        if (tx > 0f) ex = tx;
        else if (!Float.isNaN(tx)) im.toast("指数要大于 0");
        y += (last / 3 + 1) * 36f + 4f;
        if (!Float.isNaN(f0)) f0 = fit(kind, f0 / sc);
        if (!Float.isNaN(f1)) f1 = fit(kind, f1 / sc);
        if (!Float.isNaN(a) || !Float.isNaN(z) || !Float.isNaN(f0) || !Float.isNaN(f1) || !Float.isNaN(ex)) {
            s.mark();
            if (!Float.isNaN(a)) e.start = a;
            if (!Float.isNaN(z)) e.end = z;
            if (!Float.isNaN(a) || !Float.isNaN(z)) e.flow = Float.NaN;
            if (!Float.isNaN(f0)) e.from = f0;
            if (!Float.isNaN(f1)) e.to = f1;
            if (hook && !Float.isNaN(f0)) e.to = f0;
            else if (hook && !Float.isNaN(f1)) e.from = f1;
            if (!Float.isNaN(ex)) e.exp = ex;
            if (e.end < e.start) {
                float t = e.start;
                e.start = e.end;
                e.end = t;
            }
            resort(s, list, e);
        }
        String act = null;
        if (im.button("e-glue", CX, y, w2, 30f, "粘合前一事件", Im.NORMAL, 12)) act = "glue";
        if (im.button("e-cut", CX + w2 + 6f, y, w2, 30f, "切割", Im.NORMAL, 12)) act = "cut";
        y += 36f;
        if (im.button("e-swap", CX, y, w2, 30f, "首尾交换", Im.NORMAL, 12)) act = "swap";
        if (im.button("e-hook", CX + w2 + 6f, y, w2, 30f, hook ? "钩定 ✓" : "钩定", hook ? Im.ON : Im.NORMAL, 12)) {
            hook = !hook;
        }
        y += 36f;
        float f = im.num(new Im.Pair("e-mul", idx), CX, y, w2, 30f, 1f, "数值 ×");
        if (im.button("e-del", CX + w2 + 6f, y, w2, 30f, "删除", Im.DANGER, 12)) act = "del";
        y += 40f;
        float nf = Float.isNaN(f) ? f : fit(kind, e.from * f), nt = Float.isNaN(f) ? f : fit(kind, e.to * f);
        if (!Float.isNaN(nf) && !Float.isNaN(nt)) {
            s.mark();
            e.from = nf;
            e.to = nt;
            s.changed(false);
        }
        eventAct(s, list, e, idx, act);
    }

    /** One of the event card's tools: glue, cut, swap, del. */
    private void eventAct(Session s, List<Doc.Ev> list, Doc.Ev e, int idx, String act) {
        if (act == null) return;
        Doc.Ev prev = idx > 0 ? list.get(idx - 1) : null;
        float b = ed.kf.beat();
        if (act.equals("glue") && prev == null) {
            im.toast("前面没有事件");
        } else if (act.equals("cut") && !(e.start < b && b < e.end)) {
            im.toast("播放头（第 " + Im.fmt(b) + " 拍）不在这段事件里");
        } else {
            s.mark();
            switch (act) {
                case "glue":
                    if (prev.end < e.end) e.start = prev.end;
                    e.from = prev.to;
                    e.flow = Float.NaN;
                    break;
                case "cut":
                    float v = e.valueAt(b);
                    Doc.Ev t = new Doc.Ev(b, e.end, v, e.to, e.exp);
                    t.rel = e.rel;
                    e.end = b;
                    e.to = v;
                    e.flow = Float.NaN;
                    list.add(t);
                    break;
                case "swap":
                    float x = e.from;
                    e.from = e.to;
                    e.to = x;
                    break;
                default:
                    list.remove(e);
                    ed.evIdx = -1;
                    s.changed(false);
                    return;
            }
            resort(s, list, e);
        }
    }

    private void resort(Session s, List<Doc.Ev> list, Doc.Ev e) {
        list.sort((p, q) -> Float.compare(p.start, q.start));
        ed.evIdx = list.indexOf(e);
        s.changed(false);
    }

    /** 垂判 switches (CHART_FORMAT §4.1): every one in order, the picked one's beat and state. */
    private void vjCard(Session s, Doc d) {
        caption("垂判（默认，Kelvin 2026-12-11）：整列判定，离线多远都算。无垂判：手指只算离判定线上下各 "
            + Chan.show(Chan.UP, GameEngine.ZONE_HALF) + " 以内的，要用就加一个切换点。在底部时间轴「垂判」一行双击加切换点（切到和那一拍相反的一种），拖着挪，右键删；"
            + "切换前 1 秒屏幕中间"
            + "有粉色箭头提示。");
        int idx = ed.evKind == Chan.VJ && ed.evIdx < d.vjudge.size() ? ed.evIdx : -1;
        for (int i = 0; i < d.vjudge.size(); i++) {
            float[] v = d.vjudge.get(i);
            boolean on = i == idx;
            g.box(CX + 2f, y, CW - 4f, 28f, 5f, on ? Gfx.ITEM_ON : Gfx.FIELD, on ? Chan.VJ_INK : Gfx.ITEM_LINE);
            g.text("第 " + Im.fmt(v[0]) + " 拍起    " + (v[1] > 0f ? "垂判" : "无垂判"), CX + 12f, y + 14f, 12,
                on ? Gfx.INK1 : Gfx.INK2);
            if (im.click(new Im.Pair("e-vj", i), CX + 2f, y, CW - 4f, 28f)) {
                ed.evKind = Chan.VJ;
                ed.evIdx = idx = i;
            }
            y += 32f;
        }
        if (d.vjudge.isEmpty()) caption("整首都是垂判。");
        if (idx < 0) return;
        float[] v = d.vjudge.get(idx);
        y += 6f;
        float w3 = (CW - 16f) / 3f;
        float nb = im.num(new Im.Pair("e-vjb", idx), CX, y, w3, 30f, v[0], "拍");
        boolean flip = im.button("e-vjo", CX + w3 + 8f, y, w3, 30f, v[1] > 0f ? "垂判" : "无垂判",
            v[1] > 0f ? Im.ON : Im.NORMAL, 12);
        boolean del = im.button("e-vjx", CX + 2f * (w3 + 8f), y, w3, 30f, "删除", Im.DANGER, 12);
        y += 40f;
        if (del) {
            s.mark();
            d.vjudge.remove(idx);
            ed.evIdx = -1;
            s.changed(false);
        } else if (!Float.isNaN(nb) || flip) {
            s.mark();
            if (!Float.isNaN(nb)) v[0] = nb;
            if (flip) v[1] = v[1] > 0f ? 0f : 1f;
            d.vjudge.sort((p, q) -> Float.compare(p[0], q[0]));
            ed.evIdx = d.vjudge.indexOf(v);
            s.changed(false);
        }
    }

    // ================================================================== 场地

    private void fieldTab() {
        Session s = ed.s;
        Doc d = s.doc;
        // unlimited: also the lanes the game lays out without a declaration (default width)
        java.util.TreeSet<Integer> idSet = new java.util.TreeSet<>();
        for (Doc.DLane x : d.lanes) idSet.add(x.id);
        if (d.laneCount == 0) {
            LaneLayout lay = ed.pv.engine().layout();
            for (int i = 0; i < lay.count(); i++) if (lay.active(i)) idSet.add(lay.idAt(i)); // on screen now
        }
        Integer[] ids = idSet.toArray(new Integer[0]);
        if (EditorScreen.rows()) {                   // 写谱: the whole song's events first (Kelvin 2026-12-10)
            title("垂判 / 无垂判", d.vjudge.size() + " 个切换点");
            vjCard(s, d);
            divider();
            globalRows(s, d);
            divider();
            shakeCard();
            return;                                  // 写谱: no 轨道 part (Kelvin 2026-12-10: 「轨道那部分不要了」)
        }
        title("轨道", ids.length + " 条");
        // only 无限轨 now (Kelvin 2026-12-10: 「有限轨的option去掉」); an old 有限轨 chart can still turn into one
        if (d.laneCount > 0) {
            if (im.button("f-unlimit", CX, y, 160f, 30f, "改成无限轨", Im.NORMAL, 12)) {
                s.mark();
                d.laneCount = 0;
                s.changed(false);
            }
            g.text("有限轨 " + d.laneCount + " 条（旧谱面）", CX + 174f, y + 15f, 13, Gfx.INK2);
        } else if (im.button("f-tidy", CX, y, CW, 30f, "整理轨道", Im.NORMAL, 12)) tidyLanes(s, d);
        y += 38f;
        int n = ids.length, rows = Math.max(1, (n + 8) / 9), per = Math.max(1, (n + rows - 1) / rows);
        float cw = CW / per;
        for (int r = 0; r * per < n; r++) {
            g.box(CX, y, CW, 32f, 6f, Gfx.FIELD, Gfx.BTN_LINE);
            for (int i = r * per; i < Math.min(n, (r + 1) * per); i++) {
                int id = ids[i];
                float x = CX + (i - r * per) * cw;
                boolean on = id == s.laneSel;
                boolean hv = im.hover(x, y, cw, 32f);
                if (on) g.box(x + 1f, y + 1f, cw - 2f, 30f, 4f, Gfx.SEL, Gfx.GND);
                else if (hv) g.rrect(x + 1f, y + 1f, cw - 2f, 30f, 4f, Gfx.BTN);
                if (hv) im.cursor(Cursor.SystemCursor.Hand);
                g.text(EditorScreen.laneName(id), x + cw * 0.5f, y + 16f, 12,
                    on ? Gfx.INK1 : d.lane(id) != null ? Gfx.INK2 : Gfx.INK3, 1);
                if (s.lanePick.contains(id) && !on) g.stroke(x + 2f, y + 2f, cw - 4f, 28f, 4f, 1.5f, Gfx.GND, 0.8f);
                if (im.click(new Im.Pair("f-lane", id), x, y, cw, 32f)) pickLane(s, ids, id, on);
            }
            y += 36f;
        }
        y += 4f;
        boolean pair = s.lanePick.size() == 2 && d.adjacent(s.lanePick.first(), s.lanePick.last());
        float bw = (CW - 8f) / 2f;
        if (im.button("f-ins0", CX, y, bw, 30f, "插入0号轨", d.lane(0) == null ? Im.NORMAL : Im.GHOST, 12)) {
            if (d.lane(0) != null) im.toast("已经有 0 号轨了");
            else insertLane(s, d, -1, 1);
        }
        String pairText = pair
            ? "在 " + EditorScreen.laneName(s.lanePick.first()) + " 和 " + EditorScreen.laneName(s.lanePick.last())
            + " 之间插入" : "在两条之间插入";
        if (im.button("f-ins", CX + bw + 8f, y, bw, 30f, pairText, pair ? Im.NORMAL : Im.GHOST, 12)) {
            if (pair) insertLane(s, d, s.lanePick.first(), s.lanePick.last());
            else im.toast("先按住 Ctrl 点选相邻的两条轨道");
        }
        y += 38f;
        if (d.laneCount > 0) caption("有限轨：只有这 " + d.laneCount + " 条轨道，音符不能放到别的轨道上。改总数时，要删掉的轨道上有音符会先问你。");
        else caption("无限轨：轨道从中轴往两边排，每条宽度固定（默认 240），画面露出几条就画几条，外面的轨道也在。音符可以放到任何编号的轨道。「整理轨道」删掉没放音符、整首歌都不在画面上的轨道。");
        caption("点编号选一条轨道改宽度和透明度。插入的轨道从当前拍开始，1 拍内从 0 长到两边轨道的平均宽度；插在别的两条之间时，外侧轨道连同音符顺延一个编号。");
        Doc.DLane l = d.lane(s.laneSel);
        if (s.lanePick.size() > 1) partialScale(s, d);
        else if (l != null) laneCard(s, d, l);
        else if (s.laneSel != Session.NO_LANE && d.laneCount == 0 && idSet.contains(s.laneSel)) {
            caption("轨道 " + EditorScreen.laneName(s.laneSel) + " 用默认设置（宽 " + Im.fmt(Lane.DEFAULT_WIDTH)
                + "），要单独改宽度或透明度就点下面。");
            if (im.button("f-make", CX, y, 160f, 30f, "单独设置这条轨道", Im.NORMAL, 12)) {
                s.mark();
                d.ensureLane(s.laneSel);
                s.changed(false);
            }
            y += 40f;
        }
        if (EditorScreen.rows()) return;             // 写谱: the 判定线 have their own events in the event area
        divider();
        globalRows(s, d);
        divider();
        title("判定线", null);
        lineRow(s, 0, "上线 y", Gfx.INK1);
        lineRow(s, 1, "下线 y", Gfx.GND);
        caption("高度从屏幕底往上量，100% = 一个屏幕高。判定区 = 线上下各 " + Chan.show(Chan.UP, GameEngine.ZONE_HALF)
            + "（跟着线动）");
        divider();
        shakeCard();
    }

    /** 全局缩放 and 镜头平移, whole-song values with their events. */
    private void globalRows(Session s, Doc d) {
        title("全局缩放", null);
        lineRow(s, 3, "倍数", Gfx.FX);
        caption(d.laneCount > 0 ? "有限轨的轨道分满「画面宽 × 倍数」，以中轴为准；点右边加事件让它随时间变。"
            : "所有轨道的宽度一起乘这个倍数，以中轴为准；点右边加事件让它随时间变。");
        divider();
        title("镜头平移", null);
        lineRow(s, 2, "平移", Gfx.INK2);
        caption("中轴（0 那条线，-0.5 和 0.5 轨之间）离画面中心多远，100% = 一个屏幕宽，正数往右，所有轨道跟着移；点右边加事件让它随时间"
            + "移动。全局事件都是绝对拍。写谱时 Alt + ← / → 一次平移正好一条轨道。");
    }

    private void laneCard(Session s, Doc d, Doc.DLane l) {
        LaneLayout lay = ed.pv.engine().layout();
        int li = lay.indexOf(l.id);
        g.box(CX, y, CW, 34f, 6f, Gfx.ITEM_ON, Gfx.GND);
        g.text(EditorScreen.laneName(l.id), CX + 12f, y + 17f, 13, Gfx.GND);
        g.text("宽 " + Im.fmt(l.width) + " · 透明 " + Im.fmt(l.opacity), CX + 44f, y + 17f, 12, Gfx.INK1);
        if (li >= 0) g.text("此刻 " + Math.round(lay.width(li)), CX + CW - 12f, y + 17f, 12, Gfx.INK3, 2);
        y += 42f;
        if (l.insert != null) insertEditor(s, l);
        float w = l.insert != null ? Float.NaN : num("f-w", d.laneCount > 0 ? "宽度权重" : "宽度", l.width, "基础");
        if (!Float.isNaN(w)) {
            if (w >= 0f) {
                s.mark();
                l.width = w;
                s.changed(false);
            } else im.toast("宽度不能小于 0");
        }
        float o = num("f-o", "透明度", l.opacity, "只影响轨道装饰");
        if (!Float.isNaN(o)) {
            s.mark();
            l.opacity = Math.max(0f, Math.min(1f, o));
            s.changed(false);
        }
        evGroup("f-wev", "宽度事件 Width", Gfx.FX, l.widthEv, null, CH_LANE, l.width);
        evGroup("f-oev", "透明事件 Opacity", Gfx.INK2, l.opacityEv, null, CH_LANE, l.opacity);
        if (l.delete != null) deleteEditor(s, l);
        else {
            if (im.button("f-dl", CX, y, CW, 30f, "+ 删除轨道事件（从当前拍开始）", Im.NORMAL, 12)) {
                deleteLane(s, l, ed.snap(ed.beat));
            }
            y += 40f;
        }
        if (l.insert != null) {
            if (im.button("f-del", CX, y, 160f, 30f, "删掉插入的轨道", Im.GHOST, 12)) removeLane(s, d, l.id);
            y += 40f;
        } else if (d.laneCount == 0) {
            if (im.button("f-del", CX, y, 160f, 30f, "恢复默认（宽 " + Im.fmt(Lane.DEFAULT_WIDTH) + "）", Im.GHOST, 12)) {
                resetLane(s, d, l);
            }
            y += 40f;
        }
    }

    /** An inserted lane's insertion (§3.6), edited like an event; its final size is the lane's width. */
    private void insertEditor(Session s, Doc.DLane l) {
        Doc.Ev e = l.insert;
        float w2 = (CW - 8f) / 2f, w3 = (CW - 16f) / 3f;
        float a = im.num("f-is", CX, y, w2, 30f, e.start, "拍");
        float b = im.num("f-ie", CX + w2 + 8f, y, w2, 30f, e.end, "拍");
        y += 36f;
        float f0 = im.num("f-ia", CX, y, w3, 30f, e.from, "");
        float f1 = im.num("f-ib", CX + w3 + 8f, y, w3, 30f, l.width, "");
        float ex = im.num("f-ip", CX + 2f * (w3 + 8f), y, w3, 30f, e.exp, "");
        y += 34f;
        g.text("插入：开始拍 · 结束拍 / 初始大小 · 最终大小 · 增长速度", CX, y + 7f, 11, Gfx.INK3);
        y += 22f;
        caption("结束拍等于开始拍、或初始大小等于最终大小时一下子出现；插完以后就是普通轨道，下面的宽度事件从那时起生效。插入开始前别在这条轨道上放音符。");
        if (Float.isNaN(a) && Float.isNaN(b) && Float.isNaN(f0) && Float.isNaN(f1) && Float.isNaN(ex)) return;
        if (f0 < 0f || f1 < 0f || ex <= 0f) {
            im.toast(ex <= 0f ? "增长速度（指数）要大于 0" : "大小不能小于 0");
            return;
        }
        s.mark();
        if (!Float.isNaN(a)) e.start = a;
        if (!Float.isNaN(b)) e.end = b;
        if (e.end < e.start) {
            float t = e.start;
            e.start = e.end;
            e.end = t;
        }
        if (!Float.isNaN(f0)) e.from = f0;
        if (!Float.isNaN(f1)) l.width = e.to = f1;
        if (!Float.isNaN(ex)) e.exp = ex;
        s.changed(false);
    }

    /**
     * A lane's deletion (§3.7), edited like an event: from its start it overrides the width, and after its end the lane
     * is gone.
     */
    private void deleteEditor(Session s, Doc.DLane l) {
        Doc.Ev e = l.delete;
        float w2 = (CW - 8f) / 2f, w3 = (CW - 16f) / 3f;
        float a = im.num("f-ds", CX, y, w2, 30f, e.start, "拍");
        float b = im.num("f-de", CX + w2 + 8f, y, w2, 30f, e.end, "拍");
        y += 36f;
        float f0 = im.num("f-da", CX, y, w3, 30f, e.from, "");
        float f1 = im.num("f-db", CX + w3 + 8f, y, w3, 30f, e.to, "");
        float ex = im.num("f-dp", CX + 2f * (w3 + 8f), y, w3, 30f, e.exp, "");
        y += 34f;
        g.text("删除：开始拍 · 结束拍 / 开始宽度 · 最后宽度 · 速度", CX, y + 7f, 11, Gfx.INK3);
        y += 22f;
        caption("从开始拍起轨道按这里缩小，宽度事件不再起作用；结束拍以后这条轨道就没了，两边合拢，屏幕里的轨道一起变宽。删完以后别在这条轨道上放音符。");
        boolean undo = im.button("f-dx", CX, y, 160f, 30f, "取消删除", Im.GHOST, 12);
        y += 40f;
        if (undo) {
            s.mark();
            l.delete = null;
            s.changed(false);
            return;
        }
        if (Float.isNaN(a) && Float.isNaN(b) && Float.isNaN(f0) && Float.isNaN(f1) && Float.isNaN(ex)) return;
        if (f0 < 0f || f1 < 0f || ex <= 0f) {
            im.toast(ex <= 0f ? "速度（指数）要大于 0" : "宽度不能小于 0");
            return;
        }
        s.mark();
        if (!Float.isNaN(a)) e.start = a;
        if (!Float.isNaN(b)) e.end = b;
        if (e.end < e.start) {
            float t = e.start;
            e.start = e.end;
            e.end = t;
        }
        if (!Float.isNaN(f0)) e.from = f0;
        if (!Float.isNaN(f1)) e.to = f1;
        if (!Float.isNaN(ex)) e.exp = ex;
        s.changed(false);
    }

    /** Starts deleting lane {@code l} at {@code beat}: within 1 beat from its width there to 0 (§3.7). */
    void deleteLane(Session s, Doc.DLane l, float beat) {
        int li = s.chart != null ? s.chart.laneIndexOf(l.id) : -1;
        float w = li >= 0 ? s.chart.lane(li).widthAt(beat) : l.width;
        s.mark();
        l.delete = new Doc.Ev(beat, beat + 1f, w, 0f, 1f);
        s.changed(false);
        im.toast("轨道 " + EditorScreen.laneName(l.id) + " 从第 " + Im.fmt(beat) + " 拍开始删除，1 拍内收起");
    }

    /** Inserts a lane between the adjacent lanes {@code a} &lt; {@code b} at the playhead and selects it. */
    void insertLane(Session s, Doc d, int a, int b) {
        s.mark();
        int id = d.insertLane(a, b, ed.snap(ed.beat));
        s.lanePick.clear();
        s.laneSel = id;
        s.changed(false);
        im.toast("已插入 " + EditorScreen.laneName(id) + " 轨" + (id == a || id == b ? "，外侧轨道和音符顺延一个编号" : ""));
    }

    /** Removes an inserted lane (asking first when notes are on it); the lanes further out move back in. */
    void removeLane(Session s, Doc d, int id) {
        int on = 0;
        for (Doc.DNote x : d.notes) if (x.inLane() && x.lane == id) on++;
        Runnable apply = () -> {
            s.mark();
            d.removeLane(id);
            s.sel.removeIf(u -> d.byUid(u) == null);
            s.lanePick.clear();
            s.laneSel = Session.NO_LANE;
            s.changed(false);
        };
        if (on == 0) {
            apply.run();
            return;
        }
        Im.Modal m = new Im.Modal("删掉插入的轨道？",
            "轨道 " + EditorScreen.laneName(id) + " 上的 " + on + " 个音符会一起删掉，外侧轨道往回挪一个编号（可以撤销）。",
            new String[]{"删掉", "取消"}, (bt, t) -> {
                if (bt == 0) apply.run();
            });
        m.danger = 0;
        m.primary = 1;
        im.open(m);
    }

    /** Chip click: plain = select one, Ctrl = add / remove, Shift = the range from the selected one. */
    private void pickLane(Session s, Integer[] ids, int id, boolean on) {
        if (im.ctrl) {
            if (s.lanePick.isEmpty() && s.laneSel != Session.NO_LANE) s.lanePick.add(s.laneSel);
            if (!s.lanePick.remove(id)) s.lanePick.add(id);
            s.laneSel = s.lanePick.contains(id) ? id : s.lanePick.isEmpty() ? Session.NO_LANE : s.lanePick.first();
        } else if (im.shift && s.laneSel != Session.NO_LANE) {
            int a = java.util.Arrays.asList(ids).indexOf(s.laneSel), b = java.util.Arrays.asList(ids).indexOf(id);
            s.lanePick.clear();
            if (a < 0) a = b;
            for (int i = Math.min(a, b); i <= Math.max(a, b); i++) s.lanePick.add(ids[i]);
        } else {
            s.lanePick.clear();
            s.laneSel = on ? Session.NO_LANE : id;
        }
    }

    private float psStart = Float.NaN, psEnd, psFrom = 1f, psTo = 0.8f, psExp = 1f;

    /** 部分缩放: one width event on every picked lane, as a multiple of each lane's own width. */
    private void partialScale(Session s, Doc d) {
        StringBuilder names = new StringBuilder();
        for (int id : s.lanePick) names.append(names.length() > 0 ? " " : "").append(EditorScreen.laneName(id));
        g.box(CX, y, CW, 34f, 6f, Gfx.ITEM_ON, Gfx.GND);
        g.text("部分缩放", CX + 12f, y + 17f, 13, Gfx.GND);
        g.text(s.lanePick.size() + " 条：" + g.fit(names.toString(), 12, CW - 120f), CX + 84f, y + 17f, 12, Gfx.INK1);
        y += 42f;
        if (Float.isNaN(psStart)) {
            psStart = ed.snap(ed.beat);
            psEnd = psStart + 2f;
        }
        float v = num("f-ps-s", "开始拍", psStart, "拍");
        if (!Float.isNaN(v)) psStart = v;
        v = num("f-ps-e", "结束拍", psEnd, "拍");
        if (!Float.isNaN(v)) psEnd = v;
        v = num("f-ps-f0", "起始倍数", psFrom, "× 轨道宽");
        if (!Float.isNaN(v)) psFrom = v;
        v = num("f-ps-f1", "结束倍数", psTo, "× 轨道宽");
        if (!Float.isNaN(v)) psTo = v;
        v = num("f-ps-x", "指数", psExp, "1 = 匀速");
        if (!Float.isNaN(v)) psExp = v;
        if (im.button("f-ps-now", CX, y, 120f, 30f, "从播放头开始", Im.GHOST, 12)) {
            float len = psEnd - psStart;
            psStart = ed.snap(ed.beat);
            psEnd = psStart + (len > 0f ? len : 2f);
        }
        if (im.button("f-ps-go", CX + 128f, y, CW - 128f, 30f, "给这 " + s.lanePick.size() + " 条轨道加宽度事件",
            Im.PRIMARY, 12)) {
            applyPartialScale(s, d);
        }
        y += 40f;
        caption("宽度 = 轨道自己的宽 × 倍数（240 × 0.8 = 192），结束后保持；要变回去，就在后面再加一段 0.8 → 1。点编号时按住 Ctrl 多选，Shift 连选。");
    }

    void applyPartialScale(Session s, Doc d) {
        if (!(psEnd > psStart)) {
            im.toast("结束拍要晚于开始拍");
            return;
        }
        if (psFrom < 0f || psTo < 0f) {
            im.toast("倍数不能小于 0");
            return;
        }
        s.mark();
        for (int id : s.lanePick) {
            d.ensureLane(id);
            Doc.DLane l = d.lane(id);
            l.widthEv.add(new Doc.Ev(psStart, psEnd, l.width * psFrom, l.width * psTo, psExp));
        }
        s.changed(false);
        im.toast("已给 " + s.lanePick.size() + " 条轨道加宽度事件");
    }

    /**
     * Switches to {@code n} finite lanes ({@link Doc#laneSet}); lanes outside the set go, and when
     * notes sit on them the charter is asked first (those notes go with them).
     */
    void setLaneCount(Session s, Doc d, int n) {
        if (n < 1 || n > 64) {
            im.toast("轨道总数要在 1 到 64 之间");
            return;
        }
        int[] ids = Doc.laneSet(n);
        java.util.HashSet<Integer> keep = new java.util.HashSet<>();
        for (int id : ids) keep.add(id);
        java.util.TreeMap<Integer, Integer> hit = new java.util.TreeMap<>();
        for (Doc.DNote x : d.notes) if (x.inLane() && !keep.contains(x.lane)) hit.merge(x.lane, 1, Integer::sum);
        Runnable apply = () -> {
            s.mark();
            d.notes.removeIf(x -> x.inLane() && !keep.contains(x.lane));
            d.lanes.removeIf(x -> !keep.contains(x.id));
            for (int id : ids) d.ensureLane(id);
            d.laneCount = n;
            s.sel.removeIf(u -> d.byUid(u) == null);
            if (!keep.contains(s.laneSel)) s.laneSel = Session.NO_LANE;
            s.changed(false);
        };
        if (hit.isEmpty()) {
            apply.run();
            return;
        }
        int total = 0;
        StringBuilder names = new StringBuilder();
        for (java.util.Map.Entry<Integer, Integer> e : hit.entrySet()) {
            total += e.getValue();
            if (names.length() > 0) names.append("、");
            names.append(EditorScreen.laneName(e.getKey()));
        }
        Im.Modal m = new Im.Modal("删掉这些轨道上的音符？",
            "改成 " + n + " 条轨道会去掉 " + names + " 轨，上面的 " + total + " 个音符会一起删掉（可以撤销）。",
            new String[]{"删掉并改成 " + n + " 条", "取消"}, (b, t) -> {
                if (b == 0) apply.run();
            });
        m.danger = 0;
        m.primary = 1;
        im.open(m);
    }

    /** 整理轨道 (unlimited lanes): asks, then drops the declared lanes {@link #lanesToTidy} finds. */
    void tidyLanes(Session s, Doc d) {
        java.util.TreeSet<Integer> kept = new java.util.TreeSet<>(), drop = lanesToTidy(d, kept);
        if (drop.isEmpty()) {
            im.toast(kept.isEmpty() ? "没有要整理的轨道" : laneNames(kept) + " 有自己的设置，删了会改变画面，没有删");
            return;
        }
        String msg = "删掉 " + drop.size() + " 条没放音符、整首歌都不会出现在画面上的轨道：" + laneNames(drop) + "（可以撤销）。";
        if (!kept.isEmpty()) msg += laneNames(kept) + " 也没用过，但有自己的设置，删了会改变画面，留着。";
        Im.Modal m = new Im.Modal("整理轨道", msg, new String[]{"删掉 " + drop.size() + " 条", "取消"}, (b, t) -> {
            if (b != 0) return;
            s.mark();
            s.doc.lanes.removeIf(l -> drop.contains(l.id));
            s.lanePick.removeAll(drop);
            if (drop.contains(s.laneSel)) s.laneSel = Session.NO_LANE;
            s.changed(false);
            im.toast("已删掉 " + drop.size() + " 条轨道");
        });
        m.primary = 0;
        im.open(m);
    }

    /**
     * Unlimited lanes: the declared lanes no note uses that never come on screen (sampled every
     * 1/16 beat and at both ends of every layout event). A dropped lane comes back as a default
     * lane, so one with its own settings is dropped only when the game's layout without it puts
     * every lane on screen exactly where it was; otherwise it goes to {@code kept}. One declared
     * lane always stays.
     */
    static java.util.TreeSet<Integer> lanesToTidy(Doc d, java.util.TreeSet<Integer> kept) {
        java.util.TreeSet<Integer> drop = new java.util.TreeSet<>();
        if (d.laneCount > 0 || d.lanes.size() <= 1) return drop;
        float[] beats = layoutBeats(d);
        java.util.HashSet<Integer> busy = new java.util.HashSet<>();
        Chart c = build(d, drop);
        if (c == null) return drop;
        long screen = screen(c, beats, busy);
        for (Doc.DNote n : d.notes) if (n.inLane()) busy.add(n.lane);
        ArrayList<Doc.DLane> own = new ArrayList<>();
        for (Doc.DLane l : d.lanes) {
            if (busy.contains(l.id) || l.insert != null || l.delete != null) continue;
            if (l.width == Lane.DEFAULT_WIDTH && l.opacity == Lane.DEFAULT_OPACITY && l.widthEv.isEmpty()
                && l.opacityEv.isEmpty() && !l.lifted()) drop.add(l.id);
            else own.add(l);
        }
        own.sort((a, b) -> Integer.compare(Math.abs(b.id), Math.abs(a.id))); // outermost first
        for (Doc.DLane l : own) {
            drop.add(l.id);
            Chart w = build(d, drop);
            if (w != null && screen(w, beats, null) == screen) continue;
            drop.remove(l.id);
            kept.add(l.id);
        }
        if (!drop.isEmpty() && drop.size() == d.lanes.size()) {
            int inner = drop.first();
            for (int id : drop) if (Math.abs(id) < Math.abs(inner)) inner = id;
            drop.remove(inner);
        }
        return drop;
    }

    /**
     * Every 1/16 beat from 0 (or the first layout event) to a beat past the end, and both ends of every lane width,
     * global scale and camera frame event.
     */
    private static float[] layoutBeats(Doc d) {
        ArrayList<Doc.Ev> evs = new ArrayList<>(d.laneScaleEv);
        evs.addAll(d.cameraFrameEv);
        for (Doc.DLane l : d.lanes) {
            evs.addAll(l.widthEv);
            if (l.insert != null) evs.add(l.insert);
            if (l.delete != null) evs.add(l.delete);
        }
        float lo = 0f, hi = d.lastBeat() + 1f;
        for (Doc.Ev e : evs) {
            lo = Math.min(lo, e.start);
            hi = Math.max(hi, e.end);
        }
        int n = (int) Math.ceil((hi - lo) * 16f) + 1;
        float[] b = new float[n + 2 * evs.size()];
        for (int i = 0; i < n; i++) b[i] = lo + i / 16f;
        for (int i = 0; i < evs.size(); i++) {
            b[n + 2 * i] = evs.get(i).start;
            b[n + 2 * i + 1] = evs.get(i).end;
        }
        return b;
    }

    /** The game's chart of {@code d} without the declared lanes in {@code drop}; null when it does not load. */
    private static Chart build(Doc d, java.util.Set<Integer> drop) {
        ArrayList<Doc.DLane> all = new ArrayList<>(d.lanes);
        d.lanes.removeIf(l -> drop.contains(l.id));
        try {
            byte[] json = d.toJson(Session.SENTINEL).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return ChartMapper.read(new java.io.ByteArrayInputStream(json), "tidy");
        } catch (Exception e) {
            return null;
        } finally {
            d.lanes.clear();
            d.lanes.addAll(all);
        }
    }

    /** A hash of every lane on screen (id and span) at each sample beat; adds their ids to {@code seen}. */
    private static long screen(Chart c, float[] beats, java.util.Set<Integer> seen) {
        LaneLayout lay = new LaneLayout(c);
        long h = 17L;
        for (float b : beats) {
            lay.update(b, LaneLayout.VIEW_LEFT, LaneLayout.VIEW_RIGHT, 1f);
            for (int i = 0; i < lay.count(); i++) {
                if (!lay.active(i) || lay.right(i) <= LaneLayout.VIEW_LEFT + 0.5f
                    || lay.left(i) >= LaneLayout.VIEW_RIGHT - 0.5f) continue;
                if (seen != null) seen.add(lay.idAt(i));
                h = (h * 31L + lay.idAt(i)) * 31L + Math.round(lay.left(i) * 4f);
                h = h * 31L + Math.round(lay.right(i) * 4f);
            }
            h = h * 31L + 7L;
        }
        return h;
    }

    private static String laneNames(Iterable<Integer> ids) {
        StringBuilder b = new StringBuilder();
        for (int id : ids) b.append(b.length() > 0 ? "、" : "").append(EditorScreen.laneName(id));
        return b.toString();
    }

    /** Unlimited lanes: drops the lane's own settings; the lane (and its notes) stays, at the default width. */
    private void resetLane(Session s, Doc d, Doc.DLane l) {
        if (d.lanes.size() <= 1) {
            im.toast("至少要留一条轨道");
            return;
        }
        s.mark();
        d.lanes.remove(l);
        s.changed(false);
    }

    private void lineRow(Session s, int k, String label, Color c) {
        Doc d = s.doc;
        List<Doc.Ev> list = Checks.lineLists(d).get(k);
        float base = k == 0 ? d.upper : k == 1 ? d.lower : k == 2 ? d.cameraFrame : d.laneScale;
        int kind = k == 0 ? Chan.UP : k == 1 ? Chan.LOW : k == 2 ? Chan.CAM : Chan.SCALE;
        float sc = Chan.scale(kind);
        g.text(label, CX, y + 15f, 13, c);
        float v = im.num(LINE_IDS[k] + "-v", FX, y, FW - 66f, 30f, round2(base * sc), Chan.unit(kind));
        if (!Float.isNaN(v)) v /= sc;
        boolean isOpen = LINE_IDS[k].equals(open);
        String cnt = list.isEmpty() ? "0 ›" : list.size() + (isOpen ? " 段 ▼" : " 段 ›");
        if (im.button(LINE_IDS[k], FX + FW - 60f, y, 60f, 30f, cnt, isOpen ? Im.ON : Im.GHOST, 12)) {
            open = isOpen ? null : LINE_IDS[k];
            evSel = list.isEmpty() ? -1 : 0;
        }
        y += 38f;
        if (!Float.isNaN(v)) {
            if (k == 3 && v <= 0f) {
                im.toast("倍数要大于 0");
            } else {
                s.mark();
                if (k == 0) d.upper = v;
                else if (k == 1) d.lower = v;
                else if (k == 2) d.cameraFrame = v;
                else d.laneScale = v;
                s.changed(false);
            }
        }
        if (LINE_IDS[k].equals(open)) evEditor(LINE_IDS[k], list, null, CH_LINE, base, sc);
    }

    // ================================================================== 水帘

    /**
     * 水帘 (CHART_FORMAT §6.1, Kelvin 2026-10-31: a curtain blurs everything under it, the HUD too, and is never
     * judged): every one in a list, a circle or a polygon added at the playhead, and the selected one's shape, place,
     * time, events, glitch, distortion and blur. (The 漩涡 page it once shared was removed on 2026-12-12.)
     */
    private void veilTab() {
        Session s = ed.s;
        List<Doc.DVeil> list = s.doc.curtains;
        String name = "\u6c34\u5e18";
        title(name, list.isEmpty() ? null : list.size() + " \u5757");
        for (int i = 0; i < list.size(); i++) {
            Doc.DVeil v = list.get(i);
            boolean on = v.uid == s.veilSel, hv = im.hover(CX, y, CW, 32f);
            if (hv) im.cursor(Cursor.SystemCursor.Hand);
            g.box(CX, y, CW, 32f, 5f, on ? Gfx.ITEM_ON : Gfx.ITEM, on ? Gfx.GND : hv ? Gfx.SEL_LINE : Gfx.ITEM_LINE);
            g.text(name + " \u00b7 #" + (i + 1), CX + 12f, y + 16f, 12, Gfx.INK3);
            g.text(v.polygon ? "\u591a\u8fb9\u5f62 \u00b7 " + v.pointCount() + " \u4e2a\u70b9"
                    : "\u5706\u5f62 \u00b7 \u534a\u5f84 " + Im.fmt(v.radius), CX + 88f,
                y + 16f, 13, v.polygon && v.pointCount() < 3 ? Gfx.BAD : Gfx.INK1);
            g.text(span(v), CX + CW - 12f, y + 16f, 12, Gfx.INK3, 2);
            if (im.click(new Im.Pair("v-row", i), CX, y, CW, 32f)) pick(v);
            y += 38f;
        }
        float w2 = (CW - 8f) / 2f;
        int add = -1;
        if (im.button("v-add-c", CX, y, w2, 32f, "+ \u5706\u5f62" + name, Im.NORMAL, 13)) add = 0;
        if (im.button("v-add-p", CX + w2 + 8f, y, w2, 32f, "+ \u591a\u8fb9\u5f62" + name, Im.NORMAL, 13)) add = 1;
        y += 40f;
        if (add >= 0) {
            s.mark();
            Doc.DVeil v = new Doc.DVeil();
            v.polygon = add == 1;
            if (v.polygon) v.points = ring(6, Veil.DEFAULT_RADIUS);
            v.start = ed.snap(ed.beat);
            v.end = v.start + 8f;
            s.doc.curtains.add(v);
            s.veilSel = v.uid;
            s.changed(false);
        }
        caption("水帘只模糊覆盖画面，不参与判定"
            + "；形状在新建时选好（圆形或多边形），之后只调出现、消失、位置和大小。");
        Doc.DVeil v = s.doc.veilByUid(s.veilSel);
        if (v == null || !list.contains(v)) return;
        divider();
        veilCard(s, v, list, name);
    }

    /** Selects a veil from the list (a second click clears it); seeks into its time when the playhead is outside. */
    private void pick(Doc.DVeil v) {
        Session s = ed.s;
        if (s.veilSel == v.uid) {
            s.veilSel = 0;
            return;
        }
        s.veilSel = v.uid;
        if (ed.beat < v.start || ed.beat > v.end) ed.seekBeat(Float.isNaN(v.start) ? v.end : v.start);
    }

    private void veilCard(Session s, Doc.DVeil v, List<Doc.DVeil> list, String kind) {
        title("第 " + (list.indexOf(v) + 1) + " 块" + kind, v.polygon ? "多边形" : "圆形");
        float w2 = (FW - 8f) / 2f;
        label("出现");
        String fs = im.field("v-from", FX, y, FW, 30f, Float.isNaN(v.start) ? "" : Im.fmt(v.start), "拍", true);
        y += 38f;
        label("消失");
        String ts = im.field("v-to", FX, y, FW, 30f, Float.isNaN(v.end) ? "" : Im.fmt(v.end), "拍", true);
        y += 38f;
        label("位置");
        float cx = im.num("v-x", FX, y, w2, 30f, v.x, "x");
        float cy = im.num("v-y", FX + w2 + 8f, y, w2, 30f, v.y, "y");
        y += 38f;
        float r0 = v.polygon ? size(v) : v.radius;
        float r = num("v-r", "大小", r0, v.polygon ? "外接圆半径" : "半径");
        caption("位置按 1920 × 1200 的画面量，y 向上；出现、消失空着 = 不限。形状在新建时定好，大小只等比放大缩小。");
        if (Float.isFinite(r) && r != r0 && r0 > 0f) {
            s.mark();
            r = clamp(r, Veil.MIN_SIZE, Veil.MAX_SIZE);
            if (v.polygon) scale(v, r / r0);
            else v.radius = r;
            s.changed(false);
        }
        if (!Float.isNaN(cx) || !Float.isNaN(cy) || fs != null || ts != null) {
            s.mark();
            if (Float.isFinite(cx)) v.x = cx;
            if (Float.isFinite(cy)) v.y = cy;
            if (fs != null) v.start = parseOrNaN(fs);
            if (ts != null) v.end = parseOrNaN(ts);
            if (v.start > v.end) { // the game swaps them too
                float t = v.start;
                v.start = v.end;
                v.end = t;
            }
            s.changed(false);
        }
        divider();
        title("移动", null);
        evGroup("v-xev", "横移 x", Gfx.GND, v.xEv, null, CH_VEIL, v.x);
        evGroup("v-yev", "竖移 y", Gfx.GND, v.yEv, null, CH_VEIL, v.y);
        caption("事件之外用上面的位置。");
        divider();
        if (im.button("v-copy", CX, y, 70f, 34f, "复制", Im.NORMAL)) {
            s.mark();
            Doc.DVeil c = v.copy(false);
            c.shift(60f, -60f);
            list.add(c);
            s.veilSel = c.uid;
            s.changed(false);
        }
        if (im.button("v-del", CX + CW - 70f, y, 70f, 34f, "删除", Im.DANGER)) ed.deleteVeil();
        y += 46f;
    }

    /** @return a polygon veil's size: its farthest point from the centre. */
    static float size(Doc.DVeil v) {
        float r = 0f;
        for (int i = 0; i < v.pointCount(); i++) {
            r = Math.max(r, (float) Math.hypot(v.points[2 * i], v.points[2 * i + 1]));
        }
        return r;
    }

    /** Scales a polygon veil about its centre by {@code k}, keeping its shape (whole units, within the size limit). */
    static void scale(Doc.DVeil v, float k) {
        for (int i = 0; i < v.points.length; i++) {
            v.points[i] = Math.max(-Veil.MAX_SIZE, Math.min(Veil.MAX_SIZE, Math.round(v.points[i] * k)));
        }
    }

    /** @return a veil's time for the list: 「4 → 12 拍」, 「第 4 拍起」, 「到第 12 拍」 or 「一直都在」. */
    private static String span(Doc.DVeil v) {
        boolean a = !Float.isNaN(v.start), b = !Float.isNaN(v.end);
        if (a && b) return Im.fmt(v.start) + " → " + Im.fmt(v.end) + " 拍";
        if (a) return "第 " + Im.fmt(v.start) + " 拍起";
        return b ? "到第 " + Im.fmt(v.end) + " 拍" : "一直都在";
    }

    /** @return a regular polygon of {@code n} points on radius {@code r}, the first straight up (whole units). */
    static float[] ring(int n, float r) {
        float[] p = new float[2 * n];
        for (int k = 0; k < n; k++) {
            double a = 2.0 * Math.PI * k / n;
            p[2 * k] = Math.round(r * Math.sin(a));
            p[2 * k + 1] = Math.round(r * Math.cos(a));
        }
        return p;
    }
}
