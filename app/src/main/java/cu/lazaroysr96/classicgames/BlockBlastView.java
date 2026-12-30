package cu.lazaroysr96.classicgames;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Block Blast arcade edition v2.
 *
 * - UI: HUD (puntos / récord / monedas), bandeja con piezas grandes, la pieza arrastrada y su
 *   fantasma coinciden exactamente, y se resaltan las líneas que se van a completar.
 * - Récord y economía persistentes (BlockBlastStore).
 * - Potenciadores (BlockBlastItem): martillo, bomba, dinamita y barajar. Se compran en la tienda
 *   con monedas o se ganan con combinaciones especiales (ver awardSpecialRewards()).
 * - Si no hay movimientos pero el jugador tiene potenciadores, la partida NO termina: queda en
 *   estado "atascado" para que pueda usarlos (o terminar a mano).
 *
 * Conserva TetrisListener y AudioSynthesizer.
 *
 * Hilos: el estado se muta en el hilo de UI (touch) y se dibuja en el hilo de juego; ambos
 * toman {@link #lock}. Los eventos hacia el listener se emiten fuera del lock.
 */
public class BlockBlastView extends SurfaceView implements Runnable, SurfaceHolder.Callback {

    private static final String TAG = "BlockBlast";

    private static final int COLS = 10;
    private static final int ROWS = 10;

    // ---------------------------------------------------------------- balance y jugabilidad
    /** Celdas que la pieza arrastrada queda por encima del dedo (para que no la tape). */
    private static final float DRAG_LIFT = 1.15f;
    /** Igual, para apuntar martillo/bomba/dinamita. */
    private static final float TARGET_LIFT = 1.0f;
    private static final int COINS_PER_LINE = 2;
    /** Bono al terminar: monedas por cada 100 puntos. */
    private static final int COINS_PER_100_POINTS = 1;
    private static final int PERFECT_CLEAR_COINS = 50;
    private static final int PERFECT_CLEAR_POINTS = 500;
    /** El combo sobrevive hasta este número de colocaciones seguidas sin limpiar nada. */
    private static final int COMBO_GRACE_MOVES = 3;
    private static final int SHAPE_MAX_TRIES = 40;
    private static final long BANNER_MS = 1900;
    private static final int MAX_PARTICLES = 700;
    /** Peso de aparición según nº de bloques de la pieza (índice = bloques). */
    private static final int[] WEIGHT_BY_BLOCKS = {0, 2, 6, 8, 9, 7, 5, 3, 2, 2};

    // ---------------------------------------------------------------- hilo y estado general
    private Thread gameThread;
    private volatile boolean gameRunning = false;
    private boolean hasGame = false;
    private boolean isPlaying = false;     // partida en curso (false al perder)
    private boolean isGameOver = false;
    private boolean drawErrorLogged = false;

    private final Object lock = new Object();
    private TetrisListener listener;
    private final AudioSynthesizer synth;
    private final BlockBlastStore store;
    private final BlockBlastItem[] items = BlockBlastItem.values();

    // eventos pendientes (se emiten fuera del lock)
    private boolean scoreDirty;
    private boolean gameOverPending;
    private boolean restartPending;

    // ---------------------------------------------------------------- tablero y piezas
    private final int[][] board = new int[ROWS][COLS];

    // Variantes: clásicos, barras, esquinas, diagonales, cruces y formas grandes.
    private final int[][][] possibleShapes = {
            {{1}},                                        // 1
            {{1, 1}},                                     // 2 horizontal
            {{1}, {1}},                                   // 2 vertical
            {{1, 1, 1}},                                  // 3 horizontal
            {{1}, {1}, {1}},                              // 3 vertical
            {{1, 1, 1, 1}},                               // 4 horizontal
            {{1}, {1}, {1}, {1}},                         // 4 vertical
            {{1, 1, 1, 1, 1}},                            // 5 horizontal
            {{1}, {1}, {1}, {1}, {1}},                    // 5 vertical
            {{1, 1}, {1, 1}},                             // cuadrado 2x2
            {{1, 1, 1}, {1, 1, 1}},                       // rectángulo 3x2
            {{1, 1, 1}, {1, 1, 1}, {1, 1, 1}},            // cuadrado 3x3
            {{1, 0}, {1, 0}, {1, 1}},                     // L
            {{0, 1}, {0, 1}, {1, 1}},                     // L invertida
            {{1, 1}, {1, 0}, {1, 0}},                     // J
            {{1, 1}, {0, 1}, {0, 1}},                     // J invertida
            {{1, 1, 1}, {0, 1, 0}},                       // T
            {{0, 1, 0}, {1, 1, 1}},                       // T invertida
            {{1, 0, 1}, {1, 1, 1}},                       // U
            {{1, 1, 1}, {1, 0, 1}},                       // U invertida
            {{1, 1, 0}, {0, 1, 1}},                       // zigzag
            {{0, 1, 1}, {1, 1, 0}},                       // zigzag inverso
            {{1, 0}, {0, 1}},                             // diagonal
            {{0, 1}, {1, 0}},                             // diagonal inversa
            {{1, 1, 1}, {1, 0, 0}},                       // escalón
            {{1, 0, 0}, {1, 1, 1}},                       // escalón inverso
            {{1, 1, 1}, {0, 0, 1}},                       // esquina
            {{1, 0, 0}, {1, 1, 1}, {0, 0, 1}},            // forma irregular
            {{0, 1, 0}, {1, 1, 1}, {0, 1, 0}},            // cruz
            {{1, 1, 1, 1}, {1, 0, 0, 0}},                 // brazo
            {{1, 1, 1}, {1, 0, 1}, {1, 1, 1}}             // marco
    };
    private final int[] shapeWeights = new int[possibleShapes.length];
    private int totalShapeWeight;

    private final int[] shapeColors = {
            0xffff5577, 0xff42e8a4, 0xff48a9ff, 0xffffd84a,
            0xffbd66ff, 0xff35e6e9, 0xffff974d, 0xff77e85d,
            0xfff36ad7, 0xff658bff, 0xffff7863, 0xff6ce1ff
    };

    private static final class Piece {
        final int[][] shape;
        final int color;
        boolean available = true;

        Piece(int[][] shape, int color) {
            this.shape = shape;
            this.color = color;
        }

        int rows() {
            return shape.length;
        }

        int cols() {
            return shape[0].length;
        }
    }

    private final Piece[] dockPieces = new Piece[3];
    private Piece selectedCard;
    private int selectedCardIndex = -1;

    // ---------------------------------------------------------------- partida
    private int score;
    private int combo;
    private int movesSinceClear;
    private int bestCombo;
    private int moves;
    private int runCoins;
    private int lastBonus;
    private boolean newRecord;
    private boolean stuck;

    // cache del store (se refresca con syncStore())
    private int bestScore;
    private int bestAtStart;
    private int coins;
    private final int[] itemCounts = new int[BlockBlastItem.values().length];
    private final long[] itemFlashUntil = new long[BlockBlastItem.values().length];

    // ---------------------------------------------------------------- interacción
    private float touchX, touchY;
    private float downX, downY;
    private float dragX, dragY;
    private boolean validPreview;
    private int previewRow = -1;
    private int previewCol = -1;
    private final boolean[] previewFullRows = new boolean[ROWS];
    private final boolean[] previewFullCols = new boolean[COLS];

    private BlockBlastItem armedItem;
    private boolean targeting;
    private boolean targetValid;
    private int targetRow = -1;
    private int targetCol = -1;
    private final boolean[][] targetMask = new boolean[ROWS][COLS];

    private boolean shopOpen;
    private String shopMessage;
    private int shopMessageColor;
    private long shopMessageUntil;

    // ---------------------------------------------------------------- efectos
    private final List<Particle> particles = new ArrayList<Particle>();
    private final List<FloatText> floatTexts = new ArrayList<FloatText>();
    private final Random random = new Random();
    private String bannerTitle;
    private String bannerSub = "";
    private int bannerColor;
    private long bannerStart;
    private long bannerUntil;

    // ---------------------------------------------------------------- pinceles / cache
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint();
    private final Paint ghostPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint dimPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint faintPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Path iconPath = new Path();
    private final RectF tmpRect = new RectF();
    private final RectF tmpRect2 = new RectF();
    private int iconAlpha = 255;
    private final Map<Long, Bitmap> blockCache = new HashMap<Long, Bitmap>();

    // ---------------------------------------------------------------- layout
    private int vw, vh;
    private int cellSize;
    private int boardLeft;
    private int boardTop;
    private int boardPixelSize;
    private float hudTitleY, hudLabelY, hudValueY;

    private final RectF boardRect = new RectF();
    private final RectF dockRect = new RectF();
    private final RectF[] dockSlots = new RectF[3];
    private final RectF[] itemRects = new RectF[BlockBlastItem.values().length];
    private final RectF shopBtnRect = new RectF();
    private final RectF giveUpRect = new RectF();
    private final RectF gameOverPanel = new RectF();
    private final RectF restartRect = new RectF();
    private final RectF goShopRect = new RectF();
    private final RectF shopPanel = new RectF();
    private final RectF shopCloseRect = new RectF();
    private final RectF[] shopRowRects = new RectF[BlockBlastItem.values().length];
    private final RectF[] shopBuyRects = new RectF[BlockBlastItem.values().length];

    // ================================================================ efectos (clases)

    private class Particle {
        float x, y, vx, vy, size;
        int color;
        int alpha = 255;
        int life = 30;

        Particle(float x, float y, int color) {
            this.x = x;
            this.y = y;
            this.color = color;
            size = 2 + random.nextFloat() * Math.max(3, cellSize * 0.12f);
            vx = (random.nextFloat() - 0.5f) * Math.max(4, cellSize * 0.35f);
            vy = (random.nextFloat() - 0.5f) * Math.max(4, cellSize * 0.35f) - 2;
        }

        void update() {
            x += vx;
            y += vy;
            vy += 0.18f;
            life--;
            alpha = Math.max(0, life * 255 / 30);
            size *= 0.97f;
        }
    }

    private static final class FloatText {
        final String text;
        final int color;
        final float size;
        float x, y;
        int life = 55;

        FloatText(String text, float x, float y, int color, float size) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.color = color;
            this.size = size;
        }
    }

    // ================================================================ ciclo de vida

    public BlockBlastView(Context context) {
        super(context);
        getHolder().addCallback(this);
        setFocusable(true);

        store = new BlockBlastStore(context);
        store.grantStarterPackOnce();
        syncStore();

        synth = new AudioSynthesizer();
        synth.start();

        textPaint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.CENTER);

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1.2f);
        gridPaint.setColor(0x263e6a8c);

        iconPaint.setStrokeCap(Paint.Cap.ROUND);
        iconPaint.setStrokeJoin(Paint.Join.ROUND);

        ghostPaint.setAlpha(150);
        dimPaint.setAlpha(100);
        faintPaint.setAlpha(55);

        for (int i = 0; i < dockSlots.length; i++) dockSlots[i] = new RectF();
        for (int i = 0; i < itemRects.length; i++) {
            itemRects[i] = new RectF();
            shopRowRects[i] = new RectF();
            shopBuyRects[i] = new RectF();
        }
        initShapeWeights();
    }

    public void setTetrisListener(TetrisListener listener) {
        this.listener = listener;
    }

    public int getBestScore() {
        return bestScore;
    }

    public int getCoins() {
        return coins;
    }

    /** Empieza una partida nueva (reinicia tablero y puntos; el récord y las monedas se conservan). */
    public void startGame() {
        stopThread();
        synchronized (lock) {
            for (int r = 0; r < ROWS; r++) Arrays.fill(board[r], 0);
            score = 0;
            combo = 0;
            movesSinceClear = 0;
            bestCombo = 0;
            moves = 0;
            runCoins = 0;
            lastBonus = 0;
            newRecord = false;
            particles.clear();
            floatTexts.clear();
            bannerTitle = null;
            cancelInteraction();
            armedItem = null;
            stuck = false;
            shopOpen = false;
            isGameOver = false;
            isPlaying = true;
            hasGame = true;
            scoreDirty = false;
            gameOverPending = false;
            restartPending = false;
            syncStore();
            bestAtStart = store.getBestScore();
            generateNewDockPieces();
            saveProgress();
        }
        if (listener != null) {
            listener.onGameStart();
            listener.onScoreChanged(0);
        }
        startLoop();
    }

    /**
     * Punto de entrada recomendado desde la Activity: continúa la partida guardada si existe
     * (aunque el proceso haya muerto) y, si no, empieza una nueva.
     */
    public void startOrRestoreGame() {
        if (!restoreGame()) startGame();
    }

    /**
     * Restaura la partida guardada.
     * @return false si no había partida guardada o estaba corrupta (en ese caso se descarta).
     */
    public boolean restoreGame() {
        String data = store.loadSavedGame();
        if (data == null) return false;
        stopThread();
        boolean restored;
        synchronized (lock) {
            restored = applySavedGame(data);
            if (restored) {
                particles.clear();
                floatTexts.clear();
                bannerTitle = null;
                cancelInteraction();
                clearTarget();
                armedItem = null;
                shopOpen = false;
                isGameOver = false;
                isPlaying = true;
                hasGame = true;
                newRecord = false;
                lastBonus = 0;
                restartPending = false;
                gameOverPending = false;
                scoreDirty = true;
                syncStore();
                evaluateState();
            } else {
                store.clearSavedGame();
            }
        }
        if (!restored) return false;
        if (listener != null) listener.onGameStart();
        dispatchEvents();
        startLoop();
        return true;
    }

    /** Para onBackPressed(): cierra la tienda o cancela el potenciador armado. @return true si lo consumió. */
    public boolean handleBack() {
        synchronized (lock) {
            if (shopOpen) {
                shopOpen = false;
                return true;
            }
            if (armedItem != null) {
                armedItem = null;
                targeting = false;
                clearTarget();
                return true;
            }
            return false;
        }
    }

    /** Detiene el hilo de dibujo y guarda el récord. El estado de la partida se conserva. */
    public void pauseGame() {
        stopThread();
        synchronized (lock) {
            cancelInteraction();
            if (hasGame) {
                store.submitScore(score);
                saveProgress();
            }
        }
    }

    /** Reanuda el dibujo sin reiniciar la partida (llamar desde onResume si se quiere conservar). */
    public void resumeGame() {
        if (hasGame) startLoop();
    }

    private void startLoop() {
        if (gameThread != null && gameThread.isAlive() && gameRunning) return;
        gameRunning = true;
        gameThread = new Thread(this, "BlockBlastLoop");
        gameThread.start();
    }

    private void stopThread() {
        gameRunning = false;
        Thread old = gameThread;
        gameThread = null;
        if (old != null && old != Thread.currentThread()) {
            old.interrupt();
            try {
                old.join(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void cancelInteraction() {
        selectedCard = null;
        selectedCardIndex = -1;
        validPreview = false;
        targeting = false;
    }

    // ================================================================ piezas

    private void initShapeWeights() {
        totalShapeWeight = 0;
        for (int i = 0; i < possibleShapes.length; i++) {
            int blocks = countBlocks(possibleShapes[i]);
            int w = WEIGHT_BY_BLOCKS[Math.min(blocks, WEIGHT_BY_BLOCKS.length - 1)];
            shapeWeights[i] = w;
            totalShapeWeight += w;
        }
    }

    private int[][] pickShape() {
        int roll = random.nextInt(totalShapeWeight);
        for (int i = 0; i < possibleShapes.length; i++) {
            roll -= shapeWeights[i];
            if (roll < 0) return possibleShapes[i];
        }
        return possibleShapes[0];
    }

    /**
     * Genera 3 piezas nuevas. Reintenta hasta que al menos una quepa en el tablero actual
     * (si ninguna combinación cabe tras SHAPE_MAX_TRIES intentos, la derrota es legítima).
     */
    private void generateNewDockPieces() {
        Piece[] candidate = new Piece[3];
        for (int attempt = 0; attempt < SHAPE_MAX_TRIES; attempt++) {
            boolean anyFits = false;
            for (int i = 0; i < 3; i++) {
                candidate[i] = new Piece(pickShape(), shapeColors[random.nextInt(shapeColors.length)]);
                if (!anyFits && canFitAnywhere(candidate[i].shape)) anyFits = true;
            }
            if (anyFits) break;
        }
        for (int i = 0; i < 3; i++) dockPieces[i] = candidate[i];
    }

    private boolean allDockPiecesUsed() {
        for (Piece piece : dockPieces) {
            if (piece != null && piece.available) return false;
        }
        return true;
    }

    private boolean anyPieceFits() {
        for (Piece piece : dockPieces) {
            if (piece != null && piece.available && canFitAnywhere(piece.shape)) return true;
        }
        return false;
    }

    private boolean canFitAnywhere(int[][] shape) {
        for (int r = 0; r <= ROWS - shape.length; r++) {
            for (int c = 0; c <= COLS - shape[0].length; c++) {
                if (canPlacePiece(shape, r, c)) return true;
            }
        }
        return false;
    }

    private boolean canPlacePiece(int[][] shape, int startRow, int startCol) {
        for (int r = 0; r < shape.length; r++) {
            for (int c = 0; c < shape[r].length; c++) {
                if (shape[r][c] == 0) continue;
                int tr = startRow + r;
                int tc = startCol + c;
                if (tr < 0 || tr >= ROWS || tc < 0 || tc >= COLS) return false;
                if (board[tr][tc] != 0) return false;
            }
        }
        return true;
    }

    private int countBlocks(int[][] shape) {
        int count = 0;
        for (int[] row : shape) {
            for (int value : row) if (value != 0) count++;
        }
        return count;
    }

    private boolean isBoardEmpty() {
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                if (board[r][c] != 0) return false;
            }
        }
        return true;
    }

    // ================================================================ estado de la partida

    /** Tras cada jugada o uso de potenciador: repone la bandeja y decide si hay derrota. */
    private void evaluateState() {
        if (!isPlaying) return;
        if (allDockPiecesUsed()) generateNewDockPieces();
        if (anyPieceFits()) {
            stuck = false;
            return;
        }
        if (totalItems() > 0) {
            // Sin movimientos, pero el jugador aún puede salvarse con un potenciador.
            if (!stuck) {
                stuck = true;
                playSound(300, 160, 220, 0.3);
            }
            return;
        }
        endGame();
    }

    private int totalItems() {
        int total = 0;
        for (int count : itemCounts) total += count;
        return total;
    }

    private void endGame() {
        if (isGameOver) return;
        isPlaying = false;
        isGameOver = true;
        stuck = false;
        armedItem = null;
        cancelInteraction();

        lastBonus = (score / 100) * COINS_PER_100_POINTS;
        if (lastBonus > 0) {
            store.addCoins(lastBonus);
            runCoins += lastBonus;
        }
        newRecord = score > bestAtStart && score > 0;
        store.submitScore(score);
        store.clearSavedGame();   // una partida terminada no se restaura
        syncStore();

        playSound(300, 100, 500, 0.5);
        gameOverPending = true;
    }

    private void addScore(int points) {
        if (points <= 0) return;
        score += points;
        bestScore = Math.max(bestScore, score);
        scoreDirty = true;
    }

    private void addCoins(int amount) {
        if (amount <= 0) return;
        store.addCoins(amount);
        runCoins += amount;
        syncStore();
    }

    private void giveItem(BlockBlastItem item, int amount) {
        store.addItem(item, amount);
        syncStore();
        itemFlashUntil[item.ordinal()] = SystemClock.elapsedRealtime() + 1400;
    }

    private void syncStore() {
        coins = store.getCoins();
        bestScore = Math.max(store.getBestScore(), score);
        for (int i = 0; i < items.length; i++) itemCounts[i] = store.getItemCount(items[i]);
    }

    /** Emite al listener los eventos acumulados. Siempre se llama fuera del lock. */
    private void dispatchEvents() {
        int s;
        boolean sd;
        boolean go;
        synchronized (lock) {
            s = score;
            sd = scoreDirty;
            go = gameOverPending;
            scoreDirty = false;
            gameOverPending = false;
        }
        if (listener == null) return;
        if (sd) listener.onScoreChanged(s);
        if (go) listener.onGameOver(s);
    }

    // ================================================================ jugada

    private void onPiecePlaced(Piece piece, int row, int col) {
        for (int r = 0; r < piece.rows(); r++) {
            for (int c = 0; c < piece.cols(); c++) {
                if (piece.shape[r][c] == 1) board[row + r][col + c] = piece.color;
            }
        }
        piece.available = false;
        moves++;
        addScore(countBlocks(piece.shape) * 10);
        spawnPlacementParticles(piece, row, col);
        playSound(420, 820, 90, 0.28);

        clearCompletedLines();
        evaluateState();
        saveProgress();
    }

    private void spawnPlacementParticles(Piece piece, int row, int col) {
        for (int r = 0; r < piece.rows(); r++) {
            for (int c = 0; c < piece.cols(); c++) {
                if (piece.shape[r][c] == 1) {
                    float px = boardLeft + (col + c + 0.5f) * cellSize;
                    float py = boardTop + (row + r + 0.5f) * cellSize;
                    spawnBurst(px, py, piece.color, 4);
                }
            }
        }
    }

    private void spawnBurst(float x, float y, int color, int count) {
        for (int k = 0; k < count && particles.size() < MAX_PARTICLES; k++) {
            particles.add(new Particle(x, y, color));
        }
    }

    private void clearCompletedLines() {
        boolean[] fullRows = new boolean[ROWS];
        boolean[] fullCols = new boolean[COLS];
        int rowCount = 0;
        int colCount = 0;

        for (int r = 0; r < ROWS; r++) {
            boolean full = true;
            for (int c = 0; c < COLS; c++) {
                if (board[r][c] == 0) {
                    full = false;
                    break;
                }
            }
            if (full) {
                fullRows[r] = true;
                rowCount++;
            }
        }
        for (int c = 0; c < COLS; c++) {
            boolean full = true;
            for (int r = 0; r < ROWS; r++) {
                if (board[r][c] == 0) {
                    full = false;
                    break;
                }
            }
            if (full) {
                fullCols[c] = true;
                colCount++;
            }
        }

        int cellsCleared = 0;
        float sumX = 0;
        float sumY = 0;
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                if ((fullRows[r] || fullCols[c]) && board[r][c] != 0) {
                    float px = boardLeft + (c + 0.5f) * cellSize;
                    float py = boardTop + (r + 0.5f) * cellSize;
                    spawnBurst(px, py, board[r][c], 6);
                    board[r][c] = 0;
                    cellsCleared++;
                    sumX += px;
                    sumY += py;
                }
            }
        }

        if (cellsCleared == 0) {
            movesSinceClear++;
            if (movesSinceClear >= COMBO_GRACE_MOVES) combo = 0;
            return;
        }

        int lines = rowCount + colCount;
        combo = combo > 0 ? combo + 1 : 1;
        movesSinceClear = 0;
        bestCombo = Math.max(bestCombo, combo);

        int points = 100 * lines + (lines - 1) * 75 + (combo - 1) * 50 + cellsCleared * 5;
        addScore(points);
        int coinsGained = lines * COINS_PER_LINE + Math.max(0, combo - 1);
        addCoins(coinsGained);

        float cx = sumX / cellsCleared;
        float cy = sumY / cellsCleared;
        floatTexts.add(new FloatText("+" + points, cx, cy, Color.WHITE, vw * 0.055f));
        floatTexts.add(new FloatText("+" + coinsGained, cx, cy + vw * 0.07f, 0xffffd84a, vw * 0.042f));
        playSound(650 + Math.min(combo, 8) * 70, 1250 + Math.min(combo, 8) * 90, 220, 0.42);

        awardSpecialRewards(lines);
    }

    /**
     * Combinaciones especiales que regalan potenciadores. Toda la política de recompensas
     * está aquí para poder balancearla.
     *  - Tablero limpio ......... Dinamita + Barajar + monedas + puntos
     *  - 4 o más líneas de golpe . Dinamita  (gran destrucción)
     *  - 3 líneas de golpe ....... Bomba
     *  - Racha de combo x3, x6... Martillo
     */
    private void awardSpecialRewards(int lines) {
        if (isBoardEmpty()) {
            giveItem(BlockBlastItem.DYNAMITE, 1);
            giveItem(BlockBlastItem.SHUFFLE, 1);
            addCoins(PERFECT_CLEAR_COINS);
            addScore(PERFECT_CLEAR_POINTS);
            showBanner("¡TABLERO LIMPIO!", "Dinamita + Barajar + " + PERFECT_CLEAR_COINS + " monedas", 0xff7dffb0);
            playSound(500, 1700, 420, 0.5);
            return;
        }

        String title = null;
        StringBuilder sub = new StringBuilder();
        int color = 0xffffd84a;

        if (lines >= 4) {
            giveItem(BlockBlastItem.DYNAMITE, 1);
            title = "¡GRAN DESTRUCCIÓN!";
            sub.append("+1 Dinamita");
            color = 0xffff6e6e;
        } else if (lines >= 3) {
            giveItem(BlockBlastItem.BOMB, 1);
            title = "¡TRIPLE LÍNEA!";
            sub.append("+1 Bomba");
            color = 0xffc4a8ff;
        }
        if (combo >= 3 && combo % 3 == 0) {
            giveItem(BlockBlastItem.HAMMER, 1);
            if (title == null) {
                title = "¡RACHA x" + combo + "!";
            } else {
                sub.append(" · ");
            }
            sub.append("+1 Martillo");
        }
        if (title != null) {
            showBanner(title, sub.toString(), color);
            playSound(500, 1500, 350, 0.45);
        }
    }

    private void showBanner(String title, String sub, int color) {
        bannerTitle = title;
        bannerSub = sub;
        bannerColor = color;
        bannerStart = SystemClock.elapsedRealtime();
        bannerUntil = bannerStart + BANNER_MS;
    }

    // ================================================================ potenciadores

    private void onItemButton(BlockBlastItem item) {
        if (itemCounts[item.ordinal()] <= 0) {
            openShop();
            return;
        }
        if (item == BlockBlastItem.SHUFFLE) {
            useShuffle();
            return;
        }
        armedItem = (armedItem == item) ? null : item;
        cancelInteraction();
        clearTarget();
        playSound(600, 800, 40, 0.2);
    }

    private void useShuffle() {
        if (!store.consumeItem(BlockBlastItem.SHUFFLE)) return;
        armedItem = null;
        generateNewDockPieces();
        syncStore();
        playSound(500, 900, 140, 0.3);
        showBanner("¡PIEZAS NUEVAS!", "", BlockBlastItem.SHUFFLE.color);
        evaluateState();
        saveProgress();
    }

    private void clearTarget() {
        targetValid = false;
        targetRow = -1;
        targetCol = -1;
        for (int r = 0; r < ROWS; r++) Arrays.fill(targetMask[r], false);
    }

    private void updateTarget(float x, float y) {
        int c = (int) Math.floor((x - boardLeft) / (float) cellSize);
        int r = (int) Math.floor((y - cellSize * TARGET_LIFT - boardTop) / (float) cellSize);
        targetRow = r;
        targetCol = c;
        computeTargetMask(armedItem, r, c);
    }

    /** Define qué celdas afecta cada potenciador apuntado. Aquí se añade la forma de los nuevos. */
    private void computeTargetMask(BlockBlastItem item, int r, int c) {
        for (int i = 0; i < ROWS; i++) Arrays.fill(targetMask[i], false);
        targetValid = false;
        if (item == null || r < 0 || r >= ROWS || c < 0 || c >= COLS) return;

        switch (item) {
            case HAMMER:
                targetMask[r][c] = true;
                break;
            case BOMB:
                for (int dr = -1; dr <= 1; dr++) {
                    for (int dc = -1; dc <= 1; dc++) {
                        int rr = r + dr;
                        int cc = c + dc;
                        if (rr >= 0 && rr < ROWS && cc >= 0 && cc < COLS) targetMask[rr][cc] = true;
                    }
                }
                break;
            case DYNAMITE:
                for (int cc = 0; cc < COLS; cc++) targetMask[r][cc] = true;
                for (int rr = 0; rr < ROWS; rr++) targetMask[rr][c] = true;
                break;
            default:
                return;
        }
        for (int rr = 0; rr < ROWS && !targetValid; rr++) {
            for (int cc = 0; cc < COLS; cc++) {
                if (targetMask[rr][cc] && board[rr][cc] != 0) {
                    targetValid = true;
                    break;
                }
            }
        }
    }

    private void applyArmedItem() {
        BlockBlastItem item = armedItem;
        if (item == null) return;
        if (!targetValid) {
            playSound(180, 130, 80, 0.18);
            return;
        }
        if (!store.consumeItem(item)) {
            armedItem = null;
            syncStore();
            return;
        }

        int destroyed = 0;
        float sumX = 0;
        float sumY = 0;
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                if (targetMask[r][c] && board[r][c] != 0) {
                    float px = boardLeft + (c + 0.5f) * cellSize;
                    float py = boardTop + (r + 0.5f) * cellSize;
                    spawnBurst(px, py, board[r][c], item == BlockBlastItem.HAMMER ? 8 : 5);
                    board[r][c] = 0;
                    destroyed++;
                    sumX += px;
                    sumY += py;
                }
            }
        }
        if (destroyed > 0) {
            String shout = item == BlockBlastItem.HAMMER ? "¡CRAC!" : "¡BOOM!";
            floatTexts.add(new FloatText(shout, sumX / destroyed, sumY / destroyed,
                    item.color, vw * 0.06f));
        }
        if (item == BlockBlastItem.HAMMER) playSound(240, 120, 90, 0.45);
        else playSound(320, 50, 320, 0.55);

        armedItem = null;
        clearTarget();
        syncStore();
        evaluateState();
        saveProgress();
    }

    // ================================================================ guardado de la partida

    private static final String SAVE_VERSION = "v1";

    /** Guarda la partida en curso. Se llama tras cada jugada y al pausar (siempre con el lock tomado). */
    private void saveProgress() {
        if (!hasGame || !isPlaying || isGameOver) return;
        store.saveGame(encodeGame());
    }

    /**
     * Formato: v1;puntos;combo;sinLimpiar;mejorCombo;jugadas;monedasPartida;récordInicial;atascado;
     *          tablero(100 enteros separados por coma);pieza0;pieza1;pieza2
     * Pieza: "-" o filas:columnas:bits:color:disponible. La forma se guarda entera (no un índice),
     * así que cambiar la lista de formas en el futuro no invalida las partidas guardadas.
     */
    private String encodeGame() {
        StringBuilder sb = new StringBuilder(768);
        sb.append(SAVE_VERSION).append(';')
                .append(score).append(';')
                .append(combo).append(';')
                .append(movesSinceClear).append(';')
                .append(bestCombo).append(';')
                .append(moves).append(';')
                .append(runCoins).append(';')
                .append(bestAtStart).append(';')
                .append(stuck ? 1 : 0).append(';');
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                if (r != 0 || c != 0) sb.append(',');
                sb.append(board[r][c]);
            }
        }
        for (int i = 0; i < 3; i++) sb.append(';').append(encodePiece(dockPieces[i]));
        return sb.toString();
    }

    private String encodePiece(Piece p) {
        if (p == null) return "-";
        StringBuilder sb = new StringBuilder();
        sb.append(p.rows()).append(':').append(p.cols()).append(':');
        for (int[] row : p.shape) {
            for (int v : row) sb.append(v != 0 ? '1' : '0');
        }
        sb.append(':').append(p.color).append(':').append(p.available ? 1 : 0);
        return sb.toString();
    }

    private Piece decodePiece(String s) {
        if ("-".equals(s)) return null;
        String[] f = s.split(":", -1);
        if (f.length != 5) throw new IllegalArgumentException("pieza");
        int rows = Integer.parseInt(f[0]);
        int cols = Integer.parseInt(f[1]);
        if (rows < 1 || rows > 5 || cols < 1 || cols > 5 || f[2].length() != rows * cols) {
            throw new IllegalArgumentException("forma");
        }
        int[][] shape = new int[rows][cols];
        int blocks = 0;
        for (int i = 0; i < f[2].length(); i++) {
            char ch = f[2].charAt(i);
            if (ch != '0' && ch != '1') throw new IllegalArgumentException("bit");
            if (ch == '1') {
                shape[i / cols][i % cols] = 1;
                blocks++;
            }
        }
        if (blocks == 0) throw new IllegalArgumentException("pieza vacía");
        Piece p = new Piece(shape, Integer.parseInt(f[3]));
        p.available = "1".equals(f[4]);
        return p;
    }

    /** Valida y aplica de golpe: si algo está mal no se toca el estado actual. */
    private boolean applySavedGame(String data) {
        try {
            String[] f = data.split(";", -1);
            if (f.length != 13 || !SAVE_VERSION.equals(f[0])) return false;

            int sScore = Math.max(0, Integer.parseInt(f[1]));
            int sCombo = Math.max(0, Integer.parseInt(f[2]));
            int sSince = Math.max(0, Integer.parseInt(f[3]));
            int sBestCombo = Math.max(0, Integer.parseInt(f[4]));
            int sMoves = Math.max(0, Integer.parseInt(f[5]));
            int sRunCoins = Math.max(0, Integer.parseInt(f[6]));
            int sBestAtStart = Math.max(0, Integer.parseInt(f[7]));
            boolean sStuck = "1".equals(f[8]);

            String[] cells = f[9].split(",", -1);
            if (cells.length != ROWS * COLS) return false;
            int[][] sBoard = new int[ROWS][COLS];
            for (int i = 0; i < cells.length; i++) {
                sBoard[i / COLS][i % COLS] = Integer.parseInt(cells[i]);
            }
            Piece[] sDock = new Piece[3];
            for (int i = 0; i < 3; i++) sDock[i] = decodePiece(f[10 + i]);

            for (int r = 0; r < ROWS; r++) board[r] = sBoard[r];
            for (int i = 0; i < 3; i++) dockPieces[i] = sDock[i];
            score = sScore;
            combo = sCombo;
            movesSinceClear = sSince;
            bestCombo = sBestCombo;
            moves = sMoves;
            runCoins = sRunCoins;
            bestAtStart = sBestAtStart;
            stuck = sStuck;
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Partida guardada inválida; se descarta", e);
            return false;
        }
    }

    // ================================================================ tienda

    private void openShop() {
        shopOpen = true;
        armedItem = null;
        cancelInteraction();
        clearTarget();
        shopMessage = null;
        syncStore();
    }

    private void buyItem(BlockBlastItem item) {
        int result = store.buyItem(item);
        syncStore();
        long now = SystemClock.elapsedRealtime();
        if (result == BlockBlastStore.BUY_OK) {
            shopMessage = "¡" + item.title + " comprado!";
            shopMessageColor = 0xff7dffb0;
            itemFlashUntil[item.ordinal()] = now + 1400;
            playSound(700, 1400, 120, 0.3);
        } else if (result == BlockBlastStore.BUY_NO_COINS) {
            shopMessage = "Monedas insuficientes";
            shopMessageColor = 0xffff7a8a;
            playSound(200, 120, 120, 0.25);
        } else {
            shopMessage = "Ya tienes el máximo";
            shopMessageColor = 0xffffd84a;
            playSound(200, 120, 120, 0.25);
        }
        shopMessageUntil = now + 1600;
    }

    private void handleShopTap(float x, float y) {
        boolean outside = !shopPanel.contains(downX, downY) && !shopPanel.contains(x, y);
        if (outside || tap(shopCloseRect, x, y)) {
            shopOpen = false;
            return;
        }
        for (int i = 0; i < items.length; i++) {
            if (tap(shopBuyRects[i], x, y)) {
                buyItem(items[i]);
                return;
            }
        }
    }

    private void handleGameOverTap(float x, float y) {
        if (tap(restartRect, x, y)) {
            restartPending = true;
        } else if (tap(goShopRect, x, y)) {
            openShop();
        }
    }

    // ================================================================ entrada táctil

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final float x = event.getX();
        final float y = event.getY();
        boolean restart;
        synchronized (lock) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    handleDown(x, y);
                    break;
                case MotionEvent.ACTION_MOVE:
                    handleMove(x, y);
                    break;
                case MotionEvent.ACTION_UP:
                    handleUp(x, y);
                    break;
                case MotionEvent.ACTION_CANCEL:
                    cancelInteraction();
                    break;
                default:
                    break;
            }
            restart = restartPending;
            restartPending = false;
        }
        dispatchEvents();
        // startGame() detiene el hilo de dibujo (join): nunca debe ejecutarse con el lock tomado.
        if (restart) startGame();
        return true;
    }

    private boolean tap(RectF rect, float x, float y) {
        return rect.contains(downX, downY) && rect.contains(x, y);
    }

    private boolean isOnButton(float x, float y) {
        if (shopBtnRect.contains(x, y)) return true;
        if (stuck && giveUpRect.contains(x, y)) return true;
        for (RectF r : itemRects) {
            if (r.contains(x, y)) return true;
        }
        return false;
    }

    private void handleDown(float x, float y) {
        downX = x;
        downY = y;
        touchX = x;
        touchY = y;
        if (shopOpen || isGameOver || !isPlaying) return;

        int index = findDockPiece(x, y);
        if (index >= 0) {
            armedItem = null;
            targeting = false;
            selectedCardIndex = index;
            selectedCard = dockPieces[index];
            updatePreview(x, y);
            return;
        }
        if (armedItem != null && !isOnButton(x, y)) {
            targeting = true;
            updateTarget(x, y);
        }
    }

    private void handleMove(float x, float y) {
        if (shopOpen || isGameOver || !isPlaying) return;
        touchX = x;
        touchY = y;
        if (selectedCard != null) {
            updatePreview(x, y);
        } else if (targeting && armedItem != null) {
            updateTarget(x, y);
        }
    }

    private void handleUp(float x, float y) {
        if (shopOpen) {
            handleShopTap(x, y);
            return;
        }
        if (isGameOver) {
            handleGameOverTap(x, y);
            return;
        }
        if (!isPlaying) return;

        if (selectedCard != null) {
            updatePreview(x, y);
            Piece piece = selectedCard;
            boolean ok = validPreview;
            int row = previewRow;
            int col = previewCol;
            selectedCard = null;
            selectedCardIndex = -1;
            validPreview = false;
            if (ok) onPiecePlaced(piece, row, col);
            else playSound(180, 130, 80, 0.18);
            return;
        }
        if (targeting && armedItem != null) {
            targeting = false;
            applyArmedItem();
            return;
        }
        targeting = false;

        if (tap(shopBtnRect, x, y)) {
            openShop();
            return;
        }
        for (int i = 0; i < items.length; i++) {
            if (tap(itemRects[i], x, y)) {
                onItemButton(items[i]);
                return;
            }
        }
        if (stuck && tap(giveUpRect, x, y)) endGame();
    }

    private int findDockPiece(float x, float y) {
        for (int i = 0; i < 3; i++) {
            Piece p = dockPieces[i];
            if (p != null && p.available && dockSlots[i].contains(x, y)) return i;
        }
        return -1;
    }

    /**
     * La pieza se dibuja en (dragX, dragY) a tamaño real, por encima del dedo; el fantasma se
     * ajusta a la cuadrícula desde esa misma esquina, así que lo que ves es lo que se coloca.
     */
    private void updatePreview(float x, float y) {
        if (selectedCard == null) {
            validPreview = false;
            return;
        }
        dragX = x - selectedCard.cols() * cellSize / 2f;
        dragY = y - selectedCard.rows() * cellSize - DRAG_LIFT * cellSize;
        previewCol = Math.round((dragX - boardLeft) / cellSize);
        previewRow = Math.round((dragY - boardTop) / cellSize);
        validPreview = canPlacePiece(selectedCard.shape, previewRow, previewCol);
        computePreviewLines();
    }

    private void computePreviewLines() {
        Arrays.fill(previewFullRows, false);
        Arrays.fill(previewFullCols, false);
        if (!validPreview || selectedCard == null) return;
        for (int r = 0; r < ROWS; r++) {
            boolean full = true;
            for (int c = 0; c < COLS; c++) {
                if (board[r][c] == 0 && !coveredByPreview(r, c)) {
                    full = false;
                    break;
                }
            }
            previewFullRows[r] = full;
        }
        for (int c = 0; c < COLS; c++) {
            boolean full = true;
            for (int r = 0; r < ROWS; r++) {
                if (board[r][c] == 0 && !coveredByPreview(r, c)) {
                    full = false;
                    break;
                }
            }
            previewFullCols[c] = full;
        }
    }

    private boolean coveredByPreview(int r, int c) {
        int rr = r - previewRow;
        int cc = c - previewCol;
        return rr >= 0 && rr < selectedCard.rows() && cc >= 0 && cc < selectedCard.cols()
                && selectedCard.shape[rr][cc] == 1;
    }

    // ================================================================ bucle de dibujo

    @Override
    public void run() {
        while (gameRunning) {
            long frameStart = SystemClock.elapsedRealtime();
            if (getHolder().getSurface().isValid()) {
                Canvas canvas = null;
                try {
                    canvas = getHolder().lockCanvas();
                    if (canvas != null) {
                        synchronized (lock) {
                            drawGame(canvas);
                        }
                    }
                } catch (Exception e) {
                    if (!drawErrorLogged) {
                        drawErrorLogged = true;
                        Log.e(TAG, "Error de dibujo (solo se registra la primera vez)", e);
                    }
                } finally {
                    if (canvas != null) {
                        try {
                            getHolder().unlockCanvasAndPost(canvas);
                        } catch (Exception ignored) {
                            // la superficie pudo destruirse entre medias
                        }
                    }
                }
            }
            long spent = SystemClock.elapsedRealtime() - frameStart;
            try {
                Thread.sleep(Math.max(2L, 16L - spent));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void drawGame(Canvas canvas) {
        if (cellSize <= 0) return;
        long now = SystemClock.elapsedRealtime();
        drawBackground(canvas);
        drawHud(canvas);
        drawBoard(canvas);
        drawItemBar(canvas, now);
        drawDock(canvas);
        drawDraggedPiece(canvas);
        drawParticles(canvas);
        drawFloatTexts(canvas);
        drawBanner(canvas, now);
        if (isGameOver) drawGameOver(canvas);
        if (shopOpen) drawShop(canvas, now);
    }

    // ---------------------------------------------------------------- utilidades de texto

    private int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00ffffff);
    }

    private void drawLabel(Canvas canvas, String s, float x, float y, float size, int color,
                           Paint.Align align, float maxW) {
        textPaint.setTextAlign(align);
        textPaint.setTextSize(size);
        if (maxW > 0) {
            float tw = textPaint.measureText(s);
            if (tw > maxW) textPaint.setTextSize(size * maxW / tw);
        }
        textPaint.setColor(color);
        canvas.drawText(s, x, y, textPaint);
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    private void text(Canvas canvas, String s, float x, float y, float size, int color) {
        drawLabel(canvas, s, x, y, size, color, Paint.Align.CENTER, 0);
    }

    private void textFit(Canvas canvas, String s, float x, float y, float size, int color, float maxW) {
        drawLabel(canvas, s, x, y, size, color, Paint.Align.CENTER, maxW);
    }

    private void glowText(Canvas canvas, String s, float x, float y, float size, int color, int glow) {
        textPaint.setShadowLayer(Math.max(6, size * 0.3f), 0, 0, glow);
        text(canvas, s, x, y, size, color);
        textPaint.clearShadowLayer();
    }

    // ---------------------------------------------------------------- fondo y HUD

    private void drawBackground(Canvas canvas) {
        canvas.drawRect(0, 0, vw, vh, bgPaint);
        paint.setShader(null);
        paint.setColor(0x0d4dbdff);
        paint.setStrokeWidth(1);
        int step = Math.max(34, (int) (vw * 0.04f));
        for (int x = -vh; x < vw; x += step) {
            canvas.drawLine(x, 0, x + vh, vh, paint);
        }
    }

    private void drawHud(Canvas canvas) {
        float c1 = vw * 0.20f;
        float c2 = vw * 0.50f;
        float c3 = vw * 0.80f;
        float titleSize = vw * 0.045f;
        float labelSize = Math.max(10, vw * 0.027f);
        float valueSize = Math.max(16, vw * 0.062f);

        if (combo > 1) {
            glowText(canvas, "COMBO x" + combo, c2, hudTitleY, titleSize, 0xffffd84a, 0xffff9a00);
        } else {
            glowText(canvas, "BLOCK BLAST", c2, hudTitleY, titleSize, 0xff67eaff, 0xff168cff);
        }

        text(canvas, "PUNTOS", c1, hudLabelY, labelSize, 0xffb5cbe4);
        text(canvas, String.valueOf(score), c1, hudValueY, valueSize, Color.WHITE);

        text(canvas, "RÉCORD", c2, hudLabelY, labelSize, 0xffb5cbe4);
        text(canvas, String.valueOf(bestScore), c2, hudValueY, valueSize, 0xffffd84a);

        text(canvas, "MONEDAS", c3, hudLabelY, labelSize, 0xffb5cbe4);
        String coinStr = String.valueOf(coins);
        textPaint.setTextSize(valueSize);
        float tw = textPaint.measureText(coinStr);
        float coinR = valueSize * 0.34f;
        float total = coinR * 2 + 10 + tw;
        float startX = c3 - total / 2f;
        drawCoin(canvas, startX + coinR, hudValueY - valueSize * 0.32f, coinR);
        drawLabel(canvas, coinStr, startX + coinR * 2 + 10, hudValueY, valueSize, 0xffffe58a,
                Paint.Align.LEFT, 0);
    }

    private void drawCoin(Canvas canvas, float cx, float cy, float r) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffb8860b);
        canvas.drawCircle(cx, cy, r, paint);
        paint.setColor(0xffffd84a);
        canvas.drawCircle(cx, cy, r * 0.84f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1, r * 0.12f));
        paint.setColor(0xffe6a800);
        canvas.drawCircle(cx, cy, r * 0.58f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x88ffffff);
        canvas.drawCircle(cx - r * 0.3f, cy - r * 0.3f, r * 0.18f, paint);
    }

    // ---------------------------------------------------------------- tablero

    private void drawBoard(Canvas canvas) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff0c1425);
        canvas.drawRoundRect(boardRect, 12, 12, paint);

        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeWidth(8);
        glowPaint.setColor(0x3322cfff);
        canvas.drawRoundRect(boardRect, 12, 12, glowPaint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setColor(0xff3d79a8);
        canvas.drawRoundRect(boardRect, 12, 12, paint);
        paint.setStyle(Paint.Style.FILL);

        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                float x = boardLeft + c * cellSize;
                float y = boardTop + r * cellSize;
                paint.setColor(((r + c) & 1) == 0 ? 0xff0a1122 : 0xff0d162a);
                canvas.drawRect(x, y, x + cellSize, y + cellSize, paint);
            }
        }
        for (int i = 0; i <= COLS; i++) {
            float x = boardLeft + i * cellSize;
            canvas.drawLine(x, boardTop, x, boardTop + boardPixelSize, gridPaint);
        }
        for (int i = 0; i <= ROWS; i++) {
            float y = boardTop + i * cellSize;
            canvas.drawLine(boardLeft, y, boardLeft + boardPixelSize, y, gridPaint);
        }

        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                if (board[r][c] != 0) {
                    drawBlockAt(canvas, boardLeft + c * cellSize, boardTop + r * cellSize,
                            board[r][c], cellSize, null);
                }
            }
        }

        if (selectedCard != null && validPreview) drawPlacementPreview(canvas);
        if (armedItem != null && targeting) drawTargetPreview(canvas);
    }

    private void drawPlacementPreview(Canvas canvas) {
        // Líneas que se completarían con esta jugada.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x44ffe27a);
        for (int r = 0; r < ROWS; r++) {
            if (previewFullRows[r]) {
                float y = boardTop + r * cellSize;
                canvas.drawRect(boardLeft, y, boardLeft + boardPixelSize, y + cellSize, paint);
            }
        }
        for (int c = 0; c < COLS; c++) {
            if (previewFullCols[c]) {
                float x = boardLeft + c * cellSize;
                canvas.drawRect(x, boardTop, x + cellSize, boardTop + boardPixelSize, paint);
            }
        }
        // Fantasma de la pieza.
        for (int r = 0; r < selectedCard.rows(); r++) {
            for (int c = 0; c < selectedCard.cols(); c++) {
                if (selectedCard.shape[r][c] == 1) {
                    drawBlockAt(canvas, boardLeft + (previewCol + c) * cellSize,
                            boardTop + (previewRow + r) * cellSize,
                            selectedCard.color, cellSize, ghostPaint);
                }
            }
        }
    }

    private void drawTargetPreview(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(targetValid ? 0x77ff3d3d : 0x22ffffff);
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                if (targetMask[r][c]) {
                    float x = boardLeft + c * cellSize;
                    float y = boardTop + r * cellSize;
                    canvas.drawRect(x, y, x + cellSize, y + cellSize, paint);
                }
            }
        }
        if (targetRow >= 0 && targetRow < ROWS && targetCol >= 0 && targetCol < COLS) {
            float x = boardLeft + targetCol * cellSize;
            float y = boardTop + targetRow * cellSize;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3);
            paint.setColor(targetValid ? 0xffff7a7a : 0x88ffffff);
            canvas.drawRect(x + 2, y + 2, x + cellSize - 2, y + cellSize - 2, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    // ---------------------------------------------------------------- bloques (con cache)

    private void drawBlockAt(Canvas canvas, float x, float y, int color, int size, Paint bmpPaint) {
        canvas.drawBitmap(getBlockBitmap(color, size), x, y, bmpPaint);
    }

    private Bitmap getBlockBitmap(int color, int size) {
        int s = Math.max(4, size);
        long key = ((long) color << 32) | (s & 0xffffffffL);
        Bitmap bmp = blockCache.get(key);
        if (bmp == null) {
            bmp = renderBlock(color, s);
            blockCache.put(key, bmp);
        }
        return bmp;
    }

    private Bitmap renderBlock(int color, int size) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        float pad = Math.max(1.5f, size * 0.06f);
        float rad = Math.max(3, size * 0.14f);
        RectF block = new RectF(pad, pad, size - pad, size - pad);

        p.setShader(new LinearGradient(block.left, block.top, block.right, block.bottom,
                brighten(color, 1.25f), darken(color, 0.68f), Shader.TileMode.CLAMP));
        c.drawRoundRect(block, rad, rad, p);
        p.setShader(null);

        // brillo superior y reflejo lateral
        p.setColor(0x66ffffff);
        RectF shine = new RectF(block.left + size * 0.08f, block.top + size * 0.07f,
                block.right - size * 0.08f, block.top + size * 0.24f);
        c.drawRoundRect(shine, rad * 0.6f, rad * 0.6f, p);
        p.setColor(0x26ffffff);
        RectF side = new RectF(block.left + size * 0.06f, block.top + size * 0.28f,
                block.left + size * 0.18f, block.bottom - size * 0.08f);
        c.drawRoundRect(side, rad * 0.5f, rad * 0.5f, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, size * 0.04f));
        p.setColor(darken(color, 0.45f));
        c.drawRoundRect(block, rad, rad, p);
        return bmp;
    }

    private int brighten(int color, float factor) {
        return Color.rgb(Math.min(255, (int) (Color.red(color) * factor)),
                Math.min(255, (int) (Color.green(color) * factor)),
                Math.min(255, (int) (Color.blue(color) * factor)));
    }

    private int darken(int color, float factor) {
        return Color.rgb(Math.max(0, (int) (Color.red(color) * factor)),
                Math.max(0, (int) (Color.green(color) * factor)),
                Math.max(0, (int) (Color.blue(color) * factor)));
    }

    // ---------------------------------------------------------------- barra de potenciadores

    private void drawItemBar(Canvas canvas, long now) {
        float labelSize = Math.max(9, vw * 0.021f);
        paint.setShader(null);

        for (int i = 0; i < items.length; i++) {
            BlockBlastItem item = items[i];
            RectF r = itemRects[i];
            int count = itemCounts[i];
            boolean armed = armedItem == item;
            boolean flash = now < itemFlashUntil[i] && ((now / 120) & 1) == 0;

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xff101a2d);
            canvas.drawRoundRect(r, 16, 16, paint);
            if (armed) {
                paint.setColor(withAlpha(item.color, 70));
                canvas.drawRoundRect(r, 16, 16, paint);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(armed || flash ? 4 : 2);
            paint.setColor(armed || flash ? item.color
                    : (count > 0 ? withAlpha(item.color, 150) : 0xff2a3a55));
            canvas.drawRoundRect(r, 16, 16, paint);
            paint.setStyle(Paint.Style.FILL);

            iconAlpha = count > 0 ? 255 : 90;
            drawItemIcon(canvas, item, r.centerX(), r.top + r.height() * 0.40f, r.height() * 0.52f);
            iconAlpha = 255;

            textFit(canvas, item.title, r.centerX(), r.bottom - r.height() * 0.10f, labelSize,
                    count > 0 ? 0xffd5e4f5 : 0xff5d7390, r.width() * 0.92f);

            float br = r.height() * 0.16f;
            float bx = r.right - br - 5;
            float by = r.top + br + 5;
            paint.setColor(count > 0 ? item.color : 0xff3a4d6b);
            canvas.drawCircle(bx, by, br, paint);
            text(canvas, count > 0 ? String.valueOf(count) : "+", bx, by + br * 0.36f, br * 1.15f,
                    count > 0 ? 0xff0a1020 : 0xffb5cbe4);
        }

        RectF s = shopBtnRect;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff101a2d);
        canvas.drawRoundRect(s, 16, 16, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setColor(0xffe6a800);
        canvas.drawRoundRect(s, 16, 16, paint);
        paint.setStyle(Paint.Style.FILL);
        drawCoin(canvas, s.centerX(), s.top + s.height() * 0.40f, s.height() * 0.21f);
        textFit(canvas, "TIENDA", s.centerX(), s.bottom - s.height() * 0.10f, labelSize,
                0xffffd84a, s.width() * 0.92f);
    }

    private int ic(int rgb) {
        return (iconAlpha << 24) | (rgb & 0x00ffffff);
    }

    /** Iconos dibujados con formas simples (sin imágenes). Aquí se añade el de cada potenciador nuevo. */
    private void drawItemIcon(Canvas canvas, BlockBlastItem item, float cx, float cy, float s) {
        iconPaint.setShader(null);
        iconPaint.setStyle(Paint.Style.FILL);
        switch (item) {
            case HAMMER: {
                canvas.save();
                canvas.rotate(-40f, cx, cy);
                float hw = s * 0.09f;
                iconPaint.setColor(ic(0xffc58a4a));
                tmpRect2.set(cx - hw, cy - s * 0.05f, cx + hw, cy + s * 0.46f);
                canvas.drawRoundRect(tmpRect2, hw, hw, iconPaint);
                iconPaint.setColor(ic(0xffd7e0ea));
                tmpRect2.set(cx - s * 0.36f, cy - s * 0.42f, cx + s * 0.36f, cy - s * 0.06f);
                canvas.drawRoundRect(tmpRect2, s * 0.07f, s * 0.07f, iconPaint);
                iconPaint.setColor(ic(0xff9aabbd));
                tmpRect2.set(cx - s * 0.36f, cy - s * 0.20f, cx + s * 0.36f, cy - s * 0.06f);
                canvas.drawRoundRect(tmpRect2, s * 0.05f, s * 0.05f, iconPaint);
                canvas.restore();
                break;
            }
            case BOMB: {
                float r = s * 0.32f;
                float bx = cx - s * 0.04f;
                float by = cy + s * 0.10f;
                iconPaint.setColor(ic(0xff2b3650));
                canvas.drawCircle(bx, by, r, iconPaint);
                iconPaint.setColor(ic(0xff4d6188));
                canvas.drawCircle(bx - r * 0.38f, by - r * 0.38f, r * 0.22f, iconPaint);
                iconPaint.setColor(ic(0xff55627a));
                tmpRect2.set(bx + r * 0.15f, by - r * 1.12f, bx + r * 0.62f, by - r * 0.80f);
                canvas.drawRoundRect(tmpRect2, s * 0.03f, s * 0.03f, iconPaint);
                iconPaint.setStyle(Paint.Style.STROKE);
                iconPaint.setStrokeWidth(s * 0.06f);
                iconPaint.setColor(ic(0xffd9b26f));
                iconPath.reset();
                iconPath.moveTo(bx + r * 0.40f, by - r * 1.05f);
                iconPath.quadTo(bx + r * 0.80f, by - r * 1.55f, bx + r * 1.20f, by - r * 1.25f);
                canvas.drawPath(iconPath, iconPaint);
                iconPaint.setStyle(Paint.Style.FILL);
                iconPaint.setColor(ic(0xffffa726));
                canvas.drawCircle(bx + r * 1.20f, by - r * 1.25f, s * 0.075f, iconPaint);
                iconPaint.setColor(ic(0xffffeb3b));
                canvas.drawCircle(bx + r * 1.20f, by - r * 1.25f, s * 0.035f, iconPaint);
                break;
            }
            case DYNAMITE: {
                float sw = s * 0.20f;
                float sh = s * 0.62f;
                for (int k = -1; k <= 1; k++) {
                    float x0 = cx + k * sw * 1.05f;
                    float lift = k == 0 ? s * 0.04f : 0f;
                    iconPaint.setColor(ic(k == 0 ? 0xffe53935 : 0xffc62828));
                    tmpRect2.set(x0 - sw / 2f, cy - sh * 0.40f - lift, x0 + sw / 2f, cy + sh * 0.60f);
                    canvas.drawRoundRect(tmpRect2, sw * 0.25f, sw * 0.25f, iconPaint);
                }
                iconPaint.setColor(ic(0xfff1e3c6));
                tmpRect2.set(cx - sw * 1.65f, cy + sh * 0.05f, cx + sw * 1.65f, cy + sh * 0.22f);
                canvas.drawRect(tmpRect2, iconPaint);
                iconPaint.setStyle(Paint.Style.STROKE);
                iconPaint.setStrokeWidth(s * 0.05f);
                iconPaint.setColor(ic(0xffd9b26f));
                iconPath.reset();
                iconPath.moveTo(cx, cy - sh * 0.44f);
                iconPath.quadTo(cx + s * 0.02f, cy - s * 0.44f, cx + s * 0.12f, cy - s * 0.47f);
                canvas.drawPath(iconPath, iconPaint);
                iconPaint.setStyle(Paint.Style.FILL);
                iconPaint.setColor(ic(0xffffa726));
                canvas.drawCircle(cx + s * 0.12f, cy - s * 0.47f, s * 0.07f, iconPaint);
                iconPaint.setColor(ic(0xffffeb3b));
                canvas.drawCircle(cx + s * 0.12f, cy - s * 0.47f, s * 0.03f, iconPaint);
                break;
            }
            case SHUFFLE: {
                float r = s * 0.30f;
                iconPaint.setStyle(Paint.Style.STROKE);
                iconPaint.setStrokeWidth(s * 0.11f);
                iconPaint.setColor(ic(0xff4dd0e1));
                tmpRect2.set(cx - r, cy - r, cx + r, cy + r);
                canvas.drawArc(tmpRect2, 200f, 130f, false, iconPaint);
                canvas.drawArc(tmpRect2, 20f, 130f, false, iconPaint);
                iconPaint.setStyle(Paint.Style.FILL);
                drawArrowHead(canvas, cx, cy, r, 330f, s * 0.17f);
                drawArrowHead(canvas, cx, cy, r, 150f, s * 0.17f);
                break;
            }
            default:
                break;
        }
        iconPaint.setStyle(Paint.Style.FILL);
    }

    /** Punta de flecha sobre un arco horario en el ángulo dado (grados Android, horario desde las 3). */
    private void drawArrowHead(Canvas canvas, float cx, float cy, float r, float angleDeg, float s) {
        double a = Math.toRadians(angleDeg);
        float nx = (float) Math.cos(a);
        float ny = (float) Math.sin(a);
        float px = cx + r * nx;
        float py = cy + r * ny;
        float tx = -ny;
        float ty = nx;
        iconPath.reset();
        iconPath.moveTo(px + tx * s, py + ty * s);
        iconPath.lineTo(px + nx * s * 0.8f, py + ny * s * 0.8f);
        iconPath.lineTo(px - nx * s * 0.8f, py - ny * s * 0.8f);
        iconPath.close();
        canvas.drawPath(iconPath, iconPaint);
    }

    // ---------------------------------------------------------------- bandeja

    private void drawDock(Canvas canvas) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff101a2d);
        canvas.drawRoundRect(dockRect, 16, 16, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f);
        paint.setColor(0xff304d70);
        canvas.drawRoundRect(dockRect, 16, 16, paint);
        paint.setStyle(Paint.Style.FILL);

        float hintSize = Math.max(10, vw * 0.03f);
        String hint = null;
        int hintColor = 0xff9bb8d7;
        if (stuck) {
            hint = "SIN MOVIMIENTOS · USA UN POTENCIADOR";
            hintColor = 0xffff7a8a;
        } else if (armedItem != null) {
            hint = armedItem.title + ": arrastra sobre el tablero y suelta";
            hintColor = armedItem.color;
        } else if (moves == 0) {
            hint = "Arrastra una pieza al tablero";
        }
        if (hint != null) {
            textFit(canvas, hint, dockRect.centerX(), dockRect.top + hintSize * 1.35f, hintSize,
                    hintColor, dockRect.width() * 0.94f);
        }

        float slotTop = dockRect.top + hintSize * 2.1f;
        float slotBottom = stuck ? giveUpRect.top - 6 : dockRect.bottom - 8;
        for (int i = 0; i < 3; i++) {
            RectF slot = dockSlots[i];
            tmpRect.set(slot.left + 2, slotTop, slot.right - 2, slotBottom);
            paint.setColor(0x12ffffff);
            canvas.drawRoundRect(tmpRect, 12, 12, paint);

            Piece p = dockPieces[i];
            if (p == null || !p.available) continue;
            int size = pieceSize(p, tmpRect);
            Paint bp = (p == selectedCard) ? faintPaint : (stuck ? dimPaint : null);
            drawPieceCentered(canvas, p, tmpRect.centerX(), tmpRect.centerY(), size, bp);
        }

        if (stuck) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xff7a1f33);
            canvas.drawRoundRect(giveUpRect, 12, 12, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2);
            paint.setColor(0xffff7a8a);
            canvas.drawRoundRect(giveUpRect, 12, 12, paint);
            paint.setStyle(Paint.Style.FILL);
            textFit(canvas, "TERMINAR PARTIDA", giveUpRect.centerX(),
                    giveUpRect.centerY() + hintSize * 0.35f, hintSize, Color.WHITE,
                    giveUpRect.width() * 0.9f);
        }
    }

    private int pieceSize(Piece p, RectF slot) {
        float byW = (slot.width() - 20) / p.cols();
        float byH = (slot.height() - 20) / p.rows();
        return Math.max(8, (int) Math.min(cellSize * 0.66f, Math.min(byW, byH)));
    }

    private void drawPieceCentered(Canvas canvas, Piece piece, float cx, float cy, int size, Paint bp) {
        float startX = cx - piece.cols() * size / 2f;
        float startY = cy - piece.rows() * size / 2f;
        for (int r = 0; r < piece.rows(); r++) {
            for (int c = 0; c < piece.cols(); c++) {
                if (piece.shape[r][c] == 1) {
                    drawBlockAt(canvas, startX + c * size, startY + r * size, piece.color, size, bp);
                }
            }
        }
    }

    private void drawDraggedPiece(Canvas canvas) {
        if (selectedCard == null) return;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        for (int r = 0; r < selectedCard.rows(); r++) {
            for (int c = 0; c < selectedCard.cols(); c++) {
                if (selectedCard.shape[r][c] == 1) {
                    float x = dragX + c * cellSize;
                    float y = dragY + r * cellSize;
                    paint.setColor(0x55000000);
                    tmpRect.set(x + 5, y + 9, x + cellSize + 5, y + cellSize + 9);
                    canvas.drawRoundRect(tmpRect, 8, 8, paint);
                    drawBlockAt(canvas, x, y, selectedCard.color, cellSize, null);
                }
            }
        }
    }

    // ---------------------------------------------------------------- efectos

    private void drawParticles(Canvas canvas) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        for (int i = particles.size() - 1; i >= 0; i--) {
            Particle p = particles.get(i);
            p.update();
            paint.setColor(p.color);
            paint.setAlpha(p.alpha);
            canvas.drawCircle(p.x, p.y, p.size, paint);
            paint.setColor(Color.WHITE);
            paint.setAlpha(p.alpha / 2);
            canvas.drawCircle(p.x, p.y, Math.max(1, p.size * 0.35f), paint);
            if (p.life <= 0) particles.remove(i);
        }
        paint.setAlpha(255);
    }

    private void drawFloatTexts(Canvas canvas) {
        float step = Math.max(1f, cellSize * 0.03f);
        for (int i = floatTexts.size() - 1; i >= 0; i--) {
            FloatText ft = floatTexts.get(i);
            ft.y -= step;
            ft.life--;
            int alpha = Math.min(255, ft.life * 255 / 28);
            textPaint.setShadowLayer(4, 0, 2, withAlpha(0xff000000, alpha));
            text(canvas, ft.text, ft.x, ft.y, ft.size, withAlpha(ft.color, alpha));
            textPaint.clearShadowLayer();
            if (ft.life <= 0) floatTexts.remove(i);
        }
    }

    private void drawBanner(Canvas canvas, long now) {
        if (bannerTitle == null || now >= bannerUntil) return;
        long elapsed = now - bannerStart;
        long left = bannerUntil - now;
        int alpha = left < 450 ? (int) (255 * left / 450) : 255;
        float pop = elapsed < 220 ? 1f + 0.35f * (1f - elapsed / 220f) : 1f;
        float size = vw * 0.068f * pop;
        float y = boardTop + boardPixelSize * 0.40f;
        boolean hasSub = bannerSub != null && bannerSub.length() > 0;

        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor((alpha * 170 / 255) << 24);
        canvas.drawRect(0, y - size * 1.1f, vw, y + (hasSub ? size * 1.15f : size * 0.4f), paint);

        textFit(canvas, bannerTitle, vw / 2f, y, size, withAlpha(bannerColor, alpha), vw * 0.94f);
        if (hasSub) {
            textFit(canvas, bannerSub, vw / 2f, y + size * 0.85f, vw * 0.04f,
                    withAlpha(Color.WHITE, alpha), vw * 0.94f);
        }
    }

    // ---------------------------------------------------------------- pantallas superpuestas

    private void drawGameOver(Canvas canvas) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xcc000000);
        canvas.drawRect(0, 0, vw, vh, paint);

        paint.setColor(0xff0f1a30);
        canvas.drawRoundRect(gameOverPanel, 22, 22, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3);
        paint.setColor(0xff3d79a8);
        canvas.drawRoundRect(gameOverPanel, 22, 22, paint);
        paint.setStyle(Paint.Style.FILL);

        float cx = gameOverPanel.centerX();
        float top = gameOverPanel.top;
        float ph = gameOverPanel.height();
        float pw = gameOverPanel.width();

        glowText(canvas, "FIN DE LA PARTIDA", cx, top + ph * 0.12f, vw * 0.055f, 0xffff607c, 0xffff1745);
        if (newRecord) {
            glowText(canvas, "¡NUEVO RÉCORD!", cx, top + ph * 0.21f, vw * 0.048f, 0xffffd84a, 0xffff9a00);
        }
        text(canvas, "PUNTOS", cx, top + ph * 0.30f, vw * 0.03f, 0xffb5cbe4);
        text(canvas, String.valueOf(score), cx, top + ph * 0.40f, vw * 0.09f, Color.WHITE);
        text(canvas, "RÉCORD: " + bestScore, cx, top + ph * 0.48f, vw * 0.04f, 0xffffd84a);

        String earned = "+" + runCoins;
        float size = vw * 0.045f;
        textPaint.setTextSize(size);
        float tw = textPaint.measureText(earned);
        float coinR = size * 0.42f;
        float total = coinR * 2 + 10 + tw;
        float sx = cx - total / 2f;
        float baseY = top + ph * 0.565f;
        drawCoin(canvas, sx + coinR, baseY - size * 0.33f, coinR);
        drawLabel(canvas, earned, sx + coinR * 2 + 10, baseY, size, 0xffffe58a, Paint.Align.LEFT, 0);

        paint.setColor(0xff20c8e8);
        canvas.drawRoundRect(restartRect, 14, 14, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setColor(0xffa5f5ff);
        canvas.drawRoundRect(restartRect, 14, 14, paint);
        paint.setStyle(Paint.Style.FILL);
        textFit(canvas, "VOLVER A JUGAR", restartRect.centerX(),
                restartRect.centerY() + vw * 0.014f, vw * 0.045f, Color.WHITE, pw * 0.7f);

        paint.setColor(0xff17304a);
        canvas.drawRoundRect(goShopRect, 14, 14, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setColor(0xffe6a800);
        canvas.drawRoundRect(goShopRect, 14, 14, paint);
        paint.setStyle(Paint.Style.FILL);
        float gs = vw * 0.04f;
        drawCoin(canvas, goShopRect.centerX() - gs * 3.0f, goShopRect.centerY(), gs * 0.55f);
        text(canvas, "TIENDA", goShopRect.centerX() + gs * 0.4f, goShopRect.centerY() + gs * 0.35f,
                gs, 0xffffd84a);
    }

    private void drawShop(Canvas canvas, long now) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xd9000000);
        canvas.drawRect(0, 0, vw, vh, paint);

        paint.setColor(0xff0e1a30);
        canvas.drawRoundRect(shopPanel, 22, 22, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3);
        paint.setColor(0xff3d79a8);
        canvas.drawRoundRect(shopPanel, 22, 22, paint);
        paint.setStyle(Paint.Style.FILL);

        float cx = shopPanel.centerX();
        float top = shopPanel.top;
        float ph = shopPanel.height();
        float pw = shopPanel.width();

        glowText(canvas, "TIENDA", cx, top + ph * 0.07f, vw * 0.06f, 0xffffd84a, 0xffff9a00);

        String bal = coins + " monedas";
        float bs = vw * 0.042f;
        textPaint.setTextSize(bs);
        float tw = textPaint.measureText(bal);
        float coinR = bs * 0.45f;
        float total = coinR * 2 + 10 + tw;
        float sx = cx - total / 2f;
        float by = top + ph * 0.13f;
        drawCoin(canvas, sx + coinR, by - bs * 0.33f, coinR);
        drawLabel(canvas, bal, sx + coinR * 2 + 10, by, bs, 0xffffe58a, Paint.Align.LEFT, 0);

        float nameSize = vw * 0.04f;
        float smallSize = vw * 0.027f;
        for (int i = 0; i < items.length; i++) {
            BlockBlastItem item = items[i];
            RectF row = shopRowRects[i];
            RectF buy = shopBuyRects[i];
            int count = itemCounts[i];
            boolean flash = now < itemFlashUntil[i] && ((now / 120) & 1) == 0;
            float rh = row.height();

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xff13213a);
            canvas.drawRoundRect(row, 16, 16, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(flash ? 4 : 2);
            paint.setColor(flash ? item.color : withAlpha(item.color, 130));
            canvas.drawRoundRect(row, 16, 16, paint);
            paint.setStyle(Paint.Style.FILL);

            drawItemIcon(canvas, item, row.left + rh * 0.55f, row.centerY(), rh * 0.62f);

            float tx = row.left + rh * 1.08f;
            float maxW = buy.left - tx - 10;
            drawLabel(canvas, item.title, tx, row.top + rh * 0.34f, nameSize, Color.WHITE,
                    Paint.Align.LEFT, maxW);
            drawLabel(canvas, item.description, tx, row.top + rh * 0.58f, smallSize, 0xffa9c0da,
                    Paint.Align.LEFT, maxW);
            drawLabel(canvas, "Tienes: " + count, tx, row.top + rh * 0.82f, smallSize, item.color,
                    Paint.Align.LEFT, maxW);

            boolean full = count >= BlockBlastStore.MAX_ITEM_STACK;
            boolean affordable = coins >= item.price && !full;
            paint.setColor(affordable ? 0xff1fae5a : 0xff3a4558);
            canvas.drawRoundRect(buy, 14, 14, paint);
            if (full) {
                textFit(canvas, "MÁX", buy.centerX(), buy.centerY() + nameSize * 0.35f, nameSize,
                        0xffb5cbe4, buy.width() * 0.8f);
            } else {
                String price = String.valueOf(item.price);
                float ps = nameSize;
                textPaint.setTextSize(ps);
                float pwid = textPaint.measureText(price);
                float cr = ps * 0.45f;
                float tot = cr * 2 + 10 + pwid;
                float px = buy.centerX() - tot / 2f;
                drawCoin(canvas, px + cr, buy.centerY(), cr);
                drawLabel(canvas, price, px + cr * 2 + 10, buy.centerY() + ps * 0.35f, ps,
                        affordable ? Color.WHITE : 0xff8fa0b3, Paint.Align.LEFT, 0);
            }
        }

        float msgY = top + ph * 0.865f;
        if (shopMessage != null && now < shopMessageUntil) {
            textFit(canvas, shopMessage, cx, msgY, vw * 0.04f, shopMessageColor, pw * 0.92f);
        } else {
            textFit(canvas, "Gana monedas limpiando líneas. Los combos grandes regalan potenciadores.",
                    cx, msgY, smallSize, 0xff7f98b5, pw * 0.92f);
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff20c8e8);
        canvas.drawRoundRect(shopCloseRect, 14, 14, paint);
        textFit(canvas, "CERRAR", shopCloseRect.centerX(), shopCloseRect.centerY() + nameSize * 0.35f,
                nameSize, Color.WHITE, shopCloseRect.width() * 0.8f);
    }

    // ================================================================ sonido

    private void playSound(int start, int end, int duration, double volume) {
        if (synth != null) synth.playSound(start, end, duration, volume);
    }

    // ================================================================ superficie y layout

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        // La Activity llama a startGame(); si ya había partida (volvemos de segundo plano),
        // solo se reanuda el dibujo.
        if (hasGame) startLoop();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        calculateLayout(width, height);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        pauseGame();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        calculateLayout(w, h);
    }

    @Override
    protected void onDetachedFromWindow() {
        pauseGame();
        super.onDetachedFromWindow();
    }

    /**
     * Distribución vertical: HUD (12.5%) -> tablero cuadrado -> barra de potenciadores -> bandeja.
     * Todo sale de w y h, así que se adapta a cualquier pantalla sin superposiciones.
     */
    private void calculateLayout(int w, int h) {
        if (w <= 0 || h <= 0) return;
        synchronized (lock) {
            vw = w;
            vh = h;

            for (Bitmap b : blockCache.values()) b.recycle();
            blockCache.clear();

            bgPaint.setShader(new LinearGradient(0, 0, w, h,
                    new int[]{0xff111a35, 0xff070b17, 0xff150b24}, null, Shader.TileMode.CLAMP));

            float margin = w * 0.03f;
            int hudH = (int) (h * 0.125f);
            hudTitleY = h * 0.035f;
            hudLabelY = h * 0.066f;
            hudValueY = h * 0.108f;

            int maxBoard = Math.min((int) (w - 2 * margin), (int) (h * 0.50f));
            cellSize = Math.max(1, maxBoard / COLS);
            boardPixelSize = cellSize * COLS;
            boardLeft = (w - boardPixelSize) / 2;
            boardTop = hudH + (int) (h * 0.012f);
            boardRect.set(boardLeft - 6, boardTop - 6,
                    boardLeft + boardPixelSize + 6, boardTop + boardPixelSize + 6);

            // barra: potenciadores + botón de tienda
            int buttons = items.length + 1;
            float gap = w * 0.012f;
            float bw = (boardPixelSize - (buttons - 1) * gap) / buttons;
            float barTop = boardRect.bottom + h * 0.014f;
            float barH = Math.min(h * 0.09f, Math.max(cellSize * 1.3f, h * 0.07f));
            for (int i = 0; i < items.length; i++) {
                float l = boardLeft + i * (bw + gap);
                itemRects[i].set(l, barTop, l + bw, barTop + barH);
            }
            float sl = boardLeft + items.length * (bw + gap);
            shopBtnRect.set(sl, barTop, sl + bw, barTop + barH);

            // bandeja
            float dockTop = barTop + barH + h * 0.014f;
            dockRect.set(margin, dockTop, w - margin, h - h * 0.012f);
            float slotW = dockRect.width() / 3f;
            for (int i = 0; i < 3; i++) {
                dockSlots[i].set(dockRect.left + i * slotW, dockRect.top,
                        dockRect.left + (i + 1) * slotW, dockRect.bottom);
            }
            float gw = dockRect.width() * 0.55f;
            float gh = Math.min(dockRect.height() * 0.2f, cellSize * 0.9f);
            giveUpRect.set(dockRect.centerX() - gw / 2f, dockRect.bottom - gh - 8,
                    dockRect.centerX() + gw / 2f, dockRect.bottom - 8);

            // fin de partida
            gameOverPanel.set(w * 0.08f, h * 0.27f, w * 0.92f, h * 0.73f);
            float gph = gameOverPanel.height();
            float gpw = gameOverPanel.width();
            restartRect.set(gameOverPanel.left + gpw * 0.10f, gameOverPanel.top + gph * 0.63f,
                    gameOverPanel.right - gpw * 0.10f, gameOverPanel.top + gph * 0.78f);
            goShopRect.set(gameOverPanel.left + gpw * 0.10f, gameOverPanel.top + gph * 0.82f,
                    gameOverPanel.right - gpw * 0.10f, gameOverPanel.top + gph * 0.96f);

            // tienda
            shopPanel.set(w * 0.05f, h * 0.10f, w * 0.95f, h * 0.90f);
            float sph = shopPanel.height();
            float spw = shopPanel.width();
            float rowH = sph * 0.155f;
            float rowGap = sph * 0.012f;
            float rowTop = shopPanel.top + sph * 0.17f;
            for (int i = 0; i < items.length; i++) {
                float t = rowTop + i * (rowH + rowGap);
                shopRowRects[i].set(shopPanel.left + spw * 0.04f, t,
                        shopPanel.right - spw * 0.04f, t + rowH);
                float buyW = spw * 0.27f;
                float buyH = rowH * 0.46f;
                float right = shopRowRects[i].right - spw * 0.02f;
                shopBuyRects[i].set(right - buyW, t + (rowH - buyH) / 2f, right, t + (rowH + buyH) / 2f);
            }
            shopCloseRect.set(shopPanel.left + spw * 0.25f, shopPanel.top + sph * 0.89f,
                    shopPanel.right - spw * 0.25f, shopPanel.top + sph * 0.965f);
        }
    }
}
