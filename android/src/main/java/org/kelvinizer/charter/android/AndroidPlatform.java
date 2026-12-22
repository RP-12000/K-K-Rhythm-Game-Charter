package org.kelvinizer.charter.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.database.Cursor;
import android.media.MediaPlayer;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.util.JsonReader;
import android.util.JsonToken;
import android.view.Gravity;
import android.view.WindowManager;
import android.webkit.MimeTypeMap;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Toast;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Music;
import com.badlogic.gdx.backends.android.AndroidApplication;
import com.badlogic.gdx.files.FileHandle;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.kelvinizer.charter.Platform;
import org.kelvinizer.library.Difficulty;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 安卓平板版的平台功能：第一次打开时把 APK 里带的谱面复制到应用的文件夹，用系统的文件选择器选音频和曲绘，
 * 「打开文件夹」显示文件夹在哪，播放速度用 MediaPlayer 调。同一台设备上装了游戏时，装好或更新后第一次打开先按
 * 游戏包体 → 本地 → 制谱器自带 的顺序把 Charts 更新一遍（2026-12-18）。
 * The Android tablet's platform services: copies the charts bundled in the APK into the app's folder (each song
 * once), picks files with the system's document picker, shows where a folder is for "open folder" and sets the
 * playback speed on the MediaPlayer. With the game on the same device, the first start after either app is installed
 * or updated first refreshes Charts from the game's own songs (Kelvin 2026-12-18: game, then local, then the
 * Charter's own): see {@link #refresh}.
 */
final class AndroidPlatform implements Platform {
    private static final int PICK = 0x4b4b;
    /** The songs already copied out of the APK, one {@code Charts/<song>} (or {@code Introduction}) per line. */
    private static final String SEEDED = "seeded.txt";
    /** The game's package, and the file noting both apps' install times at the last {@link #refresh}. */
    private static final String GAME = "org.kelvinizer", REFRESHED = "refreshed.txt", TUTORIAL = "Introduction";
    /** The song's own values (title, BPM, offset…), shared by its charts. */
    private static final String SONG = "song.json";
    /** Written once the 3D charts were cleared ({@link #purge3D}). */
    private static final String PURGED_3D = "purged3d.txt";
    /** 氷点 Deep at its right tempo, its asset, and the file written once it was put in place ({@link #retimeHyoten}). */
    private static final String HYOTEN = "氷点", HYOTEN_DEEP = "hyoten/Deep.json", HYOTEN_DONE = "hyoten280.txt";
    private static final int HYOTEN_BPM = 280;
    /** A chart file longer than this has notes (an empty one is about 120 bytes). */
    private static final int SMALL = 1 << 16;
    private final AndroidApplication app;
    /** The open picker's callback and allowed extensions (UI thread). */
    private Consumer<File> pending;
    private String[] pendingExts;
    private Field player;
    private boolean playerTried;
    /** The speed last set on a player: 1 until changed, so normal playback never touches PlaybackParams. */
    private float speedSet = 1f;

    AndroidPlatform(AndroidApplication app) {
        this.app = app;
        app.addAndroidEventListener(this::picked);
    }

    @Override
    public void textArea(String title, String value, Consumer<String> done) {
        app.runOnUiThread(() -> {
            EditText input = new EditText(app);
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
            input.setSingleLine(false);
            input.setGravity(Gravity.TOP | Gravity.START);
            input.setMinLines(4);
            input.setMaxLines(10);
            input.setImeOptions(EditorInfo.IME_FLAG_NO_ENTER_ACTION);
            input.setText(value);
            input.setSelection(input.length());
            ScrollView scroll = new ScrollView(app);
            int pad = Math.round(20f * app.getResources().getDisplayMetrics().density);
            scroll.setPadding(pad, pad / 2, pad, 0);
            scroll.addView(input);
            AlertDialog dialog = new AlertDialog.Builder(app)
                .setTitle(title)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    String text = input.getText().toString();
                    Gdx.app.postRunnable(() -> done.accept(text));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
            dialog.setOnShowListener(d -> {
                input.requestFocus();
                if (dialog.getWindow() != null)
                    dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                        | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            });
            dialog.show();
        });
    }

