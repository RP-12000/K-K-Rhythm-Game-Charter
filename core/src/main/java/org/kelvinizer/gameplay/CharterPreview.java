package org.kelvinizer.gameplay;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import org.kelvinizer.elements.Channels;
import org.kelvinizer.elements.Chart;
import org.kelvinizer.elements.LaneLayout;
import org.kelvinizer.elements.Line;
import org.kelvinizer.elements.Note;
import org.kelvinizer.fx.HitFx;
import org.kelvinizer.library.Difficulty;
import org.kelvinizer.play.Judgement;
import org.kelvinizer.profile.Settings;
import org.kelvinizer.ui.Draw;
import org.kelvinizer.ui.Fonts;
import org.kelvinizer.ui.GlitchText;
import org.kelvinizer.ui.SpaceBatch;
import org.kelvinizer.ui.Ui;

import java.util.Arrays;

/**
 * 谱面编辑器的预览：用游戏自己的引擎（自动播放）和渲染器，在任意时刻画出谱面，和游戏里看到的一样（编辑时也是游戏的 3D 视角）；
 * 「实机」时再加上游戏的 HUD 和打击特效，和游戏里的自动游玩一样（不画暂停键，没有打击音）。也可以换成别的屏幕比例，照游戏在那种屏幕上的适配来画。
 * 导出预览视频时，照游戏从开场的 3、2、1 倒计时一直放到结尾的横幅。
 * The chart editor's preview: draws a chart at any song time with the game's own engine (autoplay)
 * and renderers, so it looks exactly like a perfect run in the game. It lives in this package
 * because the renderers are package-private. The field is fitted to a 16 : 10 screen, the game's
 * 1920 × 1200 reference frame (Kelvin 2026-10-19), so the preview shows that frame unstretched; {@link #setScreen}
 * shows the game on another screen, fitted as the game fits it there (Kelvin 2026-11-21 17:24).
 * Live ({@link #setLive}, 实机, Kelvin 2026-10-27) it also shows what the game's autoplay run shows: the HUD
 * ({@link GameplayHud}: combo, AUTOPLAY, judgement word, score, progress bar, difficulty chip, title and time, without
 * the pause control) and the hit effects ({@link HitFx}, {@link FeedbackLayer}, the field's ripples), fed as
 * {@code GameplayScreen} feeds them, with the game's default settings and no hit sounds. The curtains (水帘) are
 * drawn last, over everything, by {@link #drawCurtains}, in both modes. For a preview video {@link #beginRun} plays a
 * run as the game does from its start: the start countdown, the lanes' and the HUD's intro and the end banner
 * (Kelvin 2026-11-22 18:35).
 */
public final class CharterPreview {
    /** The HUD's entrance (slide-in) has always ended. */
    private static final float SETTLED = 10f;
    /** A step of the song time longer than this (ms) is a jump (a click on the timeline), not playback. */
    private static final double JUMP_MS = 250.0;
    /** After a jump the HUD shows the new state as if this long had passed (s): no punch, pop or word is left. */
    private static final float SETTLE = 1f;
    /** Room kept around the pause control when the corner HUD is clipped around it (world units). */
    private static final float PAUSE_ROOM = 4f;

    private final FieldRenderer field;
    private final NoteRenderer notes;
    private final TrailRenderer trails;
    private final TideWash wash;
    private final VeilRenderer veils;
    /** The curtains (水帘): drawn last by {@link #drawCurtains}, blurring everything under them. */
    private final VeilRenderer curtains;
    private boolean curtained;
    private final Fonts fonts = new Fonts();
    private final HitFx fx;
    private final FeedbackLayer feedback;
    private final GameplayHud hud;
    /** The HUD's glitch text, shared with {@link #run}. */
    private final GlitchText glitch;
    /** Records the HUD's text so each font page is one draw call (as the game screen). */
    private final DeferredBatch text = new DeferredBatch();
    /** The game's defaults: what a new player's autoplay run shows. */
    private final Settings settings = new Settings();
    private final GameEngine engine = new GameEngine();
    /** The game's 3D view (Kelvin 2026-11-07) over {@link #frame}: 实机, and editing unless {@link #edit3D} is off. */
    private final View3D view = new View3D();
    /** A chart format v7 chart's veils and curtains, worked out through the view each frame (game 7.222). */
    private final Volumes7 volumes = new Volumes7();
    /** The preview's world as the game's flat camera sees it, centred at (960, 540): 1920 × 1200 on 16 : 10. */
    private final OrthographicCamera frame = new OrthographicCamera(1920f, 1200f);
    /** While the view is on: the preview's own (flat) projection, the frame's screen onto it, the view's own matrix. */
    private final Matrix4 shown = new Matrix4(), toShown = new Matrix4(), own = new Matrix4();
    /** The beat the last {@link #begin3D} turned the view for. */
    private float viewBeat;
    /** While the view is on: the view carried onto the preview (world → the preview's clip space). */
    private final Matrix4 mapped = new Matrix4();
    /** The editor's own zoom of the 3D view ({@link #zoom}) and its matrix. */
    private float zoom = 1f;
    private final Matrix4 zoomM = new Matrix4();
    /** True while the last {@link #draw} went through the view: the editor draws its marks through {@link #mapped}. */
    private boolean drawn3D;
    /**
     * The edit view draws the game's 3D view as 实机 does (Kelvin 2026-11-07 19:48「我一点进去就需要是这样的模式，实机只是加了
     * combo，autoplay，打击特效等元素」); off = the flat front view (the self-test's scripted clicks are laid out on it).
     */
    public static boolean edit3D = true;
    private final GameEvent ev = new GameEvent();
    /** Fake clock for the engine: the preview sets the song time directly. */
    private long fakeNanos = 1_000_000_000L;
    private Chart chart;
    /** The chart the notes last began: going back in it only rewinds them (their begin takes long on big charts). */
    private Chart begun;
    private double engineMs = Double.NaN;
    private float runTime;
    private int syncHint = Settings.SYNC_HINT_HIGHLIGHT;
    private boolean live;
    /** The difficulty on the live HUD's chip. */
    private Difficulty diff;
    /** The hit effect of each held lane STREAM, by note index (−1 = none). */
    private int[] holdFx = new int[0];
    private final float[] basePt = new float[2];
    /** Where {@link #sinkFx} puts a hit effect. */
    private final float[] fxPt = new float[2];
    /** The shared drawing helper ({@link #drawAreas} fills with its white). */
    private final Draw draw;
    /**
     * 「显示：判定区」 (Kelvin 2026-11-21 13:44「显示判定区间，也就是这个三维轨道投影到二维平面上可供点击的区间」, 13:45
     * 「用反色矩形，然后淡化所有轨道，突出按键」, 13:54 the game itself shows none of it): {@link #draw} fades the lanes,
     * keeps the keys as they are and inverts the colours where a press counts ({@link #drawAreas}).
     */
    private boolean areas;
    /** How much of their look the lanes keep while {@link #areas} shows. */
    private static final float AREA_FADE = 0.3f;
    /** How much the colours are inverted where only the game's widening ({@link View3D#PRESS_REACH}) reaches. */
    private static final float REACH_INVERT = 0.4f;
    /** The lanes' look this {@link #draw}: {@link #AREA_FADE} while {@link #areas} shows, else 1. */
    private float laneA = 1f;
    /**
     * The game's screen the preview shows, in pixels (Kelvin 2026-11-21 17:24「再加一个切换屏幕比例观感的，可以在不同比例下观看
     * 效果/编辑」): 1920 × 1200 is 16 : 10; {@link #fit} fits the world and the field to it as the game does.
     */
    private int screenW = 1920, screenH = 1200;
    /**
     * While a preview video is made ({@link #beginRun}, Kelvin 2026-11-22 18:35「导出为预览视频…从开头3/2/1开始倒计时」): the
     * game's start countdown and end banner, the song time its run ends at and the seconds since the run started (the
     * lanes' and the HUD's intro, GameplayScreen's {@code introT}); NaN when no video is made.
     */
    private RunOverlay run;
    private double runEndMs;
    private float introT = Float.NaN;

