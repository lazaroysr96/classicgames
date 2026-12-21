package cu.lazaroysr96.classicgames;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.ArrayList;
import java.util.Random;

/**
 * Vista del juego (SurfaceView). Todo el layout se calcula a partir del tamano
 * real de la vista y de la densidad, en vertical y en horizontal.
 *
 * Hilos: el hilo de juego y el de UI comparten estado; todo acceso va dentro de
 * synchronized(lock). Solo existe un hilo de juego (startLoop/stopLoop).
 */
public class JewelGameView extends SurfaceView implements Runnable, SurfaceHolder.Callback {

    // pantallas
    private static final int SCR_MENU = 0;
    private static final int SCR_GAME = 1;
    // fases de la partida
    private static final int PH_IDLE = 0;
    private static final int PH_SWAP = 1;
    private static final int PH_BAD = 2;
    private static final int PH_RESOLVE = 3;
    private static final int PH_SHUFFLE = 4;
    // botones
    private static final int B_PAUSE = 1;
    private static final int B_SOUND = 2;
    private static final int B_RESUME = 3;
    private static final int B_RESTART = 4;
    private static final int B_MENU = 5;
    private static final int B_NEXT = 6;
    private static final int B_EXIT = 7;

    private static final float SWAP_TIME = 0.16f;
    private static final float BAD_TIME = 0.30f;
    private static final float FALL_G = 55f;       // casillas / s^2
    private static final float HINT_DELAY = 6f;

    private static final int GOLD = 0xFFFFC857;
    private static final int CYAN = 0xFF4DE1FF;
    private static final int PINK = 0xFFFF5C9A;
    private static final int GREEN = 0xFF34D399;
    private static final int RED = 0xFFFF5470;

    private static class UiBtn {
        final RectF r = new RectF();
        int id;
    }

    private static class Particle {
        float x, y, vx, vy, life, max, size;
        int color;
    }

    private static class FloatText {
        float x, y, life, max, size;
        String s;
        int color;
    }

    private static class Ghost {
        int x, y, type, sp;
        float life;
    }

    // ---- infraestructura ----
    private final Object lock = new Object();
    private final Object loopLock = new Object();
    private final SurfaceHolder holder;
    private Thread thread;
    private volatile boolean running;
    private boolean surfaceReady;
    private boolean activityResumed;

    private final float d;
    private final LevelManager levels;
    private final SoundSynth sound;
    private final Random rnd = new Random();
    private Typeface tfUi = Typeface.DEFAULT_BOLD;
    private Typeface tfTitle = Typeface.DEFAULT_BOLD;

    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint pBg = new Paint();
    private final RectF tmp = new RectF();
    private final RectF tmp2 = new RectF();
    private final Path tmpPath = new Path();

    // ---- layout ----
    private int W, H;
    private boolean land;
    private float padTop, padBottom;
    private final RectF hdrRect = new RectF();
    private final RectF scoreRect = new RectF();
    private final RectF movesRect = new RectF();
    private final RectF boardPanel = new RectF();
    private final RectF[] objRects = new RectF[6];
    private float boardX, boardY, boardW, boardH, tile;
    private GemRenderer gems;
    private int menuCols;
    private float menuTop, menuCard, menuGap, scrollY, scrollMax;
    private final float[] bokeh = new float[12 * 5];

    // ---- estado de juego ----
    private int screen = SCR_MENU;
    private int pendingLevel = -1;
    private LevelConfig level;
    private int levelIndex;
    private JewelBoard board;
    private int phase;
    private float phaseT;
    private float time;
    private float resolveWait;
    private float idleTime;
    private int swX1, swY1, swX2, swY2;
    private int selX = -1, selY = -1;
    private int[] hint;
    private boolean paused;
    private int endState;          // 0 jugando, 1 victoria, 2 derrota
    private float endDelay, endAnim;
    private int endStars, endBonus;
    private boolean endNewBest;
    private float dispScore;
    private float shakeT, shakeAmp;
    private float shuffleT;

    private float[][] off, vel, pop, land_;
    private final ArrayList<Particle> particles = new ArrayList<Particle>();
    private final ArrayList<FloatText> texts = new ArrayList<FloatText>();
    private final ArrayList<Ghost> ghosts = new ArrayList<Ghost>();

    // ---- UI / entrada ----
    private final ArrayList<UiBtn> buttons = new ArrayList<UiBtn>();
    private boolean btnLive = true;
    private int pressedId;
    private float downX, downY, scrollStart;
    private boolean moved, swiped;
    private int startX = -1, startY = -1;
    private float panelBtnTop;
    private final RectF panelRect = new RectF();

    public JewelGameView(Context ctx) {
        super(ctx);
        d = getResources().getDisplayMetrics().density;
        holder = getHolder();
        holder.addCallback(this);
        setFocusable(true);

        levels = new LevelManager(ctx);
        sound = new SoundSynth();
        sound.setEnabled(levels.isSoundOn());

        try {
            tfUi = Typeface.createFromAsset(ctx.getAssets(), "Inter.ttf");
        } catch (Exception ignored) {
        }
        try {
            tfTitle = Typeface.createFromAsset(ctx.getAssets(), "retro.ttf");
        } catch (Exception ignored) {
        }

        pText.setTextAlign(Paint.Align.CENTER);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        pStroke.setStrokeJoin(Paint.Join.ROUND);
        for (int i = 0; i < objRects.length; i++) objRects[i] = new RectF();

        int sb = 0;
        int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (resId > 0) sb = getResources().getDimensionPixelSize(resId);
        padTop = Math.max(sb, 10 * d);
        padBottom = 10 * d;

        for (int i = 0; i < 12; i++) {
            bokeh[i * 5] = rnd.nextFloat();
            bokeh[i * 5 + 1] = rnd.nextFloat();
            bokeh[i * 5 + 2] = 0.04f + rnd.nextFloat() * 0.10f;
            bokeh[i * 5 + 3] = (rnd.nextFloat() - 0.5f) * 0.02f;
            bokeh[i * 5 + 4] = rnd.nextInt(3);
        }
    }

    // ------------------------------------------------------------------
    // ciclo de vida
    // ------------------------------------------------------------------

    public void onResumeGame() {
        synchronized (loopLock) {
            activityResumed = true;
        }
        startLoop();
    }

    public void onPauseGame() {
        synchronized (lock) {
            if (screen == SCR_GAME && endState == 0) paused = true;
        }
        synchronized (loopLock) {
            activityResumed = false;
        }
        stopLoop();
    }

    public void releaseResources() {
        stopLoop();
        sound.release();
    }

    private void startLoop() {
        synchronized (loopLock) {
            if (running || !surfaceReady || !activityResumed) return;
            running = true;
            thread = new Thread(this, "JewelLoop");
            thread.start();
        }
    }

