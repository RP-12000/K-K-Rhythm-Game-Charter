package org.kelvinizer.charter;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.MathUtils;
import org.kelvinizer.elements.Line;
import org.kelvinizer.gameplay.Field;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * 关键帧（Kelvin 2026-12-04：「之前能够在三维制谱器上使用的内容，简化版本要装进二维制谱器里面，关键帧之类的那些」）。
 * 选中音符（浪花、潮汐也算），按 K 在播放头记一个关键帧：位置（离判定线多远）、轨道、旋转在这一拍的值被记住；
 * 走到别的拍，拖预览里的手柄或改右边的数，就又是一个关键帧，两个关键帧之间自动过渡。谱面文件的写法不变：
 * 一段过渡就是原来的一段事件，关键帧 = 事件的开头或结尾；只有一个关键帧时写成长度为 0 的事件。
 * 事件之外照游戏的规则回到平常的值（位置是不显示）。
 *
 * <p>Keyframes, the simplified port of the 3D editor's: with notes selected (tides too), K records a keyframe at
 * the playhead for position (distance from the line), 轨道 and rotation; at another beat a drag of the preview
 * handles or a typed value makes the next one, and the value eases between two keyframes. The chart format is
 * unchanged: a span between two keyframes is one ordinary event, a keyframe is an event's start or end, and a lone
 * keyframe is a zero-length event. Outside every event the game's rule holds: the value goes back to its base (a
 * position outside its events is not drawn).
 */
final class Keyframes {
    /** The channels a keyframe holds; K records the first three, 透明 is recorded when its value is typed. */
    static final int POS = 0, OFF = 1, ROT = 2, ALPHA = 3, CHANNELS = 4;
    /** A held note's 尾长 events: a column of its own in the event area, never keyed by K (past {@link #CHANNELS}). */
    static final int HEIGHT = 4;
    /** A key's 公转角度 events, in the 角度 column's place on a phone; never keyed by K either. */
    static final int ORBA = 5;
    /** A key's 残影, 故障 and 扭曲 as events ({@link FxEvents}), a column each on a phone. */
    static final int FX = 6;
    /** A 浪花's 长度 and 波动速度 as events (Kelvin 2026-12-20), a column each; never keyed by K. */
    static final int WIDTH = 9, WAVE = 10;
    static final String[] NAMES = {"位置", "轨道", "旋转", "透明"};
    /** The easing tiles: the exponent of the span after a keyframe, and their names. */
    static final float[] EASES = {-3f, -2f, 1f, 2f, 3f};
    static final String[] EASE_NAMES = {"先快后慢", "稍快后慢", "匀速", "稍慢后快", "先慢后快"};
    private static final float EPS = 0.002f, MIN_GAP = 1f / 64f;
    private static final Comparator<Doc.Ev> BY_START = (a, b) -> Float.compare(a.start, b.start);
    private static final Color INK = Gfx.SYNC;

    // ================================================================== model

    /** @return the event list of channel {@code ch} of note {@code n}. */
    static List<Doc.Ev> list(Doc.DNote n, int ch) {
        switch (ch) {
            case POS: return n.move;
            case OFF: return n.offEv;
            case ROT: return n.rot;
            case HEIGHT: return n.heightEv;
            case ORBA: return n.orbAngEv;
            case FX: case FX + 1: case FX + 2: return FxEvents.list(n, ch - FX);
            case WIDTH: return n.widthEv;
            case WAVE: return n.waveEv;
            default: return n.alpha;
        }
    }

    /** @return true when channel {@code ch} means something on {@code n} (轨道 only on notes that slide). */
    static boolean applies(Doc.DNote n, int ch) {
        return ch != OFF || n.slides();
    }

