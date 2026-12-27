package org.kelvinizer.charter;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 「上传到谱面库」（Kelvin 2026-12-22）：把整首歌打成 zip，传到 K&amp;K 谱面库里这个难度的下一个版本；上面写着谱面库现在的最新版，
 * 别人传了更新的就能在这里「拉取」，直接上传会先提醒。署名用登录页填的昵称（{@link LoginScreen}）；邀请码在
 * {@code assets/library-invite.txt} 里，随安装包走，不提交到 git；没有这个文件，或者它被谱面库拒绝（换过邀请码），才多出一格手填，
 * 记在这台设备的应用设置里。
 * The 上传到谱面库 page: zips the whole song and sends it to the K&amp;K chart library ({@link ChartHub}) as the next
 * version of this difficulty. It shows the library's newest version, which 拉取 brings here ({@link ChartPull}); an
 * upload over someone else's newer one asks first. Signed with the login page's nickname ({@link LoginScreen}); the
 * invite code comes with the package in {@code assets/library-invite.txt}, which git ignores. Without that file, or
 * once the library refuses its code (it was changed), a field asks for one, kept in this device's preferences.
 */
final class ChartUpload {
    private final CharterApp app;
    private final Im im;
    private final Gfx g;
    private final Session s;
    /** Runs on the GL thread once the library has taken the version. */
    private final Runnable uploaded;
    private final String nick = LoginScreen.nickname();
    private String invite = ChartHub.typedInvite(), note = "";
    /** The invite code is typed by hand, not the packaged one. */
    private boolean askInvite;
    private volatile String status = "";
    /** What the library holds of this chart: the first line, and the version 拉取 would bring (null = none newer). */
    private String latest = "正在看谱面库里的最新版…";
    private ChartHub.Entry newer;
    /** The library refused because of someone's newer version: the button now says so. */
    private boolean over;
    private boolean busy, done, failed;
    boolean closed;

    ChartUpload(CharterApp app, Session s, Runnable uploaded) {
        this.app = app;
        this.im = app.im;
        this.g = app.g;
        this.s = s;
        this.uploaded = uploaded;
        String packaged = ChartHub.packagedInvite();
        askInvite = !invite.isEmpty() || packaged.isEmpty();
        if (!askInvite) invite = packaged;
        look();
    }

    /** Asks the library in the background which version it holds. */
    private void look() {
        if (nick.isEmpty() || invite.isEmpty()) {
            latest = "";
            return;
        }
        String code = invite;
        Thread t = new Thread(() -> {
            String line;
            ChartHub.Entry e = null;
            try {
                e = ChartHub.find(ChartHub.list(nick, code), s.song, s.diff);
                line = e == null ? "谱面库里还没有这张谱。" : "谱面库最新：v" + e.version + " · " + e.nick + " · " + when(e.time)
                    + (e.note.isEmpty() ? "" : " · " + e.note);
            } catch (IOException | RuntimeException x) {
                line = x instanceof ChartHub.Refused ? x.getMessage() : "看不了谱面库：" + x.getMessage();
            }
            String text = line;
            ChartHub.Entry found = e;
            Gdx.app.postRunnable(() -> {
                latest = text;
                newer = found != null && found.version != ChartHub.have(s.song, s.diff) ? found : null;
            });
        }, "charter-look");
        t.setDaemon(true);
        t.start();
    }

