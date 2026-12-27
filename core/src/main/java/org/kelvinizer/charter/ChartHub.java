package org.kelvinizer.charter;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.files.FileHandle;
import org.kelvinizer.library.Difficulty;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * 和 K&amp;K 谱面库（Chart Server 项目）打交道的部分：找当天的地址、登录、列出每张谱的最新版、上传、下载、认领、改状态、留言；还记着本地每张谱是从谱面库
 * 第几版来的，用来判断有没有新版本、有没有没上传的修改。联网的方法都会等，别在画图线程上调用。
 * The connection to the K&amp;K chart library (the Chart Server project): finds the day's address, signs in, lists
 * the newest version of every chart, uploads, downloads, claims, sets states and comments. The library's address
 * changes at every start, so it is read from the fixed entrance on GitHub Pages first. It also keeps, per chart,
 * which version the local file came from, which tells whether there is a newer one and whether the local file has
 * changes nobody uploaded. The network methods block: call them off the GL thread.
 */
final class ChartHub {
    /** Where the day's address is, tried in this order (the second is the same file straight from the repository). */
    private static final String[] ENTRANCES = {"https://rp-12000.github.io/kk-charts/url.txt",
        "https://raw.githubusercontent.com/RP-12000/kk-charts/main/url.txt"};
    /** The invite code goes only to an address of this shape. */
    private static final Pattern ADDRESS = Pattern.compile("https://[a-z0-9-]+\\.trycloudflare\\.com");
    /** The server's own limit. */
    private static final long MAX_BYTES = 30L * 1024L * 1024L;
    private static final String CLOSED = "谱面库现在连不上。可能是 Ivancity 的电脑没开；刚启动的话等一两分钟再试。";
    private static final String OLD = "谱面库的程序还是旧的，请 Kelvin 把它关掉重开一次。";

    /** The signed-in address of this run (null = not yet), and who signed in. */
    private static String base, cookie, signedAs;

    private ChartHub() {
    }

    /** The library's states of a chart, by index (the server's {@code STATES}). */
    static final String[] STATES = {"没人写", "写作中", "待测试", "定稿"};

    /** One version of a chart; in {@link #list} the newest one, with the chart's state (version 0 = none yet). */
    static final class Entry {
        String song, note = "", nick = "", ext = "", owner = "";
        Difficulty diff;
        int version, state, comments;
        long time, size;
    }

    /** A comment on a chart; {@code version} 0 = on none. */
    static final class Comment {
        String nick, text;
        int version;
        long time;
    }

    /** Everything the library has on one chart, newest first. */
    static final class Chart {
        int state;
        String owner = "";
        final List<Entry> versions = new ArrayList<>();
        final List<Comment> comments = new ArrayList<>();
    }

    /** A refusal with a message to show as it is. */
    static final class Refused extends IOException {
        private static final long serialVersionUID = 1L;
        /** The library refused the nickname or the invite code. */
        final boolean login;
        /** Someone else's newer version is there. */
        final boolean newer;

        Refused(String message) {
            this(message, false, false);
        }

        Refused(String message, boolean login, boolean newer) {
            super(message);
            this.login = login;
            this.newer = newer;
        }
    }

    // ------------------------------------------------------------------ what this device knows

    private static Preferences prefs() {
        return Gdx.app.getPreferences("kk-chart-library");
    }

