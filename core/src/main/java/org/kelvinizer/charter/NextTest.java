package org.kelvinizer.charter;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.utils.BufferUtils;
import com.badlogic.gdx.utils.ScreenUtils;
import org.kelvinizer.elements.Line;
import org.kelvinizer.elements.NoteType;
import org.kelvinizer.gameplay.Field;
import org.kelvinizer.gameplay.GameEngine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.TreeSet;

/**
 * 新制谱器「写谱」布局的自测（{@code -Dkk.nexttest=<文件夹>}）：打开曲库里第一首有谱面的歌，在音符区放键，给地线记
 * 关键帧、调线、一轨平移，加垂判切换、倾斜和 drag 连线，几条线并排看，切大预览，截图，存盘后重新读回来核对新字段；
 * 再试音符区拖键整体平移、浪花列表的滚动条、底部垂判一行（点、拖、右键删、双击加）、事件区跟着天线 / 地线和勾选
 * 轨道（记关键帧、调线只动这条轨道），然后退出。
 *
 * <p>Self-test of the new editor's 写谱 layout: opens the first song with a chart, places a key in the note area,
 * keys the lower line, drags it in 调线 mode, pans one lane, adds a 垂判 switch, a tilt and a tether, shows two lines
 * side by side and the big preview, takes screenshots, saves, reads the file back to check the new fields, then
 * drags a key in the note area as a whole, drags the 浪花 list's scrollbar, works the 垂判 row and the event area's
 * line and lane row (a ticked lane keyed and lifted alone), and quits.
 */
final class NextTest {
    /** The middle of the timeline's 垂判 row (the 场地 row in the 写谱 layout). */
    private static final float VJ_Y = EditorScreen.R_FIELD + EditorScreen.R_FIELD_H * 0.5f;
    private final CharterApp app;
    private final String dir;
    private final StringBuilder log = new StringBuilder();
    private int frame, notes0, fails;
    private int[] pending;
    private Doc.DNote linkA, linkB;
    private float cam0, lineY, j0, mv0, px, py, lx, ly;
    private Library.Song song;
    private Library.Diff diff;
    private final ArrayList<Doc.DNote> drags = new ArrayList<>();
    private Doc.DNote placed, zeroTide;

    NextTest(CharterApp app, String dir) {
        this.app = app;
        this.dir = dir;
    }

    private EditorScreen ed() {
        return app.view() instanceof EditorScreen ? (EditorScreen) app.view() : null;
    }

    private void click(float x, float y) {
        app.im.touchDown(Math.round(x), Math.round(y), 0, Input.Buttons.LEFT);
        pending = new int[]{Math.round(x), Math.round(y)};
    }

    private void key(int k) {
        app.im.keyDown(k);
        app.im.keyUp(k);
    }

    // ---------------------------------------------------------------- geometry (as EditorScreen.parts lays it out)

    private static float noteX() {
        return EditorScreen.PX + EditorScreen.PW + 10f;
    }

    /** @return the screen x of lane column {@code ci} (+ {@code off} of a column) when one main line is shown. */
    private float laneX(EditorScreen e, int ci, float off) {
        TreeSet<Integer> ids = new TreeSet<>();
        for (Doc.DLane l : e.s.doc.lanes) ids.add(l.id);
        if (e.s.doc.laneCount == 0) for (Doc.DNote n : e.s.doc.notes) if (n.inLane()) ids.add(n.lane);
        float w = EditorScreen.NOTE_W, px = noteX() + NoteArea.RULER, pw = w - NoteArea.RULER - 4f - 4f;
        float colW = pw / Math.max(1, ids.size());
        return px + (Math.min(ci, ids.size() - 1) + 0.5f + off) * colW;
    }

    /** @return the screen x of the 地线 event group's column {@code i}. */
    private static float colX(EditorScreen e, int i) {
        return e.area(Chan.LINE_LOW).colMid(i);
    }

    // ---------------------------------------------------------------- the run

