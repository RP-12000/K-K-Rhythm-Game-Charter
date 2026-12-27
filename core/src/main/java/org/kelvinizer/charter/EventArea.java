package org.kelvinizer.charter;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Cursor;
import com.badlogic.gdx.utils.TimeUtils;
import org.kelvinizer.elements.Note;

import java.util.List;
import java.util.Locale;

/**
 * 事件区（新制谱器，照 rpe-next 的思路）：音符区右边，和音符区用同一条竖着的时间轴。一条线一组（天线、地线并排，再加上
 * 显示着的浪花，Kelvin 2026-12-11），这一个对象画其中一组；每个事件通道一列，
 * 事件画成色块，里面画缓动曲线，虚线是事件外的基础值，横线是拍。点色块选中（音符区那块换成事件编辑页，Ctrl 点 = 多选，
 * 可以跨列跨线，Shift 点 = 一直选到那一段，Ctrl 拖过几列 = 框选，见 {@link EventClip}），拖色块
 * 整段挪，拖上下两头改起止拍，右键删掉；在空白处双击 = 在那一拍记一个关键帧。垂判全场共用，在底部时间轴的「垂判」
 * 一行（原来的「场地」行，Kelvin 2026-12-10）。音符区左上角选天线还是地线，这里就只显示那一组（Kelvin 2026-12-11）；
 * 组的上面一排按钮是母线和每条轨道：勾上的轨道在「高度」列各画一条轨迹（颜色和按钮下的色条一样），K 和调线改的是
 * 亮着的那个（母线，或最后勾上的轨道，Ctrl 点按钮或点轨迹上的圆点也换成它）。选中一个音符时整个事件区就是它自己的一组
 * （位置、轨道、角度、透明，有的再加尾长；Kelvin 2026-12-11），上面空出一块放它的类型、判定拍等。
 * 键的轨道只在「轨道」列填：没有事件时列顶上一个数，有事件时填在事件里（Kelvin 2026-12-25）。
 *
 * <p>The event area, right of the note area on the same vertical time axis, one group per line (天线 and 地线 side by
 * side, then each 浪花 shown); this draws one group, one column per event channel, each event a block with its
 * easing curve (the dashed line is the base outside the events). A click picks an event for the 事件 card, a drag
 * moves it (its two ends change its start and end; where two events touch, the picked one's), a right click deletes
 * it, a double click on empty space keys that beat. 垂判 is in the timeline's 垂判 row at the bottom. Only the lines
 * the note area shows get a group. The row
 * on top of a 天线 / 地线 group holds 母线 and a button per lane: each ticked lane draws its track in the 高度 column
 * in its own colour, and K and 调线 act on the lit one (母线, or the lane last ticked; Ctrl + click on a button or a
 * click on a dot of a track makes it that one). With one note selected the whole area is that note's group, its own
 * settings above the columns.
 */
final class EventArea {
    private static final int G_NONE = 0, G_BODY = 1, G_START = 2, G_END = 3, G_RANGE = 4,
        G_PAN = 5, G_HOLD = 6;
    /** A phone: how long a finger rests before it drags an event or draws a new one (Kelvin 2026-12-19). */
    private static final float HOLD = 0.5f;
    /** While {@link #G_HOLD}: what the hold turns into, and how long the finger has rested. */
    private int gWant;
    /** The event picked before the last press: two fingers put it back. */
    private int wasCode, wasKind, wasIdx = -1;
    private float gHeld;
    private static final Object GRAB = "ea-grab";
    private static final float EDGE = 6f, GAP = 3f;
    private final EditorScreen ed;
    private int grab, gKind, gCol;
    private Doc.Ev gEv;
    private float gBeat, gS, gE;
    private boolean gMarked;
    /** The stretch being dragged adds to the picked events. */
    private boolean gAdd;
    private long lastClick;
    private float lastX, lastY;
    /** This frame's line (a {@link Chan} line code), columns and their geometry. */
    private int code;
    private int[] kinds = {};
    private float cx0, colW;
    /** A press in the 「轨道」 column's own field ({@link #oneLane}) is not the column's. */
    private boolean onField;
    /** The event under the pointer this frame: its channel, how a press grabs it, and whose it is (母线 or a lane). */
    private Doc.Ev hotEv;
    private int hotKind, hotMode, hotLane;

    EventArea(EditorScreen ed) {
        this.ed = ed;
    }

    /** @return the columns drawn last, left to right. */
    int[] shownKinds() {
        return kinds;
    }

    /** @return the width of each column drawn last. */
    float columnWidth() {
        return colW;
    }

    float colX(int i) {
        return cx0 + i * (colW + GAP);
    }

    /** Draws the group of line {@code line} (天线, 地线 or a 浪花's uid). */
    void draw(int line, float x, float y, float w, float h) {
        draw(line, x, y, w, h, 0f);
    }

    /**
     * Draws the group of line {@code line} (天线, 地线, or a 浪花's or a selected key's uid), {@code head} left free
     * under its title (a selected key's own settings, {@link Inspector#keyHead}) and the columns that much lower.
     */
    /** Shows this one event type's column alone (the phone's key window), −1 = all of them. */
    int only = -1;
    /** A selected key's columns on a computer, picked with its head's type buttons; null = {@link Chan#kinds}. */
    int[] pick;

