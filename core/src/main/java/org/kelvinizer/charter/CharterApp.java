package org.kelvinizer.charter;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.utils.TimeUtils;
import com.badlogic.gdx.utils.viewport.FitViewport;
import org.kelvinizer.gameplay.CharterPreview;
import org.kelvinizer.ui.Draw;

/**
 * K&K 谱面编辑器程序：建好绘图、输入和曲库，在曲库和编辑器两个界面之间切换。
 * The K&K chart editor application: creates the shared drawing helpers, the input handler and
 * the library, and runs the current screen (library or editor) on a 1920 × 1080 canvas (1344 × 840 on a
 * tablet) that is fitted into the (resizable) window.
 */
public final class CharterApp extends ApplicationAdapter {
    /** The Charter's version, shown in the window title, the library and the editor (Kelvin 2026-12-17). */
    public static final String VERSION = "3.3.1";
    /** One screen of the editor. */
    interface View {
        /** Draws the screen and handles its input (inside the batch's begin / end). */
        void frame(float dt);

        /** The window wants to close: run {@code quit} when that is fine (maybe after asking). */
        void close(Runnable quit);

        void dispose();
    }

    final Platform platform;
    Draw draw;
    Gfx g;
    Im im;
    OrthographicCamera cam;
    FitViewport vp;
    Library lib;
    CharterPreview preview;
    private View view, next;
    private boolean quitting;
    /** Optional self-test: screenshots of each screen, then exit (see the launcher). */
    private final AutoTest test;
    /** Optional self-test of the 写谱 layout ({@code -Dkk.nexttest=<folder>}). */
    private final NextTest nextTest;

    public CharterApp(Platform platform, String autotestDir) {
        this.platform = platform;
        this.test = autotestDir != null ? new AutoTest(this, autotestDir) : null;
        String nt = System.getProperty("kk.nexttest");
        this.nextTest = nt != null && test == null ? new NextTest(this, nt) : null;
    }

    @Override
    public void create() {
        draw = new Draw();
        g = new Gfx(draw);
        cam = new OrthographicCamera();
        vp = new FitViewport(Gfx.W, Gfx.H, cam);
        vp.update(Gdx.graphics.getWidth(), Gdx.graphics.getHeight(), true);
        g.pixelsPerUnit(vp.getScreenWidth() / Gfx.W);
        im = new Im(g, vp, platform);
        Gdx.input.setInputProcessor(im);
        Gdx.input.setCatchKey(Input.Keys.BACK, true); // Android's back key goes to the screens, not out of the app
        platform.prepare();
        preview = new CharterPreview(draw);
        lib = Library.open();
        lib.scan();
        view = new LibraryScreen(this, null);
        canvas(false);
        lastCrash();
    }

    /**
     * Shows the crash that the Android launcher wrote to {@code crash.txt} last time (Kelvin 2026-12-20: a tablet
     * that is not hers closes as soon as a chart opens, with no cable to read its log): its first lines, and 复制 puts
     * all of it on the clipboard to send on. The file is renamed so that it shows once.
     */
    private void lastCrash() {
        String home = System.getProperty("kk.home");
        if (home == null) return;
        FileHandle f = Gdx.files.absolute(home).child("crash.txt");
        if (!f.exists()) return;
        final String all;
        try {
            all = f.readString("UTF-8");
            f.moveTo(f.sibling("crash-" + TimeUtils.millis() + ".txt"));
        } catch (RuntimeException e) {
            return;
        }
        StringBuilder head = new StringBuilder();
        for (String line : all.split("\n")) {
            if (head.length() + line.length() > 420) break;
            head.append(line.trim()).append('\n');
        }
        im.open(new Im.Modal("上次闪退了", "点「复制」，把整段记录发给 Kelvin：\n" + head, new String[]{"复制", "关闭"},
            (b, t) -> {
                if (b == 0) Gdx.app.getClipboard().setContents(all);
            }));
    }

    /**
     * A tablet's canvas (Kelvin 2026-12-17): the editor's 写谱 layout on 1920 × 1200, the other screens on 1344 × 840.
     * A phone (Kelvin 2026-12-18) is as wide as the screen: 390 high in the library, 720 high in the editor and in
     * the jacket framing dialog (Kelvin 2026-12-19). The desktop keeps 1920 × 1080.
     */
    void canvas(boolean editor) {
        if (!Gfx.TABLET) return;
        float w = editor ? 1920f : 1344f, h = editor ? 1200f : 840f;
        boolean crop = view instanceof LibraryScreen && ((LibraryScreen) view).crop != null;
        if (Gfx.PHONE) {                                    // a phone: as wide as the screen
            float sw = Gdx.graphics.getWidth(), sh = Math.max(1, Gdx.graphics.getHeight());
            // the editor: the old tablet layout on a 720-high canvas, the framing dialog too; the library keeps its 390
            boolean big = editor || crop;
            h = big ? EditorScreen.PHONE_H : Gfx.PHONE_H;
            w = Math.round(big ? Math.max(1344f, Math.min(1720f, h * sw / sh))
                : Math.max(760f, Math.min(960f, h * sw / sh)));
        }
        if (w == Gfx.W && h == Gfx.H) return;
        Gfx.W = w;
        Gfx.H = h;
        vp.setWorldSize(Gfx.W, Gfx.H);
        vp.update(Gdx.graphics.getWidth(), Gdx.graphics.getHeight(), true);
        g.pixelsPerUnit(vp.getScreenWidth() / Gfx.W);
        if (editor) EditorScreen.fullView(EditorScreen.full);
    }

    void show(View v) {
        next = v;
    }

    View view() {
        return view;
    }

    @Override
    public void resize(int width, int height) {
        if (width > 0 && height > 0) {
            vp.update(width, height, true);
            g.pixelsPerUnit(vp.getScreenWidth() / Gfx.W);
            if (Gfx.PHONE) canvas(view instanceof EditorScreen);   // its canvas is as wide as the screen
        }
    }

    /** The app goes to the background (Android may then close it): keep a copy of unsaved work. */
    @Override
    public void pause() {
        if (view instanceof EditorScreen) ((EditorScreen) view).autosaveNow();
    }

    @Override
    public void render() {
        float dt = Math.min(Gdx.graphics.getDeltaTime(), 0.1f);
        Gdx.gl.glClearColor(0.01f, 0.02f, 0.07f, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        vp.apply();
        g.batch.setProjectionMatrix(cam.combined);
        g.batch.begin();
        g.rect(0f, 0f, Gfx.W, Gfx.H, Gfx.BG);
        if (test != null) test.before();
        if (nextTest != null) nextTest.before();
        im.begin(dt);
        view.frame(dt);
        im.overlay();
        g.batch.end();
        im.end();
        if (test != null) test.after();
        if (nextTest != null) nextTest.after();
        if (next != null) {
            view.dispose();
            view = next;
            next = null;
            canvas(view instanceof EditorScreen);
        }
    }

    /**
     * Called by the launcher when the window is asked to close.
     *
     * @return true to close now; false to keep the window (the screen may ask about unsaved work first)
     */
    public boolean closeRequested() {
        if (quitting || view == null) return true;
        view.close(() -> {
            quitting = true;
            Gdx.app.exit();
        });
        return quitting;
    }

    @Override
    public void dispose() {
        if (view != null) view.dispose();
        preview.dispose();
        g.dispose();
        draw.dispose();
    }
}
