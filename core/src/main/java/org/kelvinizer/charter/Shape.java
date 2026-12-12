package org.kelvinizer.charter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 判定线的形状关键帧（Kelvin 2026-12-11：「我们的判定线有折点，折点是有事件的。默认的“折点”位于母判定线两端」，事件区选
 * 「形状关键帧」）：一条线的形状 = 整条的高度（原来的高度事件，浪花跟着它走）+ 一串折点（游戏 §8.47，两端也是折点）。
 * 关键帧记的是这一拍整条线的形状：记、删、挪一帧，高度和每个折点一起记、删、挪；两帧之间按后一帧的缓动过渡。还没有
 * 关键帧时改的是整首的形状。倾斜不再单独编辑（旧谱里有的照旧保留）。
 *
 * <p>Shape keyframes of a judgement line: its shape is the whole line's height (the old height events, which the
 * 浪花 follow) plus its nodes (game §8.47, the body's two ends being nodes too). A keyframe keys the whole shape at a
 * beat: keying, removing or moving one does it to the height and every node, which ease to it by its ease. Without
 * keyframes a change is the whole song's shape. Tilt is no longer edited here (an old chart's stays as it is).
 */
final class Shape {
    /** v6 number of the body's two ends (reference x −1920 and 3840). */
    static final float END = 12f;
    private static final float EPS = 0.002f, BEFORE = -1e9f;

    private Shape() {
    }

    /** One channel of a shape and its value outside its events. */
    private static final class Ch {
        final List<Doc.Ev> list;
        final float base;

        Ch(List<Doc.Ev> list, float base) {
            this.list = list;
            this.base = base;
        }
    }

    /** @return the nodes of line {@code code} ({@link Chan#LINE_UP} or {@link Chan#LINE_LOW}), sorted by number. */
    static ArrayList<Doc.LNode> nodes(Doc d, int code) {
        return code == Chan.LINE_UP ? d.upperNodes : d.lowerNodes;
    }

    /** @return the whole line's height events. */
    static List<Doc.Ev> height(Doc d, int code) {
        return code == Chan.LINE_UP ? d.upperEv : d.lowerEv;
    }

    /** @return the whole line's height outside its events (reference units). */
    static float heightBase(Doc d, int code) {
        return code == Chan.LINE_UP ? d.upper : d.lower;
    }

    /** @return the whole line's height at beat {@code b}. */
    static float heightAt(Doc d, int code, float b) {
        return Doc.lineAt(height(d, code), heightBase(d, code), b);
    }

    /** @return the shape's channels: the height, then each node's (both parts of a break). */
    private static ArrayList<Ch> chans(Doc d, int code) {
        ArrayList<Ch> out = new ArrayList<>();
        out.add(new Ch(height(d, code), heightBase(d, code)));
        for (Doc.LNode n : nodes(d, code)) {
            out.add(new Ch(n.yEv, n.y));
            if (n.cut()) out.add(new Ch(n.y2Ev, n.y2));
        }
        return out;
    }

    /** @return true when the line has keyframes. */
    static boolean any(Doc d, int code) {
        for (Ch c : chans(d, code)) if (!c.list.isEmpty()) return true;
        return false;
    }

    /**
     * @return the line's keyframes, ascending: every start and end of its channels' events, except the end of a span
     *         that only holds the last keyframe to the song's end {@code end}
     */
    static float[] beats(Doc d, int code, float end) {
        ArrayList<Float> all = new ArrayList<>();
        for (Ch c : chans(d, code)) {
            for (Doc.Ev e : c.list) {
                all.add(e.start);
                if (!(e.from == e.to && e.end >= end - EPS)) all.add(e.end);
            }
        }
        all.sort(null);
        float[] out = new float[all.size()];
        int n = 0;
        for (float b : all) if (n == 0 || b - out[n - 1] >= EPS) out[n++] = b;
        return Arrays.copyOf(out, n);
    }

    /** @return the index of keyframe {@code b} in {@link #beats}, −1 when it is not one. */
    static int index(float[] beats, float b) {
        for (int i = 0; i < beats.length; i++) if (Math.abs(beats[i] - b) < EPS) return i;
        return -1;
    }

    /** @return true when the line has a keyframe at beat {@code b}. */
    static boolean keyed(Doc d, int code, float b) {
        for (Ch c : chans(d, code)) if (LineKeys.keyed(c.list, b)) return true;
        return false;
    }

    /** Keys the whole shape at beat {@code b} (as it is there); the first keyframe holds to {@code end}. */
    static void key(Doc d, int code, float b, float end) {
        for (Ch c : chans(d, code)) LineKeys.key(c.list, c.base, b, end);
    }

    /** Removes keyframe {@code b} from the height and every node. */
    static void unkey(Doc d, int code, float b) {
        for (Ch c : chans(d, code)) LineKeys.unkey(c.list, b);
    }

    /** Moves keyframe {@code from} to {@code to}, not past its neighbours nor before beat 0. @return where it went */
    static float move(Doc d, int code, float from, float to) {
        float lo = 0f, hi = Float.POSITIVE_INFINITY;
        ArrayList<Ch> cs = chans(d, code);
        for (Ch c : cs) {
            float[] r = LineKeys.range(c.list, from);
            lo = Math.max(lo, r[0]);
            hi = Math.min(hi, r[1]);
        }
        to = Math.max(lo, Math.min(hi, to));
        if (Math.abs(to - from) < 1e-6f) return from;
        for (Ch c : cs) {
            for (Doc.Ev e : c.list) {
                boolean s = Math.abs(e.start - from) < EPS, t = Math.abs(e.end - from) < EPS;
                if (s) e.start = to;
                if (t) e.end = to;
            }
        }
        return to;
    }