    void draw(int line, float x, float y, float w, float h, float head) {
        Gfx g = ed.g;
        Im im = ed.im;
        Doc d = ed.s.doc;
        code = line;
        boolean cur = ed.evCode == code;
        g.box(x, y, w, h, 6f, Gfx.BAR, cur ? Gfx.SEL_LINE : Gfx.LINE);
        kinds = Chan.kinds(d, code);
        if (only >= 0) kinds = new int[]{only};
        else if (pick != null) kinds = pick;
        String title = "事件 · " + ed.lineName(code);
        boolean ph = Gfx.PHONE && g.zoom == 1f;     // bigger text and lane buttons (Kelvin 2026-12-19)
        int ts = ph ? 16 : 13;
        if (code < 0) {
            float bw = (w - g.width(title, ts) - 30f) / (d.lanes.size() + 1);
            if (bw < 30f && !ph) title = ed.lineName(code);
            float tx = x + 10f + g.width(title, ts) + 10f;
            laneRow(tx, y + 4f, x + w - 6f - tx);
        }
        if (only >= 0) title = g.fit(ed.lineName(code), ts, w - 100f);      // beside the window's ‹ and ×
        g.text(g.fit(title, ts, w - 20f), x + 10f, y + (ph ? 22f : 15f), ts, cur ? Gfx.INK1 : Gfx.INK2);
        cx0 = x + 6f;
        colW = kinds.length == 0 ? 0f : (w - 12f - GAP * (kinds.length - 1)) / kinds.length;
        for (int i = 0; i < kinds.length; i++) {
            g.text(Chan.name(kinds[i]), colX(i) + colW * 0.5f, y + (ph ? 42f : 40f) + head, ph ? 15 : 11,
                Chan.color(kinds[i]), 1);
        }
        Doc.DVeil veil = Chan.veil(d, code);
        float vals = veil == null ? 0f : ph ? 38f : 24f;        // each column's value at the playhead, to type in
        float top = ed.vTop + head + vals, bot = ed.vBot;
        if (veil != null) values(top - vals - (ph ? 2f : 4f), vals - 2f);
        im.pushClip(x, top, w, bot - top);
        hotEv = null;
        hotKind = -1;
        hotMode = G_NONE;
        hotLane = Chan.lane;
        onField = false;
        for (int i = 0; i < kinds.length; i++) {
            int k = kinds[i];
            float cx = colX(i);
            g.rect(cx, top, colW, bot - top, Gfx.FIELD);
            grid(cx, top, bot, i == 0);
            boolean inCol = im.hover(cx, top, colW, bot - top);
            if (code < 0 && (k == Chan.UP || k == Chan.LOW || Chan.lift(k))) {
                heights(k, cx, top, bot, inCol);
                continue;
            }
            List<Doc.Ev> list = Chan.list(d, code, k);
            if (list == null) continue;
            float base = Chan.base(d, code, k);
            float[] r = range(list, base);
            float bx = vx(cx, base, r[0], r[1]);
            g.dashed(bx, top, bx, bot, 1f, 4f, Chan.color(k), 0.35f);
            blocks(k, list, null, 0f, cx, r[0], r[1], top, bot, inCol);
            if (code > 0 && Chan.oneLane(d.byUid(code), k)) oneLane(d.byUid(code), cx, top);
        }
        if (veil != null) times(veil, x + 6f, x + w - 6f, top, bot);
        Doc.DNote key = code > 0 ? d.byUid(code) : null;
        if (key != null && !Chan.tide(key)) {   // a key: its judgement divides, after it hatched (Kelvin 2026-12-19)
            float jy = ed.vy(key.judgement), x0 = x + 6f, x1 = x + w - 6f;
            for (float t = top - (x1 - x0); t < jy; t += 9f) {          // lines going up to the right, cut to the area
                float ax = x0, ay = t + (x1 - x0), bx = x1, by = t;
                if (ay > jy) {
                    ax += ay - jy;
                    ay = jy;
                }
                if (by < top) {
                    bx -= top - by;
                    by = top;
                }
                if (bx > ax) g.line(ax, ay, bx, by, 1f, Gfx.INK2, 0.16f);
            }
            g.line(x0, jy, x1, jy, 1.4f, Gfx.SYNC);
            g.text("判定 · " + Chan.show(Chan.OFF, d.home(key)).trim(), x1 - 2f, jy - 8f, 10, Gfx.SYNC, 2);
        }
        float py = ed.vPlay;
        g.line(x + 2f, py, x + w - 2f, py, 1.6f, Gfx.INK1);
        im.popClip();
        if (kinds.length == 0) g.text("这个已经不在了", x + w * 0.5f, top + 40f, 12, Gfx.INK3, 1);
        input(x, top, w, bot - top);
        if (hotEv != null && grab == G_NONE) tip(hotEv, hotKind);
    }

