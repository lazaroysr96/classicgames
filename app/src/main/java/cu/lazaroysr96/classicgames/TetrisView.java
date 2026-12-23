package cu.lazaroysr96.classicgames;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;

/**
 * TetrisView - versión arcade con layout adaptable y animaciones fluidas.
 *
 * Integración (sin cambios): TetrisListener, AudioSynthesizer.
 * API pública: setTetrisListener, playSound, startGame, pauseGame, resumeGame, saveState.
 *
 * Diseño:
 *  - Layout por zonas calculado en dp (HUD arriba / tablero debajo en vertical,
 *    paneles laterales en horizontal). Nada se dibuja con offsets fijos en px.
 *  - Fondo, paneles, rejilla y sprites de bloques se pre-renderizan en Bitmaps
 *    (sin LinearGradient por frame, sin LAYER_TYPE_SOFTWARE).
 *  - Un único bucle de animación (postInvalidateOnAnimation) actualiza partículas,
 *    destellos, temblor, popups y overlay con delta-time. No quedan residuos:
 *    todo lo animado muere por vida útil dentro del mismo bucle que lo dibuja.
 *
 * Persistencia (SharedPreferences "tetris_prefs"):
 *  - Récord: se actualiza en vivo y se guarda al superarlo y al terminar la partida.
 *  - Partida en curso: saveState() (llamar desde Activity.onPause) guarda tablero,
 *    pieza actual/siguiente, puntos y líneas. Al crear la vista se restaura en PAUSA.
 *
 * Compatible con Java 8 (sin lambdas) y API 16+.
 */
public class TetrisView extends View {

    private static final int COLS = 10;
    private static final int ROWS = 20;

    private static final long BASE_DROP_INTERVAL = 650L;
    private static final long CLEAR_DURATION_MS = 380L;
    private static final float FLASH_TIME = 0.22f;
    private static final float TRAIL_TIME = 0.22f;
    private static final int MAX_PARTICLES = 360;

    private static final int COLOR_LABEL = 0xff9bb8d7;
    private static final int COLOR_ACCENT = 0xff62eaff;
    private static final int COLOR_PANEL_FILL = 0xff111a2b;
    private static final int COLOR_PANEL_BORDER = 0xff2a456a;
    private static final int COLOR_DANGER = 0xffff6178;
    private static final int COLOR_GOLD = 0xffffd84a;

    private static final String PREFS_NAME = "tetris_prefs";
    private static final String KEY_HIGH_SCORE = "high_score";
    private static final String KEY_SAVED = "saved";
    private static final String KEY_BOARD = "board";
    private static final String KEY_CUR_IDX = "cur_idx";
    private static final String KEY_CUR_SHAPE = "cur_shape";
    private static final String KEY_CUR_X = "cur_x";
    private static final String KEY_CUR_Y = "cur_y";
    private static final String KEY_NEXT_IDX = "next_idx";
    private static final String KEY_SCORE = "score";
    private static final String KEY_LINES = "lines";
    private static final String KEY_RECORD_START = "record_start";

    private final float density;

    // ---- Tablero: 0 = vacío, n = índice de pieza + 1 ----
    private int[][] board = new int[ROWS][COLS];
    private final boolean[] rowFlags = new boolean[ROWS];
    private final float[] rowSlide = new float[ROWS];
    private final float[][] cellFlash = new float[ROWS][COLS];
    private boolean slideActive;
    private boolean flashActive;

    // ---- Estado ----
    private boolean started;
    private boolean isPlaying;
    private boolean isPaused;
    private boolean isGameOver;
    private boolean clearing;
    private int score;
    private int lines;
    private int level = 1;
    private float displayScore;
    private int highScore;
    private int recordAtStart;          // récord vigente al empezar la partida
    private boolean recordPopupShown;
    private int overlayMode;            // 0 menú, 1 pausa, 2 game over (se conserva durante el fundido)
    private long dropInterval = BASE_DROP_INTERVAL;
    private long clearStartNanos;
    private float clearProgress;

    // ---- Piezas ----
    private int currentX;
    private int currentY;
    private int currentShapeIndex;
    private int[][] currentShape;
    private int nextShapeIndex;

    private final int[] colors = {
        0xff20e6f5, // I - cian
        0xff4385ff, // J - azul
        0xffff9b35, // L - naranja
        0xffffdc45, // O - amarillo
        0xff52ed78, // S - verde
        0xffc45bff, // T - violeta
        0xffff526b  // Z - rojo coral
    };

    private final int[][][] shapes = {
        {{1, 1, 1, 1}},
        {{1, 0, 0}, {1, 1, 1}},
        {{0, 0, 1}, {1, 1, 1}},
        {{1, 1}, {1, 1}},
        {{0, 1, 1}, {1, 1, 0}},
        {{0, 1, 0}, {1, 1, 1}},
        {{1, 1, 0}, {0, 1, 1}}
    };

    // ---- Layout (px) ----
    private boolean landscape;
    private int blockSize;
    private int offsetX;
    private int offsetY;
    private int boardPixelWidth;
    private int boardPixelHeight;
    private final RectF boardRect = new RectF();
    private final RectF scoreRect = new RectF();
    private final RectF statsRect = new RectF();
    private final RectF nextRect = new RectF();
    private final RectF cardRect = new RectF();
    private final RectF btnRect = new RectF();
    private final RectF btnLeft = new RectF();
    private final RectF btnRight = new RectF();
    private final RectF tmpRect = new RectF();
    private final RectF tmpDst = new RectF();
    private final Rect spriteSrc = new Rect();

    // ---- Capas pre-renderizadas ----
    private Bitmap backgroundBitmap;
    private Bitmap[] blockSprites;

    // ---- Pinturas (siempre se configuran por completo antes de usarse) ----
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    // ---- Efectos ----
    private final Particle[] particles = new Particle[MAX_PARTICLES];
    private int particleCursor;
    private final ArrayList<Popup> popups = new ArrayList<Popup>();

    private float shakeX;
    private float shakeY;
    private float shakeMag;
    private float shakeTime;
    private float shakeDuration;

    private float screenFlash;
    private int screenFlashColor = Color.WHITE;

    private float overlayAlpha = 1f;
    private float overlayDelay;
    private float animTime;
    private long lastFrameNanos;

    private float trailLife;
    private int trailX;
    private int trailStartY;
    private int trailEndY;
    private int trailColor;
    private int trailCols;
    private final int[] trailTop = new int[4];

    // ---- Entrada ----
    private float touchX;
    private float touchY;
    private long touchStartTime;
    private int pressedButton; // 0 ninguno, 1 principal, 2 secundario

    private TetrisListener listener;
    private final SharedPreferences prefs;
    private final AudioSynthesizer audioSynthesizer;
    private final Random random = new Random();
    private final Handler gameHandler = new Handler(Looper.getMainLooper());

    private final Runnable gameLoop = new Runnable() {
        @Override
        public void run() {
            if (!isPlaying) return;
            updateGame();
            if (isPlaying) {
                invalidate();
                gameHandler.postDelayed(this, dropInterval);
            }
        }
    };

    private final Runnable finishClearRunnable = new Runnable() {
        @Override
        public void run() {
            finishLineClear();
        }
    };

    public TetrisView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;

        audioSynthesizer = new AudioSynthesizer();
        audioSynthesizer.start();

        textPaint.setTypeface(Typeface.create("monospace", Typeface.BOLD));
        textPaint.setStrokeJoin(Paint.Join.ROUND);
        bitmapPaint.setFilterBitmap(true);

        for (int i = 0; i < MAX_PARTICLES; i++) particles[i] = new Particle();