    static String when(long time) {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT).format(new Date(time));
    }

    /** Draws the page and handles its input; it has the whole canvas until {@link #closed}. */
    void page() {
        float k = Gfx.PHONE ? 1.6f : Gfx.TABLET ? 1.3f : 1f;
        float w = 620f * k, x = (Gfx.W - w) * 0.5f, h = 40f * k, y = 44f * k;
        int size = (int) (14 * k);
        g.text("上传到谱面库 · " + s.song.name() + " · " + Gfx.diffName(s.diff), x, y, (int) (18 * k), Gfx.INK1);
        g.wrap("整首歌（谱面、音乐、曲绘）打包传上去，算这个难度的一个新版本。普通保存不算版本。", x, y + 24f * k, w,
            (int) (13 * k), Gfx.INK2);
        y += 74f * k;
        if (!done) {
            int had = ChartHub.have(s.song, s.diff);
            boolean pull = newer != null && !busy;
            g.text(g.fit(latest + (had > 0 && newer != null ? "（本地是 v" + had + "）" : ""), (int) (13 * k),
                w - (pull ? 130f * k : 0f)), x, y + h * 0.5f, (int) (13 * k), newer != null ? Gfx.SYNC : Gfx.INK2);
            if (pull && im.button("up-pull", x + w - 120f * k, y, 120f * k, h, "拉取 v" + newer.version, Im.NORMAL,
                size)) {
                pull();
            }
        }
        y += 50f * k;
        g.text("昵称", x, y + h * 0.5f, (int) (14 * k), Gfx.INK2);
        float nw = g.text(nick.isEmpty() ? "还没填" : nick, x + 100f * k, y + h * 0.5f, (int) (14 * k), Gfx.INK1);
        g.text("在选歌界面改", x + 116f * k + nw, y + h * 0.5f, (int) (12 * k), Gfx.INK3);
        String v;
        if (askInvite) {
            y += 50f * k;
            v = row("up-invite", "邀请码", invite, x, y, w, h, k);
            if (v != null) invite = v.trim();
        }
        v = row("up-note", "提交消息", note, x, y + 50f * k, w, h, k);
        if (v != null) note = v.trim();
        y += 110f * k;
        if (!busy && !done && im.button("up-go", x + 90f * k, y, 160f * k, h, over ? "仍然上传" : "上传",
            over ? Im.DANGER : Im.PRIMARY, size)) {
            start();
        }
        if (!busy && (im.button("up-close", x + (done ? 90f : 262f) * k, y, 110f * k, h, "关闭", Im.NORMAL, size)
            || im.key(Input.Keys.ESCAPE) && !im.modalOpen() || im.key(Input.Keys.BACK) && !im.modalOpen())) {
            closed = true;
        }
        if (!status.isEmpty()) {
            g.wrap(status, x + 90f * k, y + 56f * k, w - 90f * k, size, failed ? Gfx.SYNC : done ? Gfx.OK : Gfx.INK1);
        }
    }

    private String row(String id, String name, String value, float x, float y, float w, float h, float k) {
        g.text(name, x, y + h * 0.5f, (int) (14 * k), Gfx.INK2);
        if (busy || done) {
            g.text(value, x + 100f * k, y + h * 0.5f, (int) (14 * k), Gfx.INK3);
            return null;
        }
        return im.field(id, x + 90f * k, y, w - 90f * k, h, value, "", false);
    }

    /** 拉取: the library's version in place of this chart, then the editor opens it again. */
    private void pull() {
        busy = true;
        failed = false;
        new ChartPull(app, newer, s.song, t -> status = t, song -> {
            try {
                app.show(new EditorScreen(app, Session.open(app.lib, song, s.diff)));
                im.toast("已换成谱面库的 v" + newer.version + "，原来那份在「回溯」里");
            } catch (Exception e) {
                app.show(new LibraryScreen(app, song));
                im.toast("拉下来的谱打不开：" + e.getMessage());
            }
        }, why -> {
            busy = false;
            failed = !why.isEmpty();
            status = why;
        }).start();
    }

    private void start() {
        failed = true;
        if (nick.isEmpty() || invite.isEmpty()) {
            status = nick.isEmpty() ? "先回选歌界面填昵称。" : "先填邀请码（问 Kelvin 要）。";
            return;
        }
        failed = false;
        busy = true;
        status = "正在打包…";
        String code = invite, what = note, diff = ChartHub.name(s.diff);
        int had = ChartHub.have(s.song, s.diff);
        boolean force = over;
        Thread t = new Thread(() -> {
            int version = 0;
            String err = null;
            boolean login = false, newerThere = false;
            try {
                version = ChartHub.upload(s.song, diff, s.lib.packSong(s.song), nick, code, what, had, force,
                    m -> status = m);
            } catch (ChartHub.Refused e) {
                err = e.newer ? e.getMessage() + "，比你这份新。可以先「拉取」看看再改；仍然上传的话会成为再下一版，"
                    + "那一版也还留着。" : e.getMessage();
                login = e.login;
                newerThere = e.newer;
            } catch (IOException | RuntimeException e) {
                Gdx.app.error("Charter", "upload failed: " + e);
                err = "上传失败：" + e.getMessage();
            }
            int ver = version;
            String why = err;
            boolean ask = login, there = newerThere;
            Gdx.app.postRunnable(() -> {
                if (ask) askInvite = true;
                if (there && !over) look();
                over |= there;
                finish(code, ver, why);
            });
        }, "charter-upload");
        t.setDaemon(true);
        t.start();
    }

    private void finish(String code, int version, String err) {
        busy = false;
        failed = err != null;
        done = !failed;
        status = failed ? err : "传上去了" + (version == 0 ? "" : "，这是 v" + version) + "。大家在制谱器的「谱面库」里就能拉取。";
        if (failed) return;
        if (askInvite) ChartHub.keepInvite(code);
        uploaded.run();
        if (version > 0) ChartHub.mark(s.song, s.diff, version);    // after the save that counts the 迭代
    }
}