    /** @return the invite code this Charter was packaged with, or "" */
    static String packagedInvite() {
        try {
            FileHandle f = Gdx.files.internal("library-invite.txt");
            return f.exists() ? f.readString("UTF-8").trim() : "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** @return the invite code typed on this device, or "" */
    static String typedInvite() {
        return prefs().getString("invite", "");
    }

    static void keepInvite(String code) {
        Preferences p = prefs();
        p.putString("invite", code);
        p.flush();
    }

    /** @return {@code name} as the library writes a song's name (its {@code cleanName} rule) */
    static String clean(String name) {
        String s = Normalizer.normalize(name, Normalizer.Form.NFC).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "").trim();
        while (s.endsWith(".") || s.endsWith(" ")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** @return the difficulty's name in the library: its chart file's name without extension */
    static String name(Difficulty d) {
        String f = d.fileName();
        return f.substring(0, f.length() - ".json".length());
    }

    private static String key(Library.Song s, Difficulty d) {
        return "have/" + s.id + "/" + name(d);
    }

    /** @return the library version the local chart came from or went up as, 0 = none */
    static int have(Library.Song s, Difficulty d) {
        String v = prefs().getString(key(s, d), "");
        try {
            return v.isEmpty() ? 0 : Integer.parseInt(v.split(":")[0]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** @return whether the local chart file differs from what {@link #mark} saw */
    static boolean edited(Library.Song s, Difficulty d) {
        String[] v = prefs().getString(key(s, d), "").split(":");
        return v.length < 2 || !v[1].equals(md5(s.diffs[d.ordinal()].file));
    }

    /** The local chart file now is the library's version {@code version}. */
    static void mark(Library.Song s, Difficulty d, int version) {
        Preferences p = prefs();
        p.putString(key(s, d), version + ":" + md5(s.diffs[d.ordinal()].file));
        p.flush();
    }

    /**
     * Drops what is noted of difficulty {@code name} of the song folder {@code id} when the file is the Charter's own
     * chart ({@code official}, its MD5) now and not what {@link #mark} saw.
     */
    static void forget(String id, String name, String official, java.io.File f) {
        Preferences p = prefs();
        String k = "have/" + id + "/" + name, v = p.getString(k, "");
        if (v.isEmpty() || v.endsWith(":" + official) || !official.equals(md5(new FileHandle(f)))) return;
        p.remove(k);
        p.flush();
    }

    private static String md5(FileHandle f) {
        try {
            StringBuilder b = new StringBuilder();
            for (byte x : MessageDigest.getInstance("MD5").digest(f.readBytes())) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Exception e) {
            return "?";
        }
    }

    // ------------------------------------------------------------------ network

    /** @return every chart the library has something on */
    static List<Entry> list(String who, String code) throws IOException {
        List<Entry> out = new ArrayList<>();
        for (String[] c : rows(fetch(who, code, "/list"))) {
            if (c.length < 8) continue;
            Entry e = version(c[0], difficulty(c[1]), c, 2);
            if (c.length > 10) {
                e.state = state(c[8]);
                e.owner = c[9];
                e.comments = Integer.parseInt(c[10]);
            }
            if (e.diff != null) out.add(e);
        }
        return out;
    }

    /** @return the newest version of one chart in {@code all}, or null */
    static Entry find(List<Entry> all, Library.Song s, Difficulty d) {
        for (Entry e : all) if (e.version > 0 && e.diff == d && e.song.equalsIgnoreCase(clean(s.name()))) return e;
        return null;
    }

    /** @return state, versions and comments of one chart; empty when the library has never heard of it */
    static Chart chart(String who, String code, String song, Difficulty d) throws IOException {
        Chart out = new Chart();
        for (String[] c : rows(fetch(who, code, "/chart?song=" + enc(song) + "&diff=" + enc(name(d))))) {
            if (c[0].equals("info")) {
                out.state = state(c[1]);
                out.owner = c[2];
            } else if (c[0].equals("v")) {
                out.versions.add(0, version(song, d, c, 1));
            } else if (c[0].equals("c")) {
                Comment m = new Comment();
                m.version = Integer.parseInt(c[1]);
                m.nick = c[2];
                m.time = Long.parseLong(c[3]);
                m.text = c[4];
                out.comments.add(0, m);
            }
        }
        return out;
    }

    /** Takes over a chart; one nobody uploaded yet too. */
    static void claim(String who, String code, String song, Difficulty d) throws IOException {
        post(who, code, "/claim", song, d, "&new=1");
    }

    static void setState(String who, String code, String song, Difficulty d, int state) throws IOException {
        post(who, code, "/state", song, d, "&s=" + state);
    }

    static void comment(String who, String code, String song, Difficulty d, int version, String text)
        throws IOException {
        post(who, code, "/comment", song, d, "&new=1&v=" + version + "&text=" + enc(text));
    }

    /** Runs {@code job} off the GL thread, then one of the other two on it ({@code failed} with a text to show). */
    static <T> void run(Callable<T> job, Consumer<T> done, Consumer<Exception> failed) {
        Thread t = new Thread(() -> {
            try {
                T got = job.call();
                Gdx.app.postRunnable(() -> done.accept(got));
            } catch (Exception e) {
                Exception x = e instanceof Refused ? e : new IOException("谱面库没连上：" + e.getMessage());
                Gdx.app.postRunnable(() -> failed.accept(x));
            }
        }, "charter-hub");
        t.setDaemon(true);
        t.start();
    }

    /** Fills a version from the cells number, who, when, message, type, size, which start at {@code i}. */
    private static Entry version(String song, Difficulty d, String[] c, int i) {
        Entry e = new Entry();
        e.song = song;
        e.diff = d;
        e.version = Integer.parseInt(c[i]);
        e.nick = c[i + 1];
        e.time = Long.parseLong(c[i + 2]);
        e.note = c[i + 3].replace('\n', ' ').replace('\t', ' ');
        e.ext = c[i + 4];
        e.size = Long.parseLong(c[i + 5]);
        return e;
    }

    private static Difficulty difficulty(String name) {
        for (Difficulty d : Difficulty.values()) if (name(d).equals(name)) return d;
        return null;
    }

    private static int state(String s) {
        return Math.max(0, Math.min(STATES.length - 1, Integer.parseInt(s)));
    }

    private static List<String[]> rows(String text) {
        List<String[]> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            if (line.isEmpty()) continue;
            String[] c = line.split("\t", -1);
            for (int i = 0; i < c.length; i++) c[i] = unescape(c[i]);
            out.add(c);
        }
        return out;
    }

    private static String unescape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 == s.length()) {
                b.append(c);
                continue;
            }
            char n = s.charAt(++i);
            b.append(n == 't' ? '\t' : n == 'n' ? '\n' : n);
        }
        return b.toString();
    }

    /** Downloads the version of {@code e} into {@code to}; {@link #list} has signed in before. */
    static void download(Entry e, File to, Consumer<String> status) throws IOException {
        HttpURLConnection c = open(base + "/dl?song=" + enc(e.song) + "&diff=" + enc(name(e.diff)) + "&v=" + e.version);
        try {
            c.setInstanceFollowRedirects(false);
            c.setReadTimeout(60000);
            c.setRequestProperty("Cookie", cookie);
            if (c.getResponseCode() != 200) throw new Refused("这一版下载不了，回去刷新一下列表再试。");
            long all = c.getContentLength(), got = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(to)) {
                byte[] buf = new byte[1 << 15];
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    got += n;
                    if (got > MAX_BYTES) throw new Refused("文件太大，没有下载。");
                    status.accept(all > 0 ? "正在下载 " + got * 100L / all + "%…" : "正在下载…");
                }
            }
            if (all > 0 && got != all) throw new Refused("下载到一半断了，再试一次。");
        } finally {
            c.disconnect();
        }
    }

    /**
     * Sends {@code zip} as the next version of a chart.
     *
     * @param had   the version the local chart came from (0 = none): someone else's newer one is refused
     *              ({@link Refused#newer}) unless {@code force}
     * @return the new version's number, or 0 when the library did not say
     */
    static int upload(Library.Song s, String diff, File zip, String who, String code, String note, int had,
                      boolean force, Consumer<String> status) throws IOException {
        if (zip.length() > MAX_BYTES) throw new Refused("这首歌打包后超过 30 MB，谱面库收不了。");
        status.accept("正在连谱面库…");
        connect(who, code);
        HttpURLConnection c = open(base + "/upload?song=" + enc(s.name()) + "&diff=" + enc(diff) + "&note=" + enc(note)
            + "&base=" + had + (force ? "&force=1" : "") + "&name=song.zip");
        try {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setReadTimeout(120000);                       // the tunnel hands the whole file on before it answers
            c.setRequestProperty("Cookie", cookie);
            c.setRequestProperty("Content-Type", "application/octet-stream");
            c.setFixedLengthStreamingMode(zip.length());
            try (InputStream in = new FileInputStream(zip); OutputStream out = c.getOutputStream()) {
                byte[] buf = new byte[1 << 15];
                long sent = 0;
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    sent += n;
                    status.accept("正在上传 " + sent * 100L / zip.length() + "%…");
                }
            }
            int r = c.getResponseCode();
            if (r == 200) {
                String v = c.getHeaderField("X-Chart-Version");
                return v == null ? 0 : Integer.parseInt(v);
            }
            if (r == 409) throw new Refused(body(c), false, true);
            throw new Refused(r == 400 || r == 413 ? body(c) : r >= 500 ? CLOSED : "谱面库没有收下（" + r + "）。");
        } finally {
            c.disconnect();
        }
    }