    /**
     * Copies {@code seed/Charts/*} and {@code seed/Introduction} from the APK into the app's folder: each one the
     * first time this APK brings it, and never over a folder that is already there (edits on the tablet stay; a
     * song moved to the trash does not come back).
     */
    @Override
    public void prepare() {
        FileHandle home = Gdx.files.absolute(System.getProperty("kk.home"));
        FileHandle list = home.child(SEEDED);
        ArrayList<String> done = new ArrayList<>();
        if (list.exists()) {
            for (String line : list.readString("UTF-8").split("\n")) {
                if (!line.trim().isEmpty()) done.add(line.trim());
            }
        }
        int before = done.size();
        refresh(home.file(), done);
        for (FileHandle song : Gdx.files.internal("seed/Charts").list()) {
            seed(song, home.child("Charts"), "Charts/" + song.name(), done);
        }
        FileHandle intro = Gdx.files.internal("seed/Introduction");
        if (intro.exists()) seed(intro, home, "Introduction", done);
        purge3D(home.file());
        retimeHyoten(home.file());
        if (done.size() == before) return;
        StringBuilder sb = new StringBuilder();
        for (String s : done) sb.append(s).append('\n');
        list.writeString(sb.toString(), false, "UTF-8");
    }

    /**
     * Once after either app is installed or updated, puts the game's songs into Charts (and its tutorial into
     * {@code Introduction}): every file the game has replaces the one here, except the charts worth editing here,
     * which stay when there is one here: a difficulty the game has empty (no notes), and the tutorial's. A song with
     * such a chart written here also keeps its {@code song.json}: the chart's beats count on the tempo and offset
     * there (Kelvin 2026-12-21: an update put 氷点 on the game's BPM and its chart ran at another speed). A file that
     * is replaced is first copied to {@code backups/<song>}, where 回溯 lists the charts. Nothing goes
     * back to the game by itself (Kelvin 2026-12-18): share the song and import the zip there.
     */
    private void refresh(File home, ArrayList<String> done) {
        PackageManager pm = app.getPackageManager();
        String stamp;
        AssetManager game;
        try {
            stamp = pm.getPackageInfo(app.getPackageName(), 0).lastUpdateTime + ":"
                + pm.getPackageInfo(GAME, 0).lastUpdateTime;
            game = app.createPackageContext(GAME, 0).getAssets();
        } catch (PackageManager.NameNotFoundException e) {
            return;                                                     // no game on this device
        }
        File mark = new File(home, REFRESHED);
        try {
            if (mark.isFile() && stamp.equals(new String(Files.readAllBytes(mark.toPath()), "UTF-8").trim())) return;
            String[] songs = game.list("Charts");
            for (String song : songs != null ? songs : new String[0]) {
                if (take(game, "Charts/" + song, new File(home, "Charts/" + song), home, false)
                    && !done.contains("Charts/" + song)) done.add("Charts/" + song);
            }
            if (take(game, TUTORIAL, new File(home, TUTORIAL), home, true) && !done.contains(TUTORIAL)) done.add(TUTORIAL);
            Files.write(mark.toPath(), stamp.getBytes("UTF-8"));
        } catch (IOException | RuntimeException e) {
            Gdx.app.error("Charter", "cannot take the game's charts: " + e);
        }
    }

    /**
     * Once, deletes every 3D chart (chart version 2.x) from the songs here (Kelvin 2026-12-21: 「3.3版本制谱器只做一次
     * 清空所有3D谱面数据的操作」, after a 51 MB one in a tablet's library filled its memory): the difficulty files of
     * {@code Charts}, {@code practice} and {@code Introduction} that carry {@code keys} and {@code lanes} and no
     * {@code notes}. Songs, music, jackets and the copies in {@code backups} stay. A file that cannot be read or
     * deleted is left, and the mark is written only when the whole pass ran.
     */
    private static void purge3D(File home) {
        File mark = new File(home, PURGED_3D);
        if (mark.isFile()) return;
        try {
            int gone = 0;
            ArrayList<File> songs = new ArrayList<>();
            for (String parent : new String[]{"Charts", "practice"}) {
                File[] dirs = new File(home, parent).listFiles();
                if (dirs != null) songs.addAll(Arrays.asList(dirs));
            }
            songs.add(new File(home, TUTORIAL));
            for (File song : songs) {
                File[] files = song.isDirectory() ? song.listFiles() : null;
                for (File f : files != null ? files : new File[0]) {
                    if (f.isFile() && isChart(f.getName()) && is3D(f) && f.delete()) gone++;
                }
            }
            Files.write(mark.toPath(), (gone + "\n").getBytes("UTF-8"));
        } catch (IOException | RuntimeException e) {
            Gdx.app.error("Charter", "cannot clear the 3D charts: " + e);
        }
    }

