package org.kelvinizer.charter;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import org.kelvinizer.library.Difficulty;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;

/**
 * 谱面库里一张谱的页面（Kelvin 2026-12-22：「直接内置整个申请系统到制谱器里面」），和网页上那一页一样：认领、改状态、每个旧版本都能「拉取」、留言。
 * 删除只有管理员能做，留在网页上。
 * One chart's page in the 谱面库 screen, the web page's counterpart: claim it, set its state, 拉取 any version, leave
 * comments. Deleting is for the admin and stays on the web page.
 */
final class HubChart {
    private final CharterApp app;
    private final Im im;
    private final Gfx g;
    private final String song, nick, invite;
    private final Difficulty diff;
    private final HubScreen.Scroll versions = new HubScreen.Scroll(), comments = new HubScreen.Scroll();
    /** What the library has, or null until it answered. */
    private ChartHub.Chart chart;
    private Library.Song local;
    /** The version the local chart is, 0 = none, and whether it was changed since. */
    private int have;
    private boolean edited;
    /** Waiting for the library; {@link #pulling} = the version on its way here, 0 = none. */
    private boolean busy;
    private int pulling;
    private String error = "", draft = "";
    private volatile String progress = "";
    /** The song as the last 拉取 left it, or null. */
    Library.Song pulled;

    HubChart(CharterApp app, ChartHub.Entry e, String nick, String invite) {
        this.app = app;
        this.im = app.im;
        this.g = app.g;
        this.song = e.song;
        this.diff = e.diff;
        this.nick = nick;
        this.invite = invite;
        compare(e);
        ask(() -> null, null);
    }

    private void compare(ChartHub.Entry e) {
        local = ChartPull.local(app.lib, e);
        boolean here = local != null && local.diffs[diff.ordinal()].exists();
        have = here ? ChartHub.have(local, diff) : 0;
        edited = here && ChartHub.edited(local, diff);
    }

    /** Does {@code job} at the library, then reads the chart again. */
    private void ask(Callable<Void> job, Runnable done) {
        busy = true;
        error = "";
        ChartHub.run(() -> {
            job.call();
            return true;
        }, ok -> {
            if (done != null) done.run();
            ChartHub.run(() -> ChartHub.chart(nick, invite, song, diff), got -> {
                chart = got;
                busy = false;
            }, this::failed);
        }, this::failed);
    }

    private void failed(Exception e) {
        busy = false;
        error = e.getMessage();
    }

    /** Draws the page and handles its input. @return false when the person goes back */
    boolean page() {
        float k = HubScreen.scale(), top = 52f * k, pad = 12f * k;
        float w = Math.min(Gfx.W - 2f * pad, 1200f * k), x = (Gfx.W - w) * 0.5f, y0 = top + 58f * k;
        if (chart != null) {
            float cw = (w - 16f * k) * 0.5f;
            versions(x, y0, cw, k);
            comments(x + cw + 16f * k, y0, cw, k);
            g.rect(0f, top, Gfx.W, y0 - top, Gfx.BG);
            actions(x, top + 10f * k, w, k);
        } else if (error.isEmpty()) {
            g.text("正在读…", x + 4f, y0, (int) (15 * k), Gfx.INK1);
        }
        if (!error.isEmpty()) {
            if (chart == null) g.wrap(error, x + 4f, top + 20f * k, w, (int) (15 * k), Gfx.SYNC);
            else {
                im.toast(error);
                error = "";
            }
        }
        g.rect(0f, 0f, Gfx.W, top, Gfx.BAR);
        g.line(0f, top, Gfx.W, top, 1f, Gfx.LINE);
        float bh = 40f * k, by = 6f * k, mid = top * 0.5f;
        int size = (int) (14 * k);
        float tx = x + 90f * k;
        tx += g.text(g.fit(song, (int) (18 * k), w - 260f * k), tx, mid, (int) (18 * k), Gfx.INK1) + 12f * k;
        g.text(Gfx.diffName(diff), tx, mid, (int) (15 * k), Gfx.DIFF[diff.ordinal()]);
        if (pulling > 0) return true;
        if (!busy && im.button("hc-load", x + w - 76f * k, by, 76f * k, bh, "刷新", Im.NORMAL, size)) {
            ask(() -> null, null);
        }
        return !im.button("hc-back", x, by, 76f * k, bh, "‹ 返回", Im.NORMAL, size)
            && (im.modalOpen() || !im.key(Input.Keys.ESCAPE) && !im.key(Input.Keys.BACK));
    }

