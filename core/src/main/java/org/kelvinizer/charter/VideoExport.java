package org.kelvinizer.charter;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.utils.BufferUtils;
import com.badlogic.gdx.utils.ShortArray;
import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.MP3Decoder;
import javazoom.jl.decoder.OutputBuffer;
import org.kelvinizer.Params;
import org.kelvinizer.audio.Mp3Info;
import org.kelvinizer.elements.Chart;
import org.kelvinizer.elements.Note;
import org.kelvinizer.elements.NoteType;
import org.kelvinizer.gameplay.CharterPreview;
import org.kelvinizer.gameplay.Field;
import org.kelvinizer.gameplay.VeilRenderer;
import org.kelvinizer.library.Difficulty;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * 导出预览视频：照游戏的开场先倒数 3、2、1，再用实机画面（自动播放）从头放到结尾横幅，配上音乐和自动播放的打击音，用 ffmpeg 存成 MP4。
 * A preview video of the chart (Kelvin 2026-11-22 18:35「加一个“导出为预览视频”的按钮，从开头3/2/1开始倒计时，可以选择屏幕
 * 比例」): the 实机 picture at the preview's screen ratio, {@link #HEIGHT} high at {@link #FPS} frames a second, from the
 * game's start countdown through the run to its end banner, with the music and autoplay's hit sounds mixed as the
 * game mixes them (its default volumes, its soft knee). {@link #step} draws a few frames at a time into a frame buffer
 * on the GL thread; a worker hands them to ffmpeg, which encodes H.264 and AAC. The music is decoded as the editor's
 * waveform decodes it, so its time 0 is the chart's. Under the picture is what the editor's preview has there: the
 * song's blurred jacket, dimmed ({@link #backdrop}).
 */
final class VideoExport {
    static final int FPS = 60;
    static final int HEIGHT = 1080;
    /** The game's pre-roll before the run's clock starts: 3, 2, 1 a second each, then 0.3 s of the stage alone. */
    private static final float PREROLL_SEC = 3.3f;
    /** After the run's end: the end banner's wait and its time on screen (the game's finish delay with a banner). */
    private static final double TAIL_MS = Params.END_BANNER_DELAY_MS + Params.END_BANNER_MS;
    /** The game's default music and hit-sound volumes (AudioService). */
    private static final float MUSIC_GAIN = 0.8f, HIT_GAIN = 0.8f;
    /** Music and hits together round off above this instead of clipping (the game's HitMixer). */
    private static final float SOFT_KNEE = 0.89f * 32767f;
    /** Pictures waiting for ffmpeg at most. */
    private static final int BUFFERS = 3;
    private static final ByteBuffer END = ByteBuffer.allocate(0);

    final File out;
    private final File ffmpeg, part;
    private final int screenW, screenH, width;
    private final String label;
    private final CharterPreview pv;
    private final SpriteBatch batch;
    private final Color bg;
    private final FileHandle music, sounds;
    private final Chart chart;
    private final Difficulty diff;
    private final double musicMs;
    private double leadMs;
    private int frames, frame = -1;
    private FrameBuffer fbo;
    private File wav;
    private final OrthographicCamera cam = new OrthographicCamera();
    private final BlockingQueue<ByteBuffer> free = new ArrayBlockingQueue<>(BUFFERS);
    private final BlockingQueue<ByteBuffer> full = new ArrayBlockingQueue<>(BUFFERS + 1);
    private long startNanos;
    private Process proc;
    private volatile boolean audioReady, done, cancelled;
    private volatile String error;
    /** ffmpeg's last lines (what went wrong). */
    private final StringBuilder log = new StringBuilder();
    /** The blurred jacket under the picture (null = none), its tint, its opacity and the dim over it. */
    private Texture art;
    private final Color artTint = new Color(Color.WHITE);
    private float artAlpha, dim;

    /** Clips the corner HUD to a rectangle of the world on the frame buffer. */
    private final CharterPreview.Clip clip = new CharterPreview.Clip() {
        @Override
        public void push(float x0, float y0, float x1, float y1) {
            batch.flush();
            float l = Field.CX - pv.worldW() * 0.5f, b = Field.WORLD_CY - pv.worldH() * 0.5f;
            float kx = width / pv.worldW(), ky = HEIGHT / pv.worldH();
            int sx = Math.round((x0 - l) * kx), sy = Math.round((y0 - b) * ky);
            Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
            Gdx.gl.glScissor(sx, sy, Math.max(0, Math.round((x1 - l) * kx) - sx),
                Math.max(0, Math.round((y1 - b) * ky) - sy));
        }

        @Override
        public void pop() {
            batch.flush();
            Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
        }
    };

    /**
     * @param screenW the game's screen the preview shows ({@code screenW × screenH}): the video has its shape
     * @param ratio   its name, e.g. {@code 16:9}
     * @param musicMs the music's length (0 without music)
     */
    VideoExport(File ffmpeg, File out, CharterPreview pv, SpriteBatch batch, Color bg, Library.Song song,
                Difficulty diff, Chart chart, int screenW, int screenH, String ratio, double musicMs) {
        this.ffmpeg = ffmpeg;
        this.out = out;
        this.part = new File(out.getParentFile(), out.getName().replaceAll("\\.mp4$", "") + ".part.mp4");
        this.pv = pv;
        this.batch = batch;
        this.bg = bg;
        this.music = song.audio;
        this.sounds = song.dir.parent().parent().child("Sounds"); // assets/Charts/<song> → assets/Sounds
        this.chart = chart;
        this.diff = diff;
        this.screenW = screenW;
        this.screenH = screenH;
        this.width = width(screenW, screenH);
        this.label = ratio + " · " + width + " × " + HEIGHT;
        this.musicMs = musicMs;
    }

    /**
     * What lies under the picture, as under the editor's preview: the song's blurred jacket {@code art} (null = none)
     * tinted {@code tint} at {@code opacity}, then darkened by {@code dim} (0–1).
     */
    void backdrop(Texture art, Color tint, float opacity, float dim) {
        this.art = art;
        artTint.set(tint);
        artAlpha = opacity;
        this.dim = dim;
    }

    /** @return the video's width for the game's screen {@code w × h}: its shape, {@link #HEIGHT} high, even */
    static int width(int w, int h) {
        return Math.round(HEIGHT * (float) w / h * 0.5f) * 2;
    }

    /** @return where the video of {@code song} goes: the user's Videos folder, a new name */
    static File target(Library.Song song, Difficulty diff, String ratio) {
        File dir = new File(new File(System.getProperty("user.home"), "Videos"), "K and K 预览视频");
        String name = (song.title.isEmpty() ? song.id : song.title) + " - " + diff.label() + " "
            + ratio.replace(':', 'x');
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        File f = new File(dir, name + ".mp4");
        for (int k = 2; f.exists(); k++) f = new File(dir, name + " (" + k + ").mp4");
        return f;
    }

    /**
     * @return ffmpeg: {@code -Dkk.ffmpeg}, beside the editor, on the PATH, where winget puts it, or under Program
     *         Files' FFmpeg ({@code bin}, or {@code Providers\<name>\bin} as the FFmpeg installer for Audacity puts
     *         it, Kelvin 2026-12-04: 「我应该装过ffmpeg了」); null when none
     */
    static File ffmpeg() {
        String exe = File.separatorChar == '\\' ? "ffmpeg.exe" : "ffmpeg";
        List<File> c = new ArrayList<>();
        String p = System.getProperty("kk.ffmpeg");
        if (p != null) c.add(new File(p));
        c.add(new File(exe));
        c.add(new File("ffmpeg" + File.separator + "bin", exe));
        String path = System.getenv("PATH");
        if (path != null) for (String d : path.split(File.pathSeparator)) if (!d.isEmpty()) c.add(new File(d, exe));
        String local = System.getenv("LOCALAPPDATA");
        if (local != null) {
            File wg = new File(local, "Microsoft" + File.separator + "WinGet");
            c.add(new File(new File(wg, "Links"), exe));
            File[] pk = new File(wg, "Packages").listFiles((d, n) -> n.toLowerCase(Locale.ROOT).contains("ffmpeg"));
            if (pk != null) for (File d : pk) {
                File[] in = d.listFiles(File::isDirectory);
                if (in != null) for (File e : in) c.add(new File(new File(e, "bin"), exe));
            }
        }
        for (String env : new String[]{"ProgramFiles", "ProgramW6432", "ProgramFiles(x86)"}) {
            String pf = System.getenv(env);
            if (pf == null || pf.isEmpty()) continue;
            File root = new File(pf, "FFmpeg");
            c.add(new File(new File(root, "bin"), exe));
            File[] pv = new File(root, "Providers").listFiles(File::isDirectory);
            if (pv != null) for (File d : pv) c.add(new File(new File(d, "bin"), exe));
        }
        for (File f : c) if (f.isFile()) return f;
        return null;
    }

    /** Draws frames for about {@code budgetMs} (GL thread). @return false once it is over: done, failed or cancelled */
    boolean step(float budgetMs) {
        if (cancelled || error != null || done) return false;
        try {
            if (frame < 0) begin();
            if (proc == null) {
                if (!audioReady) return error == null;
                if (!startEncoder()) return false;
            }
            long until = System.nanoTime() + (long) (budgetMs * 1e6);
            while (frame < frames && System.nanoTime() < until) {
                ByteBuffer b = free.poll();
                if (b == null) break;                               // ffmpeg is behind: on the next frame
                draw(frame++, b);
                full.add(b);
                if (frame == frames) full.add(END);
            }
        } catch (RuntimeException e) {                              // the video stops, not the editor
            if (batch.isDrawing()) batch.end();
            FrameBuffer.unbind();
            error = "画面出错：" + e;
            return false;
        }
        return !cancelled && error == null && !done;
    }

    /** The run from the game's lead-in to the end banner; the music and hit sounds mixed on a worker. */
    private void begin() {
        frame = 0;
        pv.setChart(chart);
        pv.setLive(true, diff);
        pv.setScreen(screenW, screenH);
        pv.seek(0.0, 0f, false);                                    // a fresh run: the engine's lead-in
        leadMs = pv.leadInMs();
        double endMs = Math.max(pv.endMs(), musicMs);
        pv.beginRun(endMs);
        double sec = PREROLL_SEC + (endMs + TAIL_MS - leadMs) / 1000.0;
        String cap = System.getProperty("kk.exportSec");             // the self-test's short clips
        if (cap != null) sec = Math.min(sec, Double.parseDouble(cap));
        frames = (int) Math.ceil(sec * FPS);
        fbo = new FrameBuffer(Pixmap.Format.RGBA8888, width, HEIGHT, true);
        fbo.getColorBufferTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        for (int i = 0; i < BUFFERS; i++) free.add(BufferUtils.newByteBuffer(width * HEIGHT * 4));
        Thread t = new Thread(this::mix, "kk-video-audio");
        t.setDaemon(true);
        t.start();
    }

    /** Frame {@code i}: the countdown on the lead-in's picture, then the run, as the game plays it. */
    private void draw(int i, ByteBuffer into) {
        float v = (float) i / FPS;
        pv.seek(v < PREROLL_SEC ? leadMs : leadMs + (v - PREROLL_SEC) * 1000.0, 1f / FPS, true);
        fbo.begin();
        VeilRenderer.drawInto(fbo);                                 // the curtains' passes come back here
        Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
        float lit = 1f - dim;
        Gdx.gl.glClearColor(bg.r * lit, bg.g * lit, bg.b * lit, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);
        cam.setToOrtho(false, pv.worldW(), pv.worldH());
        cam.position.set(Field.CX, Field.WORLD_CY, 0f);
        cam.update();
        batch.setProjectionMatrix(cam.combined);
        batch.setColor(Color.WHITE);
        batch.begin();
        if (art != null) {                                          // covers the frame, cropped to its shape
            float ta = (float) art.getWidth() / art.getHeight(), pa = pv.worldW() / pv.worldH(), cu = 0f, cv = 0f;
            if (ta > pa) cu = (1f - pa / ta) * 0.5f;
            else cv = (1f - ta / pa) * 0.5f;
            batch.setColor(artTint.r * lit, artTint.g * lit, artTint.b * lit, artAlpha);
            batch.draw(art, Field.CX - pv.worldW() * 0.5f, Field.WORLD_CY - pv.worldH() * 0.5f, pv.worldW(),
                pv.worldH(), cu, 1f - cv, 1f - cu, cv);
            batch.setColor(Color.WHITE);
        }
        pv.draw(batch, 1f);
        pv.drawRun(batch, v);
        pv.drawCorners(batch, clip);
        pv.drawCurtains(batch);
        batch.end();
        into.clear();
        Gdx.gl.glPixelStorei(GL20.GL_PACK_ALIGNMENT, 1);
        Gdx.gl.glReadPixels(0, 0, width, HEIGHT, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, into);
        VeilRenderer.drawInto(null);
        fbo.end();
    }

    private boolean startEncoder() {
        List<String> cmd = Arrays.asList(ffmpeg.getPath(), "-y", "-hide_banner", "-loglevel", "error",
            "-f", "rawvideo", "-pix_fmt", "rgba", "-s", width + "x" + HEIGHT, "-framerate", String.valueOf(FPS),
            "-i", "-", "-i", wav.getPath(), "-map", "0:v", "-map", "1:a", "-vf", "vflip",
            "-c:v", "libx264", "-preset", "fast", "-crf", "20", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", part.getPath());
        try {
            part.getParentFile().mkdirs();
            proc = new ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) {
            error = "ffmpeg 开不了：" + e.getMessage();
            return false;
        }
        startNanos = System.nanoTime();
        Thread err = new Thread(this::readLog, "kk-video-log");
        err.setDaemon(true);
        err.start();
        Thread w = new Thread(this::write, "kk-video-write");
        w.setDaemon(true);
        w.start();
        return true;
    }

    /** The worker: each picture to ffmpeg, then the file in place. */
    private void write() {
        try (OutputStream os = proc.getOutputStream(); WritableByteChannel ch = Channels.newChannel(os)) {
            for (;;) {
                ByteBuffer b = full.take();
                if (b == END) break;
                b.rewind();
                while (b.hasRemaining()) ch.write(b);
                free.add(b);
            }
        } catch (InterruptedException e) {
            return;
        } catch (IOException e) {
            if (!cancelled) error = "ffmpeg 停下了：" + lastLog();
            return;
        }
        try {
            int code = proc.waitFor();
            if (cancelled) return;
            if (code != 0) error = "ffmpeg 出错（" + code + "）：" + lastLog();
            else if (!part.renameTo(out)) error = "存不进 " + out.getPath();
            else done = true;
        } catch (InterruptedException ignored) {
            // cancelled
        } finally {
            if (wav != null) wav.delete();
        }
    }

    private void readLog() {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getErrorStream(),
            StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) {
                synchronized (log) {
                    log.append(l).append('\n');
                    if (log.length() > 2000) log.delete(0, log.length() - 2000);
                }
            }
        } catch (IOException ignored) {
            // ffmpeg ended
        }
    }

    private String lastLog() {
        synchronized (log) {
            String s = log.toString().trim();
            return s.length() > 300 ? "…" + s.substring(s.length() - 300) : s.isEmpty() ? "（没有说明）" : s;
        }
    }

    /** Stops: ffmpeg ends, the unfinished file goes. */
    void cancel() {
        cancelled = true;
        if (proc != null) proc.destroyForcibly();
        full.clear();
        full.offer(END);
        if (proc != null) {
            try {
                proc.waitFor();
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        part.delete();
        if (wav != null) wav.delete();
    }

    /** Frees the frame buffer (GL thread, after the last {@link #step}); an unfinished run is cancelled. */
    void dispose() {
        if (!done && !cancelled) cancel();
        if (fbo != null) fbo.dispose();
        fbo = null;
    }

    boolean done() {
        return done;
    }

    String error() {
        return error;
    }

    /** The window over the editor while it runs: the picture so far, how far it is, 取消. */
    void panel(Im im, Gfx g) {
        float w = 640f, tw = w - 56f, th = tw * HEIGHT / width, h = 64f + th + 120f;
        float x = (Gfx.W - w) * 0.5f, y = (Gfx.H - h) * 0.5f - 20f;
        g.rect(0, 0, Gfx.W, Gfx.H, Gfx.BG, 0.72f);
        g.box(x, y, w, h, 10f, Gfx.BAR, Gfx.SEL_LINE);
        g.text("正在导出预览视频", x + 28f, y + 38f, 20, Gfx.INK1);
        if (fbo != null && frame > 0) {
            g.batch.setColor(Color.WHITE);
            g.batch.draw(fbo.getColorBufferTexture(), x + 28f, Gfx.H - y - 64f - th, tw, th, 0, 0, width, HEIGHT,
                false, true);
        } else {
            g.rect(x + 28f, y + 64f, tw, th, bg);
        }
        g.text(status(), x + 28f, y + 64f + th + 24f, 14, Gfx.INK2);
        im.pushClip(x + 28f, y + 64f + th + 36f, tw, 24f);             // a long name stays in the window
        g.text("存到 " + out.getPath(), x + 28f, y + 64f + th + 48f, 12, Gfx.INK3);
        im.popClip();
        if (im.button("export-cancel", x + w - 28f - 150f, y + h - 52f, 150f, 36f, "取消", Im.NORMAL)) cancel();
    }

    private String status() {
        if (proc == null) return label + " · 准备音乐和打击音…";
        if (frame >= frames) return label + " · 收尾…";
        String s = label + " · 第 " + frame + " / " + frames + " 帧（" + frame * 100 / Math.max(1, frames) + "%）";
        double sec = (System.nanoTime() - startNanos) / 1e9;
        if (frame < FPS || sec < 1.0) return s;
        double left = (frames - frame) * sec / frame;
        return s + " · 还要大约 " + (left >= 90.0 ? Math.round(left / 60.0) + " 分钟" : Math.max(1, Math.round(left)) + " 秒");
    }

    // ------------------------------------------------------------------ sound

    /** The worker: the music and autoplay's hit sounds over the video's length, as a WAV for ffmpeg. */
    private void mix() {
        try {
            int[] rate = {44100};
            short[] song = null;
            if (music != null && music.exists()) {
                song = Mp3Info.isMp3(music) ? mp3(music, rate) : decode(music.file(), rate[0]);
            }
            int r = rate[0];
            short[][] snd = {sound("hit", r), sound("hit_drag", r), sound("hit_tide", r)};
            if (snd[1] == null) snd[1] = snd[0];
            if (snd[2] == null) snd[2] = snd[0];
            double zero = PREROLL_SEC - leadMs / 1000.0;            // the video's second where song time 0 is
            double[] hits = hitTimes(chart);
            long[] at = new long[hits.length];
            for (int i = 0; i < hits.length; i++) at[i] = Math.round((zero + Math.floor(hits[i] * 4.0) / 4000.0) * r);
            long total = Math.round((double) frames / FPS * r), songAt = Math.round(zero * r);
            File f = File.createTempFile("kk-preview", ".wav");
            f.deleteOnExit();
            final int block = 8192;
            float[] m = new float[block * 2];
            byte[] bytes = new byte[block * 4];
            try (OutputStream os = new BufferedOutputStream(new FileOutputStream(f), 1 << 16)) {
                os.write(wavHeader(total, r));
                int first = 0;
                for (long f0 = 0; f0 < total && !cancelled; f0 += block) {
                    int n = (int) Math.min(block, total - f0);
                    Arrays.fill(m, 0f);
                    if (song != null) {
                        for (int i = 0; i < n; i++) {
                            long k = (f0 + i - songAt) * 2;
                            if (k < 0 || k + 1 >= song.length) continue;
                            m[2 * i] = song[(int) k] * MUSIC_GAIN;
                            m[2 * i + 1] = song[(int) k + 1] * MUSIC_GAIN;
                        }
                    }
                    while (first < at.length && (snd[kind(hits[first])] == null
                        || at[first] + snd[kind(hits[first])].length / 2 <= f0)) first++;
                    for (int j = first; j < at.length && at[j] < f0 + n; j++) {
                        short[] s = snd[kind(hits[j])];
                        if (s == null) continue;
                        long a = Math.max(f0, at[j]), b = Math.min(f0 + n, at[j] + s.length / 2);
                        for (long q = a; q < b; q++) {
                            int i = (int) (q - f0), k = (int) (q - at[j]) * 2;
                            m[2 * i] += s[k] * HIT_GAIN;
                            m[2 * i + 1] += s[k + 1] * HIT_GAIN;
                        }
                    }
                    for (int i = 0; i < n * 2; i++) {
                        float v = m[i], mag = Math.abs(v);
                        if (mag > SOFT_KNEE) {                      // round off the top as the game does
                            float room = 32767f - SOFT_KNEE;
                            v = Math.signum(v) * (SOFT_KNEE + room * (float) Math.tanh((mag - SOFT_KNEE) / room));
                        }
                        int s = Math.max(-32768, Math.min(32767, Math.round(v)));
                        bytes[2 * i] = (byte) s;
                        bytes[2 * i + 1] = (byte) (s >> 8);
                    }
                    os.write(bytes, 0, n * 4);
                }
            }
            if (cancelled) {
                f.delete();
                return;
            }
            wav = f;
            audioReady = true;
        } catch (Exception e) {
            error = "音乐或打击音读不出来：" + e.getMessage();
        }
    }

    /**
     * Autoplay's hit sounds as the game plays them (GameplayScreen.hitTimes): every judged note but fakes, one a
     * sound within 1 ms, on its quarter-ms time with its sound in 1/16 ms: 0 the hit sound, 1 DRAG, 2 TIDE.
     */
    private static double[] hitTimes(Chart chart) {
        Note[] notes = chart.notes();
        double[] t = new double[notes.length];
        int n = 0;
        for (Note note : notes) {
            if (!note.type().judged() || note.fake()) continue;
            int kind = note.type() == NoteType.DRAG ? 1 : note.type() == NoteType.UNIVERSAL ? 2 : 0;
            t[n++] = Math.floor(note.judgementMs() * 4.0) / 4.0 + kind / 16.0;
        }
        Arrays.sort(t, 0, n);
        int u = 0;
        for (int i = 0; i < n; i++) {
            boolean dup = false;
            for (int k = u - 1; k >= 0 && t[i] - t[k] < 1.0; k--) if (kind(t[k]) == kind(t[i])) dup = true;
            if (!dup) t[u++] = t[i];
        }
        return Arrays.copyOf(t, u);
    }

    private static int kind(double entry) {
        return (int) Math.round((entry - Math.floor(entry * 4.0) / 4.0) * 16.0);
    }

    /** {@code Sounds/<base>.wav} (or {@code .ogg}) of the game, stereo at {@code rate}; null when it has none. */
    private short[] sound(String base, int rate) throws IOException, InterruptedException {
        FileHandle f = sounds.child(base + ".wav");
        if (!f.exists()) f = sounds.child(base + ".ogg");
        return f.exists() ? decode(f.file(), rate) : null;
    }

    /** Any sound file through ffmpeg: 16-bit stereo at {@code rate}. */
    private short[] decode(File f, int rate) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(ffmpeg.getPath(), "-loglevel", "quiet", "-i", f.getPath(), "-f", "s16le",
            "-ac", "2", "-ar", String.valueOf(rate), "-").redirectError(ProcessBuilder.Redirect.DISCARD).start();
        byte[] b;
        try (InputStream in = p.getInputStream()) {
            b = in.readAllBytes();
        }
        p.waitFor();
        short[] s = new short[b.length / 4 * 2];
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
        return s;
    }

    /**
     * The song as the editor's waveform reads it ({@link Mp3Peaks}): JLayer, less the start delay the game takes off,
     * so sample 0 is song time 0; stereo 16-bit, its rate into {@code rate[0]}.
     */
    private static short[] mp3(FileHandle file, int[] rate) throws Exception {
        Mp3Info info = Mp3Info.read(file);
        float delayMs = info != null ? info.startDelayMs(false) : 0f;
        ShortArray out = new ShortArray(1 << 20);
        try (InputStream in = new BufferedInputStream(file.read(), 1 << 16)) {
            Bitstream bs = new Bitstream(in);
            MP3Decoder dec = new MP3Decoder();
            OutputBuffer ob = null;
            long frames = 0, skip = 0;
            int ch = 2;
            Header h;
            while ((h = bs.readFrame()) != null) {
                if (ob == null) {
                    ch = h.mode() == Header.SINGLE_CHANNEL ? 1 : 2;
                    ob = new OutputBuffer(ch, false);
                    dec.setOutputBuffer(ob);
                    rate[0] = h.getSampleRate();
                    skip = Math.round(delayMs * rate[0] / 1000.0);
                }
                try {
                    dec.decodeFrame(h, bs);
                } catch (Exception ignored) {
                    // JLayer sometimes throws on a damaged frame; skip it like libGDX does
                }
                bs.closeFrame();
                int len = ob.reset();
                byte[] b = ob.getBuffer();
                for (int i = 0; i + 2 * ch - 1 < len; i += 2 * ch) {
                    if (frames++ < skip) continue;
                    short l = (short) ((b[i] & 0xff) | (b[i + 1] << 8));
                    out.add(l);
                    out.add(ch > 1 ? (short) ((b[i + 2] & 0xff) | (b[i + 3] << 8)) : l);
                }
            }
            bs.close();
        }
        return out.toArray();
    }

    private static byte[] wavHeader(long frames, int rate) {
        long data = frames * 4;
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt((int) (36 + data));
        h.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 2);
        h.putInt(rate).putInt(rate * 4).putShort((short) 4).putShort((short) 16);
        h.put("data".getBytes(StandardCharsets.US_ASCII)).putInt((int) data);
        return h.array();
    }
}