    /** A 水帘 or 漩涡's values at the playhead over their columns: a typed one is its value on that beat. */
    private void values(float y, float h) {
        Doc d = ed.s.doc;
        for (int i = 0; i < kinds.length; i++) {
            int k = kinds[i];
            List<Doc.Ev> list = Chan.list(d, code, k);
            if (list == null) continue;
            float now = LineKeys.valueAt(list, Chan.base(d, code, k), ed.kf.beat());
            float shown = Math.round(now * Chan.scale(k) * 100f) / 100f;
            float v = ed.im.num(new Im.Pair("ea-val", k), colX(i), y, colW, h, shown, Chan.unit(k));
            if (!Float.isNaN(v) && v != shown) ed.veils.type(k, ed.insp.fit(k, v / Chan.scale(k)));
        }
    }

    /**
     * When a 水帘 or 漩涡 is on screen: dimmed before its first event and after its last (Kelvin 2026-12-27), and on a
     * 漩涡 生效 and 失效, between which it blocks fingers.
     */
    private void times(Doc.DVeil v, float x0, float x1, float top, float bot) {
        Gfx g = ed.g;
        float[] t = v.shown();
        float yz = Float.isInfinite(t[1]) ? -1e6f : ed.vy(t[1]), ya = Float.isInfinite(t[0]) ? 1e6f : ed.vy(t[0]);
        if (yz > top) g.rect(x0, top, x1 - x0, Math.min(yz, bot) - top, Gfx.BG, 0.6f);
        if (ya < bot) g.rect(x0, Math.max(ya, top), x1 - x0, bot - Math.max(ya, top), Gfx.BG, 0.6f);
        mark(x0, x1, yz, top, bot, "消失", Gfx.INK2, -8f, 2);
        mark(x0, x1, ya, top, bot, "出现", Gfx.INK2, 9f, 2);
        if (v.curtain) return;
        if (!Float.isNaN(v.end)) mark(x0, x1, ed.vy(v.end), top, bot, "失效", Gfx.MINE, 9f, 0);
        if (!Float.isNaN(v.start)) mark(x0, x1, ed.vy(v.start), top, bot, "生效", Gfx.MINE, -8f, 0);
    }

    private void mark(float x0, float x1, float y, float top, float bot, String name, Color c, float dy, int align) {
        if (y < top || y > bot) return;
        ed.g.dashed(x0, y, x1, y, 1.4f, 5f, c, 0.9f);
        ed.g.text(name, align == 2 ? x1 - 3f : x0 + 28f, y + dy, Gfx.PHONE ? 13 : 10, c, align);
    }

    /**
     * Beat lines across a column at the snap step, whole beats brighter and (first column) numbered, as in the note
     * area (Kelvin 2026-12-11 「判定线事件那里也放上横着的拍数分割」).
     */
    private void grid(float cx, float top, float bot, boolean numbers) {
        Gfx g = ed.g;
        float st = ed.step() > 0f ? ed.step() : 0.25f;
        while (st * ed.vPpb < 7f) st *= 2f;
        float b0 = ed.vBeat(bot), b1 = ed.vBeat(top);
        for (float b = (float) Math.floor(b0 / st) * st; b <= b1; b += st) {
            float yy = ed.vy(b);
            boolean whole = Math.abs(b - Math.round(b)) < 1e-3f;
            g.line(cx, yy, cx + colW, yy, 1f, whole ? Gfx.SEL_LINE : Gfx.LINE2);
            if (!whole || !numbers) continue;
            boolean ph = Gfx.PHONE && g.zoom == 1f;
            g.text(Integer.toString(Math.round(b)), cx + 3f, yy - (ph ? 9f : 7f), ph ? 13 : 9, Gfx.INK3);
        }
    }

    /**
     * The 「轨道」 of a key without events, typed at the top of its column (Kelvin 2026-12-25: one 轨道, no second
     * place to fill it in); with events the numbers are in them.
     */
    private void oneLane(Doc.DNote n, float cx, float top) {
        float h = Gfx.PHONE ? 32f : 26f, shown = Chan.laneAt(ed.s.doc, n, 0f);
        float v = ed.im.num(new Im.Pair("ea-lane-of", n.uid), cx + 2f, top + 4f, colW - 4f, h, shown, "轨");
        onField = ed.im.hover(cx, top, colW, h + 8f);
        if (!Float.isNaN(v) && v != shown) ed.insp.putLane(n, v);
    }

    /** @return the lowest and highest value of a channel: its base and its events' ends (at least 2 apart). */
    private static float[] range(List<Doc.Ev> list, float base) {
        float lo = base, hi = base;
        for (Doc.Ev e : list) {
            lo = Math.min(lo, Math.min(e.from, e.to));
            hi = Math.max(hi, Math.max(e.from, e.to));
        }
        return hi - lo < 1e-4f ? new float[]{lo - 1f, hi + 1f} : new float[]{lo, hi};
    }

    /** @return the shared line's value at beat {@code t} ({@code ml} null: 0). */
    private static float at(List<Doc.Ev> ml, float mb, float t) {
        return ml == null ? 0f : Doc.lineAt(ml, mb, t);
    }

