package org.kelvinizer.charter;

import com.badlogic.gdx.graphics.Color;
import org.kelvinizer.elements.NoteDistortion;
import org.kelvinizer.elements.NoteType;

import java.util.ArrayList;
import java.util.List;

/**
 * 判定线和事件通道（新制谱器，Kelvin 2026-12-10）：音符区和事件区看的「线」是天线、地线或者一根浪花（用它的 uid），
 * 每条线有自己的几个事件通道：天线 / 地线 = 高度、倾斜、透明（透明全场共用），浪花 = 位置、轨道、旋转、透明（和
 * 关键帧一样）；垂判、全局缩放、镜头全场共用，在底部时间轴各占一排，属性栏「场地」页改（Kelvin 2026-12-10）。
 * 事件区上面一排按钮（Kelvin 2026-12-11：「可以勾选查看哪些轨道，这些轨道的轨迹同步显示在这三个事件栏里」）：
 * 勾上的轨道（{@link #view}）在「高度」列里各画一条自己的轨迹；K 和调线改的是 {@link #lane}（母线或最后勾上 / 点过的
 * 那条轨道），改轨道时改的是这条轨道自己那一段线离母线多远（往屏幕中间为正，天线往下、地线往上：Kelvin 2026-12-26「天线的
 * 50%应该是也在屏幕中间」；文件里照旧往上为正）。数值显示成屏幕的百分比（反馈：
 * 「1正好是整个屏幕的长度」「可以把数值改为100」），文件里照旧存参考单位。
 *
 * 水帘和漩涡（Kelvin 2026-12-27：「仿照母线/不同的分轨判定线那种类型，有一个原点+每个顶点相对于原点的坐标，每次最多只能显示两个
 * 顶点」）：线码就是它的 uid，通道从 {@link #VEIL} 起；{@link #points} 是正在看的顶点，空着 = 原点。
 *
 * <p>The lines the note and event areas show (天线, 地线 or a 浪花 by uid) and their event channels. The lanes ticked in
 * the event area's row ({@link #view}) each draw their track in the 高度 column; K and 调线 act on {@link #lane}
 * (the shared line, or the lane last ticked or clicked), on a lane as how far its own stretch is from the shared line, shown positive
 * towards the middle of the screen on both lines (the file keeps up positive).
 * A 水帘 or 漩涡 is a line too, by its uid, with channels of its own from {@link #VEIL} on: its 原点's, or x and y of
 * the one or two {@link #points} looked at.
 * Heights show as a percentage of the 1200-high screen and x as one of its 1920 width; the file keeps reference units.
 */