    /** @return the ease (exponent) into keyframe {@code b}, NaN when nothing eases into it. */
    static float ease(Doc d, int code, float b) {
        for (Ch c : chans(d, code)) {
            for (Doc.Ev e : c.list) if (e.end > e.start && Math.abs(e.end - b) < EPS) return e.exp;
        }
        return Float.NaN;
    }

    /** Sets the ease into keyframe {@code b} for the height and every node. */
    static void setEase(Doc d, int code, float b, float exp) {
        for (Ch c : chans(d, code)) {
            for (Doc.Ev e : c.list) if (e.end > e.start && Math.abs(e.end - b) < EPS) e.exp = exp;
        }
    }

    /** @return node {@code n}'s lift at beat {@code b}; {@code right}: of the part right of a break. */
    static float value(Doc.LNode n, boolean right, float b) {
        return right && n.cut() ? Doc.lineAt(n.y2Ev, n.y2, b) : Doc.lineAt(n.yEv, n.y, b);
    }

    /**
     * @return how far nodes {@code ns} lift the line at v6 number {@code i} at beat {@code b} (the game's rule:
     *         straight between nodes, the body's ends at 0 unless a node is there, level past them)
     */
    static float offsetAt(List<Doc.LNode> ns, float i, float b) {
        float x0 = -END, y0 = 0f;
        for (Doc.LNode n : ns) {
            if (i <= n.i) {
                float y1 = value(n, false, b);
                return n.i <= x0 ? y1 : y0 + (y1 - y0) * (Math.max(i, x0) - x0) / (n.i - x0);
            }
            x0 = n.i;
            y0 = value(n, true, b);
        }
        if (i >= END || x0 >= END) return x0 >= END ? y0 : 0f;
        return y0 - y0 * (i - x0) / (END - x0);
    }

    /**
     * Adds a node at v6 number {@code i} that leaves the shape as it is: at every keyframe and outside them it sits on
     * the line. @return the node (the one already there, if any)
     */
    static Doc.LNode add(Doc d, int code, float i, float end) {
        ArrayList<Doc.LNode> ns = nodes(d, code);
        for (Doc.LNode n : ns) if (Math.abs(n.i - i) < 1e-3f) return n;
        float[] bs = beats(d, code, end);
        Doc.LNode n = new Doc.LNode(i);
        n.y = offsetAt(ns, i, BEFORE);
        for (float b : bs) LineKeys.set(n.yEv, n.y, b, offsetAt(ns, i, b), end);
        for (float b : bs) {
            float ex = ease(d, code, b);
            if (Float.isNaN(ex)) continue;
            for (Doc.Ev e : n.yEv) if (e.end > e.start && Math.abs(e.end - b) < EPS) e.exp = ex;
        }
        int at = 0;
        while (at < ns.size() && ns.get(at).i < i) at++;
        ns.add(at, n);
        return n;
    }

    /** Makes the body's two ends real nodes (they then keep the shape at every keyframe). */
    static void ends(Doc d, int code, float end) {
        ArrayList<Doc.LNode> ns = nodes(d, code);
        if (ns.isEmpty() || ns.get(0).i > -END) add(d, code, -END, end);
        if (ns.get(ns.size() - 1).i < END) add(d, code, END, end);
    }

    /** @return true for one of the body's two ends, which stay. */
    static boolean isEnd(Doc.LNode n) {
        return Math.abs(n.i) >= END - 1e-3f;
    }

    /** 断开 on or off: on, the right part starts as a copy of the left (events too); off, it goes. */
    static void cut(Doc.LNode n, boolean on) {
        if (on == n.cut()) return;
        n.y2Ev.clear();
        if (on) {
            n.y2 = n.y;
            for (Doc.Ev e : n.yEv) n.y2Ev.add(e.copy());
        } else {
            n.y2 = Float.NaN;
        }
    }

    /** Sets the whole line's height at beat {@code b}: its keyframe there when it has keyframes, else the song's. */
    static void setHeight(Doc d, int code, float b, float v, float end) {
        if (any(d, code)) {
            key(d, code, b, end);
            LineKeys.set(height(d, code), heightBase(d, code), b, v, end);
        } else if (code == Chan.LINE_UP) {
            d.upper = v;
        } else {
            d.lower = v;
        }
    }

    /** Sets node {@code n}'s lift at beat {@code b} as {@link #setHeight} does; {@code right}: a break's right part. */
    static void setNode(Doc d, int code, Doc.LNode n, boolean right, float b, float v, float end) {
        boolean r = right && n.cut();
        if (any(d, code)) {
            key(d, code, b, end);
            if (r) LineKeys.set(n.y2Ev, n.y2, b, v, end);
            else LineKeys.set(n.yEv, n.y, b, v, end);
        } else if (r) {
            n.y2 = v;
        } else {
            n.y = v;
        }
    }

    /** @return a node's name: 左端, 右端, 中线, or 左 2 = two lanes left of the centre line. */
    static String name(float i) {
        if (i <= -END + 1e-3f) return "左端";
        if (i >= END - 1e-3f) return "右端";
        if (Math.abs(i) < 1e-3f) return "中线";
        return (i < 0f ? "左 " : "右 ") + Im.fmt(Math.abs(i));
    }
}
