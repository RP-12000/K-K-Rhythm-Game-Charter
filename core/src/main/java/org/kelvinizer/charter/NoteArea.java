package org.kelvinizer.charter;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Cursor;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.TimeUtils;
import org.kelvinizer.elements.Line;
import org.kelvinizer.elements.Note;
import org.kelvinizer.elements.NoteType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.TreeSet;

/**
 * 音符区（新制谱器，照 rpe-next 的竖向音符区）：时间竖着往上走，白线是播放头；看哪条线由上面的标签和左下的
 * 判定线列表决定，Ctrl 点可以几条线并排看（最多 3 条）。天线、地线一列一条轨道，浪花、潮汐画成横条；浪花线上
 * 按距离分格（一格 = 一条轨道宽），放的键直接绑在这根浪花上。用法和预览一样：拿工具点空白放键（长的往上拖出
 * 长度），点键选中、拖着挪（上下 = 时间，左右 = 轨道；上下拖是整体平移，绝对拍的事件也跟着走），拖长条顶端改长度，
 * 右键删，选择工具拖空白框选；放键、拖键默认吸到轨道正中（A 开关，按住 Alt 临时不吸）。拿着放键工具时浪花条不挡，
 * 点上去照样放键；绑在浪花上的键在天线、地线那一栏按它的横坐标大概画出来（淡一些，能选能拖时间，但在这里放的键不绑浪花）；
 * 选择工具（N）双击浪花 = 把它当判定线打开（音符区只剩它的绑定键，点空处放的键直接绑在它上面），预览里双击浪花也一样。
 * 左边的拍数尺拖着走时间。
 *
 * <p>The note area (rpe-next's vertical note area): time goes up, the white line is the playhead. The lines shown
 * come from the tabs and the line list (Ctrl adds up to three side by side); 天线 and 地线 have a column per lane, a
 * 浪花 has cells one lane wide and keys placed there are bound to it. Placing, picking, moving (in time as a whole:
 * absolute events go along), the length handle, right-click delete and box select work as in the preview; keys
 * snap to lane centres unless 吸附轨道 is off or Alt is held. A placing tool goes through 浪花 bars; with the select
 * tool a click picks a 浪花 and a double click opens it as a line (its bound keys alone; a click places one bound
 * to it), as a double click on it in the preview does. Keys bound to a 浪花 show faintly on its line about where
 * they land (by their x). The beat ruler on the left seeks.
 */
final class NoteArea {
    private static final Object GRAB = "na-grab";
    private static final int G_NONE = 0, G_PRESS = 1, G_MOVE = 2, G_LEN = 3, G_BOX = 4, G_PLACE = 5, G_SEEK = 6,
        G_PAN = 7;
    static final float RULER = 34f;
    private static final float SEA_HALF = 960f, CELL = 240f;
    private static final Color SKY_KEY = Gfx.c(0x80F0FF), GND_KEY = Gfx.c(0x5AA8FF);

    /** One line's share of the area this frame. */
    private static final class Part {
        int code;
        float x, w, colW;
        int[] cols;
        Doc.DNote tide;
        Line line;
    }

    /** A note drawn this frame: its head bar (centre y) and, when long, its tail's y. */
    private static final class Item {
        Doc.DNote n;
        Part p;
        float x, y, w, h, tail;
    }

    private final EditorScreen ed;
    private final ArrayList<Part> parts = new ArrayList<>();
    private final ArrayList<Item> items = new ArrayList<>();
    private int grab;
    private Doc.DNote gNote;
    /**
     * 拖长度（Kelvin 2026-12-26「可以拖动长条的时长」「还有潮汐，潮汐水雷等」）: how near the top of a long key (长条, 潮汐,
     * 潮汐水雷, 长的水雷) a press grabs its length, and the lengths of the selected long keys when the drag began.
     */
    private static final float GRIP = Gfx.PHONE ? 16f : 7f;
    private final HashMap<Integer, Float> gDur = new HashMap<>();
    private float gDur0;
    private Part gPart;
    private float gPx, gPy, gApplied, gXApplied;
    /** The beat a box began on. */
    private float gBoxBeat;
    private int gLaneApplied;
    private boolean gMarked;
    private final ArrayList<Doc.DNote> gSel = new ArrayList<>();
    /** {spot ({@link EditorScreen#spotOf}, −1 = none), seaX} of each moved note at the start of the move. */
    private final HashMap<Integer, float[]> gStart = new HashMap<>();
    /** The pulled key's beat at the start of the move. */
    private float gLeadBeat;
    private float pBeat, pFrac, pSeaX;
    private int pLane, pBound;
    private Line pLine;
    private long lastClick;
    private float lastX, lastY;

    NoteArea(EditorScreen ed) {
        this.ed = ed;
    }

    // ================================================================== layout

