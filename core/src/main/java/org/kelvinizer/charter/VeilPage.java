package org.kelvinizer.charter;

import com.badlogic.gdx.graphics.Color;
import org.kelvinizer.elements.NoteDistortion;
import org.kelvinizer.elements.Veil;

import java.util.List;

/**
 * 水帘和漩涡的编辑界面（制谱器 4.2，Kelvin 2026-12-27：「新设计一下这个事件界面，仿照母线/不同的分轨判定线那种类型，有一个原点+
 * 每个顶点相对于原点的坐标，每次最多只能显示两个顶点」）：选中一块，事件区就是它的事件列。多边形分「原点」（位置、透明、故障、扭曲，
 * 要的话加角度、模糊）和顶点（最多两个，各有 x、y 两列，从原点量）；圆形没有顶点，像按键一样最多并排三列（「圆形的就和普通按键一样，
 * 最多显示3个并列的」）。顶点个数在新建时定好。第一个事件开始时出现，最后一个事件结束时消失，事件删光整块就删掉；漩涡另外有
 * 「生效」「失效」两个时间点，管哪段时间挡手指。
 *
 * <p>The 水帘 / 漩涡 page: the picked one's event columns take the event area, as a judgement line's do. A polygon
 * shows its 原点 (place, opacity, glitch, distortion, and angle and blur when wanted) or one or two of its points, x and
 * y each from the 原点; a circle has no points and shows three columns at most, picked as a key's are. The number of
 * points is chosen when it is made. It is on screen from its first event to its last and goes with its last event; a
 * 漩涡 also has the two beats between which it blocks fingers.
 */
final class VeilPage {
    /** Height of the picked one's settings over its columns on a computer. */
    static final float HEAD = 74f;
    /** How long a new one is, in beats. */
    private static final float NEW_BEATS = 8f;
    private static final int GRID = 6;
    private static final String[] SHAPES = {"多边形", "圆形"};
    private final EditorScreen ed;
    private final Gfx g;
    private final Im im;
    private final EventArea area;
    /** What the next new one is: a polygon with {@link #newPoints} points, or a circle. */
    private boolean newPolygon = true;
    private int newPoints = 4;
    /** 故障 / 扭曲's other settings are open ({@link Chan#V_GLITCH} or {@link Chan#V_DIST}), 0 = none. */
    int fx;
    /** A phone: the settings window and the 原点 / 顶点 list are open. */
    boolean win;
    private boolean list;
    /** The one last drawn: another one starts on its 原点. */
    private int last;

    VeilPage(EditorScreen ed) {
        this.ed = ed;
        this.g = ed.g;
        this.im = ed.im;
        this.area = new EventArea(ed);
    }

    // ================================================================== what is open

    /** @return true while the page has the event area. */
    boolean on() {
        return ed.insp.veilTab() && ed.insp.visible();
    }

    /** @return the picked 水帘 or 漩涡 while the page is open, else null. */
    Doc.DVeil sel() {
        return on() ? ed.s.doc.veilByUid(ed.s.veilSel) : null;
    }

    /** Opens the page on {@code v}; the notes and events picked are let go of. */
    void select(Doc.DVeil v) {
        ed.s.sel.clear();
        if (v.uid != ed.s.veilSel || !on()) {
            ed.closeEv();
            fx = 0;
        }
        ed.s.veilSel = v.uid;
        ed.insp.show(v.curtain ? Inspector.CURTAIN : Inspector.VEIL);
        ed.evCode = v.uid;
        sync();
    }

    /** Opens the page with none picked: the form for a new one. */
    void open(boolean curtain) {
        ed.s.sel.clear();
        ed.s.veilSel = 0;
        ed.closeEv();
        fx = 0;
        ed.insp.show(curtain ? Inspector.CURTAIN : Inspector.VEIL);
    }

