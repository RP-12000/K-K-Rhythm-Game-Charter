package org.kelvinizer.charter;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import org.kelvinizer.elements.Events;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 轨迹模板（Kelvin 2026-12-11：事件编辑页里「保存轨迹」= 存成模板）：把相邻的几段事件存成一个有名字的轨迹（拍数从第一段的
 * 开头算，数值从第一段的起始值算），之后在任何一条线、任何一个事件通道的播放头套用：从播放头开始，接着那一拍当时的数值。
 * 套用时盖住的旧事件：完全在里面的删掉，跨过开头或结尾的在那一拍截断。存在编辑器的工作文件夹里（trajectories.json），
 * 所有谱面共用。
 *
 * <p>Trajectory templates: adjacent events saved under a name (beats from the first one's start, values from its start
 * value), applied later at the playhead on any line and channel, continuing from the value there. Events inside the
 * span are removed and the ones across its ends are cut there. Kept in the editor's working folder
 * (trajectories.json), shared by every chart.
 */
final class Trajectories {
    /** One event of a template, relative to the first one's start beat and start value. */
    static final class Seg {
        float start, end, from, to, exp;
    }

    static final class T {
        String name;
        final ArrayList<Seg> segs = new ArrayList<>();

        float length() {
            float l = 0f;
            for (Seg s : segs) l = Math.max(l, s.end);
            return l;
        }
    }

    private static final String FILE = "trajectories.json";
    private static ArrayList<T> all;

    private Trajectories() {
    }

    private static FileHandle file() {
        return Gdx.files.local(FILE);
    }

    /** @return every saved template, read from disk the first time. */
    static List<T> all() {
        if (all != null) return all;
        all = new ArrayList<>();
        try {
            FileHandle f = file();
            if (!f.exists()) return all;
            for (JsonValue v = new JsonReader().parse(f).child; v != null; v = v.next) {
                T t = new T();
                t.name = v.getString("name", "轨迹");
                JsonValue segs = v.get("events");
                for (JsonValue e = segs != null ? segs.child : null; e != null; e = e.next) {
                    Seg s = new Seg();
                    s.start = e.getFloat("start", 0f);
                    s.end = e.getFloat("end", s.start);
                    s.from = e.getFloat("from", 0f);
                    s.to = e.getFloat("to", s.from);
                    s.exp = Events.modernEase(e.getFloat("exp", 1f));
                    t.segs.add(s);
                }
                if (!t.segs.isEmpty()) all.add(t);
            }
        } catch (Exception ex) {
            Gdx.app.error("Trajectories", "cannot read " + FILE, ex);
        }
        return all;
    }

    private static void save() {
        StringBuilder b = new StringBuilder("[\n");
        for (int i = 0; i < all.size(); i++) {
            T t = all.get(i);
            b.append("  {\"name\": \"").append(t.name.replace("\\", "\\\\").replace("\"", "\\\"")).append("\", ")
                .append("\"events\": [");
            for (int j = 0; j < t.segs.size(); j++) {
                Seg s = t.segs.get(j);
                b.append(j == 0 ? "" : ", ").append(String.format(Locale.ROOT,
                    "{\"start\": %s, \"end\": %s, \"from\": %s, \"to\": %s, \"exp\": %s}",
                    num(s.start), num(s.end), num(s.from), num(s.to), num(s.exp)));
            }
            b.append("]}").append(i + 1 < all.size() ? ",\n" : "\n");
        }
        file().writeString(b.append("]\n").toString(), false, "UTF-8");
    }

    private static String num(float v) {
        String s = String.format(Locale.ROOT, "%.4f", v).replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    /**
     * Saves events {@code lo} … {@code hi} of {@code list} as template {@code name}; {@code down}: values shown down
     * positive (a 天线 lane's height, {@link Chan#scale}), saved the way they show.
     */
    static T add(String name, List<Doc.Ev> list, int lo, int hi, boolean down) {
        float dir = down ? -1f : 1f;
        all();
        T t = new T();
        t.name = name;
        Doc.Ev first = list.get(lo);
        for (int i = lo; i <= hi; i++) {
            Doc.Ev e = list.get(i);
            Seg s = new Seg();
            s.start = e.start - first.start;
            s.end = e.end - first.start;
            s.from = dir * (e.from - first.from);
            s.to = dir * (e.to - first.from);
            s.exp = e.exp;
            t.segs.add(s);
        }
        all.add(t);
        save();
        return t;
    }

    static void remove(T t) {
        all();
        all.remove(t);
        save();
    }

    /**
     * Puts template {@code t} into {@code list} from beat {@code at}, starting from value {@code v0}: events inside its
     * span go, the ones across its ends are cut there; {@code down} as in {@link #add}.
     *
     * @return the new events, in order
     */
    static List<Doc.Ev> apply(T t, List<Doc.Ev> list, float at, float v0, boolean down) {
        float dir = down ? -1f : 1f;
        float end = at + t.length();
        ArrayList<Doc.Ev> keep = new ArrayList<>();
        for (Doc.Ev e : list) {
            if (e.end <= at || e.start >= end) {
                keep.add(e);
                continue;
            }
            if (e.start < at) {                                   // across the start: cut there
                Doc.Ev a = e.copy();
                a.end = at;
                a.to = e.valueAt(at);
                keep.add(a);
            }
            if (e.end > end) {                                    // across the end: the rest after it
                Doc.Ev z = e.copy();
                z.start = end;
                z.from = e.valueAt(end);
                keep.add(z);
            }
        }
        ArrayList<Doc.Ev> made = new ArrayList<>();
        for (Seg s : t.segs) {
            Doc.Ev e = new Doc.Ev(at + s.start, at + s.end, v0 + dir * s.from, v0 + dir * s.to, s.exp);
            made.add(e);
            keep.add(e);
        }
        keep.sort((p, q) -> Float.compare(p.start, q.start));
        list.clear();
        list.addAll(keep);
        return made;
    }
}