    /** @return true for a 3D chart: top-level {@code keys} and {@code lanes} arrays and no {@code notes} (streamed) */
    private static boolean is3D(File f) {
        boolean keys = false, lanes = false;
        try (JsonReader r = new JsonReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            r.setLenient(true);
            if (r.peek() != JsonToken.BEGIN_OBJECT) return false;
            r.beginObject();
            while (r.hasNext()) {
                String name = r.nextName();
                boolean array = r.peek() == JsonToken.BEGIN_ARRAY;
                if ("notes".equals(name)) return false;
                if ("keys".equals(name) && array) keys = true;
                if ("lanes".equals(name) && array) lanes = true;
                r.skipValue();
            }
            return keys && lanes;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Once, replaces a 氷点 Deep written at 140 BPM with the same chart at the song's 280 (Kelvin 2026-12-21) and sets
     * the song's tempo; the old chart and {@code song.json} are first copied to {@code backups}, so 回溯 lists the
     * chart. A Deep that is empty or already at 280 stays as it is.
     */
    private void retimeHyoten(File home) {
        File mark = new File(home, HYOTEN_DONE), dir = new File(home, "Charts/" + HYOTEN);
        if (mark.isFile()) return;
        try {
            File deep = new File(dir, "Deep.json"), song = new File(dir, SONG);
            byte[] fixed = Gdx.files.internal(HYOTEN_DEEP).readBytes();
            boolean old = deep.isFile() && song.isFile() && halfBeats(Files.readAllBytes(deep.toPath()), fixed);
            if (old) {
                File backups = new File(home, "backups/" + HYOTEN);
                keep(deep, backups);
                JSONObject o = new JSONObject(new String(Files.readAllBytes(song.toPath()), "UTF-8"));
                if (o.optDouble("bpm") != HYOTEN_BPM) {
                    keep(song, backups);
                    o.put("bpm", HYOTEN_BPM);
                    for (String k : new String[]{"previewStart", "previewEnd"}) {
                        if (o.has(k + "Beat")) o.put(k + "Ms", Math.round(o.optDouble("offsetMs", 0)
                            + o.getDouble(k + "Beat") * 60000 / HYOTEN_BPM));
                    }
                    Files.write(song.toPath(), o.toString(2).getBytes("UTF-8"));
                }
                Files.write(deep.toPath(), fixed);                      // last: until then the next start tries again
            }
            Files.write(mark.toPath(), (old + "\n").getBytes("UTF-8"));
        } catch (IOException | JSONException | RuntimeException e) {
            Gdx.app.error("Charter", "cannot put 氷点 Deep on its tempo: " + e);
        }
    }

    /** @return true when more of {@code chart}'s notes sit at half the beat of a note of {@code fixed} than on one */
    private static boolean halfBeats(byte[] chart, byte[] fixed) throws IOException, JSONException {
        JSONArray a = new JSONObject(new String(chart, "UTF-8")).optJSONArray("notes");
        JSONArray b = new JSONObject(new String(fixed, "UTF-8")).getJSONArray("notes");
        HashSet<String> at = new HashSet<>();
        for (int i = 0; i < b.length(); i++) at.add(spot(b.getJSONObject(i), 1));
        int half = 0, same = 0;
        for (int i = 0; a != null && i < a.length(); i++) {
            if (at.contains(spot(a.getJSONObject(i), 2))) half++;
            if (at.contains(spot(a.getJSONObject(i), 1))) same++;
        }
        return half > same;
    }

    /** @return the note's line, lane and beat (times {@code k}) as one key */
    private static String spot(JSONObject note, int k) {
        return note.optString("line") + "/" + note.optDouble("lane") + "/" + note.optDouble("beat") * k;
    }

    /** Copies one song folder of the game's; @return false when {@code asset} is not a folder */
    private static boolean take(AssetManager game, String asset, File dir, File home, boolean tutorial)
        throws IOException {
        String[] files = game.list(asset);
        if (files == null || files.length == 0) return false;
        boolean own = writtenHere(game, asset, files, dir, tutorial);
        for (String name : files) {
            File dst = new File(dir, name);
            String a = asset + "/" + name;
            if (dst.isFile() && isChart(name) && (tutorial || emptyIn(game, a))) continue;
            if (own && dst.isFile() && SONG.equalsIgnoreCase(name)) continue;
            try (InputStream in = game.open(a)) {
                if (same(in, dst)) continue;
            } catch (IOException e) {
                continue;                                               // a folder inside the song: not ours
            }
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot make " + dir);
            if (dst.isFile()) keep(dst, new File(home, "backups/" + dir.getName()));
            try (InputStream in = game.open(a); OutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
        }
        return true;
    }

    /**
     * Copies {@code f} into {@code dir} under the name {@link Library#backups} looks for (name-yyyyMMdd-HHmmss.ext).
     * When that fails the file is not replaced: the refresh stops and is tried again at the next start.
     */
    private static void keep(File f, File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot make " + dir);
        String name = f.getName(), stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
        int dot = name.lastIndexOf('.');
        if (dot < 0) dot = name.length();
        Files.copy(f.toPath(), new File(dir, name.substring(0, dot) + "-" + stamp + name.substring(dot)).toPath());
    }

    private static boolean isChart(String name) {
        for (Difficulty d : Difficulty.values()) if (d.fileName().equalsIgnoreCase(name)) return true;
        return false;
    }

    /** @return true when {@code dir} has a chart with notes that {@link #take} leaves as it is */
    private static boolean writtenHere(AssetManager game, String asset, String[] files, File dir, boolean tutorial)
        throws IOException {
        File[] here = dir.listFiles();
        for (File f : here != null ? here : new File[0]) {
            if (!f.isFile() || !isChart(f.getName())) continue;
            boolean kept = tutorial || !Arrays.asList(files).contains(f.getName())
                || emptyIn(game, asset + "/" + f.getName());
            if (!kept) continue;
            try (InputStream in = new FileInputStream(f)) {
                if (!empty(in)) return true;
            }
        }
        return false;
    }

    /** @return true when the game's chart has no notes */
    private static boolean emptyIn(AssetManager game, String asset) throws IOException {
        try (InputStream in = game.open(asset)) {
            return empty(in);
        }
    }

    /** @return true when the chart {@code in} reads has no notes */
    private static boolean empty(InputStream in) throws IOException {
        byte[] buf = new byte[SMALL + 1];
        int n = fill(in, buf);
        if (n > SMALL) return false;
        try {
            JSONArray notes = new JSONObject(new String(buf, 0, n, "UTF-8")).optJSONArray("notes");
            return notes == null || notes.length() == 0;
        } catch (JSONException e) {
            return false;
        }
    }

    /** @return true when {@code f} holds exactly what {@code in} reads */
    private static boolean same(InputStream in, File f) throws IOException {
        if (!f.isFile()) return false;
        byte[] x = new byte[1 << 16], y = new byte[1 << 16];
        try (InputStream b = new FileInputStream(f)) {
            while (true) {
                int n = fill(in, x), m = fill(b, y);
                if (n != m) return false;
                for (int i = 0; i < n; i++) if (x[i] != y[i]) return false;
                if (n < x.length) return true;
            }
        }
    }

    /** Reads until {@code buf} is full or the stream ends; @return the bytes read */
    private static int fill(InputStream in, byte[] buf) throws IOException {
        int n = 0;
        for (int r; n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0; ) n += r;
        return n;
    }

    private static void seed(FileHandle src, FileHandle parent, String key, ArrayList<String> done) {
        if (done.contains(key)) return;
        try {
            parent.mkdirs();
            if (!parent.child(src.name()).exists()) src.copyTo(parent);
            done.add(key);
        } catch (RuntimeException e) {
            Gdx.app.error("Charter", "cannot copy " + key + " out of the APK: " + e.getMessage());
        }
    }

    @Override
    public void pickFile(String title, String[] exts, Consumer<File> done) {
        app.runOnUiThread(() -> {
            // the major type of the first extension (audio/*, image/*): exact types would hide files a provider labels
            // differently (audio/wav, audio/x-wav); the extension is checked when the file comes back
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(exts[0]);
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(mime != null && mime.indexOf('/') > 0 ? mime.substring(0, mime.indexOf('/')) + "/*" : "*/*");
            pending = done;
            pendingExts = exts;
            try {
                app.startActivityForResult(i, PICK);
            } catch (RuntimeException e) {
                pending = null;
                toast("这台平板没有文件选择器");
            }
        });
    }

    /** The picker's result (UI thread): the file is copied to the cache, then handed over on the GL thread. */
    private void picked(int requestCode, int resultCode, Intent data) {
        if (requestCode != PICK) return;
        Consumer<File> done = pending;
        String[] exts = pendingExts;
        pending = null;
        if (done == null || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        new Thread(() -> {
            File f = copyToCache(uri, exts);
            if (f != null) Gdx.app.postRunnable(() -> done.accept(f));
        }, "charter-pick").start();
    }

    /** @return a copy of the picked document under its own name in the cache, or null (with a note) */
    private File copyToCache(Uri uri, String[] exts) {
        String name = null;
        try (Cursor c = app.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null,
            null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) name = c.getString(0);
        } catch (RuntimeException ignored) {
        }
        if (name == null) name = uri.getLastPathSegment() != null ? uri.getLastPathSegment() : "picked";
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!Arrays.asList(exts).contains(ext)) {
            toast("请选 " + String.join(" / ", exts) + " 文件");
            return null;
        }
        File dir = new File(app.getCacheDir(), "picked");
        dir.mkdirs();
        File f = new File(dir, name);
        try (InputStream in = app.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(f)) {
            if (in == null) throw new IllegalStateException("no stream");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return f;
        } catch (Exception e) {
            Gdx.app.error("Charter", "cannot read " + uri + ": " + e);
            toast("读不了这个文件");
            return null;
        }
    }

    /** There is no file manager to open: shows the folder's path and how a computer reaches it. */
    @Override
    public void openFolder(File dir) {
        String path = dir.getAbsolutePath();
        int at = path.indexOf("/Android/data/");
        String usb = at >= 0 ? "内部存储" + path.substring(at) : path;
        app.runOnUiThread(() -> new AlertDialog.Builder(app)
            .setTitle("文件夹")
            .setMessage(path + "\n\n用数据线连电脑后，在电脑上打开：\n" + usb)
            .setPositiveButton("好", null)
            .show());
    }

    /** 分享: the system share sheet with the zip (QQ, 微信 and the rest), through {@link ShareProvider}. */
    @Override
    public String share(File zip) {
        app.runOnUiThread(() -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/zip");
            Uri uri = ShareProvider.uriFor(zip);
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.setClipData(android.content.ClipData.newRawUri(zip.getName(), uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                app.startActivity(Intent.createChooser(send, "分享「" + zip.getName() + "」"));
            } catch (RuntimeException e) {
                toast("这台设备没有能分享文件的应用");
            }
        });
        return null;
    }

    /** Speed and pitch together, like the desktop's OpenAL pitch. Called only while the music plays. */
    @Override
    public void setMusicSpeed(Music music, float speed) {
        if (speed == 1f && speedSet == 1f) return;
        try {
            if (!playerTried) {
                playerTried = true;
                player = music.getClass().getDeclaredField("player"); // libGDX's AndroidMusic
                player.setAccessible(true);
            }
            if (player == null) return;
            MediaPlayer p = (MediaPlayer) player.get(music);
            if (p == null) return;
            // a non-zero speed also starts a paused player, so this is only called while the music plays
            p.setPlaybackParams(p.getPlaybackParams().setSpeed(speed).setPitch(speed));
            speedSet = speed;
        } catch (Exception e) {
            Gdx.app.error("Charter", "playback speed: " + e);
        }
    }

    private void toast(String text) {
        app.runOnUiThread(() -> Toast.makeText(app, text, Toast.LENGTH_LONG).show());
    }
}
