package org.kelvinizer.charter;

import org.kelvinizer.elements.Chart;
import org.kelvinizer.elements.ChartFormatV5;
import org.kelvinizer.elements.ChartMapper;
import org.kelvinizer.elements.Events;
import org.kelvinizer.elements.JudgementLine;
import org.kelvinizer.elements.Lane;
import org.kelvinizer.elements.LaneCurve;
import org.kelvinizer.elements.Line;
import org.kelvinizer.elements.Note;
import org.kelvinizer.elements.NoteDistortion;
import org.kelvinizer.elements.NoteGlitch;
import org.kelvinizer.elements.NoteOrbit;
import org.kelvinizer.elements.NoteTrail;
import org.kelvinizer.elements.NoteType;
import org.kelvinizer.elements.Veil;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 正在编辑的谱面（可以修改）：和游戏的谱面（1920 × 1200 坐标，判定线 1080 / 120）一一对应；自己的文字是完整的 v4，保存时换成 v5。
 * The chart being edited (mutable). It mirrors the game's chart (positions in the 1920 × 1200 frame, lines at
 * 1080 / 120) one to one; {@link #toJson} writes it as complete, explicit v4 text ({@link #TEXT_FORMAT}), which
 * {@link Library#writeChart} turns into the v5 file (CHART_FORMAT §8). Reading goes through the game's own
 * {@code ChartMapper} ({@link #fromChart}), so older files arrive converted.
 */
public final class Doc {
    /** Default spawn distance of the approach template: the game's default approach (1080). */
    public static final float SPAWN = Note.DEFAULT_SPAWN_DISTANCE;
    /** Default approach speed (ref units per beat): {@link #SPAWN} over the game's 2 beats (540). */
    public static final float APPROACH = SPAWN / Note.DEFAULT_APPROACH_BEATS;

    public String title = "", artist = "", illustrator = "", charter = "", level = "";
    public String constant = "1";
    /**
     * 迭代次数 (editor-only {@code "iterations"}, Kelvin 2026-10-16): how many versions the chart has been
     * through. An ordinary save keeps it (Kelvin 2026-12-21); the game never reads it.
     */
    public int iterations;
    /** Tempo segments, sorted by beat; never empty. The first one also covers earlier beats. */
    public final ArrayList<Seg> bpms = new ArrayList<>();
    public float offsetMs;
    /**
     * 流速 BPM (editor-only {@code flowBpmList}): the falls count their beats at this BPM from {@code beat} on, the
     * judgements theirs at {@link #bpms}: two tempos that do not touch each other (Kelvin 2026-12-22 「判定点跟着曲目
     * bpm，下落的那个拍数是跟着流速bpm，两套独立的系统」). Sorted by beat; empty = the default,
     * {@link #defaultFlow} of the song's tempo. The falls are still written as plain beats for the game.
     */
    public final ArrayList<Seg> flows = new ArrayList<>();
    /** Lanes sorted by id (non-zero, unique). */
    public final ArrayList<DLane> lanes = new ArrayList<>();
    /**
     * Finite lanes: exactly this many, sharing 1920 × the global scale around the
     * axis. 0 = unlimited (fixed widths tiled out from the axis, the screen only shows some). Key
     * {@code laneCount}, read by the game as {@code Chart.laneLimit()} (CHART_FORMAT §3.1).
     */
    public int laneCount;
    public float upper = JudgementLine.DEFAULT_UPPER, lower = JudgementLine.DEFAULT_LOWER;
    public final ArrayList<Ev> upperEv = new ArrayList<>(), lowerEv = new ArrayList<>();
    /**
     * Camera frame (LineEvents {@code cameraFrame} / {@code cameraFrameEvents}): how far right of the
     * screen centre (x 960) the axis between lanes −1 and +1 sits, in reference units; every lane
     * moves with it. Replaces the old left / right bounds.
     */
    public float cameraFrame;
    public final ArrayList<Ev> cameraFrameEv = new ArrayList<>();
    /** Global lane scale (LineEvents {@code laneScale} / {@code laneScaleEvents}): every lane width × this. */
    public float laneScale = 1f;
    public final ArrayList<Ev> laneScaleEv = new ArrayList<>();
    /** Both judgement lines' opacity (LineEvents {@code opacityEvents}, Kelvin 2026-12-03): 1 outside its events. */
    public final ArrayList<Ev> lineOpacityEv = new ArrayList<>();
    /**
     * 母线倾斜 (game 8.45, Kelvin 2026-12-10 「上下两端的母线也是可以倾斜的了」): degrees, counter-clockwise, about the
     * reference frame's x 960; the base outside every event, as the other line channels.
     */
    public float upperRot, lowerRot;
    public final ArrayList<Ev> upperRotEv = new ArrayList<>(), lowerRotEv = new ArrayList<>();
    /**
     * 母线折点 (game §8.47, Kelvin 2026-12-11 「判定线有折点，折点是有事件的」): each line's nodes, sorted by
     * {@link LNode#i}; empty = a straight line. The editor shows the body's two ends (±12) as nodes and writes the
     * nodes only while they bend the line ({@link #straight}).
     */
    public final ArrayList<LNode> upperNodes = new ArrayList<>(), lowerNodes = new ArrayList<>();
    /**
     * 垂判 / 无垂判 (game 8.45, chart key {@code vjudge}): the switches by beat, {beat, 1 = 垂判 or 0 = 无垂判}; before the
     * first one (or with none) every line judges 垂判 (the default since Kelvin 2026-12-11; only 无垂判 needs a switch).
     */
    public final ArrayList<float[]> vjudge = new ArrayList<>();
    public final ArrayList<DNote> notes = new ArrayList<>();
    /** Veils (漩涡, CHART_FORMAT §6) in file order: a finger pressed inside one judges nothing until it lifts. */
    public final ArrayList<DVeil> veils = new ArrayList<>();
    /** Curtains (水帘, CHART_FORMAT §6.1) in file order: shapes that only blur what is under them. */
    public final ArrayList<DVeil> curtains = new ArrayList<>();

    private static int nextUid = 1;

    // ================================================================== ease

    /** @return true for a reversed ease, stored negative ({@link Events#eased}). */
    public static boolean reversed(float exp) {
        return exp < 0f;
    }

    /** @return the ease as the file has it: number {@code n} (1 or more), forwards or reversed. */
    public static float ease(float n, boolean reverse) {
        return reverse && n != 1f ? -n : n;
    }

    /** @return an ease as text: 「2」, reversed 「2 反向」. */
    public static String easeText(float exp) {
        return Im.fmt(Math.abs(exp)) + (reversed(exp) ? " 反向" : "");
    }

    // ================================================================== parts

    /** One eased event: {@code startTime/endTime/initial/final/exponent} (CHART_FORMAT §4). */
    public static final class Ev {
        public float start, end, from, to, exp = 1f;
        /**
         * Note events only: relative to the note's judgement (editor-only key {@code "rel"}; beats
         * stay absolute in the file). It follows the judgement when that moves and is shown as
         * offsets; an absolute one stays where it is. Without the key an event is absolute, except
         * the default fall ({@link DNote#defaultFall}), as {@link #readRelFlags} reads it.
         */
        public boolean rel;
        /**
         * Movement only: a fall of this many flow beats ending at the judgement (editor-only key
         * {@code "flow"}); {@link Doc#reflow} keeps its start on the tempo and flow BPM. NaN = none.
         */
        public float flow = Float.NaN;
        /**
         * 锁定（Kelvin 2026-12-26「加一个按钮叫锁定事件，可以选择把一些事件锁定在他们的拍数上」）: the event stays on its
         * beats when its note's judgement moves (dragging, 判定拍, 平移, nudging); pasting a copy still moves it.
         * Editor-only key {@code "lock": true}; the game skips it.
         */
        public boolean locked;

        public Ev(float start, float end, float from, float to, float exp) {
            this.start = start;
            this.end = end;
            this.from = from;
            this.to = to;
            this.exp = exp;
        }

        public Ev copy() {
            Ev e = new Ev(start, end, from, to, exp);
            e.rel = rel;
            e.flow = flow;
            e.locked = locked;
            return e;
        }

        /** @return the eased value at {@code t} (same formula as the game's {@code Events}). */
        public float valueAt(float t) {
            if (end <= start) return to;
            float p = Math.max(0f, Math.min(1f, (t - start) / (end - start)));
            return from + (to - from) * (float) Events.eased(p, exp);
        }

        /** @return the ease of this event's part up to beat {@code b}, cut off there: its own, or fitted if reversed. */
        public float headEase(float b) {
            return reversed(exp) ? fitEase(start, b) : exp;
        }

        /** @return the ease of this event's part from beat {@code b} on: its own if reversed, or fitted. */
        public float tailEase(float b) {
            return exp == 1f || reversed(exp) ? exp : fitEase(b, end);
        }

        /** @return the ease that goes from {@code a} to {@code b} through this event's value halfway. */
        private float fitEase(float a, float b) {
            float va = valueAt(a), vb = valueAt(b);
            if (Math.abs(vb - va) <= 1e-3f) return 1f;
            double r = (valueAt((a + b) * 0.5f) - va) / (vb - va);
            if (!(r > 1e-4 && r < 1 - 1e-4)) return 1f;
            double n = Math.log(Math.min(r, 1 - r)) / Math.log(0.5);
            return ease((float) (Math.round(Math.min(20.0, n) * 1000.0) / 1000.0), r > 0.5);
        }
    }

    /**
     * A node of a judgement line (game §8.47): at v6 number {@code i} (0 = the centre line, ±4 = the screen's edges,
     * ±12 = the body's ends) it lifts the line by {@code y} (reference units, up is +, eased by {@code yEv}); with
     * {@code y2} the line breaks there and the part right of it starts at {@code y2} ({@code y2Ev}).
     */
    public static final class LNode {
        public float i, y, y2 = Float.NaN;
        public final ArrayList<Ev> yEv = new ArrayList<>(), y2Ev = new ArrayList<>();

        public LNode(float i) {
            this.i = i;
        }

        /** @return true when the line breaks here. */
        public boolean cut() {
            return !Float.isNaN(y2);
        }

        public LNode copy() {
            LNode n = new LNode(i);
            n.y = y;
            n.y2 = y2;
            copyAll(yEv, n.yEv);
            copyAll(y2Ev, n.y2Ev);
            return n;
        }
    }

    /** A tempo segment: from {@code beat} on, {@code bpm} beats per minute. */
    public static final class Seg {
        public float beat, bpm;

        public Seg(float beat, float bpm) {
            this.beat = beat;
            this.bpm = bpm;
        }
    }

    /** A lane: id, width weight, decoration opacity and their events (§3). */
    public static final class DLane {
        public int id;
        public float width = Lane.DEFAULT_WIDTH, opacity = Lane.DEFAULT_OPACITY;
        public final ArrayList<Ev> widthEv = new ArrayList<>(), opacityEv = new ArrayList<>();
        /**
         * The insertion (§3.6, Kelvin 2026-10-15): start and end beat, initial width and exponent; its
         * final width is {@link #width}. Null for a lane that is always there.
         */
        public Ev insert;
        /**
         * The deletion (§3.7, Kelvin 2026-10-17): from {@code start} the lane shrinks from {@code from} to
         * {@code to} by {@code end}, then is 0 wide. Null for a lane that stays.
         */
        public Ev delete;
        /**
         * This lane's own stretch of 天线 / 地线 (§8.48, Kelvin 2026-12-11): its lift over the shared line, up = +,
         * reference units, and its events; 0 and none = level with the shared line.
         */
        public float upper, lower;
        public final ArrayList<Ev> upperEv = new ArrayList<>(), lowerEv = new ArrayList<>();

        public DLane(int id) {
            this.id = id;
        }

        /** @return true when either line is lifted in this lane at some beat. */
        public boolean lifted() {
            return upper != 0f || lower != 0f || !upperEv.isEmpty() || !lowerEv.isEmpty();
        }

        /** @return true when this lane is always there, as wide and as high as a lane nothing is set on. */
        boolean plain() {
            return width == Lane.DEFAULT_WIDTH && widthEv.isEmpty() && insert == null && delete == null && !lifted();
        }

        public DLane copy() {
            DLane l = new DLane(id);
            l.width = width;
            l.opacity = opacity;
            copyAll(widthEv, l.widthEv);
            copyAll(opacityEv, l.opacityEv);
            l.insert = insert != null ? insert.copy() : null;
            l.delete = delete != null ? delete.copy() : null;
            l.upper = upper;
            l.lower = lower;
            copyAll(upperEv, l.upperEv);
            copyAll(lowerEv, l.lowerEv);
            return l;
        }
    }

    /** Drag afterimages of a note (§6.8). {@code from}/{@code to} are NaN when unbounded. */
    public static final class DTrail {
        public float length = NoteTrail.SUGGESTED_LENGTH, density = NoteTrail.SUGGESTED_DENSITY;
        public float alpha = NoteTrail.DEFAULT_ALPHA, fade = NoteTrail.DEFAULT_FADE;
        public boolean level;
        public float from = Float.NaN, to = Float.NaN;

        public DTrail copy() {
            DTrail t = new DTrail();
            t.length = length;
            t.density = density;
            t.alpha = alpha;
            t.fade = fade;
            t.level = level;
            t.from = from;
            t.to = to;
            return t;
        }
    }

    /**
     * A glitch segment of a note (§6.9, visual only). {@code from}/{@code to} are NaN when unbounded;
     * {@code intensityEnd} is NaN when the intensity does not ramp.
     */
    public static final class DGlitch {
        public float from = Float.NaN, to = Float.NaN;
        public float intensity = NoteGlitch.DEFAULT_INTENSITY, intensityEnd = Float.NaN, exponent = 1f;
        public float rate = NoteGlitch.DEFAULT_RATE, split = NoteGlitch.DEFAULT_SPLIT, slice = NoteGlitch.DEFAULT_SLICE;
        public float flicker = NoteGlitch.DEFAULT_FLICKER;

        public DGlitch copy() {
            DGlitch x = new DGlitch();
            x.from = from;
            x.to = to;
            x.intensity = intensity;
            x.intensityEnd = intensityEnd;
            x.exponent = exponent;
            x.rate = rate;
            x.split = split;
            x.slice = slice;
            x.flicker = flicker;
            return x;
        }
    }

    /**
     * A distortion segment of a note or a veil (§6.11, visual only). {@code from}/{@code to} are NaN when
     * unbounded; {@code intensityEnd} is NaN when the intensity does not ramp.
     */
    public static final class DDist {
        public float from = Float.NaN, to = Float.NaN;
        public float intensity = NoteDistortion.DEFAULT_INTENSITY, intensityEnd = Float.NaN, exponent = 1f;

        public DDist copy() {
            DDist x = new DDist();
            x.from = from;
            x.to = to;
            x.intensity = intensity;
            x.intensityEnd = intensityEnd;
            x.exponent = exponent;
            return x;
        }
    }

    /**
     * A curtain (水帘, CHART_FORMAT §6.1): a circle or a polygon anywhere on the field that blurs what is under it and
     * never judges; or a veil (漩涡, §6; away from 2026-12-12 to 12-22, a spare since): a finger pressed inside it
     * while it shows judges nothing until it lifts. {@code start}/{@code end} are NaN when unbounded; {@code points}
     * holds x0, y0, x1, y1, … measured from the centre (y up). {@code uid} stays the same across copies.
     */
    public static final class DVeil {
        public final int uid;
        public boolean polygon;
        public float radius = Veil.DEFAULT_RADIUS;
        public float[] points = new float[0];
        /** Centre (the format's defaults are the middle of the 1920 × 1200 frame), angle and opacity. */
        public float x = 960f, y = 600f, rotation, opacity = 1f;
        public float start = Float.NaN, end = Float.NaN;
        public final ArrayList<Ev> xEv = new ArrayList<>(), yEv = new ArrayList<>();
        public final ArrayList<Ev> rotEv = new ArrayList<>(), opacityEv = new ArrayList<>();
        public final ArrayList<DGlitch> glitches = new ArrayList<>();
        public final ArrayList<DDist> distortions = new ArrayList<>();
        /** A curtain's blur (reference units) and its events; unused on a veil. */
        public float blur = Veil.DEFAULT_BLUR;
        public final ArrayList<Ev> blurEv = new ArrayList<>();
        /** Each polygon point's x and y events (point 0 first, grown by {@link #ptEv}), and a circle's radius events. */
        private final ArrayList<ArrayList<Ev>> ptEvs = new ArrayList<>();
        public final ArrayList<Ev> radiusEv = new ArrayList<>();
        /**
         * A 水帘: it is there from its first event to the end of its last one (Kelvin 2026-12-27 「就是“出现”和“消失”是和事件
         * 相关的」), so {@link #start} and {@link #end} are a 漩涡's alone (生效 / 失效, when it blocks). {@code openStart} /
         * {@code openEnd}: an old chart's curtain without that limit.
         */
        public boolean curtain, openStart, openEnd;
        /** It had events at the last change: losing the last one takes it away ({@link Session#changed}). */
        boolean had;
        /** 故障 and 扭曲 as events ({@link FxEvents}). */
        final FxEvents[] fx = new FxEvents[3];

        public DVeil() {
            this(nextUid++);
        }

        private DVeil(int uid) {
            this.uid = uid;
        }

        public int pointCount() {
            return points.length / 2;
        }

        /** @return the events of point {@code i} (from 0) along x, or along y. */
        public ArrayList<Ev> ptEv(int i, boolean y) {
            int k = 2 * i + (y ? 1 : 0);
            while (ptEvs.size() <= k) ptEvs.add(new ArrayList<>());
            return ptEvs.get(k);
        }

        /** @return every event list of its own (故障 and 扭曲 are segments, not here). */
        List<ArrayList<Ev>> lists() {
            ArrayList<ArrayList<Ev>> all = new ArrayList<>(java.util.Arrays.asList(xEv, yEv, rotEv, opacityEv));
            all.add(polygon ? null : radiusEv);
            all.add(curtain ? blurEv : null);
            if (polygon) all.addAll(ptEvs);
            all.removeIf(l -> l == null);
            return all;
        }

        /** @return the first and last beat of its events, null without any. */
        float[] span() {
            float a = Float.POSITIVE_INFINITY, z = Float.NEGATIVE_INFINITY;
            for (List<Ev> l : lists()) {
                for (Ev e : l) {
                    a = Math.min(a, e.start);
                    z = Math.max(z, e.end);
                }
            }
            for (DGlitch x : glitches) {
                if (!Float.isNaN(x.from)) a = Math.min(a, x.from);
                if (!Float.isNaN(x.to)) z = Math.max(z, x.to);
            }
            for (DDist x : distortions) {
                if (!Float.isNaN(x.from)) a = Math.min(a, x.from);
                if (!Float.isNaN(x.to)) z = Math.max(z, x.to);
            }
            return a <= z ? new float[]{a, z} : null;
        }

        /** @return the beats it is on screen {first, last}, as the game counts them; ±∞ without a limit. */
        float[] shown() {
            float[] s = span();
            float a = s != null ? s[0] : Float.POSITIVE_INFINITY, z = s != null ? s[1] : Float.NEGATIVE_INFINITY;
            if (curtain) {
                return new float[]{openStart ? Float.NEGATIVE_INFINITY : a, openEnd ? Float.POSITIVE_INFINITY : z};
            }
            return new float[]{Float.isNaN(start) ? Float.NEGATIVE_INFINITY : Math.min(a, start),
                Float.isNaN(end) ? Float.POSITIVE_INFINITY : Math.max(z, end)};
        }

        /** @return how many events and segments it has. */
        int eventCount() {
            int c = glitches.size() + distortions.size();
            for (List<Ev> l : lists()) c += l.size();
            return c;
        }

        /** @return true without a single event or segment. */
        boolean bare() {
            for (List<Ev> l : lists()) if (!l.isEmpty()) return false;
            return glitches.isEmpty() && distortions.isEmpty();
        }

        /**
         * A curtain read from a file: its {@code from} / {@code to} become part of its events, a constant 透明 before
         * the first or after the last one, so it still comes and goes when it did.
         */
        private void spanFromTimes() {
            openStart = Float.isNaN(start);
            openEnd = Float.isNaN(end);
            float[] s = span();
            float a = openStart ? s != null ? s[0] : 0f : start, z = openEnd ? s != null ? s[1] : a : end;
            start = end = Float.NaN;
            if (openStart && openEnd) return;
            opacityEv.sort((p, q) -> Float.compare(p.start, q.start));
            if (opacityEv.isEmpty()) {
                if (s == null || a < s[0] || z > s[1]) opacityEv.add(new Ev(a, Math.max(a, z), opacity, opacity, 1f));
                return;
            }
            float last = opacityEv.get(0).end;
            for (Ev e : opacityEv) last = Math.max(last, e.end);
            if (!openStart && a < s[0]) opacityEv.add(0, new Ev(a, opacityEv.get(0).start, opacity, opacity, 1f));
            if (!openEnd && z > s[1]) opacityEv.add(new Ev(last, z, opacity, opacity, 1f));
        }

        /** Moves the centre by (dx, dy) together with its x / y events. */
        public void shift(float dx, float dy) {
            x += dx;
            y += dy;
            for (Ev e : xEv) {
                e.from += dx;
                e.to += dx;
            }
            for (Ev e : yEv) {
                e.from += dy;
                e.to += dy;
            }
        }

        /** @param sameUid keep the uid (undo snapshots) or take a new one (duplicate) */
        public DVeil copy(boolean sameUid) {
            DVeil v = sameUid ? new DVeil(uid) : new DVeil();
            v.polygon = polygon;
            v.radius = radius;
            v.points = points.clone();
            v.x = x;
            v.y = y;
            v.rotation = rotation;
            v.opacity = opacity;
            v.start = start;
            v.end = end;
            copyAll(xEv, v.xEv);
            copyAll(yEv, v.yEv);
            copyAll(rotEv, v.rotEv);
            copyAll(opacityEv, v.opacityEv);
            for (DGlitch g : glitches) v.glitches.add(g.copy());
            for (DDist d : distortions) v.distortions.add(d.copy());
            v.blur = blur;
            copyAll(blurEv, v.blurEv);
            copyAll(radiusEv, v.radiusEv);
            for (int i = 0; i < ptEvs.size(); i++) copyAll(ptEvs.get(i), v.ptEv(i / 2, i % 2 == 1));
            v.curtain = curtain;
            v.openStart = openStart;
            v.openEnd = openEnd;
            v.had = had;
            return v;
        }
    }

    /** A note. {@code uid} stays the same across copies, so selections survive undo. */
    public static final class DNote {
        public final int uid;
        public NoteType type;
        public Line line;
        public int lane;
        /**
         * A 水滴, 水流 or DRAG between two lanes (the 2D route: DRAGs since game 8.2, every key since 8.23, Kelvin
         * 2026-12-03 「判定线也允许放置无轨按键」): how far it is from {@link #lane} toward the next lane, 0 (in its
         * lane) to 1; the file writes the decimal between the two lane ids ({@link Doc#lanePos}).
         */
        public float frac;
        /**
         * 绑定按键 (the 2D route, Kelvin 2026-11-28): a tap, hold or DRAG bound to a 浪花 / 潮汐 carries that note's
         * uid here (0 = in a lane as usual). It then belongs to no lane: it lands at {@link #seaX} (reference units
         * right of the screen's centre line) on the height the tide is at then.
         */
        public int bound;
        public float seaX;
        public float judgement, duration, height;
        /** Appearance beat as read from the file; NaN for new notes (written as the earliest event). */
        public float appearance = Float.NaN;
        /** The tail {@link Doc#setAutoTail} last set; while the tail keeps it, it follows the flow speed. */
        public float autoH = Float.NaN;
        /**
         * The suggested tail in ref units per flow beat: {@link Doc#APPROACH}, or the speed of the note's own fall when
         * its tail matched that when it was read (a 4-beat fall: 270), so tail and head stay as fast.
         */
        float tailRate = APPROACH;
        public final ArrayList<Ev> move = new ArrayList<>(), rot = new ArrayList<>();
        public final ArrayList<Ev> alpha = new ArrayList<>(), heightEv = new ArrayList<>();
        /**
         * 轨道 events (Kelvin 2026-10-28; 2026-12-25 「轨道和判定本身绑定」): the lane by beat, in reference units from
         * {@link #lane} / {@link #seaX} (a 浪花: from {@link #spanX}). Held outside the events; {@link Doc#settleLanes}
         * keeps it at 0 at the key's beat, so the lane is always the one it is judged in.
         */
        public final ArrayList<Ev> offEv = new ArrayList<>();
        /**
         * A 浪花's 长度 and 波动速度 as curves (Kelvin 2026-12-20: 「浪花…长度…作为可以改变的曲线参数出现」「波动速度也
         * 一样」; game "widthEvents" / "waveSpeedEvents"): before the first event {@link #spanW} / {@link #waveSpeed}
         * hold, after each event its end value.
         */
        public final ArrayList<Ev> widthEv = new ArrayList<>(), waveEv = new ArrayList<>();
        /**
         * 公转 (§3, Kelvin 2026-10-29): lane notes turn about the absolute point ({@link #orbitX}, {@link #orbitY}) of
         * the 1920 × 1200 reference frame (y up) instead of their pivot; its moves hold their end value.
         */
        public boolean orbit;
        public float orbitX = 960f, orbitY = 600f;
        public final ArrayList<Ev> orbXEv = new ArrayList<>(), orbYEv = new ArrayList<>();
        /**
         * 公转半径 / 公转角度 (§3, Kelvin 2026-10-29 20:55, 21:13): with either the key's head goes round the centre at the
         * radius (reference units, negative reaches the other way) in the direction of the angle (degrees, 0 right,
         * counter-clockwise) while the orbit's events last; NaN = not written. Their events hold their end value.
         */
        public float orbitRadius = Float.NaN, orbitAngle = Float.NaN;
        public final ArrayList<Ev> orbRadEv = new ArrayList<>(), orbAngEv = new ArrayList<>();
        /** 物件坐标冲突 (Kelvin 2026-10-29 20:55): which wins, {@link NoteOrbit#CONFLICT_UNSET} until Kelvin picks. */
        public int orbitConflict = NoteOrbit.CONFLICT_UNSET;
        /** 公转半径等比 (game 7.168 "orbitRigid"): the radius scales by min(kx, ky) both ways, so the circle stays round. */
        public boolean orbitRigid;
        /**
         * 假键 (game 7.167 / 7.169 "fake"; on 浪花水雷 too since 2026-12-02): drawn until its beat, never judged,
         * counted or heard.
         */
        public boolean fake;
        /**
         * 浪花长度 (game 8.16, Kelvin 2026-12-02: 「4个轨道长的红色浪花判定线」): a 浪花 / 潮汐 or their mines drawn as a bar
         * {@link #spanW} reference units long about {@link #spanX} (right of the lanes' axis). {@link #NO_SPAN} = no
         * {@code "width"} in the file: across the window, shown as the default length 3840; 0 = a 浪花 of no length
         * (game §8.69, Kelvin 2026-12-12: 「浪花默认长度为3840，不要那个0了，0长度浪花可以被允许」: not drawn, judged).
         */
        public float spanX, spanW = NO_SPAN;
        /** {@link #spanW} of a 浪花 with no {@code "width"}: across the window. */
        public static final float NO_SPAN = -1f;
        /** The length shown for a 浪花 with no {@code "width"} (the window's width, two screens). */
        public static final float DEFAULT_SPAN = 3840f;

        /**
         * @return true when the fake flag applies to this type (水滴, 水流, Drag, 水雷, 浪花 / 潮汐 and their mines; Drag since
         *         2026-12-04: the game already draws a fake drag, and the editor used to save it as a real one)
         */
        public boolean canFake() {
            return type == NoteType.TAP || type == NoteType.HOLD || type == NoteType.DRAG || type == NoteType.MINE
                || type == NoteType.UNIVERSAL || type == NoteType.TIDE_MINE;
        }

        /** @return true for a 浪花 / 潮汐 or their mines, which can have a length ({@link #spanW}). */
        public boolean canSpan() {
            return type == NoteType.UNIVERSAL || type == NoteType.TIDE_MINE;
        }

        /** @return true when 轨道 events apply: a key, or a 浪花 (they give one across the window a length). */
        public boolean slides() {
            return type.inLane() || canSpan();
        }

        /** @return where the 轨道 events put the note at {@code beat}, from its lane: held outside the events. */
        float laneMove(float beat) {
            Ev cur = null;
            for (Ev e : offEv) if (e.start <= beat && (cur == null || e.start >= cur.start)) cur = e;
            if (cur != null) return beat >= cur.end ? cur.to : cur.valueAt(beat);
            for (Ev e : offEv) if (cur == null || e.start < cur.start) cur = e;
            return cur == null ? 0f : cur.from;
        }

        /** @return true for a 浪花 / 潮汐 (or mine) with its own {@code "width"}, 0 included (game §8.69). */
        public boolean spanned() {
            return canSpan() && spanW >= 0f;
        }

        /** @return true for an orbit with a radius or an angle ({@link NoteOrbit#polar()}). */
        public boolean polar() {
            return orbit && (!Float.isNaN(orbitRadius) || !orbRadEv.isEmpty() || !Float.isNaN(orbitAngle)
                || !orbAngEv.isEmpty());
        }
        /**
         * Trail segments in file order (one = the old single trail), glitch and distortion segments
         * (§6.8, §6.9, §6.11).
         */
        public final ArrayList<DTrail> trails = new ArrayList<>();
        public final ArrayList<DGlitch> glitches = new ArrayList<>();
        public final ArrayList<DDist> distortions = new ArrayList<>();
        /** Rotation pivot (§6.1.1, Kelvin 2026-10-16): from the note's origin in its own frame; (0, 0) = the origin. */
        public float pivotX, pivotY;
        /** TIDE / TIDE STREAM wave speed (§3, Kelvin 2026-10-28): waves per beat, positive to the right, 0 = still. */
        public float waveSpeed;
        /** Where the file has a key the game moved to the lane it is judged in ({@link Note#writtenAt}), else NaN. */
        private float writtenAt = Float.NaN;

        public DNote(NoteType type, Line line, int lane, float judgement) {
            this(nextUid++, type, line, lane, judgement);
        }

        private DNote(int uid, NoteType type, Line line, int lane, float judgement) {
            this.uid = uid;
            this.type = type;
            this.line = line;
            this.lane = lane;
            this.judgement = judgement;
        }

        /** @return true for STREAM, TIDE STREAM and LANE MINE (notes with a tail). */
        public boolean sustained() {
            // a 水滴 and a Drag have no length
            return type == NoteType.HOLD || (type != NoteType.TAP && type != NoteType.DRAG && duration > 0f);
        }

        public float end() {
            return sustained() ? judgement + duration : judgement;
        }

        public boolean inLane() {
            return type.inLane() && bound == 0;
        }

        /** @return the Chinese display name (水滴, 水流, 水雷, 轨道水雷, 浪花, 潮汐, 浪花水雷, 潮汐水雷). */
        public String nameZh() {
            return type.displayZh(duration > 0f);
        }

        /** @return true when no movement event is written and the note never approaches (§9 exception). */
        public boolean noApproach() {
            return move.isEmpty() && !Float.isNaN(appearance) && appearance >= judgement;
        }

        /** @param sameUid keep the uid (undo snapshots) or take a new one (paste, duplicate) */
        public DNote copy(boolean sameUid) {
            DNote n = sameUid ? new DNote(uid, type, line, lane, judgement) : new DNote(type, line, lane, judgement);
            n.duration = duration;
            n.height = height;
            n.appearance = appearance;
            n.autoH = autoH;
            n.tailRate = tailRate;
            copyAll(move, n.move);
            copyAll(rot, n.rot);
            copyAll(offEv, n.offEv);
            copyAll(widthEv, n.widthEv);
            copyAll(waveEv, n.waveEv);
            n.orbit = orbit;
            n.orbitX = orbitX;
            n.orbitY = orbitY;
            copyAll(orbXEv, n.orbXEv);
            copyAll(orbYEv, n.orbYEv);
            n.orbitRadius = orbitRadius;
            n.orbitAngle = orbitAngle;
            copyAll(orbRadEv, n.orbRadEv);
            copyAll(orbAngEv, n.orbAngEv);
            n.orbitConflict = orbitConflict;
            n.orbitRigid = orbitRigid;
            n.fake = fake;
            n.frac = frac;
            n.bound = bound;
            n.seaX = seaX;
            n.spanX = spanX;
            n.spanW = spanW;
            copyAll(alpha, n.alpha);
            copyAll(heightEv, n.heightEv);
            for (DTrail t : trails) n.trails.add(t.copy());
            for (DGlitch x : glitches) n.glitches.add(x.copy());
            for (DDist x : distortions) n.distortions.add(x.copy());
            n.pivotX = pivotX;
            n.pivotY = pivotY;
            n.waveSpeed = waveSpeed;
            return n;
        }

        /**
         * Moves the judgement by {@code db}. Every event is absolute now (Kelvin 2026-12-11), so they all go
         * along, as in {@link #shift}, except locked ones; the appearance and the trail and glitch windows too.
         */
        public void retime(float db) {
            shift(db);
        }

        /** Keeps the glitch segments in the game's order (by start, unbounded first; stable). */
        public void sortGlitches() {
            glitches.sort((p, q) -> Float.compare(Float.isNaN(p.from) ? Float.NEGATIVE_INFINITY : p.from,
                Float.isNaN(q.from) ? Float.NEGATIVE_INFINITY : q.from));
        }

        /** Trail, glitch and distortion segment windows move with the note. */
        private void moveWindows(float db) {
            for (DTrail t : trails) {
                if (!Float.isNaN(t.from)) t.from += db;
                if (!Float.isNaN(t.to)) t.to += db;
            }
            for (DGlitch x : glitches) {
                if (!Float.isNaN(x.from)) x.from += db;
                if (!Float.isNaN(x.to)) x.to += db;
            }
            for (DDist x : distortions) {
                if (!Float.isNaN(x.from)) x.from += db;
                if (!Float.isNaN(x.to)) x.to += db;
            }
        }

        /**
         * Moves the note by {@code db} beats together with its events, absolute ones too (「整体平移」); a locked event
         * ({@link Ev#locked}) stays on its beats.
         */
        public void shift(float db) {
            shift(db, false);
        }

        /** As {@link #shift(float)}; {@code all}: locked events go along too (a pasted copy lands as a whole). */
        public void shift(float db, boolean all) {
            judgement += db;
            if (!Float.isNaN(appearance)) appearance += db;
            shiftAll(move, db, all);
            shiftAll(rot, db, all);
            shiftAll(offEv, db, all);
            shiftAll(widthEv, db, all);
            shiftAll(waveEv, db, all);
            shiftAll(orbXEv, db, all);
            shiftAll(orbYEv, db, all);
            shiftAll(orbRadEv, db, all);
            shiftAll(orbAngEv, db, all);
            shiftAll(alpha, db, all);
            shiftAll(heightEv, db, all);
            moveWindows(db);
        }

        /** Replaces the movement with the approach template: {@code beats} beats from {@code dist} to the line. */
        public void approach(float beats, float dist, float exp) {
            move.clear();
            Ev e = new Ev(judgement - beats, judgement, dist, 0f, exp);
            move.add(e);
            appearance = Float.NaN;
        }

        /**
         * @return true when {@code e} is this note's default fall: {@link #SPAWN} → 0 over the
         *         {@link Note#DEFAULT_APPROACH_BEATS} beats before the judgement, exponent 1 (what new
         *         notes, 正常下落 and the game's v1 loader fill in)
         */
        public boolean defaultFall(Ev e) {
            return Math.abs(e.end - judgement) < 1e-4f
                && Math.abs(e.start - (judgement - Note.DEFAULT_APPROACH_BEATS)) < 1e-4f && e.from == SPAWN
                && e.to == 0f && e.exp == 1f;
        }

        /** @return true when the authored movement reaches the judgement; otherwise the note is judged off screen. */
        public boolean coversJudgement() {
            float probe = judgement - Note.APPROACH_PROBE_BEATS;
            Ev best = null;
            for (Ev e : move) if (e.start <= probe && (best == null || e.start >= best.start)) best = e;
            return best != null && probe <= best.end;
        }
    }

    // ================================================================== editing helpers

    public Doc copy() {
        Doc d = new Doc();
        d.title = title;
        d.artist = artist;
        d.illustrator = illustrator;
        d.charter = charter;
        d.level = level;
        d.constant = constant;
        d.iterations = iterations;
        for (Seg s : bpms) d.bpms.add(new Seg(s.beat, s.bpm));
        for (Seg s : flows) d.flows.add(new Seg(s.beat, s.bpm));
        d.offsetMs = offsetMs;
        d.laneCount = laneCount;
        for (DLane l : lanes) d.lanes.add(l.copy());
        d.upper = upper;
        d.lower = lower;
        d.cameraFrame = cameraFrame;
        copyAll(cameraFrameEv, d.cameraFrameEv);
        d.laneScale = laneScale;
        copyAll(laneScaleEv, d.laneScaleEv);
        copyAll(lineOpacityEv, d.lineOpacityEv);
        copyAll(upperEv, d.upperEv);
        copyAll(lowerEv, d.lowerEv);
        d.upperRot = upperRot;
        d.lowerRot = lowerRot;
        copyAll(upperRotEv, d.upperRotEv);
        copyAll(lowerRotEv, d.lowerRotEv);
        for (LNode n : upperNodes) d.upperNodes.add(n.copy());
        for (LNode n : lowerNodes) d.lowerNodes.add(n.copy());
        for (float[] v : vjudge) d.vjudge.add(v.clone());
        for (DNote n : notes) d.notes.add(n.copy(true));
        for (DVeil v : veils) d.veils.add(v.copy(true));
        for (DVeil v : curtains) d.curtains.add(v.copy(true));
        return d;
    }

    public DNote byUid(int uid) {
        for (DNote n : notes) if (n.uid == uid) return n;
        return null;
    }

    public DVeil veilByUid(int uid) {
        for (DVeil v : veils) if (v.uid == uid) return v;
        for (DVeil v : curtains) if (v.uid == uid) return v;
        return null;
    }

    public DLane lane(int id) {
        for (DLane l : lanes) if (l.id == id) return l;
        return null;
    }

    /** Adds lane {@code id} (default width and opacity) if it is missing. */
    public void ensureLane(int id) {
        if (id == 0 || lane(id) != null) return;
        lanes.add(new DLane(id));
        sortLanes();
    }

    public int laneIndex(int id) {
        for (int i = 0; i < lanes.size(); i++) if (lanes.get(i).id == id) return i;
        return -1;
    }

    /** @return the BPM in force at {@code beat}. */
    public float bpmAt(float beat) {
        Seg cur = bpms.get(0);
        for (Seg s : bpms) if (s.beat <= beat) cur = s;
        return cur.bpm;
    }

    public void sortBpms() {
        bpms.sort(Comparator.comparingDouble(s -> s.beat));
    }

    // ================================================================== 流速 BPM (Kelvin 2026-10-15)

    /** @return the flow BPM at {@code beat} ({@link #flows}, or the tempo when there are none). */
    public float flowAt(float beat) {
        if (flows.isEmpty()) return defaultFlow(bpmAt(beat));
        Seg cur = flows.get(0);
        for (Seg s : flows) if (s.beat <= beat) cur = s;
        return cur.bpm;
    }

    /**
     * The flow BPM a song of {@code bpm} falls at unless the chart sets its own (Kelvin 2026-12-22 「170~210范围内的流速
     * bpm就等于其bpm，超过210或者170的就渐进到160和220，类似于双曲线」): itself from 170 to 210, outside a hyperbola that
     * leaves there at the same slope and nears 160 below and 220 above (280 → 218.8, 120 → 161.7), to 0.1.
     */
    public static float defaultFlow(float bpm) {
        if (bpm >= 170f && bpm <= 210f) return bpm;
        float v = bpm > 210f ? 220f - 100f / (bpm - 200f) : 160f + 100f / (180f - bpm);
        return Math.round(v * 10f) / 10f;
    }

    /** @return the default flow BPM of every tempo segment, as {@link #flows} would hold them. */
    private ArrayList<Seg> defaultFlows() {
        ArrayList<Seg> out = new ArrayList<>();
        for (Seg s : bpms) out.add(new Seg(out.isEmpty() ? 0f : s.beat, defaultFlow(s.bpm)));
        return out;
    }

    /** @return true when the default flow BPM is the song's own tempo all the way. */
    private boolean flowIsTempo() {
        for (Seg s : bpms) if (defaultFlow(s.bpm) != s.bpm) return false;
        return true;
    }

    /** @return true when {@link #flows} holds just what the default is. */
    private boolean flowsAreDefault() {
        ArrayList<Seg> d = defaultFlows();
        if (d.size() != flows.size()) return false;
        for (int i = 0; i < d.size(); i++) {
            if (Math.abs(d.get(i).beat - flows.get(i).beat) > 1e-3f
                || Math.abs(d.get(i).bpm - flows.get(i).bpm) > 0.01f) return false;
        }
        return true;
    }

    /**
     * After reading a file: a list that is the default goes (the chart follows the song's tempo again); a chart with
     * falls and no list, written before the default was a curve, gets the speed it falls at as its own, so it does not
     * change when it is opened.
     */
    private void settleFlows() {
        if (!flows.isEmpty()) {
            if (flowsAreDefault()) flows.clear();
            return;
        }
        if (flowIsTempo()) return;
        for (Seg s : bpms) flows.add(new Seg(flows.isEmpty() ? 0f : s.beat, s.bpm));
        linkFalls();
        boolean falls = false;
        for (DNote n : notes) for (Ev e : n.move) falls |= !Float.isNaN(e.flow);
        if (falls) usualIsTwo();
        else flows.clear();
    }

    public void sortFlows() {
        flows.sort(Comparator.comparingDouble(s -> s.beat));
    }

    /** @return milliseconds from beat 0 to {@code beat} on {@link #bpms} (negative before it; CHART_FORMAT §2.1). */
    public double msOf(double beat) {
        double lo = Math.min(0, beat), hi = Math.max(0, beat), sum = 0;
        for (int i = 0; i < bpms.size(); i++) {
            double a = i == 0 ? Double.NEGATIVE_INFINITY : bpms.get(i).beat;
            double b = i + 1 < bpms.size() ? bpms.get(i + 1).beat : Double.POSITIVE_INFINITY;
            double from = Math.max(a, lo), to = Math.min(b, hi);
            if (to > from) sum += (to - from) * 60000.0 / bpms.get(i).bpm;
        }
        return beat >= 0 ? sum : -sum;
    }

    /** @return the beat {@code ms} milliseconds after beat 0 (the inverse of {@link #msOf}). */
    public double beatOf(double ms) {
        for (int i = 0; i < bpms.size(); i++) {
            boolean last = i + 1 == bpms.size();
            double end = last ? Double.POSITIVE_INFINITY : bpms.get(i + 1).beat;
            if (last || ms < msOf(end)) {
                double anchor = i > 0 ? bpms.get(i).beat : last ? 0 : end;
                return anchor + (ms - msOf(anchor)) * bpms.get(i).bpm / 60000.0;
            }
        }
        return 0;
    }

    /** @return the default fall's speed in ref units per song beat at {@code beat}: {@link #APPROACH} per flow beat. */
    public float speed(float beat) {
        return APPROACH * flowAt(beat) / bpmAt(beat);
    }

    /** @return the start beat of a fall of {@code flowBeats} flow beats that ends at {@code judgement}. */
    public float flowStart(float judgement, float flowBeats) {
        return (float) beatOf(msOf(judgement) - flowBeats * 60000.0 / flowAt(judgement));
    }

    /** @return the suggested tail: {@link DNote#tailRate} per flow beat of the duration. */
    public float autoHeight(DNote n) {
        return (float) (n.tailRate * (msOf(n.judgement + n.duration) - msOf(n.judgement))
            * flowAt(n.judgement) / 60000.0);
    }

    /** @return whether {@code n}'s tail is at a suggested length (it then follows duration and flow changes). */
    public boolean autoTail(DNote n) {
        return n.height <= 0f || Math.abs(n.height - n.duration * APPROACH) < 1f
            || (!Float.isNaN(n.autoH) && Math.abs(n.height - n.autoH) < 1f) || Math.abs(n.height - autoHeight(n)) < 1f;
    }

    public void setAutoTail(DNote n) {
        n.height = autoHeight(n);
        n.autoH = n.height;
    }

    /** @return the speed of {@code n}'s fall over {@code beats} beats if it is one even fall onto the line, or NaN. */
    private static float fallRate(DNote n, float beats) {
        Ev e = n.move.size() == 1 ? n.move.get(0) : null;
        return e != null && e.to == 0f && e.from > 0f && e.exp == 1f && beats > 0f ? e.from / beats : Float.NaN;
    }

    /** @return whether {@code n}'s movement is one fall in plain beats that ends on the line at its judgement. */
    private static boolean plainFall(DNote n) {
        Ev e = n.move.size() == 1 ? n.move.get(0) : null;
        return e != null && Float.isNaN(e.flow) && Math.abs(e.end - n.judgement) < 1e-4f && e.to == 0f && e.start < e.end;
    }

    /** @return the speed (ref units per flow beat) most even falls have. */
    private float usualFallRate() {
        java.util.HashMap<Integer, Integer> count = new java.util.HashMap<>();
        int best = 0;
        float rate = APPROACH;
        for (DNote n : notes) {
            float r = n.move.size() == 1 ? fallRate(n, n.move.get(0).flow) : Float.NaN;
            if (Float.isNaN(r)) continue;
            int k = count.merge(Math.round(r), 1, Integer::sum);
            if (k > best) {
                best = k;
                rate = r;
            }
        }
        return Math.abs(rate - APPROACH) < 0.5f ? APPROACH : rate;
    }

    /** @return the flow BPM the chart falls at from beat 0: what {@link #startFlow} would write, or what is written. */
    public float flowNow() {
        return flows.isEmpty() ? Math.round(flowAt(0f) * usualFallRate() / APPROACH * 10f) / 10f : flows.get(0).bpm;
    }

    /**
     * Gives the chart a flow BPM of its own, at the speed it falls at now. The chart's usual fall becomes
     * {@link #SPAWN} in 2 flow beats, whatever it was written as (4 beats at 280 = flow 140: 「流速120应该是120bpm下
     * 两拍1080->0」, Kelvin 2026-12-22); a note faster or slower than the usual keeps that ratio.
     */
    public void startFlow() {
        if (!flows.isEmpty()) return;
        flows.addAll(defaultFlows());
        usualIsTwo();
    }

    /** Counts the falls anew so that the usual one is 2 flow beats; {@link #flows} makes up for it, nothing moves. */
    private void usualIsTwo() {
        float scale = usualFallRate() / APPROACH;
        if (scale == 1f) return;
        for (Seg s : flows) s.bpm = Math.round(s.bpm * scale * 10f) / 10f;
        for (DNote n : notes) {
            for (Ev e : n.move) if (!Float.isNaN(e.flow)) e.flow = tidy(e.flow * scale);
            float r = n.tailRate / scale;
            n.tailRate = Math.abs(r - APPROACH) < 0.5f ? APPROACH : r;
        }
    }

    /** @return {@code beats} without the rounding noise of single precision. */
    private static float tidy(double beats) {
        double r = Math.round(beats * 1000.0) / 1000.0;
        return (float) (Math.abs(beats - r) < 1e-4 ? r : beats);
    }

    /**
     * Turns {@code n}'s single fall, as {@link DNote#approach} just set it, into a flow fall: its number of beats is
     * flow beats from here on.
     */
    public void linkFlow(DNote n) {
        if (n.move.size() != 1) return;
        boolean tail = n.sustained() && autoTail(n);
        Ev e = n.move.get(0);
        e.flow = e.end - e.start;
        e.start = flowStart(n.judgement, e.flow);
        n.tailRate = APPROACH;
        if (tail) setAutoTail(n);
    }

    /**
     * Every single fall that ends on the line at its judgement counts flow beats (Kelvin 2026-12-22 「统一拍数不要了」):
     * one that does not yet (read from a file, timed by hand) gets the number it falls for now, so nothing moves. Its
     * tail follows too when it is at the suggested length or as fast as the fall.
     */
    private void linkFalls() {
        for (DNote n : notes) {
            if (!plainFall(n) || n.move.get(0).locked) continue;
            Ev e = n.move.get(0);
            e.flow = tidy((msOf(n.judgement) - msOf(e.start)) * flowAt(n.judgement) / 60000.0);
            linkTail(n);
        }
    }

    private void linkTail(DNote n) {
        if (!n.sustained() || n.move.isEmpty()) return;
        float was = n.tailRate, own = fallRate(n, n.move.get(0).flow);
        for (float rate : new float[]{was, APPROACH, own}) {
            if (Float.isNaN(rate)) continue;
            n.tailRate = rate;
            if (Math.abs(n.height - autoHeight(n)) < 1f) {
                n.autoH = n.height;
                return;
            }
        }
        n.tailRate = APPROACH;
    }

    // ================================================================== 不跟判定线

    /** Sampling steps of {@link #holdStill} (beats): where the line eases, and where only the note's own fall eases. */
    static final float STILL_STEP = 1f / 64f, STILL_STEP_FALL = 1f / 16f;

    /**
     * 不跟判定线 (Kelvin 2026-11-03): from {@code a} to {@code b} the notes stay where they would be if their line
     * stayed where it is at {@code a}, by rewriting their movement events (the game is not changed). Over that time
     * each note's distance gets the line's offset added back (sky: + (U(t) − U(a)), ground: − (L(t) − L(a))): pieces
     * follow every movement and line event boundary, linear pieces stay one piece, eased ones are cut every
     * {@link #STILL_STEP} beats (1/16 beat where only the fall eases). Events running on past {@code b} are rebuilt
     * unchanged from there. A note on the default fall gets it written out first; the rebuilt events are absolute
     * and not linked to a flow speed. Notes on a 公转 radius or angle are skipped (their place comes from the orbit).
     * @return {changed notes, skipped orbit notes}
     */
    public int[] holdStill(List<DNote> sel, float a, float b) {
        int changed = 0, skipped = 0;
        if (!(b > a)) return new int[]{0, 0};
        for (DNote n : sel) {
            if (n.polar()) {
                skipped++;
                continue;
            }
            boolean wrote = n.move.isEmpty() && !n.noApproach();
            if (wrote) {
                Ev e = new Ev(n.judgement - Note.DEFAULT_APPROACH_BEATS, n.judgement, SPAWN, 0f, 1f);
                n.move.add(e);
            }
            boolean up = n.line == Line.UPPER;
            List<Ev> line = up ? upperEv : lowerEv;
            float base = up ? upper : lower;
            if (stillNote(n, line, base, up ? 1f : -1f, a, b)) changed++;
            else if (wrote) n.move.clear();
        }
        return new int[]{changed, skipped};
    }

    /** One note of {@link #holdStill}. @return whether its movement changed */
    private static boolean stillNote(DNote n, List<Ev> line, float base, float sign, float from, float to) {
        float ref = lineAt(line, base, from);
        // only the part where the line is away from ref is rebuilt; the note's other events stay as they are
        ArrayList<Float> lc = new ArrayList<>();
        lc.add(from);
        lc.add(to);
        for (Ev e : line) {
            lc.add(e.start);
            lc.add(e.end);
        }
        lc.removeIf(t -> t < from || t > to);
        lc.sort(null);
        float a = Float.NaN, b = Float.NaN;
        for (int i = 0; i + 1 < lc.size(); i++) {
            float x0 = lc.get(i), x1 = lc.get(i + 1);
            if (x1 - x0 < 1e-5f) continue;
            Ev le = cover(line, (x0 + x1) * 0.5f);
            boolean away = le == null ? base != ref : le.from != ref || le.to != ref;
            if (!away) continue;
            if (Float.isNaN(a)) a = x0;
            b = x1;
        }
        if (Float.isNaN(a)) return false;
        ArrayList<Ev> old = new ArrayList<>(n.move);
        old.sort(Comparator.comparingDouble(e -> e.start));   // stable, as the game sorts its copy
        float r = b;
        for (boolean grew = true; grew; ) {
            grew = false;
            for (Ev e : old) {
                if (e.start < r && e.end > a && e.end > r) {
                    r = e.end;
                    grew = true;
                }
            }
        }
        ArrayList<Float> cuts = new ArrayList<>();
        cuts.add(a);
        cuts.add(b);
        cuts.add(r);
        for (Ev e : old) {
            cuts.add(e.start);
            cuts.add(e.end);
        }
        for (Ev e : line) {
            cuts.add(e.start);
            cuts.add(e.end);
        }
        final float lo = a, hi = r;
        cuts.removeIf(t -> t < lo || t > hi);
        cuts.sort(null);
        ArrayList<Ev> out = new ArrayList<>();
        boolean touched = false;
        for (int i = 0; i + 1 < cuts.size(); i++) {
            float x0 = cuts.get(i), x1 = cuts.get(i + 1);
            if (x1 - x0 < 1e-5f) continue;
            float mid = (x0 + x1) * 0.5f;
            Ev e = cover(old, mid);
            if (e == null) continue;
            touched = true;
            boolean inside = mid < b;
            Ev le = inside ? cover(line, mid) : null;
            boolean lineFlat = !inside || le == null || le.from == le.to || le.end <= le.start;
            boolean noteFlat = e.exp == 1f || e.from == e.to || e.end <= e.start;
            if (noteFlat && (lineFlat || le.exp == 1f)) {
                out.add(still(e, le, inside, line, base, ref, sign, x0, x1, 1f));
            } else if (lineFlat && (reversed(e.exp) ? Math.abs(x1 - e.end) : Math.abs(x0 - e.start)) < 1e-5f) {
                out.add(still(e, le, inside, line, base, ref, sign, x0, x1, e.exp));
            } else {
                float step = lineFlat || le.exp == 1f ? STILL_STEP_FALL : STILL_STEP;
                int k = Math.max(1, (int) Math.ceil((x1 - x0) / step - 1e-4f));
                for (int j = 0; j < k; j++) {
                    out.add(still(e, le, inside, line, base, ref, sign, x0 + (x1 - x0) * j / k,
                        j == k - 1 ? x1 : x0 + (x1 - x0) * (j + 1) / k, 1f));
                }
            }
        }
        if (!touched) return false;
        n.move.clear();
        for (Ev e : old) {
            if (!(e.start < r && e.end > a)) {
                n.move.add(e);
            } else if (e.start < a) {
                // the part before a keeps its own curve (a reversed one the closest)
                Ev l = new Ev(e.start, a, e.from, e.valueAt(a), e.headEase(a));
                n.move.add(l);
            }
        }
        n.move.addAll(out);
        n.move.sort(Comparator.comparingDouble(e -> e.start));
        return true;
    }

    /** A rebuilt piece of {@link #stillNote} from {@code x0} to {@code x1}: absolute, no flow. */
    private static Ev still(Ev e, Ev le, boolean inside, List<Ev> line, float base, float ref, float sign, float x0,
                            float x1, float exp) {
        return new Ev(x0, x1, e.valueAt(x0) + offset(le, inside, base, ref, sign, x0),
            e.valueAt(x1) + offset(le, inside, base, ref, sign, x1), exp);
    }

    /** @return what {@link #stillNote} adds at {@code t}: the line's move from {@code ref}, signed for the line. */
    private static float offset(Ev le, boolean inside, float base, float ref, float sign, float t) {
        if (!inside) return 0f;
        return sign * ((le != null ? le.valueAt(t) : base) - ref);
    }

    /**
     * @return the event the game evaluates at {@code t} (the last one by start that starts at or before it, as
     *         {@code Events.calculateValue}) when it covers {@code t}, else null (the base value applies)
     */
    private static Ev cover(List<Ev> list, float t) {
        Ev best = null;
        for (Ev e : list) if (e.start <= t && (best == null || e.start >= best.start)) best = e;
        return best != null && t <= best.end ? best : null;
    }

    /** @return the value of a line channel at {@code t}: its covering event's, else {@code base}. */
    static float lineAt(List<Ev> line, float base, float t) {
        Ev e = cover(line, t);
        return e != null ? e.valueAt(t) : base;
    }

    /**
     * Run on every change: each fall ({@link Ev#flow}, {@link #linkFalls}) starts its number of flow beats before
     * its judgement on the current tempo and flow BPM, and a tail still at its suggested length follows.
     * @return how many falls moved
     */
    public int reflow() {
        linkFalls();
        int moved = 0;
        for (DNote n : notes) {
            boolean linked = false;
            for (Ev e : n.move) {
                if (Float.isNaN(e.flow) || e.locked) continue;
                linked = true;
                float a = flowStart(n.judgement, e.flow);
                if (Math.abs(a - e.start) > 2e-4f || Math.abs(e.end - n.judgement) > 1e-4f) {
                    e.start = a;
                    e.end = n.judgement;
                    moved++;
                }
            }
            if (linked && n.sustained() && !Float.isNaN(n.autoH) && Math.abs(n.height - n.autoH) < 1f
                && Math.abs(n.height - autoHeight(n)) >= 0.01f) setAutoTail(n);
        }
        return moved;
    }

    public void sortLanes() {
        lanes.sort(Comparator.comparingInt(l -> l.id));
    }

    /** Sorts notes by judgement (stable), then every event list by start (stable). */
    public void sortAll() {
        notes.sort(Comparator.comparingDouble(n -> n.judgement));
        Comparator<Ev> byStart = Comparator.comparingDouble(e -> e.start);
        for (DNote n : notes) {
            n.move.sort(byStart);
            n.rot.sort(byStart);
            n.offEv.sort(byStart);
            n.widthEv.sort(byStart);
            n.waveEv.sort(byStart);
            n.orbXEv.sort(byStart);
            n.orbYEv.sort(byStart);
            n.orbRadEv.sort(byStart);
            n.orbAngEv.sort(byStart);
            n.alpha.sort(byStart);
            n.heightEv.sort(byStart);
        }
        for (DLane l : lanes) {
            l.widthEv.sort(byStart);
            l.opacityEv.sort(byStart);
            l.upperEv.sort(byStart);
            l.lowerEv.sort(byStart);
        }
        upperEv.sort(byStart);
        lowerEv.sort(byStart);
        cameraFrameEv.sort(byStart);
        laneScaleEv.sort(byStart);
        lineOpacityEv.sort(byStart);
        upperRotEv.sort(byStart);
        lowerRotEv.sort(byStart);
        for (List<LNode> ns : java.util.Arrays.asList(upperNodes, lowerNodes)) {
            ns.sort((a, b) -> Float.compare(a.i, b.i));
            for (LNode n : ns) {
                n.yEv.sort(byStart);
                n.y2Ev.sort(byStart);
            }
        }
        vjudge.sort((a, b) -> Float.compare(a[0], b[0]));
        sortBpms();
        sortLanes();
    }

    /** @return the last beat any note, veil or curtain end or tempo change uses (0 for an empty chart). */
    public float lastBeat() {
        float b = 0f;
        for (DNote n : notes) b = Math.max(b, n.end());
        for (DVeil v : veils) if (Float.isFinite(v.end)) b = Math.max(b, v.end);
        for (List<DVeil> l : java.util.Arrays.asList(veils, curtains)) {
            for (DVeil v : l) if (v.span() != null) b = Math.max(b, v.span()[1]);
        }
        for (Seg s : bpms) b = Math.max(b, s.beat);
        return b;
    }

    // ================================================================== reading

    /** A new chart: 8 lanes −4..−1, 1..4 of width 240, the game's default lines (120 / 1080), camera frame 0. */
    public static Doc blank(String title, String artist, String illustrator, String level, float bpm, float offsetMs) {
        Doc d = new Doc();
        d.title = nz(title);
        d.artist = nz(artist);
        d.illustrator = nz(illustrator);
        d.level = nz(level);
        d.bpms.add(new Seg(0f, bpm > 0f ? bpm : 120f));
        d.offsetMs = offsetMs;
        for (int id = -4; id <= 4; id++) if (id != 0) d.lanes.add(new DLane(id));
        return d;
    }

    /**
     * Reads the editor-only keys the game's loader skips, so {@link #fromChart} cannot see them:
     * which note events are relative to the judgement, the flow falls ({@code "flow"}) and the chart's
     * {@code flowBpmList} / {@code fallBy}. Without a {@code "rel"} key the default fall
     * ({@link DNote#defaultFall}) is relative (Kelvin 2026-10-13 06:28) and every other event absolute;
     * a key in the file ({@code true}, or {@code false} for a default fall made absolute) wins. Notes
     * are matched by type, line, lane and judgement in file order; event lists keep the order the
     * editor wrote them in (sorted by start).
     */
    public static void readRelFlags(Doc d, com.badlogic.gdx.files.FileHandle f) {
        try {
            readRelFlags(d, f.readString("UTF-8"));
        } catch (Exception ignored) {
        }
    }

    /**
     * Reads the editor-only keys from JSON text returned by an assistant, then makes every note event absolute
     * (全部绝对, Kelvin 2026-12-11: 「事件现在全部改为绝对吧」); flow falls keep following the judgement.
     */
    public static void readRelFlags(Doc d, String text) {
        readFlags(d, text);
        d.settleFlows();
        for (DNote n : d.notes) {
            for (List<Ev> list : java.util.Arrays.asList(n.move, n.rot, n.offEv, n.orbXEv, n.orbYEv, n.orbRadEv,
                n.orbAngEv, n.alpha, n.heightEv, n.widthEv, n.waveEv)) {
                for (Ev e : list) if (Float.isNaN(e.flow)) e.rel = false;
            }
        }
    }

    private static void readFlags(Doc d, String text) {
        com.badlogic.gdx.utils.JsonValue root, list;
        try {
            d.iterations = iterationsIn(text);
            if (!text.contains("\"rel\"") && !text.contains("\"flow") && !text.contains("\"fallBy\"")) return;
            root = new com.badlogic.gdx.utils.JsonReader().parse(text);
            list = root.get("notes");
        } catch (Exception e) {
            return;
        }
        // a v6 file and every later one numbers its lanes from the centre line; the notes here carry the game's ids
        com.badlogic.gdx.utils.JsonValue fv = root.get("format");
        boolean v6 = fv != null && ChartFormatV5.centredLanes(fv.asString());
        // v5 keeps them under "editor", v4 at the top
        com.badlogic.gdx.utils.JsonValue ed = root.has("editor") ? root.get("editor") : root;
        boolean flow = "flow".equals(ed.getString("fallBy", ""));
        com.badlogic.gdx.utils.JsonValue fl = ed.get("flowBpmList");
        // without fallBy the file is from 统一拍数 (gone since 2026-12-22), where the list did nothing: not taken up
        if (flow && fl != null && fl.isArray()) {
            for (com.badlogic.gdx.utils.JsonValue v = fl.child; v != null; v = v.next) {
                float b = v.getFloat("beat", Float.NaN), bpm = v.getFloat("bpm", Float.NaN);
                if (Float.isFinite(b) && bpm > 0f && bpm < 10000f) d.flows.add(new Seg(b, bpm));
            }
            d.sortFlows();
            if (!d.flows.isEmpty()) d.flows.get(0).beat = 0f;
        }
        if (list == null) return;
        java.util.HashMap<String, java.util.ArrayDeque<DNote>> byKey = new java.util.HashMap<>();
        for (DNote n : d.notes) {
            byKey.computeIfAbsent(noteKey(n.type.json, n.line.json, !n.inLane() ? 0f
                : Float.isNaN(n.writtenAt) ? d.lanePos(n) : n.writtenAt, n.judgement),
                k -> new java.util.ArrayDeque<>()).add(n);
        }
        for (com.badlogic.gdx.utils.JsonValue v = list.child; v != null; v = v.next) {
            java.util.ArrayDeque<DNote> q = byKey.get(noteKey(v.getString("type", ""), v.getString("line", "lower"),
                v6 ? ChartMapper.laneFromFile(v.getFloat("lane", 0f)) : v.getFloat("lane", 0f),
                v.getFloat("judgement", v.getFloat("beat", Float.NaN))));
            DNote n = q != null ? relNote(q, v) : null;
            if (n == null) continue;
            // v4 names, else v5 (a v5 note without positionEvents falls by default, relative)
            markRel(v.has("MovementEvents") ? v.get("MovementEvents") : v.get("positionEvents"), n.move);
            markRel(v.has("RotationEvents") ? v.get("RotationEvents") : v.get("rotationEvents"), n.rot);
            markRel(v.get("laneEvents"), n.offEv);
            markRel(v.get("orbitXEvents"), n.orbXEv);
            markRel(v.get("orbitYEvents"), n.orbYEv);
            markRel(v.get("orbitRadiusEvents"), n.orbRadEv);
            markRel(v.get("orbitAngleEvents"), n.orbAngEv);
            markRel(v.has("DisappearEvents") ? v.get("DisappearEvents") : v.get("opacityEvents"), n.alpha);
            markRel(v.has("HeightEvents") ? v.get("HeightEvents") : v.get("heightEvents"), n.heightEv);
        }
        for (DNote n : d.notes) {
            boolean linked = false;
            for (Ev e : n.move) linked |= !Float.isNaN(e.flow);
            if (linked) d.linkTail(n);
        }
    }

    private static final java.util.regex.Pattern ITERATIONS =
        java.util.regex.Pattern.compile("\"iterations\"\\s*:\\s*(\\d+)");

    /** @return the chart text's {@code "iterations"} (0 when it has none) */
    public static int iterationsIn(String json) {
        java.util.regex.Matcher m = ITERATIONS.matcher(json);
        try {
            return m.find() ? Integer.parseInt(m.group(1)) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** @return the chart file's {@code "iterations"} (0 when it is missing, unreadable or has none) */
    public static int iterationsIn(com.badlogic.gdx.files.FileHandle f) {
        try {
            return f.exists() ? iterationsIn(f.readString("UTF-8")) : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * @return the doc note that file note {@code v} was read into: in file order, a key on a 浪花 the one nearest
     *         its x.
     */
    private static DNote relNote(java.util.ArrayDeque<DNote> q, com.badlogic.gdx.utils.JsonValue v) {
        boolean on = v.has("on");
        float x = v.getFloat("x", 0f);
        DNote best = null;
        float bestD = Float.MAX_VALUE;
        for (DNote n : q) {
            if ((n.bound != 0) != on) continue;
            if (!on) {
                best = n;
                break;
            }
            float dd = Math.abs((Float.isNaN(n.writtenAt) ? n.seaX : n.writtenAt) - x);
            if (dd < bestD) {
                best = n;
                bestD = dd;
            }
        }
        if (best == null) best = q.peekFirst();
        if (best != null) q.remove(best);
        return best;
    }

    private static String noteKey(String type, String line, float lane, float judgement) {
        // the lane as written: a DRAG's may be a decimal between two lanes
        return type + '|' + line + '|' + Math.round(lane * 1000.0) + '|' + Math.round(judgement * 10000.0);
    }

    private static void markRel(com.badlogic.gdx.utils.JsonValue arr, List<Ev> list) {
        if (arr == null) return;
        int i = 0;
        for (com.badlogic.gdx.utils.JsonValue e = arr.child; e != null && i < list.size(); e = e.next, i++) {
            com.badlogic.gdx.utils.JsonValue r = e.get("rel");
            if (r != null && r.isBoolean()) list.get(i).rel = r.asBoolean();
            com.badlogic.gdx.utils.JsonValue lk = e.get("lock");
            if (lk != null && lk.isBoolean() && lk.asBoolean()) list.get(i).locked = true;
            float fb = e.getFloat("flow", Float.NaN);
            if (fb > 0f && fb < 1000f && !list.get(i).locked) list.get(i).flow = fb;
        }
    }

    /** Copies a chart the game loaded (older files arrive converted to the current format by the game's loader). */
    public static Doc fromChart(Chart c) {
        Doc d = new Doc();
        d.title = nz(c.title());
        d.artist = nz(c.artist());
        d.illustrator = nz(c.illustrator());
        d.charter = nz(c.charter());
        d.level = nz(c.level());
        d.constant = c.chartConstant() != null && !c.chartConstant().trim().isEmpty() ? c.chartConstant().trim() : "1";
        float[] sb = c.bpmListBeats(), sv = c.bpmListValues();
        if (sb != null && sv != null && sb.length > 0) {
            for (int i = 0; i < sb.length && i < sv.length; i++) d.bpms.add(new Seg(sb[i], sv[i]));
        } else {
            d.bpms.add(new Seg(0f, c.bpm()));
        }
        if (d.bpms.size() == 1) d.bpms.get(0).beat = 0f;
        d.offsetMs = c.offsetMs();
        d.laneCount = c.laneLimit();
        for (Lane l : c.lanes()) {
            if (l.implicit()) continue; // filled in by the loader, never written
            DLane x = new DLane(l.id());
            x.width = l.baseWidth();
            x.opacity = l.baseOpacity();
            read(l.widthEvents(), x.widthEv);
            read(l.opacityEvents(), x.opacityEv);
            x.upper = l.baseLift(Line.UPPER);
            x.lower = l.baseLift(Line.LOWER);
            read(l.liftEvents(Line.UPPER), x.upperEv);
            read(l.liftEvents(Line.LOWER), x.lowerEv);
            if (l.inserted()) {
                Events e = l.insert();
                x.insert = new Ev(e.startTime(), e.endTime(), e.initialValue(), x.width, e.exponent());
            }
            if (l.deleted()) {
                Events e = l.deletion();
                x.delete = new Ev(e.startTime(), e.endTime(), e.initialValue(), e.finalValue(), e.exponent());
            }
            d.lanes.add(x);
        }
        if (d.lanes.isEmpty()) for (int id = -4; id <= 4; id++) if (id != 0) d.lanes.add(new DLane(id));
        JudgementLine j = c.lineEvents();
        d.upper = j.upperBase();
        d.lower = j.lowerBase();
        read(j.upperEvents(), d.upperEv);
        read(j.lowerEvents(), d.lowerEv);
        d.cameraFrame = j.cameraFrameBase();
        read(j.cameraFrameEvents(), d.cameraFrameEv);
        d.laneScale = j.laneScaleBase();
        read(j.laneScaleEvents(), d.laneScaleEv);
        read(j.opacityEvents(), d.lineOpacityEv);
        d.upperRot = j.upperAngleBase();
        d.lowerRot = j.lowerAngleBase();
        read(j.upperAngleEvents(), d.upperRotEv);
        read(j.lowerAngleEvents(), d.lowerRotEv);
        nodes(j.nodes(Line.UPPER), d.upperNodes);
        nodes(j.nodes(Line.LOWER), d.lowerNodes);
        float[] vb = c.vJudgeBeats();
        boolean[] vo = c.vJudgeOn();
        if (vb != null && vo != null) {
            for (int i = 0; i < vb.length && i < vo.length; i++) d.vjudge.add(new float[]{vb[i], vo[i] ? 1f : 0f});
        }
        java.util.IdentityHashMap<Note, DNote> made = new java.util.IdentityHashMap<>();
        for (Note n : c.notes()) {
            DNote x = new DNote(n.type(), n.line(), n.laneId(), n.judgement());
            x.duration = n.type() == NoteType.DRAG ? 0f : n.duration();
            if (n.between()) x.frac = n.laneFrac();
            made.put(n, x);
            x.height = n.height();
            x.appearance = n.appearance();
            x.pivotX = n.pivotX();
            x.pivotY = n.pivotY();
            x.waveSpeed = n.waveSpeed();
            x.writtenAt = n.writtenAt();
            read(n.movementEvents(), x.move);
            // a v5 file leaves the default fall out; the editor keeps it as an event, as a v4 file wrote it
            if (c.sourceFormat() >= 5 && x.move.isEmpty() && n.usesDefaultApproach()) {
                x.move.add(new Ev(n.judgement() - Note.DEFAULT_APPROACH_BEATS, n.judgement(), SPAWN, 0f, 1f));
            }
            read(n.rotationEvents(), x.rot);
            read(n.offsetXEvents(), x.offEv);
            read(n.widthEvents(), x.widthEv);
            read(n.waveSpeedEvents(), x.waveEv);
            if (n.orbit() != null) {
                x.orbit = true;
                x.orbitX = n.orbit().x();
                x.orbitY = n.orbit().y();
                read(n.orbit().xEvents(), x.orbXEv);
                read(n.orbit().yEvents(), x.orbYEv);
                x.orbitRadius = n.orbit().radius();
                x.orbitAngle = n.orbit().angle();
                read(n.orbit().radiusEvents(), x.orbRadEv);
                read(n.orbit().angleEvents(), x.orbAngEv);
                x.orbitConflict = n.orbit().conflict();
                x.orbitRigid = n.orbit().rigid();
            }
            x.fake = n.markedFake(); // a bound red 浪花 is drawn only either way; keep only what the file marked
            if (n.spanned()) {
                x.spanX = n.spanX();
                x.spanW = n.spanWidth();
            }
            read(n.disappearEvents(), x.alpha);
            read(n.heightEvents(), x.heightEv);
            for (NoteTrail t : n.trails()) {
                DTrail y = new DTrail();
                y.length = t.length();
                y.density = t.density();
                y.alpha = t.alpha();
                y.fade = t.fade();
                y.level = t.mode() == NoteTrail.Mode.LEVEL;
                y.from = t.hasFrom() ? t.from() : Float.NaN;
                y.to = t.hasTo() ? t.to() : Float.NaN;
                x.trails.add(y);
            }
            readGlitches(n.glitches(), x.glitches);
            readDistortions(n.distortions(), x.distortions);
            d.notes.add(x);
        }
        for (Note n : c.notes()) {                                   // keys bound to a tide: by the tide's uid here
            DNote key = made.get(n), tide = n.sea() != null ? made.get(n.sea().tide()) : null;
            if (key == null || tide == null) continue;
            key.bound = tide.uid;
            key.seaX = n.x();
        }
        for (Veil v : c.veils()) d.veils.add(readVeil(v));
        for (Veil v : c.curtains()) {
            DVeil x = readVeil(v);
            x.blur = v.blur();
            read(v.blurEvents(), x.blurEv);
            x.curtain = true;
            x.spanFromTimes();
            x.had = !x.bare();
            d.curtains.add(x);
        }
        d.sortAll();
        return d;
    }

    /** One veil or curtain of the game's chart as the editor keeps it (a curtain's blur is read by the caller). */
    private static DVeil readVeil(Veil v) {
        DVeil x = new DVeil();
        x.polygon = v.shape() == Veil.Shape.POLYGON;
        x.radius = v.radius();
        if (x.polygon) x.points = v.points();
        x.x = v.baseX();
        x.y = v.baseY();
        x.rotation = v.baseRotation();
        x.opacity = v.baseOpacity();
        x.start = v.hasStart() ? v.startTime() : Float.NaN;
        x.end = v.hasEnd() ? v.endTime() : Float.NaN;
        read(v.xEvents(), x.xEv);
        read(v.yEvents(), x.yEv);
        read(v.rotationEvents(), x.rotEv);
        read(v.opacityEvents(), x.opacityEv);
        readGlitches(v.glitches(), x.glitches);
        readDistortions(v.distortions(), x.distortions);
        read(v.radiusEvents(), x.radiusEv);
        for (int i = 0; i < v.pointCount(); i++) {
            read(v.pointXEvents(i), x.ptEv(i, false));
            read(v.pointYEvents(i), x.ptEv(i, true));
        }
        x.had = !x.bare();
        return x;
    }

    private static void readGlitches(List<NoteGlitch> src, ArrayList<DGlitch> dst) {
        for (NoteGlitch q : src) {
            DGlitch y = new DGlitch();
            y.from = q.hasFrom() ? q.from() : Float.NaN;
            y.to = q.hasTo() ? q.to() : Float.NaN;
            y.intensity = q.intensity();
            y.intensityEnd = q.intensityEnd() != q.intensity() ? q.intensityEnd() : Float.NaN;
            y.exponent = q.exponent();
            y.rate = q.rate();
            y.split = q.split();
            y.slice = q.slice();
            y.flicker = q.flicker();
            dst.add(y);
        }
    }

    private static void readDistortions(List<NoteDistortion> src, ArrayList<DDist> dst) {
        for (NoteDistortion q : src) {
            DDist y = new DDist();
            y.from = q.hasFrom() ? q.from() : Float.NaN;
            y.to = q.hasTo() ? q.to() : Float.NaN;
            y.intensity = q.intensity();
            y.intensityEnd = q.intensityEnd() != q.intensity() ? q.intensityEnd() : Float.NaN;
            y.exponent = q.exponent();
            dst.add(y);
        }
    }

    /** Copies a line's nodes the game loaded, by v6 number. */
    private static void nodes(List<JudgementLine.Node> src, ArrayList<LNode> dst) {
        for (JudgementLine.Node k : src) {
            LNode n = new LNode((k.x - org.kelvinizer.elements.LaneLayout.TILE_CENTRE) / JudgementLine.NODE_STEP);
            n.y = k.y();
            read(k.yEvents(), n.yEv);
            if (k.cut()) {
                n.y2 = k.y2();
                read(k.y2Events(), n.y2Ev);
            }
            dst.add(n);
        }
    }

    private static void read(List<Events> src, ArrayList<Ev> dst) {
        if (src == null) return;
        for (Events e : src) {
            dst.add(new Ev(e.startTime(), e.endTime(), e.initialValue(), e.finalValue(), e.exponent()));
        }
    }

    // ================================================================== writing

    /**
     * The format of {@link #toJson()}: the editor's own text (undo, autosaves, the preview) stays v4, which the
     * game still reads; saving turns it into v5 ({@link Library#writeChart}, Kelvin 2026-10-27).
     */
    public static final int TEXT_FORMAT = 4;

    /** @return the chart as v4 text ({@link #TEXT_FORMAT}, CHART_FORMAT_v4 §11). */
    public String toJson() {
        return toJson(Float.NaN);
    }

    /**
     * @param sentinelBeat when finite, adds an invisible mine at that beat (preview only: it keeps
     *                     the preview engine running past the last real note)
     */
    public String toJson(float sentinelBeat) {
        sortAll();
        StringBuilder b = new StringBuilder(64 + notes.size() * 220);
        b.append("{\n");
        b.append("  \"formatVersion\": ").append(TEXT_FORMAT).append(",\n");
        b.append("  \"iterations\": ").append(iterations).append(",\n");
        kv(b, "title", title);
        kv(b, "artist", artist);
        kv(b, "illustrator", illustrator);
        kv(b, "charter", charter);
        kv(b, "level", level);
        b.append("  \"chartConstant\": ");
        try {
            float cc = Float.parseFloat(constant.trim());
            b.append(Float.isFinite(cc) ? num(cc) : str(constant));
        } catch (NumberFormatException e) {
            b.append(str(constant));
        }
        b.append(",\n");
        b.append("  \"bpm\": ").append(num(bpms.get(0).bpm)).append(",\n");
        if (bpms.size() >= 2) {
            b.append("  \"bpmList\": [");
            for (int i = 0; i < bpms.size(); i++) {
                if (i > 0) b.append(", ");
                b.append("{ \"beat\": ").append(num(bpms.get(i).beat)).append(", \"bpm\": ")
                    .append(num(bpms.get(i).bpm)).append(" }");
            }
            b.append("],\n");
        }
        // the default is written out where it is not the song's tempo: older editors and settleFlows() read it back
        if (!flows.isEmpty() || !flowIsTempo()) {
            ArrayList<Seg> fl = flows.isEmpty() ? defaultFlows() : flows;
            b.append("  \"fallBy\": \"flow\",\n");
            b.append("  \"flowBpmList\": [");
            for (int i = 0; i < fl.size(); i++) {
                if (i > 0) b.append(", ");
                b.append("{ \"beat\": ").append(num(fl.get(i).beat)).append(", \"bpm\": ")
                    .append(num(fl.get(i).bpm)).append(" }");
            }
            b.append("],\n");
        }
        if (offsetMs != 0f && Float.isFinite(offsetMs)) b.append("  \"offsetMs\": ")
            .append(num(offsetMs)).append(",\n");
        if (laneCount > 0) b.append("  \"laneCount\": ").append(laneCount).append(",\n");
        if (!vjudge.isEmpty()) {
            b.append("  \"vjudge\": [");
            for (int i = 0; i < vjudge.size(); i++) {
                b.append(i > 0 ? ", " : "").append("{ \"beat\": ").append(num(vjudge.get(i)[0])).append(", \"on\": ")
                    .append(vjudge.get(i)[1] > 0.5f).append(" }");
            }
            b.append("],\n");
        }
        b.append("  \"lanes\": [\n");
        for (int i = 0; i < lanes.size(); i++) {
            DLane l = lanes.get(i);
            b.append("    { \"id\": ").append(l.id).append(", \"width\": ").append(num(l.width))
                .append(", \"opacity\": ").append(num(l.opacity));
            b.append(", \"widthEvents\": ");
            events(b, l.widthEv, "Width");
            b.append(", \"opacityEvents\": ");
            events(b, l.opacityEv, "Opacity");
            if (l.upper != 0f) b.append(", \"upper\": ").append(num(l.upper));
            if (!l.upperEv.isEmpty()) events(b.append(", \"upperEvents\": "), l.upperEv, "JudgementUp");
            if (l.lower != 0f) b.append(", \"lower\": ").append(num(l.lower));
            if (!l.lowerEv.isEmpty()) events(b.append(", \"lowerEvents\": "), l.lowerEv, "JudgementDown");
            if (l.insert != null) {
                // all five keys, the final width being the lane's width (ChartMapper.write does the same)
                b.append(", \"insert\": { \"startTime\": ").append(num(l.insert.start)).append(", \"endTime\": ")
                    .append(num(l.insert.end)).append(", \"initial\": ").append(num(l.insert.from))
                    .append(", \"final\": ").append(num(l.width)).append(", \"exponent\": ")
                    .append(num(l.insert.exp)).append(" }");
            }
            if (l.delete != null) {
                // all five keys, like ChartMapper.write (§3.7)
                b.append(", \"delete\": { \"startTime\": ").append(num(l.delete.start)).append(", \"endTime\": ")
                    .append(num(l.delete.end)).append(", \"initial\": ").append(num(l.delete.from))
                    .append(", \"final\": ").append(num(l.delete.to)).append(", \"exponent\": ")
                    .append(num(l.delete.exp)).append(" }");
            }
            b.append(i + 1 < lanes.size() ? " },\n" : " }\n");
        }
        b.append("  ],\n");
        b.append("  \"notes\": [\n");
        boolean first = true;
        java.util.HashMap<Integer, Integer> binds = bindIds();
        for (DNote n : notes) {
            if (!first) b.append(",\n");
            first = false;
            note(b, n, binds);
        }
        if (Float.isFinite(sentinelBeat) && !lanes.isEmpty()) {
            if (!first) b.append(",\n");
            b.append("    { \"type\": \"mine\", \"line\": \"lower\", \"lane\": ").append(lanes.get(0).id)
                .append(", \"judgement\": ").append(num(sentinelBeat)).append(", \"appearance\": ")
                .append(num(sentinelBeat)).append(" }");
        }
        b.append("\n  ],\n");
        b.append("  \"LineEvents\": {\n");
        b.append("    \"upperJudgementLine\": ").append(num(upper)).append(", \"lowerJudgementLine\": ")
            .append(num(lower)).append(",\n");
        b.append("    \"upperEvents\": ");
        events(b, upperEv, "JudgementUp");
        b.append(",\n    \"lowerEvents\": ");
        events(b, lowerEv, "JudgementDown");
        if (laneScale != 1f || !laneScaleEv.isEmpty()) {
            b.append(",\n    \"laneScale\": ").append(num(laneScale)).append(",\n    \"laneScaleEvents\": ");
            events(b, laneScaleEv, "LaneScale");
        }
        if (cameraFrame != 0f || !cameraFrameEv.isEmpty()) {
            b.append(",\n    \"cameraFrame\": ").append(num(cameraFrame)).append(",\n    \"cameraFrameEvents\": ");
            events(b, cameraFrameEv, "CameraFrame");
        }
        if (!lineOpacityEv.isEmpty()) {
            b.append(",\n    \"opacityEvents\": ");
            events(b, lineOpacityEv, "Opacity");
        }
        if (upperRot != 0f || !upperRotEv.isEmpty()) {
            b.append(",\n    \"upperRotation\": ").append(num(upperRot)).append(", \"upperRotationEvents\": ");
            events(b, upperRotEv, "Rotation");
        }
        if (lowerRot != 0f || !lowerRotEv.isEmpty()) {
            b.append(",\n    \"lowerRotation\": ").append(num(lowerRot)).append(", \"lowerRotationEvents\": ");
            events(b, lowerRotEv, "Rotation");
        }
        nodes(b, "upperNodes", upperNodes);
        nodes(b, "lowerNodes", lowerNodes);
        b.append("\n  }");
        // only when there are some, after LineEvents (ChartMapper.write does the same)
        if (!veils.isEmpty()) {
            b.append(",\n  \"veils\": [\n");
            for (int i = 0; i < veils.size(); i++) {
                veil(b, veils.get(i));
                b.append(i + 1 < veils.size() ? ",\n" : "\n");
            }
            b.append("  ]");
        }
        if (!curtains.isEmpty()) {
            b.append(",\n  \"curtains\": [\n");
            for (int i = 0; i < curtains.size(); i++) {
                curtain(b, curtains.get(i));
                b.append(i + 1 < curtains.size() ? ",\n" : "\n");
            }
            b.append("  ]");
        }
        b.append("\n}\n");
        return b.toString();
    }

    /** §11.12: the shape, radius or points, the centre; angle, opacity, times and events only when used. */
    /** A curtain: a veil's keys, then its blur when not the default and its blur events when it has some. */
    private void curtain(StringBuilder b, DVeil v) {
        veil(b, v);
        b.setLength(b.length() - 2); // reopen the object veil() closed with " }"
        if (v.blur != Veil.DEFAULT_BLUR) b.append(", \"blur\": ").append(num(v.blur));
        if (!v.blurEv.isEmpty()) events(b.append(", \"blurEvents\": "), v.blurEv, null);
        b.append(" }");
    }

    private void veil(StringBuilder b, DVeil v) {
        b.append("    { \"shape\": \"").append((v.polygon ? Veil.Shape.POLYGON : Veil.Shape.CIRCLE).json)
            .append('"');
        if (v.polygon) {
            b.append(", \"points\": [");
            for (int i = 0; i < v.pointCount(); i++) {
                b.append(i > 0 ? ", [" : "[").append(num(v.points[2 * i])).append(", ")
                    .append(num(v.points[2 * i + 1])).append(']');
            }
            b.append(']');
        } else {
            b.append(", \"radius\": ").append(num(v.radius));
        }
        b.append(", \"x\": ").append(num(v.x)).append(", \"y\": ").append(num(v.y));
        if (v.rotation != 0f) b.append(", \"rotation\": ").append(num(v.rotation));
        if (v.opacity != 1f) b.append(", \"opacity\": ").append(num(v.opacity));
        float[] t = v.curtain ? v.shown() : new float[]{v.start, v.end};         // a curtain's: from its events
        if (Float.isFinite(t[0])) b.append(", \"startTime\": ").append(num(t[0]));
        if (Float.isFinite(t[1])) b.append(", \"endTime\": ").append(num(t[1]));
        // the centre's events have no type of their own (the game writes none either)
        if (!v.xEv.isEmpty()) events(b.append(", \"xEvents\": "), v.xEv, null);
        if (!v.yEv.isEmpty()) events(b.append(", \"yEvents\": "), v.yEv, null);
        if (!v.rotEv.isEmpty()) events(b.append(", \"rotationEvents\": "), v.rotEv, "Rotation");
        if (!v.opacityEv.isEmpty()) events(b.append(", \"opacityEvents\": "), v.opacityEv, "Opacity");
        if (!v.polygon && !v.radiusEv.isEmpty()) events(b.append(", \"radiusEvents\": "), v.radiusEv, null);
        boolean pts = false;
        for (int i = 0; v.polygon && i < v.pointCount(); i++) {
            ArrayList<Ev> px = v.ptEv(i, false), py = v.ptEv(i, true);
            if (px.isEmpty() && py.isEmpty()) continue;
            b.append(pts ? ", " : ", \"pointEvents\": [").append("{ \"point\": ").append(i + 1);
            pts = true;
            if (!px.isEmpty()) events(b.append(", \"xEvents\": "), px, null);
            if (!py.isEmpty()) events(b.append(", \"yEvents\": "), py, null);
            b.append(" }");
        }
        if (pts) b.append(']');
        glitches(b, v.glitches);
        distortions(b, v.distortions);
        b.append(" }");
    }

    /**
     * @return the lane a note is written with: its lane id, or for a key between two lanes ({@link DNote#frac}) the
     *         decimal between that lane's id and the next one's (2.5 = the border of lanes 2 and 3; with lanes −1
     *         and 1 and no lane 0, 0 is the centre line), as the game reads it
     */
    public float lanePos(DNote n) {
        int i = laneIndex(n.lane);
        if (!betweenable(n.type) || n.frac <= 0f || i < 0 || i + 1 >= lanes.size()) return n.lane;
        // to 4 decimals, so −1 + 0.3 × 2 writes −0.4, not −0.39999998
        return Math.round((n.lane + Math.min(1f, n.frac) * (lanes.get(i + 1).id - n.lane)) * 1e4f) / 1e4f;
    }

    /**
     * @return where note {@code n} is without its 轨道 events, in units from the centre line: the lane it is judged in,
     *         its x on a 浪花, or a 浪花's middle
     */
    float home(DNote n) {
        if (n == null) return 0f;
        if (n.type.inLane()) {
            return n.bound != 0 ? n.seaX : EditorScreen.CELL * EditorScreen.posShow(this, n.lane,
                betweenable(n.type) ? n.frac : 0f);
        }
        return n.spanned() ? n.spanX : 0f;
    }

    private static float laneNumber(float units) {
        return (float) (Math.round(units / (double) EditorScreen.CELL * 1e5) / 1e5);
    }

    /** Puts key {@code n} at lane number {@code shown} (−3.5 … 3.5), which lies between the first lane and the last. */
    private void putLane(DNote n, float shown) {
        float pos = EditorScreen.laneRaw(shown);
        int i = 0;
        while (i + 1 < lanes.size() && lanes.get(i + 1).id <= pos + 1e-5f) i++;
        n.lane = lanes.get(i).id;
        n.frac = i + 1 < lanes.size() ? Math.max(0f, (pos - n.lane) / (lanes.get(i + 1).id - n.lane)) : 0f;
    }

    /**
     * A key's lane is the one it is in at its beat (Kelvin 2026-12-25: 「判定时间的时候在第几轨就是在第几轨判定」):
     * moves each key there and counts its 轨道 events from it, as the game does when it reads the chart
     * ({@link LaneCurve}). Nothing moves on screen. A key judged off the lanes goes to the nearest one.
     */
    public void settleLanes() {
        if (lanes.isEmpty()) return;
        Boolean alike = null;
        for (DNote n : notes) {
            if (n.offEv.isEmpty() || n.canSpan()) continue;
            float at = n.laneMove(n.judgement);
            if (Math.abs(at) < 0.02f) continue;
            if (n.fake) {                                       // drawn only: it stays where lanes differ
                if (alike == null) alike = lanesAlike();
                if (!alike) continue;
            }
            float was = home(n);
            if (n.bound != 0) {
                n.seaX += at;
            } else {
                float lo = EditorScreen.laneShow(lanes.get(0).id);
                float hi = EditorScreen.laneShow(lanes.get(lanes.size() - 1).id);
                float to = LaneCurve.tidy(Math.max(lo, Math.min(hi, (was + at) / EditorScreen.CELL)));
                if (Math.abs(to - was / EditorScreen.CELL) < 1e-4f) continue;
                putLane(n, to);
            }
            float by = home(n) - was;
            for (Ev e : n.offEv) {
                e.from -= by;
                e.to -= by;
            }
        }
    }

    /** @return true when every lane is as wide and as high as the others all the time ({@link LaneCurve}). */
    private boolean lanesAlike() {
        if (laneScale != 1f || !laneScaleEv.isEmpty()) return false;
        for (DLane l : lanes) if (!l.plain()) return false;
        return true;
    }

    /** @return true for the types that can be bound to a 浪花 (水滴, 水流, Drag). */
    public static boolean bindable(NoteType t) {
        return t == NoteType.TAP || t == NoteType.HOLD || t == NoteType.DRAG;
    }

    /**
     * @return true for the types that can lie between two lanes ({@link DNote#frac}): 水滴, 水流, Drag and, since
     *         Kelvin 2026-12-04 「水雷和轨道水雷现在也改为无轨，允许放置在分数轨道上」, 水雷 and 轨道水雷
     */
    public static boolean betweenable(NoteType t) {
        return bindable(t) || t == NoteType.MINE;
    }

    /** @return the 浪花 / 潮汐 a key is bound to ({@link DNote#bound}), null for a key in a lane or a tide that is gone */
    public DNote tideOf(DNote n) {
        DNote t = n.bound != 0 && bindable(n.type) ? byUid(n.bound) : null;
        return t != null && carrier(t.type) ? t : null;
    }

    /** @return the keys bound to tide {@code t}, in note order */
    public ArrayList<DNote> boundTo(DNote t) {
        ArrayList<DNote> out = new ArrayList<>();
        for (DNote n : notes) if (n.bound == t.uid && bindable(n.type)) out.add(n);
        return out;
    }

    /** Takes a key off its tide: back into the lane under its x. */
    public void unbind(DNote n) {
        if (n.bound == 0) return;
        n.bound = 0;
        n.frac = 0f;
        if (lanes.isEmpty()) return;
        int i = (int) Math.floor((n.seaX + 960f) / 1920f * lanes.size());
        n.lane = lanes.get(Math.max(0, Math.min(lanes.size() - 1, i))).id;
    }

    /** Unbinds every key whose tide is gone or is no 浪花 any more, or that is itself no 水滴, 水流 or Drag. */
    /**
     * @return true for the types keys can be bound to: a 浪花 / 潮汐, and the red ones (浪花水雷 / 潮汐水雷), which
     *         with keys bound are no mines but lines whose keys are judged strictly (Kelvin 2026-11-28:
     *         「红色浪花是强制严判判定线」)
     */
    public static boolean carrier(NoteType t) {
        return t == NoteType.UNIVERSAL || t == NoteType.TIDE_MINE;
    }

    public void cleanBindings() {
        java.util.HashSet<Integer> tides = null;
        for (DNote n : notes) {
            if (n.bound == 0) continue;
            if (tides == null) {
                tides = new java.util.HashSet<>();
                for (DNote t : notes) if (carrier(t.type)) tides.add(t.uid);
            }
            if (!bindable(n.type) || !tides.contains(n.bound)) unbind(n);
        }
    }

    /**
     * @return the binding ids of this text: for each 浪花 that keys are bound to, its uid → 1, 2, … in note order (the
     *         file's {@code "bind"} on the tide and {@code "on"} on its keys)
     */
    private java.util.HashMap<Integer, Integer> bindIds() {
        java.util.HashMap<Integer, Integer> ids = new java.util.HashMap<>();
        java.util.HashSet<Integer> used = null;
        for (DNote n : notes) {
            if (n.bound == 0 || !bindable(n.type)) continue;
            if (used == null) used = new java.util.HashSet<>();
            used.add(n.bound);
        }
        if (used == null) return ids;
        for (DNote n : notes) {
            if (carrier(n.type) && used.contains(n.uid)) ids.put(n.uid, ids.size() + 1);
        }
        return ids;
    }

    private void note(StringBuilder b, DNote n, java.util.HashMap<Integer, Integer> binds) {
        b.append("    { \"type\": \"").append(n.type.json).append("\", \"line\": \"").append(n.line.json).append('"');
        Integer on = n.bound != 0 && bindable(n.type) ? binds.get(n.bound) : null;
        Integer own = carrier(n.type) ? binds.get(n.uid) : null;
        if (on != null) b.append(", \"x\": ").append(num(n.seaX)).append(", \"on\": ").append(on);
        else if (n.type.inLane()) b.append(", \"lane\": ").append(num(lanePos(n)));
        if (own != null) b.append(", \"bind\": ").append(own);
        // a length curve or 轨道 events give a 浪花 across the window a length (the game slides only a 浪花 with one,
        // game 8.16): the default, two screens
        boolean span = n.spanned() || n.canSpan() && (!n.widthEv.isEmpty() || !n.offEv.isEmpty());
        if (span) b.append(", \"x\": ").append(num(n.spanX)).append(", \"width\": ")
            .append(num(n.spanned() ? n.spanW : DNote.DEFAULT_SPAN));
        b.append(", \"judgement\": ").append(num(n.judgement));
        boolean sus = n.sustained();
        if (sus) {
            b.append(", \"duration\": ").append(num(Math.max(0f, n.duration)));
            b.append(", \"height\": ").append(num(Math.max(0f, n.height)));
        }
        b.append(", \"appearance\": ").append(num(appearanceOf(n)));
        // two finite numbers, only when not the origin (ChartMapper.write does the same)
        if (n.pivotX != 0f || n.pivotY != 0f) b.append(", \"pivot\": [").append(num(n.pivotX)).append(", ")
            .append(num(n.pivotY)).append(']');
        // only on a TIDE, a TIDE STREAM or their mines and only when moving (ChartFormatV5 does the same)
        if (!n.inLane() && n.waveSpeed != 0f) b.append(", \"waveSpeed\": ").append(num(n.waveSpeed));
        b.append(", \"MovementEvents\": ");
        events(b, n.move, "Movement", n);
        b.append(", \"RotationEvents\": ");
        events(b, n.rot, "Rotation");
        if (n.slides() && !n.offEv.isEmpty()) {
            float home = home(n);                               // real lane numbers (CHART_FORMAT §3)
            ArrayList<Ev> at = new ArrayList<>();
            for (Ev e : n.offEv) {
                Ev x = e.copy();
                x.from = laneNumber(e.from + home);
                x.to = laneNumber(e.to + home);
                at.add(x);
            }
            events(b.append(", \"laneEvents\": "), at, "Lane");
        }
        if (span && !n.widthEv.isEmpty()) events(b.append(", \"widthEvents\": "), n.widthEv, "Width");
        if (!n.inLane() && !n.waveEv.isEmpty()) events(b.append(", \"waveSpeedEvents\": "), n.waveEv, "WaveSpeed");
        // the orbit replaces the pivot; its moves only with it (ChartFormatV5 does the same)
        if (n.inLane() && n.orbit) {
            b.append(", \"orbit\": [").append(num(n.orbitX)).append(", ").append(num(n.orbitY)).append(']');
            if (!n.orbXEv.isEmpty()) events(b.append(", \"orbitXEvents\": "), n.orbXEv, "OrbitX");
            if (!n.orbYEv.isEmpty()) events(b.append(", \"orbitYEvents\": "), n.orbYEv, "OrbitY");
            if (!Float.isNaN(n.orbitRadius)) b.append(", \"orbitRadius\": ").append(num(n.orbitRadius));
            if (!n.orbRadEv.isEmpty()) events(b.append(", \"orbitRadiusEvents\": "), n.orbRadEv, "OrbitRadius");
            if (!Float.isNaN(n.orbitAngle)) b.append(", \"orbitAngle\": ").append(num(n.orbitAngle));
            if (!n.orbAngEv.isEmpty()) events(b.append(", \"orbitAngleEvents\": "), n.orbAngEv, "OrbitAngle");
            if (n.orbitConflict != NoteOrbit.CONFLICT_UNSET) b.append(", \"orbitConflict\": \"")
                .append(n.orbitConflict == NoteOrbit.CONFLICT_ORBIT ? "orbit" : "move").append('"');
            if (n.orbitRigid) b.append(", \"orbitRigid\": true");
        }
        if (n.fake && n.canFake()) b.append(", \"fake\": true");
        b.append(", \"DisappearEvents\": ");
        events(b, n.alpha, "Opacity");
        if (sus && !n.heightEv.isEmpty()) {
            b.append(", \"HeightEvents\": ");
            events(b, n.heightEv, "Height");
        }
        // one segment is written as an object, several as an array (ChartMapper.write does the same)
        ArrayList<DTrail> tr = new ArrayList<>();
        for (DTrail t : n.trails) if (NoteTrail.copyCount(t.length, t.density) > 0) tr.add(t);
        if (!tr.isEmpty()) {
            b.append(", \"trail\": ").append(tr.size() > 1 ? "[ " : "");
            for (int i = 0; i < tr.size(); i++) {
                DTrail t = tr.get(i);
                b.append(i > 0 ? ", " : "").append("{ \"length\": ").append(num(t.length)).append(", \"density\": ")
                    .append(num(t.density)).append(", \"alpha\": ").append(num(t.alpha)).append(", \"fade\": ")
                    .append(num(t.fade)).append(", \"mode\": \"").append(t.level ? "level" : "path").append('"');
                if (Float.isFinite(t.from)) b.append(", \"from\": ").append(num(t.from));
                if (Float.isFinite(t.to)) b.append(", \"to\": ").append(num(t.to));
                b.append(" }");
            }
            b.append(tr.size() > 1 ? " ]" : "");
        }
        glitches(b, n.glitches);
        distortions(b, n.distortions);
        b.append(" }");
    }

    /** Glitch segments: none, one object or an array, sorted by start like the game keeps them (§6.9). */
    private static void glitches(StringBuilder b, List<DGlitch> list) {
        if (list.isEmpty()) return;
        ArrayList<DGlitch> gl = new ArrayList<>(list);
        gl.sort((p, q) -> Float.compare(fromKey(p.from), fromKey(q.from)));
        b.append(", \"glitch\": ").append(gl.size() > 1 ? "[ " : "");
        for (int i = 0; i < gl.size(); i++) {
            DGlitch x = gl.get(i);
            b.append(i > 0 ? ", { " : "{ ");
            segHead(b, x.from, x.to, x.intensity, x.intensityEnd, x.exponent);
            b.append(", \"rate\": ").append(num(x.rate)).append(", \"split\": ").append(num(x.split))
                .append(", \"slice\": ").append(num(x.slice)).append(", \"flicker\": ")
                .append(num(x.flicker)).append(" }");
        }
        b.append(gl.size() > 1 ? " ]" : "");
    }

    /** Distortion segments, written like glitches (§6.11). */
    private static void distortions(StringBuilder b, List<DDist> list) {
        if (list.isEmpty()) return;
        ArrayList<DDist> dl = new ArrayList<>(list);
        dl.sort((p, q) -> Float.compare(fromKey(p.from), fromKey(q.from)));
        b.append(", \"distortion\": ").append(dl.size() > 1 ? "[ " : "");
        for (int i = 0; i < dl.size(); i++) {
            DDist x = dl.get(i);
            b.append(i > 0 ? ", { " : "{ ");
            segHead(b, x.from, x.to, x.intensity, x.intensityEnd, x.exponent);
            b.append(" }");
        }
        b.append(dl.size() > 1 ? " ]" : "");
    }

    /** The keys glitch and distortion segments share: from / to only when bounded, the ramp only when used. */
    private static void segHead(StringBuilder b, float from, float to, float i0, float i1, float exp) {
        if (Float.isFinite(from)) b.append("\"from\": ").append(num(from)).append(", ");
        if (Float.isFinite(to)) b.append("\"to\": ").append(num(to)).append(", ");
        b.append("\"intensity\": ").append(num(i0));
        if (!Float.isNaN(i1) && i1 != i0) b.append(", \"intensityEnd\": ").append(num(i1));
        if (exp != 1f) b.append(", \"exponent\": ").append(num(exp));
    }

    /** @return the sort key of a segment start: unbounded (NaN) first. */
    static float fromKey(float from) {
        return Float.isNaN(from) ? Float.NEGATIVE_INFINITY : from;
    }

    /** §11.4: the earliest event start; a note without events keeps what it had (§9 no-approach notes). */
    private static float appearanceOf(DNote n) {
        float a = Float.POSITIVE_INFINITY;
        for (Ev e : n.move) a = Math.min(a, e.start);
        for (Ev e : n.rot) a = Math.min(a, e.start);
        for (Ev e : n.alpha) a = Math.min(a, e.start);
        if (a != Float.POSITIVE_INFINITY && !n.move.isEmpty()) return a;
        if (Float.isFinite(n.appearance)) return n.appearance;
        return a != Float.POSITIVE_INFINITY ? Math.min(a, n.judgement - Note.DEFAULT_APPROACH_BEATS)
            : n.judgement - Note.DEFAULT_APPROACH_BEATS;
    }

    private void events(StringBuilder b, List<Ev> list, String type) {
        events(b, list, type, null);
    }

    /** Writes an event list; {@code fallOf} (movement only) marks its absolute default falls {@code "rel": false}. */
    private void events(StringBuilder b, List<Ev> list, String type, DNote fallOf) {
        // on the song's own tempo a single fall is not marked: read back, it is the same fall (linkFalls)
        boolean plain = fallOf != null && flows.isEmpty() && flowIsTempo() && list.size() == 1 && list.get(0).to == 0f
            && Math.abs(list.get(0).end - fallOf.judgement) < 1e-4f;
        if (list.isEmpty()) {
            b.append("[]");
            return;
        }
        b.append('[');
        for (int i = 0; i < list.size(); i++) {
            Ev e = list.get(i);
            if (i > 0) b.append(", ");
            b.append(type != null ? "{ \"type\": \"" + type + "\", " : "{ ").append("\"startTime\": ")
                .append(num(e.start)).append(", \"endTime\": ").append(num(e.end))
                .append(", \"initial\": ").append(num(e.from)).append(", \"final\": ").append(num(e.to))
                .append(", \"exponent\": ").append(num(e.exp));
            if (e.rel) b.append(", \"rel\": true");
            else if (fallOf != null && fallOf.defaultFall(e)) b.append(", \"rel\": false");
            if (Float.isFinite(e.flow) && !plain) b.append(", \"flow\": ").append(num(e.flow));
            if (e.locked) b.append(", \"lock\": true");
            b.append(" }");
        }
        b.append(']');
    }

    /** @return true when nodes leave a line straight: none, or all at 0 without events or breaks. */
    public static boolean straight(List<LNode> ns) {
        for (LNode n : ns) if (n.y != 0f || !n.yEv.isEmpty() || n.cut()) return false;
        return true;
    }

    /**
     * Writes a line's nodes as v5 writes them ({@code i}, {@code y}, {@code yEvents}, {@code y2}, {@code y2Events}, the
     * events as {@code beats} / {@code values} / {@code ease}); the game's v4 reader takes them the same way.
     */
    private static void nodes(StringBuilder b, String key, List<LNode> ns) {
        if (straight(ns)) return;
        b.append(",\n    \"").append(key).append("\": [");
        for (int k = 0; k < ns.size(); k++) {
            LNode n = ns.get(k);
            b.append(k > 0 ? ",\n      " : "\n      ").append("{ \"i\": ").append(num(n.i)).append(", \"y\": ")
                .append(num(n.y));
            v5(b.append(", \"yEvents\": "), n.yEv);
            if (n.cut()) v5(b.append(", \"y2\": ").append(num(n.y2)).append(", \"y2Events\": "), n.y2Ev);
            b.append(" }");
        }
        b.append("\n    ]");
    }

    private static void v5(StringBuilder b, List<Ev> list) {
        b.append('[');
        for (int k = 0; k < list.size(); k++) {
            Ev e = list.get(k);
            b.append(k > 0 ? ", " : "").append("{ \"beats\": [").append(num(e.start)).append(", ").append(num(e.end))
                .append("], \"values\": [").append(num(e.from)).append(", ").append(num(e.to))
                .append("], \"ease\": ").append(num(e.exp)).append(" }");
        }
        b.append(']');
    }

    private static void kv(StringBuilder b, String key, String value) {
        b.append("  \"").append(key).append("\": ").append(str(value)).append(",\n");
    }

    /** @return a finite float as short JSON text that reads back to the same float. */
    public static String num(float f) {
        if (!Float.isFinite(f)) f = 0f;
        if (f == Math.rint(f) && Math.abs(f) < 1e9f) return Long.toString((long) f);
        return Float.toString(f);
    }

    public static String str(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    static void copyAll(List<Ev> src, List<Ev> dst) {
        for (Ev e : src) dst.add(e.copy());
    }

    private static void shiftAll(List<Ev> list, float db, boolean all) {
        for (Ev e : list) {
            if (e.locked && !all) continue;
            e.start += db;
            e.end += db;
        }
    }

    private static String nz(String s) {
        return s != null ? s : "";
    }
}