    /**
     * A channel's events as blocks with their curves, an instant one as a diamond; on a lane's own height ({@code ml},
     * {@code mb}: the shared line) each value is drawn on top of the shared line's. Sets the hot event.
     */
    private void blocks(int k, List<Doc.Ev> list, List<Doc.Ev> ml, float mb, float cx, float lo, float hi, float top,
                        float bot, boolean inCol) {
        Gfx g = ed.g;
        Im im = ed.im;
        Color c = Chan.color(k);
        int[] r = ed.evCode == code && ed.evKind == k && ed.evIdx >= 0 ? ed.evRange(list.size()) : null;
        for (int j = 0; j < list.size(); j++) {
            Doc.Ev e = list.get(j);
            float y0 = ed.vy(e.end), y1 = ed.vy(e.start);
            if (y1 < top - 8f || y0 > bot + 8f) continue;
            boolean sel = r != null && j >= r[0] && j <= r[1] || ed.clips.marked(e);
            Color cc = sel ? Gfx.SYNC : c;
            if (e.end > e.start) {
                g.rect(cx + 1f, y0, colW - 2f, y1 - y0, c, sel ? 0.26f : 0.13f);
                g.stroke(cx + 1f, y0, colW - 2f, y1 - y0, 2f, sel ? 1.6f : 1f, cc, sel ? 1f : 0.5f);
                float px = vx(cx, at(ml, mb, e.start) + e.from, lo, hi), py = y1;
                for (int s = 1; s <= 16; s++) {
                    float t = e.start + (e.end - e.start) * s / 16f;
                    float nx = vx(cx, at(ml, mb, t) + e.valueAt(t), lo, hi), ny = ed.vy(t);
                    g.line(px, py, nx, ny, 1.6f, cc);
                    px = nx;
                    py = ny;
                }
            } else {
                float mx = vx(cx, at(ml, mb, e.start) + e.to, lo, hi);
                g.tri(mx - 5f, y1, mx, y1 - 5f, mx + 5f, y1, cc, 1f);
                g.tri(mx - 5f, y1, mx, y1 + 5f, mx + 5f, y1, cc, 1f);
            }
            if (e.locked) {                                     // 锁定 (Kelvin 2026-12-26): a small lock beside it
                if (e.end > e.start) lockIcon(g, cx + colW - 14f, y0 + 3f, cc);
                else lockIcon(g, Math.min(vx(cx, at(ml, mb, e.start) + e.to, lo, hi) + 7f, cx + colW - 12f), y1 - 6f, cc);
            }
            if (inCol && grab == G_NONE && im.my >= y0 - EDGE && im.my <= y1 + EDGE) {
                hotEv = e;
                hotKind = k;
                hotLane = Chan.lane;
                hotMode = edge(e);
            }
        }
        if (!inCol || grab != G_NONE || r == null || r[0] != r[1] || r[0] >= list.size() || adding()) return;
        // the picked event keeps its own ends where another one touches it (Kelvin 2026-12-25)
        Doc.Ev e = list.get(r[0]);
        if (hotEv != null && hotEv != e && keeps(e, hotEv)) {
            hotEv = e;
            hotMode = edge(e);
        }
    }

    /** Draws a lock 10 wide and 12 high, top left at {@code x}, {@code y}: a ring on a small body. */
    static void lockIcon(Gfx g, float x, float y, Color c) {
        g.circle(x + 5f, y + 4.5f, 3f, 1.6f, c);
        g.rrect(x + 0.5f, y + 5f, 9f, 7f, 1.5f, c);
    }

    /** @return how a press at the pointer grabs event {@code e}: by its nearer end, or whole. */
    private int edge(Doc.Ev e) {
        float end = Math.abs(ed.im.my - ed.vy(e.end)), start = Math.abs(ed.im.my - ed.vy(e.start));
        if (e.end <= e.start || Math.min(end, start) >= EDGE) return G_BODY;
        return end <= start ? G_END : G_START;
    }

    /**
     * @return true when the pointer is at an end of the picked event {@code e}, which {@code other} touches: inside
     *         {@code e}, or past its end by less than half of {@code other}, so a short neighbour can still be picked.
     */
    private boolean keeps(Doc.Ev e, Doc.Ev other) {
        float my = ed.im.my, y0 = ed.vy(e.end), y1 = ed.vy(e.start);
        float past = Math.max(y0 - my, my - y1);
        if (past <= 0f) return edge(e) != G_BODY || e.end <= e.start;
        return past < Math.min(EDGE, (ed.vy(other.start) - ed.vy(other.end)) * 0.5f);
    }

    /** @return true while a press adds to the picked events (Shift, Ctrl or a 多选 button). */
    private boolean adding() {
        return ed.im.shift || ed.im.ctrl || ed.evMulti || ed.multiOn();
    }

