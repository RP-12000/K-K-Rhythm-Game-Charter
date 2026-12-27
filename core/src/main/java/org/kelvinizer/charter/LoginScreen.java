package org.kelvinizer.charter;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.Preferences;

import java.text.Normalizer;
import java.util.Locale;

/**
 * 登录界面（Kelvin 2026-12-22）：第一次打开时填一个昵称，填了才进选歌界面；以后在选歌界面点昵称也回到这一页来改。昵称记在这台设备
 * 的应用设置里，上传到谱面库时用它署名，和谱面信息里的「谱师」是两回事，互不影响。
 * The login page (Kelvin 2026-12-22): the first start asks for a nickname before the library opens; clicking the
 * nickname in the library comes back here to change it. It is kept in this device's preferences and signs what is
 * sent to the chart library ({@link ChartUpload}); a chart's own 谱师 is a separate text that it never touches.
 */
final class LoginScreen implements CharterApp.View {
    /** The chart library's own limit for a nickname. */
    private static final int MAX = 20;
    private static final String NICK = "nick", ASKED = "nickAsked";

    private final CharterApp app;
    private final Im im;
    private final Gfx g;
    /** Where a change came from and goes back to: the selected song (the first login has neither). */
    private final Library.Song back;
    private final boolean first;
    private String nick = nickname(), error = "";

    /** @param first the first start: no way past the page without a nickname; else a change, back to {@code back} */
    LoginScreen(CharterApp app, boolean first, Library.Song back) {
        this.app = app;
        this.im = app.im;
        this.g = app.g;
        this.first = first;
        this.back = back;
        if (!Gfx.TABLET) im.focusOn("login-nick");          // a touch screen would open its text box at once
    }

    private static Preferences prefs() {
        return Gdx.app.getPreferences("kk-chart-library");  // the upload page's: a nickname typed there is kept
    }

    /** @return this device's nickname, or "" */
    static String nickname() {
        return prefs().getString(NICK, "");
    }

    /** @return true once the login page has taken a nickname on this device */
    static boolean done() {
        return prefs().getBoolean(ASKED, false) && !nickname().isEmpty();
    }

    /** @return {@code raw} trimmed, or null when the chart library would refuse it (its {@code cleanName} rule) */
    static String clean(String raw) {
        String s = Normalizer.normalize(raw, Normalizer.Form.NFC).trim();
        if (s.isEmpty() || s.length() > MAX || s.startsWith(".") || s.endsWith(".")
            || !s.equals(s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", ""))
            || s.toUpperCase(Locale.ROOT).matches("(CON|PRN|AUX|NUL|COM\\d|LPT\\d)(\\..*)?")) {
            return null;
        }
        return s;
    }

    @Override
    public void frame(float dt) {
        float k = Gfx.PHONE ? 1f : Gfx.TABLET ? 1.3f : 1.4f;
        float w = 440f * k, h = 330f * k, x = (Gfx.W - w) * 0.5f, y = (Gfx.H - h) * 0.5f, pad = 32f * k;
        g.box(x, y, w, h, 14f, Gfx.BAR, Gfx.ITEM_LINE);
        g.text("K&K CHARTER", x + w * 0.5f, y + 44f * k, (int) (22 * k), Gfx.INK1, 1);
        g.text(CharterApp.VERSION, x + w * 0.5f, y + 70f * k, (int) (12 * k), Gfx.INK3, 1);
        float fy = y + 118f * k, fh = 40f * k;
        g.text(first ? "先填一个昵称" : "改昵称", x + pad, fy - 16f * k, (int) (14 * k), Gfx.INK2);
        String v = im.field("login-nick", x + pad, fy, w - 2f * pad, fh, nick, "", false,
            error.isEmpty() ? null : Gfx.BAD);
        if (v != null) {
            nick = v;
            error = "";
        }
        float ty = fy + fh + 12f * k;
        if (error.isEmpty()) {
            g.wrap("上传到谱面库时用它署名，大家都看得到。和谱面里的「谱师」是分开的。"
                + (first ? "以后可以在选歌界面改。" : ""), x + pad, ty, w - 2f * pad, (int) (12 * k), Gfx.INK3);
        } else {
            g.wrap(error, x + pad, ty, w - 2f * pad, (int) (12 * k), Gfx.BAD);
        }
        float bh = 42f * k, by = y + h - 28f * k - bh, bw = first ? w - 2f * pad : (w - 2f * pad - 12f) * 0.5f;
        boolean go = im.button("login-go", x + w - pad - bw, by, bw, bh, first ? "进入" : "保存", Im.PRIMARY,
            (int) (15 * k));
        if (!im.modalOpen() && (im.key(Input.Keys.ENTER) || im.key(Input.Keys.NUMPAD_ENTER))) go = true;
        if (go) {
            save();
            return;
        }
        if (first) return;
        if (im.button("login-back", x + pad, by, bw, bh, "取消", Im.NORMAL, (int) (15 * k))
            || !im.modalOpen() && (im.key(Input.Keys.ESCAPE) || im.key(Input.Keys.BACK))) {
            app.show(new LibraryScreen(app, back));
        }
    }

    private void save() {
        String n = clean(nick);
        if (n == null) {
            error = nick.trim().isEmpty() ? "昵称不能空着。"
                : "最多 " + MAX + " 个字，不能带 \\ / : * ? \" < > |，开头结尾不能是句点。";
            return;
        }
        Preferences p = prefs();
        p.putString(NICK, n);
        p.putBoolean(ASKED, true);
        p.flush();
        app.show(new LibraryScreen(app, back));
    }

    @Override
    public void close(Runnable quit) {
        quit.run();
    }

    @Override
    public void dispose() {
    }
}
