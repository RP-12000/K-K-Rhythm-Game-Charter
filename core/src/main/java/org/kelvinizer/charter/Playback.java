package org.kelvinizer.charter;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Music;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Disposable;
import org.kelvinizer.audio.Mp3Info;
import org.kelvinizer.audio.WavDurationUtil;

/**
 * 编辑器的播放和时钟：歌曲时间（毫秒）可以在 0 之前开始，音频放完以后接着走到暂停为止，支持变速播放和随意跳转。
 * Editor playback and clock. Song time in ms (negative before the audio starts, running on silently
 * past its end until paused), smoothed against the stream position; plays at 0.25–1× (pitch follows,
 * like most chart editors) and seeks anywhere. MP3 decoder delay on desktop is taken off as in the
 * game's {@code SongClock}.
 */
public final class Playback implements Disposable {
    /** The longest step of the clock between two frames (ms): the app may have been in the background. */
    private static final double MAX_STEP_MS = 250.0;
    /** For this long after a start, Android may still report the place from before the seek (ms). */
    private static final double SETTLE_MS = 1000.0;

    private final Platform platform;
    private final boolean android = Gdx.app.getType() == Application.ApplicationType.Android;
    private Music music;
    private float delayMs;
    private float durationMs;
    private boolean playing, started;
    private float speed = 1f;
    private double pos;
    private long lastNanos = System.nanoTime();
    /** When the music last started or was sought (ns). */
    private long startNanos;
    private double lastRaw = Double.NaN;
    /** Counts {@link #load}s, so a decoded copy that comes back late for an older file is dropped. */
    private int loads;

    public Playback(Platform platform) {
        this.platform = platform;
    }

    public void load(FileHandle f) {
        dispose();
        pos = 0;
        durationMs = 0f;
        delayMs = 0f;
        if (f == null || !f.exists()) return;
        try {
            // Android seeks an MP3 by its table of contents, far off the place it reports (Mp3Info#seekableCopy)
            music = Gdx.audio.newMusic(android ? Mp3Info.seekableCopy(f) : f);
        } catch (Exception e) {
            Gdx.app.error("Charter", "cannot play " + f.name() + ": " + e.getMessage());
            music = null;
        }
        if (Mp3Info.isMp3(f)) {
            durationMs = Mp3Info.durationMs(f);
            delayMs = Mp3Info.startDelayMs(f);
        } else if (f.extension().equalsIgnoreCase("wav")) {
            durationMs = WavDurationUtil.getDurationMillisSafe(f);
        }
        if (music != null && !f.extension().equalsIgnoreCase("wav")) decodeLater(f);
    }