    /**
     * The 高度 column of 天线 / 地线 (Kelvin 2026-12-11 「勾选查看哪些轨道，这些轨道的轨迹同步显示在这三个事件栏里」):
     * one scale for the shared line and each ticked lane's stretch (the shared height plus the lane's own). What K and
     * 调线 act on shows its events as blocks; the others are tracks with a dot at each keyframe.
     */
    private void heights(int k, float cx, float top, float bot, boolean inCol) {
        Doc d = ed.s.doc;
        boolean up = code == Chan.LINE_UP;
        List<Doc.Ev> ml = up ? d.upperEv : d.lowerEv;
        float mb = up ? d.upper : d.lower;
        float[] mr = range(ml, mb);
        float lo = mr[0], hi = mr[1];
        for (int id : Chan.view) {
            Doc.DLane l = d.lane(id);
            if (l == null) continue;
            float[] r = range(up ? l.upperEv : l.lowerEv, up ? l.upper : l.lower);
            lo = Math.min(lo, mr[0] + r[0]);
            hi = Math.max(hi, mr[1] + r[1]);
        }
        Doc.DLane cur = Chan.lane(d);
        int own = up ? Chan.UP : Chan.LOW, lift = up ? Chan.LIFT_UP : Chan.LIFT_LOW;
        if (cur == null) {
            float bx = vx(cx, mb, lo, hi);
            ed.g.dashed(bx, top, bx, bot, 1f, 4f, Chan.color(k), 0.35f);
            blocks(k, ml, null, 0f, cx, lo, hi, top, bot, inCol);
        } else {
            blocks(k, up ? cur.upperEv : cur.lowerEv, ml, mb, cx, lo, hi, top, bot, inCol);
            track(cx, ml, mb, null, 0f, lo, hi, top, bot, Chan.color(own), 1.4f, true, inCol, Chan.NO_LANE, own);
        }
        for (int id : Chan.view) {
            Doc.DLane l = d.lane(id);
            if (l == null) continue;
            boolean me = l == cur;
            track(cx, ml, mb, up ? l.upperEv : l.lowerEv, up ? l.upper : l.lower, lo, hi, top, bot,
                Chan.laneColor(d, id), me ? 2.4f : 1.4f, !me, inCol, id, lift);
        }
    }

    /**
     * One track of the 高度 column: where a line is at each beat (the shared line, plus a lane's own {@code ll} /
     * {@code lb}); with {@code dots} a dot at each keyframe, and the dot under the pointer is the hot event.
     */
    private void track(float cx, List<Doc.Ev> ml, float mb, List<Doc.Ev> ll, float lb, float lo, float hi, float top,
                       float bot, Color c, float width, boolean dots, boolean inCol, int lane, int kind) {
        Gfx g = ed.g;
        Im im = ed.im;
        float px = 0f, py = 0f;
        for (float y = bot; y > top - 3f; y -= 3f) {
            float t = ed.vBeat(y);
            float nx = vx(cx, Doc.lineAt(ml, mb, t) + (ll == null ? 0f : Doc.lineAt(ll, lb, t)), lo, hi);
            if (y < bot) g.line(px, py, nx, y, width, c);
            px = nx;
            py = y;
        }
        if (!dots) return;
        for (Doc.Ev e : ll != null ? ll : ml) {
            for (int end = 0; end < 2; end++) {
                float b = end == 0 ? e.start : e.end, y = ed.vy(b);
                if (y < top || y > bot) continue;
                float v = (end == 0 ? e.from : e.to) + (ll == null ? 0f : Doc.lineAt(ml, mb, b));
                float dx = vx(cx, v, lo, hi);
                boolean hv = inCol && grab == G_NONE && Math.abs(im.mx - dx) < 7f && Math.abs(im.my - y) < 7f;
                g.disc(dx, y, hv ? 5f : 3.5f, c);
                if (hv) {
                    hotEv = e;
                    hotKind = kind;
                    hotLane = lane;
                    hotMode = G_BODY;
                }
            }
        }
    }

    /** @return the column x of value {@code v} between {@code lo} and {@code hi}. */
    private float vx(float cx, float v, float lo, float hi) {
        return cx + 4f + (v - lo) / (hi - lo) * (colW - 8f);
    }