    private static void connect(String who, String code) throws IOException {
        base = null;
        String a = address();
        cookie = login(a, who, code);
        signedAs = who;
        base = a;
    }

    /** @return the day's address of the library, from the first entrance that answers */
    private static String address() throws IOException {
        String fixed = System.getProperty("kk.library");    // a library on this computer, for tests
        if (fixed != null) return fixed;
        for (String e : ENTRANCES) {
            HttpURLConnection c = null;
            try {
                c = open(e + "?" + System.currentTimeMillis());
                if (c.getResponseCode() != 200) continue;
                String a = body(c).trim();
                if (ADDRESS.matcher(a).matches()) return a;
            } catch (IOException ignored) {
                // try the next one
            } finally {
                if (c != null) c.disconnect();
            }
        }
        throw new Refused("读不到谱面库今天的地址。看看这台设备能不能上网；能的话可能是 GitHub 打不开，换个网络再试。");
    }

    /** Signs in the way the web page does. @return the cookie to send with every request */
    private static String login(String base, String who, String code) throws IOException {
        HttpURLConnection c = open(base + "/login");
        try {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (OutputStream out = c.getOutputStream()) {
                out.write(("nick=" + enc(who) + "&invite=" + enc(code)).getBytes("UTF-8"));
            }
            int r = c.getResponseCode();
            String cookie = c.getHeaderField("Set-Cookie");
            if (r == 303 && cookie != null) return cookie.split(";", 2)[0];
            if (r == 403) throw new Refused("谱面库没让进：邀请码不对（可能换过了）。", true, false);
            throw new Refused(CLOSED);
        } catch (Refused e) {
            throw e;
        } catch (IOException e) {
            throw new Refused(CLOSED);                      // yesterday's address, or the computer is off
        } finally {
            c.disconnect();
        }
    }