    /** @return the lane ids shown as columns: the chart's lanes, and with unlimited lanes every lane a key uses. */
    private static int[] columns(Doc d) {
        TreeSet<Integer> ids = new TreeSet<>();
        for (Doc.DLane l : d.lanes) ids.add(l.id);
        if (d.laneCount == 0) for (Doc.DNote n : d.notes) if (n.inLane()) ids.add(n.lane);
        int[] out = new int[ids.size()];
        int i = 0;
        for (int id : ids) out[i++] = id;
        return out;
    }

    private static int indexOf(int[] cols, int id) {
        for (int i = 0; i < cols.length; i++) if (cols[i] == id) return i;
        return -1;
    }

    /** @return the x of a key {@code frac} of the way from column {@code ci} to the next. */
    private static float keyX(Part p, int ci, float frac) {
        return p.x + (ci + 0.5f + frac) * p.colW;
    }

    /** @return ref units per pixel across a 浪花's part. */
    private static float seaK(Part p) {
        return (p.w - 8f) / (2f * SEA_HALF);
    }

    private static float seaPx(Part p, float seaX) {
        return p.x + 4f + (seaX + SEA_HALF) * seaK(p);
    }

    private float seaAt(Part p, float px) {
        return ed.snapSeaX((px - p.x - 4f) / seaK(p) - SEA_HALF, -SEA_HALF, SEA_HALF);
    }

    /** @return the spot (column × SPOTS + steps) under x for a key of {@code type}, −1 outside the columns. */
    private int spotAt(Part p, float px, NoteType type) {
        if (p.cols.length == 0) return -1;
        float c = (px - p.x) / p.colW - 0.5f;
        int last = (p.cols.length - 1) * EditorScreen.SPOTS;
        return ed.snapSpot(p.cols, MathUtils.clamp(Math.round(c * EditorScreen.SPOTS), 0, last), type);
    }

    private Part partAt(float px) {
        for (Part p : parts) if (px >= p.x && px < p.x + p.w) return p;
        return null;
    }

    // ================================================================== frame

    void draw(float x, float y, float w, float h) {
        Gfx g = ed.g;
        Im im = ed.im;
        Doc d = ed.s.doc;
        g.box(x, y, w, h, 6f, Gfx.BAR, Gfx.LINE);
        if (!Gfx.PHONE) tabs(x, y, w);              // a phone has its own 天线 / 地线 / 浪花… buttons above
        // the parts, side by side right of the ruler
        parts.clear();
        int[] cols = columns(d);
        float px = x + RULER, pw = (w - RULER - 4f) / ed.shown.size();
        for (int code : ed.shown) {
            Part p = new Part();
            p.code = code;
            p.x = px;
            p.w = pw - 4f;
            if (code > 0) {
                p.tide = d.byUid(code);
                p.line = p.tide != null ? p.tide.line : Line.LOWER;
                p.cols = new int[0];
                p.colW = CELL * seaK(p);
            } else {
                p.line = code == Chan.LINE_UP ? Line.UPPER : Line.LOWER;
                p.cols = cols;
                p.colW = p.w / Math.max(1, cols.length);
            }
            parts.add(p);
            px += pw;
        }
        float top = ed.vTop, bot = ed.vBot;
        for (Part p : parts) partHead(p, y + (Gfx.PHONE ? 4f : 30f));
        im.pushClip(x, top, w, bot - top);
        grid(x, w, top, bot);
        for (Part p : parts) columnsOf(p, top, bot);
        layoutItems(top, bot);
        for (Item it : items) drawItem(it);
        Item hot = grab == G_NONE && im.hover(x + RULER, top, w - RULER, bot - top) ? hit(im.mx, im.my) : null;
        if (hot != null) outline(hot, Gfx.INK2, 1f);
        ghost(hot, x, w, top, bot);
        if (grab == G_BOX && Gfx.PHONE) {
            // a finger at the top or bottom edge moves the time on and the box goes on (Kelvin 2026-12-19 「如果我把手指
            // 拖动的位置超出了屏幕，就自动滚动然后多选」)
            float over = im.my < top + 14f ? top + 14f - im.my : im.my > bot - 14f ? bot - 14f - im.my : 0f;
            if (over != 0f && !ed.pb.playing()) {
                float sp = Math.signum(over) * Math.min(14f, 3f + Math.abs(over) * 0.25f);      // beats a second
                ed.seekBeat(Math.max(0f, ed.beat + sp * Math.min(0.05f, Gdx.graphics.getDeltaTime())));
            }
            gPy = ed.vy(gBoxBeat);                  // where it began stays on its beat
        }
        if (grab == G_BOX) {
            float bx = Math.min(gPx, im.mx), by = Math.min(gPy, im.my);
            g.rect(bx, by, Math.abs(im.mx - gPx), Math.abs(im.my - gPy), Gfx.GND, 0.12f);
            g.stroke(bx, by, Math.abs(im.mx - gPx), Math.abs(im.my - gPy), 2f, 1f, Gfx.GND);
        }
        g.line(x + 2f, ed.vPlay, x + w - 2f, ed.vPlay, 1.8f, Gfx.INK1);
        im.popClip();
        input(x, top, w, bot - top, hot);
    }