    /** Back to the lines' or the note's events. */
    void close() {
        if (Chan.veil(ed.s.doc, ed.evCode) != null) {
            ed.closeEv();
            ed.evCode = Chan.LINE_LOW;
        }
        fx = 0;
        win = list = false;
        ed.s.veilSel = 0;
        if (!ed.insp.veilTab()) return;
        ed.insp.close();
        ed.insp.tab = Inspector.floating() ? Inspector.NOTE : Inspector.EVENT;
    }

    /** Once a frame: what went away with an undo, a deletion or another page is let go of. */
    void tidy() {
        Session s = ed.s;
        if (s.gone != null) {
            im.toast(s.gone + " 没有事件了，整块删掉了（撤销可以恢复）");
            s.gone = null;
        }
        if (on() && (!s.sel.isEmpty() || sel() == null && !ed.veilTool())) close();
        if (!on() && ed.evOpen && Chan.ofVeil(ed.evKind)) ed.closeEv();
        if (ed.evOpen && Chan.ofVeil(ed.evKind) && Chan.veil(s.doc, ed.evCode) == null) ed.closeEv();
        if (sel() == null) fx = 0;
        sync();
    }

    private void sync() {
        int uid = ed.s.veilSel;
        if (uid == last) return;
        last = uid;
        list = false;
        Chan.veilReset();
    }

    /** @return 「水帘 2」 or 「漩涡 1」. */
    String name(Doc.DVeil v) {
        return (v.curtain ? "水帘 " : "漩涡 ") + ((v.curtain ? ed.s.doc.curtains : ed.s.doc.veils).indexOf(v) + 1);
    }

    /** @return when {@code v} is on screen, e.g. 「4 → 12 拍」. */
    static String when(Doc.DVeil v) {
        float[] t = v.shown();
        boolean a = !Float.isInfinite(t[0]), z = !Float.isInfinite(t[1]);
        if (a && z) return Im.fmt(t[0]) + " → " + Im.fmt(t[1]) + " 拍";
        return a ? "第 " + Im.fmt(t[0]) + " 拍起" : z ? "到第 " + Im.fmt(t[1]) + " 拍" : "一直都在";
    }

    /** @return 「多边形 · 4 个顶点」 or 「圆形」. */
    static String shape(Doc.DVeil v) {
        return v.polygon ? "多边形 · " + v.pointCount() + " 个顶点" : "圆形";
    }

    // ================================================================== values

    /** @return {@code v} within what channel {@code kind} takes. */
    static float fit(int kind, float v) {
        if (Float.isNaN(v)) return v;
        switch (kind) {
            case Chan.V_ALPHA: case Chan.V_GLITCH: return Math.max(0f, Math.min(1f, v));
            case Chan.V_DIST: return Math.max(0f, Math.min(NoteDistortion.MAX_INTENSITY, v));
            case Chan.V_BLUR: return Math.max(0f, Math.min(Veil.MAX_BLUR, v));
            case Chan.V_RADIUS: return Math.max(Veil.MIN_SIZE, Math.min(Veil.MAX_SIZE, v));
            case Chan.V_X: case Chan.V_Y: case Chan.V_ROT: return v;
            default: return Math.max(-Veil.MAX_SIZE, Math.min(Veil.MAX_SIZE, v));
        }
    }

    /** @return the beat a first keyframe of {@code v} holds to: where it disappears. */
    float hold(Doc.DVeil v) {
        float[] t = v.shown();
        return Float.isInfinite(t[1]) ? ed.endBeat() : t[1];
    }

    /**
     * Sets channel {@code kind} at the playhead: its keyframe there once it has events, before that the value it has
     * all the time (故障 and 扭曲 have none: they get an event).
     */
    void put(Doc.DVeil v, int kind, float x) {
        List<Doc.Ev> l = Chan.list(ed.s.doc, v.uid, kind);
        float base = Chan.base(ed.s.doc, v.uid, kind), b = ed.kf.beat();
        if (LineKeys.setAt(l, base, b, x, hold(v)) || Chan.setVeilBase(v, kind, x)) return;
        LineKeys.set(l, base, b, x, hold(v));
    }

