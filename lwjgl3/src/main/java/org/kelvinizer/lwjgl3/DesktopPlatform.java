package org.kelvinizer.lwjgl3;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Music;
import com.badlogic.gdx.backends.lwjgl3.audio.Mp3;
import com.badlogic.gdx.backends.lwjgl3.audio.Ogg;
import com.badlogic.gdx.backends.lwjgl3.audio.OpenALLwjgl3Audio;
import com.badlogic.gdx.backends.lwjgl3.audio.OpenALMusic;
import com.badlogic.gdx.files.FileHandle;
import org.kelvinizer.charter.Platform;
import org.kelvinizer.library.SongImporter;
import org.lwjgl.openal.AL10;

import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.Desktop;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Locale;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.function.Consumer;

/**
 * 桌面版的平台功能：Swing 选文件（导入谱面可以选 zip 或文件夹）、打开文件夹、分享（zip 放进剪贴板）、同步到游戏、用 OpenAL 改播放速度。
 * Desktop implementation of the editor's platform services: Swing file choosers (on the AWT
 * thread, results posted back to the GL thread), opening folders and playback speed through the
 * OpenAL source pitch.
 */
final class DesktopPlatform implements Platform {
    private static File lastDir;
    private Field sourceField;
    private boolean sourceTried;



    @Override
    public void pickFile(String title, String[] exts, Consumer<File> done) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
            JFrame owner = new JFrame();
            owner.setUndecorated(true);
            owner.setAlwaysOnTop(true);
            owner.setLocationRelativeTo(null);
            owner.setVisible(true);
            JFileChooser c = new JFileChooser(lastDir);
            c.setDialogTitle(title);
            c.setFileFilter(new FileNameExtensionFilter(String.join(" / ", exts), exts));
            int r = c.showOpenDialog(owner);
            owner.dispose();
            if (r != JFileChooser.APPROVE_OPTION || c.getSelectedFile() == null) return;
            File f = c.getSelectedFile();
            lastDir = f.getParentFile();
            Gdx.app.postRunnable(() -> done.accept(f));
        });
    }

    /** 导入谱面: a zip or a song folder (a folder of song folders works too). */
    @Override
    public void pickChartPack(Consumer<File> done) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
            JFrame owner = new JFrame();
            owner.setUndecorated(true);
            owner.setAlwaysOnTop(true);
            owner.setLocationRelativeTo(null);
            owner.setVisible(true);
            JFileChooser c = new JFileChooser(lastDir);
            c.setDialogTitle("导入谱面：选 zip 或歌曲文件夹");
            c.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
            c.setFileFilter(new FileNameExtensionFilter("zip / 歌曲文件夹", "zip"));
            int r = c.showOpenDialog(owner);
            owner.dispose();
            if (r != JFileChooser.APPROVE_OPTION || c.getSelectedFile() == null) return;
            File f = c.getSelectedFile();
            lastDir = f.getParentFile();
            Gdx.app.postRunnable(() -> done.accept(f));
        });
    }

    @Override
    public void openFolder(File dir) {
        new Thread(() -> {
            try {
                Desktop.getDesktop().open(dir);
            } catch (Exception e) {
                try {
                    String os = System.getProperty("os.name").toLowerCase();
                    String cmd = os.contains("win") ? "explorer" : os.contains("mac") ? "open" : "xdg-open";
                    new ProcessBuilder(cmd, dir.getAbsolutePath()).start();
                } catch (Exception e2) {
                    Gdx.app.error("Charter", "cannot open " + dir + ": " + e2.getMessage());
                }
            }
        }, "charter-open").start();
    }

    /**
     * 分享: puts the zip on the clipboard as a file, so Ctrl+V in a QQ / 微信 chat sends it, and opens its folder
     * (drag it into a chat from there too).
     */
    @Override
    public String share(File zip) {
        SwingUtilities.invokeLater(() -> {
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new FileCopy(zip), null);
            } catch (Exception e) {
                Gdx.app.error("Charter", "clipboard: " + e.getMessage());
            }
        });
        openFolder(zip.getParentFile());
        return "已打包 " + zip.getName() + " 并复制：到 QQ / 微信聊天里按 Ctrl+V 发送（也可以从打开的文件夹拖过去）";
    }

    /** The game's own folder in the user's: its version (written at each start) and the songs imported into it. */
    private static final File GAME = new File(System.getProperty("user.home"), "KandKGame");

    @Override
    public String gameVersion() {
        File f = new File(GAME, "version.txt");
        if (!f.isFile()) return null;
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return null;
        }
    }

    /** Copies the song where the game's 导入谱面 puts it; a game that is open lists it after its next start. */
    @Override
    public void syncToGame(File zip, Consumer<String> done) {
        new Thread(() -> {
            String error = null;
            try {
                SongImporter.importFile(zip, new File(GAME, "Charts"));
            } catch (IOException | RuntimeException e) {
                Gdx.app.error("Charter", "sync: " + e);
                error = String.valueOf(e.getMessage());
            }
            String said = error;
            Gdx.app.postRunnable(() -> done.accept(said));
        }, "charter-sync").start();
    }

    /** One file on the clipboard, as the file manager copies it. */
    private static final class FileCopy implements Transferable {
        private final File file;

        FileCopy(File file) {
            this.file = file;
        }

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[]{DataFlavor.javaFileListFlavor};
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor f) {
            return DataFlavor.javaFileListFlavor.equals(f);
        }

        @Override
        public Object getTransferData(DataFlavor f) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(f)) throw new UnsupportedFlavorException(f);
            return Collections.singletonList(file);
        }
    }

    /** Decoded copies of the songs, kept between runs: this many of them, the ones used last. */
    private static final int DECODED_KEEP = 8;

    /**
     * Decodes an MP3 or OGG once into a WAV in the temp folder ({@code kk-charter-audio/}, named after the file's
     * path, size and time, so a changed song is decoded again). libGDX's desktop streams of those find a place by
     * decoding from the start, a second or more deep into a song on every play and seek; a WAV only skips bytes.
     */
    @Override
    public File decodedAudio(FileHandle f) throws IOException {
        String ext = f.extension().toLowerCase(Locale.ROOT);
        if (!(Gdx.audio instanceof OpenALLwjgl3Audio) || !(ext.equals("mp3") || ext.equals("ogg"))) return null;
        File dir = new File(System.getProperty("java.io.tmpdir"), "kk-charter-audio");
        if (!dir.isDirectory() && !dir.mkdirs()) return null;
        String key = f.file().getAbsolutePath() + "|" + f.length() + "|" + f.lastModified();
        File out = new File(dir, Integer.toHexString(key.hashCode()) + "-" + f.length() + ".wav");
        if (out.isFile()) {
            if (!out.setLastModified(System.currentTimeMillis())) Gdx.app.log("Charter", "cache time not kept");
            return out;
        }
        OpenALLwjgl3Audio audio = (OpenALLwjgl3Audio) Gdx.audio;
        OpenALMusic m = ext.equals("mp3") ? new Mp3.Music(audio, f) : new Ogg.Music(audio, f);
        File part = new File(dir, out.getName() + ".part");
        try (RandomAccessFile w = new RandomAccessFile(part, "rw")) {
            w.setLength(0);
            w.write(new byte[44]);                                   // the header, once the length is known
            byte[] buf = new byte[1 << 16];
            long n = 0;
            for (int r; (r = m.read(buf)) > 0; n += r) w.write(buf, 0, r);
            w.seek(0);
            w.write(wavHeader(m.getChannels(), m.getRate(), n));
        } finally {
            m.reset();
        }
        if (!part.renameTo(out)) throw new IOException("cannot name " + out);
        File[] all = dir.listFiles((d, name) -> name.endsWith(".wav"));
        if (all != null && all.length > DECODED_KEEP) {
            Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (int i = DECODED_KEEP; i < all.length; i++) {
                if (!all[i].delete()) Gdx.app.log("Charter", "old decoded copy kept: " + all[i]);
            }
        }
        return out;
    }

    /** @return a 44-byte header of 16-bit PCM WAV data {@code bytes} long */
    private static byte[] wavHeader(int channels, int rate, long bytes) {
        ByteBuffer b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt((int) (36 + bytes));
        b.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1);
        b.putShort((short) channels).putInt(rate).putInt(rate * channels * 2).putShort((short) (channels * 2));
        b.putShort((short) 16).put("data".getBytes(StandardCharsets.US_ASCII)).putInt((int) bytes);
        return b.array();
    }

    @Override
    public void setMusicSpeed(Music music, float speed) {
        if (!sourceTried) {
            sourceTried = true;
            for (Class<?> k = music.getClass(); k != null && sourceField == null; k = k.getSuperclass()) {
                for (Field f : k.getDeclaredFields()) {
                    if (f.getType() == int.class && f.getName().equalsIgnoreCase("sourceID")) {
                        f.setAccessible(true);
                        sourceField = f;
                    }
                }
            }
        }
        if (sourceField == null) return;
        try {
            int id = sourceField.getInt(music);
            if (id >= 0) AL10.alSourcef(id, AL10.AL_PITCH, speed);
        } catch (Exception e) {
            Gdx.app.error("Charter", "playback speed: " + e.getMessage());
        }
    }
}