    /** Reads a page, signing in first when needed. */
    private static String fetch(String who, String code, String path) throws IOException {
        if (base != null && who.equals(signedAs)) {
            try {
                return get(path);
            } catch (IOException e) {
                // the library was started again since: a new address
            }
        }
        connect(who, code);
        return get(path);
    }

    /** Sends one of the web page's forms. Never sent twice by itself, or a comment could stand there twice. */
    private static void post(String who, String code, String path, String song, Difficulty d, String more)
        throws IOException {
        if (base == null || !who.equals(signedAs)) connect(who, code);
        HttpURLConnection c = open(base + path);
        try {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Cookie", cookie);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (OutputStream out = c.getOutputStream()) {
                out.write(("song=" + enc(song) + "&diff=" + enc(name(d)) + more).getBytes("UTF-8"));
            }
            int r = c.getResponseCode();
            if (r == 303) return;                           // the web page goes back to the chart here
            throw new Refused(r == 400 || r == 403 || r == 404 ? body(c) : CLOSED);
        } catch (Refused e) {
            throw e;
        } catch (IOException e) {
            base = null;                                    // the next try looks for the address again
            throw new Refused(CLOSED);
        } finally {
            c.disconnect();
        }
    }

    private static String get(String path) throws IOException {
        HttpURLConnection c = open(base + path);
        try {
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Cookie", cookie);
            int r = c.getResponseCode();
            if (r != 200) throw new Refused(r == 404 ? OLD : CLOSED);
            return body(c);
        } finally {
            c.disconnect();
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        return c;
    }

    private static String body(HttpURLConnection c) throws IOException {
        InputStream in = c.getResponseCode() < 400 ? c.getInputStream() : c.getErrorStream();
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream i = in) {
            byte[] buf = new byte[4096];
            for (int n; out.size() < 1 << 22 && (n = i.read(buf)) > 0; ) out.write(buf, 0, n);
        }
        return out.toString("UTF-8");
    }

    private static String enc(String v) throws IOException {
        return URLEncoder.encode(v, "UTF-8");
    }
}