    /** A value typed over a column. */
    void type(int kind, float x) {
        Doc.DVeil v = sel();
        if (v == null || Float.isNaN(x)) return;
        ed.s.mark();
        put(v, kind, x);
        ed.s.changed(false);
    }

    /** @return true when K would take keyframes away: every column has one at the playhead. */
    boolean keyed() {
        Doc.DVeil v = sel();
        if (v == null) return false;
        boolean any = false;
        for (int k : keys(v)) {
            any = true;
            if (!LineKeys.keyed(Chan.list(ed.s.doc, v.uid, k), ed.kf.beat())) return false;
        }
        return any;
    }

    /** @return the columns K acts on: those shown, 故障 and 扭曲 only once they have an event. */
    private java.util.ArrayList<Integer> keys(Doc.DVeil v) {
        java.util.ArrayList<Integer> out = new java.util.ArrayList<>();
        for (int k : Chan.kinds(ed.s.doc, v.uid)) {
            boolean seg = k == Chan.V_GLITCH || k == Chan.V_DIST;
            if (!seg || !Chan.list(ed.s.doc, v.uid, k).isEmpty()) out.add(k);
        }
        return out;
    }

    /** K: a keyframe at the playhead on every column shown, or away with them. */
    void key() {
        Doc.DVeil v = sel();
        if (v == null) {
            im.toast("先选一块水帘或漩涡");
            return;
        }
        if (ed.pb.playing()) {
            ed.pb.pause();
            ed.seekBeat(ed.snap(ed.kf.beat()));
        }
        float b = ed.kf.beat(), end = hold(v);
        boolean off = keyed();
        String who = name(v);
        ed.s.mark();
        for (int k : keys(v)) {
            List<Doc.Ev> l = Chan.list(ed.s.doc, v.uid, k);
            if (off) LineKeys.unkey(l, b);
            else LineKeys.key(l, Chan.base(ed.s.doc, v.uid, k), b, end);
            Chan.list(ed.s.doc, v.uid, k);                          // 故障 / 扭曲: into the segments
        }
        ed.closeEv();
        ed.s.changed(false);
        if (ed.s.gone == null) im.toast(who + (off ? "：删掉了第 " : "：显示着的列在第 ") + Im.fmt(b) + (off ? " 拍的关键帧" : " 拍记了关键帧"));
    }

    /** Puts a new one at ({@code x}, {@code y}), reference units, from the playhead for {@link #NEW_BEATS} beats. */
    void make(boolean curtain, float x, float y) {
        Session s = ed.s;
        Doc.DVeil v = new Doc.DVeil();
        v.curtain = curtain;
        v.polygon = newPolygon;
        v.x = x;
        v.y = y;
        if (newPolygon) v.points = ring(newPoints, Veil.DEFAULT_RADIUS);
        float a = ed.snap(ed.beat), z = a + NEW_BEATS;
        v.opacityEv.add(new Doc.Ev(a, z, 1f, 1f, 1f));              // what makes it appear and disappear
        if (!curtain) {
            v.start = a;
            v.end = z;
        }
        s.mark();
        (curtain ? s.doc.curtains : s.doc.veils).add(v);
        s.changed(false);
        select(v);
    }

    /** @return {@code n} points around the centre, clockwise from the top; four make an upright square. */
    private static float[] ring(int n, float r) {
        float[] p = new float[2 * n];
        for (int k = 0; k < n; k++) {
            double a = 2.0 * Math.PI * (n == 4 ? k - 0.5 : k) / n, q = n == 4 ? r * Math.sqrt(2.0) : r;
            p[2 * k] = Math.round(q * Math.sin(a));
            p[2 * k + 1] = Math.round(q * Math.cos(a));
        }
        return p;
    }