    /** @return the value channel {@code ch} of {@code n} has without any event. */
    static float base(Doc.DNote n, int ch) {
        switch (ch) {
            case POS: return Doc.SPAWN;
            case OFF: case ROT: return 0f;                      // 轨道: the key's own lane
            case HEIGHT: return n.height;
            case ORBA: return Float.isNaN(n.orbitAngle) ? 0f : n.orbitAngle;
            case FX: case FX + 1: case FX + 2: return 0f;
            case WIDTH: return n.spanned() ? n.spanW : Doc.DNote.DEFAULT_SPAN;
            case WAVE: return n.waveSpeed;
            default: return 1f;
        }
    }

    private static boolean at(float a, float b) {
        return Math.abs(a - b) < EPS;
    }

    /** @return true when {@code list} has a keyframe (an event's start or end) at beat {@code b}. */
    static boolean keyed(List<Doc.Ev> list, float b) {
        for (Doc.Ev e : list) if (at(e.start, b) || at(e.end, b)) return true;
        return false;
    }

    /** @return true when any channel of {@code n} has a keyframe at beat {@code b}. */
    static boolean keyedAt(Doc.DNote n, float b) {
        for (int ch = 0; ch < CHANNELS; ch++) if (keyed(list(n, ch), b)) return true;
        return false;
    }

    /**
     * @return what a keyframe of channel {@code ch} at beat {@code b} holds: the eased value inside an event, else
     *         the nearest keyframe's (the one before, else the one after), else the base
     */
    static float valueAt(Doc.DNote n, int ch, float b) {
        Doc.Ev in = null, prev = null, next = null;
        for (Doc.Ev e : list(n, ch)) {
            if (e.start - EPS <= b && b <= e.end + EPS) {
                if (in == null || e.start >= in.start) in = e;
            } else if (e.end < b) {
                if (prev == null || e.end > prev.end) prev = e;
            } else if (next == null || e.start < next.start) next = e;
        }
        if (in != null) return in.valueAt(MathUtils.clamp(b, in.start, in.end));
        return prev != null ? prev.to : next != null ? next.from : base(n, ch);
    }

    /**
     * Makes beat {@code b} a keyframe of channel {@code ch} without changing the value there: an event around
     * {@code b} is split, a keyframe before (else after) is joined by a new span that holds its value, and the
     * first keyframe of an empty list is a zero-length event. A note without movement events keeps its default
     * approach: its position is only keyed once a value is set ({@link #set}).
     *
     * @return true when {@code b} is a keyframe afterwards
     */
    static boolean key(Doc.DNote n, int ch, float b) {
        List<Doc.Ev> list = list(n, ch);
        if (keyed(list, b)) return true;
        if (ch == POS && list.isEmpty()) return false;
        Doc.Ev in = null, prev = null, next = null;
        for (Doc.Ev e : list) {
            if (e.start < b && b < e.end) {
                if (in == null || e.start >= in.start) in = e;
            } else if (e.end < b) {
                if (prev == null || e.end > prev.end) prev = e;
            } else if (e.start > b && (next == null || e.start < next.start)) next = e;
        }
        if (in != null) {
            float v = in.valueAt(b);
            Doc.Ev tail = new Doc.Ev(b, in.end, v, in.to, in.exp);
            tail.rel = in.rel;
            tail.locked = in.locked;
            in.end = b;
            in.to = v;
            in.flow = Float.NaN;
            list.add(tail);
        } else if (prev != null) {
            if (prev.end == prev.start) prev.end = b;             // a lone keyframe grows into a span
            else list.add(span(prev.end, b, prev.to, prev.to, prev.rel));
        } else if (next != null) {
            if (next.end == next.start) next.start = b;
            else list.add(span(b, next.start, next.from, next.from, next.rel));
        } else {
            float v = base(n, ch);
            list.add(span(b, b, v, v, true));
        }
        list.sort(BY_START);
        return true;
    }

    private static Doc.Ev span(float start, float end, float from, float to, boolean rel) {
        Doc.Ev e = new Doc.Ev(start, end, from, to, 1f);
        e.rel = rel;
        return e;
    }