    public CharterPreview(Draw draw) {
        this.draw = draw;
        fit();
        field = new FieldRenderer(draw);
        notes = new NoteRenderer(draw);
        trails = new TrailRenderer(notes);
        wash = new TideWash(draw, field);
        veils = new VeilRenderer(draw);
        curtains = new VeilRenderer(draw, true);
        fx = new HitFx(draw);
        feedback = new FeedbackLayer(draw);
        glitch = new GlitchText(fonts, draw);
        hud = new GameplayHud(fonts, draw, glitch, feedback);
        engine.clock().setTimeSource(() -> fakeNanos);
        engine.clock().attach(null, 0f, false);
        // the run never finishes: 实机 plays the chart without the editor's sentinel and goes on past its last note
        engine.setFinishDelayMs(1e9f);
    }

    /** Shows or hides where presses count ({@link #areas}) from the next {@link #draw}. */
    public void setAreas(boolean on) {
        areas = on;
    }

    /** Shows the game on a {@code w × h} screen ({@link #screenW}); the run restarts at the next {@link #seek}. */
    public void setScreen(int w, int h) {
        if (w == screenW && h == screenH || w <= 0 || h <= 0) return;
        screenW = w;
        screenH = h;
        fit();
        engineMs = Double.NaN;
    }

    /** @return the width of the world the preview shows (world units, centred at x 960; 1920 on 16 : 10) */
    public float worldW() {
        return frame.viewportWidth;
    }

    /** @return the height of the world the preview shows (world units, centred at y 540; 1200 on 16 : 10) */
    public float worldH() {
        return frame.viewportHeight;
    }

    /** @return how notes that share their beat are marked, as the game's {@link Settings#syncHint}. */
    public int syncHint() {
        return syncHint;
    }

    /** Marks notes that share their beat like the game setting {@link Settings#syncHint} with value {@code mode}. */
    public void setSyncHint(int mode) {
        syncHint = mode;
        notes.setSyncHint(mode);
    }

    /**
     * 实机 on or off: the game's HUD and hit effects, for a run of {@code diff} (the HUD's chip). The run restarts at
     * the next {@link #seek}.
     */
    public void setLive(boolean on, Difficulty diff) {
        if (on == live && (!on || diff == this.diff)) return;
        live = on;
        this.diff = diff;
        engineMs = Double.NaN;
        if (!on) clearFx();
    }

    /** Uses {@code chart} from the next {@link #seek} on (the run restarts there). */
    public void setChart(Chart chart) {
        this.chart = chart;
        engineMs = Double.NaN;
    }

    public Chart chart() {
        return chart;
    }

    /** @return the engine (frame geometry: {@link GameEngine#layout()}, {@link GameEngine#lineY}). */
    public GameEngine engine() {
        return engine;
    }

    /**
     * Moves the preview to song time {@code ms} (judgement time). Going back restarts the
     * autoplay run silently and replays it up to {@code ms} in one step; the notes keep their
     * tables while the chart is the same (Kelvin 2026-11-15「时间轴正向前进速度远高于倒退」).
     *
     * @param dt      seconds since the last frame (animations run only while playing)
     * @param playing true while the music plays (hit effects, waves)
     */
    public void seek(double ms, float dt, boolean playing) {
        if (chart == null) return;
        boolean jump = Double.isNaN(engineMs) || ms < engineMs - 0.01 || engine.isFinished();
        // the same moment as the last frame (parked while editing): the run stays as it is, nothing to work out again
        // (Kelvin 2026-11-20「现在预览也开始卡了」: every lane was laid out again each frame)
        boolean still = !jump && ms == engineMs;
        if (jump) restart(ms);
        // a click on the timeline or a move while paused: the notes passed on the way were not hit just now
        else jump = ms - engineMs > JUMP_MS || !playing && Math.abs(ms - engineMs) > 0.5;
        double now = engine.clock().nowMs();
        if (ms > now) fakeNanos += (long) ((ms - now) * 1e6);
        if (!still) engine.update();
        engineMs = ms;
        while (engine.pollEvent(ev)) {
            if (!playing || jump) continue;
            if (live) feedLive();
            else feed();
        }
        float d = playing ? dt : 0f;
        runTime += d;
        if (running()) introT += d;
        if (live) {
            if (jump) clearFx();
            moveHoldFx();
            double vb = engine.visualBeat();
            fx.setBeatLength((float) engine.chart().msBetween(vb, vb + 0.25) * 0.004f); // held ripples every 1/4 beat
            fx.update(d);
        }
        wash.update(d, engine, runTime);
        field.update(d, engine);
        // after a jump the HUD takes the new score and combo as SETTLE seconds ago: no count-up or punch is left
        if (live) hud.update(jump ? SETTLE : d, engine, jump ? runTime - SETTLE : runTime);
    }

    /**
     * Fits the world and the field to the game's screen {@link #screenW} × {@link #screenH} as GameplayScreen does: the
     * world at least 1920 × 1080 centred at (960, 540) ({@code Ui.onResize}), the field stretched to it, a scene in
     * space ({@link Chart#spatial}) in proportion. On 16 : 10 that is 1920 × 1200, so world y is reference y − 60 and
     * the renderers' screen edges (−60 … 1140) are the frame's.
     */
    private void fit() {
        Ui.onResizeIfChanged(screenW, screenH);
        Field.fit(Ui.worldW(), Ui.worldH(), chart != null && chart.spatial());
        frame.viewportWidth = Ui.worldW();
        frame.viewportHeight = Ui.worldH();
    }

    private void restart(double ms) {
        fit();
        engine.load(chart, true);
        engine.setLeadInMs((float) Math.min(engine.leadInMs(), Math.floor(ms) - 1.0));
        engine.start();
        field.begin(chart);
        notes.setStyle(1f, true);
        if (chart == begun) notes.rewind();
        else notes.begin(chart);
        begun = chart;
        trails.begin(chart);
        wash.clear();
        if (!live) return;
        if (holdFx.length < chart.noteCount()) holdFx = new int[chart.noteCount()];
        clearFx();
        hud.begin(chart.title(), diff, chart.chartConstant(), true, settings);
    }