    private void duplicate(Doc.DVeil v) {
        Session s = ed.s;
        s.mark();
        Doc.DVeil c = v.copy(false);
        c.shift(60f, -60f);
        (v.curtain ? s.doc.curtains : s.doc.veils).add(c);
        s.changed(false);
        select(c);
    }

    // ================================================================== a computer or a tablet

    /** The page in the event area's place. */
    void draw(float x, float y, float w, float h) {
        Doc.DVeil v = sel();
        if (v == null) {
            g.box(x, y, w, h, 6f, Gfx.BAR, Gfx.SEL_LINE);
            form(x + 14f, y + 8f, w - 28f);
        } else {
            area.draw(v.uid, x, y, w, h, HEAD);
            fxButtons(y + HEAD + 30f, 20f, 11);
            head(v, x, y, w);
        }
        if (im.button("vp-x", x + w - 32f, y + 3f, 26f, 22f, "×", Im.GHOST, 15)) leave();
    }

    /** × and 取消: the page closes and its tool is put down. */
    void leave() {
        close();
        ed.tool = EditorScreen.T_SELECT;
    }

    /** 参数 on the 故障 and 扭曲 columns: their other settings, once there is a segment. */
    private void fxButtons(float y, float h, int size) {
        int[] ks = area.shownKinds();
        for (int i = 0; i < ks.length; i++) {
            if (ks[i] != Chan.V_GLITCH && ks[i] != Chan.V_DIST || Chan.list(ed.s.doc, ed.s.veilSel, ks[i]).isEmpty()) continue;
            float bw = Math.min(40f * h / 20f, area.columnWidth() * 0.42f);
            if (im.button(new Im.Pair("vp-fx", ks[i]), area.colX(i) + area.columnWidth() - bw, y, bw, h, "参数",
                Im.GHOST, size)) {
                fx = fx == ks[i] ? 0 : ks[i];
                ed.closeEv();
            }
        }
    }

    /** The picked one's 原点 / 顶点 buttons beside the title, and its settings under them. */
    private void head(Doc.DVeil v, float x, float y, float w) {
        if (v.polygon) {
            float tx = x + 10f + g.width("事件 · " + name(v), 13) + 12f, aw = x + w - 38f - tx, ow = 48f;
            int n = v.pointCount();
            float bw = Math.min(40f, (aw - ow) / n - 4f);
            if (chip(-1, tx, y + 4f, ow, 22f, 12)) origin();
            for (int i = 0; i < n; i++) {
                if (chip(i, tx + ow + 4f + i * (bw + 4f), y + 4f, bw, 22f, bw < 26f ? 10 : 12)) pick(i, true);
            }
        }
        float bx = x + 6f, by = y + 30f, cx = bx + 8f, lim = x + w - 14f;
        g.box(bx, by, w - 12f, HEAD - 6f, 6f, Gfx.FIELD, Gfx.LINE);
        float yy = by + 5f;
        if (im.button("vp-del", lim - 48f, yy, 48f, 26f, "删除", Im.DANGER, 12)) {
            ed.deleteVeil();
            return;
        }
        if (im.button("vp-copy", lim - 102f, yy, 48f, 26f, "复制", Im.NORMAL, 12)) duplicate(v);
        if (im.button("vp-key", lim - 186f, yy, 78f, 26f, "关键帧 K", keyed() ? Im.ON : Im.NORMAL, 12)) key();
        if (!v.curtain) cx = times(v, cx, yy, 72f, 26f, 12) + 6f;
        String what = shape(v) + (v.curtain ? " · 显示 " + when(v) : "");
        g.text(g.fit(what, 12, lim - 192f - cx), cx, yy + 13f, 12, Gfx.INK2);
        columns(v, bx + 8f, yy + 32f, lim, 26f, 12);
    }