    /**
     * 点播放要卡很久（Kelvin 2026-12-17：「现在点击播放，经常要卡很久才能播放成功，优化算法」）: on the desktop a compressed
     * stream finds a place by decoding everything before it, a second or more deep into a song, on every play and
     * seek. The platform decodes the song once into a plain copy off the GL thread ({@link Platform#decodedAudio});
     * playback then moves over to it, where a seek only skips bytes.
     */
    private void decodeLater(FileHandle f) {
        int load = ++loads;
        Thread t = new Thread(() -> {
            java.io.File wav;
            try {
                wav = platform.decodedAudio(f);
            } catch (Exception e) {
                Gdx.app.error("Charter", "no decoded copy of " + f.name() + ": " + e.getMessage());
                return;
            }
            if (wav != null) Gdx.app.postRunnable(() -> useDecoded(load, wav));
        }, "charter-decode");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private void useDecoded(int load, java.io.File wav) {
        if (load != loads || music == null) return;                  // another song was loaded since
        Music m;
        try {
            m = Gdx.audio.newMusic(Gdx.files.absolute(wav.getAbsolutePath()));
        } catch (Exception e) {
            Gdx.app.error("Charter", "decoded copy unplayable: " + e.getMessage());
            return;
        }
        m.setVolume(music.getVolume());
        boolean wasPlaying = playing && started;
        music.stop();
        music.dispose();
        music = m;                                       // same samples as the decoder's, so delayMs stays
        if (wasPlaying) startMusic();
    }

    /** @return the song length in ms (0 when unknown). */
    public float durationMs() {
        return durationMs;
    }

    public void setDurationMs(float d) {
        durationMs = d;
    }

    public boolean playing() {
        return playing;
    }

    public double pos() {
        return pos;
    }

    public void play() {
        if (playing) return;
        playing = true;
        started = false;
        lastNanos = System.nanoTime();
        lastRaw = Double.NaN;
        if (pos >= 0) startMusic();
    }

    private void startMusic() {
        started = true;
        lastRaw = Double.NaN;
        startNanos = System.nanoTime();
        if (music == null) return;
        if (android) {
            startAndroid();
            return;
        }
        // always from a fresh source: near the end only the last buffers are queued, and libGDX's setPosition then
        // leaves a stale one in the queue that keeps playing between the new ones (the end heard over the start)
        music.stop();
        if (durationMs > 0f && pos >= durationMs) return; // past the audio's end the clock runs on silently
        music.play();
        music.setPosition((float) ((pos + delayMs) / 1000.0));
        platform.setMusicSpeed(music, speed);
    }

    /**
     * 安卓上不能用 stop()：上一次跳转还没完成就 stop()，系统会丢掉「跳转完成」的通知，之后每次跳转都只排队不执行，音乐总是从头放。
     * Pause, seek, play, and never stop() (Kelvin 2026-12-24: the music sometimes played from the wrong time or from
     * the beginning). A MediaPlayer stopped while a seek is under way never hears that the seek is done; it then only
     * queues every later seek, while still reporting the place asked for. Seeking before play() also keeps the
     * beginning of the song from sounding first.
     */
    private void startAndroid() {
        music.pause();
        if (durationMs > 0f && pos >= durationMs) return;
        music.setPosition((float) ((pos + delayMs) / 1000.0));
        music.play();
        platform.setMusicSpeed(music, speed);
    }

    public void pause() {
        if (!playing) return;
        update();
        playing = false;
        if (music != null) music.pause();
    }

    public void toggle() {
        if (playing) pause();
        else play();
    }

    public void seek(double ms) {
        pos = ms;
        lastNanos = System.nanoTime();
        lastRaw = Double.NaN;
        if (!playing) return;
        if (ms < 0) {
            if (music != null && started) music.pause();
            started = false;
        } else {
            // also restarts a stream that already ran out (seeking back from a silent tail)
            startMusic();
        }
    }

    public void setSpeed(float s) {
        speed = s;
        if (music != null && playing && started) platform.setMusicSpeed(music, s);
    }

    /** Advances the clock; call once per frame. */
    public void update() {
        long now = System.nanoTime();
        double dt = Math.min(MAX_STEP_MS, (now - lastNanos) / 1e6);
        lastNanos = now;
        if (!playing) return;
        double pred = pos + dt * speed;
        if (!started) {
            pos = pred;
            if (pos >= 0) startMusic();
            return;
        }
        if (music != null && music.isPlaying()) {
            double raw = music.getPosition() * 1000.0 - delayMs;
            // the clock never runs back, so a place from before a seek back would hold it there until the music came by
            boolean stale = android && raw - pred > MAX_STEP_MS && (now - startNanos) / 1e6 < SETTLE_MS;
            if (raw != lastRaw && !stale) {
                lastRaw = raw;
                double err = raw - pred;
                double next = Math.abs(err) > 80.0 ? raw : pred + 0.15 * err;
                pos = Math.max(pos, next);
            } else {
                pos = pred;
            }
        } else {
            pos = pred;
        }
    }

    @Override
    public void dispose() {
        loads++;
        if (music != null) {
            music.stop();
            music.dispose();
        }
        music = null;
        playing = false;
    }
}