    /**
     * Sets channel {@code ch} of {@code n} to {@code v} at beat {@code b}, making {@code b} a keyframe first. A
     * note without movement events gets the default fall before its position is set.
     */
    static void set(Doc.DNote n, int ch, float b, float v) {
        if (ch == POS && n.move.isEmpty()) n.approach(2f, Doc.SPAWN, 1f);
        if (!key(n, ch, b)) return;
        for (Doc.Ev e : list(n, ch)) {
            if (at(e.end, b)) e.to = v;
            if (at(e.start, b)) e.from = v;
        }
    }

    /**
     * Removes the keyframe of channel {@code ch} at beat {@code b}: the spans on its two sides merge into one; an
     * end keyframe takes its span with it (the keyframe left alone stays as a lone one, except for the position,
     * whose last span stays so that the note is still drawn).
     *
     * @return true when something was removed
     */
    static boolean unkey(Doc.DNote n, int ch, float b) {
        List<Doc.Ev> list = list(n, ch);
        Doc.Ev a = null, c = null, lone = null;
        for (Doc.Ev e : list) {
            if (e.end == e.start) {
                if (at(e.start, b)) lone = e;
            } else if (at(e.end, b)) a = e;
            else if (at(e.start, b)) c = e;
        }
        if (lone != null) list.remove(lone);
        if (a != null && c != null) {
            a.end = c.end;
            a.to = c.to;
            a.flow = Float.NaN;
            list.remove(c);
            return true;
        }
        Doc.Ev x = a != null ? a : c;
        if (x == null) return lone != null;
        if (ch == POS && list.size() == 1) return lone != null;
        list.remove(x);
        float other = x == a ? x.start : x.end;
        if (ch != POS && !keyed(list, other)) {
            float v = x == a ? x.from : x.to;
            list.add(span(other, other, v, v, x.rel));
            list.sort(BY_START);
        }
        return true;
    }

    /** @return the keyframe beats of {@code n} over every channel, ascending. */
    static float[] beats(Doc.DNote n) {
        TreeSet<Integer> set = new TreeSet<>();
        for (int ch = 0; ch < CHANNELS; ch++) {
            for (Doc.Ev e : list(n, ch)) {
                set.add(Math.round(e.start * 1000f));
                set.add(Math.round(e.end * 1000f));
            }
        }
        float[] out = new float[set.size()];
        int i = 0;
        for (int k : set) out[i++] = k / 1000f;
        return out;
    }

    /**
     * @return {lo, hi}: the beats the keyframe at {@code b} of {@code n} can move between without passing its
     *         neighbours in any channel (infinite on a side without one)
     */
    static float[] range(Doc.DNote n, float b) {
        float lo = Float.NEGATIVE_INFINITY, hi = Float.POSITIVE_INFINITY;
        for (int ch = 0; ch < CHANNELS; ch++) {
            for (Doc.Ev e : list(n, ch)) {
                if (e.end == e.start) continue;
                if (at(e.end, b)) lo = Math.max(lo, e.start + MIN_GAP);
                if (at(e.start, b)) hi = Math.min(hi, e.end - MIN_GAP);
            }
        }
        return new float[]{lo, hi};
    }

    /** Moves the keyframe of {@code n} at beat {@code from} to beat {@code to} in every channel. */
    static void retime(Doc.DNote n, float from, float to) {
        for (int ch = 0; ch < CHANNELS; ch++) {
            List<Doc.Ev> list = list(n, ch);
            boolean hit = false;
            for (Doc.Ev e : list) {
                boolean s = at(e.start, from), en = at(e.end, from);
                if (s) e.start = to;
                if (en) e.end = to;
                if (s || en) {
                    e.flow = Float.NaN;
                    hit = true;
                }
            }
            if (hit) list.sort(BY_START);
        }
    }

