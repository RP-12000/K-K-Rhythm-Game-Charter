package org.kelvinizer.gameplay;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import org.kelvinizer.elements.LaneLayout;
import org.kelvinizer.elements.Note;
import org.kelvinizer.elements.NoteType;
import org.kelvinizer.elements.Sea;
import org.kelvinizer.ui.Draw;
import org.kelvinizer.ui.Ui;

/**
 * 判定范围（Kelvin 2026-12-04「显示判定范围」，只在制谱器里用，游戏本体不显示）：把播放头这一刻手指按在哪里
 * 能接到音符画成反色的区域。亮的一层是音符自己的范围，淡的一层是容错（旁边轨道的 30 %、按住水流时左右各一条
 * 轨道、浪花的整个屏幕），红色是水雷会被碰到的地方。规则照游戏 {@link GameEngine} 的判定：整列判定（任何高度
 * 都算），绑在浪花上的键按垂直于浪花的带子算。
 * <p>
 * Judgement areas (Kelvin 2026-12-04, the chart editor only; the game never shows them): where a finger catches a
 * note at the playhead, drawn as inverted regions. The strong layer is a note's own reach, the soft layer its
 * tolerance (30 % of a neighbour lane, one lane to each side of a held STREAM, the whole screen for a TIDE), and
 * red marks where a mine is touched. The rules follow {@link GameEngine}: whole columns (any height counts), and a
 * key on a TIDE takes a band perpendicular to its TIDE.
 */
final class JudgeAreas {
    /** A note's areas show this long before its judge window opens. */
    static final float LEAD_MS = 50f;
    /** Lanes and zone hints are drawn at this strength while the areas show. */
    static final float FIELD_FADE = 0.3f;
    /** Inversion strength of a note's own reach and of its tolerance. */
    private static final float STRONG = 0.85f, SOFT = 0.3f;
    private static final Color MINE = new Color(1f, 0.25f, 0.3f, 1f);
    private static final float MINE_A = 0.3f;
    /** Height of one scan row, world units. */
    private static final float ROW = 4f;
    private static final int MAX = 96;
    /** How far a held STREAM on a sea or between lanes can be kept, in key widths (GameEngine.onHold). */
    private static final float HOLD_REACH = 1.5f;
    private static final float WHOLE = 1e7f;

    private final Draw draw;
    private final Color tone = new Color();
    /** Bands: a point, the unit normal across the band, the half width. */
    private final float[] bx = new float[MAX], by = new float[MAX], nx = new float[MAX], ny = new float[MAX];
    private final float[] half = new float[MAX];
    private final boolean[] soft = new boolean[MAX];
    private int bands;
    /** Mine boxes: x, y, w, h. */
    private final float[] mine = new float[MAX * 4];
    private int mines;
    /** The row's merged intervals (strong, then soft without the strong part) and the previous row's. */
    private final float[] sRow = new float[MAX * 2], wRow = new float[MAX * 4], tmp = new float[MAX * 4];
    private final float[] sRun = new float[MAX * 2], wRun = new float[MAX * 4];
    private int sN, wN, sRunN, wRunN;
    /** Scratch: a key's column at the frame ({@link #column}). */
    private float cx, cy, cnx, cny, cw;

    JudgeAreas(Draw draw) {
        this.draw = draw;
    }