    /** The line tabs: 天线, 地线 and each 浪花 shown; a click shows that line alone, Ctrl / Shift + click adds it. */
    private void tabs(float x, float y, float w) {
        Gfx g = ed.g;
        Im im = ed.im;
        ArrayList<Integer> codes = new ArrayList<>();
        codes.add(Chan.LINE_UP);
        codes.add(Chan.LINE_LOW);
        for (int c : ed.shown) if (c > 0) codes.add(c);
        float tx = x + 6f;
        for (int c : codes) {
            String n = ed.lineName(c);
            float tw = g.width(n, 12) + 18f;
            if (tx + tw > x + w - 6f) break;
            boolean on = ed.shown.contains(c);
            boolean hv = im.hover(tx, y + 4f, tw, 22f);
            g.box(tx, y + 4f, tw, 22f, 5f, on ? Gfx.SEL : hv ? Gfx.BTN_HI : Gfx.BTN, on ? Gfx.GND : Gfx.BTN_LINE);
            g.text(n, tx + tw * 0.5f, y + 15f, 12, on ? Gfx.INK1 : Gfx.INK2, 1);
            if (hv) im.cursor(Cursor.SystemCursor.Hand);
            if (im.click(new Im.Pair("na-tab", c), tx, y + 4f, tw, 22f)) ed.showLine(c, ed.adding());
            tx += tw + 6f;
        }
        String snap = "轨道吸附 " + EditorScreen.SNAP_LABELS[ed.laneSnapIdx];
        if (tx + g.width(snap, 11) < x + w - 8f) {
            g.text(snap, x + w - 8f, y + 15f, 11, ed.snapOn() ? Gfx.OK : Gfx.INK3, 2);
        }
    }

    /** A part's name and the lane ids over its columns. */
    private void partHead(Part p, float y) {
        Gfx g = ed.g;
        if (p.code > 0) {
            String n = ed.lineName(p.code)
                + (p.tide != null && p.tide.spanned() ? " · 长 " + Im.fmt(p.tide.spanW) : "");
            g.text(g.fit(n, 11, p.w), p.x + p.w * 0.5f, y + 10f, 11, Gfx.TIDE, 1);
            return;
        }
        if (ed.shown.size() > 1) {
            g.text(ed.lineName(p.code), p.x + p.w * 0.5f, y + 4f, 10, p.code == Chan.LINE_UP ? SKY_KEY : GND_KEY, 1);
        }
        int size = p.colW < 22f ? 8 : 10;
        for (int i = 0; i < p.cols.length; i++) {
            g.text(EditorScreen.laneName(p.cols[i]), p.x + (i + 0.5f) * p.colW, y + (ed.shown.size() > 1 ? 15f : 10f),
                size, Gfx.INK3, 1);
        }
    }

    /** Beat lines at the snap step (whole beats brighter, numbered on the ruler). */
    private void grid(float x, float w, float top, float bot) {
        Gfx g = ed.g;
        float st = ed.step() > 0f ? ed.step() : 0.25f;
        while (st * ed.vPpb < 7f) st *= 2f;
        float b0 = ed.vBeat(bot), b1 = ed.vBeat(top);
        for (float b = (float) Math.floor(b0 / st) * st; b <= b1; b += st) {
            float yy = ed.vy(b);
            boolean whole = Math.abs(b - Math.round(b)) < 1e-3f;
            g.line(x + RULER, yy, x + w - 2f, yy, 1f, whole ? Gfx.SEL_LINE : Gfx.LINE2);
            if (whole) g.text(Integer.toString(Math.round(b)), x + RULER - 5f, yy, 10, Gfx.INK3, 2);
        }
        g.line(x + RULER, top, x + RULER, bot, 1f, Gfx.LINE);
    }

    /** Column lines (a lane each), or a 浪花's cells and its length. */
    private void columnsOf(Part p, float top, float bot) {
        Gfx g = ed.g;
        if (p.code > 0) {
            for (float v = -SEA_HALF; v <= SEA_HALF + 1f; v += CELL) {
                g.line(seaPx(p, v), top, seaPx(p, v), bot, 1f, Math.abs(v) < 1f ? Gfx.SEL_LINE : Gfx.LINE2);
            }
            if (p.tide != null && p.tide.spanned()) {
                float a = seaPx(p, p.tide.spanX + ed.s.doc.cameraFrame - p.tide.spanW * 0.5f);
                float b = seaPx(p, p.tide.spanX + ed.s.doc.cameraFrame + p.tide.spanW * 0.5f);
                g.rect(a, top, b - a, bot - top, Gfx.TIDE, 0.05f);
            }
            return;
        }
        for (int i = 0; i <= p.cols.length; i++) {
            g.line(p.x + i * p.colW, top, p.x + i * p.colW, bot, 1f, Gfx.LINE2);
        }
    }

