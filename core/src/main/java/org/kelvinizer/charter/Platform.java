package org.kelvinizer.charter;

import com.badlogic.gdx.audio.Music;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;

import java.io.File;
import java.io.IOException;
import java.util.function.Consumer;

/**
 * 和平台有关的功能（选文件、打开文件夹、播放速度），电脑版和安卓平板版各自实现。
 * Services the editor needs from the platform, implemented by the desktop (LWJGL3) and Android launchers: file
 * choosers, opening a folder in the system file manager and playback speed.
 */
public interface Platform {
    /**
     * Shows a file chooser off the GL thread; {@code done} runs on the GL thread with the chosen
     * file, or is not called when the user cancels.
     *
     * @param exts allowed extensions without the dot, e.g. {@code "mp3"}
     */
    void pickFile(String title, String[] exts, Consumer<File> done);

    /**
     * Shows a chooser for outside charts (Kelvin 2026-12-13): a zip, or where the platform can, a song folder.
     * {@code done} runs on the GL thread. By default the file chooser for zips.
     */
    default void pickChartPack(Consumer<File> done) {
        pickFile("导入谱面（zip）", new String[]{"zip"}, done);
    }

    /** Opens {@code dir} in the system file manager. */
    void openFolder(File dir);

    /** Sets the playback speed of a playing music stream (1 = normal). */
    void setMusicSpeed(Music music, float speed);

    /** Runs once on the GL thread before the library is opened (Android copies the bundled charts there). */
    default void prepare() {
    }

    /**
     * 分享（Kelvin 2026-12-17：「分享至QQ/微信，移动端电脑端都做」）: hands the song's {@code zip} on. By default its
     * folder is opened. Called on the GL thread.
     *
     * @return a line to show, or null
     */
    default String share(File zip) {
        openFolder(zip.getParentFile());
        return "已打包到 " + zip.getPath();
    }

    /** @return the version of the game on this device, or null when there is none */
    default String gameVersion() {
        return null;
    }

    /**
     * 同步到游戏 (Kelvin 2026-12-23): has the game import the {@code zip} of a chart ({@link Library#packChart}), like its own 导入谱面. Called on the GL
     * thread and only with a {@link #gameVersion} that fits.
     *
     * @param done runs on the GL thread with null, or with what went wrong
     */
    default void syncToGame(File zip, Consumer<String> done) {
        done.accept("这台设备不支持");
    }

    /**
     * Decodes a compressed song once into a plain (WAV) copy that seeks at once, or returns null when the platform
     * seeks its own streams fast enough. Called off the GL thread; it may take a second or two.
     */
    default File decodedAudio(FileHandle f) throws IOException {
        return null;
    }

    /** Shows a native multiline editor when the platform has one. */
    default void textArea(String title, String value, Consumer<String> done) {
        Gdx.input.getTextInput(new com.badlogic.gdx.Input.TextInputListener() {
            @Override public void input(String text) { done.accept(text); }
            @Override public void canceled() { }
        }, title, value, "", com.badlogic.gdx.Input.OnscreenKeyboardType.Default);
    }


}