    /** The buttons for a circle's columns, or a polygon's 角度 and 模糊. */
    private void columns(Doc.DVeil v, float x, float y, float lim, float h, int size) {
        int[] ks = Chan.veilAll(v);
        float gap = 6f, bw = v.polygon ? 5f * size : (lim - x - gap * (ks.length - 1)) / ks.length;
        if (v.polygon) {
            g.text("再显示", x, y + h * 0.5f, size, Gfx.INK2);
            x += g.width("再显示", size) + 10f;
        }
        for (int k : ks) {
            if (v.polygon && k != Chan.V_ROT && k != Chan.V_BLUR) continue;
            boolean on = Chan.lit(v, k) && Chan.points.isEmpty();
            if (im.button(new Im.Pair("vp-col", k), x, y, bw, h, Chan.name(k), on ? Im.ON : Im.GHOST, size)) {
                ed.otherColumns();
                if (Chan.points.isEmpty() || !Chan.lit(v, k)) Chan.light(v, k);
                Chan.points.clear();                                // they are the 原点's columns
            }
            g.rect(x + 6f, y + h - 3f, bw - 12f, 2f, Chan.color(k));
            x += bw + gap;
        }
    }

    /** 生效 and 失效 of a 漩涡, one beside the other. @return the x after them */
    private float times(Doc.DVeil v, float x, float y, float fw, float h, int size) {
        float lw = g.width("生效", size) + 6f;
        g.text("生效", x, y + h * 0.5f, size, Gfx.INK2);
        time(v, true, x + lw, y, fw, h);
        x += lw + fw + 10f;
        g.text("失效", x, y + h * 0.5f, size, Gfx.INK2);
        time(v, false, x + lw, y, fw, h);
        return x + lw + fw;
    }

    /** One of them: empty = without a limit; the two trade places when they cross, as the game has it. */
    private void time(Doc.DVeil v, boolean start, float x, float y, float w, float h) {
        float was = start ? v.start : v.end;
        String t = im.field(start ? "vp-from" : "vp-to", x, y, w, h, Float.isNaN(was) ? "" : Im.fmt(was), "拍", true);
        if (t == null) return;
        ed.s.mark();
        float b = Inspector.parseOrNaN(t);
        if (start) v.start = b;
        else v.end = b;
        if (v.start > v.end) {
            float a = v.start;
            v.start = v.end;
            v.end = a;
        }
        ed.s.changed(false);
    }

    /** One 原点 (−1) or point button in its colour. @return true when clicked */
    private boolean chip(int i, float x, float y, float w, float h, int size) {
        boolean on = i < 0 ? Chan.points.isEmpty() : Chan.points.contains(i), hv = im.hover(x, y, w, h);
        Color c = i < 0 ? Gfx.TIDE : Chan.pointColor(i);
        g.box(x, y, w, h, 5f, on ? Gfx.SEL : hv ? Gfx.BTN_HI : Gfx.BTN, on ? c : Gfx.BTN_LINE);
        g.rect(x + 5f, y + h - 5f, w - 10f, 2f, c, on ? 1f : 0.45f);
        g.text(i < 0 ? "原点" : Integer.toString(i + 1), x + w * 0.5f, y + h * 0.5f - 1f, size, on ? Gfx.INK1 : Gfx.INK3, 1);
        return im.click(new Im.Pair("vp-chip", i), x, y, w, h);
    }

    void origin() {
        if (!Chan.points.isEmpty()) ed.otherColumns();
        Chan.points.clear();
    }

    /** Looks at point {@code i} (two at most, the older goes), {@code toggle}: or no longer. */
    void pick(int i, boolean toggle) {
        if (toggle || !Chan.points.contains(i)) ed.otherColumns();
        Chan.point(i, toggle);
    }