    /** Draws the areas of the notes awaiting at the engine's frame time, in world coordinates. */
    void draw(GameEngine e, SpriteBatch batch) {
        gather(e);
        float left = Ui.left(), right = Ui.right(), bottom = Ui.bottom(), top = Ui.top();
        if (bands > 0) {
            int src = batch.getBlendSrcFunc(), dst = batch.getBlendDstFunc();
            int srcA = batch.getBlendSrcFuncAlpha(), dstA = batch.getBlendDstFuncAlpha();
            // out = src · (1 − dst) + dst · (1 − src): white inverts, grey inverts in part; alpha is left alone
            batch.setBlendFunctionSeparate(GL20.GL_ONE_MINUS_DST_COLOR, GL20.GL_ONE_MINUS_SRC_COLOR, GL20.GL_ZERO,
                GL20.GL_ONE);
            sRunN = wRunN = 0;
            float from = bottom;
            for (float y = bottom; y < top; y += ROW) {
                row(Math.min(y + ROW * 0.5f, top), left, right);
                if (sameAsRun()) continue;
                fill(from, y);
                from = y;
                System.arraycopy(sRow, 0, sRun, 0, sN * 2);
                System.arraycopy(wRow, 0, wRun, 0, wN * 2);
                sRunN = sN;
                wRunN = wN;
            }
            fill(from, top);
            batch.setBlendFunctionSeparate(src, dst, srcA, dstA);
        }
        for (int k = 0; k < mines; k++) {
            draw.rect(mine[k * 4], mine[k * 4 + 1], mine[k * 4 + 2], mine[k * 4 + 3], MINE, MINE_A);
        }
    }

    // ------------------------------------------------------------------ which notes, which shapes

    private void gather(GameEngine e) {
        bands = 0;
        mines = 0;
        Note[] notes = e.chart().notes();
        LaneLayout lay = e.layout();
        double t = e.judgeMs();
        float beat = e.visualBeat();
        for (Note n : notes) {
            double at = n.judgementMs();
            if (at - GameEngine.TIER2_MS - LEAD_MS > t || n.fake()) continue;
            NoteType type = n.type();
            if (type == NoteType.MINE || type == NoteType.TIDE_MINE) {
                mine(e, n, lay, t);
                continue;
            }
            boolean awaits = t <= at + e.judgeWindowMs(n.index());
            boolean held = n.duration() > 0f && t > at && t <= n.endMs();
            if (!awaits && !held) continue;
            if (type == NoteType.UNIVERSAL) {
                // judged with a tap of its line at the same beat when there is one: that key's area is its own
                if (held || !sharesBeat(notes, n)) band(0f, 0f, 1f, 0f, WHOLE, true);
                continue;
            }
            if (!column(e, n, lay, beat)) continue;
            if (type == NoteType.DRAG) {
                band(cx, cy, cnx, cny, GameEngine.DRAG_REACH * cw, false);
            } else if (n.byX() || held && n.rides()) {
                band(cx, cy, cnx, cny, GameEngine.FREE_REACH * cw, false);
                band(cx, cy, cnx, cny, (held ? HOLD_REACH : GameEngine.NEIGHBOUR_REACH) * cw, true);
            } else {
                lane(lay, n.laneIndex(), held);
            }
        }
    }

    /** A key in a lane: its lane, and softly what a touch in a neighbour lane reaches (a held STREAM: ±1 lane). */
    private void lane(LaneLayout lay, int l, boolean held) {
        if (l < 0 || !lay.active(l)) return;
        float lo = lay.left(l), hi = lay.right(l), w = hi - lo;
        band((lo + hi) * 0.5f, 0f, 1f, 0f, w * 0.5f, false);
        int a = active(lay, l, -1), b = active(lay, l, 1);
        float k = GameEngine.NEIGHBOUR_TOLERANCE;
        float slo, shi;
        if (held) {
            slo = a >= 0 ? lay.left(a) : lo - w;
            shi = b >= 0 ? lay.right(b) : hi + w;
        } else {
            slo = a >= 0 ? Math.min(lo, lay.right(a) - k * lay.width(a)) : lo - k * w;
            shi = b >= 0 ? Math.max(hi, lay.left(b) + k * lay.width(b)) : hi + k * w;
        }
        band((slo + shi) * 0.5f, 0f, 1f, 0f, (shi - slo) * 0.5f, true);
    }

    private static int active(LaneLayout lay, int l, int step) {
        for (int i = l + step; i >= 0 && i < lay.count(); i += step) if (lay.active(i)) return i;
        return -1;
    }