        Context appContext = context.getApplicationContext();
        prefs = (appContext != null ? appContext : context)
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        highScore = prefs.getInt(KEY_HIGH_SCORE, 0);
        restoreSavedGame();
    }

    // ------------------------------------------------------------------
    //  API pública
    // ------------------------------------------------------------------

    public void setTetrisListener(TetrisListener listener) {
        this.listener = listener;
    }

    public void playSound(String type) {
        if (audioSynthesizer == null) return;

        if ("rotate".equals(type)) {
            audioSynthesizer.playSound(430, 680, 65, 0.25);
        } else if ("drop".equals(type)) {
            audioSynthesizer.playSound(210, 105, 90, 0.35);
        } else if ("clear".equals(type)) {
            audioSynthesizer.playSound(620, 1250, 180, 0.45);
        } else if ("gameover".equals(type)) {
            audioSynthesizer.playSound(280, 70, 450, 0.55);
        }
    }

    public void startGame() {
        gameHandler.removeCallbacks(gameLoop);
        gameHandler.removeCallbacks(finishClearRunnable);

        board = new int[ROWS][COLS];
        resetEffects();

        score = 0;
        lines = 0;
        level = 1;
        displayScore = 0f;
        dropInterval = BASE_DROP_INTERVAL;
        started = true;
        isGameOver = false;
        isPaused = false;
        isPlaying = true;
        clearing = false;
        overlayDelay = 0f;
        currentShape = null;
        recordAtStart = highScore;
        recordPopupShown = false;
        clearSavedGame();

        nextShapeIndex = random.nextInt(shapes.length);

        if (listener != null) {
            listener.onGameStart();
            listener.onScoreChanged(score);
        }

        spawnPiece();
        if (isPlaying) gameHandler.postDelayed(gameLoop, dropInterval);
        invalidate();
    }

    public void pauseGame() {
        if (!isPlaying) return;
        isPaused = true;
        isPlaying = false;
        overlayDelay = 0f;
        gameHandler.removeCallbacks(gameLoop);
        invalidate();
    }

    public void resumeGame() {
        if (!started || isGameOver || !isPaused) return;
        isPaused = false;
        isPlaying = true;
        gameHandler.removeCallbacks(gameLoop);
        gameHandler.postDelayed(gameLoop, dropInterval);
        invalidate();
    }

    // ------------------------------------------------------------------
    //  Persistencia: récord + partida en curso
    // ------------------------------------------------------------------

    /** Guarda la partida en curso y el récord. Llamar desde Activity.onPause(). */
    public void saveState() {
        if (clearing) {
            // No se guarda a mitad de la animación de limpieza: se completa primero.
            gameHandler.removeCallbacks(finishClearRunnable);
            finishLineClear();
        }
        if (score > highScore) highScore = score;

        SharedPreferences.Editor e = prefs.edit();
        e.putInt(KEY_HIGH_SCORE, highScore);

        if (!started || isGameOver || currentShape == null) {
            e.putBoolean(KEY_SAVED, false);
            e.apply();
            return;
        }

        StringBuilder sb = new StringBuilder(ROWS * COLS);
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                sb.append((char) ('0' + board[r][c]));
            }
        }

        e.putBoolean(KEY_SAVED, true);
        e.putString(KEY_BOARD, sb.toString());
        e.putInt(KEY_CUR_IDX, currentShapeIndex);
        e.putString(KEY_CUR_SHAPE, encodeShape(currentShape));
        e.putInt(KEY_CUR_X, currentX);
        e.putInt(KEY_CUR_Y, currentY);
        e.putInt(KEY_NEXT_IDX, nextShapeIndex);
        e.putInt(KEY_SCORE, score);
        e.putInt(KEY_LINES, lines);
        e.putInt(KEY_RECORD_START, recordAtStart);
        e.apply();
    }

    /** Restaura la partida guardada (si existe y es válida) en estado de PAUSA. */
    private void restoreSavedGame() {
        try {
            if (!prefs.getBoolean(KEY_SAVED, false)) return;

            String boardStr = prefs.getString(KEY_BOARD, "");
            if (boardStr == null || boardStr.length() != ROWS * COLS) return;

            int[][] restored = new int[ROWS][COLS];
            for (int i = 0; i < boardStr.length(); i++) {
                int v = boardStr.charAt(i) - '0';
                if (v < 0 || v > shapes.length) return;
                restored[i / COLS][i % COLS] = v;
            }

            int curIdx = prefs.getInt(KEY_CUR_IDX, -1);
            int nextIdx = prefs.getInt(KEY_NEXT_IDX, -1);
            if (curIdx < 0 || curIdx >= shapes.length) return;
            if (nextIdx < 0 || nextIdx >= shapes.length) return;

            int[][] shape = decodeShape(prefs.getString(KEY_CUR_SHAPE, ""));
            if (shape == null) return;

            int x = prefs.getInt(KEY_CUR_X, 0);
            int y = prefs.getInt(KEY_CUR_Y, 0);
            int savedScore = prefs.getInt(KEY_SCORE, 0);
            int savedLines = prefs.getInt(KEY_LINES, 0);
            if (savedScore < 0 || savedLines < 0) return;

            int[][] previous = board;
            board = restored;
            if (checkCollision(x, y, shape)) {
                board = previous; // estado incoherente: se descarta
                return;
            }

            currentShapeIndex = curIdx;
            currentShape = shape;
            currentX = x;
            currentY = y;
            nextShapeIndex = nextIdx;

            score = savedScore;
            lines = savedLines;
            level = 1 + lines / 10;
            dropInterval = Math.max(100L, BASE_DROP_INTERVAL - (level - 1) * 45L);
            displayScore = score;
            if (score > highScore) highScore = score;
            recordAtStart = prefs.getInt(KEY_RECORD_START, 0);
            recordPopupShown = score > recordAtStart;

            started = true;
            isGameOver = false;
            isPaused = true;   // se reanuda con el botón CONTINUAR
            isPlaying = false;
            clearing = false;
        } catch (RuntimeException ex) {
            // Datos corruptos o de otro tipo: se ignora la partida guardada.
            board = new int[ROWS][COLS];
            currentShape = null;
            started = false;
            isPaused = false;
        }
    }

    private String encodeShape(int[][] shape) {
        StringBuilder sb = new StringBuilder();
        sb.append(shape.length).append(':').append(shape[0].length).append(':');
        for (int r = 0; r < shape.length; r++) {
            for (int c = 0; c < shape[r].length; c++) {
                sb.append(shape[r][c] != 0 ? '1' : '0');
            }
        }
        return sb.toString();
    }

    private int[][] decodeShape(String s) {
        if (s == null) return null;
        String[] parts = s.split(":");
        if (parts.length != 3) return null;

        int rows = Integer.parseInt(parts[0]);
        int cols = Integer.parseInt(parts[1]);
        if (rows < 1 || rows > 4 || cols < 1 || cols > 4) return null;
        if (parts[2].length() != rows * cols) return null;

        int[][] shape = new int[rows][cols];
        boolean any = false;
        for (int i = 0; i < parts[2].length(); i++) {
            char ch = parts[2].charAt(i);
            if (ch != '0' && ch != '1') return null;
            if (ch == '1') {
                shape[i / cols][i % cols] = 1;
                any = true;
            }
        }
        return any ? shape : null;
    }

    private void saveHighScore() {
        prefs.edit().putInt(KEY_HIGH_SCORE, highScore).apply();
    }

    private void clearSavedGame() {
        prefs.edit().putBoolean(KEY_SAVED, false).apply();
    }

    // ------------------------------------------------------------------
    //  Lógica de juego
    // ------------------------------------------------------------------

    private void spawnPiece() {
        currentShapeIndex = nextShapeIndex;
        currentShape = copyShape(shapes[currentShapeIndex]);
        currentX = COLS / 2 - currentShape[0].length / 2;
        currentY = 0;

        nextShapeIndex = random.nextInt(shapes.length);

        if (checkCollision(currentX, currentY, currentShape)) {
            gameOver();
        }
    }

    private int[][] copyShape(int[][] shape) {
        int[][] copy = new int[shape.length][];
        for (int i = 0; i < shape.length; i++) {
            copy[i] = shape[i].clone();
        }
        return copy;
    }

    private void updateGame() {
        if (currentShape == null) return;

        if (!checkCollision(currentX, currentY + 1, currentShape)) {
            currentY++;
        } else {
            lockPiece();
        }
    }

    private boolean checkCollision(int posX, int posY, int[][] shape) {
        for (int r = 0; r < shape.length; r++) {
            for (int c = 0; c < shape[r].length; c++) {
                if (shape[r][c] == 0) continue;

                int x = posX + c;
                int y = posY + r;

                if (x < 0 || x >= COLS || y >= ROWS) return true;
                if (y >= 0 && board[y][x] != 0) return true;
            }
        }
        return false;
    }

    /** Fija la pieza; si completa líneas arranca la animación, si no genera la siguiente. */
    private void lockPiece() {
        mergePiece();
        currentShape = null;

        int cleared = markFullRows();
        if (cleared > 0) {
            startLineClear(cleared);
        } else {
            spawnPiece();
        }
    }

    private void mergePiece() {
        for (int r = 0; r < currentShape.length; r++) {
            for (int c = 0; c < currentShape[r].length; c++) {
                if (currentShape[r][c] != 0) {
                    int y = currentY + r;
                    int x = currentX + c;
                    if (y >= 0 && y < ROWS && x >= 0 && x < COLS) {
                        board[y][x] = currentShapeIndex + 1;
                        cellFlash[y][x] = 1f;
                    }
                }
            }
        }
        flashActive = true;
        playSound("drop");
    }

    private int markFullRows() {
        int count = 0;
        for (int r = 0; r < ROWS; r++) {
            boolean full = true;
            for (int c = 0; c < COLS; c++) {
                if (board[r][c] == 0) {
                    full = false;
                    break;
                }
            }
            rowFlags[r] = full;
            if (full) count++;
        }
        return count;
    }

    private void startLineClear(int cleared) {
        clearing = true;
        clearProgress = 0f;
        clearStartNanos = System.nanoTime();

        float bs = blockSize;
        float centerX = offsetX + boardPixelWidth / 2f;
        float halfW = Math.max(1f, boardPixelWidth / 2f);
        float avgY = 0f;

        for (int r = 0; r < ROWS; r++) {
            if (!rowFlags[r]) continue;
            float cy = offsetY + r * bs + bs / 2f;
            avgY += cy;

            for (int c = 0; c < COLS; c++) {
                float cx = offsetX + c * bs + bs / 2f;
                int color = colors[board[r][c] - 1];
                float side = (cx - centerX) / halfW; // -1 .. 1

                // fragmentos del color del bloque
                for (int i = 0; i < 2; i++) {
                    spawnParticle(cx, cy,
                            side * bs * 5f + (random.nextFloat() - 0.5f) * bs * 5f,
                            -bs * (1.5f + random.nextFloat() * 5f),
                            bs * (0.10f + random.nextFloat() * 0.12f),
                            color, true,
                            0.55f + random.nextFloat() * 0.45f,
                            bs * 28f, 0.8f);
                }
                // chispa blanca
                spawnParticle(cx, cy,
                        (random.nextFloat() - 0.5f) * bs * 12f,
                        -bs * (2f + random.nextFloat() * 6f),
                        bs * (0.06f + random.nextFloat() * 0.06f),
                        Color.WHITE, false,
                        0.35f + random.nextFloat() * 0.30f,
                        bs * 20f, 1.5f);
            }
        }
        avgY /= cleared;

        int gained = cleared * 100 * level;
        score += gained;
        lines += cleared;
        if (score > highScore) {
            highScore = score;
            saveHighScore();
        }
        int oldLevel = level;
        level = 1 + lines / 10;
        dropInterval = Math.max(100L, BASE_DROP_INTERVAL - (level - 1) * 45L);

        boolean tetris = cleared >= 4;
        float popupY = Math.max(offsetY + 2f * bs, avgY);
        addPopup(tetris ? "TETRIS! +" + gained : "+" + gained,
                centerX, popupY,
                tetris ? 0xffffe566 : Color.WHITE,
                tetris ? 1.25f : 0.9f, 0f);
        if (level > oldLevel) {
            addPopup("NIVEL " + level, centerX,
                    Math.max(offsetY + 2f * bs, popupY - bs * 2.4f),
                    COLOR_ACCENT, 1.0f, 0.25f);
        }

        if (!recordPopupShown && recordAtStart > 0 && score > recordAtStart) {
            recordPopupShown = true;
            addPopup("\u00a1NUEVO R\u00c9CORD!", centerX,
                    offsetY + boardPixelHeight * 0.30f, COLOR_GOLD, 0.8f, 0.35f);
        }

        startShake(bs * (0.05f + 0.05f * cleared), 0.25f + 0.05f * cleared);
        if (tetris) {
            screenFlash = 0.30f;
            screenFlashColor = Color.WHITE;
        }

        playSound("clear");
        if (listener != null) listener.onScoreChanged(score);

        gameHandler.removeCallbacks(finishClearRunnable);
        gameHandler.postDelayed(finishClearRunnable, CLEAR_DURATION_MS);
        invalidate();
    }

    private void finishLineClear() {
        if (!clearing) return;

        removeMarkedRows();
        clearing = false;

        spawnPiece();
        if (isPlaying) {
            gameHandler.removeCallbacks(gameLoop);
            gameHandler.postDelayed(gameLoop, dropInterval);
        }
        invalidate();
    }

    /** Compacta el tablero y deja las filas superiores "deslizándose" hacia abajo. */
    private void removeMarkedRows() {
        int dst = ROWS - 1;
        for (int src = ROWS - 1; src >= 0; src--) {
            if (rowFlags[src]) continue;
            if (dst != src) {
                System.arraycopy(board[src], 0, board[dst], 0, COLS);
                rowSlide[dst] = dst - src;
                slideActive = true;
            }
            dst--;
        }
        for (int r = dst; r >= 0; r--) {
            Arrays.fill(board[r], 0);
            rowSlide[r] = 0f;
        }
        Arrays.fill(rowFlags, false);
    }

    private void gameOver() {
        isPlaying = false;
        isPaused = false;
        isGameOver = true;
        currentShape = null;
        gameHandler.removeCallbacks(gameLoop);
        playSound("gameover");
        if (score > highScore) highScore = score;
        saveHighScore();
        clearSavedGame();

        // Cada bloque estalla en un fragmento y el tablero queda limpio.
        float bs = blockSize;
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                int idx = board[r][c];
                if (idx == 0) continue;
                float cx = offsetX + c * bs + bs / 2f;
                float cy = offsetY + r * bs + bs / 2f;
                spawnParticle(cx, cy,
                        (random.nextFloat() - 0.5f) * bs * 14f,
                        -bs * (1f + random.nextFloat() * 9f),
                        bs * (0.14f + random.nextFloat() * 0.20f),
                        colors[idx - 1], true,
                        1.0f + random.nextFloat() * 0.8f,
                        bs * 40f, 0.3f);
                board[r][c] = 0;
                cellFlash[r][c] = 0f;
            }
        }

        startShake(bs * 0.4f, 0.55f);
        screenFlash = 0.45f;
        screenFlashColor = 0xffff1745;
        overlayDelay = 0.7f;

        if (listener != null) listener.onGameOver(score);
        invalidate();
    }

    private int[][] rotateShape(int[][] shape) {
        int rows = shape.length;
        int cols = shape[0].length;
        int[][] rotated = new int[cols][rows];

        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                rotated[c][rows - 1 - r] = shape[r][c];
            }
        }
        return rotated;
    }

    private void rotatePiece() {
        if (currentShape == null) return;
        int[][] rotated = rotateShape(currentShape);

        // Pequeños ajustes laterales: ayudan a girar cerca de paredes y pilas.
        int[] kicks = {0, -1, 1, -2, 2};
        for (int kick : kicks) {
            if (!checkCollision(currentX + kick, currentY, rotated)) {
                currentX += kick;
                currentShape = rotated;
                playSound("rotate");
                invalidate();
                return;
            }
        }
    }

    private int getGhostY() {
        int ghostY = currentY;
        while (!checkCollision(currentX, ghostY + 1, currentShape)) ghostY++;
        return ghostY;
    }

    private void moveLeft() {
        if (currentShape == null) return;
        if (!checkCollision(currentX - 1, currentY, currentShape)) currentX--;
        invalidate();
    }

    private void moveRight() {
        if (currentShape == null) return;
        if (!checkCollision(currentX + 1, currentY, currentShape)) currentX++;
        invalidate();
    }

    private void softDrop() {
        if (currentShape == null) return;
        if (!checkCollision(currentX, currentY + 1, currentShape)) {
            currentY++;
        } else {
            lockPiece();
        }
        invalidate();
    }

    private void hardDrop() {
        if (currentShape == null) return;
        int startY = currentY;
        while (!checkCollision(currentX, currentY + 1, currentShape)) currentY++;

        if (currentY > startY) {
            startTrail(startY);
            emitLandingSparks();
            startShake(blockSize * 0.12f, 0.14f);
        }
        lockPiece();
        invalidate();
    }

    // ------------------------------------------------------------------
    //  Efectos
    // ------------------------------------------------------------------

    private void resetEffects() {
        for (int i = 0; i < MAX_PARTICLES; i++) particles[i].active = false;
        popups.clear();
        Arrays.fill(rowFlags, false);
        Arrays.fill(rowSlide, 0f);
        for (int r = 0; r < ROWS; r++) Arrays.fill(cellFlash[r], 0f);
        flashActive = false;
        slideActive = false;
        trailLife = 0f;
        shakeTime = 0f;
        shakeMag = 0f;
        shakeX = 0f;
        shakeY = 0f;
        screenFlash = 0f;
        clearProgress = 0f;
    }

    private Particle obtainParticle() {
        for (int i = 0; i < MAX_PARTICLES; i++) {
            particleCursor = (particleCursor + 1) % MAX_PARTICLES;
            Particle p = particles[particleCursor];
            if (!p.active) return p;
        }
        // Todas ocupadas: se recicla la siguiente (la más antigua aprox.)
        particleCursor = (particleCursor + 1) % MAX_PARTICLES;
        return particles[particleCursor];
    }

    private void spawnParticle(float x, float y, float vx, float vy, float size,
                               int color, boolean square, float life,
                               float gravity, float drag) {
        Particle p = obtainParticle();
        p.active = true;
        p.x = x;
        p.y = y;
        p.vx = vx;
        p.vy = vy;
        p.size = size;
        p.color = color;
        p.square = square;
        p.life = life;
        p.maxLife = life;
        p.gravity = gravity;
        p.drag = drag;
        p.rot = random.nextFloat() * 360f;
        p.vrot = (random.nextFloat() - 0.5f) * 720f;
    }

    private void startShake(float magnitude, float duration) {
        float current = shakeDuration > 0f ? shakeMag * (shakeTime / shakeDuration) : 0f;
        if (magnitude >= current) {
            shakeMag = magnitude;
            shakeDuration = duration;
            shakeTime = duration;
        }
    }

    private void addPopup(String text, float x, float y, int color, float scale, float delay) {
        Popup pu = new Popup();
        pu.text = text;
        pu.x = x;
        pu.y = y;
        pu.color = color;
        pu.scale = scale;
        pu.age = -delay;
        pu.life = 1.1f;
        if (popups.size() >= 4) popups.remove(0);
        popups.add(pu);
    }

    private void startTrail(int startY) {
        trailX = currentX;
        trailStartY = startY;
        trailEndY = currentY;
        trailColor = colors[currentShapeIndex];
        trailCols = Math.min(4, currentShape[0].length);
        for (int c = 0; c < trailCols; c++) {
            trailTop[c] = -1;
            for (int r = 0; r < currentShape.length; r++) {
                if (currentShape[r][c] != 0) {
                    trailTop[c] = r;
                    break;
                }
            }
        }
        trailLife = TRAIL_TIME;
    }

    private void emitLandingSparks() {
        float bs = blockSize;
        int color = colors[currentShapeIndex];
        for (int c = 0; c < currentShape[0].length; c++) {
            int bottom = -1;
            for (int r = currentShape.length - 1; r >= 0; r--) {
                if (currentShape[r][c] != 0) {
                    bottom = r;
                    break;
                }
            }
            if (bottom < 0) continue;

            float cx = offsetX + (currentX + c + 0.5f) * bs;
            float cy = offsetY + (currentY + bottom + 1) * bs;
            for (int i = 0; i < 2; i++) {
                spawnParticle(cx, cy,
                        (random.nextFloat() - 0.5f) * bs * 7f,
                        -bs * (1f + random.nextFloat() * 3f),
                        bs * (0.05f + random.nextFloat() * 0.05f),
                        i == 0 ? Color.WHITE : color, false,
                        0.25f + random.nextFloat() * 0.25f,
                        bs * 25f, 1.2f);
            }
        }
    }

    /** Avanza todas las animaciones. Devuelve true si hay que seguir dibujando. */
    private boolean updateAnimations(float dt, long now) {
        boolean active = false;
        animTime += dt;

        if (clearing) {
            clearProgress = Math.min(1f, (now - clearStartNanos) / (CLEAR_DURATION_MS * 1000000f));
            active = true;
        }

        // Partículas
        float screenH = getHeight();
        for (int i = 0; i < MAX_PARTICLES; i++) {
            Particle p = particles[i];
            if (!p.active) continue;
            p.life -= dt;
            if (p.life <= 0f) {
                p.active = false;
                continue;
            }
            p.vy += p.gravity * dt;
            p.vx *= (1f - Math.min(1f, p.drag * dt));
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            p.rot += p.vrot * dt;
            if (p.y > screenH + 40f * density) {
                p.active = false;
                continue;
            }
            active = true;
        }

        // Destello al fijar la pieza
        if (flashActive) {
            boolean any = false;
            float dec = dt / FLASH_TIME;
            for (int r = 0; r < ROWS; r++) {
                for (int c = 0; c < COLS; c++) {
                    float f = cellFlash[r][c];
                    if (f > 0f) {
                        f -= dec;
                        if (f < 0f) f = 0f; else any = true;
                        cellFlash[r][c] = f;
                    }
                }
            }
            flashActive = any;
            if (any) active = true;
        }

        // Filas que caen suavemente tras limpiar líneas
        if (slideActive) {
            boolean any = false;
            float k = Math.min(1f, dt * 16f);
            for (int r = 0; r < ROWS; r++) {
                if (rowSlide[r] > 0f) {
                    rowSlide[r] *= (1f - k);
                    if (rowSlide[r] < 0.02f) rowSlide[r] = 0f; else any = true;
                }
            }
            slideActive = any;
            if (any) active = true;
        }

        // Estela de caída rápida
        if (trailLife > 0f) {
            trailLife -= dt;
            if (trailLife > 0f) active = true; else trailLife = 0f;
        }

        // Temblor
        if (shakeTime > 0f) {
            shakeTime -= dt;
            if (shakeTime > 0f) {
                float k = shakeTime / shakeDuration;
                shakeX = (random.nextFloat() - 0.5f) * 2f * shakeMag * k;
                shakeY = (random.nextFloat() - 0.5f) * 2f * shakeMag * k;
                active = true;
            } else {
                shakeTime = 0f;
                shakeMag = 0f;
                shakeX = 0f;
                shakeY = 0f;
            }
        }

        // Destello de pantalla
        if (screenFlash > 0f) {
            screenFlash -= dt * 2.2f;
            if (screenFlash <= 0f) screenFlash = 0f; else active = true;
        }

        // Popups
        for (int i = popups.size() - 1; i >= 0; i--) {
            Popup pu = popups.get(i);
            pu.age += dt;
            if (pu.age >= pu.life) popups.remove(i); else active = true;
        }

        // Marcador con cuenta progresiva
        if (displayScore < score) {
            displayScore += Math.max(1f, (score - displayScore) * Math.min(1f, dt * 9f));
            if (displayScore > score) displayScore = score;
            active = true;
        } else if (displayScore > score) {
            displayScore = score;
        }

        // Overlay (menú / pausa / game over)
        if (!isPlaying) overlayMode = isGameOver ? 2 : (started && isPaused ? 1 : 0);
        float target = isPlaying ? 0f : 1f;
        if (!isPlaying && overlayDelay > 0f) {
            overlayDelay -= dt;
            target = 0f;
            active = true;
        }
        if (overlayAlpha != target) {
            overlayAlpha += (target - overlayAlpha) * Math.min(1f, dt * 10f);
            if (Math.abs(target - overlayAlpha) < 0.01f) overlayAlpha = target;
            active = true;
        }
        if (overlayAlpha > 0f) active = true; // pulso del botón

        return active;
    }

    // ------------------------------------------------------------------
    //  Layout
    // ------------------------------------------------------------------

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;

        for (int i = 0; i < MAX_PARTICLES; i++) particles[i].active = false;
        computeLayout(w, h);
        buildStaticLayers(w, h);
    }

    private void computeLayout(int w, int h) {
        float margin = 10f * density;
        float gap = 8f * density;
        float frame = 4f * density;
        float areaBottom = h - margin;
        float areaTop;
        float availW;
        float hudH = 0f;
        landscape = w > h;

        if (landscape) {
            areaTop = margin;
            availW = w - 2f * (margin + gap + 110f * density) - 2f * frame;
        } else {
            hudH = clamp(h * 0.105f, 54f * density, 80f * density);
            areaTop = margin + hudH + gap;
            availW = w - 2f * margin - 2f * frame;
        }
        float availH = areaBottom - areaTop - 2f * frame;

        blockSize = Math.max(1, Math.min((int) (availW / COLS), (int) (availH / ROWS)));
        boardPixelWidth = blockSize * COLS;
        boardPixelHeight = blockSize * ROWS;
        offsetX = (w - boardPixelWidth) / 2;
        offsetY = (int) (areaTop + (areaBottom - areaTop - boardPixelHeight) / 2f);

        boardRect.set(offsetX - frame, offsetY - frame,
                offsetX + boardPixelWidth + frame, offsetY + boardPixelHeight + frame);

        if (landscape) {
            float sideW = Math.max(0f, Math.min(boardRect.left - margin - gap, 170f * density));
            float panelH = Math.min(78f * density, (boardRect.height() - gap) / 2f);
            float leftX = boardRect.left - gap - sideW;
            scoreRect.set(leftX, boardRect.top, leftX + sideW, boardRect.top + panelH);
            statsRect.set(leftX, scoreRect.bottom + gap, leftX + sideW, scoreRect.bottom + gap + panelH);
            float rightX = boardRect.right + gap;
            nextRect.set(rightX, boardRect.top, rightX + sideW, boardRect.top + panelH);
        } else {
            float avail = w - 2f * margin - 2f * gap;
            float wScore = avail * 0.40f;
            float wStats = avail * 0.28f;
            float top = margin;
            scoreRect.set(margin, top, margin + wScore, top + hudH);
            statsRect.set(scoreRect.right + gap, top, scoreRect.right + gap + wStats, top + hudH);
            nextRect.set(statsRect.right + gap, top, w - margin, top + hudH);
        }

        // Tarjeta del overlay, centrada sobre el tablero
        float cardW = Math.min(w - 2f * margin,
                Math.min(300f * density, Math.max(boardRect.width() * 0.94f, 230f * density)));
        float cardH = Math.min(h - 2f * margin, 176f * density);
        float cx = boardRect.centerX();
        float cy = clamp(boardRect.centerY(), margin + cardH / 2f, h - margin - cardH / 2f);
        cardRect.set(cx - cardW / 2f, cy - cardH / 2f, cx + cardW / 2f, cy + cardH / 2f);

        float cpad = 16f * density;
        btnRect.set(cardRect.left + cpad, cardRect.top + cardH * 0.60f,
                cardRect.right - cpad, cardRect.bottom - cardH * 0.12f);
        float bgap = 8f * density;
        btnLeft.set(btnRect.left, btnRect.top, btnRect.centerX() - bgap / 2f, btnRect.bottom);
        btnRight.set(btnRect.centerX() + bgap / 2f, btnRect.top, btnRect.right, btnRect.bottom);
    }

    /** Pre-renderiza fondo, paneles, marco del tablero, rejilla y sprites de bloques. */
    private void buildStaticLayers(int w, int h) {
        Bitmap bg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bg);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Fondo
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0f, 0f, w, h,
                new int[]{0xff111a35, 0xff070b17, 0xff100b22}, null, Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, w, h, p);
        p.setShader(null);

        // Líneas diagonales de ambiente
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, density));
        p.setColor(0x0c67d9ff);
        float step = 38f * density;
        for (float x = -h; x < w; x += step) {
            c.drawLine(x, 0f, x + h, h, p);
        }

        // Paneles del HUD
        float panelRadius = 9f * density;
        drawPanelBase(c, p, scoreRect, panelRadius);
        drawPanelBase(c, p, statsRect, panelRadius);
        drawPanelBase(c, p, nextRect, panelRadius);

        // Halo del marco del tablero (el blur sólo existe en este Bitmap, no por frame)
        float boardRadius = 8f * density;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5f * density);
        p.setColor(0x6624cfff);
        p.setMaskFilter(new BlurMaskFilter(7f * density, BlurMaskFilter.Blur.NORMAL));
        c.drawRoundRect(boardRect, boardRadius, boardRadius, p);
        p.setMaskFilter(null);

        // Fondo del pozo
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xff0a1020);
        c.drawRoundRect(boardRect, boardRadius, boardRadius, p);

        // Rejilla
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1f);
        p.setColor(0x1c8b9db5);
        for (int i = 0; i <= COLS; i++) {
            float x = offsetX + i * blockSize + 0.5f;
            c.drawLine(x, offsetY, x, offsetY + boardPixelHeight, p);
        }
        for (int j = 0; j <= ROWS; j++) {
            float y = offsetY + j * blockSize + 0.5f;
            c.drawLine(offsetX, y, offsetX + boardPixelWidth, y, p);
        }

        // Borde del marco
        p.setStrokeWidth(2f * density);
        p.setColor(0xff3d79a8);
        c.drawRoundRect(boardRect, boardRadius, boardRadius, p);

        Bitmap[] sprites = new Bitmap[colors.length];
        for (int i = 0; i < colors.length; i++) {
            sprites[i] = createBlockSprite(colors[i], blockSize);
        }

        spriteSrc.set(0, 0, blockSize, blockSize);
        blockSprites = sprites;
        backgroundBitmap = bg;
    }

    private void drawPanelBase(Canvas c, Paint p, RectF r, float radius) {
        if (r.width() <= 0f || r.height() <= 0f) return;
        p.setStyle(Paint.Style.FILL);
        p.setColor(COLOR_PANEL_FILL);
        c.drawRoundRect(r, radius, radius, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * density);
        p.setColor(COLOR_PANEL_BORDER);
        c.drawRoundRect(r, radius, radius, p);
    }

    private Bitmap createBlockSprite(int color, int size) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        float inset = Math.max(1f, size * 0.05f);
        float radius = size * 0.14f;
        RectF outer = new RectF(inset, inset, size - inset, size - inset);

        // Cuerpo con degradado
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(outer.left, outer.top, outer.right, outer.bottom,
                brighten(color, 1.25f), darken(color, 0.70f), Shader.TileMode.CLAMP));
        c.drawRoundRect(outer, radius, radius, p);

        // Cara interior (bisel)
        float bevel = Math.max(1f, size * 0.10f);
        RectF inner = new RectF(outer.left + bevel, outer.top + bevel,
                outer.right - bevel, outer.bottom - bevel);
        p.setShader(new LinearGradient(inner.left, inner.top, inner.left, inner.bottom,
                brighten(color, 1.12f), color, Shader.TileMode.CLAMP));
        c.drawRoundRect(inner, radius * 0.6f, radius * 0.6f, p);
        p.setShader(null);

        // Reflejo superior
        RectF shine = new RectF(inner.left + bevel * 0.3f, inner.top + bevel * 0.3f,
                inner.right - bevel * 0.3f, inner.top + inner.height() * 0.28f);
        p.setColor(0x44ffffff);
        c.drawRoundRect(shine, radius * 0.5f, radius * 0.5f, p);

        // Contorno
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, size * 0.045f));
        p.setColor(darken(color, 0.50f));
        c.drawRoundRect(outer, radius, radius, p);

        return bmp;
    }

    // ------------------------------------------------------------------
    //  Dibujo
    // ------------------------------------------------------------------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (backgroundBitmap == null || blockSprites == null) return;

        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? (1f / 60f) : (now - lastFrameNanos) / 1000000000f;
        lastFrameNanos = now;
        if (dt > 0.05f) dt = 0.05f;
        if (dt < 0f) dt = 0f;

        boolean animating = updateAnimations(dt, now);

        canvas.drawBitmap(backgroundBitmap, 0f, 0f, null);
        drawHud(canvas);

        canvas.save();
        canvas.translate(shakeX, shakeY);
        drawTrail(canvas);
        drawBoardBlocks(canvas);
        if (currentShape != null) {
            drawGhostPiece(canvas);
            drawCurrentPiece(canvas);
        }
        drawParticles(canvas);
        canvas.restore();

        drawScreenFlash(canvas);
        drawPopups(canvas);
        drawOverlay(canvas);

        if (animating) {
            postInvalidateOnAnimation();
        } else {
            lastFrameNanos = 0L;
        }
    }

    private void drawHud(Canvas canvas) {
        float pad = 9f * density;

        // PUNTOS
        float ph = scoreRect.height();
        float innerW = scoreRect.width() - 2f * pad;
        drawText(canvas, "PUNTOS", scoreRect.left + pad, scoreRect.top + ph * 0.25f,
                ph * 0.15f, COLOR_LABEL, Paint.Align.LEFT, innerW);
        drawText(canvas, String.valueOf((int) displayScore), scoreRect.left + pad,
                scoreRect.top + ph * 0.62f, ph * 0.31f, Color.WHITE, Paint.Align.LEFT, innerW);
        drawText(canvas, "R\u00c9CORD " + highScore, scoreRect.left + pad,
                scoreRect.top + ph * 0.89f, ph * 0.14f, COLOR_GOLD, Paint.Align.LEFT, innerW);

        // NIVEL / LINEAS
        float sh = statsRect.height();
        drawStatRow(canvas, statsRect, "NIVEL", String.valueOf(level), statsRect.top + sh * 0.36f);
        drawStatRow(canvas, statsRect, "L\u00cdNEAS", String.valueOf(lines), statsRect.top + sh * 0.76f);

        // SIGUIENTE
        float nh = nextRect.height();
        drawText(canvas, "SIGUIENTE", nextRect.centerX(), nextRect.top + nh * 0.27f,
                nh * 0.15f, COLOR_LABEL, Paint.Align.CENTER, nextRect.width() - 2f * pad);
        drawNextPreview(canvas);
    }

    private void drawStatRow(Canvas canvas, RectF panel, String label, String value, float centerY) {
        float pad = 9f * density;
        float ph = panel.height();
        float innerW = panel.width() - 2f * pad;
        drawText(canvas, label, panel.left + pad, centerY + ph * 0.05f,
                ph * 0.15f, COLOR_LABEL, Paint.Align.LEFT, innerW * 0.5f);
        drawText(canvas, value, panel.right - pad, centerY + ph * 0.08f,
                ph * 0.22f, COLOR_ACCENT, Paint.Align.RIGHT, innerW * 0.5f);
    }

    private void drawNextPreview(Canvas canvas) {
        if (!started) return;
        int[][] shape = shapes[nextShapeIndex];
        int rows = shape.length;
        int cols = shape[0].length;

        float top = nextRect.top + nextRect.height() * 0.34f;
        float areaH = nextRect.bottom - top - nextRect.height() * 0.10f;
        float areaW = nextRect.width() - 16f * density;
        // Tamaño estable (caja 4x2) para que el panel no "salte" entre piezas
        float unit = Math.min(Math.min(areaW / 4f, areaH / 2f), 30f * density);
        if (unit <= 0f) return;

        float startX = nextRect.centerX() - cols * unit / 2f;
        float startY = top + (areaH - rows * unit) / 2f;
        Bitmap sprite = blockSprites[nextShapeIndex];

        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (shape[r][c] != 0) {
                    tmpDst.set(startX + c * unit, startY + r * unit,
                            startX + (c + 1) * unit, startY + (r + 1) * unit);
                    canvas.drawBitmap(sprite, spriteSrc, tmpDst, bitmapPaint);
                }
            }
        }
    }

    private void drawBoardBlocks(Canvas canvas) {
        float bs = blockSize;

        for (int r = 0; r < ROWS; r++) {
            boolean rowClearing = clearing && rowFlags[r];
            float y = offsetY + r * bs - rowSlide[r] * bs;

            for (int c = 0; c < COLS; c++) {
                int idx = board[r][c];
                if (idx == 0) continue;
                float x = offsetX + c * bs;

                if (rowClearing) {
                    drawClearingBlock(canvas, x, y, idx - 1, c);
                    continue;
                }

                canvas.drawBitmap(blockSprites[idx - 1], x, y, null);

                float f = cellFlash[r][c];
                if (f > 0f) {
                    float ins = bs * 0.05f;
                    tmpRect.set(x + ins, y + ins, x + bs - ins, y + bs - ins);
                    canvas.drawRoundRect(tmpRect, bs * 0.14f, bs * 0.14f,
                            fill(scaleAlpha(Color.WHITE, f * 0.75f)));
                }
            }
        }

        if (clearing) drawClearBeams(canvas);
    }

    /** Bloque en una fila completa: blanqueo -> encogimiento desde el centro con giro. */
    private void drawClearingBlock(Canvas canvas, float x, float y, int spriteIdx, int col) {
        float bs = blockSize;
        float p = clearProgress;

        float dist = Math.abs((col + 0.5f) - COLS / 2f) / (COLS / 2f); // 0 centro .. 1 borde
        float start = 0.30f + dist * 0.22f;
        float t = (p - start) / 0.45f;
        float scale = 1f;
        if (t > 0f) scale = 1f - t * t;
        if (scale <= 0.02f) return;

        float whiten = Math.min(1f, p / 0.18f);
        float rot = t > 0f ? t * ((col & 1) == 0 ? 25f : -25f) : 0f;

        canvas.save();
        canvas.translate(x + bs / 2f, y + bs / 2f);
        canvas.scale(scale, scale);
        canvas.rotate(rot);
        canvas.drawBitmap(blockSprites[spriteIdx], -bs / 2f, -bs / 2f, null);
        float ins = bs * 0.05f;
        tmpRect.set(-bs / 2f + ins, -bs / 2f + ins, bs / 2f - ins, bs / 2f - ins);
        canvas.drawRoundRect(tmpRect, bs * 0.14f, bs * 0.14f,
                fill(scaleAlpha(Color.WHITE, whiten * 0.9f)));
        canvas.restore();
    }

    private void drawClearBeams(Canvas canvas) {
        float p = clearProgress;
        if (p >= 0.55f) return;
        float a = 1f - p / 0.55f;
        float bs = blockSize;

        for (int r = 0; r < ROWS; r++) {
            if (!rowFlags[r]) continue;
            float cy = offsetY + r * bs + bs / 2f;
            float hh = bs * (0.20f + 0.50f * a);
            tmpRect.set(offsetX, cy - hh, offsetX + boardPixelWidth, cy + hh);
            canvas.drawRoundRect(tmpRect, hh, hh, fill(scaleAlpha(0xffbff6ff, a * 0.55f)));
            float core = hh * 0.35f;
            tmpRect.set(offsetX, cy - core, offsetX + boardPixelWidth, cy + core);
            canvas.drawRoundRect(tmpRect, core, core, fill(scaleAlpha(Color.WHITE, a * 0.9f)));
        }
    }

    private void drawTrail(Canvas canvas) {
        if (trailLife <= 0f) return;
        float k = trailLife / TRAIL_TIME;
        float bs = blockSize;
        int bands = 5;

        for (int c = 0; c < trailCols; c++) {
            if (trailTop[c] < 0) continue;
            float x = offsetX + (trailX + c) * bs;
            float yStart = offsetY + (trailStartY + trailTop[c]) * bs;
            float yEnd = offsetY + (trailEndY + trailTop[c]) * bs;
            float bandH = (yEnd - yStart) / bands;
            for (int b = 0; b < bands; b++) {
                float a = k * (0.08f + 0.30f * (b + 1) / bands);
                canvas.drawRect(x + bs * 0.12f, yStart + bandH * b,
                        x + bs * 0.88f, yStart + bandH * (b + 1),
                        fill(scaleAlpha(trailColor, a)));
            }
        }
    }

    private void drawGhostPiece(Canvas canvas) {
        int ghostY = getGhostY();
        if (ghostY == currentY) return;

        float bs = blockSize;
        int color = colors[currentShapeIndex];
        int fillColor = (color & 0x00ffffff) | 0x22000000;
        int lineColor = (color & 0x00ffffff) | 0x99000000;
        float ins = bs * 0.08f;
        float sw = Math.max(1f, bs * 0.06f);

        for (int r = 0; r < currentShape.length; r++) {
            for (int c = 0; c < currentShape[r].length; c++) {
                if (currentShape[r][c] == 0) continue;
                float x = offsetX + (currentX + c) * bs;
                float y = offsetY + (ghostY + r) * bs;
                tmpRect.set(x + ins, y + ins, x + bs - ins, y + bs - ins);
                canvas.drawRoundRect(tmpRect, bs * 0.12f, bs * 0.12f, fill(fillColor));
                canvas.drawRoundRect(tmpRect, bs * 0.12f, bs * 0.12f, stroke(lineColor, sw));
            }
        }
    }

    private void drawCurrentPiece(Canvas canvas) {
        float bs = blockSize;
        Bitmap sprite = blockSprites[currentShapeIndex];
        int glow = (colors[currentShapeIndex] & 0x00ffffff) | 0x2e000000;
        float g = bs * 0.10f;

        // Primero todos los halos, luego todos los sprites (el halo no tapa a los vecinos)
        for (int r = 0; r < currentShape.length; r++) {
            for (int c = 0; c < currentShape[r].length; c++) {
                if (currentShape[r][c] == 0) continue;
                float x = offsetX + (currentX + c) * bs;
                float y = offsetY + (currentY + r) * bs;
                tmpRect.set(x - g, y - g, x + bs + g, y + bs + g);
                canvas.drawRoundRect(tmpRect, bs * 0.25f, bs * 0.25f, fill(glow));
            }
        }
        for (int r = 0; r < currentShape.length; r++) {
            for (int c = 0; c < currentShape[r].length; c++) {
                if (currentShape[r][c] == 0) continue;
                canvas.drawBitmap(sprite,
                        offsetX + (currentX + c) * bs,
                        offsetY + (currentY + r) * bs, null);
            }
        }
    }

    private void drawParticles(Canvas canvas) {
        for (int i = 0; i < MAX_PARTICLES; i++) {
            Particle p = particles[i];
            if (!p.active) continue;

            float t = p.life / p.maxLife; // 1 -> 0
            float alpha = Math.min(1f, t * 1.8f);
            float s = p.size * (0.4f + 0.6f * t);
            int color = scaleAlpha(p.color, alpha);

            if (p.square) {
                canvas.save();
                canvas.translate(p.x, p.y);
                canvas.rotate(p.rot);
                canvas.drawRect(-s, -s, s, s, fill(color));
                canvas.restore();
            } else {
                canvas.drawCircle(p.x, p.y, s, fill(color));
            }
        }
    }

    private void drawScreenFlash(Canvas canvas) {
        if (screenFlash <= 0f) return;
        canvas.drawRect(0f, 0f, getWidth(), getHeight(),
                fill(scaleAlpha(screenFlashColor, screenFlash)));
    }

    private void drawPopups(Canvas canvas) {
        float maxW = boardPixelWidth * 0.95f;
        float off = Math.max(1f, density * 1.5f);

        for (int i = 0; i < popups.size(); i++) {
            Popup pu = popups.get(i);
            if (pu.age < 0f) continue;

            float t = pu.age / pu.life;
            float ease = 1f - (1f - t) * (1f - t);
            float y = pu.y - blockSize * 1.6f * ease;

            float pop;
            if (t < 0.15f) pop = 0.6f + 0.55f * (t / 0.15f);
            else if (t < 0.30f) pop = 1.15f - 0.15f * ((t - 0.15f) / 0.15f);
            else pop = 1f;

            float alpha = t < 0.65f ? 1f : 1f - (t - 0.65f) / 0.35f;
            float size = blockSize * pu.scale * pop;

            drawText(canvas, pu.text, pu.x + off, y + off, size,
                    scaleAlpha(0xff000000, alpha * 0.7f), Paint.Align.CENTER, maxW);
            drawText(canvas, pu.text, pu.x, y, size,
                    scaleAlpha(pu.color, alpha), Paint.Align.CENTER, maxW);
        }
    }

    private void drawOverlay(Canvas canvas) {
        float a = overlayAlpha;
        if (a <= 0.01f) return;

        canvas.drawRect(0f, 0f, getWidth(), getHeight(), fill(scaleAlpha(0xc8000000, a)));

        float s = 0.92f + 0.08f * a;
        canvas.save();
        canvas.scale(s, s, cardRect.centerX(), cardRect.centerY());

        boolean over = overlayMode == 2;
        float radius = 16f * density;
        canvas.drawRoundRect(cardRect, radius, radius, fill(scaleAlpha(0xf2111a2b, a)));
        canvas.drawRoundRect(cardRect, radius, radius,
                stroke(scaleAlpha(over ? 0xffe83e65 : 0xff2f6f9c, a), 2f * density));

        float cw = cardRect.width() - 32f * density;
        float ch = cardRect.height();
        float cx = cardRect.centerX();

        String title;
        int titleColor;
        int glowColor;
        if (over) {
            title = "GAME OVER";
            titleColor = COLOR_DANGER;
            glowColor = 0xffff1745;
        } else if (overlayMode == 1) {
            title = "PAUSA";
            titleColor = COLOR_ACCENT;
            glowColor = 0xff168cff;
        } else {
            title = "TETRIS";
            titleColor = COLOR_ACCENT;
            glowColor = 0xff168cff;
        }
        drawGlowText(canvas, title, cx, cardRect.top + ch * 0.26f,
                30f * density, titleColor, glowColor, cw, a);

        float lineSize = 12f * density;
        if (overlayMode == 0) {
            drawText(canvas, "DESLIZA: MOVER   TOCA: GIRAR", cx, cardRect.top + ch * 0.40f,
                    lineSize, scaleAlpha(COLOR_LABEL, a), Paint.Align.CENTER, cw);
            if (highScore > 0) {
                drawText(canvas, "R\u00c9CORD: " + highScore, cx, cardRect.top + ch * 0.52f,
                        lineSize, scaleAlpha(COLOR_GOLD, a), Paint.Align.CENTER, cw);
            }
        } else {
            drawText(canvas, "PUNTUACI\u00d3N: " + score, cx, cardRect.top + ch * 0.40f,
                    15f * density, scaleAlpha(Color.WHITE, a), Paint.Align.CENTER, cw);
            boolean newRecord = over && score > 0 && score > recordAtStart;
            String recordText = newRecord ? "\u00a1NUEVO R\u00c9CORD!" : "R\u00c9CORD: " + highScore;
            drawText(canvas, recordText, cx, cardRect.top + ch * 0.52f, lineSize,
                    scaleAlpha(newRecord ? COLOR_GOLD : COLOR_LABEL, a),
                    Paint.Align.CENTER, cw);
        }

        // Botones (el principal pulsa suavemente)
        float pulse = 1f + 0.025f * (float) Math.sin(animTime * 5f);
        if (overlayMode == 1) {
            drawOverlayButton(canvas, btnLeft, "CONTINUAR", 0xff20c8e8, 0xffa5f5ff, a, pulse);
            drawOverlayButton(canvas, btnRight, "REINICIAR", 0xff2a3f5f, 0xff6f8fb5, a, 1f);
        } else {
            drawOverlayButton(canvas, btnRect, over ? "JUGAR DE NUEVO" : "TOCAR PARA JUGAR",
                    over ? 0xffe83e65 : 0xff20c8e8, 0xffa5f5ff, a, pulse);
        }

        canvas.restore();
    }

    private void drawOverlayButton(Canvas canvas, RectF rect, String label,
                                   int fillColor, int borderColor, float a, float pulse) {
        canvas.save();
        canvas.scale(pulse, pulse, rect.centerX(), rect.centerY());
        float br = 12f * density;
        canvas.drawRoundRect(rect, br, br, fill(scaleAlpha(fillColor, a)));
        canvas.drawRoundRect(rect, br, br, stroke(scaleAlpha(borderColor, a), 2f * density));
        float size = 15f * density;
        drawText(canvas, label, rect.centerX(), rect.centerY() + size * 0.35f, size,
                scaleAlpha(Color.WHITE, a), Paint.Align.CENTER, rect.width() - 16f * density);
        canvas.restore();
    }

    // ------------------------------------------------------------------
    //  Helpers de dibujo (siempre dejan la Paint en un estado conocido)
    // ------------------------------------------------------------------

    private Paint fill(int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(color);
        return paint;
    }

    private Paint stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setShader(null);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        return paint;
    }

    private void drawText(Canvas canvas, String text, float x, float y, float size,
                          int color, Paint.Align align, float maxWidth) {
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setTextAlign(align);
        textPaint.setTextSize(size);
        if (maxWidth > 0f) {
            float w = textPaint.measureText(text);
            if (w > maxWidth) textPaint.setTextSize(size * maxWidth / w);
        }
        textPaint.setColor(color);
        canvas.drawText(text, x, y, textPaint);
    }

    /** Texto con resplandor hecho con trazos translúcidos (sin setShadowLayer, apto para GPU). */
    private void drawGlowText(Canvas canvas, String text, float x, float y, float size,
                              int color, int glow, float maxWidth, float alpha) {
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(size);
        if (maxWidth > 0f) {
            float w = textPaint.measureText(text);
            if (w > maxWidth) {
                size = size * maxWidth / w;
                textPaint.setTextSize(size);
            }
        }
        textPaint.setStyle(Paint.Style.STROKE);
        textPaint.setStrokeWidth(size * 0.34f);
        textPaint.setColor(scaleAlpha(glow, 0.14f * alpha));
        canvas.drawText(text, x, y, textPaint);
        textPaint.setStrokeWidth(size * 0.17f);
        textPaint.setColor(scaleAlpha(glow, 0.28f * alpha));
        canvas.drawText(text, x, y, textPaint);
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setColor(scaleAlpha(color, alpha));
        canvas.drawText(text, x, y, textPaint);
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static int scaleAlpha(int color, float factor) {
        int a = Math.round(Color.alpha(color) * clamp(factor, 0f, 1f));
        return (color & 0x00ffffff) | (a << 24);
    }

    private static int brighten(int color, float factor) {
        int r = Math.min(255, (int) (Color.red(color) * factor));
        int g = Math.min(255, (int) (Color.green(color) * factor));
        int b = Math.min(255, (int) (Color.blue(color) * factor));
        return Color.rgb(r, g, b);
    }

    private static int darken(int color, float factor) {
        int r = Math.max(0, (int) (Color.red(color) * factor));
        int g = Math.max(0, (int) (Color.green(color) * factor));
        int b = Math.max(0, (int) (Color.blue(color) * factor));
        return Color.rgb(r, g, b);
    }

    // ------------------------------------------------------------------
    //  Entrada
    // ------------------------------------------------------------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        float slop = 22f * density;

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchX = x;
                touchY = y;
                touchStartTime = SystemClock.uptimeMillis();
                // Los botones sólo responden cuando el overlay ya es visible
                pressedButton = buttonAt(x, y);
                return true;

            case MotionEvent.ACTION_UP:
                if (!isPlaying) {
                    int released = buttonAt(x, y);
                    if (pressedButton != 0 && released == pressedButton) onButtonPressed(released);
                    pressedButton = 0;
                    return true;
                }
                if (currentShape == null) return true;

                float dx = x - touchX;
                float dy = y - touchY;
                float adx = Math.abs(dx);
                float ady = Math.abs(dy);
                long duration = SystemClock.uptimeMillis() - touchStartTime;

                if (adx > ady && adx > slop) {
                    if (dx > 0) moveRight();
                    else moveLeft();
                } else if (dy > slop) {
                    if (duration < 350) hardDrop();
                    else softDrop();
                } else if (dy < -slop) {
                    rotatePiece();
                } else {
                    // Toque rápido: rotar. Toque prolongado: caída suave.
                    if (duration > 450) softDrop();
                    else rotatePiece();
                }
                invalidate();
                return true;

            case MotionEvent.ACTION_CANCEL:
                pressedButton = 0;
                return true;

            default:
                return true;
        }
    }

    private boolean isPausedMenu() {
        return started && isPaused && !isGameOver;
    }

    /** 0 = ninguno, 1 = botón principal, 2 = botón secundario (REINICIAR en pausa). */
    private int buttonAt(float x, float y) {
        if (isPlaying || overlayAlpha <= 0.6f) return 0;
        if (isPausedMenu()) {
            if (btnLeft.contains(x, y)) return 1;
            if (btnRight.contains(x, y)) return 2;
            return 0;
        }
        return btnRect.contains(x, y) ? 1 : 0;
    }

    private void onButtonPressed(int button) {
        if (button == 2) {
            startGame();
        } else if (!started || isGameOver) {
            startGame();
        } else if (isPaused) {
            resumeGame();
        }
    }

    // ------------------------------------------------------------------
    //  Ciclo de vida
    // ------------------------------------------------------------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (clearing) gameHandler.post(finishClearRunnable);
        if (isPlaying) {
            gameHandler.removeCallbacks(gameLoop);
            gameHandler.postDelayed(gameLoop, dropInterval);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        gameHandler.removeCallbacks(gameLoop);
        gameHandler.removeCallbacks(finishClearRunnable);
        super.onDetachedFromWindow();
    }

    // ------------------------------------------------------------------
    //  Tipos auxiliares
    // ------------------------------------------------------------------

    private static class Particle {
        boolean active;
        boolean square;
        float x, y, vx, vy;
        float size, rot, vrot;
        float life, maxLife;
        float gravity, drag;
        int color;
    }

    private static class Popup {
        String text;
        float x, y;
        float age, life;
        float scale;
        int color;
    }
}