    /** @return the exponent of the span of {@code n} that starts at keyframe {@code b}, NaN when none does. */
    static float easeAt(Doc.DNote n, float b) {
        for (int ch = 0; ch < CHANNELS; ch++) {
            for (Doc.Ev e : list(n, ch)) if (e.end > e.start && at(e.start, b)) return e.exp;
        }
        return Float.NaN;
    }

    /** Sets the exponent of every span of {@code n} that starts at keyframe {@code b}. */
    static void setEase(Doc.DNote n, float b, float exp) {
        for (int ch = 0; ch < CHANNELS; ch++) {
            for (Doc.Ev e : list(n, ch)) if (e.end > e.start && at(e.start, b)) e.exp = exp;
        }
    }

    /**
     * @return true when K may record 轨道 on {@code n}: a 浪花 across the window gets a length by its events, so only
     *         one that has some already
     */
    private static boolean slides(Doc.DNote n) {
        return n.slides() && (!n.offEv.isEmpty() || !n.canSpan() || n.spanned());
    }

    /** Records the pose of {@code n} at beat {@code b}: position, 轨道 and rotation. */
    static void keyPose(Doc.DNote n, float b) {
        key(n, POS, b);
        if (slides(n)) key(n, OFF, b);
        key(n, ROT, b);
    }

    /** @return the circled number of keyframe {@code i} (from 0), plain digits past ⑳. */
    static String pill(int i) {
        return i < 20 ? String.valueOf((char) ('①' + i)) : Integer.toString(i + 1);
    }

    // ================================================================== editor

    private final EditorScreen ed;
    /** The 关键帧 card is open: its row is on the timeline, the ghosts and handles are in the preview. */
    boolean on;
    private static final int G_NONE = 0, G_MOVE = 1, G_TURN = 2, G_ROW = 3;
    private static final float HIT = 13f, ARM = 56f;
    private int grab;
    private boolean marked, moved;
    /** The grab: its beat, the pointer at the press (world), the turn's centre and angle so far. */
    private float gBeat, gRx, gRy, gCx, gCy, gAngle, gTurn;
    private final ArrayList<Doc.DNote> gNotes = new ArrayList<>();
    /** {position, 轨道 (units from the centre line), rotation} of each grabbed note at the press. */
    private final ArrayList<float[]> gStart = new ArrayList<>();
    private final float[] bx = new float[5];
    /** This frame's handles in UI px: the move handle, the turn handle; false when the note is not drawn. */
    private float hMx, hMy, hTx, hTy;
    private boolean handles;

    Keyframes(EditorScreen ed) {
        this.ed = ed;
    }

    /** @return the playhead beat keyframes are recorded at. */
    float beat() {
        return Math.round(ed.beat * 1000f) / 1000f;
    }

    /** @return true while the keyframe marks are shown: the card is open and notes are selected. */
    boolean active() {
        return on && !ed.s.sel.isEmpty();
    }

    /** @return true when a selected note has a keyframe at the playhead. */
    boolean atKey() {
        float b = beat();
        for (Doc.DNote n : ed.s.selected()) if (keyedAt(n, b)) return true;
        return false;
    }

    /** K: records a keyframe of every selected note at the playhead, or removes the ones there. */
    void toggle() {
        ArrayList<Doc.DNote> sel = ed.s.selected();
        if (sel.isEmpty()) {
            ed.im.toast("先选中要记关键帧的音符");
            return;
        }
        float b = beat();
        if (ed.pb.playing()) {
            ed.pb.pause();
            b = ed.snap(b);
            ed.seekBeat(b);
        }
        on = true;
        ed.insp.show(Inspector.NOTE);
        boolean there = false;
        for (Doc.DNote n : sel) there |= keyedAt(n, b);
        ed.s.mark();
        if (there) {
            boolean gone = false;
            for (Doc.DNote n : sel) for (int ch = 0; ch < CHANNELS; ch++) gone |= unkey(n, ch, b);
            ed.im.toast(gone ? "已删除第 " + Im.fmt(b) + " 拍的关键帧" : "最后一段移动删不掉：删了这个键就不出现了");
        } else {
            for (Doc.DNote n : sel) keyPose(n, b);
            ed.im.toast("已在第 " + Im.fmt(b) + " 拍记关键帧");
        }
        ed.s.changed(false);
    }

