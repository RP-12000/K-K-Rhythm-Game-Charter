package org.kelvinizer.charter;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Cursor;
import com.badlogic.gdx.math.MathUtils;
import org.kelvinizer.library.Difficulty;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 谱面库界面（Kelvin 2026-12-22），从选歌界面的「谱面库」进来，取代网页：「最新上传」列出每张谱的最新版，和本地比一比，点「拉取」换到本地；
 * 「认领表」是每首歌四个难度谁在写、写到哪了，本地有而谱面库还没有的歌也在里面。点一张谱进 {@link HubChart}。
 * The 谱面库 screen, opened from the library; it does what the web page does. 最新上传 lists the newest version of
 * every chart, how the local file compares, and 拉取 to bring one here ({@link ChartPull}); charts with something new
 * come first. 认领表 shows who writes which chart and how far it is, local songs the library has not seen included.
 * Both can be searched, filtered by state and difficulty, and sorted.
 * A click on a chart opens its page ({@link HubChart}).
 */
final class HubScreen implements CharterApp.View {
    private static final int SAME = 0, EDITED = 1, NEWER = 2, UNKNOWN = 3, ABSENT = 4;
    /** The filters; after the library's own states: mine, and what 拉取 would bring. */
    private static final String[] WHICH = {"全部状态", "没人写", "写作中", "待测试", "定稿", "我认领的", "有新的可拉取"};
    private static final String[] DIFFS = new String[1 + Difficulty.count()];
    private static final String[] SORTS = {"默认顺序", "最近上传", "曲名"};
    private static final String[] TABS = {"最新上传", "认领表"};
    /** Colours of {@link ChartHub#STATES}. */
    static final Color[] STATE = {Gfx.INK3, Gfx.BPM, Gfx.GND, Gfx.OK};

    /** One uploaded chart and how the local file compares. */
    private static final class Row {
        ChartHub.Entry e;
        Library.Song song;
        int state;
        String text;
    }

    /** One song of the 认领表: a chart per difficulty, version 0 and state 0 where the library has nothing. */
    private static final class Line {
        String song;
        final ChartHub.Entry[] charts = new ChartHub.Entry[Difficulty.values().length];
    }

    static {
        DIFFS[0] = "全部难度";
        for (Difficulty d : Difficulty.values()) DIFFS[1 + d.ordinal()] = Gfx.diffName(d);
    }

    private final CharterApp app;
    private final Im im;
    private final Gfx g;
    private Library.Song back;
    private final List<Row> rows = new ArrayList<>();
    private final List<Line> board = new ArrayList<>();
    private final Scroll[] scrolls = {new Scroll(), new Scroll()};
    private final SongSearch search = new SongSearch("hub-search", "搜索曲名、谁写的、提交消息");
    private final String nick = LoginScreen.nickname();
    private int tab, which, diff, sort;
    private String invite = ChartHub.typedInvite();
    private boolean askInvite, loading, failed, closed;
    /** The row being pulled, or null. */
    private Row busy;
    private HubChart open;
    private String status = "";
    private volatile String progress = "";

    HubScreen(CharterApp app, Library.Song back) {
        this.app = app;
        this.im = app.im;
        this.g = app.g;
        this.back = back;
        String packaged = ChartHub.packagedInvite();
        askInvite = !invite.isEmpty() || packaged.isEmpty();
        if (!askInvite) invite = packaged;
        load();
    }

    private void load() {
        String code = invite;
        failed = nick.isEmpty() || code.isEmpty();
        if (failed) {
            status = nick.isEmpty() ? "先回选歌界面填昵称。" : "先填邀请码（问 Kelvin 要），再点「刷新」。";
            return;
        }
        loading = true;
        if (board.isEmpty()) status = "正在连谱面库…";
        ChartHub.run(() -> ChartHub.list(nick, code), got -> {
            if (closed) return;
            loading = false;
            status = "";
            if (askInvite) ChartHub.keepInvite(code);
            fill(got);
        }, e -> {
            if (closed) return;
            loading = false;
            failed = true;
            askInvite |= e instanceof ChartHub.Refused && ((ChartHub.Refused) e).login;
            status = e.getMessage();
        });
    }