    private void stopLoop() {
        Thread t;
        synchronized (loopLock) {
            running = false;
            t = thread;
            thread = null;
        }
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(1000);
            } catch (InterruptedException ignored) {
            }
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder h) {
        synchronized (loopLock) {
            surfaceReady = true;
        }
        startLoop();
    }

    @Override
    public void surfaceChanged(SurfaceHolder h, int format, int w, int hh) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder h) {
        synchronized (loopLock) {
            surfaceReady = false;
        }
        stopLoop();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        synchronized (lock) {
            W = w;
            H = h;
            pBg.setShader(new LinearGradient(0, 0, w * 0.3f, h, 0xFF0E1736, 0xFF3B1466, Shader.TileMode.CLAMP));
            layoutAll();
            if (pendingLevel >= 0) {
                int p = pendingLevel;
                pendingLevel = -1;
                startLevelLocked(p);
            }
        }
    }

    /** Abre un nivel concreto (por su id del JSON). */
    public void openLevelById(int id) {
        synchronized (lock) {
            for (int i = 0; i < levels.count(); i++) {
                if (levels.get(i).id == id) {
                    if (W > 0) startLevelLocked(i); else pendingLevel = i;
                    return;
                }
            }
        }
    }

    /** true si la vista consumio el "atras"; false = que la actividad se cierre. */
    public boolean handleBack() {
        synchronized (lock) {
            if (screen == SCR_GAME) {
                if (endState != 0) {
                    goMenuLocked();
                } else {
                    paused = !paused;
                }
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // layout
    // ------------------------------------------------------------------

    private void layoutAll() {
        if (W <= 0 || H <= 0) return;
        land = W > H * 1.15f;
        layoutMenu();

        float m = 12 * d;
        float gap = 8 * d;
        float top = padTop + 6 * d;
        float bottom = H - padBottom;
        int cols = board != null ? board.cols : 8;
        int rows = board != null ? board.rows : 8;
        int nObj = level != null ? level.objectives.size() : 2;

        float hudW = land ? Math.min(W * 0.36f, 320 * d) : W - 2 * m;
        float hudX = m;
        float y = top;
        hdrRect.set(hudX, y, hudX + hudW, y + 44 * d);
        y += 44 * d + gap;
        float half = (hudW - gap) / 2f;
        scoreRect.set(hudX, y, hudX + half, y + 54 * d);
        movesRect.set(hudX + half + gap, y, hudX + hudW, y + 54 * d);
        y += 54 * d + gap;
        int objCols = (land || nObj < 2) ? 1 : 2;
        float ow = (hudW - gap * (objCols - 1)) / objCols;
        float oh = 40 * d;
        for (int i = 0; i < nObj && i < objRects.length; i++) {
            int col = i % objCols;
            int row = i / objCols;
            float ox = hudX + col * (ow + gap);
            float oy = y + row * (oh + gap);
            objRects[i].set(ox, oy, ox + ow, oy + oh);
        }
        int objRowsN = (nObj + objCols - 1) / objCols;
        float hudBottom = y + objRowsN * (oh + gap);

        float ax, ay, aw, ah;
        if (land) {
            ax = hudX + hudW + m;
            ay = top;
            aw = W - ax - m;
            ah = bottom - ay - m;
        } else {
            ax = m;
            ay = hudBottom;
            aw = W - 2 * m;
            ah = bottom - ay - m;
        }
        float bp = 8 * d;
        int t = (int) Math.floor(Math.min((aw - 2 * bp) / cols, (ah - 2 * bp) / rows));
        t = Math.max(t, 16);
        tile = t;
        boardW = t * cols;
        boardH = t * rows;
        boardX = ax + (aw - boardW) / 2f;
        boardY = ay + (ah - boardH) / 2f;
        boardPanel.set(boardX - bp, boardY - bp, boardX + boardW + bp, boardY + boardH + bp);
        if (gems == null || gems.tile != t) gems = new GemRenderer(t);
    }

    private void layoutMenu() {
        float m = 14 * d;
        menuGap = 10 * d;
        menuCols = Math.max(3, (int) ((W - 2 * m + menuGap) / (72 * d + menuGap)));
        menuCard = (W - 2 * m - (menuCols - 1) * menuGap) / menuCols;
        menuTop = padTop + 84 * d;
        int n = levels.count();
        int rowsN = (n + menuCols - 1) / menuCols;
        float content = rowsN * (menuCard + menuGap);
        float viewH = H - menuTop - padBottom - 8 * d;
        scrollMax = Math.max(0, content - viewH);
        scrollY = clamp(scrollY, 0, scrollMax);
    }

    private void menuCardRect(int i, RectF out) {
        float m = 14 * d;
        int col = i % menuCols;
        int row = i / menuCols;
        float x = m + col * (menuCard + menuGap);
        float y = menuTop + row * (menuCard + menuGap) - scrollY;
        out.set(x, y, x + menuCard, y + menuCard);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    // ------------------------------------------------------------------
    // niveles
    // ------------------------------------------------------------------

    private void startLevelLocked(int index) {
        if (index < 0 || index >= levels.count()) return;
        levelIndex = index;
        level = levels.get(index);
        long seed = level.seed != 0 ? level.seed : System.nanoTime();
        board = new JewelBoard(level, new Random(seed));
        int cols = board.cols;
        int rows = board.rows;
        off = new float[cols][rows];
        vel = new float[cols][rows];
        pop = new float[cols][rows];
        land_ = new float[cols][rows];
        particles.clear();
        texts.clear();
        ghosts.clear();
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < rows; y++) pop[x][y] = 1f + (x + y) * 0.05f;
        }
        screen = SCR_GAME;
        phase = PH_IDLE;
        phaseT = 0;
        paused = false;
        endState = 0;
        endDelay = 0;
        selX = -1;
        selY = -1;
        hint = null;
        idleTime = 0;
        dispScore = 0;
        shakeT = 0;
        resolveWait = 0;
        layoutAll();
    }

    private void goMenuLocked() {
        screen = SCR_MENU;
        board = null;
        level = null;
        paused = false;
        endState = 0;
        layoutAll();
    }

    // ------------------------------------------------------------------
    // bucle
    // ------------------------------------------------------------------

    @Override
    public void run() {
        long last = System.nanoTime();
        while (running) {
            long now = System.nanoTime();
            float dt = (now - last) / 1e9f;
            last = now;
            if (dt > 0.05f) dt = 0.05f;
            synchronized (lock) {
                update(dt);
            }
            drawFrame();
            long spent = (System.nanoTime() - now) / 1000000L;
            long sleep = 16 - spent;
            if (sleep > 0) {
                try {
                    Thread.sleep(sleep);
                } catch (InterruptedException ignored) {
                }
            }
        }
    }

    private void drawFrame() {
        Canvas c = null;
        try {
            try {
                c = holder.lockCanvas();
            } catch (RuntimeException e) {
                c = null; // superficie en transicion (pausa/rotacion)
            }
            if (c == null) return;
            synchronized (lock) {
                render(c);
            }
        } finally {
            if (c != null) {
                try {
                    holder.unlockCanvasAndPost(c);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // actualizacion
    // ------------------------------------------------------------------

    private void update(float dt) {
        time += dt;
        for (int i = 0; i < 12; i++) {
            bokeh[i * 5] += bokeh[i * 5 + 3] * dt;
            if (bokeh[i * 5] < -0.2f) bokeh[i * 5] = 1.2f;
            if (bokeh[i * 5] > 1.2f) bokeh[i * 5] = -0.2f;
        }
        if (screen != SCR_GAME || board == null) return;
        if (paused) return;

        updateEffects(dt);

        float diff = board.score - dispScore;
        dispScore += diff * Math.min(1f, dt * 8f);
        if (Math.abs(board.score - dispScore) < 1f) dispScore = board.score;

        boolean moving = false;
        for (int x = 0; x < board.cols; x++) {
            for (int y = 0; y < board.rows; y++) {
                float o = off[x][y];
                if (o > 0f) {
                    vel[x][y] += FALL_G * dt;
                    o -= vel[x][y] * dt;
                    if (o <= 0f) {
                        o = 0f;
                        vel[x][y] = 0f;
                        land_[x][y] = 1f;
                    } else {
                        moving = true;
                    }
                    off[x][y] = o;
                }
                if (land_[x][y] > 0f) land_[x][y] = Math.max(0f, land_[x][y] - dt * 7f);
                if (pop[x][y] > 0f) pop[x][y] = Math.max(0f, pop[x][y] - dt * 4f);
            }
        }

        if (endState != 0) {
            if (endDelay > 0f) endDelay -= dt; else endAnim += dt;
            return;
        }

        switch (phase) {
            case PH_IDLE:
                idleTime += dt;
                if (idleTime > HINT_DELAY && hint == null) hint = board.findHint();
                break;
            case PH_SWAP:
                phaseT += dt / SWAP_TIME;
                if (phaseT >= 1f) {
                    phase = PH_RESOLVE;
                    resolveWait = 0f;
                }
                break;
            case PH_BAD:
                phaseT += dt / BAD_TIME;
                if (phaseT >= 1f) {
                    phase = PH_IDLE;
                    idleTime = 0;
                }
                break;
            case PH_RESOLVE:
                if (moving) break;
                resolveWait -= dt;
                if (resolveWait > 0f) break;
                JewelBoard.Step s = board.nextStep();
                if (s != null) {
                    applyStep(s);
                    resolveWait = 0.10f;
                } else {
                    afterStable();
                }
                break;
            case PH_SHUFFLE:
                shuffleT -= dt;
                if (shuffleT <= 0f) {
                    phase = PH_IDLE;
                    idleTime = 0;
                }
                break;
            default:
                break;
        }
    }

    private void updateEffects(float dt) {
        for (int i = particles.size() - 1; i >= 0; i--) {
            Particle p = particles.get(i);
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            p.vy += 700f * d * dt;
            p.life -= dt;
            if (p.life <= 0f) particles.remove(i);
        }
        for (int i = texts.size() - 1; i >= 0; i--) {
            FloatText t = texts.get(i);
            t.y -= 50f * d * dt;
            t.life -= dt;
            if (t.life <= 0f) texts.remove(i);
        }
        for (int i = ghosts.size() - 1; i >= 0; i--) {
            Ghost g = ghosts.get(i);
            g.life -= dt;
            if (g.life <= 0f) ghosts.remove(i);
        }
        if (shakeT > 0f) shakeT -= dt;
    }

    private void applyStep(JewelBoard.Step s) {
        float sx = 0f;
        float sy = 0f;
        int n = 0;
        for (int i = 0; i < s.cleared.size(); i++) {
            int[] cl = s.cleared.get(i);
            Ghost g = new Ghost();
            g.x = cl[0];
            g.y = cl[1];
            g.type = cl[2];
            g.sp = cl[3];
            g.life = 0.22f;
            ghosts.add(g);
            float cx = boardX + (cl[0] + 0.5f) * tile;
            float cy = boardY + (cl[1] + 0.5f) * tile;
            int col = (cl[2] >= 1 && cl[2] <= 6) ? GemRenderer.BASE[cl[2]]
                    : (cl[2] == JewelBoard.ROCK ? 0xFFB4BCCD : 0xFFFFFFFF);
            burst(cx, cy, col, cl[3] != 0 ? 14 : 6);
            sx += cx;
            sy += cy;
            n++;
        }
        for (int i = 0; i < s.moves.size(); i++) {
            int[] mv = s.moves.get(i);
            off[mv[0]][mv[1]] = mv[1] - mv[2];
            vel[mv[0]][mv[1]] = 1.5f;
        }
        for (int i = 0; i < s.spawned.size(); i++) {
            int[] sp = s.spawned.get(i);
            pop[sp[0]][sp[1]] = 1f;
            float cx = boardX + (sp[0] + 0.5f) * tile;
            float cy = boardY + (sp[1] + 0.5f) * tile;
            burst(cx, cy, 0xFFFFFFFF, 10);
        }
        if (n > 0) {
            addText("+" + s.points, sx / n, sy / n - tile * 0.2f, GOLD, 16 + Math.min(s.chain, 5) * 2);
        }
        float midX = boardX + boardW / 2f;
        if (s.combo != JewelBoard.COMBO_NONE) {
            addText("¡COMBO ESPECIAL!", midX, boardY + boardH * 0.18f, PINK, 22);
        } else if (s.chain >= 2) {
            addText("¡Combo x" + s.chain + "!", midX, boardY + boardH * 0.18f, CYAN, 20);
        }
        if (s.activations > 0) {
            sound.boom();
            shakeT = 0.28f;
            shakeAmp = Math.min(3 + s.activations * 1.5f, 10f) * d;
        } else {
            sound.match(s.chain);
        }
        if (!s.spawned.isEmpty()) sound.special();
    }

    private void afterStable() {
        phase = PH_IDLE;
        idleTime = 0;
        if (board.allObjectivesDone()) {
            finishLevel(true);
        } else if (board.movesLeft <= 0) {
            finishLevel(false);
        } else if (!board.hasPossibleMove()) {
            board.shuffle();
            for (int x = 0; x < board.cols; x++) {
                for (int y = 0; y < board.rows; y++) pop[x][y] = 1f + rnd.nextFloat() * 0.3f;
            }
            addText("Sin jugadas: mezclando", boardX + boardW / 2f, boardY + boardH / 2f, CYAN, 18);
            phase = PH_SHUFFLE;
            shuffleT = 0.5f;
        }
    }

    private void finishLevel(boolean win) {
        endState = win ? 1 : 2;
        endDelay = 0.9f;
        endAnim = 0f;
        selX = -1;
        selY = -1;
        hint = null;
        if (win) {
            endBonus = board.movesLeft * JewelBoard.POINTS_PER_MOVE_LEFT;
            board.score += endBonus;
            endStars = board.starsFor(board.score);
            endNewBest = board.score > levels.getBest(level.id);
            levels.saveResult(level.id, endStars, board.score);
            dispScore = board.score;
            sound.win();
        } else {
            sound.lose();
        }
    }

    private void burst(float x, float y, int color, int n) {
        for (int i = 0; i < n && particles.size() < 220; i++) {
            Particle p = new Particle();
            p.x = x;
            p.y = y;
            double a = rnd.nextDouble() * Math.PI * 2;
            float sp = (80f + rnd.nextFloat() * 260f) * d;
            p.vx = (float) Math.cos(a) * sp;
            p.vy = (float) Math.sin(a) * sp - 120f * d;
            p.max = 0.35f + rnd.nextFloat() * 0.35f;
            p.life = p.max;
            p.size = (2f + rnd.nextFloat() * 3.5f) * d;
            p.color = color;
            particles.add(p);
        }
    }

    private void addText(String s, float x, float y, int color, float sizeDp) {
        FloatText t = new FloatText();
        t.s = s;
        t.x = x;
        t.y = y;
        t.color = color;
        t.size = sizeDp;
        t.max = 0.9f;
        t.life = t.max;
        texts.add(t);
        if (texts.size() > 14) texts.remove(0);
    }

    // ------------------------------------------------------------------
    // entrada
    // ------------------------------------------------------------------

    private boolean overlayActive() {
        return paused || (endState != 0 && endDelay <= 0f);
    }

    private int cellX(float x) {
        return tile > 0 ? (int) Math.floor((x - boardX) / tile) : -1;
    }

    private int cellY(float y) {
        return tile > 0 ? (int) Math.floor((y - boardY) / tile) : -1;
    }

    private int hitButton(float x, float y) {
        for (int i = buttons.size() - 1; i >= 0; i--) {
            UiBtn b = buttons.get(i);
            if (b.r.contains(x, y)) return b.id;
        }
        return 0;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        synchronized (lock) {
            float x = e.getX();
            float y = e.getY();
            switch (e.getAction() & MotionEvent.ACTION_MASK) {
                case MotionEvent.ACTION_DOWN:
                    downX = x;
                    downY = y;
                    moved = false;
                    swiped = false;
                    pressedId = hitButton(x, y);
                    scrollStart = scrollY;
                    startX = -1;
                    startY = -1;
                    if (screen == SCR_GAME && pressedId == 0 && !overlayActive() && board != null) {
                        startX = cellX(x);
                        startY = cellY(y);
                    }
                    break;
                case MotionEvent.ACTION_MOVE: {
                    float dx = x - downX;
                    float dy = y - downY;
                    if (screen == SCR_MENU) {
                        if (Math.abs(dy) > 8 * d) moved = true;
                        if (moved) scrollY = clamp(scrollStart - dy, 0, scrollMax);
                    } else if (!swiped && board != null && startX >= 0 && startY >= 0) {
                        float th = Math.max(tile * 0.3f, 12 * d);
                        if (dx * dx + dy * dy > th * th) {
                            swiped = true;
                            int nx = startX;
                            int ny = startY;
                            if (Math.abs(dx) > Math.abs(dy)) nx += dx > 0 ? 1 : -1; else ny += dy > 0 ? 1 : -1;
                            requestSwap(startX, startY, nx, ny);
                        }
                    }
                    break;
                }
                case MotionEvent.ACTION_UP: {
                    int hit = hitButton(x, y);
                    if (pressedId != 0 && hit == pressedId) {
                        int id = pressedId;
                        pressedId = 0;
                        onButton(id);
                    } else if (screen == SCR_MENU && !moved && pressedId == 0) {
                        onMenuTap(x, y);
                    } else if (screen == SCR_GAME && !swiped && pressedId == 0 && board != null && !overlayActive()) {
                        float dx = x - downX;
                        float dy = y - downY;
                        float th = Math.max(tile * 0.3f, 12 * d);
                        if (dx * dx + dy * dy <= th * th) onBoardTap(cellX(x), cellY(y));
                    }
                    pressedId = 0;
                    break;
                }
                case MotionEvent.ACTION_CANCEL:
                    pressedId = 0;
                    break;
                default:
                    break;
            }
        }
        return true;
    }

    private void onButton(int id) {
        sound.click();
        switch (id) {
            case B_PAUSE:
                if (screen == SCR_GAME && endState == 0) paused = true;
                break;
            case B_RESUME:
                paused = false;
                break;
            case B_RESTART:
                startLevelLocked(levelIndex);
                break;
            case B_MENU:
                goMenuLocked();
                break;
            case B_NEXT:
                startLevelLocked(levelIndex + 1);
                break;
            case B_SOUND: {
                boolean on = !sound.isEnabled();
                sound.setEnabled(on);
                levels.setSoundOn(on);
                break;
            }
            case B_EXIT:
                if (getContext() instanceof Activity) ((Activity) getContext()).finish();
                break;
            default:
                break;
        }
    }

    private void onMenuTap(float x, float y) {
        if (y < menuTop - 4 * d || y > H - padBottom) return;
        for (int i = 0; i < levels.count(); i++) {
            menuCardRect(i, tmp);
            if (tmp.contains(x, y)) {
                if (levels.isUnlocked(i)) startLevelLocked(i);
                return;
            }
        }
    }

    private void onBoardTap(int gx, int gy) {
        if (phase != PH_IDLE || paused || endState != 0) return;
        hint = null;
        idleTime = 0;
        if (!board.isSwappable(gx, gy)) {
            selX = -1;
            selY = -1;
            return;
        }
        if (selX < 0) {
            selX = gx;
            selY = gy;
            sound.select();
            return;
        }
        if (selX == gx && selY == gy) {
            selX = -1;
            selY = -1;
            return;
        }
        if (Math.abs(selX - gx) + Math.abs(selY - gy) == 1) {
            int sx = selX;
            int sy = selY;
            selX = -1;
            selY = -1;
            requestSwap(sx, sy, gx, gy);
        } else {
            selX = gx;
            selY = gy;
            sound.select();
        }
    }

    private void requestSwap(int x1, int y1, int x2, int y2) {
        if (phase != PH_IDLE || paused || endState != 0 || board == null) return;
        if (!board.isSwappable(x1, y1) || !board.isSwappable(x2, y2)) return;
        if (Math.abs(x1 - x2) + Math.abs(y1 - y2) != 1) return;
        selX = -1;
        selY = -1;
        hint = null;
        idleTime = 0;
        swX1 = x1;
        swY1 = y1;
        swX2 = x2;
        swY2 = y2;
        phaseT = 0f;
        if (board.isValidSwap(x1, y1, x2, y2)) {
            board.commitSwap(x1, y1, x2, y2);
            phase = PH_SWAP;
            sound.swap();
        } else {
            phase = PH_BAD;
            sound.invalid();
        }
    }

    // ------------------------------------------------------------------
    // dibujo: utilidades
    // ------------------------------------------------------------------

    private static int withAlpha(int color, float a) {
        int al = (int) (255 * clamp(a, 0f, 1f));
        return (color & 0x00FFFFFF) | (al << 24);
    }

    private static float ease(float t) {
        t = clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static float easeOutBack(float t) {
        t = clamp(t, 0f, 1f);
        float c1 = 1.70158f;
        float c3 = c1 + 1f;
        float u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }

    private void text(Canvas c, String s, float x, float y, float sizeDp, int color, Typeface tf, Paint.Align al) {
        pText.setTextAlign(al);
        pText.setTextSize(sizeDp * d);
        pText.setTypeface(tf);
        pText.setColor(color);
        c.drawText(s, x, y - (pText.ascent() + pText.descent()) / 2f, pText);
    }

    private void textShadow(Canvas c, String s, float x, float y, float sizeDp, int color, Typeface tf) {
        text(c, s, x + 1.5f * d, y + 1.5f * d, sizeDp, withAlpha(0xFF000000, ((color >>> 24) / 255f) * 0.6f), tf, Paint.Align.CENTER);
        text(c, s, x, y, sizeDp, color, tf, Paint.Align.CENTER);
    }

    private void card(Canvas c, RectF r, int fill, int border) {
        float rad = 14 * d;
        pFill.setColor(fill);
        c.drawRoundRect(r, rad, rad, pFill);
        if (border != 0) {
            pStroke.setStrokeWidth(1.2f * d);
            pStroke.setColor(border);
            c.drawRoundRect(r, rad, rad, pStroke);
        }
    }

    private void addBtn(RectF r, int id) {
        if (!btnLive) return;
        UiBtn b = new UiBtn();
        b.r.set(r);
        b.id = id;
        buttons.add(b);
    }

    private void drawButton(Canvas c, RectF r, String label, int id, int color) {
        boolean pressed = btnLive && pressedId == id;
        float rad = 14 * d;
        float lift = 3 * d;
        pFill.setColor(GemRenderer.darken(color, 0.4f));
        c.drawRoundRect(r, rad, rad, pFill);
        tmp2.set(r.left, r.top + (pressed ? lift : 0), r.right, r.bottom - (pressed ? 0 : lift));
        pFill.setColor(pressed ? GemRenderer.darken(color, 0.12f) : color);
        c.drawRoundRect(tmp2, rad, rad, pFill);
        pFill.setColor(0x26FFFFFF);
        tmp.set(tmp2.left + 3 * d, tmp2.top + 3 * d, tmp2.right - 3 * d, tmp2.top + tmp2.height() * 0.5f);
        c.drawRoundRect(tmp, rad * 0.7f, rad * 0.7f, pFill);
        text(c, label, tmp2.centerX(), tmp2.centerY(), 15, 0xFFFFFFFF, tfUi, Paint.Align.CENTER);
        addBtn(r, id);
    }

    private static final int ICON_PAUSE = 0;
    private static final int ICON_BACK = 1;
    private static final int ICON_SOUND = 2;

    private void drawIconButton(Canvas c, RectF r, int id, int icon) {
        boolean pressed = btnLive && pressedId == id;
        card(c, r, pressed ? 0x55FFFFFF : 0x2EFFFFFF, 0x22FFFFFF);
        float cx = r.centerX();
        float cy = r.centerY();
        float s = r.width() * 0.22f;
        pStroke.setColor(0xFFFFFFFF);
        pStroke.setStrokeWidth(2.4f * d);
        pFill.setColor(0xFFFFFFFF);
        switch (icon) {
            case ICON_PAUSE:
                tmp.set(cx - s * 0.95f, cy - s, cx - s * 0.2f, cy + s);
                c.drawRoundRect(tmp, 2 * d, 2 * d, pFill);
                tmp.set(cx + s * 0.2f, cy - s, cx + s * 0.95f, cy + s);
                c.drawRoundRect(tmp, 2 * d, 2 * d, pFill);
                break;
            case ICON_BACK:
                tmpPath.reset();
                tmpPath.moveTo(cx + s * 0.5f, cy - s);
                tmpPath.lineTo(cx - s * 0.6f, cy);
                tmpPath.lineTo(cx + s * 0.5f, cy + s);
                c.drawPath(tmpPath, pStroke);
                break;
            case ICON_SOUND: {
                boolean on = sound.isEnabled();
                tmpPath.reset();
                tmpPath.moveTo(cx - s * 1.1f, cy - s * 0.4f);
                tmpPath.lineTo(cx - s * 0.5f, cy - s * 0.4f);
                tmpPath.lineTo(cx + s * 0.2f, cy - s * 0.95f);
                tmpPath.lineTo(cx + s * 0.2f, cy + s * 0.95f);
                tmpPath.lineTo(cx - s * 0.5f, cy + s * 0.4f);
                tmpPath.lineTo(cx - s * 1.1f, cy + s * 0.4f);
                tmpPath.close();
                c.drawPath(tmpPath, pFill);
                if (on) {
                    tmp.set(cx - s * 0.2f, cy - s * 0.6f, cx + s * 0.8f, cy + s * 0.6f);
                    c.drawArc(tmp, -50, 100, false, pStroke);
                    tmp.set(cx - s * 0.5f, cy - s * 1.0f, cx + s * 1.3f, cy + s * 1.0f);
                    c.drawArc(tmp, -50, 100, false, pStroke);
                } else {
                    pStroke.setColor(RED);
                    c.drawLine(cx + s * 0.5f, cy - s * 0.5f, cx + s * 1.3f, cy + s * 0.5f, pStroke);
                    c.drawLine(cx + s * 0.5f, cy + s * 0.5f, cx + s * 1.3f, cy - s * 0.5f, pStroke);
                }
                break;
            }
            default:
                break;
        }
        addBtn(r, id);
    }

    private void drawStar(Canvas c, float cx, float cy, float r, int fill, int stroke) {
        tmpPath.reset();
        for (int i = 0; i < 10; i++) {
            float a = (float) (Math.PI * i / 5) - (float) (Math.PI / 2);
            float rr = (i & 1) == 0 ? r : r * 0.45f;
            float x = cx + rr * (float) Math.cos(a);
            float y = cy + rr * (float) Math.sin(a);
            if (i == 0) tmpPath.moveTo(x, y); else tmpPath.lineTo(x, y);
        }
        tmpPath.close();
        pFill.setColor(fill);
        c.drawPath(tmpPath, pFill);
        if (stroke != 0) {
            pStroke.setColor(stroke);
            pStroke.setStrokeWidth(Math.max(1f, r * 0.1f));
            c.drawPath(tmpPath, pStroke);
        }
    }

    private void drawBmp(Canvas c, Bitmap b, float left, float top, float size) {
        tmp.set(left, top, left + size, top + size);
        c.drawBitmap(b, null, tmp, pBmp);
    }

    // ------------------------------------------------------------------
    // dibujo: escena
    // ------------------------------------------------------------------

    private void render(Canvas c) {
        c.drawRect(0, 0, W, H, pBg);
        for (int i = 0; i < 12; i++) {
            int col = bokeh[i * 5 + 4] == 0 ? 0xFF4DE1FF : (bokeh[i * 5 + 4] == 1 ? 0xFFFF5C9A : 0xFFA259F7);
            pFill.setColor(withAlpha(col, 0.10f));
            c.drawCircle(bokeh[i * 5] * W, bokeh[i * 5 + 1] * H, bokeh[i * 5 + 2] * Math.min(W, H), pFill);
        }
        buttons.clear();
        btnLive = true;
        if (screen == SCR_MENU || board == null) {
            drawMenu(c);
        } else {
            drawGame(c);
        }
    }

    // ---- menu ----

    private void drawMenu(Canvas c) {
        float m = 14 * d;
        tmp.set(m, padTop + 8 * d, m + 40 * d, padTop + 48 * d);
        RectF back = new RectF(tmp);
        drawIconButton(c, back, B_EXIT, ICON_BACK);
        RectF snd = new RectF(W - m - 40 * d, padTop + 8 * d, W - m, padTop + 48 * d);
        drawIconButton(c, snd, B_SOUND, ICON_SOUND);
        textShadow(c, "GEMAS", W / 2f, padTop + 26 * d, 30, 0xFFFFFFFF, tfTitle);
        text(c, "Elige un nivel", W / 2f, padTop + 58 * d, 13, 0xAAFFFFFF, tfUi, Paint.Align.CENTER);

        c.save();
        c.clipRect(0, menuTop - 4 * d, W, H - padBottom);
        for (int i = 0; i < levels.count(); i++) {
            menuCardRect(i, tmp);
            if (tmp.bottom < menuTop - 8 * d || tmp.top > H) continue;
            RectF r = new RectF(tmp);
            LevelConfig lv = levels.get(i);
            boolean unlocked = levels.isUnlocked(i);
            int stars = levels.getStars(lv.id);
            if (unlocked) {
                card(c, r, stars > 0 ? 0x40FFC857 : 0x30FFFFFF, stars > 0 ? 0x88FFC857 : 0x33FFFFFF);
                text(c, String.valueOf(lv.id), r.centerX(), r.top + r.height() * 0.42f, 24, 0xFFFFFFFF, tfTitle, Paint.Align.CENTER);
                float sr = r.width() * 0.10f;
                for (int s = 0; s < 3; s++) {
                    float sx = r.centerX() + (s - 1) * sr * 2.5f;
                    float sy = r.top + r.height() * 0.78f;
                    if (s < stars) drawStar(c, sx, sy, sr, GOLD, 0xFFB8860B); else drawStar(c, sx, sy, sr, 0x33FFFFFF, 0);
                }
            } else {
                card(c, r, 0x18FFFFFF, 0x1AFFFFFF);
                text(c, String.valueOf(lv.id), r.centerX(), r.top + r.height() * 0.30f, 15, 0x55FFFFFF, tfTitle, Paint.Align.CENTER);
                drawLock(c, r.centerX(), r.top + r.height() * 0.62f, r.width() * 0.16f);
            }
        }
        c.restore();
    }

    private void drawLock(Canvas c, float cx, float cy, float s) {
        pFill.setColor(0x66FFFFFF);
        tmp.set(cx - s, cy - s * 0.2f, cx + s, cy + s * 1.0f);
        c.drawRoundRect(tmp, s * 0.25f, s * 0.25f, pFill);
        pStroke.setColor(0x66FFFFFF);
        pStroke.setStrokeWidth(Math.max(1.5f, s * 0.28f));
        tmp.set(cx - s * 0.6f, cy - s * 1.1f, cx + s * 0.6f, cy + s * 0.3f);
        c.drawArc(tmp, 180, 180, false, pStroke);
    }

    // ---- partida ----

    private void drawGame(Canvas c) {
        boolean overlay = overlayActive();
        btnLive = !overlay;

        c.save();
        if (shakeT > 0f && !paused) {
            float k = shakeT / 0.28f;
            c.translate((float) Math.sin(time * 70f) * shakeAmp * k, (float) Math.cos(time * 53f) * shakeAmp * k);
        }
        drawHud(c);
        drawBoard(c);
        drawEffects(c);
        c.restore();

        btnLive = true;
        if (paused) {
            drawPauseOverlay(c);
        } else if (endState != 0 && endDelay <= 0f) {
            drawEndOverlay(c);
        }
    }

    private void drawHud(Canvas c) {
        // cabecera
        RectF pause = new RectF(hdrRect.left, hdrRect.top + 2 * d, hdrRect.left + 40 * d, hdrRect.top + 42 * d);
        drawIconButton(c, pause, B_PAUSE, ICON_PAUSE);
        RectF snd = new RectF(hdrRect.right - 40 * d, hdrRect.top + 2 * d, hdrRect.right, hdrRect.top + 42 * d);
        drawIconButton(c, snd, B_SOUND, ICON_SOUND);
        float cx = hdrRect.centerX();
        text(c, "NIVEL " + level.id, cx, hdrRect.top + 15 * d, 17, 0xFFFFFFFF, tfTitle, Paint.Align.CENTER);
        if (level.name != null && level.name.length() > 0) {
            text(c, level.name, cx, hdrRect.top + 33 * d, 12, 0xAAFFFFFF, tfUi, Paint.Align.CENTER);
        }

        // puntos y movimientos
        card(c, scoreRect, 0x26FFFFFF, 0x22FFFFFF);
        text(c, "PUNTOS", scoreRect.centerX(), scoreRect.top + 14 * d, 10, 0xAAFFFFFF, tfUi, Paint.Align.CENTER);
        text(c, String.valueOf((int) dispScore), scoreRect.centerX(), scoreRect.top + 36 * d, 22, GOLD, tfUi, Paint.Align.CENTER);

        boolean low = board.movesLeft <= 3 && endState != 1;
        int mc = 0xFFFFFFFF;
        if (low) mc = (((int) (time * 4)) & 1) == 0 ? RED : 0xFFFFFFFF;
        card(c, movesRect, low ? 0x33FF5470 : 0x26FFFFFF, 0x22FFFFFF);
        text(c, "MOVIMIENTOS", movesRect.centerX(), movesRect.top + 14 * d, 10, 0xAAFFFFFF, tfUi, Paint.Align.CENTER);
        text(c, String.valueOf(Math.max(0, board.movesLeft)), movesRect.centerX(), movesRect.top + 36 * d, 22, mc, tfUi, Paint.Align.CENTER);

        // objetivos
        int n = Math.min(board.objectiveCount(), objRects.length);
        for (int i = 0; i < n; i++) drawObjective(c, i, objRects[i]);
    }

    private void drawObjective(Canvas c, int i, RectF r) {
        LevelConfig.Objective o = level.objectives.get(i);
        boolean done = board.objectiveDone(i);
        card(c, r, done ? 0x3334D399 : 0x26FFFFFF, done ? 0x8834D399 : 0x22FFFFFF);
        float is = r.height() - 12 * d;
        float ix = r.left + 8 * d;
        float iy = r.top + 5 * d;
        float icx = ix + is / 2f;
        float icy = iy + is / 2f;
        String cap;
        switch (o.type) {
            case LevelConfig.OBJ_SCORE:
                cap = "Puntos";
                drawStar(c, icx, icy, is * 0.5f, GOLD, 0xFFB8860B);
                break;
            case LevelConfig.OBJ_COLLECT:
                cap = "Recoger";
                drawBmp(c, gems.gem[o.color], ix - is * 0.08f, iy - is * 0.08f, is * 1.16f);
                break;
            case LevelConfig.OBJ_SPECIAL: {
                cap = o.mode == LevelConfig.MODE_USE ? "Usar" : "Crear";
                pFill.setColor(0x33000000);
                c.drawCircle(icx, icy, is * 0.5f, pFill);
                Bitmap b;
                if (o.kind == JewelBoard.SP_COL) b = gems.ovCol;
                else if (o.kind == JewelBoard.SP_COLOR) b = gems.wild;
                else if (o.kind == JewelBoard.SP_BOMB || o.kind == LevelConfig.KIND_ANY) b = gems.ovBomb;
                else b = gems.ovRow;
                drawBmp(c, b, ix - is * 0.08f, iy - is * 0.08f, is * 1.16f);
                break;
            }
            case LevelConfig.OBJ_JELLY:
                cap = "Gelatina";
                pFill.setColor(0xAA43C6F0);
                tmp.set(ix + is * 0.1f, iy + is * 0.1f, ix + is * 0.9f, iy + is * 0.9f);
                c.drawRoundRect(tmp, is * 0.2f, is * 0.2f, pFill);
                pStroke.setColor(0xFFB8F0FF);
                pStroke.setStrokeWidth(1.5f * d);
                c.drawRoundRect(tmp, is * 0.2f, is * 0.2f, pStroke);
                break;
            default:
                cap = "Rocas";
                drawBmp(c, gems.rockFull, ix - is * 0.08f, iy - is * 0.08f, is * 1.16f);
                break;
        }
        float tx = r.left + 8 * d + is + 8 * d;
        float tw = r.right - 8 * d - tx;
        text(c, cap, tx, r.top + 13 * d, 10, 0xAAFFFFFF, tfUi, Paint.Align.LEFT);
        int prog = board.objectiveProgress(i);
        int target = board.objectiveTarget(i);
        text(c, prog + " / " + target, tx, r.top + 27 * d, 14, done ? GREEN : 0xFFFFFFFF, tfUi, Paint.Align.LEFT);
        // barra
        float frac = target > 0 ? Math.min(1f, prog / (float) target) : 1f;
        tmp.set(tx, r.bottom - 7 * d, tx + tw, r.bottom - 4 * d);
        pFill.setColor(0x33FFFFFF);
        c.drawRoundRect(tmp, 2 * d, 2 * d, pFill);
        tmp.right = tmp.left + tw * frac;
        pFill.setColor(done ? GREEN : CYAN);
        if (tmp.width() > 1f) c.drawRoundRect(tmp, 2 * d, 2 * d, pFill);
        if (done) {
            pStroke.setColor(GREEN);
            pStroke.setStrokeWidth(2.2f * d);
            float kx = r.right - 14 * d;
            float ky = r.top + 14 * d;
            tmpPath.reset();
            tmpPath.moveTo(kx - 4 * d, ky);
            tmpPath.lineTo(kx - 1 * d, ky + 3.5f * d);
            tmpPath.lineTo(kx + 5 * d, ky - 4 * d);
            c.drawPath(tmpPath, pStroke);
        }
    }

    private void drawBoard(Canvas c) {
        float rad = 16 * d;
        pFill.setColor(0x66101830);
        c.drawRoundRect(boardPanel, rad, rad, pFill);
        pStroke.setColor(0x33FFFFFF);
        pStroke.setStrokeWidth(1.5f * d);
        c.drawRoundRect(boardPanel, rad, rad, pStroke);

        float inset = Math.max(1f, d);
        float cr = tile * 0.14f;
        int cols = board.cols;
        int rows = board.rows;
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < rows; y++) {
                if (!board.active[x][y]) continue;
                pFill.setColor(((x + y) & 1) == 0 ? 0x22FFFFFF : 0x12FFFFFF);
                tmp.set(boardX + x * tile + inset, boardY + y * tile + inset,
                        boardX + (x + 1) * tile - inset, boardY + (y + 1) * tile - inset);
                c.drawRoundRect(tmp, cr, cr, pFill);
                int j = board.jelly[x][y];
                if (j > 0) {
                    pFill.setColor(j >= 2 ? 0x9943C6F0 : 0x5543C6F0);
                    c.drawRoundRect(tmp, cr, cr, pFill);
                    pStroke.setColor(j >= 2 ? 0xDDB8F0FF : 0x8843C6F0);
                    pStroke.setStrokeWidth((j >= 2 ? 2.5f : 1.5f) * d);
                    c.drawRoundRect(tmp, cr, cr, pStroke);
                }
            }
        }

        c.save();
        c.clipRect(boardX, boardY, boardX + boardW, boardY + boardH);

        boolean swapping = phase == PH_SWAP || phase == PH_BAD;
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                if (board.type[x][y] == JewelBoard.EMPTY) continue;
                if (swapping && ((x == swX1 && y == swY1) || (x == swX2 && y == swY2))) continue;
                drawTile(c, x, y);
            }
        }
        if (swapping) {
            drawTile(c, swX1, swY1);
            drawTile(c, swX2, swY2);
        }

        // fantasmas de fichas eliminadas
        for (int i = 0; i < ghosts.size(); i++) {
            Ghost g = ghosts.get(i);
            float k = 1f - g.life / 0.22f;
            Bitmap b = bitmapFor(g.type, 1);
            if (b == null) continue;
            float cx = boardX + (g.x + 0.5f) * tile;
            float cy = boardY + (g.y + 0.5f) * tile;
            c.save();
            c.translate(cx, cy);
            float s = 1f + 0.15f * k - 0.9f * k * k;
            c.scale(Math.max(0.05f, s), Math.max(0.05f, s));
            pBmp.setAlpha((int) (255 * (1f - k)));
            c.drawBitmap(b, -tile / 2f, -tile / 2f, pBmp);
            pBmp.setAlpha(255);
            c.restore();
        }
        c.restore();
    }

    private Bitmap bitmapFor(int type, int rockHp) {
        if (type >= 1 && type <= 6) return gems.gem[type];
        if (type == JewelBoard.ROCK) return rockHp <= 1 ? gems.rockCracked : gems.rockFull;
        if (type == JewelBoard.WILD) return gems.wild;
        return null;
    }

    private void drawTile(Canvas c, int x, int y) {
        int t = board.type[x][y];
        int sp = board.special[x][y];
        float cx = boardX + (x + 0.5f) * tile;
        float cy = boardY + (y + 0.5f - off[x][y]) * tile;

        if (phase == PH_SWAP) {
            float p = ease(phaseT);
            if (x == swX1 && y == swY1) {
                cx += (swX2 - swX1) * tile * (1f - p);
                cy += (swY2 - swY1) * tile * (1f - p);
            } else if (x == swX2 && y == swY2) {
                cx += (swX1 - swX2) * tile * (1f - p);
                cy += (swY1 - swY2) * tile * (1f - p);
            }
        } else if (phase == PH_BAD) {
            float f = phaseT < 0.5f ? phaseT * 2f : (1f - phaseT) * 2f;
            f = ease(f) * 0.8f;
            if (x == swX1 && y == swY1) {
                cx += (swX2 - swX1) * tile * f;
                cy += (swY2 - swY1) * tile * f;
            } else if (x == swX2 && y == swY2) {
                cx += (swX1 - swX2) * tile * f;
                cy += (swY1 - swY2) * tile * f;
            }
        }

        float sx = 1f;
        float sy = 1f;
        float pp = pop[x][y];
        if (pp > 0f) {
            float s = easeOutBack(1f - pp);
            sx = s;
            sy = s;
        }
        float l = land_[x][y];
        if (l > 0f) {
            sy *= 1f - 0.10f * l;
            sx *= 1f + 0.07f * l;
        }
        boolean selected = selX == x && selY == y && phase == PH_IDLE;
        if (selected) {
            float s = 1.08f + 0.04f * (float) Math.sin(time * 10f);
            sx *= s;
            sy *= s;
            pStroke.setColor(0xCCFFFFFF);
            pStroke.setStrokeWidth(2.5f * d);
            float h = tile * 0.46f;
            tmp.set(cx - h, cy - h, cx + h, cy + h);
            c.drawRoundRect(tmp, tile * 0.16f, tile * 0.16f, pStroke);
        }
        if (hint != null && phase == PH_IDLE
                && ((hint[0] == x && hint[1] == y) || (hint[2] == x && hint[3] == y))) {
            float s = 1f + 0.10f * Math.abs((float) Math.sin(time * 7f));
            sx *= s;
            sy *= s;
        }

        boolean glowing = sp != JewelBoard.SP_NONE || t == JewelBoard.WILD;
        if (glowing) {
            Paint gp = gems.glowPaint[t == JewelBoard.WILD ? 8 : t];
            if (gp != null) {
                gp.setAlpha((int) (255 * (0.40f + 0.30f * Math.sin(time * 5f + x * 0.7f + y))));
                c.drawBitmap(gems.glow, cx - gems.glow.getWidth() / 2f, cy - gems.glow.getHeight() / 2f, gp);
            }
        }

        Bitmap b = bitmapFor(t, board.rockHp[x][y]);
        if (b == null) return;
        c.save();
        c.translate(cx, cy);
        c.scale(sx, sy);
        if (t == JewelBoard.WILD) c.rotate((time * 50f) % 360f);
        c.drawBitmap(b, -tile / 2f, -tile / 2f, pBmp);
        if (sp != JewelBoard.SP_NONE && sp != JewelBoard.SP_COLOR) {
            Bitmap ov = sp == JewelBoard.SP_ROW ? gems.ovRow : (sp == JewelBoard.SP_COL ? gems.ovCol : gems.ovBomb);
            if (sp == JewelBoard.SP_BOMB) {
                float k = 1f + 0.07f * (float) Math.sin(time * 6f);
                c.scale(k, k);
            }
            c.drawBitmap(ov, -tile / 2f, -tile / 2f, pBmp);
        }
        c.restore();
    }

    private void drawEffects(Canvas c) {
        for (int i = 0; i < particles.size(); i++) {
            Particle p = particles.get(i);
            pFill.setColor(withAlpha(p.color, p.life / p.max));
            c.drawCircle(p.x, p.y, p.size * (0.4f + 0.6f * p.life / p.max), pFill);
        }
        for (int i = 0; i < texts.size(); i++) {
            FloatText t = texts.get(i);
            float k = t.life / t.max;
            float grow = 1f + 0.25f * (1f - k);
            textShadow(c, t.s, t.x, t.y, t.size * grow, withAlpha(t.color, Math.min(1f, k * 2f)), tfUi);
        }
    }

    // ---- superposiciones ----

    /** Dibuja fondo + panel + titulo y devuelve la Y donde empieza el contenido. */
    private float beginPanel(Canvas c, String title, int titleColor, float contentH, int btnCount) {
        pFill.setColor(0xB3000000);
        c.drawRect(0, 0, W, H, pFill);
        float pw = Math.min(W - 32 * d, 340 * d);
        float titleH = 46 * d;
        float ph = 16 * d + titleH + contentH + 8 * d + btnCount * (46 * d + 10 * d) + 8 * d;
        float px = (W - pw) / 2f;
        float py = (H - ph) / 2f;
        panelRect.set(px, py, px + pw, py + ph);
        card(c, panelRect, 0xF2182046, 0x44FFFFFF);
        textShadow(c, title, panelRect.centerX(), py + 16 * d + titleH / 2f, 20, titleColor, tfTitle);
        float contentTop = py + 16 * d + titleH;
        panelBtnTop = contentTop + contentH + 8 * d;
        return contentTop;
    }

    private void panelButton(Canvas c, int index, String label, int id, int color) {
        float top = panelBtnTop + index * (46 * d + 10 * d);
        RectF r = new RectF(panelRect.left + 20 * d, top, panelRect.right - 20 * d, top + 46 * d);
        drawButton(c, r, label, id, color);
    }

    private void drawPauseOverlay(Canvas c) {
        beginPanel(c, "PAUSA", 0xFFFFFFFF, 0, 4);
        panelButton(c, 0, "Continuar", B_RESUME, GREEN);
        panelButton(c, 1, "Reiniciar nivel", B_RESTART, 0xFF4B7BEC);
        panelButton(c, 2, sound.isEnabled() ? "Sonido: activado" : "Sonido: apagado", B_SOUND, 0xFF8E6CEF);
        panelButton(c, 3, "Niveles", B_MENU, 0xFF6B7280);
    }

    private void drawEndOverlay(Canvas c) {
        boolean win = endState == 1;
        if (win) {
            boolean hasNext = levelIndex + 1 < levels.count();
            float top = beginPanel(c, "NIVEL COMPLETADO", GOLD, 120 * d, hasNext ? 3 : 2);
            float starR = 24 * d;
            float sy = top + 30 * d;
            for (int s = 0; s < 3; s++) {
                float sx = panelRect.centerX() + (s - 1) * starR * 2.6f;
                if (s < endStars) {
                    float k = easeOutBack((endAnim - 0.25f * s) / 0.35f);
                    if (k > 0f) drawStar(c, sx, sy, starR * k, GOLD, 0xFFB8860B);
                    else drawStar(c, sx, sy, starR, 0x22FFFFFF, 0);
                } else {
                    drawStar(c, sx, sy, starR, 0x33FFFFFF, 0);
                }
            }
            text(c, "Puntos: " + board.score, panelRect.centerX(), top + 70 * d, 18, 0xFFFFFFFF, tfUi, Paint.Align.CENTER);
            if (endBonus > 0) {
                text(c, "Bonus por movimientos: +" + endBonus, panelRect.centerX(), top + 94 * d, 12, CYAN, tfUi, Paint.Align.CENTER);
            }
            if (endNewBest) {
                text(c, "¡Nuevo récord!", panelRect.centerX(), top + 112 * d, 12, GOLD, tfUi, Paint.Align.CENTER);
            }
            int i = 0;
            if (hasNext) panelButton(c, i++, "Siguiente nivel", B_NEXT, GREEN);
            panelButton(c, i++, "Repetir", B_RESTART, 0xFF4B7BEC);
            panelButton(c, i, "Niveles", B_MENU, 0xFF6B7280);
        } else {
            int shown = 0;
            for (int i = 0; i < board.objectiveCount(); i++) if (!board.objectiveDone(i)) shown++;
            shown = Math.min(shown, 4);
            float contentH = 34 * d + shown * 22 * d;
            float top = beginPanel(c, "SIN MOVIMIENTOS", RED, contentH, 2);
            text(c, "Te faltó cumplir:", panelRect.centerX(), top + 14 * d, 13, 0xCCFFFFFF, tfUi, Paint.Align.CENTER);
            float y = top + 40 * d;
            int line = 0;
            for (int i = 0; i < board.objectiveCount() && line < 4; i++) {
                if (board.objectiveDone(i)) continue;
                LevelConfig.Objective o = level.objectives.get(i);
                String name;
                switch (o.type) {
                    case LevelConfig.OBJ_SCORE: name = "Puntos"; break;
                    case LevelConfig.OBJ_COLLECT: name = "Gemas " + LevelConfig.COLOR_NAMES_ES[o.color]; break;
                    case LevelConfig.OBJ_SPECIAL: name = o.mode == LevelConfig.MODE_USE ? "Especiales usados" : "Especiales creados"; break;
                    case LevelConfig.OBJ_JELLY: name = "Gelatina"; break;
                    default: name = "Rocas"; break;
                }
                text(c, name + ": " + board.objectiveProgress(i) + " / " + board.objectiveTarget(i),
                        panelRect.centerX(), y, 14, 0xFFFFFFFF, tfUi, Paint.Align.CENTER);
                y += 22 * d;
                line++;
            }
            panelButton(c, 0, "Reintentar", B_RESTART, GREEN);
            panelButton(c, 1, "Niveles", B_MENU, 0xFF6B7280);
        }
    }
}