    private void input(float x, float top, float w, float h) {
        Im im = ed.im;
        Session s = ed.s;
        boolean in = im.hover(x, top, w, h);
        if (in && im.wheel != 0f) ed.wheelV();
        if (in && im.pinch != 1f) ed.pinchV();
        if (in && hotEv != null) {
            im.cursor(hotMode == G_START || hotMode == G_END ? Cursor.SystemCursor.VerticalResize
                : Cursor.SystemCursor.Hand);
        }
        if (im.pressed && !im.rightPressed && in && grab == G_NONE && im.active == null && !im.popupOpen()
            && !onField) {
            im.active = GRAB;
            long now = TimeUtils.millis();
            wasCode = ed.evCode;
            wasKind = ed.evKind;
            wasIdx = ed.evIdx;
            boolean twice = now - lastClick < 400 && Math.abs(im.mx - lastX) < 6f && Math.abs(im.my - lastY) < 6f;
            lastClick = now;
            lastX = im.mx;
            lastY = im.my;
            int col = column(im.mx);
            boolean add = adding();
            gAdd = add;
            java.util.ArrayList<EventClip.Mark> was = add && hotEv != null ? ed.clips.picked() : null;
            if (hotEv != null) {
                if (hotLane != Chan.lane) {                       // a dot of another track: act on that one
                    Chan.lane = hotLane;
                    kinds = Chan.kinds(s.doc, code);
                }
                List<Doc.Ev> list = Chan.list(s.doc, code, hotKind);
                int j = list.indexOf(hotEv);
                if (add && !was.isEmpty()) {
                    if (im.shift && ed.evCode == code && ed.evKind == hotKind) extend(list, j);
                    else ed.clips.toggle(was, code, hotKind, hotEv);
                    return;
                }
                aim(hotKind, j);                                // the editor opens on release
                grab = Gfx.PHONE ? G_HOLD : hotMode;
                gWant = hotMode;
                gHeld = 0f;
                gEv = hotEv;
                gKind = hotKind;
                gS = hotEv.start;
                gE = hotEv.end;
            } else if (im.ctrl && col >= 0) {                     // Ctrl + drag: a stretch of this column (or more)
                grab = G_RANGE;
                gCol = col;
                gKind = kinds[col];
                gS = ed.snap(ed.vBeat(im.my));
            } else if (twice && col >= 0 && !ed.picking()) {
                add(kinds[col], ed.snap(ed.vBeat(im.my)));
            } else {
                if (!ed.picking()) {                    // 多选 keeps its events while a finger moves the time
                    ed.evCode = code;                   // K and 调线 act on this line now
                    ed.pickEv(-1);
                }
                // a finger has no wheel: dragging the empty part moves the time; resting on it 0.5 s first draws a
                // new event as Ctrl + drag does (Kelvin 2026-12-19 「长按空白位置0.5秒开始拖动」)
                if (Gfx.PHONE && col >= 0) {
                    grab = G_HOLD;
                    gWant = G_RANGE;
                    gHeld = 0f;
                    gCol = col;
                    gKind = kinds[col];
                    gS = ed.snap(ed.vBeat(im.my));
                } else if (Gfx.PHONE && !ed.pb.playing()) {
                    grab = G_PAN;
                }
            }
            gBeat = ed.vBeat(im.my);
            gMarked = false;
        }
        if (im.rightPressed && in && grab == G_NONE) {
            if (hotEv != null) {
                s.mark();
                Chan.list(s.doc, code, hotKind).remove(hotEv);
                ed.pickEv(-1);
                s.changed(false);
            }
        }
        if (Gfx.PHONE && im.pinching) {
            // two fingers slide the time (Kelvin 2026-12-19 「事件那边也可以加一个双指的这种」); what the first of
            // them pressed a moment ago is not picked or dragged
            if (grab != G_NONE) {
                if (gMarked) s.changed(false);
                if (TimeUtils.millis() - lastClick < 500 && !ed.picking()) {
                    ed.evCode = wasCode;
                    ed.evKind = wasKind;
                    ed.pickEv(wasIdx);
                }
                grab = G_NONE;
                gEv = null;
                gMarked = false;
            }
            if (in && im.pinchDy != 0f && !ed.pb.playing()) {
                ed.seekBeat(Math.max(0f, ed.beat + im.pinchDy / ed.g.zoom / ed.vPpb));
            }
        }
        if (grab == G_HOLD) {                           // a phone: a rest turns into the drag, a move into time
            gHeld += com.badlogic.gdx.Gdx.graphics.getDeltaTime();
            if (im.released || !im.down) {
                grab = gWant == G_RANGE ? G_NONE : gWant;
                if (grab != G_NONE) release();
            } else if (Math.hypot(im.mx - lastX, im.my - lastY) > 10f) {
                grab = ed.pb.playing() ? G_NONE : G_PAN;
                gEv = null;
            } else if (gHeld >= HOLD) {
                grab = gWant;
                gBeat = ed.vBeat(im.my);
            }
        }
        if (grab == G_RANGE) {
            float b = ed.snap(ed.vBeat(im.my)), y0 = ed.vy(Math.max(b, gS)), y1 = ed.vy(Math.min(b, gS));
            int to = column(im.mx);
            if (to < 0) to = im.mx < colX(0) ? 0 : kinds.length - 1;
            int c0 = Math.min(gCol, to), c1 = Math.max(gCol, to);
            float gx = colX(c0), gw = colX(c1) + colW - gx;
            ed.g.rect(gx, y0, gw, y1 - y0, Gfx.SYNC, 0.18f);
            ed.g.stroke(gx, y0, gw, y1 - y0, 2f, 1.4f, Gfx.SYNC);
            if (im.released || !im.down) {
                grab = G_NONE;
                if (c0 == c1) range(gKind, Math.min(b, gS), Math.max(b, gS));
                else box(c0, c1, Math.min(b, gS), Math.max(b, gS));
            }
        } else if (grab == G_PAN) {
            float to = Math.max(0f, ed.beat + gBeat - ed.vBeat(im.my));
            if (im.released || !im.down) grab = G_NONE;
            else if (Math.abs(to - ed.beat) > 1e-3f) ed.seekBeat(to);
        } else if (grab != G_NONE && grab != G_HOLD) {
            if (im.released || !im.down) release();
            else dragTo();
        }
    }

    /** @return the column under x, −1 outside. */
    private int column(float x) {
        for (int i = 0; i < kinds.length; i++) if (x >= colX(i) && x < colX(i) + colW) return i;
        return -1;
    }

    private void pick(int kind, int idx) {
        aim(kind, idx);
        ed.openEv();
    }

    private void aim(int kind, int idx) {
        ed.evCode = code;
        ed.evKind = kind;
        ed.pickEv(idx);
    }