final class Chan {
    /** Line codes; a positive code is a 浪花's uid. */
    static final int LINE_UP = -1, LINE_LOW = -2;
    /** Channel kinds: the field's, then a 浪花's (the {@link Keyframes} channels + 10). */
    static final int UP = 0, LOW = 1, ROT_UP = 2, ROT_LOW = 3, ALPHA = 4, CAM = 5, SCALE = 6, VJ = 7,
        LIFT_UP = 8, LIFT_LOW = 9, POS = 10, OFF = 11, ROT = 12, NALPHA = 13, HEIGHT = POS + Keyframes.HEIGHT;
    /** A key's 公转角度 events, shown in the 角度 column's place on a phone (Kelvin 2026-12-19). */
    static final int ORBA = POS + Keyframes.ORBA;
    /** A key's 残影 (its opacity), 故障 and 扭曲 (their strength) as event columns ({@link FxEvents}). */
    static final int FX_TRAIL = POS + Keyframes.FX, FX_GLITCH = FX_TRAIL + 1, FX_DIST = FX_TRAIL + 2;
    /** A 浪花's 长度 and 波动速度 as event columns (Kelvin 2026-12-20). */
    static final int WIDTH = POS + Keyframes.WIDTH, WAVE = POS + Keyframes.WAVE;
    /** {@link #lane} while the 天线 / 地线 groups show the shared line itself (母线). */
    static final int NO_LANE = Integer.MIN_VALUE;
    /** The lane whose own stretch of line K and 调线 act on, or {@link #NO_LANE} for the shared line (母线). */
    static int lane = NO_LANE;
    /** Lanes ticked in the event area's row, in the order ticked: each draws its track in the 高度 column. */
    static final ArrayList<Integer> view = new ArrayList<>();
    /** A ticked lane's track colour, by the lane's place among the chart's lanes. */
    private static final Color[] LANE_INK = {Gfx.c(0xFF8A65), Gfx.c(0xFFCA28), Gfx.c(0xC6FF00), Gfx.c(0x69F0AE),
        Gfx.c(0xB388FF), Gfx.c(0xFF80AB), Gfx.c(0xFFAB40), Gfx.c(0xEA80FC)};
    /**
     * A 水帘 or 漩涡's channels: its centre, a circle's radius, 透明, 故障, 扭曲, 角度 (a polygon) and 模糊 (a 水帘); from
     * {@link #V_PT} on x and y of each point about the centre.
     */
    static final int VEIL = 100, V_X = 100, V_Y = 101, V_RADIUS = 102, V_ALPHA = 103, V_GLITCH = 104, V_DIST = 105,
        V_ROT = 106, V_BLUR = 107, V_PT = 110;
    /** The polygon's points (from 0) whose columns show, in the order picked, two at most; empty = the 原点's. */
    static final ArrayList<Integer> points = new ArrayList<>();
    /** 角度 and 模糊 columns switched on or off by hand; left alone they show when they have events. */
    static Boolean rotShown, blurShown;
    /** A circle's columns, lit ones in the order lit: three at most, as a key's (Kelvin 2026-12-27). */
    static final ArrayList<Integer> circle = new ArrayList<>(java.util.Arrays.asList(V_X, V_Y, V_RADIUS));
    /** The most of a circle's columns side by side. */
    private static final int CIRCLE_MAX = 3;
    private static final int[] UPPER = {UP, ROT_UP, ALPHA}, LOWER = {LOW, ROT_LOW, ALPHA},
        UPPER_LANE = {LIFT_UP, ROT_UP, ALPHA}, LOWER_LANE = {LIFT_LOW, ROT_LOW, ALPHA},
        TIDE = {POS, OFF, ROT, NALPHA}, NONE = {}, TIDE_H = {POS, OFF, ROT, NALPHA, HEIGHT};
    /** A 浪花's own columns after its others: 长度 and 波速 (Kelvin 2026-12-20). */
    private static final int[] SHAPE = {WIDTH, WAVE};
    static final Color VJ_INK = Gfx.c(0xFF6FAE), DRAG = Gfx.c(0xFFE58A);

    private Chan() {
    }

    /** @return true for a 浪花 or 潮汐 (or their mines), which can carry bound keys. */
    static boolean tide(Doc.DNote n) {
        return n != null && (n.type == NoteType.UNIVERSAL || n.type == NoteType.TIDE_MINE);
    }

    /**
     * @return the channels line {@code code} shows, none for a note that is gone: a 浪花's, or a selected key's
     *         (Kelvin 2026-12-11 「选中一个按键，同样有位置，透明度和角度三个选项，和判定线一样的信息」): 位置, 轨道,
     *         角度, 透明, plus 尾长 (a note with a length)
     */
    static int[] kinds(Doc d, int code) {
        if (code == LINE_UP) return lane(d) != null ? UPPER_LANE : UPPER;
        if (code == LINE_LOW) return lane(d) != null ? LOWER_LANE : LOWER;
        Doc.DVeil v = veil(d, code);
        if (v != null) return veilKinds(v);
        Doc.DNote t = d.byUid(code);
        if (t == null) return NONE;
        int[] k = t.sustained() ? TIDE_H : TIDE;
        if (!tide(t)) return k;
        int[] all = java.util.Arrays.copyOf(k, k.length + SHAPE.length);
        System.arraycopy(SHAPE, 0, all, k.length, SHAPE.length);
        return all;
    }

    /** @return the 水帘 or 漩涡 line {@code code} stands for, else null. */
    static Doc.DVeil veil(Doc d, int code) {
        return code > 0 ? d.veilByUid(code) : null;
    }

    /** @return true for a channel of a 水帘 or 漩涡. */
    static boolean ofVeil(int kind) {
        return kind >= VEIL;
    }

