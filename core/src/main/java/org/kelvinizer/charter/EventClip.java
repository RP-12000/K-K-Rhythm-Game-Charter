package org.kelvinizer.charter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 事件的多选、复制、粘贴（Kelvin 2026-12-22，白洛洛的反馈：「事件复制什么时候加」「存储数组内若有不匹配的项（比如选了
 * 音符旋转接到判定线上），会弹出个弹窗，是不粘贴还是自动去掉不匹配的项再复制」）：选中的事件可以在不同的列、不同的线上；
 * 复制时整组存下来，粘贴时逐个对一遍目标，有对不上的先问。
 * 判定线的事件只贴到判定线上（最后点过的那条，或那条轨道自己的一段），这时还选着几个键也不管它们（Kelvin 2026-12-26）。
 * 时间：键贴到别的键 = 离判定拍的距离不变；贴到判定线，或贴回同一个键 = 从播放头开始。和贴上去的事件重叠的旧事件换掉。
 *
 * <p>Picking, copying and pasting events. The picked ones are the event editor's range plus {@link #marks}, which may be
 * in other columns and on other lines; the clipboard is a list of them, each checked against what it is pasted on, and
 * a question comes first when some do not fit. A judgement line's events go on a line even while several notes are
 * still selected (Kelvin 2026-12-26). A key's events keep their distance to the judgement on another key;
 * on a line, or back on the same key, they start at the playhead. Old events they overlap are replaced.
 */
final class EventClip {
    /** Where a picked event is: its line, channel and, on a lane's own height, that lane. */
    static final class Mark {
        final int code, kind, lane;
        final Doc.Ev ev;

        Mark(int code, int kind, int lane, Doc.Ev ev) {
            this.code = code;
            this.kind = kind;
            this.lane = lane;
            this.ev = ev;
        }
    }

    /** One copied event. */
    private static final class Item {
        int code, kind;
        /** The source's judgement (NaN on a judgement line) and its height outside the events. */
        float judgement = Float.NaN, base;
        Doc.Ev ev;
        /** The 残影 / 故障 / 扭曲 segment the event stands for, with its other settings. */
        Object seg;
    }

    /** One copied event about to land on line or note {@code code}. */
    private static final class Put {
        Item item;
        int code, kind;
        float shift;
        boolean sameNote;
    }

    /** What was copied; kept across charts, as copied notes are. */
    private static final ArrayList<Item> clip = new ArrayList<>();
    /** The last copy took events, not notes: Ctrl+V pastes those. */
    static boolean last;

    private final EditorScreen ed;
    /** Events picked besides the event editor's own range. */
    private final ArrayList<Mark> marks = new ArrayList<>();
    /** The notes selected when the events were picked: picking others afterwards makes copy mean notes again. */
    private final HashSet<Integer> with = new HashSet<>();

    EventClip(EditorScreen ed) {
        this.ed = ed;
    }

    static boolean empty() {
        return clip.isEmpty();
    }

    void clear() {
        marks.clear();
    }

    /** The event editor opened on a pick. */
    void opened() {
        with.clear();
        with.addAll(ed.s.sel);
    }

    /** @return the event list {@code kind} of {@code code} on lane {@code lane}, whatever lane is lit now. */
    private static List<Doc.Ev> list(Doc d, int code, int kind, int lane) {
        int was = Chan.lane;
        if (Chan.lift(kind)) Chan.lane = lane;
        List<Doc.Ev> l = Chan.list(d, code, kind);
        Chan.lane = was;
        return l;
    }

    private static int at(List<Doc.Ev> l, Doc.Ev e) {
        if (l != null) for (int i = 0; i < l.size(); i++) if (l.get(i) == e) return i;
        return -1;
    }