    private Color keyColor(Doc.DNote n) {
        switch (n.type) {
            case MINE:
            case TIDE_MINE: return Gfx.MINE;
            case DRAG: return Chan.DRAG;
            case UNIVERSAL: return Gfx.TIDE;
            default: return n.line == Line.UPPER ? SKY_KEY : GND_KEY;
        }
    }

    /**
     * Places every note of the shown lines that is in view: the 浪花 / 潮汐 bars first, so every key is drawn over them
     * and picked before them (Kelvin 2026-12-13: some keys were under the bars, by their order in the chart).
     */
    private void layoutItems(float top, float bot) {
        items.clear();
        Doc d = ed.s.doc;
        float bLo = ed.vBeat(bot + 12f), bHi = ed.vBeat(top - 12f);
        for (int pass = 0; pass < 2; pass++) for (Doc.DNote n : d.notes) {
            if (n.end() < bLo || n.judgement > bHi || Chan.tide(n) != (pass == 0)) continue;
            for (Part p : parts) {
                Item it = place(n, p);
                if (it == null) continue;
                it.y = ed.vy(n.judgement);
                it.tail = n.sustained() ? ed.vy(n.end()) : it.y;
                items.add(it);
            }
        }
    }

    /** @return where {@code n} is drawn in part {@code p}, null when it is not on that line. */
    private Item place(Doc.DNote n, Part p) {
        Item it = new Item();
        it.n = n;
        it.p = p;
        it.h = 8f;                                      // drags as big as keys (Kelvin 2026-12-11)
        if (p.code > 0) {
            if (n.bound != p.code) return null;
            float cw = CELL * seaK(p) * 0.8f;
            it.w = cw;
            it.x = seaPx(p, n.seaX) - it.w * 0.5f;
            return it;
        }
        if (n.bound != 0) {                             // a key on a 浪花: about where it lands (Kelvin 2026-12-11)
            Doc.DNote t = ed.s.doc.byUid(n.bound);
            if (t == null || t.line != p.line || p.cols.length == 0) return null;
            int i0 = indexOf(p.cols, 0), i1 = 0;
            while (i1 < p.cols.length && p.cols[i1] <= 0) i1++;
            float axis = p.x + (i0 >= 0 ? i0 + 0.5f : i1) * p.colW;   // lane 0's centre, else between −1 and 1
            it.w = Math.max(6f, p.colW * 0.8f);
            it.x = MathUtils.clamp(axis + n.seaX * p.colW / CELL, p.x, p.x + p.w) - it.w * 0.5f;
            return it;
        }
        if (n.line != p.line) return null;
        if (n.inLane()) {
            int ci = indexOf(p.cols, n.lane);
            if (ci < 0) return null;
            it.w = Math.max(6f, p.colW - 6f);
            it.x = keyX(p, ci, n.frac) - it.w * 0.5f;
            return it;
        }
        // a 浪花 / 潮汐 or their mines: across the window, or over its length
        it.x = p.x + 2f;
        it.w = p.w - 4f;
        if (n.spanned() && p.cols.length > 0) {
            int axis = 0;
            while (axis < p.cols.length && p.cols[axis] < 0) axis++;
            float k = p.colW / CELL, ax = p.x + axis * p.colW;
            it.x = Math.max(p.x, ax + (n.spanX - n.spanW * 0.5f) * k);
            it.w = Math.min(p.x + p.w, ax + (n.spanX + n.spanW * 0.5f) * k) - it.x;
            if (it.w < 6f) {                                    // a 浪花 of no length (game §8.69) stays clickable
                it.x -= (6f - it.w) * 0.5f;
                it.w = 6f;
            }
        }
        it.h = 7f;
        return it;
    }

    private void drawItem(Item it) {
        Gfx g = ed.g;
        Doc.DNote n = it.n;
        Color c = keyColor(n);
        float a = n.fake ? 0.4f : 1f;
        if (n.bound != 0 && it.p.code < 0) a *= 0.55f;          // on a 浪花, shown about where it lands
        if (n.sustained()) g.rect(it.x + 3f, it.tail, Math.max(2f, it.w - 6f), it.y - it.tail, c, 0.3f * a);
        if (n.type == NoteType.MINE && !n.sustained()) {
            float cx = it.x + it.w * 0.5f, r = Math.min(7f, it.w * 0.3f);
            g.line(cx - r, it.y - r, cx + r, it.y + r, 2.2f, c, a);
            g.line(cx - r, it.y + r, cx + r, it.y - r, 2.2f, c, a);
        } else {
            g.rrect(it.x, it.y - it.h * 0.5f, it.w, it.h, 2f, c, a);
        }
        if (ed.s.sel.contains(n.uid)) {
            outline(it, Gfx.INK1, 1.6f);
            // the length handle: drag it up or down
            if (n.sustained()) g.rrect(it.x + it.w * 0.25f, it.tail - 2.5f, it.w * 0.5f, 5f, 2f, Gfx.INK1, 0.9f);
        }
    }