    void before() {
        frame++;
        if (pending != null) {
            app.im.touchUp(pending[0], pending[1], 0, Input.Buttons.LEFT);
            pending = null;
            return;
        }
        EditorScreen e = ed();
        if (frame == 5) {
            open();
            return;
        }
        if (e == null) {
            if (frame > 40) finish("the editor did not open");
            return;
        }
        Doc d = e.s.doc;
        switch (frame) {
            case 22: e.seekBeat(32f); break;
            case 24: key(Input.Keys.NUM_1); break;                       // 水滴
            case 26:
                notes0 = d.notes.size();
                click(laneX(e, 1, 0.3f), e.vy(33f));                     // off-centre: 吸附轨道 puts it mid-lane
                break;
            case 28: {
                Doc.DNote n = placed = e.s.single();                        // a new key is picked
                check("place in the note area", d.notes.size() == notes0 + 1 && n != null
                    && Math.abs(n.judgement - 33f) < 1e-3f && n.frac == 0f, "notes " + notes0 + " → " + d.notes.size()
                    + (n != null ? ", beat " + n.judgement + " lane " + n.lane + " frac " + n.frac : ""));
                break;
            }
            case 30: {
                int[] codes = e.areaCodes();
                check("picking a key shows its settings and own columns in the event area", !e.insp.shown
                    && e.keyNote() == placed && codes.length == 1 && codes[0] == placed.uid
                    && Arrays.equals(Chan.kinds(d, placed.uid), new int[]{Chan.POS, Chan.ROT, Chan.NALPHA}),
                    "shown " + e.insp.shown + ", codes " + Arrays.toString(codes));
                check("the 写谱 panel has no tab row", Inspector.top() == 58f, "top " + Inspector.top());
                float ex = EditorScreen.PX + EditorScreen.PW + 18f + EditorScreen.NOTE_W;
                click(ex + 30f, EditorScreen.PY + 28f + 6f + 68f + 13f);  // 残影
                break;
            }
            case 32:
                check("残影 opens in the note area's place", e.keyPage == Inspector.KP_TRAIL && !e.insp.shown,
                    "page " + e.keyPage);
                placed.type = NoteType.HOLD;
                placed.duration = 0f;
                check("a 水流 of length 0 gets a 尾长 column", Arrays.equals(Chan.kinds(d, placed.uid),
                    new int[]{Chan.POS, Chan.ROT, Chan.NALPHA, Chan.HEIGHT}) && placed.sustained(), "");
                placed.type = NoteType.TAP;
                break;
            case 33: key(Input.Keys.ESCAPE); break;                       // closes 残影
            case 34:
                check("Esc closes the page and keeps the key picked", e.keyPage == 0 && !e.s.sel.isEmpty(), "");
                e.s.sel.clear();
                key(Input.Keys.ESCAPE);                                 // and the tool
                break;
            case 35: key(Input.Keys.K); break;                            // keyframe the 地线 at 32
            case 36:
                check("K keys the 地线 and opens the event editor over the note area", LineKeys.keyed(d.lowerEv, 32f)
                    && e.evShown(), "lowerEv " + d.lowerEv.size() + ", editor " + e.evShown());
                break;
            case 38: e.seekBeat(40f); break;
            case 40: key(Input.Keys.L); break;                            // 调线模式
            case 42:
                lineY = EditorScreen.uy(e.pv.engine().lineY(Line.LOWER));
                app.im.touchDown(Math.round(EditorScreen.PX + EditorScreen.PW * 0.5f), Math.round(lineY), 0,
                    Input.Buttons.LEFT);
                break;
            case 43: case 44: case 45:
                app.im.touchDragged(Math.round(EditorScreen.PX + EditorScreen.PW * 0.5f),
                    Math.round(lineY - 16f * (frame - 42)), 0);
                break;
            case 46:
                app.im.touchUp(Math.round(EditorScreen.PX + EditorScreen.PW * 0.5f), Math.round(lineY - 48f), 0,
                    Input.Buttons.LEFT);
                break;
            case 48: {
                float v32 = LineKeys.valueAt(d.lowerEv, d.lower, 32f), v40 = LineKeys.valueAt(d.lowerEv, d.lower, 40f);
                check("调线 drags a keyframe at 40", LineKeys.keyed(d.lowerEv, 40f) && Math.abs(v40 - v32 - 120f) < 0.5f,
                    "at 32 " + v32 + ", at 40 " + v40 + " (expect +120 = 10%), events " + d.lowerEv.size());
                break;
            }
            case 50: key(Input.Keys.L); break;
            case 52:
                cam0 = Doc.lineAt(d.cameraFrameEv, d.cameraFrame, e.beat);
                e.panLane(1);
                break;
            case 54: {
                float c1 = Doc.lineAt(d.cameraFrameEv, d.cameraFrame, e.beat);
                check("Alt+→ pans one lane", Math.abs(c1 - cam0) > 1f, "camera " + cam0 + " → " + c1);
                break;
            }
            case 56:                                                    // pick the 高度 event under 42
                check("the event editor stays open", e.evShown(), "");
                click(colX(e, 0), e.vy(42f));
                break;
            case 58:
                check("a click picks an event", e.evKind == Chan.LOW && e.evIdx >= 0
                    && d.lowerEv.get(e.evIdx).start <= 42f && d.lowerEv.get(e.evIdx).end >= 42f, "kind " + e.evKind
                    + " idx " + e.evIdx + (e.evIdx >= 0 ? " " + d.lowerEv.get(e.evIdx).start + ".." + d.lowerEv.get(
                    e.evIdx).end : ""));
                check("a click opens the event editor", e.evShown() && !e.insp.shown, "");
                e.closeEv();
                check("× lets go of the event", !e.evShown() && e.evIdx < 0, "idx " + e.evIdx);
                // a software-rendered frame is slower than a double click: add as the double click does
                e.vjAdd(44f, true);
                break;
            case 60:
                e.evOpen = false;                                       // the note area is used below
                check("垂判 switch", d.vjudge.size() == 1 && Math.abs(d.vjudge.get(0)[0] - 44f) < 1e-3f
                    && d.vjudge.get(0)[1] > 0f, "vjudge " + d.vjudge.size());
                break;
            case 62: e.seekBeat(42f); break;
            case 64: e.area(Chan.LINE_LOW).add(Chan.ROT_LOW, 42f); break;                // the 倾斜 column's double click
            case 68:
                e.s.mark();
                e.setAtPlayhead(Chan.ROT_LOW, 12f);
                e.s.changed(false);
                check("倾斜 keyframe holds to the end", LineKeys.keyed(d.lowerRotEv, 42f)
                    && Math.abs(LineKeys.valueAt(d.lowerRotEv, d.lowerRot, 42f) - 12f) < 1e-3f
                    && Math.abs(LineKeys.valueAt(d.lowerRotEv, d.lowerRot, 300f) - 12f) < 1e-3f,
                    "lowerRotEv " + d.lowerRotEv.size());
                break;
            case 72:
                check("a double click in an event column opens the event editor", e.evShown(), "");
                e.evOpen = false;
                key(Input.Keys.G);                                          // drag tool
                break;
            case 74: click(laneX(e, 0, 0f), e.vy(43f)); break;                // on a 浪花 bar: still places
            case 76: drags.add(e.s.single()); click(laneX(e, 1, 0f), e.vy(43.5f)); break;
            case 78:
                drags.add(e.s.single());
                e.s.select(drags.get(0), false);
                e.s.select(drags.get(1), true);
                e.s.select(placed, true);                                   // a 水滴 can start the chain
                break;
            case 79: key(Input.Keys.T); break;
            case 81:
                check("T tethers a 水滴 and two drags", drags.get(0).type == NoteType.DRAG
                    && drags.get(1).type == NoteType.DRAG && drags.get(0).tether > 0
                    && drags.get(0).tether == drags.get(1).tether && placed.tether == drags.get(0).tether,
                    "tether " + placed.tether + ", " + drags.get(0).tether + ", " + drags.get(1).tether);
                break;
            case 84: e.showLine(Chan.LINE_UP, true); break;
            case 88: e.showLine(Chan.LINE_LOW, false); break;
            case 90: key(Input.Keys.P); break;
            case 92:
                check("P: 大预览, in 实机", EditorScreen.full && !EditorScreen.big && !e.overlays,
                    "full " + EditorScreen.full + ", overlays " + e.overlays);
                break;
            case 94: key(Input.Keys.P); break;
            case 96: key(Input.Keys.A); break;
            case 97:
                check("A turns 轨道吸附 to 任意", !e.snapOn() && e.laneStep() == EditorScreen.FREE, "");
                key(Input.Keys.A);
                break;
            case 98: {
                placed.link = 3;                                             // 绑定多押 is kept on save
                int whole = 0;
                for (Doc.DNote n : d.notes) {
                    if (!n.canSpan()) continue;
                    if (!n.spanned()) whole++;
                    if (zeroTide == null && !n.spanned()) zeroTide = n;
                }
                check("a 浪花 with no width is not spanned (shown as 3840)", whole > 0, whole + " whole");
                if (zeroTide != null) zeroTide.spanW = 0f;                   // a 浪花 of no length (game §8.69)
                break;
            }
            case 99: e.save(null); break;
            case 102: roundTrip(e); break;
            // 音符区里拖键 = 整体平移: an absolute event goes along (Kelvin 2026-12-10)
            case 106:
                e.seekBeat(32f);
                placed.move.get(0).rel = false;
                e.s.changed(false);
                j0 = placed.judgement;
                mv0 = placed.move.get(0).start;
                break;
            case 108:
                px = laneX(e, 1, 0f);
                py = e.vy(placed.judgement);
                app.im.touchDown(Math.round(px), Math.round(py), 0, Input.Buttons.LEFT);
                break;
            case 109: case 110: case 111:
                app.im.touchDragged(Math.round(px), Math.round(py - 30f * (frame - 108)), 0);
                break;
            case 112: app.im.touchUp(Math.round(px), Math.round(py - 90f), 0, Input.Buttons.LEFT); break;
            case 114: {
                float db = placed.judgement - j0, dm = placed.move.get(0).start - mv0;
                check("a drag in the note area moves absolute events too", Math.abs(db - 1f) < 1e-3f
                    && Math.abs(dm - db) < 1e-3f, "judgement +" + db + ", absolute move +" + dm);
                break;
            }
            // the 浪花 list's scrollbar
            case 116:
                lx = EditorScreen.PX + EditorScreen.PW - 11f;
                ly = EditorScreen.PY + EditorScreen.PH + 40f + 32f + 10f;
                app.im.touchDown(Math.round(lx), Math.round(ly), 0, Input.Buttons.LEFT);
                break;
            case 117: case 118: case 119:
                app.im.touchDragged(Math.round(lx), Math.round(ly + 60f * (frame - 116)), 0);
                break;
            case 120: app.im.touchUp(Math.round(lx), Math.round(ly + 180f), 0, Input.Buttons.LEFT); break;
            case 122:
                check("the 浪花 list's scrollbar drags", e.lines.scroll() > 0f, "scroll " + e.lines.scroll());
                break;
            // the 垂判 row at the bottom (where 场地 was): pick, drag, right-click delete, double-click add
            case 124:                                                         // beats 44..50 in view
                e.seekBeat(44f);
                e.tlStart = 40.0;
                e.tlSpan = 16.0;
                break;
            case 126: click(e.bx(44f), VJ_Y); break;
            case 128:
                check("a click picks the 垂判 switch", e.evKind == Chan.VJ && e.evIdx == 0
                    && e.insp.tab == Inspector.FIELD, "kind " + e.evKind + " idx " + e.evIdx);
                px = e.bx(44f);
                py = VJ_Y;
                app.im.touchDown(Math.round(px), Math.round(py), 0, Input.Buttons.LEFT);
                break;
            case 129: case 130:
                app.im.touchDragged(Math.round(px + (e.bx(45f) - px) * (frame - 128) / 2f), Math.round(py), 0);
                break;
            case 131: app.im.touchUp(Math.round(e.bx(45f)), Math.round(py), 0, Input.Buttons.LEFT); break;
            case 133:
                check("a drag moves the 垂判 switch", d.vjudge.size() == 1 && Math.abs(d.vjudge.get(0)[0] - 45f) < 1e-3f,
                    "at " + (d.vjudge.isEmpty() ? "-" : d.vjudge.get(0)[0]));
                e.vjAdd(48f, false);                                         // a double click in the 无垂判 row
                e.vjAdd(50f, true);
                break;
            case 136: {
                float x = e.bx(48f), y = VJ_Y;
                app.im.touchDown(Math.round(x), Math.round(y), 0, Input.Buttons.RIGHT);
                app.im.touchUp(Math.round(x), Math.round(y), 0, Input.Buttons.RIGHT);
                break;
            }
            case 138:
                check("right-click deletes the 无垂判 switch", d.vjudge.size() == 2 && d.vjudge.get(0)[1] > 0f
                    && d.vjudge.get(1)[1] > 0f, "switches " + d.vjudge.size());
                break;
            case 139: e.vjToggle(48f); break;                              // what a double click in the row does
            case 143:
                check("a double click adds the other state", d.vjudge.size() == 3 && d.vjudge.get(1)[0] == 48f
                    && d.vjudge.get(1)[1] == 0f, "switches " + d.vjudge.size());
                break;
            // link: two 水滴 / 水流 on one beat, bound and unbound
            case 148: {
                linkA = linkB = null;
                for (Doc.DNote a : d.notes) {
                    if (a.type != NoteType.TAP && a.type != NoteType.HOLD || a.link != 0) continue;
                    for (Doc.DNote b : d.notes) {
                        if (b != a && b.judgement == a.judgement && b.link == 0
                            && (b.type == NoteType.TAP || b.type == NoteType.HOLD)) linkB = b;
                    }
                    if (linkB != null) {
                        linkA = a;
                        break;
                    }
                }
                if (linkA == null) break;
                e.s.sel.clear();
                e.s.select(linkA, false);
                e.s.select(linkB, true);
                e.link();
                break;
            }
            case 149:
                check("link binds two keys on one beat", linkA != null && linkA.link > 0 && linkA.link == linkB.link,
                    linkA == null ? "no pair" : "links " + linkA.link + ", " + linkB.link);
                if (linkA != null) e.link();
                break;
            case 150:
                check("link again unbinds them", linkA != null && linkA.link == 0 && linkB.link == 0, "");
                e.s.sel.clear();
                e.seekBeat(32f);
                break;
            case 151:
                check("lanes show as -3.5 … 3.5", EditorScreen.laneName(-4).equals("-3.5")
                    && EditorScreen.laneName(1).equals("0.5") && EditorScreen.laneRaw(1.5f) == 2f
                    && EditorScreen.laneRaw(-0.5f) == -1f && EditorScreen.laneRaw(0f) == 0f,
                    EditorScreen.laneName(-4) + " " + EditorScreen.laneName(1) + " " + EditorScreen.laneRaw(1.5f));
                break;
            case 152: key(Input.Keys.NUM_1); break;                       // 水滴, hovering the note area
            case 153: app.im.mouseMoved(Math.round(laneX(e, 1, 0.5f)), Math.round(e.vy(34f))); break;
            case 160:                                                            // a box in the bottom timeline
                e.s.sel.clear();
                e.seekBeat(0f);
                e.tlStart = -4.0;                                            // from before the first beat
                e.tlSpan = 16.0;
                break;
            case 162:
                px = e.bx(-3f);
                py = EditorScreen.R_UP + 2f;
                app.im.touchDown(Math.round(px), Math.round(py), 0, Input.Buttons.LEFT);
                break;
            case 163: case 164:
                app.im.touchDragged(Math.round(px + (e.bx(11f) - px) * (frame - 162) / 2f),
                    Math.round(py + (EditorScreen.R_LOW + EditorScreen.R_LOW_H - 2f - py) * (frame - 162) / 2f), 0);
                break;
            case 165:
                app.im.touchUp(Math.round(e.bx(11f)), Math.round(EditorScreen.R_LOW + EditorScreen.R_LOW_H - 2f), 0,
                    Input.Buttons.LEFT);
                break;
            case 167:
                check("a box in the timeline selects keys and opens 音符", !e.s.sel.isEmpty() && (e.s.sel.size() > 1
                    ? e.insp.shown && e.insp.tab == Inspector.NOTE : e.keyNote() != null && !e.insp.shown),
                    "selected " + e.s.sel.size() + ", shown " + e.insp.shown + ", tab " + e.insp.tab);
                e.s.sel.clear();
                break;
            case 168: e.showLine(Chan.LINE_UP, false); break;               // the note area's 天线 tab
            case 170:
                check("天线 alone: the event area shows only 天线", Arrays.equals(e.areaCodes(), new int[]{Chan.LINE_UP}),
                    Arrays.toString(e.areaCodes()));
                e.showLine(Chan.LINE_LOW, false);
                break;
            case 172: {
                check("地线 alone: only 地线", Arrays.equals(e.areaCodes(), new int[]{Chan.LINE_LOW}),
                    Arrays.toString(e.areaCodes()));
                float[] b = e.area(Chan.LINE_LOW).button(1);                // tick lane 0.5
                if (b != null) click(b[0] + b[2] * 0.5f, b[1] + b[3] * 0.5f);
                break;
            }
            case 174:
                check("ticking lane 0.5 shows it and acts on it", Chan.lane == 1 && Chan.view.equals(Arrays.asList(1))
                    && Chan.kinds(d, Chan.LINE_LOW)[0] == Chan.LIFT_LOW, "lane " + Chan.lane + " view " + Chan.view);
                e.evCode = Chan.LINE_LOW;
                e.seekBeat(32f);
                break;
            case 175: key(Input.Keys.K); break;                            // keys lane 0.5's 地线 at 32
            case 177:
                check("K keys the picked lane", LineKeys.keyed(d.lane(1).lowerEv, 32f), "lane 0.5 events "
                    + d.lane(1).lowerEv.size());
                e.seekBeat(40f);
                lineY = LineKeys.valueAt(d.lowerEv, d.lower, 40f);           // the shared 地线, untouched below
                break;
            case 179: key(Input.Keys.L); break;                            // 调线模式
            case 181: {
                float[] sp = e.laneSpan();
                lx = EditorScreen.ux((sp[0] + sp[1]) * 0.5f);
                ly = EditorScreen.uy(e.grabY(Line.LOWER));
                app.im.touchDown(Math.round(lx), Math.round(ly), 0, Input.Buttons.LEFT);
                break;
            }
            case 182: case 183: case 184:
                app.im.touchDragged(Math.round(lx), Math.round(ly - 16f * (frame - 181)), 0);
                break;
            case 185: app.im.touchUp(Math.round(lx), Math.round(ly - 48f), 0, Input.Buttons.LEFT); break;
            case 187: {
                Doc.DLane l = d.lane(1);
                float at40 = LineKeys.valueAt(l.lowerEv, l.lower, 40f);
                float at32 = LineKeys.valueAt(l.lowerEv, l.lower, 32f);
                float mother = LineKeys.valueAt(d.lowerEv, d.lower, 40f);
                check("调线 with a lane picked lifts only that lane", Math.abs(at40 - 120f) < 0.5f && at32 == 0f
                    && mother == lineY, "lane 0.5 at 40 " + at40 + " (expect 120 = 10%), at 32 " + at32 + ", 地线 "
                    + mother + " (was " + lineY + ")");
                break;
            }
            case 190: {
                GameEngine g = e.pv.engine();
                float[] sp = e.laneSpan();
                float mid = (sp[0] + sp[1]) * 0.5f, tan = (float) Math.tan(Math.toRadians(g.lineAngle(Line.LOWER)));
                float dy = g.lineYAt(Line.LOWER, mid) - g.lineY(Line.LOWER) - (mid - Field.CX) * tan;
                check("the preview lifts that lane's stretch", Math.abs(dy - 120f) < 2f, "dy " + dy);
                key(Input.Keys.L);
                e.insp.close();                                         // the drag's keyframe covers the event area
                break;
            }
            case 192: {
                d.lane(2).lower = -60f;                                     // lane 1.5 sits 5% under the 地线
                float[] b = e.area(Chan.LINE_LOW).button(2);
                if (b != null) click(b[0] + b[2] * 0.5f, b[1] + b[3] * 0.5f);
                break;
            }
            case 194:
                check("ticking lane 1.5 too: both show, the new one is acted on", Chan.lane == 2
                    && Chan.view.equals(Arrays.asList(1, 2)), "lane " + Chan.lane + " view " + Chan.view);
                break;
            case 196: {
                float[] b = e.area(Chan.LINE_LOW).button(Chan.NO_LANE);
                if (b != null) click(b[0] + b[2] * 0.5f, b[1] + b[3] * 0.5f);
                break;
            }
            case 198:
                check("母线 again: 高度 of the 地线, ticked lanes still shown", Chan.lane == Chan.NO_LANE
                    && Chan.view.equals(Arrays.asList(1, 2)) && Chan.kinds(d, Chan.LINE_LOW)[0] == Chan.LOW,
                    "lane " + Chan.lane + " view " + Chan.view);
                d.lane(2).lower = 0f;
                break;
            case 200: e.save(null); break;
            case 203: {
                try {
                    Doc.DLane a = d.lane(1), b = Session.open(app.lib, song, diff.d).doc.lane(1);
                    check("save keeps a lane's own line height", b != null && b.lowerEv.size() == a.lowerEv.size()
                        && b.lowerEv.size() >= 2 && LineKeys.valueAt(b.lowerEv, b.lower, 40f) == 120f,
                        a.lowerEv.size() + " → " + (b != null ? b.lowerEv.size() : -1));
                } catch (Exception ex) {
                    check("read back the lane", false, String.valueOf(ex));
                }
                break;
            }
            case 205: click(32f, 699f); break;                          // the rail's 场地
            case 207:
                check("the rail's 场地 opens its page", e.insp.shown && e.insp.tab == Inspector.FIELD,
                    "shown " + e.insp.shown + ", tab " + e.insp.tab);
                click(32f, 699f);
                break;
            case 209:
                check("场地 again closes it", !e.insp.shown, "");
                e.setTool(EditorScreen.T_CURTAIN);
                break;
            case 210: {
                check("the 水帘 tool opens the 水帘 page", e.insp.shown && e.insp.tab == Inspector.CURTAIN,
                    "tab " + e.insp.tab);
                Doc.DVeil v = new Doc.DVeil(), w = new Doc.DVeil();
                v.polygon = true;
                v.points = Inspector.ring(6, 200f);
                v.start = e.beat;
                v.end = e.beat + 8f;
                d.curtains.add(v);
                e.s.veilSel = v.uid;
                w.points = Inspector.ring(6, 200f);
                Inspector.scale(w, 1.5f);
                check("大小 scales a polygon and keeps its shape", Math.abs(Inspector.size(w) - 300f) < 1f
                    && w.points[0] == 0f && w.points[1] == 300f, "size " + Inspector.size(w));
                break;
            }
            case 213: {
                d.curtains.remove(d.curtains.size() - 1);
                e.s.veilSel = 0;
                e.setTool(EditorScreen.T_SELECT);
                e.snapIdx = 1;                                              // 拍数 4/5
                float b = e.snap(2.3f);
                e.snapIdx = 5;
                e.laneSnapIdx = 2;                                          // 轨道 1/2: centres and the lines between
                int half = e.laneStep();
                e.laneSnapIdx = 3;                                          // 轨道 2/5
                int twoFifths = e.laneStep();
                e.laneSnapIdx = 0;
                check("拍数 4/5 and 轨道 1/2, 2/5", b == 2.4f && half == 120 && twoFifths == 96
                    && EditorScreen.onGrid(170, half, 240, 2000) == 120
                    && EditorScreen.onGrid(290, half, 240, 2000) == 240,
                    "beat " + b + ", steps " + half + " / " + twoFifths);
                break;
            }
            case 215: {
                e.seekBeat(placed.judgement - 1.5f);
                e.s.select(placed, false);
                break;
            }
            case 217: {
                float[] o = new float[5];
                boolean ok = e.kfBox(placed, e.beat, o);
                px = o[0];
                py = o[1];
                j0 = placed.judgement;
                mv0 = placed.move.get(0).start;
                log("preview key at " + px + "," + py + " ok " + ok + " beat " + j0);
                app.im.touchDown(Math.round(px), Math.round(py), 0, Input.Buttons.LEFT);
                break;
            }
            case 218: case 219: case 220:
                app.im.touchDragged(Math.round(px), Math.round(py - 40f * (frame - 217)), 0);
                break;
            case 222: app.im.touchUp(Math.round(px), Math.round(py - 120f), 0, Input.Buttons.LEFT); break;
            case 224: {
                float db = placed.judgement - j0, dm = placed.move.get(0).start - mv0;
                check("a drag in the preview moves the key as a whole too", db > 0.1f && Math.abs(dm - db) < 1e-3f,
                    "judgement +" + db + ", absolute move +" + dm);
                key(Input.Keys.TAB);
                break;
            }
            case 226:
                check("Tab shows the 天线 and places on it", e.shown.size() == 1 && e.shown.get(0) == Chan.LINE_UP
                    && e.s.placeLine == Line.UPPER && e.evCode == Chan.LINE_UP, "shown " + e.shown);
                key(Input.Keys.TAB);
                break;
            case 228:
                check("Tab again: the 地线", e.shown.size() == 1 && e.shown.get(0) == Chan.LINE_LOW
                    && e.s.placeLine == Line.LOWER, "shown " + e.shown);
                key(Input.Keys.P);
                break;
            case 230:
                check("大预览 fills the window right of the rail", EditorScreen.full && EditorScreen.PH > 1000f
                    && EditorScreen.PX > 64f && EditorScreen.PX + EditorScreen.PW < Gfx.W, "PX " + EditorScreen.PX
                    + " PW " + EditorScreen.PW + " PH " + EditorScreen.PH);
                break;
            case 232:
                e.backTo(placed);
                break;
            case 234:
                check("a double click on a key in 大预览 goes back with it picked", !EditorScreen.full && e.overlays
                    && EditorScreen.PH == 480f && e.s.sel.contains(placed.uid) && e.keyNote() == placed
                    && !e.insp.shown, "full " + EditorScreen.full + ", PH " + EditorScreen.PH);
                break;
            case 236:
                e.seekBeat(32f);
                key(Input.Keys.NUM_1);
                break;
            case 238:                                                   // hover the preview with the 水滴 tool
                app.im.mouseMoved(Math.round(EditorScreen.PX + EditorScreen.PW * 0.3f),
                    Math.round(EditorScreen.PY + EditorScreen.PH * 0.45f));
                break;
            case 240:
                check("a key about to be placed in the preview shows in the note area too", !Float.isNaN(e.pgBeat)
                    && e.pgLine == Line.LOWER, "beat " + e.pgBeat + " line " + e.pgLine);
                key(Input.Keys.ESCAPE);
                break;
            case 242: {
                e.evCode = Chan.LINE_LOW;
                e.evKind = Chan.LOW;
                e.pickEv(0);
                e.openEv();
                java.util.List<Doc.Ev> l = d.lowerEv;
                EventArea a = e.area(Chan.LINE_LOW);
                a.extend(l, 1, false);                                      // Ctrl: the next one joins
                int[] r1 = e.evRange(l.size());
                a.extend(l, 3, false);                                      // not next to them: refused
                int[] r2 = e.evRange(l.size());
                check("Ctrl adds only an adjacent event", l.size() >= 4 && r1[0] == 0 && r1[1] == 1 && r2[0] == 0
                    && r2[1] == 1, "events " + l.size() + ", " + r1[0] + ".." + r1[1] + " then " + r2[0] + ".."
                    + r2[1]);
                a.extend(l, 3, true);                                       // Shift: all the way to it
                int[] r3 = e.evRange(l.size());
                check("Shift picks a run of events", r3[0] == 0 && r3[1] == 3 && e.evShown(), r3[0] + ".." + r3[1]);
                break;
            }
            case 245: {
                java.util.List<Doc.Ev> l = d.lowerEv;
                Trajectories.T t = Trajectories.add("test", l, 0, 1);
                float len = t.length(), v0 = LineKeys.valueAt(l, d.lower, 300f);
                java.util.List<Doc.Ev> made = Trajectories.apply(t, l, 300f, v0);
                boolean ok = made.size() == 2 && made.get(0).start == 300f && made.get(0).from == v0
                    && Math.abs(made.get(1).end - 300f - len) < 1e-3f
                    && Math.abs(made.get(1).to - v0 - (l.get(1).to - l.get(0).from)) < 1e-3f;
                for (Doc.Ev x : l) {
                    if (x.start < 300f + len && x.end > 300f && !made.contains(x)) ok = false;
                }
                Trajectories.remove(t);
                check("a trajectory template applies at a beat, from the value there", ok, "len " + len + " v0 " + v0
                    + " made " + made.size());
                e.evIdx = -1;
                break;
            }
            case 247: {
                java.util.List<Doc.Ev> l = d.lowerEv;
                EventArea a = e.area(Chan.LINE_LOW);
                int n0 = l.size();
                float v = LineKeys.valueAt(l, d.lower, 1000f);
                a.range(Chan.LOW, 1000f, 1004f);                            // Ctrl + drag over empty beats
                Doc.Ev x = e.evIdx >= 0 ? l.get(e.evIdx) : null;
                check("Ctrl + drag over empty beats makes an event there and opens it", l.size() == n0 + 1 && x != null
                    && x.start == 1000f && x.end == 1004f && x.from == v && x.to == v && e.evShown(), "events " + n0
                    + " → " + l.size());
                a.range(Chan.LOW, l.get(0).start, l.get(1).end - 0.01f);    // over events: picks them
                int[] r = e.evRange(l.size());
                check("Ctrl + drag over events picks them", r[0] == 0 && r[1] == 1 && e.evShown(), r[0] + ".." + r[1]);
                e.s.mark();
                l.remove(x);
                e.closeEv();
                e.s.changed(false);
                break;
            }
            case 249: {
                Doc.DNote tide = null;
                for (Doc.DNote n : d.notes) if (Chan.tide(n)) tide = n;
                if (tide == null) {
                    log("(no 浪花 in the chart: the click-to-open check is skipped)");
                    break;
                }
                e.showLine(Chan.LINE_LOW, false);
                e.showNoteLine(tide);
                boolean alone = e.shown.size() == 1 && e.shown.get(0) == tide.uid;
                e.showNoteLine(placed);
                e.seekBeat(349.5f);
                check("a 浪花 opens alone; a key brings its line back", alone
                    && e.shown.size() == 1 && e.shown.get(0) == Chan.LINE_LOW, "shown " + e.shown);
                break;
            }
            case 251: finish(null); break;
            default:
        }
    }