    /** @return the channels {@code v} can have besides its points', in the order shown. */
    static int[] veilAll(Doc.DVeil v) {
        if (v.polygon) {
            return v.curtain ? new int[]{V_X, V_Y, V_ALPHA, V_GLITCH, V_DIST, V_ROT, V_BLUR}
                : new int[]{V_X, V_Y, V_ALPHA, V_GLITCH, V_DIST, V_ROT};
        }
        return v.curtain ? new int[]{V_X, V_Y, V_RADIUS, V_ALPHA, V_GLITCH, V_DIST, V_BLUR}
            : new int[]{V_X, V_Y, V_RADIUS, V_ALPHA, V_GLITCH, V_DIST};
    }

    /** @return true when {@code v}'s channel {@code kind} has a column now (no point being looked at). */
    static boolean lit(Doc.DVeil v, int kind) {
        if (!v.polygon) return circle.contains(kind);
        if (kind == V_ROT) return rotShown != null ? rotShown : !v.rotEv.isEmpty();
        return kind != V_BLUR || (blurShown != null ? blurShown : !v.blurEv.isEmpty());
    }

    private static int[] veilKinds(Doc.DVeil v) {
        points.removeIf(i -> !v.polygon || i >= v.pointCount());
        int[] out = new int[8];
        int c = 0;
        if (!points.isEmpty()) {
            ArrayList<Integer> order = new ArrayList<>(points);
            order.sort(Integer::compare);
            for (int i : order) {
                out[c++] = V_PT + 2 * i;
                out[c++] = V_PT + 2 * i + 1;
            }
        } else {
            for (int k : veilAll(v)) if (lit(v, k)) out[c++] = k;
        }
        return java.util.Arrays.copyOf(out, c);
    }

    /** Another 水帘 or 漩涡 is picked: its 原点 first, 角度 and 模糊 as its events have it. */
    static void veilReset() {
        points.clear();
        rotShown = blurShown = null;
    }

    /** Looks at point {@code i} too (the older of two goes), or with {@code toggle} no longer when it already is. */
    static void point(int i, boolean toggle) {
        if (points.contains(i)) {
            if (toggle) points.remove(Integer.valueOf(i));
            return;
        }
        if (points.size() >= 2) points.remove(0);
        points.add(i);
    }

    /** A press on a column's button of {@code v}: a circle's three at most, the oldest goes, one stays. */
    static void light(Doc.DVeil v, int kind) {
        boolean on = lit(v, kind);
        if (v.polygon) {
            if (kind == V_ROT) rotShown = !on;
            else if (kind == V_BLUR) blurShown = !on;
        } else if (!on) {
            if (circle.size() >= CIRCLE_MAX) circle.remove(0);
            circle.add(kind);
        } else if (circle.size() > 1) {
            circle.remove(Integer.valueOf(kind));
        }
    }

    /** @return point {@code i}'s colour, in its columns and in the preview. */
    static Color pointColor(int i) {
        return LANE_INK[i % LANE_INK.length];
    }

    /** @return the picked lane ({@link #lane}) when the chart has it, else null (the shared line). */
    static Doc.DLane lane(Doc d) {
        return lane == NO_LANE ? null : d.lane(lane);
    }

    /**
     * A click on lane {@code id}'s button: ticks it and acts on it, or unticks it (then the lane ticked before it, else
     * 母线, is acted on). With {@code only} (Ctrl / Shift) a ticked lane is just acted on, not unticked.
     */
    static void tick(int id, boolean only) {
        if (!view.contains(id)) {
            view.add(id);
            lane = id;
        } else if (only) {
            lane = id;
        } else {
            view.remove(Integer.valueOf(id));
            if (lane == id) lane = view.isEmpty() ? NO_LANE : view.get(view.size() - 1);
        }
    }

    /** @return lane {@code id}'s track colour. */
    static Color laneColor(Doc d, int id) {
        int at = 0;
        for (Doc.DLane l : d.lanes) if (l.id < id) at++;
        return LANE_INK[at % LANE_INK.length];
    }

    /** @return true for a lane's own stretch of 天线 / 地线 ({@link #lane}). */
    static boolean lift(int kind) {
        return kind == LIFT_UP || kind == LIFT_LOW;
    }

