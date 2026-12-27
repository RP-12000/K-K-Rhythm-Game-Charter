package org.kelvinizer.charter;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Cursor;
import org.kelvinizer.elements.Line;

import java.util.ArrayList;
import java.util.List;

/**
 * 判定线列表（新制谱器，照 rpe-next 的判定线列表）：预览下面，天线、地线，再加上绑了键的浪花（和选中的浪花），
 * 每行写着键数和事件段数。点一行 = 在右边的音符区和事件区看这条线；Ctrl / Shift + 点 = 几条线并排看（最多 3 条）；
 * 浪花那行双击 = 跳到它的判定拍。右边的滚动条可以拖（Kelvin 2026-12-10）。天线、地线下面是每一块水帘和漩涡，点一行 =
 * 事件区换成它的事件（{@link VeilPage}，Kelvin 2026-12-27）。
 *
 * <p>The line list under the preview: 天线, 地线 and every 浪花 that carries keys (or is selected), each with its key
 * and event counts. A click shows that line in the note and event areas, Ctrl / Shift + click adds it beside the
 * others (three at most), a double click on a 浪花 seeks to it. Its scrollbar drags. Under 天线 and 地线 every 水帘 and
 * 漩涡: a click opens its events in the event area ({@link VeilPage}).
 */
final class LinePanel {
    private static final float ROW = Gfx.PHONE ? 62f : 30f, BAR_W = Gfx.PHONE ? 30f : 12f, MID = (ROW - 4f) * 0.5f;
    /** A phone's larger text (Kelvin 2026-12-19 「列表的字再大一点，按钮也稍微高一点」): added to every size. */
    private static final int BIG = Gfx.PHONE ? 6 : 0;
    private static final Object BAR = "lp-bar";
    private final EditorScreen ed;
    private float scroll, grab;
    private long lastClick;
    private int lastCode;

    LinePanel(EditorScreen ed) {
        this.ed = ed;
    }

    /** @return the lines listed: 天线, 地线, every 水帘 and 漩涡, then the 浪花 with bound keys, by beat (Kelvin 2026-12-19: only those). */
    ArrayList<Integer> codes() {
        Doc d = ed.s.doc;
        ArrayList<Integer> out = new ArrayList<>();
        out.add(Chan.LINE_UP);
        out.add(Chan.LINE_LOW);
        for (Doc.DVeil v : ed.veilList()) out.add(v.uid);
        java.util.HashSet<Integer> carriers = new java.util.HashSet<>();
        for (Doc.DNote n : d.notes) if (n.bound != 0) carriers.add(n.bound);
        ArrayList<Doc.DNote> tides = new ArrayList<>();
        for (Doc.DNote n : d.notes) {
            if (Chan.tide(n) && carriers.contains(n.uid)) tides.add(n);
        }
        tides.sort((a, b) -> Float.compare(a.judgement, b.judgement));
        for (Doc.DNote n : tides) out.add(n.uid);
        return out;
    }