    void after() {
        switch (frame) {
            case 20: shot("n0_open"); break;
            case 29: shot("n1_placed"); break;
            case 32: shot("n22_key_panel_trail"); break;
            case 37: shot("n2_key_event_tab"); break;
            case 47: shot("n3_line_mode"); break;
            case 55: shot("n4_pan"); break;
            case 57: shot("n4a_event_editor"); break;
            case 61: shot("n5_vjudge"); break;
            case 69: shot("n6_tilt"); break;
            case 82: shot("n7_tether"); break;
            case 86: shot("n8_two_lines"); break;
            case 92: shot("n9_big_preview"); break;
            case 103: shot("n10_saved"); break;
            case 145: shot("n11_list_and_vjudge_row"); break;
            case 155: shot("n12_place_ghost_in_preview"); break;
            case 166: shot("n13_timeline_box"); break;
            case 189: shot("n14_lane_lift"); break;
            case 195: shot("n15_lane_tracks"); break;
            case 206: shot("n16_field_from_rail"); break;
            case 212: shot("n17_curtain_card"); break;
            case 216: shot("n18a_before"); break;
            case 220: shot("n18b_mid_drag"); break;
            case 224: shot("n18c_after"); break;
            case 231: shot("n19_full_preview"); break;
            case 240: shot("n20_preview_ghost_in_note_area"); break;
            case 243: shot("n21_event_editor_four"); break;
            case 250: shot("n23_bound_keys_on_line"); break;
            default:
        }
    }