    /** The form for a new one; the click in the preview places it. */
    private void form(float x, float y, float w) {
        boolean curtain = ed.insp.tab == Inspector.CURTAIN;
        String kind = curtain ? "水帘" : "漩涡";
        g.text("新" + kind, x, y + 8f, 14, Gfx.INK1);
        y += 34f;
        g.text("形状", x, y + 15f, 13, Gfx.INK2);
        newPolygon = im.segmented("vp-shape", x + 70f, y, 170f, 30f, SHAPES, newPolygon ? 0 : 1) == 0;
        y += 42f;
        if (newPolygon) {
            g.text("顶点个数", x, y + 15f, 13, Gfx.INK2);
            if (im.button("vp-n-", x + 70f, y, 38f, 30f, "−", Im.NORMAL, 16)) newPoints = Math.max(3, newPoints - 1);
            g.text(Integer.toString(newPoints), x + 135f, y + 15f, 16, Gfx.INK1, 1);
            if (im.button("vp-n+", x + 162f, y, 38f, 30f, "+", Im.NORMAL, 16)) {
                newPoints = Math.min(Veil.MAX_POINTS, newPoints + 1);
            }
            g.text("放下以后不能再增减", x + 212f, y + 15f, 12, Gfx.INK3);
            y += 42f;
        }
        String[] tip = {"在预览里点一下，就以那里为中心放一块，从播放头开始 " + Im.fmt(NEW_BEATS) + " 拍。",
            curtain ? "水帘只模糊画面，不参与判定。" : "漩涡生效的时候，在里面按下的手指抬起前打不到键。", "要改已经有的：在列表或者预览里点它。"};
        for (String t : tip) {
            for (String l : g.lines(t, 12, w)) {
                g.text(l, x, y + 8f, 12, Gfx.INK2);
                y += 20f;
            }
        }
        y += 8f;
        if (im.button("vp-cancel", x, y, 96f, 30f, "取消", Im.NORMAL, 13)) leave();
    }

    // ================================================================== a phone

    /** The page's columns in the panel: {@code y} … under the row of lines. */
    void pane(float x, float y, float w, float h) {
        Doc.DVeil v = sel();
        if (v == null) {
            g.box(x, y, w, h, 6f, Gfx.BAR, Gfx.SEL_LINE);
            im.zoom(x, y, EditorScreen.KEY_ZOOM);
            form(x + 10f, y + 6f, w / EditorScreen.KEY_ZOOM - 20f);
            im.unzoom();
            return;
        }
        float mw = 440f, mx = x + w - mw, mh = 32f + 62f * ((v.pointCount() + GRID) / GRID);
        boolean open = list && v.polygon;
        if (open) im.block(mx, y, mw, mh);
        area.draw(v.uid, x, y, w, h);
        fxButtons(y + 6f, 28f, 14);
        if (!open) return;
        im.unblock();
        g.box(mx, y, mw, mh, 8f, Gfx.BAR2, Gfx.SEL_LINE);
        g.text("原点，或者最多两个顶点", mx + 14f, y + 15f, 15, Gfx.INK3);
        for (int i = -1; i < v.pointCount(); i++) {
            int at = i + 1;
            float bx = mx + 14f + at % GRID * 70f, by = y + 30f + at / GRID * 62f;
            if (!chip(i, bx, by, 64f, 54f, 18)) continue;
            if (i < 0) origin();
            else pick(i, true);
            if (i < 0) list = false;
        }
    }

    /** The row's buttons after 天线 / 地线 / 浪花…: the picked one (its settings) and, on a polygon, 原点 / 顶点. */
    void row(float x, float y, float right, float h) {
        Doc.DVeil v = sel();
        String name = v == null ? ed.insp.tab == Inspector.CURTAIN ? "新水帘" : "新漩涡" : name(v);
        if (im.button("vp-win", x, y, 120f, h, name, Im.ON, 17) && v != null) {
            win = !win;
            list = false;
        }
        if (v == null || !v.polygon) return;
        String what = "原点";
        if (!Chan.points.isEmpty()) {
            java.util.ArrayList<Integer> p = new java.util.ArrayList<>(Chan.points);
            p.sort(Integer::compare);
            what = "顶点 " + (p.get(0) + 1) + (p.size() > 1 ? "、" + (p.get(1) + 1) : "");
        }
        if (im.button("vp-list", right - 160f, y, 160f, h, what + "  ", list ? Im.ON : Im.NORMAL, 17)) list = !list;
        float ax = right - 22f, ay = y + h * 0.5f;
        g.tri(ax - 5f, ay - 3f, ax, ay + 4f, ax + 5f, ay - 3f, Gfx.INK2, 1f);
    }