    /** @return true for the channels that are not a note's: the field's (lines, camera, scale, 垂判) and a 水帘's. */
    static boolean field(int kind) {
        return kind < POS || ofVeil(kind);
    }

    /** @return the column's short name. */
    static String name(int kind) {
        if (kind >= V_PT) return (kind - V_PT) / 2 + 1 + ((kind - V_PT) % 2 == 0 ? " · x" : " · y");
        switch (kind) {
            case V_X: return "位置 x";
            case V_Y: return "位置 y";
            case V_RADIUS: return "半径";
            case V_ALPHA: return "透明";
            case V_GLITCH: return "故障";
            case V_DIST: return "扭曲";
            case V_ROT: return "角度";
            case V_BLUR: return "模糊";
            case UP: case LOW: case LIFT_UP: case LIFT_LOW: return "高度";
            case ROT_UP: case ROT_LOW: return "倾斜";
            case ROT: return "角度";
            case ORBA: return "公转角度";
            case FX_TRAIL: return "残影";
            case FX_GLITCH: return "故障";
            case FX_DIST: return "扭曲";
            case WIDTH: return "长度";
            case WAVE: return "波速";
            case ALPHA: case NALPHA: return "透明";
            case HEIGHT: return "尾长";
            case CAM: return "镜头";
            case SCALE: return "缩放";
            case VJ: return "垂判";
            case POS: return "位置";
            default: return "轨道";
        }
    }

    /** @return the channel's name in the event card. */
    static String longName(int kind) {
        if (kind >= V_PT) {
            return "顶点 " + ((kind - V_PT) / 2 + 1) + ((kind - V_PT) % 2 == 0 ? " 离原点（往右为正）" : " 离原点（往上为正）");
        }
        switch (kind) {
            case V_X: return "位置 x（屏幕左边 = 0）";
            case V_Y: return "位置 y（屏幕底边 = 0）";
            case V_RADIUS: return "半径（按屏幕宽度）";
            case V_ALPHA: return "透明度";
            case V_GLITCH: return "故障强度";
            case V_DIST: return "扭曲强度（没有事件时 100%）";
            case V_ROT: return "角度（度，逆时针）";
            case V_BLUR: return "模糊程度（0 到 64）";
            case UP: case LOW: return "高度";
            case ROT_UP: case ROT_LOW: return "倾斜（度，逆时针）";
            case ALPHA: return "判定线透明度（两条线一起）";
            case CAM: return "镜头平移（全场）";
            case SCALE: return "全局缩放（全场）";
            case VJ: return "垂判 / 无垂判（全场）";
            case LIFT_UP: case LIFT_LOW: return "轨道 " + EditorScreen.laneName(lane) + " 这一段离母线多远（"
                + (kind == LIFT_UP ? "往下" : "往上") + "为正）";
            case POS: return "位置（离线多远）";
            case OFF: return "轨道（0 = 中线）";
            case ROT: return "角度（度，逆时针）";
            case ORBA: return "公转角度（度，0° 朝右，逆时针）";
            case FX_TRAIL: return "残影（透明度，整段一个值）";
            case FX_GLITCH: return "故障强度";
            case FX_DIST: return "扭曲强度";
            case WIDTH: return "浪花长度（几条轨道，整条线 16）";
            case WAVE: return "波动速度（波/拍，向右为正）";
            case HEIGHT: return "尾长 / 红区长度";
            default: return "透明度";
        }
    }

    /** @return the column colour. */
    static Color color(int kind) {
        if (kind >= V_PT) return pointColor((kind - V_PT) / 2);
        switch (kind) {
            case V_ALPHA: return Gfx.INK2;
            case V_GLITCH: case V_DIST: return Gfx.FX;
            case V_ROT: return Gfx.SYNC;
            case V_BLUR: return Gfx.SKY;
            case UP: case LIFT_UP: return Gfx.SKY;
            case LOW: case LIFT_LOW: return Gfx.GND;
            case ROT_UP: case ROT_LOW: case ROT: case ORBA: return Gfx.SYNC;
            case ALPHA: case NALPHA: return Gfx.INK2;
            case CAM: return Gfx.OK;
            case SCALE: return Gfx.FX;
            case VJ: return VJ_INK;
            case HEIGHT: case FX_TRAIL: case FX_GLITCH: case FX_DIST: return Gfx.FX;
            case WIDTH: return Gfx.WAVE;
            case WAVE: return Gfx.SKY;
            default: return Gfx.TIDE;
        }
    }

