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
import org.kelvinizer.charter.OfficialCharts;
import org.kelvinizer.charter.OldNames;
import org.kelvinizer.charter.Platform;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 安卓版的平台功能：装好或更新后第一次打开时把 APK 里带的谱面放进应用的文件夹（{@link OfficialCharts}），用系统的文件选择器
 * 选音频和曲绘，「打开文件夹」显示文件夹在哪，「同步到游戏」把一首歌交给同一台设备上的游戏，播放速度用 MediaPlayer 调。
 * The Android platform services: brings the charts bundled in the APK into the app's folder on the first start after
 * an install or update ({@link OfficialCharts}), picks files with the system's document picker, shows where a folder
 * is for "open folder", hands a song to the game on the same device (同步到游戏) and sets the playback speed on the
 * MediaPlayer.
 */
final class AndroidPlatform implements Platform {
    private static final int PICK = 0x4b4b;
    /** The songs already copied out of the APK, one {@code Charts/<song>} (or {@code Introduction}) per line. */
    private static final String SEEDED = "seeded.txt";
    /** The Charter's install time when its songs were last brought ({@link #prepare}). */
    private static final String REFRESHED = "refreshed.txt";
    /** The MD5s of the charts that earlier releases brought (an asset). */
    private static final String SHIPPED = "shipped-charts.txt";
    private static final String TUTORIAL = "Introduction";
    /** The game's package and its activity that takes a song (同步到游戏), with the error it may answer. */
    private static final String GAME = "org.kelvinizer", GAME_SYNC = "org.kelvinizer.android.SyncActivity",
        GAME_ERROR = "error";
    private static final int SYNC = 0x4b4c;
    private final AndroidApplication app;
    /** The open picker's callback and allowed extensions (UI thread). */
    private Consumer<File> pending;
    private String[] pendingExts;
    /** Waits for the game's answer to 同步到游戏 (UI thread). */
    private Consumer<String> syncDone;
    private Field player;
    private boolean playerTried;
    /** The speed last set on a player: 1 until changed, so normal playback never touches PlaybackParams. */
    private float speedSet = 1f;

    AndroidPlatform(AndroidApplication app) {
        this.app = app;
        app.addAndroidEventListener(this::picked);
        app.addAndroidEventListener(this::synced);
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
     * Once after the Charter is installed or updated, brings the songs of its APK ({@code seed/}) into the app's folder
     * ({@link OfficialCharts}); the game on the device has no part in it any more (Kelvin 2026-12-23).
     */
    @Override
    public void prepare() {
        File home = new File(System.getProperty("kk.home"));
        try {
            OldNames.fixAll(home);                                      // before the update, which goes by today's names
        } catch (IOException | RuntimeException e) {
            Gdx.app.error("Charter", "old chart names stay: " + e);
        }
        try {
            PackageManager pm = app.getPackageManager();
            String stamp = Long.toString(pm.getPackageInfo(app.getPackageName(), 0).lastUpdateTime);
            File mark = new File(home, REFRESHED), list = new File(home, SEEDED);
            if (mark.isFile() && stamp.equals(text(mark).trim())) return;
            List<String> seeded = new ArrayList<>();
            if (list.isFile()) {
                for (String line : text(list).split("\n")) if (!line.trim().isEmpty()) seeded.add(line.trim());
            }
            AssetManager assets = app.getAssets();
            Set<String> shipped;
            try (InputStream in = assets.open(SHIPPED)) {
                java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[1 << 14];
                for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                shipped = OfficialCharts.md5s(b.toString("UTF-8"));
            }
            OfficialCharts charts = new OfficialCharts(home, new OfficialCharts.Source() {
                @Override
                public String[] list(String path) throws IOException {
                    String[] n = assets.list("seed/" + path);
                    return n == null ? new String[0] : n;
                }

                @Override
                public InputStream open(String path) throws IOException {
                    return assets.open("seed/" + path);
                }
            }, shipped);
            charts.update(seeded);
            Files.write(list.toPath(), (String.join("\n", seeded) + "\n").getBytes("UTF-8"));
            charts.forgetPulled();
            Files.write(mark.toPath(), stamp.getBytes("UTF-8"));        // last: until then the next start tries again
        } catch (IOException | PackageManager.NameNotFoundException | RuntimeException e) {
            Gdx.app.error("Charter", "cannot bring the APK's charts: " + e);
        }
    }

    private static String text(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), "UTF-8");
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

    @Override
    public String gameVersion() {
        try {
            return app.getPackageManager().getPackageInfo(GAME, 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** The game's own activity reads the zip through {@link ShareProvider} and answers when it is in. */
    @Override
    public void syncToGame(File zip, Consumer<String> done) {
        app.runOnUiThread(() -> {
            Uri uri = ShareProvider.uriFor(zip);
            Intent i = new Intent().setClassName(GAME, GAME_SYNC).setData(uri);
            i.putExtra(Intent.EXTRA_TITLE, zip.getName());
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            syncDone = done;
            try {
                app.startActivityForResult(i, SYNC);
            } catch (RuntimeException e) {
                Gdx.app.error("Charter", "cannot reach the game: " + e);
                syncDone = null;
                Gdx.app.postRunnable(() -> done.accept("打不开游戏"));
            }
        });
    }

    private void synced(int requestCode, int resultCode, Intent data) {
        if (requestCode != SYNC || syncDone == null) return;
        Consumer<String> done = syncDone;
        syncDone = null;
        String error = data == null ? null : data.getStringExtra(GAME_ERROR);
        String said = resultCode == Activity.RESULT_OK ? null : error != null ? error : "游戏没有回应";
        Gdx.app.postRunnable(() -> done.accept(said));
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