    private void outline(Item it, Color c, float width) {
        ed.g.stroke(it.x - 2f, Math.min(it.tail, it.y - it.h * 0.5f) - 2f, it.w + 4f,
            it.y + it.h * 0.5f - Math.min(it.tail, it.y - it.h * 0.5f) + 4f, 3f, width, c);
    }

    /** @return the note under the pointer: heads first, the last drawn on top. */
    private Item hit(float mx, float my) {
        boolean placing = ed.placing();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = items.size() - 1; i >= 0; i--) {
                Item it = items.get(i);
                if (placing && Chan.tide(it.n)) continue;          // a 浪花 bar spans the part: keys go through it
                if (mx < it.x - 2f || mx > it.x + it.w + 2f) continue;
                boolean head = Math.abs(my - it.y) <= it.h * 0.5f + 4f;
                boolean body = it.n.sustained() && my >= it.tail - 3f && my <= it.y;
                if (pass == 0 ? head : body) return it;
            }
        }
        return null;
    }

    /** The key about to be placed, under the pointer. */
    private void ghost(Item hot, float x, float w, float top, float bot) {
        Im im = ed.im;
        if (grab == G_PLACE) {
            float yy = ed.vy(pBeat), tail = yy;
            if (ed.longTool()) tail = Math.min(yy, ed.vy(ed.snap(ed.vBeat(im.my))));
            Part p = gPart;
            float gx, gw;
            if (pBound != 0) {
                gw = CELL * seaK(p) * 0.8f;
                gx = seaPx(p, pSeaX) - gw * 0.5f;
            } else if (laneless()) {
                gx = p.x + 2f;
                gw = p.w - 4f;
            } else {
                gw = Math.max(6f, p.colW - 6f);
                gx = keyX(p, indexOf(p.cols, pLane), pFrac) - gw * 0.5f;
            }
            if (tail < yy) ed.g.rect(gx + 3f, tail, gw - 6f, yy - tail, Gfx.INK1, 0.15f);
            ed.g.rrect(gx, yy - 4f, gw, 8f, 2f, Gfx.INK1, 0.45f);
            if (pBound == 0) mirror(pBeat, ed.longTool() ? Math.max(0f, ed.snap(ed.vBeat(im.my)) - pBeat) : 0f,
                pLane, pFrac, pLine);
            return;
        }
        boolean here = im.hover(x + RULER, top, w - RULER, bot - top);
        if (grab == G_NONE && !here) fromPreview(top, bot);
        if (hot != null || grab != G_NONE || !ed.placing() || !here) return;
        Part p = partAt(im.mx);
        if (p == null) return;
        float yy = ed.vy(ed.snap(ed.vBeat(im.my))), gx, gw;
        if (p.code > 0) {
            if (!Doc.bindable(ed.placeType())) return;
            gw = CELL * seaK(p) * 0.8f;
            gx = seaPx(p, seaAt(p, im.mx)) - gw * 0.5f;
        } else if (laneless()) {
            gx = p.x + 2f;
            gw = p.w - 4f;
            if (p.cols.length > 0) {
                int c = MathUtils.clamp((int) ((im.mx - p.x) / p.colW), 0, p.cols.length - 1);
                mirror(ed.snap(ed.vBeat(im.my)), 0f, p.cols[c], 0f, p.line);
            }
        } else {
            int q = spotAt(p, im.mx, ed.placeType());
            if (q < 0) return;
            gw = Math.max(6f, p.colW - 6f);
            gx = keyX(p, q / EditorScreen.SPOTS, (q % EditorScreen.SPOTS) / (float) EditorScreen.SPOTS) - gw * 0.5f;
            float frac = Doc.betweenable(ed.placeType()) ? (q % EditorScreen.SPOTS) / (float) EditorScreen.SPOTS : 0f;
            mirror(ed.snap(ed.vBeat(im.my)), 0f, p.cols[q / EditorScreen.SPOTS], frac, p.line);
        }
        ed.g.rrect(gx, yy - 4f, gw, 8f, 2f, Gfx.INK1, 0.3f);
    }

    /** The key the preview is about to place, where it will land among the columns. */
    private void fromPreview(float top, float bot) {
        float b = ed.pgBeat;
        if (Float.isNaN(b) || ed.pgLine == null) return;
        float yy = ed.vy(b), tail = ed.vy(b + ed.pgDur);
        if (yy < top || tail > bot) return;
        for (Part p : parts) {
            if (p.code > 0 || p.line != ed.pgLine) continue;
            float gx, gw;
            if (laneless()) {
                gx = p.x + 2f;
                gw = p.w - 4f;
            } else {
                int ci = indexOf(p.cols, ed.pgLane);
                if (ci < 0) continue;
                gw = Math.max(6f, p.colW - 6f);
                gx = keyX(p, ci, ed.pgFrac) - gw * 0.5f;
            }
            if (tail < yy) ed.g.rect(gx + 3f, tail, gw - 6f, yy - tail, Gfx.INK1, 0.15f);
            ed.g.rrect(gx, yy - 4f, gw, 8f, 2f, Gfx.INK1, 0.45f);
        }
    }

    /** Hands the key about to be placed to the preview, which draws it there too. */
    private void mirror(float beat, float dur, int lane, float frac, Line line) {
        ed.naBeat = beat;
        ed.naDur = dur;
        ed.naLane = lane;
        ed.naFrac = frac;
        ed.naLine = line;
    }

    private boolean laneless() {
        return ed.tool >= EditorScreen.T_TIDE && ed.tool <= EditorScreen.T_TSMINE;
    }

    // ================================================================== input

    private void input(float x, float top, float w, float h, Item hot) {
        Im im = ed.im;
        Session s = ed.s;
        boolean in = im.hover(x, top, w, h), onRuler = in && im.mx < x + RULER;
        if (in && im.wheel != 0f) ed.wheelV();
        if (in && im.pinch != 1f) ed.pinchV();
        if (Gfx.PHONE && im.pinching) twoFingers(in);
        Item len = in && !onRuler && grab == G_NONE ? tailAt(im.mx, im.my) : null;
        // another key's head right there wins over the top of a long key that is not selected
        if (len != null && hot != null && hot.n != len.n && !s.sel.contains(len.n.uid)
            && Math.abs(im.my - hot.y) <= hot.h * 0.5f + 4f) len = null;
        if (len != null || onRuler || grab == G_LEN) im.cursor(Cursor.SystemCursor.VerticalResize);
        else if (hot != null) im.cursor(Cursor.SystemCursor.Hand);
        if (im.pressed && !im.rightPressed && in && grab == G_NONE && im.active == null && !im.popupOpen()) {
            im.active = GRAB;
            press(hot, len, onRuler);
        }
        if (im.rightPressed && hot != null && grab == G_NONE) {
            s.mark();
            s.doc.notes.remove(hot.n);
            s.sel.remove(hot.n.uid);
            s.changed(false);
        }
        if (grab != G_NONE) {
            if (im.released || !im.down) release();
            else drag();
        }
    }

    /** What was picked before the last press, and when that was: two fingers put it back. */
    private ArrayList<Integer> selWas;
    private long pressAt;

    /**
     * 双指滑动（Kelvin 2026-12-19「右侧按键面板双指滑动/单指滑动都可以，双指就不会选择到。这在按键密集的区域很有用」）：
     * 两根手指一起上下滑 = 挪时间；第一根手指刚才按中的键不算选中，也不拖、不放键。
     * Two fingers sliding move the time; what the first of them pressed a moment ago is not picked, dragged or placed.
     */
    private void twoFingers(boolean in) {
        Session s = ed.s;
        if (selWas != null && TimeUtils.millis() - pressAt < 500) {
            s.sel.clear();
            s.sel.addAll(selWas);
        }
        selWas = null;
        if (grab != G_NONE) {
            if (gMarked) s.changed(false);
            grab = G_NONE;
            gNote = null;
            gMarked = false;
        }
        if (in && ed.im.pinchDy != 0f && !ed.pb.playing()) {
            ed.seekBeat(Math.max(0f, ed.beat + ed.im.pinchDy / ed.g.zoom / ed.vPpb));
        }
    }

    /** @return the long key whose top is at the pointer, a selected one first; none while a tool places keys. */
    private Item tailAt(float mx, float my) {
        if (ed.placing()) return null;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = items.size() - 1; i >= 0; i--) {
                Item it = items.get(i);
                if (!it.n.sustained() || (pass == 0) != ed.s.sel.contains(it.n.uid)) continue;
                if (mx < it.x - 2f || mx > it.x + it.w + 2f || Math.abs(my - it.tail) > GRIP) continue;
                return it;
            }
        }
        return null;
    }

    private void press(Item hot, Item len, boolean onRuler) {
        Im im = ed.im;
        Session s = ed.s;
        long now = TimeUtils.millis();
        selWas = Gfx.PHONE ? new ArrayList<>(s.sel) : null;
        pressAt = now;
        boolean twice = now - lastClick < 400 && Math.abs(im.mx - lastX) < 6f && Math.abs(im.my - lastY) < 6f;
        lastClick = now;
        lastX = im.mx;
        lastY = im.my;
        gPx = im.mx;
        gPy = im.my;
        gMarked = false;
        if (onRuler) {
            grab = G_SEEK;
            ed.seekBeat(ed.snap(ed.vBeat(im.my)));
            return;
        }
        if (len != null && !(twice && Chan.tide(len.n))) {      // its top: the length, of every selected long key
            Doc.DNote n = len.n;
            if (!s.sel.contains(n.uid)) s.select(n, ed.adding());
            ed.insp.show(Inspector.NOTE);
            grab = G_LEN;
            gNote = n;
            gDur0 = n.duration;
            gDur.clear();
            for (Doc.DNote x : s.selected()) if (x.sustained()) gDur.put(x.uid, x.duration);
            return;
        }
        if (hot != null) {
            Doc.DNote n = hot.n;
            if (twice && Chan.tide(n)) {                      // a 浪花 opens as a line
                ed.showLine(n.uid, ed.adding());
                return;
            }
            if (twice) ed.insp.show(Inspector.NOTE);             // a key: its properties
            if (ed.adding()) s.select(n, true);
            else if (!s.sel.contains(n.uid)) s.select(n, false);
            ed.insp.show(Inspector.NOTE);
            grab = G_PRESS;
            gNote = n;
            gPart = hot.p;
            return;
        }
        Part p = partAt(im.mx);
        if (!ed.placing() || p == null) {
            if (!ed.adding()) s.sel.clear();
            // a phone: the box needs 多选 on, a finger on the empty part moves the time otherwise (Kelvin 2026-12-19
            // 「没有选择多选的时候，是可以拖动右侧的放按键的界面的」)
            grab = Gfx.PHONE && !ed.adding() ? G_PAN : G_BOX;
            gBoxBeat = ed.vBeat(im.my);
            return;
        }
        NoteType type = ed.placeType();
        pBound = 0;
        pFrac = 0f;
        if (p.code > 0) {
            if (p.tide == null || !Doc.bindable(type)) {
                im.toast("浪花线上只能放水滴、水流和 Drag");
                return;
            }
            pBound = p.code;
            pSeaX = seaAt(p, im.mx);
            pLine = p.tide.line;
            pLane = s.doc.lanes.isEmpty() ? 1 : s.doc.lanes.get(0).id;
        } else {
            if (p.cols.length == 0) return;
            pLine = p.line;
            if (laneless()) {
                pLane = p.cols[MathUtils.clamp((int) ((im.mx - p.x) / p.colW), 0, p.cols.length - 1)];
            } else {
                int q = spotAt(p, im.mx, type);
                pLane = p.cols[q / EditorScreen.SPOTS];
                pFrac = Doc.betweenable(type) ? (q % EditorScreen.SPOTS) / (float) EditorScreen.SPOTS : 0f;
            }
        }
        pBeat = ed.snap(ed.vBeat(im.my));
        gPart = p;
        grab = G_PLACE;
    }

    private void drag() {
        Im im = ed.im;
        switch (grab) {
            case G_PRESS:
                if (Math.abs(im.mx - gPx) > 4f || Math.abs(im.my - gPy) > 4f) startMove();
                break;
            case G_MOVE:
                moveTo();
                break;
            case G_LEN: {
                float st = ed.step() > 0f ? ed.step() : 0.05f;
                float dur = Math.max(st, ed.snap(ed.vBeat(im.my)) - gNote.judgement);
                if (dur != gNote.duration) {
                    mark();
                    float by = dur - gDur0;                     // the others by as much, none shorter than a step
                    for (java.util.Map.Entry<Integer, Float> e : gDur.entrySet()) {
                        Doc.DNote x = ed.s.doc.byUid(e.getKey());
                        if (x == null) continue;
                        boolean auto = x.height > 0f && ed.s.doc.autoTail(x);
                        x.duration = x == gNote ? dur : Math.max(st, e.getValue() + by);
                        if (auto) ed.s.doc.setAutoTail(x);
                    }
                    ed.s.changed(true);
                }
                break;
            }
            case G_SEEK:
                ed.seekBeat(ed.snap(ed.vBeat(im.my)));
                break;
            case G_PAN: {
                float to = Math.max(0f, ed.beat + gBoxBeat - ed.vBeat(im.my));
                if (!ed.pb.playing() && Math.abs(to - ed.beat) > 1e-3f) ed.seekBeat(to);
                break;
            }
            default:
        }
    }

    private void mark() {
        if (!gMarked) {
            ed.s.mark();
            gMarked = true;
        }
    }

    private void startMove() {
        grab = G_MOVE;
        gApplied = 0f;
        gXApplied = 0f;
        gLaneApplied = 0;
        gSel.clear();
        gSel.addAll(ed.s.selected());
        gStart.clear();
        int[] cols = columns(ed.s.doc);
        for (Doc.DNote n : gSel) gStart.put(n.uid, new float[]{EditorScreen.spotOf(cols, n), n.seaX, n.spanX});
        gLeadBeat = gNote.judgement;
        gPart.cols = cols;
    }

    private void moveTo() {
        Im im = ed.im;
        // the pulled key lands as a placed one would (EditorScreen.snapSpot / snapSeaX), the rest move with it
        float db = ed.snap(gLeadBeat + ed.vBeat(im.my) - ed.vBeat(gPy)) - gLeadBeat;
        int dl = 0;
        float dx = 0f;
        float[] lead = gStart.get(gNote.uid);
        if (gPart.code > 0) {
            float raw = (im.mx - gPx) / seaK(gPart), sx = CELL * ed.laneStep() / EditorScreen.SPOTS;
            dx = gNote.bound == gPart.code && lead != null ? ed.seaMove(lead[1], raw, -SEA_HALF, SEA_HALF)
                : Math.round(raw / sx) * sx;
        } else if (gPart.cols.length > 0) {
            ArrayList<Integer> starts = new ArrayList<>();
            for (float[] st : gStart.values()) starts.add((int) st[0]);
            dl = ed.moveSpots(gPart.cols, gNote.type, lead != null ? (int) lead[0] : -1,
                Math.round((im.mx - gPx) / gPart.colW * EditorScreen.SPOTS), starts);
        }
        if (db == gApplied && dl == gLaneApplied && dx == gXApplied) return;
        mark();
        for (Doc.DNote n : gSel) {
            // 整体平移: absolute events go along too, or a key flying in on absolute beats misses its new beat
            // (Kelvin 2026-12-10: 「拖动的按键没法显示在实机界面」)
            n.shift(db - gApplied);
            float[] st = gStart.get(n.uid);
            if (st == null) continue;
            if (st[0] >= 0 && gPart.code < 0) EditorScreen.putAt(gPart.cols, n, (int) st[0] + dl);
            if (n.bound != 0 && n.bound == gPart.code) n.seaX = MathUtils.clamp(st[1] + dx, -SEA_HALF, SEA_HALF);
            if (n.spanned() && gPart.code < 0) {                // a 浪花 of its own length: its middle moves
                float m = EditorScreen.SPAN_X_MAX;
                n.spanX = MathUtils.clamp(st[2] + dl * CELL / EditorScreen.SPOTS, -m, m);
            }
        }
        gApplied = db;
        gLaneApplied = dl;
        gXApplied = dx;
        ed.s.changed(true);
    }

    private void release() {
        Session s = ed.s;
        switch (grab) {
            case G_PLACE:
                if (ed.im.released) commit();
                break;
            case G_BOX:
                if (ed.im.released) box();
                break;
            case G_MOVE:
            case G_LEN:
                if (gMarked) s.changed(false);
                break;
            default:
        }
        grab = G_NONE;
        gNote = null;
        gMarked = false;
    }

    private void commit() {
        Session s = ed.s;
        float st = ed.step() > 0f ? ed.step() : 0.05f;
        float t1 = ed.snap(ed.vBeat(ed.im.my));
        float dur = ed.longTool() ? t1 - pBeat : 0f;
        if (dur < st * 0.5f) dur = ed.longTool() ? 1f : 0f;
        NoteType type = ed.placeType();
        Doc.DNote n = new Doc.DNote(type, pLine, pLane, pBeat);
        if (Doc.betweenable(type)) n.frac = pFrac;
        if (pBound != 0) {
            n.bound = pBound;
            n.seaX = pSeaX;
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
        ed.insp.show(Inspector.NOTE);
    }

    /** Selects every note the box touches (added to the selection with Ctrl / Shift). */
    private void box() {
        Im im = ed.im;
        float x0 = Math.min(gPx, im.mx), x1 = Math.max(gPx, im.mx);
        float y0 = Math.min(gPy, im.my), y1 = Math.max(gPy, im.my);
        if (x1 - x0 < 3f && y1 - y0 < 3f) return;
        layoutItems(Math.min(y0, ed.vTop), Math.max(y1, ed.vBot));  // the part of the box that scrolled out of sight too
        for (Item it : items) {
            float top = Math.min(it.tail, it.y - it.h * 0.5f), bottom = it.y + it.h * 0.5f;
            if (it.x + it.w >= x0 && it.x <= x1 && bottom >= y0 && top <= y1) ed.s.sel.add(it.n.uid);
        }
        if (!ed.s.sel.isEmpty()) ed.insp.show(Inspector.NOTE);
    }
}
