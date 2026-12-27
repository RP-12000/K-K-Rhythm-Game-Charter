package org.kelvinizer.charter;

import org.kelvinizer.elements.NoteDistortion;
import org.kelvinizer.elements.NoteGlitch;
import org.kelvinizer.elements.NoteTrail;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * 残影、故障、扭曲当作事件来画（Kelvin 2026-12-19「让横移，残影，扭曲和故障特效都以曲线的形式出现」）：谱面里每一段
 * 本来就有开始拍、结束拍和强度（残影是透明度），这里给每个键的每一种特效配一份事件表，事件区照常画和改，改完写回原来的
 * 那一段；谱面格式不变。
 * A key's 残影 / 故障 / 扭曲 segments shown as events: each list of segments gets a list of {@link Doc.Ev} the event
 * area draws and edits as any other (start, end, strength at both ends, easing); a change on either side is carried
 * to the other the next time the list is asked for. A segment without an end shows as the two beats up to the
 * judgement and stays open until it is edited. The chart format is untouched.
 */
final class FxEvents {
    static final int TRAIL = 0, GLITCH = 1, DIST = 2;
    /** Set when an edit went back into the segments: the editor rebuilds the preview once ({@link EditorScreen}). */
    static boolean dirty;
    private static final WeakHashMap<Object, FxEvents> ALL = new WeakHashMap<>();

    private final ArrayList<Doc.Ev> evs = new ArrayList<>(), evRefs = new ArrayList<>();
    private final ArrayList<float[]> snap = new ArrayList<>();
    private final ArrayList<Object> segRefs = new ArrayList<>();

    private FxEvents() {
    }

    /** @return the events standing for note {@code n}'s segments of kind {@code which}, in step with them. */
    @SuppressWarnings("unchecked")
    static List<Doc.Ev> list(Doc.DNote n, int which) {
        List<Object> segs = (List<Object>) (List<?>) (which == TRAIL ? n.trails : which == GLITCH ? n.glitches
            : n.distortions);
        FxEvents b = ALL.get(segs);
        if (b == null) {
            b = new FxEvents();
            ALL.put(segs, b);
        }
        b.sync(n.judgement, n.judgement - 2f, which, segs);
        return b.evs;
    }

    /** The same for a 水帘 or 漩涡's 故障 / 扭曲; a segment without a start or end shows from and to where it does. */
    @SuppressWarnings("unchecked")
    static List<Doc.Ev> list(Doc.DVeil v, int which) {
        List<Object> segs = (List<Object>) (List<?>) (which == GLITCH ? v.glitches : v.distortions);
        if (v.fx[which] == null) v.fx[which] = new FxEvents();
        float[] t = v.shown();
        float a = Float.isInfinite(t[0]) ? 0f : t[0], z = Float.isInfinite(t[1]) ? a + 8f : t[1];
        v.fx[which].sync(z, a, which, segs);
        return v.fx[which].evs;
    }

    /** @return the strength a new segment of kind {@code which} starts with. */
    static float fresh(int which) {
        return which == TRAIL ? NoteTrail.DEFAULT_ALPHA : which == GLITCH ? NoteGlitch.DEFAULT_INTENSITY
            : NoteDistortion.DEFAULT_INTENSITY;
    }

    private void sync(float openEnd, float openStart, int which, List<Object> segs) {
        boolean evSide = evs.size() != evRefs.size();
        for (int i = 0; !evSide && i < evs.size(); i++) {
            evSide = evs.get(i) != evRefs.get(i) || !same(evs.get(i), snap.get(i));
        }
        if (evSide) {                                       // the event area changed them: into the segments
            ArrayList<Object> out = new ArrayList<>();
            for (Doc.Ev e : evs) {
                int j = evRefs.indexOf(e);
                Object seg = j >= 0 ? segRefs.get(j) : null;
                if (seg == null) {
                    seg = which == TRAIL ? new Doc.DTrail() : which == GLITCH ? new Doc.DGlitch() : new Doc.DDist();
                    if (e.from == 0f && e.to == 0f) e.from = e.to = fresh(which);
                    write(e, seg);
                } else if (!same(e, snap.get(j))) {
                    write(e, seg);
                }
                out.add(seg);
            }
            segs.clear();
            segs.addAll(out);
            dirty = true;
        } else {                                            // the segments may have changed: into the events
            boolean keep = segs.size() == evs.size();
            if (!keep) evs.clear();
            for (int i = 0; i < segs.size(); i++) {
                Doc.Ev e = keep ? evs.get(i) : new Doc.Ev(0f, 0f, 0f, 0f, 1f);
                read(openEnd, openStart, segs.get(i), e);
                if (!keep) evs.add(e);
            }
        }
        evRefs.clear();
        evRefs.addAll(evs);
        segRefs.clear();
        segRefs.addAll(segs);
        snap.clear();
        for (Doc.Ev e : evs) snap.add(new float[]{e.start, e.end, e.from, e.to, e.exp});
    }

    private static boolean same(Doc.Ev e, float[] s) {
        return e.start == s[0] && e.end == s[1] && e.from == s[2] && e.to == s[3] && e.exp == s[4];
    }

    private static void read(float openEnd, float openStart, Object seg, Doc.Ev e) {
        float from, to;
        e.exp = 1f;
        if (seg instanceof Doc.DTrail) {
            Doc.DTrail t = (Doc.DTrail) seg;
            from = t.from;
            to = t.to;
            e.from = e.to = t.alpha;
        } else if (seg instanceof Doc.DGlitch) {
            Doc.DGlitch x = (Doc.DGlitch) seg;
            from = x.from;
            to = x.to;
            e.from = x.intensity;
            e.to = Float.isNaN(x.intensityEnd) ? x.intensity : x.intensityEnd;
            e.exp = x.exponent;
        } else {
            Doc.DDist x = (Doc.DDist) seg;
            from = x.from;
            to = x.to;
            e.from = x.intensity;
            e.to = Float.isNaN(x.intensityEnd) ? x.intensity : x.intensityEnd;
            e.exp = x.exponent;
        }
        e.end = Float.isNaN(to) ? Math.max(openEnd, Float.isNaN(from) ? openEnd : from) : to;
        e.start = Float.isNaN(from) ? Math.min(e.end, openStart) : from;
    }

    private static void write(Doc.Ev e, Object seg) {
        if (seg instanceof Doc.DTrail) {
            Doc.DTrail t = (Doc.DTrail) seg;
            t.from = e.start;
            t.to = e.end;
            float a = e.from != t.alpha ? e.from : e.to;    // one value for the stretch: whichever end was changed
            t.alpha = Math.max(0f, Math.min(1f, a));
            e.from = e.to = t.alpha;
        } else if (seg instanceof Doc.DGlitch) {
            Doc.DGlitch x = (Doc.DGlitch) seg;
            x.from = e.start;
            x.to = e.end;
            x.intensity = Math.max(0f, e.from);
            x.intensityEnd = e.to == e.from ? Float.NaN : Math.max(0f, e.to);
            x.exponent = NoteGlitch.ease(e.exp);
        } else {
            Doc.DDist x = (Doc.DDist) seg;
            x.from = e.start;
            x.to = e.end;
            x.intensity = Math.max(0f, Math.min(NoteDistortion.MAX_INTENSITY, e.from));
            x.intensityEnd = e.to == e.from ? Float.NaN
                : Math.max(0f, Math.min(NoteDistortion.MAX_INTENSITY, e.to));
            x.exponent = NoteGlitch.ease(e.exp);
        }
    }
}