    /** @return true when a tap / STREAM head of TIDE {@code u}'s line is judged at exactly its beat */
    private static boolean sharesBeat(Note[] notes, Note u) {
        for (Note n : notes) {
            if (n.judgement() != u.judgement() || n.line() != u.line() || n.fake()) continue;
            if (n.type() == NoteType.TAP || n.type() == NoteType.HOLD) return true;
        }
        return false;
    }

    /** Where a mine is touched: its box in its line's zone (a TIDE mine: the whole zone), while it can be. */
    private void mine(GameEngine e, Note n, LaneLayout lay, double t) {
        double at = n.judgementMs();
        boolean block = n.duration() > 0f;
        double from = at - (block ? GameEngine.LANE_MINE_LEAD_MS : GameEngine.MINE_WINDOW_MS) - LEAD_MS;
        double to = block ? n.endMs() : at + GameEngine.MINE_WINDOW_MS;
        if (t < from || t > to || mines == MAX) return;
        float z = Field.zoneHalf(), y = e.lineY(n.line());
        float x0 = Ui.left(), x1 = Ui.right();
        if (!n.isTideMine()) {
            float w = lay.keyWidth(n);
            if (w < LaneLayout.MIN_ACTIVE_WIDTH) return;
            float r = (block ? GameEngine.LANE_MINE_BOX : GameEngine.MINE_BOX) * 0.5f * w;
            x0 = lay.keyCentre(n) - r;
            x1 = lay.keyCentre(n) + r;
        }
        int k = mines++ * 4;
        mine[k] = x0;
        mine[k + 1] = y - z;
        mine[k + 2] = x1 - x0;
        mine[k + 3] = z * 2f;
    }

    /**
     * The column key {@code n} is judged in at {@code beat}, as {@code GameEngine.seaGap} measures it: a point on its
     * centre line ({@link #cx}, {@link #cy}), the unit direction across it ({@link #cnx}, {@link #cny}; along its
     * TIDE) and the key's width that way ({@link #cw}).
     *
     * @return false for a key too narrow to be touched
     */
    private boolean column(GameEngine e, Note n, LaneLayout lay, float beat) {
        float w = lay.keyWidth(n);
        if (w < LaneLayout.MIN_ACTIVE_WIDTH) return false;
        cx = lay.keyCentre(n) + n.heldShift(beat) * Field.kx(); // a held STREAM that changes lanes: where it is now
        cy = 0f;
        cnx = 1f;
        cny = 0f;
        cw = w;
        Sea sea = n.sea();
        if (sea == null) return true;
        cx += n.seaSlideAt(beat) * Field.kx();
        Note tide = sea.tide();
        double a = Math.toRadians(tide.angleAt(beat));
        float sin = (float) Math.sin(a), cos = (float) Math.cos(a);
        if (Math.abs(sin) <= NoteShapes.UPRIGHT_SIN && cos >= 0f) return true;
        float ky = Field.y(sea.yAt(beat));
        float ox = tide.spanned() ? lay.axis() + (tide.spanX() + tide.offsetXAt(beat)) * Field.kx()
            : 0.5f * (lay.windowLeft() + lay.windowRight());
        float vx = tide.pivotX() * Field.kx(), vy = tide.pivotY() * Field.ky();
        boolean up = tide.isUpper();
        float px = up ? ox - vx : ox + vx, py = up ? ky - vy : ky + vy;
        float kx = cx;
        cx = px + cos * (kx - px) - sin * (ky - py);
        cy = py + sin * (kx - px) + cos * (ky - py);
        cnx = cos;
        cny = sin;
        cw = w * (float) Math.hypot(cos, sin * Field.ky() / Field.kx());
        return true;
    }

    private void band(float x, float y, float normalX, float normalY, float halfWidth, boolean isSoft) {
        if (bands == MAX) return;
        bx[bands] = x;
        by[bands] = y;
        nx[bands] = normalX;
        ny[bands] = normalY;
        half[bands] = halfWidth;
        soft[bands++] = isSoft;
    }

