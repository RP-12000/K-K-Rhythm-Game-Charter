package org.kelvinizer.charter.android;

import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.util.DisplayMetrics;

import com.badlogic.gdx.backends.android.AndroidApplication;
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration;
import org.kelvinizer.charter.CharterApp;
import org.kelvinizer.charter.Gfx;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.Date;
import java.util.Map;

/**
 * 谱面编辑器的安卓入口：平板用 16:10 的平板排版，手机（最短边不到 600dp）用手机排版；全屏、屏幕常亮；
 * 谱面在应用自己的文件夹（Android/data/…/files/Charts）。
 * Launches the chart editor on Android: the 16:10 tablet layout on a tablet, the phone layout on a screen whose
 * smallest width is under 600dp ({@link Gfx#phone()}); immersive and kept awake. The charts live
 * in the app's own folder ({@code Android/data/org.kelvinizer.charter/files/Charts}), which a computer can reach over
 * USB; the charts bundled in the APK are copied there on first start ({@link AndroidPlatform#prepare()}).
 */
public class AndroidLauncher extends AndroidApplication {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        File home = getExternalFilesDir(null);
        if (home == null) home = getFilesDir(); // shared storage not mounted
        System.setProperty("kk.home", home.getAbsolutePath());
        System.setProperty("kk.charts", new File(home, "Charts").getAbsolutePath());
        DisplayMetrics dm = getResources().getDisplayMetrics();
        screen = dm.widthPixels + "×" + dm.heightPixels + " " + dm.densityDpi + "dpi sw"
            + getResources().getConfiguration().smallestScreenWidthDp + "dp";
        keepCrashes(new File(home, "crash.txt"));
        if (getResources().getConfiguration().smallestScreenWidthDp < 600) Gfx.phone();
        else Gfx.tablet();
        AndroidApplicationConfiguration configuration = new AndroidApplicationConfiguration();
        configuration.useImmersiveMode = true;
        configuration.useAccelerometer = false;
        configuration.useCompass = false;
        configuration.useWakelock = true; // keep the screen on while listening through a song
        initialize(new CharterApp(new AndroidPlatform(this), null), configuration);
    }

    /**
     * Writes any crash to {@code file} before Android closes the app, for the library to show on the next start
     * (Kelvin 2026-12-20: a tablet that is not hers closes when a chart opens, and nobody can read its log).
     */
    /** The screen as this start found it, for the crash record. */
    private static String screen = "";

    private static void keepCrashes(File file) {
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
            try (PrintWriter w = new PrintWriter(new FileWriter(file, true))) {
                w.println(new Date() + " · Charter " + CharterApp.VERSION + " · " + Build.MANUFACTURER + " "
                    + Build.MODEL + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ") · "
                    + thread.getName());
                e.printStackTrace(w);
                memory(w);
            } catch (IOException | RuntimeException ignored) {
                // nothing more to do while crashing
            }
            if (before != null) before.uncaughtException(thread, e);
        });
    }

    /**
     * The memory and every other thread at the crash: a heap that ran out (a tablet, Kelvin 2026-12-20, when a
     * 200 KB chart opened) shows here which thread was still working.
     */
    private static void memory(PrintWriter w) {
        Runtime r = Runtime.getRuntime();
        long mb = 1 << 20;
        w.println("memory: java " + (r.totalMemory() - r.freeMemory()) / mb + " / " + r.maxMemory() / mb
            + " MB, native " + Debug.getNativeHeapAllocatedSize() / mb + " MB · screen " + screen);
        for (Map.Entry<Thread, StackTraceElement[]> t : Thread.getAllStackTraces().entrySet()) {
            StackTraceElement[] st = t.getValue();
            if (st.length == 0) continue;
            w.println("-- " + t.getKey().getName() + " (" + t.getKey().getState() + ")");
            for (int i = 0; i < Math.min(st.length, 10); i++) w.println("\tat " + st[i]);
        }
    }
}