    /** @return every picked event, none while the event editor is closed. */
    ArrayList<Mark> picked() {
        ArrayList<Mark> out = new ArrayList<>();
        if (!ed.evShown()) return out;
        Doc d = ed.s.doc;
        Set<Doc.Ev> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Mark m : marks) {                              // an undo or an edit may have taken it away
            if (at(list(d, m.code, m.kind, m.lane), m.ev) >= 0 && seen.add(m.ev)) out.add(m);
        }
        List<Doc.Ev> l = Chan.list(d, ed.evCode, ed.evKind);
        int[] r = ed.evRange(l.size());
        for (int i = r[0]; i <= r[1]; i++) {
            if (seen.add(l.get(i))) out.add(new Mark(ed.evCode, ed.evKind, Chan.lane, l.get(i)));
        }
        return out;
    }

    /** @return how many events are picked in each column, e.g. 「位置 2、角度 1」. */
    String columns() {
        LinkedHashMap<String, Integer> n = new LinkedHashMap<>();
        for (Mark m : picked()) n.merge(Chan.name(m.kind), 1, Integer::sum);
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> e : n.entrySet()) {
            b.append(b.length() > 0 ? "、" : "").append(e.getKey()).append(" ").append(e.getValue());
        }
        return b.toString();
    }

    /** @return true when {@code e} is picked beside the event editor's range. */
    boolean marked(Doc.Ev e) {
        if (!marks.isEmpty() && ed.evShown()) for (Mark m : marks) if (m.ev == e) return true;
        return false;
    }

    /** @return true while copy, cut and delete mean the picked events, not the selected notes. */
    boolean active() {
        return ed.evShown() && with.equals(ed.s.sel);
    }

    /**
     * Ctrl + click, or a tap with 多选 on: event {@code e} joins the picked ones ({@code was}, before the click), or
     * leaves them; the event editor goes to it, or to the last one left.
     */
    void toggle(ArrayList<Mark> was, int code, int kind, Doc.Ev e) {
        boolean out = was.removeIf(m -> m.ev == e);
        if (!out || was.isEmpty()) was.add(new Mark(code, kind, Chan.lane, e));
        set(was);
    }

    /** Picks {@code more} beside {@code was}, the events picked before. */
    void add(ArrayList<Mark> was, List<Mark> more) {
        for (Mark m : more) was.removeIf(w -> w.ev == m.ev);
        was.addAll(more);
        set(was);
    }

    /** Picks exactly {@code all}, the last one in the event editor. */
    void set(List<Mark> all) {
        Mark m = all.get(all.size() - 1);
        if (Chan.lift(m.kind)) Chan.lane = m.lane;
        ed.evCode = m.code;
        ed.evKind = m.kind;
        ed.pickEv(at(Chan.list(ed.s.doc, m.code, m.kind), m.ev));
        marks.addAll(all);
        ed.openEv();
    }

    // ================================================================== copy, delete

    /** Copies (or cuts) the picked events. */
    void copy(boolean cut) {
        ArrayList<Mark> all = picked();
        if (all.isEmpty()) return;
        Doc d = ed.s.doc;
        clip.clear();
        last = true;
        for (Mark m : all) {
            Item it = new Item();
            it.code = m.code;
            it.kind = m.kind;
            it.ev = m.ev.copy();
            Doc.DNote n = Chan.field(m.kind) ? null : d.byUid(m.code);
            if (n != null) it.judgement = n.judgement;
            int was = Chan.lane;
            if (Chan.lift(m.kind)) Chan.lane = m.lane;
            it.base = m.kind == Chan.OFF ? d.home(n) : Chan.base(d, m.code, m.kind);
            Chan.lane = was;
            if (fx(m.kind)) {
                Object seg = segs(d, m.code, m.kind).get(at(Chan.list(d, m.code, m.kind), m.ev));
                it.seg = seg instanceof Doc.DTrail ? ((Doc.DTrail) seg).copy()
                    : seg instanceof Doc.DGlitch ? ((Doc.DGlitch) seg).copy() : ((Doc.DDist) seg).copy();
            }
            clip.add(it);
        }
        if (cut) remove(all);
        ed.im.toast((cut ? "已剪切 " : "已复制 ") + all.size() + " 个事件");
    }

    /** Sets the ease of every picked event, {@code e} among them (Kelvin 2026-12-25). */
    void ease(Doc.Ev e, float exp) {
        e.exp = exp;
        Doc d = ed.s.doc;
        for (Mark m : picked()) {
            m.ev.exp = exp;
            list(d, m.code, m.kind, m.lane);                // 故障 / 扭曲: into the note's segments
        }
    }

    /** Deletes the picked events. */
    void delete() {
        ArrayList<Mark> all = picked();
        if (all.isEmpty()) return;
        remove(all);
        ed.im.toast("删掉了 " + all.size() + " 个事件");
    }

    private void remove(ArrayList<Mark> all) {
        Doc d = ed.s.doc;
        ed.s.mark();
        for (Mark m : all) {
            list(d, m.code, m.kind, m.lane).removeIf(e -> e == m.ev);
            list(d, m.code, m.kind, m.lane);                // 残影 / 故障 / 扭曲: back into the note's segments
        }
        ed.closeEv();
        ed.s.changed(false);
    }

    private static boolean fx(int kind) {
        return kind >= Chan.FX_TRAIL && kind <= Chan.FX_DIST || kind == Chan.V_GLITCH || kind == Chan.V_DIST;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> segs(Doc d, int code, int kind) {
        Doc.DVeil v = Chan.veil(d, code);
        if (v != null) return (List<Object>) (List<?>) (kind == Chan.V_GLITCH ? v.glitches : v.distortions);
        Doc.DNote n = d.byUid(code);
        return (List<Object>) (List<?>) (kind == Chan.FX_TRAIL ? n.trails : kind == Chan.FX_GLITCH ? n.glitches
            : n.distortions);
    }

    // ================================================================== paste

    /**
     * @return what a paste goes on: the selected notes, or the line or 浪花 last clicked in the event area; copies from
     *         several notes go back on as many selected notes one to one. A judgement line's events go on the line last
     *         clicked whatever notes are selected, unless the event area shows a single note's columns instead.
     */
    private ArrayList<Integer> targets() {
        ArrayList<Integer> out = new ArrayList<>();
        Doc d = ed.s.doc;
        if (ed.veils.sel() != null) {                       // its columns are what the event area shows
            out.add(ed.s.veilSel);
            return out;
        }
        if (ofLines() && ed.keyNote() == null) {
            int line = ed.evCode < 0 && ed.shown.contains(ed.evCode) ? ed.evCode : 0;
            for (int c : ed.shown) if (line == 0 && c < 0) line = c;
            if (line < 0) {
                out.add(line);
                return out;
            }
        }
        if (!ed.s.sel.isEmpty() && !(active() && !ed.s.sel.contains(ed.evCode))) {
            ArrayList<Doc.DNote> sel = new ArrayList<>(ed.s.selected());
            sel.sort((a, b) -> Float.compare(a.judgement, b.judgement));
            for (Doc.DNote n : sel) out.add(n.uid);
            return out;
        }
        int c = ed.evCode;
        if (!ed.shown.contains(c) || c > 0 && d.byUid(c) == null) c = ed.shown.isEmpty() ? c : ed.shown.get(0);
        out.add(c);
        return out;
    }

    /** @return true when everything copied is a judgement line's or the whole field's, which no note takes. */
    private static boolean ofLines() {
        for (Item it : clip) if (!Chan.field(it.kind) || Chan.ofVeil(it.kind)) return false;
        return true;
    }

    /** @return the channel of {@code code} that takes a copied event of channel {@code kind}, −1 when none does. */
    private int fit(int kind, int code) {
        Doc d = ed.s.doc;
        if (code < 0) {
            boolean up = code == Chan.LINE_UP;
            switch (kind) {
                case Chan.UP: case Chan.LOW: case Chan.LIFT_UP: case Chan.LIFT_LOW: return Chan.kinds(d, code)[0];
                case Chan.ROT_UP: case Chan.ROT_LOW: return up ? Chan.ROT_UP : Chan.ROT_LOW;
                case Chan.ALPHA: case Chan.CAM: case Chan.SCALE: return kind;
                default: return -1;
            }
        }
        Doc.DVeil v = Chan.veil(d, code);
        if (v != null) {
            if (kind >= Chan.V_PT) {
                // one point's movement goes on the one point looked at, else on the point of the same number
                int at = kind - Chan.V_PT, to = onePoint() && Chan.points.size() == 1 ? Chan.points.get(0) : at / 2;
                return v.polygon && to < v.pointCount() ? Chan.V_PT + 2 * to + at % 2 : -1;
            }
            for (int k : Chan.veilAll(v)) if (k == kind) return kind;
            return -1;
        }
        Doc.DNote n = d.byUid(code);
        if (n == null || Chan.field(kind)) return -1;
        boolean ok = kind == Chan.OFF ? n.slides() : kind == Chan.HEIGHT ? n.sustained()
            : kind == Chan.WIDTH || kind == Chan.WAVE ? n.canSpan() : kind != Chan.ORBA || n.inLane() && n.orbit;
        return ok ? kind : -1;
    }

    /** @return true when every copied point event is the same point's. */
    private static boolean onePoint() {
        int p = -1;
        for (Item it : clip) {
            if (it.kind < Chan.V_PT) continue;
            int i = (it.kind - Chan.V_PT) / 2;
            if (p >= 0 && p != i) return false;
            p = i;
        }
        return p >= 0;
    }

    /** Pastes the copied events, asking first when some do not fit. */
    void paste() {
        if (clip.isEmpty()) return;
        ArrayList<Integer> to = targets();
        LinkedHashSet<Integer> from = new LinkedHashSet<>();
        boolean lines = true;
        float first = Float.MAX_VALUE;
        for (Item it : clip) {
            from.add(it.code);
            lines &= it.code < 0;
            first = Math.min(first, it.ev.start);
        }
        float play = ed.snap(ed.beat);
        if (play < ed.beat - 1e-4f && ed.step() > 0f) play += ed.step();
        ArrayList<Integer> order = new ArrayList<>(from);
        if (from.size() > 1) {
            order.sort((a, b) -> Float.compare(judgement(a), judgement(b)));
            if (lines && to.get(0) < 0) to = order;             // 天线 and 地线 together: each back on its own
        }
        boolean pairs = from.size() > 1 && from.size() == to.size();
        ArrayList<Put> puts = new ArrayList<>(), bad = new ArrayList<>();
        for (int i = 0; i < to.size(); i++) {
            Doc.DNote n = to.get(i) > 0 ? ed.s.doc.byUid(to.get(i)) : null;
            for (Item it : clip) {
                if (pairs && it.code != order.get(i)) continue;
                Put p = new Put();
                p.item = it;
                p.code = to.get(i);
                p.kind = fit(it.kind, p.code);
                p.sameNote = n != null && it.code == p.code;
                p.shift = n != null && !p.sameNote && !Float.isNaN(it.judgement) ? n.judgement - it.judgement
                    : play - first;
                (p.kind < 0 ? bad : puts).add(p);
            }
        }
        if (bad.isEmpty()) {
            put(puts);
            return;
        }
        String msg = describe(bad);
        if (puts.isEmpty()) {
            if (ofLines()) msg += "判定线的事件只能贴到判定线上：先取消选中音符，再点要贴的那条轨道。";
            ed.im.open(new Im.Modal("这些事件贴不上去", msg, new String[]{"好"}, (b, t) -> { }));
            return;
        }
        ed.im.open(new Im.Modal("有 " + copied(bad) + " 个事件对不上", msg + "其余的可以粘贴。",
            new String[]{"去掉这些再粘贴", "不粘贴"}, (b, t) -> {
                if (b == 0) put(puts);
            }));
    }

    private static float judgement(int code) {
        for (Item it : clip) if (it.code == code) return Float.isNaN(it.judgement) ? code : it.judgement;
        return 0f;
    }

    /** @return how many copied events {@code puts} are of: one going to several notes counts once. */
    private static int copied(ArrayList<Put> puts) {
        Set<Item> all = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Put p : puts) all.add(p.item);
        return all.size();
    }

    /** @return which copied events do not fit, by channel and target. */
    private String describe(ArrayList<Put> bad) {
        LinkedHashMap<String, Integer> what = new LinkedHashMap<>();
        LinkedHashSet<String> on = new LinkedHashSet<>();
        Set<Item> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Put p : bad) {
            on.add(ed.lineName(p.code));
            if (!seen.add(p.item)) continue;                // counted on another note
            String src = Chan.ofVeil(p.item.kind) ? "水帘 / 漩涡" : Chan.field(p.item.kind) ? "判定线" : "音符";
            what.merge(src + "「" + Chan.name(p.item.kind) + "」", 1, Integer::sum);
        }
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> e : what.entrySet()) {
            if (b.length() > 0) b.append("、");
            b.append(e.getKey()).append(" ").append(e.getValue()).append(" 个");
        }
        b.append("，贴不到");
        int i = 0;
        for (String n : on) {
            if (i == 3) {
                b.append("等 ").append(on.size()).append(" 个");
                break;
            }
            b.append(i++ > 0 ? "、" : "").append(n);
        }
        return b.append("上。").toString();
    }

    /** Puts them down as one undo step. */
    private void put(ArrayList<Put> puts) {
        Doc d = ed.s.doc;
        ed.s.mark();
        Set<Doc.Ev> made = Collections.newSetFromMap(new IdentityHashMap<>());
        int replaced = 0;
        LinkedHashSet<Integer> on = new LinkedHashSet<>();
        for (Put p : puts) {                                    // first the room for them
            on.add(p.code);
            float a = p.item.ev.start + p.shift, z = p.item.ev.end + p.shift;
            List<Doc.Ev> l = Chan.list(d, p.code, p.kind);
            int size = l.size();
            l.removeIf(e -> over(e, a, z));
            replaced += size - l.size();
            Chan.list(d, p.code, p.kind);
        }
        for (Put p : puts) {
            Item it = p.item;
            Doc.DNote n = p.code > 0 ? d.byUid(p.code) : null;
            Doc.Ev e = it.ev.copy();
            e.start += p.shift;
            e.end += p.shift;
            if (n == null || Math.abs(e.end - n.judgement) > 1e-3f) e.flow = Float.NaN;
            if (p.code < 0 && p.kind != Chan.ALPHA && p.kind != it.kind && height(p.kind)) {
                // another line's height: the same movement around where this line is, mirrored between 天线 and 地线 so
                // that towards the middle stays towards the middle (Kelvin 2026-12-26)
                float at = Chan.base(d, p.code, p.kind), dir = p.code == it.code ? 1f : -1f;
                e.from = at + dir * (e.from - it.base);
                e.to = at + dir * (e.to - it.base);
            }
            if (p.kind == Chan.OFF && p.sameNote) {             // back on its key: the lanes it had
                float by = it.base - d.home(n);                 // on another: the same move, judged in that one's lane
                e.from += by;
                e.to += by;
            }
            if (it.seg != null) {                               // with its 长度, 频率 …
                segs(d, p.code, p.kind).add(segment(it.seg, e, p));
                Chan.list(d, p.code, p.kind);
                continue;
            }
            List<Doc.Ev> l = Chan.list(d, p.code, p.kind);
            l.removeIf(x -> made.contains(x) && over(x, e.start, e.end));   // two copies on one place: the later stays
            l.add(e);
            made.add(e);
            l.sort((x, y) -> Float.compare(x.start, y.start));
        }
        for (int c : on) if (c > 0 && d.byUid(c) != null) d.byUid(c).sortGlitches();
        boolean own = false;                                    // on a lane's own stretch: say which lane
        for (Put p : puts) own |= Chan.lift(p.kind);
        ed.closeEv();
        ed.s.changed(false);
        ed.im.toast("已粘贴 " + puts.size() + " 个事件到" + (on.size() == 1 ? ed.lineName(on.iterator().next())
            + (own ? "的轨道 " + EditorScreen.laneName(Chan.lane) : "")
            : " " + on.size() + (on.iterator().next() < 0 ? " 条线" : " 个音符"))
            + (replaced > 0 ? "，换掉了重叠的 " + replaced + " 个旧事件" : ""));
    }

    private static boolean height(int kind) {
        return kind == Chan.UP || kind == Chan.LOW || Chan.lift(kind);
    }

    /** @return true when event {@code e} shares time with {@code a} … {@code z}; touching ends do not count. */
    private static boolean over(Doc.Ev e, float a, float z) {
        float eps = 1e-3f;
        if (e.end - e.start < eps && z - a < eps) return Math.abs(e.start - a) < eps;
        if (e.end - e.start < eps) return e.start > a + eps && e.start < z - eps;
        if (z - a < eps) return a > e.start + eps && a < e.end - eps;
        return e.end > a + eps && e.start < z - eps;
    }

    /** @return a copy of an effect's segment at event {@code e}'s beats; one without beats stays so on another note. */
    private static Object segment(Object seg, Doc.Ev e, Put p) {
        if (seg instanceof Doc.DTrail) {
            Doc.DTrail t = ((Doc.DTrail) seg).copy();
            if (p.sameNote || !Float.isNaN(t.from)) t.from = e.start;
            if (p.sameNote || !Float.isNaN(t.to)) t.to = e.end;
            return t;
        }
        if (seg instanceof Doc.DGlitch) {
            Doc.DGlitch x = ((Doc.DGlitch) seg).copy();
            if (p.sameNote || !Float.isNaN(x.from)) x.from = e.start;
            if (p.sameNote || !Float.isNaN(x.to)) x.to = e.end;
            return x;
        }
        Doc.DDist x = ((Doc.DDist) seg).copy();
        if (p.sameNote || !Float.isNaN(x.from)) x.from = e.start;
        if (p.sameNote || !Float.isNaN(x.to)) x.to = e.end;
        return x;
    }
}