    /** @return the event list of a channel (null for 垂判 and for a 浪花 that is gone). */
    static List<Doc.Ev> list(Doc d, int code, int kind) {
        switch (kind) {
            case UP: return d.upperEv;
            case LOW: return d.lowerEv;
            case ROT_UP: return d.upperRotEv;
            case ROT_LOW: return d.lowerRotEv;
            case ALPHA: return d.lineOpacityEv;
            case CAM: return d.cameraFrameEv;
            case SCALE: return d.laneScaleEv;
            case VJ: return null;
            case LIFT_UP: case LIFT_LOW: {
                Doc.DLane l = lane(d);
                return l == null ? null : kind == LIFT_UP ? l.upperEv : l.lowerEv;
            }
            default:
                if (ofVeil(kind)) return veilList(veil(d, code), kind);
                Doc.DNote n = d.byUid(code);
                return n != null ? Keyframes.list(n, kind - POS) : null;
        }
    }

    /** @return the value a channel has outside its events. */
    static float base(Doc d, int code, int kind) {
        switch (kind) {
            case UP: return d.upper;
            case LOW: return d.lower;
            case ROT_UP: return d.upperRot;
            case ROT_LOW: return d.lowerRot;
            case CAM: return d.cameraFrame;
            case SCALE: return d.laneScale;
            case ALPHA: case VJ: return 1f;
            case LIFT_UP: case LIFT_LOW: {
                Doc.DLane l = lane(d);
                return l == null ? 0f : kind == LIFT_UP ? l.upper : l.lower;
            }
            default:
                if (ofVeil(kind)) return veilBase(veil(d, code), kind);
                Doc.DNote n = d.byUid(code);
                return n != null ? Keyframes.base(n, kind - POS) : 0f;
        }
    }

    private static List<Doc.Ev> veilList(Doc.DVeil v, int kind) {
        if (v == null) return null;
        switch (kind) {
            case V_X: return v.xEv;
            case V_Y: return v.yEv;
            case V_RADIUS: return v.radiusEv;
            case V_ALPHA: return v.opacityEv;
            case V_GLITCH: return FxEvents.list(v, FxEvents.GLITCH);
            case V_DIST: return FxEvents.list(v, FxEvents.DIST);
            case V_ROT: return v.rotEv;
            case V_BLUR: return v.blurEv;
            default: return v.ptEv((kind - V_PT) / 2, (kind - V_PT) % 2 == 1);
        }
    }

    private static float veilBase(Doc.DVeil v, int kind) {
        if (v == null) return 0f;
        switch (kind) {
            case V_X: return v.x;
            case V_Y: return v.y;
            case V_RADIUS: return v.radius;
            case V_ALPHA: return v.opacity;
            case V_GLITCH: return 0f;
            case V_DIST: return NoteDistortion.VEIL_BASE;
            case V_ROT: return v.rotation;
            case V_BLUR: return v.blur;
            default: return kind - V_PT < v.points.length ? v.points[kind - V_PT] : 0f;
        }
    }

    /** Sets what a channel of {@code v} is outside its events. @return false for 故障 and 扭曲, which are only events */
    static boolean setVeilBase(Doc.DVeil v, int kind, float x) {
        switch (kind) {
            case V_X: v.x = x; break;
            case V_Y: v.y = x; break;
            case V_RADIUS: v.radius = x; break;
            case V_ALPHA: v.opacity = x; break;
            case V_GLITCH: case V_DIST: return false;
            case V_ROT: v.rotation = x; break;
            case V_BLUR: v.blur = x; break;
            default: if (kind - V_PT < v.points.length) v.points[kind - V_PT] = x;
        }
        return true;
    }