    private void clearFx() {
        fx.clear();
        feedback.clear();
        Arrays.fill(holdFx, -1);
    }

    private void feed() {
        Line line = ev.line;
        boolean universal = ev.has(GameEvent.FLAG_UNIVERSAL);
        if (ev.type == GameEvent.HIT) {
            if (universal) washHit(line, ev.judgement == Judgement.RESONANCE);
            else if (line != null) field.bead(line, ev.x, runTime);
        } else if (ev.type == GameEvent.HOLD_END && ev.has(GameEvent.FLAG_COMPLETED)
            && ev.has(GameEvent.FLAG_TIDE_STREAM)) {
            wash.complete(engine, ev.note, line, ev.judgement == Judgement.RESONANCE, runTime);
        }
    }

    /** A TIDE's hit: along its sea when the note lands on one, else along its line (GameplayScreen.consumeEvents). */
    private void washHit(Line line, boolean resonance) {
        Note on = ev.note >= 0 ? chart.note(ev.note) : null;
        if (on != null && on.sea() != null) wash.hitSea(on.sea(), line, resonance, runTime);
        else wash.hit(engine, ev.note, line, resonance, runTime); // on the lanes it spans (game 7.240)
    }

    /** Live: {@code GameplayScreen.consumeEvents} for an autoplay run at High quality, without the sounds. */
    private void feedLive() {
        Line line = ev.line;
        // where the note lands: its line, or its sea
        float ly = line == null ? ev.y : ev.note >= 0 ? engine.landY(chart.note(ev.note)) : engine.lineY(line);
        boolean sky = line == Line.UPPER;
        boolean universal = ev.has(GameEvent.FLAG_UNIVERSAL);
        switch (ev.type) {
            case GameEvent.HIT: {
                float x = universal ? ev.touchX : ev.x;
                if (!universal) { // TIDE: none
                    // sinkFx first: it fills fxPt, which the call below reads
                    float k = sinkFx(ev.note, x, ly) * keyFx(ev.note);
                    fx.tap(fxPt[0], fxPt[1], ev.judgement, k, sky);
                }
                hitFeedback(line, ly, x, universal);
                if (universal) washHit(line, ev.judgement == Judgement.RESONANCE);
                else if (line != null) field.pulseColumn(line, ev.lane); // autoplay's contact
                hud.judgement(ev.judgement, ev.dtMs, ev.x, line, ly, runTime);
                break;
            }
            case GameEvent.HOLD_START: {
                boolean based = ev.note >= 0 && holdBase(ev.note);
                float k = sinkFx(ev.note, ev.x, ly) * keyFx(ev.note);
                float bx = based ? basePt[0] : fxPt[0], by = based ? basePt[1] : fxPt[1];
                if (ev.note >= 0) {
                    if (holdFx[ev.note] >= 0) fx.holdEnd(holdFx[ev.note], false);
                    holdFx[ev.note] = fx.holdStart(bx, by, ev.judgement, k, sky);
                }
                if (!ev.has(GameEvent.FLAG_REGRAB)) {
                    fx.head(bx, by, ev.judgement, k, sky);
                    hitFeedback(line, ly, ev.x, false);
                    hud.judgement(ev.judgement, ev.dtMs, ev.x, line, ly, runTime);
                }
                if (line != null) field.pulseColumn(line, ev.lane);
                break;
            }
            case GameEvent.HOLD_END: {
                boolean completed = ev.has(GameEvent.FLAG_COMPLETED);
                boolean tide = ev.has(GameEvent.FLAG_TIDE_STREAM);
                int h = ev.note >= 0 ? holdFx[ev.note] : -1;
                if (h >= 0) {
                    if (completed && holdEndBase(ev.note)) fx.holdMove(h, basePt[0], basePt[1]);
                    fx.holdEnd(h, completed); // a completed STREAM ends with its release splash at the base
                    holdFx[ev.note] = -1;
                } else if (completed && !tide) {
                    boolean based = ev.note >= 0 && holdEndBase(ev.note);
                    float k = sinkFx(ev.note, ev.x, ly) * keyFx(ev.note);
                    fx.release(based ? basePt[0] : fxPt[0], based ? basePt[1] : fxPt[1], ev.judgement, k, sky);
                }
                if (completed) {
                    if (tide) wash.complete(engine, ev.note, line, ev.judgement == Judgement.RESONANCE, runTime);
                } else {
                    float k = sinkFx(-1, ev.x, sky ? ly - 120f : ly + 120f); // fills fxPt
                    fx.lost(fxPt[0], fxPt[1], k);
                    if (!spanFlash(ev.note, line)) field.flash(line, ev.lane, false, runTime);
                    hud.judgement(Judgement.LOST, 0f, ev.x, line, ly, runTime);
                    if (tide) wash.drain(engine, ev.note, line, runTime); // unless another one keeps it up
                }
                break;
            }
            case GameEvent.LOST: {
                float k = sinkFx(-1, ev.x, sky ? ly - 120f : ly + 120f); // fills fxPt
                fx.lost(fxPt[0], fxPt[1], k);
                if (universal && !spanFlash(ev.note, line)) field.flashWindow(line, false, runTime);
                else if (ev.lane >= 0) field.flash(line, ev.lane, false, runTime); // a DRAG off the lanes: none
                hud.judgement(Judgement.LOST, 0f, ev.x, line, ly, runTime);
                break;
            }
            case GameEvent.MINE:
                feedback.mineShock(ev.touchX, ly, runTime);
                field.flash(line, ev.lane, true, runTime);
                hud.mineBreak();
                hud.mineWord(ev.x, line, ly, runTime);
                break;
            default:
                break;
        }
    }

    /**
     * A missed TIDE or TIDE STREAM over separate lanes flashes each column it spans instead of the window, as
     * {@code GameplayScreen.spanFlash} (game 7.240, Kelvin 2026-11-11 05:30 「只在那些跨过的轨道」).
     *
     * @return false when it is not one (no note, one on a sea, or the lanes are not separate)
     */
    private boolean spanFlash(int note, Line line) {
        if (note < 0 || line == null || !engine.layout().separate()) return false;
        Note n = chart.note(note);
        if (n.type().inLane() || n.sea() != null) return false;
        int m = wash.columns(engine, note);
        for (int k = 0; k < m; k++) field.flash(line, wash.column(k), false, runTime);
        return true;
    }

    /** The hit ripple and EARLY / LATE chevron of a judged lane hit (a TIDE swells the tide wash instead). */
    private void hitFeedback(Line line, float ly, float x, boolean universal) {
        if (line == null || universal) return;
        field.ripple(line, x, 4f, runTime);
        if (settings.showsEarlyLate(ev.judgement, ev.dtMs)) feedback.chevron(ev.x, line, ly, ev.dtMs > 0f, runTime);
    }