    private void fill(List<ChartHub.Entry> got) {
        rows.clear();
        board.clear();
        for (ChartHub.Entry e : got) {
            line(e.song).charts[e.diff.ordinal()] = e;
            if (e.version == 0) continue;
            Row r = new Row();
            r.e = e;
            compare(r);
            rows.add(r);
        }
        Collections.sort(rows, (a, b) -> a.state == SAME != (b.state == SAME) ? (a.state == SAME ? 1 : -1)
            : Long.compare(b.e.time, a.e.time));
        // the library only takes the package's songs (Kelvin 2026-12-30), so no other local one is offered here
        for (Library.Song s : app.lib.songs) {
            if (Gdx.files.internal("seed/Charts/" + s.id + "/song.json").exists()) line(ChartHub.clean(s.name()));
        }
        for (Line l : board) {
            for (Difficulty d : Difficulty.values()) {
                if (l.charts[d.ordinal()] != null) continue;
                ChartHub.Entry e = l.charts[d.ordinal()] = new ChartHub.Entry();
                e.song = l.song;
                e.diff = d;
            }
        }
    }

    private Line line(String song) {
        for (Line l : board) if (l.song.equalsIgnoreCase(song)) return l;
        Line l = new Line();
        l.song = song;
        board.add(l);
        return l;
    }

    /** Works out how the local file of a row compares with the library's version. */
    private void compare(Row r) {
        r.song = ChartPull.local(app.lib, r.e);
        if (r.song == null || !r.song.diffs[r.e.diff.ordinal()].exists()) {
            r.state = ABSENT;
            r.text = r.song == null ? "本地没有这首歌" : "本地没有这个难度";
            return;
        }
        int had = ChartHub.have(r.song, r.e.diff);
        boolean edited = ChartHub.edited(r.song, r.e.diff);
        r.state = had == 0 ? UNKNOWN : had != r.e.version ? NEWER : edited ? EDITED : SAME;
        r.text = had == 0 ? "可能存在冲突" : had != r.e.version ? "本地是 v" + had + (edited ? "，有没上传的修改" : "")
            : edited ? "本地有没上传的修改" : "已是最新";
    }

    /** Whether the search and the filters let a chart through. */
    private boolean shows(ChartHub.Entry e) {
        if (diff > 0 && e.diff.ordinal() != diff - 1) return false;
        boolean ok = which == 0 || (which < 5 ? e.state == which - 1 : which == 5 ? e.owner.equals(nick) : fresh(e));
        return ok && search.finds(e.song, e.owner, e.nick, e.note);
    }

    /** Whether the library has something here that the local song does not. */
    private boolean fresh(ChartHub.Entry e) {
        for (Row r : rows) if (r.e == e) return r.state == NEWER || r.state == ABSENT;
        return false;
    }

    private List<Row> shownRows() {
        List<Row> out = new ArrayList<>();
        for (Row r : rows) if (shows(r.e)) out.add(r);
        if (sort == 1) out.sort((a, b) -> Long.compare(b.e.time, a.e.time));
        if (sort == 2) out.sort((a, b) -> a.e.song.compareToIgnoreCase(b.e.song));
        return out;
    }

    /** The songs with at least one chart to show. */
    private List<Line> shownLines() {
        List<Line> out = new ArrayList<>();
        for (Line l : board) {
            for (ChartHub.Entry e : l.charts) {
                if (!shows(e)) continue;
                out.add(l);
                break;
            }
        }
        if (sort == 1) out.sort((a, b) -> Long.compare(newest(b), newest(a)));
        if (sort == 2) out.sort((a, b) -> a.song.compareToIgnoreCase(b.song));
        return out;
    }

