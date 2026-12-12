package org.kelvinizer.charter;

import java.util.Comparator;
import java.util.List;

/**
 * 判定线和场地的关键帧（Kelvin 2026-12-10 转来的反馈：「上下线平移也可以加个关键帧」）：上线、下线的高度和倾斜，镜头平移，
 * 全局缩放，判定线透明度。和音符的关键帧一样，关键帧 = 事件的开头或结尾，两个关键帧之间自动过渡；不同的是
 * 第一个关键帧会一直停到歌曲结尾（写成一段开始值等于结束值的事件，游戏的规则是事件之外回到基础值）。
 * 「改播放头这一拍的值」：这条通道还没有关键帧时改的是整首的基础值，有关键帧之后就在播放头记一个关键帧。
 *
 * <p>Keyframes of the field's channels (the lines' height and tilt, the camera, the global scale, the lines'
 * opacity). As with notes, a keyframe is an event's start or end and the value eases between two; unlike notes, the
 * first keyframe holds its value to the song's end (a constant event: outside every event the game uses the base).
 * Changing the value at the playhead changes the base while the channel has no keyframe, else keys the playhead.
 */
final class LineKeys {
    private static final float EPS = 0.002f, MIN_GAP = 1f / 64f;
    private static final Comparator<Doc.Ev> BY_START = (a, b) -> Float.compare(a.start, b.start);

    private LineKeys() {
    }

    private static boolean at(float a, float b) {
        return Math.abs(a - b) < EPS;
    }

    /** @return true when {@code list} has a keyframe (an event's start or end) at beat {@code b}. */
    static boolean keyed(List<Doc.Ev> list, float b) {
        for (Doc.Ev e : list) if (at(e.start, b) || at(e.end, b)) return true;
        return false;
    }

    /** @return the value shown at beat {@code b}: the covering event's, else the base (the game's rule). */
    static float valueAt(List<Doc.Ev> list, float base, float b) {
        return Doc.lineAt(list, base, b);
    }

    /**
     * Makes beat {@code b} a keyframe: an event around it is split where it is; a gap or an end is joined by a span
     * that holds the neighbouring keyframe's value; the first keyframe of an empty list holds to {@code end}.
     */
    static void key(List<Doc.Ev> list, float base, float b, float end) {
        if (keyed(list, b)) return;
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
            in.end = b;
            in.to = v;
            list.add(tail);
        } else if (prev != null) {
            if (prev.end == prev.start) prev.end = b;
            else list.add(new Doc.Ev(prev.end, b, prev.to, prev.to, 1f));
        } else if (next != null) {
            if (next.end == next.start) next.start = b;
            else list.add(new Doc.Ev(b, next.start, base, next.from, 1f));
        } else {
            list.add(new Doc.Ev(b, Math.max(end, b + 1f), base, base, 1f));
        }
        list.sort(BY_START);
    }

    /** Sets the value at keyframe {@code b} (made a keyframe first); the last keyframe keeps holding to the end. */
    static void set(List<Doc.Ev> list, float base, float b, float v, float end) {
        key(list, base, b, end);
        Doc.Ev last = null;
        for (Doc.Ev e : list) if (last == null || e.end > last.end) last = e;
        for (Doc.Ev e : list) {
            if (at(e.end, b)) e.to = v;
            if (at(e.start, b)) {
                if (e == last && e.from == e.to) e.to = v;          // the span that holds the last keyframe
                e.from = v;
            }
        }
    }

    /**
     * Removes the keyframe at {@code b}: the spans on its two sides merge; at an end its span goes (no lone keyframe
     * is left behind, it would show only for an instant).
     *
     * @return true when something was removed
     */
    static boolean unkey(List<Doc.Ev> list, float b) {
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
            list.remove(c);
            return true;
        }
        Doc.Ev x = a != null ? a : c;
        if (x != null) list.remove(x);
        return x != null || lone != null;
    }

    /** @return {lo, hi}: how far keyframe {@code b} may move without passing its neighbours. */
    static float[] range(List<Doc.Ev> list, float b) {
        float lo = Float.NEGATIVE_INFINITY, hi = Float.POSITIVE_INFINITY;
        for (Doc.Ev e : list) {
            if (e.end == e.start) continue;
            if (at(e.end, b)) lo = Math.max(lo, e.start + MIN_GAP);
            if (at(e.start, b)) hi = Math.min(hi, e.end - MIN_GAP);
        }
        return new float[]{lo, hi};
    }

    /**
     * Changes the value shown at beat {@code b}: the keyframe there while the channel has keyframes.
     *
     * @return false when the channel has none: the caller changes the base instead
     */
    static boolean setAt(List<Doc.Ev> list, float base, float b, float v, float end) {
        if (list.isEmpty()) return false;
        set(list, base, b, v, end);
        return true;
    }
}