    /** Moves the effects of every held lane STREAM to its base as drawn this frame. */
    private void moveHoldFx() {
        for (int k = 0; k < engine.activeHoldCount(); k++) {
            int i = engine.activeHold(k);
            if (i < holdFx.length && holdFx[i] >= 0 && holdBase(i)) fx.holdMove(holdFx[i], basePt[0], basePt[1]);
        }
    }

    /**
     * How much bigger key {@code note}'s hit effects show than a default key's: the game's own
     * {@link GameplayScreen#keyFx} (game 7.231, Kelvin 2026-11-10 04:35「把打击特效的大小和按键大小绑定」; no upper
     * bound since 7.245, Kelvin 2026-11-15「打击特效怎么那么小，轨道不是很大吗」).
     */
    private float keyFx(int note) {
        return note < 0 ? 1f : GameplayScreen.keyFx(engine.layout(), chart.note(note));
    }

    /**
     * Puts into {@link #fxPt} where the hit effect of note {@code note} at (x, y) shows, as GameplayScreen.sinkFx does
     * (game 7.209 – 7.217): at its column's middle and its own depth, drawn on the effects' plane towards the eye,
     * through its turned lane or sea when it is on one; without a note (−1) the point (x, y) of the flat picture at the
     * columns' middle (a LOST mark). The effects' plane faces the camera (Kelvin 2026-11-15 06:08
     * 「328拍粒子特效有纵深错位问题」).
     *
     * @return the effect's size factor: 1 at the columns' depth facing straight and while the view is off; 0 behind the
     *         eye (nothing of it shows)
     */
    private float sinkFx(int note, float x, float y) {
        fxPt[0] = x;
        fxPt[1] = y;
        if (!drawn3D || !view.active()) return 1f;
        if (note < 0) return view.frameFx(-1, x, y, 0f, fxPt);
        Note n = chart.note(note);
        LaneLayout lay = engine.layout();
        // at its column's middle, its origin (game 7.217: a base shorter than 240 brings its front in)
        float own = Channels.at(n.space(), Channels.SOLID, Channels.Z, engine.visualBeat())
            - 0.5f * (LaneLayout.DEFAULT_LENGTH - lay.keyLength(n));
        int f = view.keyFrame(lay, n); // on its turned lane or sea (game 7.216): its frame
        return view.frameFx(f, x, y, f >= 0 ? own : lay.keyMoveZ(n) + own, fxPt);
    }

    /** Puts where the effects of STREAM {@code note} start into {@link #basePt}: its key's hit point as drawn now. */
    private boolean holdBase(int note) {
        Note n = engine.chart().note(note);
        return notes.effectPoint(engine, n, Math.max(engine.visualBeat(), n.judgement()), basePt);
    }

    /** Like {@link #holdBase}, for a completed STREAM's release splash: its base when it ends, never later. */
    private boolean holdEndBase(int note) {
        Note n = engine.chart().note(note);
        float beat = Math.min(Math.max(engine.visualBeat(), n.judgement()), n.endBeat());
        return notes.effectPoint(engine, n, beat, basePt);
    }