    // ---- timeline row

    /** Draws the selected notes' spans and keyframes in the timeline row at {@code y0}, {@code h} high. */
    void row(float y0, float h) {
        Gfx g = ed.g;
        float b = beat(), cy = y0 + h * 0.5f;
        ArrayList<Doc.DNote> sel = ed.s.selected();
        for (Doc.DNote n : sel) {
            for (int ch = 0; ch < CHANNELS; ch++) {
                for (Doc.Ev e : list(n, ch)) {
                    float x0 = ed.bx(e.start), x1 = ed.bx(e.end);
                    if (e.end > e.start && x1 > EditorScreen.TX && x0 < EditorScreen.TR) {
                        g.rrect(x0, cy - 3f, x1 - x0, 6f, 2f, Gfx.FX, 0.55f);
                    }
                }
            }
        }
        for (Doc.DNote n : sel) {
            for (float k : beats(n)) {
                float x = ed.bx(k);
                if (x < EditorScreen.TX - 8f || x > EditorScreen.TR + 8f) continue;
                diamond(x, cy, 6f, at(k, b) ? Color.WHITE : INK);
                if (at(k, b)) diamond(x, cy, 3.5f, INK);
            }
        }
    }

    private void diamond(float x, float y, float r, Color c) {
        ed.g.tri(x - r, y, x, y - r, x + r, y, c, 1f);
        ed.g.tri(x - r, y, x, y + r, x + r, y, c, 1f);
    }

    /**
     * A press in the timeline row at x {@code mx}: on a keyframe it starts a drag (a click jumps there), on a span
     * it jumps to the span's first keyframe.
     *
     * @return true when the press was taken
     */
    boolean pressRow(float mx) {
        float best = 8f, span = Float.NaN;
        grab = G_NONE;
        for (Doc.DNote n : ed.s.selected()) {
            for (float k : beats(n)) {
                float d = Math.abs(ed.bx(k) - mx);
                if (d < best) {
                    best = d;
                    gBeat = k;
                    grab = G_ROW;
                }
            }
            for (int ch = 0; ch < CHANNELS; ch++) {
                for (Doc.Ev e : list(n, ch)) if (ed.bx(e.start) <= mx && mx <= ed.bx(e.end)) span = e.start;
            }
        }
        marked = false;
        moved = false;
        if (grab == G_ROW) return true;
        if (Float.isNaN(span)) return false;
        ed.seekBeat(span);
        return true;
    }

    /** The drag of a keyframe along the timeline: it moves in every selected note, never past a neighbour. */
    void dragRow(float mx) {
        if (grab != G_ROW) return;
        if (!moved && Math.abs(mx - ed.im.pressX) < 4f) return;
        moved = true;
        float nb = (float) ed.beatAtX(MathUtils.clamp(mx, EditorScreen.TX, EditorScreen.TR));
        nb = ed.im.shift ? Math.round(nb * 1000f) / 1000f : ed.snap(nb);
        float lo = Float.NEGATIVE_INFINITY, hi = Float.POSITIVE_INFINITY;
        ArrayList<Doc.DNote> sel = ed.s.selected();
        for (Doc.DNote n : sel) {
            if (!keyedAt(n, gBeat)) continue;
            float[] r = range(n, gBeat);
            lo = Math.max(lo, r[0]);
            hi = Math.min(hi, r[1]);
        }
        if (lo > hi) return;
        nb = MathUtils.clamp(nb, lo, hi);
        if (Math.abs(nb - gBeat) < 1e-4f) return;
        mark();
        for (Doc.DNote n : sel) if (keyedAt(n, gBeat)) retime(n, gBeat, nb);
        gBeat = nb;
        ed.s.changed(true);
    }