    /** Who writes it and how far it is; the state is the owner's to set. */
    private void actions(float x, float y, float w, float k) {
        float h = 38f * k, mid = y + h * 0.5f;
        int size = (int) (14 * k);
        boolean mine = nick.equals(chart.owner), free = !busy && pulling == 0;
        String who = mine ? "你认领了这张谱" : chart.owner.isEmpty() ? "还没有人认领" : chart.owner + " 认领";
        float tx = x + 4f + g.text(who, x + 4f, mid, size, Gfx.INK2) + 16f * k;
        if (mine) {
            float sw = 340f * k;
            int s = im.segmented("hc-state", x + w - sw, y, sw, h, ChartHub.STATES, chart.state,
                (int) (13 * k));
            if (s != chart.state && free) ask(() -> {
                ChartHub.setState(nick, invite, song, diff, s);
                return null;
            }, null);
            return;
        }
        g.text(ChartHub.STATES[chart.state], tx, mid, size, HubScreen.STATE[chart.state]);
        float bw = 110f * k;
        if (!free || !im.button("hc-claim", x + w - bw, y, bw, h, chart.owner.isEmpty() ? "我来写" : "我来接手",
            chart.owner.isEmpty() ? Im.PRIMARY : Im.NORMAL, size)) return;
        if (chart.owner.isEmpty()) claim();
        else im.open(new Im.Modal("接手这张谱？", "现在是 " + chart.owner + " 在写。接手后换成你的名字，状态不变，之前的版本都还在。",
            new String[]{"接手", "取消"}, (b, t) -> {
                if (b == 0) claim();
            }));
    }

    private void claim() {
        ask(() -> {
            ChartHub.claim(nick, invite, song, diff);
            return null;
        }, null);
    }

    private void versions(float x, float y0, float w, float k) {
        List<ChartHub.Entry> list = chart.versions;
        float rowH = 58f * k, h = rowH - 8f * k, viewH = Gfx.H - y0;
        versions.update(im, x, y0, w, viewH, list.size() * rowH + 8f);
        if (list.isEmpty()) g.wrap("还没有人上传过。在编辑界面点「上传」传第一版。", x + 4f, y0 + 12f * k, w, (int) (13 * k), Gfx.INK3);
        im.pushClip(x, y0, w, viewH);
        ChartHub.Entry pull = null;
        for (int i = 0; i < list.size(); i++) {
            ChartHub.Entry e = list.get(i);
            float y = y0 + i * rowH - versions.at, bw = 76f * k, bx = x + w - bw - 8f * k, tx = x + 14f * k;
            if (y > Gfx.H || y + h < y0) continue;
            g.box(x, y, w, h, 8f, Gfx.ITEM, Gfx.ITEM_LINE);
            float vw = g.text("v" + e.version, tx, y + h * 0.33f, (int) (15 * k), Gfx.INK1) + 10f * k;
            g.text(g.fit(e.nick + " · " + ChartUpload.when(e.time) + " · " + size(e.size), (int) (13 * k),
                bx - tx - vw - 8f * k), tx + vw, y + h * 0.33f, (int) (13 * k), Gfx.INK2);
            g.text(g.fit(e.note.isEmpty() ? "（没写提交消息）" : e.note, (int) (13 * k), bx - tx - 8f * k), tx, y + h * 0.72f,
                (int) (13 * k), e.note.isEmpty() ? Gfx.INK3 : Gfx.INK1);
            boolean same = e.version == have && !edited;
            if (same || pulling == e.version) {
                g.text(same ? "本地这份" : g.fit(progress, (int) (13 * k), bw), bx + bw * 0.5f, y + h * 0.5f,
                    (int) (13 * k), same ? Gfx.OK : Gfx.INK1, 1);
            } else if (pulling == 0 && !busy && im.button(new Im.Pair("hc-pull", i), bx, y + 3f * k, bw, h - 6f * k,
                "拉取", i == 0 ? Im.PRIMARY : Im.NORMAL, (int) (14 * k)) && !versions.dragging) {
                pull = e;
            }
        }
        im.popClip();
        if (pull != null) pull(pull);
    }