    /**
     * Draws the field, notes and veils in world coordinates (on 16 : 10 the 1920 × 1200 frame, y from −60 to 1140) with
     * {@code batch}, which must be begun with the projection already set (DESIGN §5.1 order); live, also the HUD
     * beneath the notes and the hit effects ({@link #drawCorners} draws the rest of the HUD).
     *
     * @param zoneK judgement zone hint strength (1 = the game's default)
     */
    public void draw(SpriteBatch batch, float zoneK) {
        if (chart == null) return;
        field.clearApproach();
        notes.setStyle(1f, true);
        notes.prepare(engine, field, true);
        trails.setQuality(HitFx.QUALITY_HIGH);
        wash.setStyle(false, HitFx.QUALITY_HIGH);
        trails.prepare(engine, wash.quadsBound());
        laneA = areas ? AREA_FADE : 1f; // the columns, mother planes, seas and separators fade; the keys stay
        // the game's 3D view (finite lanes always, else off the default) the game's way, editing too: the field and the
        // notes through it, 实机's HUD flat
        boolean v3 = (live || edit3D) && begin3D(batch);
        drawn3D = v3;
        field.setSpace(v3 ? view : null); // moved columns' depth, as GameplayScreen (game 7.210)
        field.drawUnder(engine, zoneK, laneA * intro());
        if (!v3) field.drawSeas(engine, NoteShapes.songSeconds(engine)); // in 3D drawn behind, with the columns
        wash.draw(engine);
        // the veils cover the field and notes, beneath the hit effects; live, the HUD beneath the notes stays above the
        // most prominent veil: drawn outside it here, inside it again after the veils (GameplayScreen.drawVeils)
        veils.setSpace(v3 ? view : null); // their depth through the view, as GameplayScreen (game 7.209)
        // chart format v7: boxes and ellipsoids worked out through the view's own projection (not the one carried onto
        // the preview), then drawn on the frame's screen (GameplayScreen, game 7.222)
        if (v3) view.combined().set(own);
        volumes.update(chart, engine.visualBeat(), v3 ? view : null);
        if (v3) view.combined().set(mapped);
        boolean seven = !chart.volumes7().isEmpty();
        boolean veiled = seven ? veils.prepare7(volumes, runTime, 1f)
            : veils.prepare(engine.veils(), engine.visualBeat(), runTime, 1f);
        curtained = seven ? curtains.prepare7(volumes, runTime, 1f)
            : curtains.prepare(engine.curtains(), engine.visualBeat(), runTime, 1f);
        veils.setView(v3 && !seven ? view.combined() : null); // in 3D old veils lie on the field, the HUD stays flat
        if (v3) flat(batch);
        boolean clipped = live && veiled && veils.clipBegin(batch, false);
        if (live) {
            hud.drawUnder(batch, hudT(), runTime, true);
            text.start(batch);
            hud.setCentreCover(running() ? run.bannerCover(engine.judgeMs(), runEndMs) : 0f);
            hud.drawUnderText(text, engine, runTime, true);
            feedback.drawText(text, fonts, runTime);
            if (clipped) {
                text.replayKeep();
                veils.clipEnd(batch);
            } else {
                text.replay();
            }
        }
        if (v3) deep(batch);
        field.drawLines(engine, runTime, running() ? introT : 1f);
        notes.drawBands(engine, runTime);
        trails.draw(engine);
        notes.draw(engine, runTime);
        if (veiled && seven) { // on the frame's screen, then their edges in 3D (GameplayScreen.drawVeils)
            if (v3) flat(batch);
            veils.draw(batch);
            if (v3) {
                batch.end();
                view.drawVolumes(volumes, 1f);
                batch.begin();
                batch.setProjectionMatrix(view.combined());
            }
        } else if (veiled) {
            if (v3) space(batch, false); // the veils' shaders as before, through the view's projection (game 7.226)
            LaneLayout lay = engine.layout();
            veils.draw(batch, engine.lineY(Line.LOWER), field.strokeHalf(Line.LOWER, runTime),
                engine.lineY(Line.UPPER), field.strokeHalf(Line.UPPER, runTime), lay.windowLeft(), lay.windowRight());
        }
        if (veiled) {
            if (clipped) {
                if (v3) batch.setProjectionMatrix(shown); // the HUD again inside, flat (GameplayScreen.drawVeils)
                if (veils.clipBegin(batch, true)) {
                    hud.drawUnder(batch, hudT(), runTime, true);
                    text.replay();
                    veils.clipEnd(batch);
                }
                if (v3) batch.setProjectionMatrix(view.combined());
            }
        }
        if (running()) { // the end banner's scrim over the notes (GameplayScreen)
            if (v3) flat(batch);
            run.drawBannerScrim(engine.judgeMs(), runEndMs);
        }
        int src = batch.getBlendSrcFunc();
        int dst = batch.getBlendDstFunc();
        int srcA = batch.getBlendSrcFuncAlpha();
        int dstA = batch.getBlendDstFuncAlpha();
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE);
        if (v3) deep(batch);
        field.drawAdditive(engine, runTime, live ? engine.scores().combo() : 0, live ? beatPulse() : 0f);
        notes.drawGlows();
        if (live) {
            if (v3) flat(batch);
            feedback.drawAdditive(runTime);
            if (running()) run.drawBurst(batch, engine.judgeMs(), runEndMs);
            // in 3D the hit effects are spheres round the keys, placed by the view's own projection and drawn flat,
            // facing the screen (GameplayScreen): the view's matrix back to its own (begin3D carried it over)
            if (v3) view.combined().set(own);
            fx.setView(v3 ? view : null);
            fx.draw(batch);
        }
        batch.setBlendFunctionSeparate(src, dst, srcA, dstA);
        if (v3) flat(batch);
        if (areas) drawAreas(batch, v3);
    }

    /**
     * Into the 3D field: the view's projection and the batch's space mode, where each lane's and key's own frame costs
     * no draw call (GameplayScreen.deep, game 7.226; Kelvin 2026-11-10 01:19「我的手机根本带不动这么大的3D建模」).
     */
    private void deep(SpriteBatch batch) {
        batch.setProjectionMatrix(view.combined());
        space(batch, true);
    }

    /** Out of the 3D field onto the preview: what space mode holds drawn, then the preview's flat projection. */
    private void flat(SpriteBatch batch) {
        space(batch, false);
        batch.setProjectionMatrix(shown);
    }

    /** The game's batch ({@link SpaceBatch}) into or out of its space mode; any other batch draws as before. */
    private static void space(SpriteBatch batch, boolean on) {
        if (!(batch instanceof SpaceBatch)) return;
        if (on) ((SpaceBatch) batch).beginSpace();
        else ((SpaceBatch) batch).endSpace();
    }

    // ------------------------------------------------------------------ where presses count

    /** Each lane's {@link #awaited} this frame. */
    private boolean[] await = new boolean[0];
    /** The areas {@link #drawAreas} fills: their outlines' x and y one after another, each one's start and corners. */
    private float[] polyXY = new float[512];
    private int[] polyAt = new int[32], polyLen = new int[32];
    /** True for a widening's outline ({@link View3D#pressReaches}): inverted by {@link #REACH_INVERT} only. */
    private boolean[] polyWide = new boolean[32];
    private int polyN, polyFloats;
    /** Scratch: a column's corners on the picture, then the points round them a widening reaches. */
    private final float[] corners = new float[16], ring = new float[2 * 8 * SPOKES];
    /** The ways round a widening's outline is made of, as the game looks for a press's lane (View3D.beside). */
    private static final int SPOKES = 16;
    /** Scratch: a row's spans, the areas' and the widenings'. */
    private float[] spanA = new float[64], spanW = new float[64];
    private final float[] dirTmp = new float[3], edges = new float[2], rowPt = new float[16];
    /** The view's matrix as {@link #draw} left it, put back after {@link #drawAreas}. */
    private final Matrix4 kept = new Matrix4();

    /**
     * Inverts the colours where a press counts for a lane with a key to judge now ({@link #awaited}), at the end of
     * {@link #draw}: in 3D within the outline round its column's corners on the picture ({@link View3D#pressArea}),
     * less inverted as far as the game's widening reaches round it ({@link View3D#pressReaches}); on a flat field over
     * its whole column and the 30 % of a neighbour with nothing to judge ({@link GameEngine#NEIGHBOUR_TOLERANCE}).
     * Where areas overlap the colours are inverted once.
     */
    private void drawAreas(SpriteBatch batch, boolean v3) {
        LaneLayout lay = engine.layout();
        int n = Math.min(lay.count(), chart.laneCount());
        if (n == 0 || !awaited(n)) return;
        float hw = 0.5f * frame.viewportWidth * frame.zoom, hh = 0.5f * frame.viewportHeight * frame.zoom;
        float cx = frame.position.x, cy = frame.position.y, reach = View3D.PRESS_REACH * 2f * hh;
        boolean flatField = !v3 || !lay.moving() && straight();
        polyN = polyFloats = 0;
        kept.set(view.combined());
        if (v3) view.combined().set(own); // pressArea and the front plane go through the view's own projection
        for (int i = 0; i < n; i++) {
            if (!await[i]) continue;
            if (v3 && view.pressArea(lay, i, corners)) {
                int at = polyFloats;
                boolean wide = view.pressReaches(lay, i);
                if (!wide) row(lay, i, n, cx, cy, hw, hh); // a lane of the row: its neighbours' 30 % too
                if (!addHull(corners, 8, false) || !wide) continue;
                int k = polyLen[polyN - 1];
                for (int c = 0; c < k; c++) {
                    for (int s = 0; s < SPOKES; s++) {
                        double a = 2.0 * Math.PI * s / SPOKES;
                        ring[2 * (c * SPOKES + s)] = polyXY[at + 2 * c] + reach * (float) Math.cos(a);
                        ring[2 * (c * SPOKES + s) + 1] = polyXY[at + 2 * c + 1] + reach * (float) Math.sin(a);
                    }
                }
                addHull(ring, k * SPOKES, true);
            } else if (flatField && lay.active(i) && lay.width(i) > 0f) { // a press goes to the lane under its x
                rowEdges(lay, i, n);
                float b = cy - 64f * hh, t = cy + 64f * hh; // at any height
                corners[0] = corners[6] = edges[0];
                corners[2] = corners[4] = edges[1];
                corners[1] = corners[3] = b;
                corners[5] = corners[7] = t;
                if (v3) onPicture(corners, 4, cx, cy, hw, hh);
                addHull(corners, 4, false);
            }
        }
        view.combined().set(kept);
        fill(batch, cx - hw, cx + hw, cy - hh, cy + hh);
    }

    /**
     * Marks in {@link #await} the first n lanes with a key to judge now, as the game's press takes them
     * ({@link GameEngine#awaitsPress}: a tap, hold head or DRAG within {@code TIER2 + 50} ms of the judge time, or a
     * hold running), from the chart rather than the autoplay's run, so a key it has just judged still shows.
     *
     * @return true when any lane has one
     */
    private boolean awaited(int n) {
        if (await.length < n) await = new boolean[n];
        Arrays.fill(await, 0, n, false);
        double t = engine.judgeMs(), reach = GameEngine.TIER2_MS + 50.0;
        boolean any = false;
        for (int l = 0; l < Line.COUNT; l++) {
            Line line = Line.of(l);
            for (int i = 0; i < n; i++) {
                for (Note k : chart.laneNotes(line, i)) {
                    double at = k.judgementMs();
                    if (at - reach > t) break;
                    if (!k.fake() && (at + reach >= t || t <= k.endMs())) {
                        await[i] = any = true;
                        break;
                    }
                }
            }
            for (Note k : chart.drags(line)) {
                double at = k.judgementMs();
                if (at - reach > t) break;
                int i = k.laneIndex();
                if (!k.fake() && at + reach >= t && i >= 0 && i < n) await[i] = any = true;
            }
        }
        return any;
    }

    /**
     * Into {@link #edges} how far a press reaches lane i of the row by the engine's rule (GameEngine.neighbourLane):
     * its own place and 30 % of a neighbour's with nothing to judge, or of its own past the last lane.
     */
    private void rowEdges(LaneLayout lay, int i, int n) {
        float tol = GameEngine.NEIGHBOUR_TOLERANCE, w = lay.width(i);
        int p = i - 1, q = i + 1;
        while (p >= 0 && !lay.active(p)) p--;
        while (q < n && !lay.active(q)) q++;
        edges[0] = lay.left(i) - (p < 0 ? tol * w : await[p] ? 0f : tol * lay.width(p));
        edges[1] = lay.right(i) + (q >= n ? tol * w : await[q] ? 0f : tol * lay.width(q));
    }

    /**
     * {@link #corners} of a lane of the row in 3D (unturned, unsized, unmoved in depth) widened to {@link #rowEdges},
     * as {@link View3D#pressArea} makes them: a press on a neighbour's column near it lands there and the engine gives
     * it to this lane. Left as they are when a corner would not be in front of the eye.
     */
    private void row(LaneLayout lay, int i, int n, float cx, float cy, float hw, float hh) {
        rowEdges(lay, i, n);
        float[] m = own.val;
        float l = edges[0], w = edges[1] - edges[0], deep = -view.worldZ(lay.length(i)), near = view.nearPlane();
        float mid = 0.5f * (engine.lineY(Line.LOWER) + engine.lineY(Line.UPPER));
        float y0 = mid - 128f * hh, y1 = mid + 128f * hh;
        float up = m[Matrix4.M31];
        float least = m[Matrix4.M30] * l - m[Matrix4.M32] * deep + m[Matrix4.M33] + Math.min(m[Matrix4.M30] * w, 0f)
            + Math.min(m[Matrix4.M32] * deep, 0f);
        if (up > 0f) y0 = Math.max(y0, (1.01f * near - least) / up);
        if (up < 0f) y1 = Math.min(y1, (1.01f * near - least) / up);
        if (!(y0 < y1)) return;
        for (int c = 0; c < 8; c++) {
            float x = (c & 1) == 0 ? l : l + w, y = (c & 2) == 0 ? y0 : y1, z = (c & 4) == 0 ? -deep : 0f;
            float pw = m[Matrix4.M30] * x + m[Matrix4.M31] * y + m[Matrix4.M32] * z + m[Matrix4.M33];
            if (!(pw > near)) return;
            rowPt[2 * c] = cx + hw * (m[Matrix4.M00] * x + m[Matrix4.M01] * y + m[Matrix4.M02] * z
                + m[Matrix4.M03]) / pw;
            rowPt[2 * c + 1] = cy + hh * (m[Matrix4.M10] * x + m[Matrix4.M11] * y + m[Matrix4.M12] * z
                + m[Matrix4.M13]) / pw;
        }
        System.arraycopy(rowPt, 0, corners, 0, 16);
    }

    /** @return true while the view faces straight ahead, so a press lands where it is on an unmoved field */
    private boolean straight() {
        view.direction(0f, 0f, 1f, dirTmp);
        return dirTmp[0] == 0f && dirTmp[1] == 0f;
    }

    /** Takes the m points of pts (x, y each) on the front plane onto the picture, through the view's own matrix. */
    private void onPicture(float[] pts, int m, float cx, float cy, float hw, float hh) {
        float[] v = own.val;
        for (int c = 0; c < m; c++) {
            float x = pts[2 * c], y = pts[2 * c + 1];
            float w = v[Matrix4.M30] * x + v[Matrix4.M31] * y + v[Matrix4.M33];
            pts[2 * c] = cx + hw * (v[Matrix4.M00] * x + v[Matrix4.M01] * y + v[Matrix4.M03]) / w;
            pts[2 * c + 1] = cy + hh * (v[Matrix4.M10] * x + v[Matrix4.M11] * y + v[Matrix4.M13]) / w;
        }
    }

    /**
     * Adds the outline round the m points of pts (x, y each; sorted in place) as an area, a widening's if
     * {@code wide} (Andrew's monotone chain).
     *
     * @return false when it encloses nothing
     */
    private boolean addHull(float[] pts, int m, boolean wide) {
        for (int a = 1; a < m; a++) { // by x, then y
            float x = pts[2 * a], y = pts[2 * a + 1];
            int b = a - 1;
            for (; b >= 0 && (pts[2 * b] > x || pts[2 * b] == x && pts[2 * b + 1] > y); b--) {
                pts[2 * b + 2] = pts[2 * b];
                pts[2 * b + 3] = pts[2 * b + 1];
            }
            pts[2 * b + 2] = x;
            pts[2 * b + 3] = y;
        }
        if (polyXY.length < polyFloats + 4 * m + 4) polyXY = Arrays.copyOf(polyXY, 2 * (polyFloats + 4 * m + 4));
        int at = polyFloats, k = 0;
        for (int pass = 0; pass < 2; pass++) { // the lower outline left to right, then the upper back
            int lo = k + 1;
            for (int a = pass == 0 ? 0 : m - 2; pass == 0 ? a < m : a >= 0; a += pass == 0 ? 1 : -1) {
                float x = pts[2 * a], y = pts[2 * a + 1];
                while (k >= (pass == 0 ? 2 : lo) && turn(at + 2 * k - 4, at + 2 * k - 2, x, y) <= 0f) k--;
                polyXY[at + 2 * k] = x;
                polyXY[at + 2 * k + 1] = y;
                k++;
            }
        }
        k--; // the last corner is the first again
        if (k < 3 || !Float.isFinite(polyXY[at]) || !Float.isFinite(polyXY[at + 1])) return false;
        if (polyAt.length == polyN) {
            polyAt = Arrays.copyOf(polyAt, 2 * polyN);
            polyLen = Arrays.copyOf(polyLen, 2 * polyN);
            polyWide = Arrays.copyOf(polyWide, 2 * polyN);
        }
        polyAt[polyN] = at;
        polyLen[polyN] = k;
        polyWide[polyN++] = wide;
        polyFloats = at + 2 * k;
        return true;
    }

    /** @return how far (x, y) turns left of the line through the corners at o and a of {@link #polyXY} */
    private float turn(int o, int a, float x, float y) {
        float ox = polyXY[o], oy = polyXY[o + 1];
        return (polyXY[a] - ox) * (y - oy) - (polyXY[a + 1] - oy) * (x - ox);
    }

    /**
     * Fills the areas over the picture [x0, x1] × [y0, y1] with the colours under them inverted, a screen pixel's row
     * at a time: wholly within an area, by {@link #REACH_INVERT} where only a widening reaches, each spot once.
     */
    private void fill(SpriteBatch batch, float x0, float x1, float y0, float y1) {
        if (polyN == 0) return;
        float lo = y1, hi = y0; // the rows the areas reach
        for (int c = 0; c < polyFloats; c += 2) {
            lo = Math.min(lo, polyXY[c + 1]);
            hi = Math.max(hi, polyXY[c + 1]);
        }
        lo = Math.max(lo, y0);
        hi = Math.min(hi, y1);
        if (spanA.length < 2 * polyN) {
            spanA = new float[2 * polyN];
            spanW = new float[2 * polyN];
        }
        float px = Math.abs(batch.getProjectionMatrix().val[Matrix4.M11]) * 0.5f * Gdx.graphics.getBackBufferHeight();
        float row = MathUtils.clamp(px > 0f ? 1f / px : 1f, 0.25f, 8f);
        TextureRegion white = draw.white();
        float color = batch.getPackedColor();
        int src = batch.getBlendSrcFunc(), dst = batch.getBlendDstFunc();
        int srcA = batch.getBlendSrcFuncAlpha(), dstA = batch.getBlendDstFuncAlpha();
        // white turns each colour c into 1 − c, grey g into c + g · (1 − 2c); the picture's alpha stays
        batch.setBlendFunctionSeparate(GL20.GL_ONE_MINUS_DST_COLOR, GL20.GL_ONE_MINUS_SRC_COLOR, GL20.GL_ZERO,
            GL20.GL_ONE);
        for (float y = lo - (lo - y0) % row; y < hi; y += row) {
            float yc = y + 0.5f * row;
            int na = spans(yc, false, x0, x1, spanA), nw = spans(yc, true, x0, x1, spanW);
            batch.setColor(1f, 1f, 1f, 1f);
            for (int s = 0; s < na; s += 2) batch.draw(white, spanA[s], y, spanA[s + 1] - spanA[s], row);
            batch.setColor(REACH_INVERT, REACH_INVERT, REACH_INVERT, 1f);
            for (int s = 0; s < nw; s += 2) { // a widening's span less the areas' spans
                float a = spanW[s], b = spanW[s + 1];
                for (int e = 0; e < na && a < b; e += 2) {
                    if (spanA[e + 1] <= a) continue;
                    if (spanA[e] >= b) break;
                    if (spanA[e] > a) batch.draw(white, a, y, spanA[e] - a, row);
                    a = Math.max(a, spanA[e + 1]);
                }
                if (a < b) batch.draw(white, a, y, b - a, row);
            }
        }
        batch.setBlendFunctionSeparate(src, dst, srcA, dstA);
        batch.setPackedColor(color);
    }

    /**
     * @return twice the number of spans [a, b] of the row at height yc the areas (a widening's: {@code wide}) cover
     *         within [x0, x1], joined where they meet, ascending, into sp
     */
    private int spans(float yc, boolean wide, float x0, float x1, float[] sp) {
        int m = 0;
        for (int p = 0; p < polyN; p++) {
            if (polyWide[p] != wide) continue;
            int at = polyAt[p], k = polyLen[p];
            float a = Float.POSITIVE_INFINITY, b = Float.NEGATIVE_INFINITY;
            for (int e = 0; e < k; e++) {
                int f = e + 1 == k ? 0 : e + 1;
                float ax = polyXY[at + 2 * e], ay = polyXY[at + 2 * e + 1];
                float bx = polyXY[at + 2 * f], by = polyXY[at + 2 * f + 1];
                if (ay <= yc == by <= yc) continue; // this edge does not cross the row's middle
                float x = ax + (yc - ay) * (bx - ax) / (by - ay);
                a = Math.min(a, x);
                b = Math.max(b, x);
            }
            a = Math.max(a, x0);
            b = Math.min(b, x1);
            if (!(a < b)) continue;
            int s = m; // into place by a
            for (; s > 0 && sp[s - 2] > a; s -= 2) {
                sp[s] = sp[s - 2];
                sp[s + 1] = sp[s - 1];
            }
            sp[s] = a;
            sp[s + 1] = b;
            m += 2;
        }
        int j = 0; // join the spans that meet
        for (int s = 0; s < m; s += 2) {
            if (j > 0 && sp[s] <= sp[j - 1]) {
                sp[j - 1] = Math.max(sp[j - 1], sp[s + 1]);
            } else {
                sp[j] = sp[s];
                sp[j + 1] = sp[s + 1];
                j += 2;
            }
        }
        return j;
    }

    /** @return whether the last {@link #draw} drew the field through the game's 3D view */
    public boolean drawn3D() {
        return drawn3D;
    }

    /**
     * @return whether key n at raw distance {@code p} from its line is parked out of sight as the game draws it now
     *         ({@link NoteRenderer#parked}): on its turned lane or sea in the 3D view only at the parked value itself,
     *         so a key far down a lane turned towards the player shows (Kelvin 2026-11-09 16:06)
     */
    public boolean parked(Note n, float p) {
        return NoteRenderer.parked(p, drawn3D && view.active() && view.keyFrame(engine.layout(), n) >= 0);
    }

    /**
     * Turns the 3D view by (yaw, pitch) degrees on top of the chart's own view while editing (Kelvin 2026-11-08 01:00
     * 「编辑的时候要能够在谱面上进行三维perspective旋转」; 0, 0 = 归位, the game's view). The game never turns it.
     */
    public void orbit(float yaw, float pitch) {
        view.orbit(yaw, pitch);
    }

    /**
     * Zooms the 3D view by {@code k} round the frame's centre while editing (Kelvin 2026-11-08 04:02「ctr+alt+滚轮缩放」;
     * 1 = the chart's own), as a lens {@code k} times narrower would.
     */
    public void zoom(float k) {
        zoom = k > 0f && k < Float.POSITIVE_INFINITY ? k : 1f;
    }

    /**
     * Moves the 3D view and the point it looks at by (x, y, z) (reference units along the chart's axes) while editing
     * (Kelvin 2026-11-10 20:26 「ctrl+alt+箭头可以前后左右移动camera位置」; 0, 0, 0 = 归位). The game never moves it.
     */
    public void pan(float x, float y, float z) {
        view.pan(x, y, z);
    }

    /**
     * Moves point {@code xy} of the flat picture (world units) to where a thing {@code z} deep shows on it while the
     * last {@link #draw} went through the 3D view (game 7.209, {@link View3D#sink}), or back from there with
     * {@code back}; unchanged while flat or for z 0.
     */
    public void sink(float z, boolean back, float[] xy) {
        float k = drawn3D ? view.sink(z) : 1f;
        if (k == 1f || !(k > 0f)) return;
        if (back) k = 1f / k;
        float ex = view.eyeX(), ey = view.eyeY();
        xy[0] = ex + (xy[0] - ex) * k;
        xy[1] = ey + (xy[1] - ey) * k;
    }

    /** @return the last {@link #draw}'s 3D view carried onto the preview: world → the preview's clip space */
    public Matrix4 mapped() {
        return mapped;
    }

    /**
     * Turns the game's 3D view ({@link View3D}) over the preview's frame. When it is on, draws what lies behind the
     * flat picture (columns, mother planes, seas, key boxes) and leaves {@code batch} drawing through the view, carried
     * onto where the preview shows the frame; {@link #shown} keeps the preview's own projection.
     *
     * @return true while the view is on
     */
    private boolean begin3D(SpriteBatch batch) {
        frame.position.set(Ui.CX, Ui.CY, 0f);
        frame.update();
        viewBeat = engine.visualBeat();
        if (!view.update(chart, viewBeat, frame)) return false;
        if (zoom != 1f) view.combined().mulLeft(zoomM.setToScaling(zoom, zoom, 1f)); // as a narrower lens
        shown.set(batch.getProjectionMatrix());
        own.set(view.combined());
        // the view projects the frame onto a whole screen (its own renderers read the same matrix): carry that onto
        // the preview's rectangle
        view.combined().mulLeft(toShown.set(frame.combined).inv().mulLeft(shown));
        mapped.set(view.combined());
        batch.end();
        view.drawBack(engine, laneA * intro());
        view.drawSeas(engine, laneA, NoteShapes.songSeconds(engine));
        notes.collectBoxes(engine, runTime, view);
        view.drawBoxes(engine.layout(), 1f, NoteShapes.songSeconds(engine));
        batch.setProjectionMatrix(view.combined());
        batch.begin();
        space(batch, true); // block A in space mode (GameplayScreen after drawBoxes, game 7.226)
        return true;
    }

    /** Clips drawing to a rectangle of the preview's world until {@link #pop} (the caller maps it to the screen). */
    public interface Clip {
        void push(float x0, float y0, float x1, float y1);

        void pop();
    }

    /**
     * Live only: the game's corner HUD (progress bar, difficulty chip and title, score, time), after {@link #draw}. The
     * pause control is left out: the HUD's shapes are drawn twice, clipped to under the control and to over it.
     */
    public void drawCorners(SpriteBatch batch, Clip clip) {
        if (chart == null || !live) return;
        float under = hud.bottom(GameplayHud.EL_PAUSE) - PAUSE_ROOM, over = hud.top(GameplayHud.EL_PAUSE) + PAUSE_ROOM;
        clip.push(Ui.left(), Ui.bottom(), Ui.right(), under);
        hud.drawCorners(batch, engine, hudT(), runTime, false, 0f);
        clip.pop();
        clip.push(Ui.left(), over, Ui.right(), Ui.top());
        hud.drawCorners(batch, engine, hudT(), runTime, false, 0f);
        clip.pop();
        text.start(batch);
        hud.drawCornerText(text, hudT());
        text.replay();
    }

    /**
     * Starts a run as the game plays one from its start, for a preview video: the lanes and the HUD come in as the
     * game's do, {@link #drawRun} draws the start countdown and the end banner, and the run ends at song time
     * {@code endMs} (the later of the last note and the music). The next {@link #seek} restarts it.
     */
    public void beginRun(double endMs) {
        if (run == null) run = new RunOverlay(fonts, draw, glitch);
        run.begin(true, true);
        runEndMs = endMs;
        introT = 0f;
        engineMs = Double.NaN;
    }

    /** Ends {@link #beginRun}: the preview as before; the run restarts at the next {@link #seek}. */
    public void endRun() {
        introT = Float.NaN;
        engineMs = Double.NaN;
    }

    /** @return the song time the run started at (≤ 0: the game's lead-in), after a {@link #seek} restarted it */
    public double leadInMs() {
        return engine.leadInMs();
    }

    /** @return the song time the chart's last note ends at */
    public double endMs() {
        return engine.endMs();
    }

    /**
     * While {@link #beginRun}, after {@link #draw}: the game's start countdown, {@code preroll} seconds into its
     * pre-roll, and the end banner, flat over the picture (GameplayScreen's HUD-over).
     */
    public void drawRun(SpriteBatch batch, float preroll) {
        if (!running()) return;
        run.drawStartCountdown(batch, preroll, runTime);
        run.drawEndBanner(batch, engine.judgeMs(), runEndMs, engine.scores(), runTime, null);
    }

    private boolean running() {
        return !Float.isNaN(introT);
    }

    /** @return how far the lanes have come in: over the run's first 0.35 s (GameplayScreen), else 1 */
    private float intro() {
        return running() ? MathUtils.clamp(introT / 0.35f, 0f, 1f) : 1f;
    }

    /** @return the HUD's time since its entrance: the run's during {@link #beginRun}, else long settled */
    private float hudT() {
        return running() ? introT : SETTLED;
    }

    /**
     * The curtains over everything {@link #draw} and {@link #drawCorners} drew (GameplayScreen draws them last too,
     * beneath only the pause menu); call after both with the same projection.
     */
    public void drawCurtains(SpriteBatch batch) {
        if (chart != null && curtained) curtains.draw(batch);
    }

    /** Line-glow beat pulse 1 → 0 over 180 ms after each beat (as the game screen's). */
    private float beatPulse() {
        Chart c = engine.chart();
        float beat = engine.visualBeat();
        if (beat < 0f || c == null) return 0f;
        float ms = (float) c.msBetween(Math.floor(beat), beat);
        return ms < 180f ? 1f - ms / 180f : 0f;
    }

    /** Frees the HUD's fonts, the hit effects and the curtains' buffers (the rest uses the shared {@link Draw}). */
    public void dispose() {
        fx.dispose();
        curtains.dispose();
        fonts.dispose();
    }

    /** @return head width of a DROP in a lane this wide (the game's note size 1). */
    public float headWidth(float laneWidth) {
        return notes.headWidth(laneWidth);
    }

    /**
     * @return how much nearer its line than its chart distance the game draws every note: the VISUAL HIT POINT at
     *         its default ({@link NoteRenderer#hitShift}: half a size-1 key, so a key's midline is at the distance)
     */
    public float hitShift() {
        return notes.hitShift();
    }

    /** @return DROP head height (the game's note size 1). */
    public float noteHeight() {
        return notes.noteHeight();
    }

    /** @return MINE body (and LANE MINE base) height (the game's note size 1). */
    public float mineHeight() {
        return notes.mineHeight();
    }

    /** @return TIDE bar thickness (the game's note size 1). */
    public float tideHeight() {
        return notes.tideHeight();
    }

}