    private void open() {
        for (Library.Song s : app.lib.songs) {
            for (Library.Diff df : s.diffs) {
                if (df.exists() && (diff == null || df.d.name().equals("MEDIUM"))) {
                    song = s;
                    diff = df;
                }
            }
            if (song != null) break;
        }
        if (song == null) {
            finish("no chart in the library");
            return;
        }
        try {
            app.show(new EditorScreen(app, Session.open(app.lib, song, diff.d)));
            log("opened " + song.id + " " + diff.d);
        } catch (Exception ex) {
            finish("open failed: " + ex);
        }
    }

    /** Reads the saved file back and checks the fields this editor adds. */
    private void roundTrip(EditorScreen e) {
        try {
            Doc a = e.s.doc, b = Session.open(app.lib, song, diff.d).doc;
            int ta = 0, tb = 0;
            for (Doc.DNote n : a.notes) if (n.tether > 0) ta++;
            for (Doc.DNote n : b.notes) if (n.tether > 0) tb++;
            check("save keeps 垂判", b.vjudge.size() == a.vjudge.size(), a.vjudge.size() + " → " + b.vjudge.size());
            check("save keeps 倾斜", b.lowerRotEv.size() == a.lowerRotEv.size() && b.lowerRotEv.size() > 0,
                a.lowerRotEv.size() + " → " + b.lowerRotEv.size());
            check("save keeps tether", tb == ta && tb >= 3, ta + " → " + tb);
            int la = 0, lb = 0;
            for (Doc.DNote n : a.notes) if (n.link == 3) la++;
            for (Doc.DNote n : b.notes) if (n.link == 3) lb++;
            check("save keeps link", la == 1 && lb == 1, la + " → " + lb);
            check("save keeps line keys", b.lowerEv.size() == a.lowerEv.size(), a.lowerEv.size() + " → "
                + b.lowerEv.size());
            check("save keeps notes", b.notes.size() == a.notes.size(), a.notes.size() + " → " + b.notes.size());
            int za = 0, zb = 0, wa = 0, wb = 0;
            for (Doc.DNote n : a.notes) {
                if (n.spanned() && n.spanW == 0f) za++;
                else if (n.canSpan() && !n.spanned()) wa++;
            }
            for (Doc.DNote n : b.notes) {
                if (n.spanned() && n.spanW == 0f) zb++;
                else if (n.canSpan() && !n.spanned()) wb++;
            }
            check("save keeps a 0-length 浪花 and the whole-window ones", za >= 1 && zb == za && wb == wa,
                "0-length " + za + " → " + zb + ", whole " + wa + " → " + wb);
            String head = e.s.file.readString("UTF-8");
            check("saved as chart file version 3.0 (lanes -3.5 … 3.5)", head.contains("\"format\": \"3.0\""), "");
            log("saved file starts: " + head.substring(0, Math.min(60, head.length())).replace('\n', ' '));
        } catch (Exception ex) {
            check("read back", false, String.valueOf(ex));
        }
    }

    private void check(String what, boolean ok, String detail) {
        if (!ok) fails++;
        log((ok ? "ok   " : "FAIL ") + what + (detail.isEmpty() ? "" : " — " + detail));
    }

    private void finish(String error) {
        if (error != null) {
            fails++;
            log("FAIL " + error);
        }
        log(fails == 0 ? "ALL OK" : fails + " FAILED");
        Gdx.files.absolute(dir).child("nexttest.log").writeString(log.toString(), false, "UTF-8");
        Gdx.app.exit();
    }

    private void log(String s) {
        log.append(s).append('\n');
        Gdx.app.log("NextTest", s);
    }

    private void shot(String name) {
        int w = Gdx.graphics.getBackBufferWidth(), h = Gdx.graphics.getBackBufferHeight();
        byte[] px = ScreenUtils.getFrameBufferPixels(0, 0, w, h, true);
        for (int i = 3; i < px.length; i += 4) px[i] = (byte) 255;
        Pixmap p = new Pixmap(w, h, Pixmap.Format.RGBA8888);
        BufferUtils.copy(px, 0, p.getPixels(), px.length);
        PixmapIO.writePNG(Gdx.files.absolute(dir).child(name + ".png"), p);
        p.dispose();
        log("shot " + name);
    }
}