    void draw(float x, float y, float w, float h) {
        Gfx g = ed.g;
        Im im = ed.im;
        Doc d = ed.s.doc;
        g.box(x, y, w, h, 6f, Gfx.BAR, Gfx.LINE);
        String title = "水帘 · 漩涡 · 浪花";
        g.text(title, x + 12f, y + 16f, 14 + BIG, Gfx.INK1);
        g.text(Gfx.PHONE ? "点一行看它" : "点一行在右边看 · Ctrl 点 = 几条一起看 · 双击跳过去",
            x + 26f + g.width(title, 14 + BIG), y + 16f, 11 + BIG / 2, Gfx.INK3);
        ArrayList<Integer> codes = codes();
        float top = y + 32f, viewH = h - 36f, contentH = codes.size() * ROW, maxS = Math.max(0f, contentH - viewH);
        // the scrollbar: drag the thumb, or press the track to centre the thumb there
        float bx = x + w - BAR_W - 5f, bh = maxS > 0f ? Math.max(28f, viewH * viewH / contentH) : viewH;
        boolean onBar = maxS > 0f && im.hover(bx - 2f, top, BAR_W + 4f, viewH);
        if (onBar) im.cursor(Cursor.SystemCursor.Hand);
        if (onBar && im.pressed && !im.rightPressed && im.active == null) {
            float by = top + (viewH - bh) * scroll / maxS;
            im.active = BAR;
            grab = im.my >= by && im.my < by + bh ? im.my - by : bh * 0.5f;
        }
        if (im.down && BAR.equals(im.active) && maxS > 0f) scroll = (im.my - grab - top) / (viewH - bh) * maxS;
        if (im.hover(x, top, w, viewH) && im.wheel != 0f) scroll += im.wheel * ROW;
        scroll = Math.max(0f, Math.min(scroll, maxS));
        float rw = maxS > 0f ? w - BAR_W - 8f : w;                   // the rows stop short of the bar
        im.pushClip(x, top, w, viewH);
        for (int i = 0; i < codes.size(); i++) {
            int c = codes.get(i);
            float ry = top + i * ROW - scroll;
            if (ry + ROW < top || ry > top + viewH) continue;
            Doc.DVeil v = Chan.veil(d, c), open = ed.veils.sel();
            boolean on = open != null ? open == v : ed.shown.contains(c), hv = im.hover(x + 6f, ry, rw - 12f, ROW - 4f);
            g.box(x + 6f, ry, rw - 12f, ROW - 4f, 5f, on ? Gfx.ITEM_ON : hv ? Gfx.ITEM : Gfx.BAR,
                on ? Gfx.GND : hv ? Gfx.SEL_LINE : Gfx.BAR);
            g.disc(x + 20f, ry + MID, 5f, dot(d, c));
            g.text(ed.lineName(c), x + 32f, ry + MID, 13 + BIG, Gfx.INK1);
            float ix = x + 150f + 6f * BIG;
            g.text(g.fit(info(d, c), 12 + BIG / 2, x + rw - 50f - ix), ix, ry + MID, 12 + BIG / 2, Gfx.INK3);
            if (on) g.text("显示中", x + rw - 16f, ry + MID, 11 + BIG / 2, Gfx.GND, 2);
            if (hv) im.cursor(Cursor.SystemCursor.Hand);
            if (im.click(new Im.Pair("lp-row", c), x + 6f, ry, rw - 12f, ROW - 4f)) {
                long now = com.badlogic.gdx.utils.TimeUtils.millis();
                if (c > 0 && c == lastCode && now - lastClick < 400) {
                    Doc.DNote t = d.byUid(c);
                    if (t != null) ed.seekBeat(t.judgement);
                    else if (v != null && !Float.isInfinite(v.shown()[0])) ed.seekBeat(v.shown()[0]);
                } else if (v != null) {
                    ed.tool = EditorScreen.T_SELECT;
                    ed.veils.select(v);
                } else {
                    ed.showLine(c, ed.adding());
                }
                lastClick = now;
                lastCode = c;
            }
        }
        im.popClip();
        if (maxS > 0f) {
            float by = top + (viewH - bh) * scroll / maxS;
            boolean hot = onBar || BAR.equals(im.active);
            g.rrect(bx, top, BAR_W, viewH, BAR_W * 0.5f, Gfx.ITEM, 0.8f);
            g.rrect(bx + 2f, by + 2f, BAR_W - 4f, bh - 4f, (BAR_W - 4f) * 0.5f, hot ? Gfx.INK2 : Gfx.INK3);
        }
    }

    private static Color dot(Doc d, int code) {
        if (code == Chan.LINE_UP) return Gfx.SKY;
        if (code == Chan.LINE_LOW) return Gfx.GND;
        Doc.DVeil v = Chan.veil(d, code);
        if (v != null) return v.curtain ? Gfx.INK2 : Gfx.MINE;
        Doc.DNote t = d.byUid(code);
        return t != null && t.type == org.kelvinizer.elements.NoteType.TIDE_MINE ? Gfx.MINE : Gfx.TIDE;
    }

    /** @return the row's counts: keys on the line and events of its channels. */
    private String info(Doc d, int code) {
        int keys = 0;
        if (code < 0) {
            Line l = code == Chan.LINE_UP ? Line.UPPER : Line.LOWER;
            for (Doc.DNote n : d.notes) if (n.bound == 0 && n.line == l) keys++;
            List<Doc.Ev> y = code == Chan.LINE_UP ? d.upperEv : d.lowerEv;
            List<Doc.Ev> r = code == Chan.LINE_UP ? d.upperRotEv : d.lowerRotEv;
            float base = code == Chan.LINE_UP ? d.upper : d.lower;
            float rot = code == Chan.LINE_UP ? d.upperRot : d.lowerRot;
            // the values at the playhead, with the number of events behind them
            String s = keys + " 个键 · 高度 " + Chan.show(code == Chan.LINE_UP ? Chan.UP : Chan.LOW,
                Doc.lineAt(y, base, ed.beat));
            if (!y.isEmpty()) s += "（" + y.size() + " 段）";
            if (rot != 0f || !r.isEmpty()) {
                s += " · 倾斜 " + Chan.show(Chan.ROT_LOW, Doc.lineAt(r, rot, ed.beat)) + (r.isEmpty() ? ""
                    : "（" + r.size() + " 段）");
            }
            return s;
        }
        Doc.DVeil v = Chan.veil(d, code);
        if (v != null) return VeilPage.when(v) + " · " + VeilPage.shape(v) + " · " + v.eventCount() + " 段事件";
        Doc.DNote t = d.byUid(code);
        if (t == null) return "";
        for (Doc.DNote n : d.notes) if (n.bound == code) keys++;
        int ev = t.move.size() + t.rot.size() + t.alpha.size() + t.offEv.size();
        return "第 " + Im.fmt(t.judgement) + " 拍 · " + (t.line == Line.UPPER ? "天上" : "地上") + " · 绑定 " + keys
            + " 个键 · " + ev + " 段事件";
    }
}