    /** Sets the value outside every event (the field's channels with a base; nothing for the others). */
    static void setBase(Doc d, int kind, float v) {
        switch (kind) {
            case UP: d.upper = v; break;
            case LOW: d.lower = v; break;
            case ROT_UP: d.upperRot = v; break;
            case ROT_LOW: d.lowerRot = v; break;
            case CAM: d.cameraFrame = v; break;
            case SCALE: d.laneScale = v; break;
            case LIFT_UP: case LIFT_LOW: {
                Doc.DLane l = lane(d);
                if (l != null && kind == LIFT_UP) l.upper = v;
                else if (l != null) l.lower = v;
                break;
            }
            default:
        }
    }

    /**
     * @return shown value per stored value: heights in % of 1200, x in % of 1920, opacity in %. Negative for a 天线
     *         lane's own height, which is stored up positive and shown down positive.
     */
    static float scale(int kind) {
        if (kind >= V_PT) return (kind - V_PT) % 2 == 0 ? 100f / 1920f : 100f / 1200f;
        switch (kind) {
            case V_X: case V_RADIUS: return 100f / 1920f;
            case V_Y: return 100f / 1200f;
            case V_ALPHA: case V_GLITCH: case V_DIST: return 100f;
            case LIFT_UP: return -100f / 1200f;
            case UP: case LOW: case LIFT_LOW: case POS: case HEIGHT: return 100f / 1200f;
            case CAM: return 100f / 1920f;
            // 轨道 and 长度 in lanes (Kelvin 2026-12-21 「横移…做成以轨道为基准值」)
            case OFF: case WIDTH: return 1f / EditorScreen.CELL;
            case ALPHA: case NALPHA: case FX_TRAIL: case FX_GLITCH: case FX_DIST: return 100f;
            default: return 1f;
        }
    }

    /** @return the unit after a shown value. */
    static String unit(int kind) {
        switch (kind) {
            case ROT_UP: case ROT_LOW: case ROT: case ORBA: case V_ROT: return "°";
            case V_BLUR: return "";
            case SCALE: return "×";
            case OFF: case WIDTH: return " 轨";
            case WAVE: return "波/拍";
            default: return "%";
        }
    }

    /** @return a stored value as shown, e.g. 「90%」. */
    static String show(int kind, float v) {
        return Im.fmt(Math.round(v * scale(kind) * 100f) / 100f) + unit(kind);
    }

    /**
     * @return where note {@code n} is judged ({@link Doc#home}), which 「轨道」 values are stored from; the column shows
     *         the lane number they come to (Kelvin 2026-12-25 「直接显示和填写真实的轨道号」).
     */
    static float home(Doc d, Doc.DNote n) {
        return d.home(n);
    }

    /**
     * @return true when 「轨道」 is one number for the whole note: a key without events (Kelvin 2026-12-25: 「不要再填
     *         “第几轨”了」, so the column is the only place for it), or a 浪花 with a length
     */
    static boolean oneLane(Doc.DNote n, int kind) {
        return kind == OFF && n != null && n.offEv.isEmpty() && (n.type.inLane() || n.spanned());
    }

    /** @return what a stored value of the channel is counted from: {@link #home} for 「轨道」, 0 for the others. */
    static float zero(Doc d, int code, int kind) {
        return kind == OFF ? home(d, d.byUid(code)) : 0f;
    }

    /** @return a stored 轨道 value of {@code n} as the lane number it comes to, two decimals. */
    static float laneAt(Doc d, Doc.DNote n, float v) {
        return Math.round((v + home(d, n)) * scale(OFF) * 100f) / 100f;
    }

    /** @return the 轨道 value to store on {@code n} so that it comes to lane number {@code shown}. */
    static float laneOff(Doc d, Doc.DNote n, float shown) {
        return stored(OFF, shown, home(d, n));
    }

    /** @return the value to store for a shown one, counted from {@code zero}. */
    static float stored(int kind, float shown, float zero) {
        if (kind != OFF) return shown / scale(kind) + 0f;            // + 0: no −0 from a negative scale
        return Math.round((shown * EditorScreen.CELL - zero) * 100f) / 100f;
    }

    /** @return true when the line's channels are keyed by {@link LineKeys} (the field's), not by {@link Keyframes}. */
    static boolean lineKeys(int kind) {
        return field(kind) && kind != VJ;
    }
}