    private void pull(ChartHub.Entry e) {
        pulling = e.version;
        progress = "";
        new ChartPull(app, e, local, t -> progress = t, s -> {
            pulling = 0;
            pulled = s;
            compare(e);
            im.toast("已拉取 " + song + " · " + Gfx.diffName(diff) + " v" + e.version);
        }, why -> {
            pulling = 0;
            if (!why.isEmpty()) im.open(new Im.Modal("没拉下来", why, new String[]{"好"}, (b, t) -> { }));
        }).start();
    }

    private void comments(float x, float y0, float w, float k) {
        float areaH = 62f * k, bw = 70f * k, top = y0 + areaH + 26f * k, viewH = Gfx.H - top;
        int size = (int) (13 * k), on = have > 0 ? have : chart.versions.isEmpty() ? 0 : chart.versions.get(0).version;
        float all = 0f;
        for (ChartHub.Comment c : chart.comments) all += height(c, w, k);
        comments.update(im, x, top, w, viewH, all + 8f);
        im.pushClip(x, top, w, viewH);
        float y = top - comments.at;
        for (ChartHub.Comment c : chart.comments) {
            float h = height(c, w, k);
            if (y < Gfx.H && y + h > top) {
                Color name = c.nick.equals(nick) ? Gfx.GND : Gfx.INK1;
                g.rect(x, y + 4f * k, 3f * k, h - 14f * k, Gfx.SEL_LINE);
                float nw = g.text(c.nick, x + 12f * k, y + 12f * k, size, name) + 10f * k;
                g.text((c.version == 0 ? "" : "v" + c.version + " · ") + ChartUpload.when(c.time), x + 12f * k + nw,
                    y + 12f * k, (int) (12 * k), Gfx.INK3);
                g.wrap(c.text, x + 12f * k, y + 27f * k, w - 16f * k, size, Gfx.INK1);
            }
            y += h;
        }
        im.popClip();
        String v = im.area("hc-text", x, y0, w - bw - 8f * k, areaH, draft);
        if (v != null) draft = v.length() > 1000 ? v.substring(0, 1000) : v;
        if (draft.isEmpty() && !im.textFocus()) g.text("留言", x + 10f, y0 + 16f * k, 13, Gfx.INK3);
        g.text(on == 0 ? "" : "记在 v" + on + (have > 0 ? "（本地这份）" : "") + " 下面", x + 2f, y0 + areaH + 12f * k,
            (int) (12 * k), Gfx.INK3);
        if (im.button("hc-send", x + w - bw, y0, bw, areaH, "留言", Im.NORMAL, (int) (14 * k)) && !busy) {
            String text = draft.trim();
            if (text.isEmpty()) return;
            ask(() -> {
                ChartHub.comment(nick, invite, song, diff, on, text);
                return null;
            }, () -> {
                draft = "";
                comments.at = 0f;
            });
        }
    }

    private float height(ChartHub.Comment c, float w, float k) {
        int size = (int) (13 * k);
        return 40f * k + g.lines(c.text, size, w - 16f * k).size() * g.font(size).getLineHeight();
    }

    private static String size(long bytes) {
        return bytes < 1L << 20 ? Math.max(1L, bytes >> 10) + " KB"
            : String.format(Locale.ROOT, "%.1f MB", bytes / 1048576f);
    }
}