    private void mark() {
        if (!marked) {
            ed.s.mark();
            marked = true;
        }
    }

    /** Ends a drag of the row or of a preview handle. */
    void release() {
        if (grab == G_ROW && !moved) ed.seekBeat(gBeat);
        else if (marked) ed.s.changed(false);
        grab = G_NONE;
    }

    // ---- preview

    /** @return the beat just inside what the preview draws of {@code n} at keyframe beat {@code k}, NaN if past it. */
    private static float seen(Doc.DNote n, float k) {
        float limit = n.sustained() ? n.end() : n.judgement;
        return k > limit + EPS ? Float.NaN : Math.min(k, limit - EPS);
    }

    /**
     * Draws the first selected note's keyframes over the preview: its outline at each one with the number, a
     * dashed path between them, and at the playhead the move handle and the turn handle.
     */
    void overlay() {
        handles = false;
        if (!active() || !ed.overlays) return;
        Gfx g = ed.g;
        Doc.DNote n = ed.s.selected().get(0);
        float b = beat();
        float[] ks = beats(n);
        float px = 0f, py = 0f;
        boolean had = false;
        for (int i = 0; i < ks.length && i < 40; i++) {
            float q = seen(n, ks[i]);
            if (Float.isNaN(q) || !ed.kfBox(n, q, bx)) {
                had = false;
                continue;
            }
            if (had) g.dashed(px, py, bx[0], bx[1], 1.5f, 6f, INK, 0.7f);
            if (!at(ks[i], b)) frame(bx, 0.6f);
            float nx = Math.max(bx[0] - bx[2], EditorScreen.PX + 14f), ny = bx[1] - bx[3] - 12f;
            g.disc(nx, ny, 9f, INK);
            g.text(pill(i), nx, ny, 12, Gfx.PRI_INK, 1);
            px = bx[0];
            py = bx[1];
            had = true;
        }
        float q = seen(n, b);
        if (Float.isNaN(q) || !ed.kfBox(n, q, bx)) return;
        handles = true;
        hMx = bx[0];
        hMy = bx[1];
        hTx = hMx - MathUtils.sinDeg(bx[4]) * ARM;
        hTy = hMy - MathUtils.cosDeg(bx[4]) * ARM;
        g.line(hMx, hMy, hTx, hTy, 1.5f, Color.WHITE, 0.8f);
        g.disc(hTx, hTy, 8f, Gfx.BAR);
        g.circle(hTx, hTy, 8f, 2f, INK);
        diamond(hMx, hMy, 11f, Color.WHITE);
        diamond(hMx, hMy, 8f, INK);
        if (grab != G_MOVE && grab != G_TURN) return;
        String tip = grab == G_TURN ? "旋转 " + num(valueAt(n, ROT, gBeat)) + "°"
            : "位置 " + num(valueAt(n, POS, gBeat))
                + (slides(n) ? " · 轨道 " + Im.fmt(Chan.laneAt(ed.s.doc, n, valueAt(n, OFF, gBeat))) : "");
        tip += " · 记在第 " + Im.fmt(gBeat) + " 拍";
        float tw = g.width(tip, 12) + 18f;
        float tx = MathUtils.clamp(hMx - tw * 0.5f, EditorScreen.PX + 4f, EditorScreen.PX + EditorScreen.PW - tw - 4f);
        g.box(tx, hMy + 22f, tw, 24f, 4f, Gfx.BAR, INK);
        g.text(tip, tx + 9f, hMy + 34f, 12, Gfx.INK1);
    }

    private static String num(float v) {
        return String.format(Locale.ROOT, "%.0f", v);
    }