    /** @return true while the phone shows a window over the preview for this page. */
    boolean windowed() {
        return sel() != null && (win || fx != 0 || ed.evShown());
    }

    /** @return how wide its window is. */
    float windowW() {
        return EditorScreen.POP_H;
    }

    /** The phone's window: 故障 / 扭曲's other settings, a tapped event's numbers, else the settings. */
    void windows() {
        Doc.DVeil v = sel();
        if (v == null) return;
        ed.popFollow();
        float px = ed.popX(), py = EditorScreen.POP_Y, ph = EditorScreen.POP_H;
        if (fx != 0) {
            float kw = ed.popBox(px, ph, Inspector.PHONE_ZOOM);
            if (!ed.insp.veilFx(v, fx, px, py, kw, ph / Inspector.PHONE_ZOOM)) fx = 0;
        } else if (ed.evShown()) {
            float kw = ed.popBox(px, ph, Inspector.PHONE_ZOOM);
            ed.insp.evPlain = true;
            ed.insp.evPanel(px, py, kw, ph / Inspector.PHONE_ZOOM);
            ed.insp.evPlain = false;
        } else {
            float kw = ed.popBox(px, ph, EditorScreen.KEY_ZOOM);
            settings(v, px + 12f, py, kw - 24f);
        }
        im.unzoom();
        ed.popHold(px, ph);
    }

    private void settings(Doc.DVeil v, float x, float y, float w) {
        g.text(name(v), x, y + 15f, 14, Gfx.INK1);
        if (im.button("vp-win-x", x + w - 24f, y + 1f, 30f, 26f, "×", Im.GHOST, 16)) win = false;
        g.text(shape(v), x, y + 40f, 12, Gfx.INK2);
        g.text("显示 " + when(v), x, y + 60f, 12, Gfx.INK2);
        y += 76f;
        if (!v.curtain) {
            float fw = w - 40f;
            g.text("生效", x, y + 15f, 13, Gfx.INK2);
            time(v, true, x + 40f, y, fw, 30f);
            g.text("失效", x, y + 51f, 13, Gfx.INK2);
            time(v, false, x + 40f, y + 36f, fw, 30f);
            y += 74f;
        }
        if (v.polygon) {
            columns(v, x, y, x + w, 30f, 13);
            y += 38f;
        } else {                                                    // three a row
            int[] ks = Chan.veilAll(v);
            float bw = (w - 12f) / 3f;
            for (int i = 0; i < ks.length; i++) {
                float bx = x + i % 3 * (bw + 6f), by = y + i / 3 * 36f;
                if (im.button(new Im.Pair("vp-col", ks[i]), bx, by, bw, 30f, Chan.name(ks[i]),
                    Chan.lit(v, ks[i]) ? Im.ON : Im.NORMAL, 13)) {
                    ed.otherColumns();
                    Chan.light(v, ks[i]);
                }
                g.rect(bx + 6f, by + 26f, bw - 12f, 2f, Chan.color(ks[i]));
            }
            y += 36f * ((ks.length + 2) / 3) + 2f;
        }
        float bw = (w - 12f) / 3f;
        if (im.button("vp-key", x, y, bw, 30f, "关键帧", keyed() ? Im.ON : Im.NORMAL, 13)) key();
        if (im.button("vp-copy", x + bw + 6f, y, bw, 30f, "复制", Im.NORMAL, 13)) duplicate(v);
        if (im.button("vp-del", x + 2f * (bw + 6f), y, bw, 30f, "删除", Im.DANGER, 13)) ed.deleteVeil();
    }
}
