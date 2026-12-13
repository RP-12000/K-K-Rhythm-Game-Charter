package org.kelvinizer.charter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 判定线抖动（快捷事件，Kelvin 2026-12-13：「把几种幅度的抖动作为一个快捷键和快捷事件放进制谱器」）：在一拍把天线往上、
 * 地线往下顶出去一下再弹回来，档位照 Devouring Loop Deep 里用的：轻 10、中 20、重 30（0.08 拍出去、0.34 拍回来），
 * 重音 45 带回弹（0.8 拍）。写成这条线的高度事件，和原来的事件拼在一起：抖动那一小段之外原样不动；线本来在动，就在它
 * 当时的位置上抖；下一下比上一下回来得早，就从上一下那时的位置接着抖。
 *
 * <p>Judgement-line jolts as a quick event: at a beat the upper line is pushed up (the lower one down) and springs
 * back, in the levels used in Devouring Loop Deep. They are written as the line's height events and spliced into
 * what is there: outside a jolt's short span the events stay as they were, a line that is moving jolts about where it
 * is, and a jolt that comes before the previous one is back starts from where that one is then.
 */
final class LineShake {
    /** Level names, as the buttons show them. */
    static final String[] NAMES = {"轻", "中", "重", "重音"};
    /** Each level's push, in reference units (the screen is 1200 high). */
    private static final float[] AMP = {10f, 20f, 30f, 45f};
    /** A jolt's shape: beats after the hit and the push there, in amplitudes. */
    private static final float[][] JOLT = {{0f, 0f}, {0.08f, 1f}, {0.42f, 0f}};
    /** 重音: out, back past the line, a little out again, home. */
    private static final float[][] WOBBLE = {{0f, 0f}, {0.08f, 1f}, {0.3f, -1f / 3f}, {0.55f, 1f / 8f}, {0.8f, 0f}};
    /** Every piece eases out: fast at first, slow at the end. */
    private static final float EASE = 0.5f;
    /** Beats closer than this are one jolt. */
    private static final float SAME = 0.03f;
    private static final Comparator<Doc.Ev> BY_START = (a, b) -> Float.compare(a.start, b.start);

    private LineShake() {
    }

    /** @return a level's button text: its name and push, e.g. 「中 20」. */
    static String label(int level) {
        return NAMES[level] + " " + Im.fmt(AMP[level]);
    }

    /** @return a level's description for a caption or toast. */
    static String describe(int level) {
        return label(level) + (level == NAMES.length - 1 ? "，0.8 拍内回弹两下" : "，0.42 拍内回来");
    }

    private static float[][] shape(int level) {
        return level == NAMES.length - 1 ? WOBBLE : JOLT;
    }

    /**
     * Jolts one line channel at {@code beats}.
     *
     * @param list  the channel's height events (the 母线's, or a lane's own lift)
     * @param base  its value outside every event
     * @param sign  +1 pushes up (天线), −1 down (地线)
     * @param level an index of {@link #NAMES}
     * @return how many jolts were written (beats closer than {@link #SAME} count once)
     */
    static int apply(List<Doc.Ev> list, float base, float sign, List<Float> beats, int level) {
        ArrayList<Float> sorted = new ArrayList<>(beats);
        sorted.sort(null);
        ArrayList<Float> q = new ArrayList<>();
        for (float b : sorted) if (q.isEmpty() || b - q.get(q.size() - 1) >= SAME) q.add(round(b));
        if (q.isEmpty()) return 0;
        ArrayList<Doc.Ev> orig = new ArrayList<>();
        for (Doc.Ev e : list) orig.add(e.copy());
        float[][] pts = shape(level);
        float amp = AMP[level] * sign, len = pts[pts.length - 1][0];
        ArrayList<Doc.Ev> jolts = new ArrayList<>();
        ArrayList<float[]> spans = new ArrayList<>();
        float carry = Float.NaN;                    // where the jolt before was cut off, when it was
        for (int i = 0; i < q.size(); i++) {
            float at = q.get(i), next = i + 1 < q.size() ? q.get(i + 1) : Float.POSITIVE_INFINITY;
            float stop = Math.min(round(at + len), next);
            float t0 = at, v0 = Float.isNaN(carry) ? Doc.lineAt(orig, base, at) : carry;
            for (int k = 1; k < pts.length; k++) {
                float t1 = round(at + pts[k][0]), v1 = round(Doc.lineAt(orig, base, t1) + amp * pts[k][1]);
                if (t1 > stop) {                    // the next jolt comes first: this piece ends where it is then
                    v1 = round(v0 + (v1 - v0) * (float) Math.pow((stop - t0) / (t1 - t0), EASE));
                    t1 = stop;
                }
                jolts.add(new Doc.Ev(t0, t1, v0, v1, EASE));
                t0 = t1;
                v0 = v1;
                if (t1 >= stop) break;
            }
            carry = stop >= next ? v0 : Float.NaN;
            spans.add(new float[]{at, stop});
        }
        list.clear();
        for (Doc.Ev e : orig) outside(e, spans, list);
        list.addAll(jolts);
        list.sort(BY_START);
        return q.size();
    }

    /** Adds to {@code out} the parts of event {@code e} outside every span (the spans are sorted and apart). */
    private static void outside(Doc.Ev e, List<float[]> spans, List<Doc.Ev> out) {
        Doc.Ev rest = e;
        for (float[] s : spans) {
            if (rest == null) return;
            if (rest.end <= s[0] || rest.start >= s[1]) continue;         // clear of this span
            if (rest.start < s[0]) {                // a power ease cut at its start keeps its shape exactly
                out.add(new Doc.Ev(rest.start, s[0], rest.from, round(rest.valueAt(s[0])), rest.exp));
            }
            rest = rest.end > s[1] ? tail(rest, s[1]) : null;
        }
        if (rest != null) out.add(rest);
    }

    /** @return the part of {@code e} from beat {@code b} on, its ease fitted to go through the same middle value. */
    private static Doc.Ev tail(Doc.Ev e, float b) {
        float from = round(e.valueAt(b)), exp = 1f;
        if (e.exp != 1f && Math.abs(e.to - from) > 1e-3f) {
            double r = (e.valueAt((b + e.end) * 0.5f) - from) / (e.to - from);
            if (r > 1e-4 && r < 1 - 1e-4) {
                exp = Math.max(0.05f, Math.min(20f, round((float) (Math.log(r) / Math.log(0.5)))));
            }
        }
        return new Doc.Ev(b, e.end, from, e.to, exp);
    }

    /** @return {@code v} to 3 decimals, so the file stays readable. */
    private static float round(float v) {
        return Math.round(v * 1000f) / 1000f;
    }
}