    /** Outlines box {@code q} ({centre x, y, half width, half height in UI px, degrees}) in the keyframe colour. */
    private void frame(float[] q, float a) {
        float cs = MathUtils.cosDeg(q[4]), sn = MathUtils.sinDeg(q[4]);
        for (int k = 0; k < 4; k++) {
            int j = (k + 1) & 3;
            float x0 = k == 0 || k == 3 ? -q[2] : q[2], y0 = k < 2 ? -q[3] : q[3];
            float x1 = j == 0 || j == 3 ? -q[2] : q[2], y1 = j < 2 ? -q[3] : q[3];
            ed.g.line(q[0] + cs * x0 - sn * y0, q[1] - sn * x0 - cs * y0, q[0] + cs * x1 - sn * y1,
                q[1] - sn * x1 - cs * y1, 1.5f, INK, a);
        }
    }

    /**
     * A press in the preview at world point ({@code rx}, {@code ry}): on a handle it starts the drag that sets
     * the selected notes' position and 轨道 (the move handle) or rotation (the turn handle) at the playhead.
     *
     * @return true when a handle was grabbed
     */
    boolean press(float rx, float ry) {
        if (!handles) return false;
        float x = EditorScreen.ux(rx), y = EditorScreen.uy(ry);
        if (Math.hypot(x - hTx, y - hTy) <= HIT) grab = G_TURN;
        else if (Math.hypot(x - hMx, y - hMy) <= HIT) grab = G_MOVE;
        else return false;
        gBeat = beat();
        gRx = rx;
        gRy = ry;
        gCx = EditorScreen.rxOf(hMx);
        gCy = EditorScreen.ryOf(hMy);
        gAngle = MathUtils.atan2(ry - gCy, rx - gCx) * MathUtils.radiansToDegrees;
        gTurn = 0f;
        marked = false;
        moved = false;
        gNotes.clear();
        gStart.clear();
        for (Doc.DNote n : ed.s.selected()) {
            gNotes.add(n);
            gStart.add(new float[]{valueAt(n, POS, gBeat), valueAt(n, OFF, gBeat) + ed.s.doc.home(n),
                valueAt(n, ROT, gBeat)});
        }
        return true;
    }

    /** The handle drag: whole tens of position and 轨道, whole 5° of rotation; Shift lifts the snapping. */
    void drag(float rx, float ry) {
        if (grab != G_MOVE && grab != G_TURN) return;
        boolean free = ed.im.shift;
        if (grab == G_MOVE) {
            float dx = rx - gRx, dy = ry - gRy;
            if (!moved && Math.hypot(dx, dy) * EditorScreen.K < 3f) return;
            moved = true;
            mark();
            for (int i = 0; i < gNotes.size(); i++) {
                Doc.DNote n = gNotes.get(i);
                float[] v = gStart.get(i);
                set(n, POS, gBeat, grid(v[0] + (n.line == Line.UPPER ? -dy : dy), 10f, free));
                if (!slides(n)) continue;                       // its lane may have moved since the press
                set(n, OFF, gBeat, grid(v[1] + dx / Field.kx(), 10f, free) - ed.s.doc.home(n));
            }
        } else {
            float a = MathUtils.atan2(ry - gCy, rx - gCx) * MathUtils.radiansToDegrees, d = a - gAngle;
            if (d > 180f) d -= 360f;
            if (d < -180f) d += 360f;
            if (d == 0f) return;
            gAngle = a;
            gTurn += d;
            moved = true;
            mark();
            for (int i = 0; i < gNotes.size(); i++) {
                set(gNotes.get(i), ROT, gBeat, grid(gStart.get(i)[2] + gTurn, 5f, free));
            }
        }
        ed.s.changed(true);
    }

    private static float grid(float v, float step, boolean free) {
        return free ? Math.round(v * 100f) / 100f : Math.round(v / step) * step;
    }
}