    /** Shift + click: the picked events of this column run to event {@code j}. */
    void extend(List<Doc.Ev> list, int j) {
        int[] r = ed.evRange(list.size());
        int lo = Math.min(r[0], j), hi = Math.max(r[1], j);
        ed.evIdx = j;
        ed.evLo = lo;
        ed.evHi = hi;
        ed.openEv();
    }

    /**
     * The row over a 天线 / 地线 group (Kelvin 2026-12-11 「上面一排按钮，可以勾选查看哪些轨道」): 母线, then a button
     * per lane, ticked ones with their track's colour under the name; the one K and 调线 act on is lit.
     */
    private void laneRow(float x, float y, float w) {
        Gfx g = ed.g;
        Im im = ed.im;
        Doc d = ed.s.doc;
        java.util.ArrayList<Integer> ids = new java.util.ArrayList<>();
        ids.add(Chan.NO_LANE);
        for (Doc.DLane l : d.lanes) ids.add(l.id);
        ids.subList(1, ids.size()).sort(Integer::compare);
        if (Gfx.PHONE) {                            // one finger-sized dropdown, beside 天线 / 地线 / 浪花…
            String[] names = new String[ids.size()];
            int sel = 0;
            for (int i = 0; i < names.length; i++) {
                names[i] = i == 0 ? "母线" : "轨道 " + EditorScreen.laneName(ids.get(i));
                if (Chan.lane == ids.get(i)) sel = i;
            }
            int r = im.dropdown("ea-lanes" + code, x + w - 170f, y - 64f, 170f, EditorScreen.PHONE_BH, names[sel],
                names, sel);
            if (r != sel) pickLane(ids.get(r), r == 0, false);
            return;
        }
        float bh = 22f;
        float bw = Math.min(56f, (w - 4f * (ids.size() - 1)) / ids.size());
        int size = bw < 34f ? 10 : 12;
        Color own = Chan.color(code == Chan.LINE_UP ? Chan.UP : Chan.LOW);
        for (int i = 0; i < ids.size(); i++) {
            int id = ids.get(i);
            float bx = x + i * (bw + 4f);
            boolean lit = Chan.lane == id, on = i == 0 || Chan.view.contains(id), hv = im.hover(bx, y, bw, bh);
            Color c = i == 0 ? own : Chan.laneColor(d, id);
            g.box(bx, y, bw, bh, 5f, lit ? Gfx.SEL : hv ? Gfx.BTN_HI : Gfx.BTN, lit ? c : Gfx.BTN_LINE);
            if (on && i > 0) g.rect(bx + 5f, y + bh - 5f, bw - 10f, 2f, c);
            g.text(i == 0 ? "母线" : EditorScreen.laneName(id), bx + bw * 0.5f, y + bh * 0.5f - 1f, size,
                lit || on ? Gfx.INK1 : Gfx.INK3, 1);
            if (hv) im.cursor(Cursor.SystemCursor.Hand);
            if (!im.click(new Im.Pair("ea-lane" + code, id), bx, y, bw, bh)) continue;
            pickLane(id, i == 0, im.ctrl || im.shift);
        }
    }

    /**
     * Picks 母线 or lane {@code id} for the height columns ({@code more}: ticks it beside the others); this group's line
     * is then the one last clicked, which K and a paste go on.
     */
    private void pickLane(int id, boolean whole, boolean more) {
        if (whole) Chan.lane = Chan.NO_LANE;
        else Chan.tick(id, more);
        if (ed.evCode > 0 && ed.evShown()) return;                  // a 浪花's event stays open
        boolean height = ed.evKind <= Chan.LOW || Chan.lift(ed.evKind);
        if (ed.evCode != code || height) {
            ed.evCode = code;
            ed.evKind = Chan.kinds(ed.s.doc, code)[0];
            ed.evIdx = -1;
        }
    }

    private void mark() {
        if (!gMarked) {
            ed.s.mark();
            gMarked = true;
        }
    }

    private void dragTo() {
        float b = ed.vBeat(ed.im.my);
        float ns = gS, ne = gE;
        if (grab == G_BODY) {
            float db = ed.snapDelta(b - gBeat);
            ns = gS + db;
            ne = gE + db;
        } else if (grab == G_START) {
            ns = Math.min(ed.snap(b), gE);
        } else {
            ne = Math.max(ed.snap(b), gS);
        }
        if (ns == gEv.start && ne == gEv.end) return;
        mark();
        gEv.start = ns;
        gEv.end = ne;
        gEv.flow = Float.NaN;
        ed.s.changed(true);
    }

    private void release() {
        Doc d = ed.s.doc;
        if (gMarked) {
            if (gEv != null) {
                List<Doc.Ev> list = Chan.list(d, code, gKind);
                if (list != null) {
                    list.sort((a, b) -> Float.compare(a.start, b.start));
                    ed.pickEv(list.indexOf(gEv));
                }
            }
            ed.s.changed(false);
        } else {
            ed.openEv();                                      // a click: open the event editor
        }
        grab = G_NONE;
        gEv = null;
        gMarked = false;
    }