    private static long newest(Line l) {
        long t = 0L;
        for (ChartHub.Entry e : l.charts) t = Math.max(t, e.time);
        return t;
    }

    /** The search box and the dropdowns above both lists. */
    private void filters(float x, float y, float w, float k) {
        float h = 38f * k, dw = 112f * k, gap = 6f * k, dx = x + w - 3f * dw - 2f * gap;
        search.draw(im, g, x, y, dx - gap - x, h);
        which = im.dropdown("hub-which", dx, y, dw, h, WHICH[which], WHICH, which);
        diff = im.dropdown("hub-diff", dx + dw + gap, y, dw, h, DIFFS[diff], DIFFS, diff);
        sort = im.dropdown("hub-sort", dx + 2f * (dw + gap), y, dw, h, SORTS[sort], SORTS, sort);
    }

    /** The size of everything on the library's pages. */
    static float scale() {
        return Gfx.PHONE ? 1.1f : Gfx.TABLET ? 1.25f : 1.3f;
    }

    @Override
    public void frame(float dt) {
        boolean left = open != null;                        // the Esc that closed the chart's page is not for this one
        if (left) {
            if (open.page()) return;
            if (open.pulled != null) back = open.pulled;
            open = null;
            load();                                         // what was done there shows in the lists
        }
        float k = scale(), top = 52f * k, pad = 12f * k;
        float w = Math.min(Gfx.W - 2f * pad, 1200f * k), x = (Gfx.W - w) * 0.5f;
        float y0 = top + (askInvite ? 54f * k : 0f) + 8f * k;
        if (!status.isEmpty()) g.wrap(status, x + 4f, y0 + 20f * k, w, (int) (15 * k), failed ? Gfx.SYNC : Gfx.INK1);
        else if (tab == 1) {
            filters(x, y0, w, k);
            board(x, y0 + 46f * k, w, k);
        } else if (rows.isEmpty()) g.wrap("还没有人上传过谱。在编辑界面点「上传」传第一张，想先占一张就去「认领表」。", x + 4f,
            y0 + 20f * k, w, (int) (15 * k), Gfx.INK1);
        else {
            filters(x, y0, w, k);
            list(x, y0 + 46f * k, w, k);
        }
        g.rect(0f, 0f, Gfx.W, top, Gfx.BAR);
        g.line(0f, top, Gfx.W, top, 1f, Gfx.LINE);
        float bh = 40f * k, by = 6f * k, mid = top * 0.5f;
        int size = (int) (14 * k);
        boolean free = busy == null && !left;
        if (free && im.button("hub-back", x, by, 76f * k, bh, "‹ 返回", Im.NORMAL, size)
            || free && !im.modalOpen() && (im.key(Input.Keys.ESCAPE) || im.key(Input.Keys.BACK))) {
            app.show(new LibraryScreen(app, back));
            return;
        }
        float tx = x + 90f * k;
        tx += g.text("谱面库", tx, mid, (int) (18 * k), Gfx.INK1) + 16f * k;
        for (int i = 0; i < TABS.length; i++) {
            if (im.button(new Im.Pair("hub-tab", i), tx, by, 96f * k, bh, TABS[i], i == tab ? Im.ON : Im.NORMAL, size)
                && free) tab = i;
            tx += 102f * k;
        }
        float end = x + w - 84f * k;
        g.text(g.fit(tab == 0 ? "拉取后，本地原来那份进备份。" : "点一格进去认领、改状态、留言。", (int) (13 * k), end - tx - 10f * k),
            tx + 8f * k, mid, (int) (13 * k), Gfx.INK3);
        if (free && !loading && im.button("hub-load", x + w - 76f * k, by, 76f * k, bh, "刷新", Im.NORMAL, size)) load();
        if (!askInvite) return;
        g.text("邀请码", x + 4f, top + 30f * k, size, Gfx.INK2);
        String v = im.field("hub-invite", x + 70f * k, top + 10f * k, 260f * k, 40f * k, invite, "", false);
        if (v != null) invite = v.trim();
    }