    // ------------------------------------------------------------------ rows

    /** Fills {@link #sRow} and {@link #wRow} with what the bands cover of the row at height {@code y}. */
    private void row(float y, float left, float right) {
        sN = 0;
        int n = 0;
        for (int b = 0; b < bands; b++) {
            float d = ny[b] * (y - by[b]), x0, x1;
            if (Math.abs(nx[b]) < 1e-4f) {
                if (Math.abs(d) > half[b]) continue;
                x0 = left;
                x1 = right;
            } else {
                float p = bx[b] + (-half[b] - d) / nx[b], q = bx[b] + (half[b] - d) / nx[b];
                x0 = Math.max(left, Math.min(p, q));
                x1 = Math.min(right, Math.max(p, q));
                if (x1 <= x0) continue;
            }
            if (soft[b]) {
                tmp[n * 2] = x0;
                tmp[n++ * 2 + 1] = x1;
            } else {
                sRow[sN * 2] = x0;
                sRow[sN++ * 2 + 1] = x1;
            }
        }
        sN = merge(sRow, sN);
        n = merge(tmp, n);
        // the soft layer only where the strong one is not
        wN = 0;
        for (int i = 0; i < n; i++) {
            float x0 = tmp[i * 2], x1 = tmp[i * 2 + 1];
            for (int s = 0; s < sN && x0 < x1; s++) {
                float a = sRow[s * 2], c = sRow[s * 2 + 1];
                if (c <= x0 || a >= x1) continue;
                if (a > x0) put(x0, a);
                x0 = c;
            }
            if (x0 < x1) put(x0, x1);
        }
    }

    private void put(float x0, float x1) {
        if (wN * 2 + 1 >= wRow.length) return;
        wRow[wN * 2] = x0;
        wRow[wN++ * 2 + 1] = x1;
    }

    /** Sorts n intervals by their start and joins the ones that meet; returns how many are left. */
    private static int merge(float[] v, int n) {
        for (int i = 1; i < n; i++) {
            float a = v[i * 2], c = v[i * 2 + 1];
            int k = i - 1;
            for (; k >= 0 && v[k * 2] > a; k--) {
                v[k * 2 + 2] = v[k * 2];
                v[k * 2 + 3] = v[k * 2 + 1];
            }
            v[k * 2 + 2] = a;
            v[k * 2 + 3] = c;
        }
        int m = 0;
        for (int i = 0; i < n; i++) {
            if (m > 0 && v[i * 2] <= v[m * 2 - 1]) {
                v[m * 2 - 1] = Math.max(v[m * 2 - 1], v[i * 2 + 1]);
            } else {
                v[m * 2] = v[i * 2];
                v[m++ * 2 + 1] = v[i * 2 + 1];
            }
        }
        return m;
    }

    private boolean sameAsRun() {
        if (sN != sRunN || wN != wRunN) return false;
        for (int i = 0; i < sN * 2; i++) if (Math.abs(sRow[i] - sRun[i]) > 0.01f) return false;
        for (int i = 0; i < wN * 2; i++) if (Math.abs(wRow[i] - wRun[i]) > 0.01f) return false;
        return true;
    }

    /** Draws the kept run of rows from y0 up to y1. */
    private void fill(float y0, float y1) {
        if (y1 <= y0) return;
        tone.set(STRONG, STRONG, STRONG, 1f);
        for (int i = 0; i < sRunN; i++) draw.rect(sRun[i * 2], y0, sRun[i * 2 + 1] - sRun[i * 2], y1 - y0, tone, 1f);
        tone.set(SOFT, SOFT, SOFT, 1f);
        for (int i = 0; i < wRunN; i++) draw.rect(wRun[i * 2], y0, wRun[i * 2 + 1] - wRun[i * 2], y1 - y0, tone, 1f);
    }
}