    /**
     * Ctrl + drag over a column (Kelvin 2026-12-11 「ctrl+点击+移动鼠标可以选中一片区域，如果这片区域是空白就创造一个新的
     * 事件并打开这个事件窗口」): the events in beats {@code b0} … {@code b1} are picked; with none there, a new event
     * holding the value at {@code b0} fills it. Either way the event editor opens. Events picked before stay picked, of
     * whatever column (Kelvin 2026-12-27 「不能一边多选角度一边多选位置」), and with 多选 on nothing new is made.
     */
    void range(int kind, float b0, float b1) {
        Session s = ed.s;
        Doc d = s.doc;
        List<Doc.Ev> list = Chan.list(d, code, kind);
        if (list == null || b1 - b0 < 1e-3f) return;
        int lo = -1, hi = -1;
        for (int i = 0; i < list.size(); i++) {
            Doc.Ev e = list.get(i);
            if (hit(e, b0, b1)) {
                if (lo < 0) lo = i;
                hi = i;
            }
        }
        java.util.ArrayList<EventClip.Mark> was = before();
        if (!was.isEmpty() && lo >= 0) {
            java.util.ArrayList<EventClip.Mark> more = new java.util.ArrayList<>();
            for (int i = lo; i <= hi; i++) more.add(new EventClip.Mark(code, kind, Chan.lane, list.get(i)));
            ed.clips.add(was, more);
            return;
        }
        if (!was.isEmpty() && ed.picking()) {
            ed.im.toast("这一段没有事件");
            return;
        }
        ed.evCode = code;
        ed.evKind = kind;
        if (lo < 0) {
            Doc.DNote n = Chan.field(kind) ? null : d.byUid(code);
            float v = n != null ? Keyframes.valueAt(n, kind - Chan.POS, b0)
                : LineKeys.valueAt(list, Chan.base(d, code, kind), b0);
            s.mark();
            Doc.Ev e = new Doc.Ev(b0, b1, v, v, 1f);
            list.add(e);
            list.sort((a, b) -> Float.compare(a.start, b.start));
            ed.pickEv(list.indexOf(e));
            s.changed(false);
        } else {
            ed.pickEv(lo);
            ed.evHi = hi;
        }
        ed.openEv();
    }

    /** @return the events a dragged stretch adds to: the picked ones, none when it starts anew. */
    private java.util.ArrayList<EventClip.Mark> before() {
        return gAdd && ed.clips.active() ? ed.clips.picked() : new java.util.ArrayList<>();
    }

    /**
     * Ctrl + drag over several columns: every event of columns {@code c0} … {@code c1} in those beats is picked, beside
     * those picked before.
     */
    void box(int c0, int c1, float b0, float b1) {
        java.util.ArrayList<EventClip.Mark> all = new java.util.ArrayList<>();
        for (int i = c0; i <= c1; i++) {
            List<Doc.Ev> list = Chan.list(ed.s.doc, code, kinds[i]);
            if (list == null) continue;
            for (Doc.Ev e : list) {
                if (hit(e, b0, b1)) all.add(new EventClip.Mark(code, kinds[i], Chan.lane, e));
            }
        }
        if (all.isEmpty()) ed.im.toast("框住的几列里这一段没有事件");
        else ed.clips.add(before(), all);
    }

    /** @return true when {@code e} is at least partly in beats {@code b0} … {@code b1}. */
    private static boolean hit(Doc.Ev e, float b0, float b1) {
        return e.end > b0 && e.start < b1 || e.start == e.end && e.start >= b0 && e.start <= b1;
    }

    /** A double click on empty space: a keyframe at beat {@code b}. */
    void add(int kind, float b) {
        Session s = ed.s;
        Doc d = s.doc;
        s.mark();
        List<Doc.Ev> list = Chan.list(d, code, kind);
        if (list == null) return;
        if (Chan.lineKeys(kind)) {
            LineKeys.key(list, Chan.base(d, code, kind), b, ed.holdEnd(code));
        } else {
            Doc.DNote n = d.byUid(code);
            if (kind == Chan.POS && n.move.isEmpty()) n.approach(Note.DEFAULT_APPROACH_BEATS, Doc.SPAWN, 1f);
            Keyframes.key(n, kind - Chan.POS, b);
        }
        int idx = -1;
        for (int i = 0; i < list.size() && idx < 0; i++) {
            if (Math.abs(list.get(i).start - b) < 0.002f) idx = i;
        }
        for (int i = 0; i < list.size() && idx < 0; i++) {
            if (Math.abs(list.get(i).end - b) < 0.002f) idx = i;
        }
        pick(kind, idx);
        s.changed(false);
    }

    /** The hovered event's beats and values, left of the pointer. */
    private void tip(Doc.Ev e, int kind) {
        Gfx g = ed.g;
        float zero = Chan.zero(ed.s.doc, code, kind);
        String t = String.format(Locale.ROOT, "%s → %s 拍 · %s → %s", Im.fmt(e.start), Im.fmt(e.end),
            Chan.show(kind, e.from + zero), Chan.show(kind, e.to + zero));
        float tw = g.width(t, 12) + 16f, tx = ed.im.mx - tw - 14f, ty = ed.im.my - 12f;
        g.box(tx, ty, tw, 24f, 4f, Gfx.BAR2, Gfx.SEL_LINE);
        g.text(t, tx + 8f, ty + 12f, 12, Gfx.INK1);
    }
}