    private void list(float x, float y0, float w, float k) {
        float rowH = 58f * k, h = rowH - 8f * k, viewH = Gfx.H - y0;
        List<Row> rows = shownRows();
        if (rows.isEmpty()) g.text("没有符合的谱", x + 4f, y0 + 20f * k, (int) (14 * k), Gfx.INK3);
        Scroll s = scrolls[0];
        s.update(im, x, y0, w, viewH, rows.size() * rowH + 8f);
        im.pushClip(x, y0, w, viewH);
        Row pull = null;
        ChartHub.Entry go = null;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            float y = y0 + i * rowH - s.at;
            if (y > Gfx.H || y + h < y0) continue;
            float bw = 84f * k, bx = x + w - bw - 8f * k, sw = 150f * k;
            box(x, y, w, h, bx - x);
            float tx = x + 14f * k, room = bx - sw - 12f * k - tx;
            String d = Gfx.diffName(r.e.diff) + " v" + r.e.version, st = ChartHub.STATES[r.e.state];
            float dw = g.width(d, (int) (13 * k)) + g.width(st, (int) (13 * k)) + 24f * k;
            float nx = tx + g.text(g.fit(r.e.song, (int) (16 * k), room - dw), tx, y + h * 0.33f, (int) (16 * k),
                Gfx.INK1) + 12f * k;
            nx += g.text(d, nx, y + h * 0.33f, (int) (13 * k), Gfx.DIFF[r.e.diff.ordinal()]) + 12f * k;
            g.text(st, nx, y + h * 0.33f, (int) (13 * k), STATE[r.e.state]);
            g.text(g.fit(r.e.nick + " · " + ChartUpload.when(r.e.time) + (r.e.comments == 0 ? "" : " · 留言 "
                + r.e.comments) + (r.e.note.isEmpty() ? "" : " · " + r.e.note), (int) (13 * k), room), tx,
                y + h * 0.72f, (int) (13 * k), Gfx.INK2);
            String t = r == busy && !progress.isEmpty() ? progress : r.text;
            g.text(g.fit(t, (int) (13 * k), sw), bx - 12f * k, y + h * 0.5f, (int) (13 * k),
                r == busy ? Gfx.INK1 : r.state == SAME ? Gfx.OK : r.state == NEWER ? Gfx.SYNC : Gfx.INK3, 2);
            if (busy != null) continue;
            if (im.click(new Im.Pair("hub-open", i), x, y, bx - x, h) && !s.dragging) go = r.e;
            if (r.state != SAME && im.button(new Im.Pair("hub-pull", i), bx, y + 3f * k, bw, h - 6f * k, "拉取",
                r.state == NEWER || r.state == ABSENT ? Im.PRIMARY : Im.NORMAL, (int) (14 * k)) && !s.dragging) {
                pull = r;
            }
        }
        im.popClip();
        if (pull != null) start(pull);
        else if (go != null) open(go);
    }

    /** The 认领表: a line per song, a cell per difficulty. */
    private void board(float x, float y0, float w, float k) {
        float headH = 26f * k, rowH = 54f * k, h = rowH - 6f * k, nameW = w * 0.22f, top = y0 + headH;
        Difficulty[] ds = Difficulty.values();
        float cw = (w - nameW) / ds.length;
        for (int c = 0; c < ds.length; c++) {
            g.text(Gfx.diffName(ds[c]), x + nameW + c * cw + 12f * k, y0 + headH * 0.4f, (int) (13 * k), Gfx.DIFF[c]);
        }
        List<Line> board = shownLines();
        if (board.isEmpty()) g.text("没有符合的谱", x + 4f, top + 20f * k, (int) (14 * k), Gfx.INK3);
        Scroll s = scrolls[1];
        s.update(im, x, top, w, Gfx.H - top, board.size() * rowH + 8f);
        im.pushClip(x, top, w, Gfx.H - top);
        ChartHub.Entry go = null;
        for (int i = 0; i < board.size(); i++) {
            float y = top + i * rowH - s.at;
            if (y > Gfx.H || y + h < top) continue;
            g.text(g.fit(board.get(i).song, (int) (14 * k), nameW - 14f * k), x + 4f, y + h * 0.5f,
                (int) (14 * k), Gfx.INK1);
            for (int c = 0; c < ds.length; c++) {
                ChartHub.Entry e = board.get(i).charts[c];
                float cx = x + nameW + c * cw, bw = cw - 6f * k, room = bw - 20f * k;
                box(cx, y, bw, h, bw);
                String more = e.owner + (e.version == 0 ? "" : (e.owner.isEmpty() ? "v" : " · v") + e.version)
                    + (e.comments == 0 ? "" : " · 留言 " + e.comments);
                g.text(ChartHub.STATES[e.state], cx + 12f * k, y + h * (more.isEmpty() ? 0.5f : 0.32f), (int) (13 * k),
                    STATE[e.state]);
                g.text(g.fit(more, (int) (12 * k), room), cx + 12f * k, y + h * 0.71f, (int) (12 * k), Gfx.INK2);
                if (!shows(e)) g.rrect(cx, y, bw, h, 8f, Gfx.BG, 0.7f);      // here only for its song's other charts
                if (im.click(new Im.Pair("hub-cell", i * ds.length + c), cx, y, bw, h) && !s.dragging) go = e;
            }
        }
        im.popClip();
        if (go != null) open(go);
    }

    /** A box that lights up while the mouse is over its first {@code hotW}, the part that opens the chart. */
    private void box(float x, float y, float w, float h, float hotW) {
        boolean hot = im.hover(x, y, hotW, h);
        if (hot) im.cursor(Cursor.SystemCursor.Hand);
        g.box(x, y, w, h, 8f, hot ? Gfx.ITEM_ON : Gfx.ITEM, Gfx.ITEM_LINE);
    }

    private void open(ChartHub.Entry e) {
        open = new HubChart(app, e, nick, invite);
    }

    private void start(Row r) {
        busy = r;
        progress = "";
        new ChartPull(app, r.e, r.song, t -> progress = t, song -> {
            busy = null;
            back = song;
            for (Row o : rows) compare(o);                  // the songs were read again
            im.toast("已拉取 " + r.e.song + " · " + Gfx.diffName(r.e.diff) + " v" + r.e.version);
        }, why -> {
            busy = null;
            if (!why.isEmpty()) {
                im.open(new Im.Modal("没拉下来", why, new String[]{"好"}, (b, t) -> { }));
            }
        }).start();
    }

    /** One scrolling list: the wheel, or a finger (or the mouse) dragged up or down it, which then presses nothing. */
    static final class Scroll {
        private static final Object DRAG = new Object();
        /** How far down it is, and whether the finger down on it is scrolling. */
        float at;
        boolean dragging;
        private float fromY = Float.NaN, fromAt;

        /** Reads the input for the list shown in x, y, w, h, whose lines are {@code all} high together. */
        void update(Im im, float x, float y, float w, float h, float all) {
            boolean over = im.inside(x, y, w, h) && !im.modalOpen();
            if (over) at += im.wheel * 60f;
            if (im.pressed && over) {
                fromY = im.my;
                fromAt = at;
                dragging = false;
            }
            if (!im.down) fromY = Float.NaN;
            if (!Float.isNaN(fromY)) {
                if (Math.abs(im.my - fromY) > 10f) dragging = true;
                if (dragging) {
                    at = fromAt - (im.my - fromY);
                    im.active = DRAG;
                }
            }
            at = MathUtils.clamp(at, 0f, Math.max(0f, all - h));
        }
    }

    @Override
    public void close(Runnable quit) {
        quit.run();
    }

    @Override
    public void dispose() {
        closed = true;
    }
}
