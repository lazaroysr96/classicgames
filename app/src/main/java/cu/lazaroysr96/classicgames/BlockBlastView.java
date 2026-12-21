package cu.lazaroysr96.classicgames;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Block Blast arcade edition.
 * Canvas nativo, efectos de brillo/partículas y piezas variadas.
 * Conserva TetrisListener y AudioSynthesizer.
 */
public class BlockBlastView extends SurfaceView implements Runnable, SurfaceHolder.Callback {

    private static final int COLS = 10;
    private static final int ROWS = 10;

    private Thread gameThread;
    private volatile boolean isPlaying = false;
    private volatile boolean gameRunning = false;
    private boolean isGameOver = false;

    private TetrisListener listener;
    private AudioSynthesizer synth;

    private final int[][] board = new int[ROWS][COLS];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final List<Particle> particles = new ArrayList<Particle>();
    private final Random random = new Random();

    // Variantes: clásicos, barras, esquinas, diagonales, cruces y formas grandes.
    private final int[][][] possibleShapes = {
		{{1}},                                      // 1
		{{1, 1}},                                   // 2 horizontal
		{{1}, {1}},                                  // 2 vertical
		{{1, 1, 1}},                                // 3 horizontal
		{{1}, {1}, {1}},                             // 3 vertical
		{{1, 1, 1, 1}},                              // 4 horizontal
		{{1}, {1}, {1}, {1}},                        // 4 vertical
		{{1, 1, 1, 1, 1}},                           // 5 horizontal
		{{1}, {1}, {1}, {1}, {1}},                    // 5 vertical
		{{1, 1}, {1, 1}},                             // cuadrado 2x2
		{{1, 1, 1}, {1, 1, 1}},                       // rectángulo 3x2
		{{1, 1, 1}, {1, 1, 1}, {1, 1, 1}},             // cuadrado 3x3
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
		{{1, 0, 0}, {1, 1, 1}, {0, 0, 1}},             // forma irregular
		{{0, 1, 0}, {1, 1, 1}, {0, 1, 0}},             // cruz
		{{1, 1, 1, 1}, {1, 0, 0, 0}},                  // brazo
		{{1, 1, 1}, {1, 0, 1}, {1, 1, 1}}              // marco
    };

    private final int[] shapeColors = {
		0xffff5577, 0xff42e8a4, 0xff48a9ff, 0xffffd84a,
		0xffbd66ff, 0xff35e6e9, 0xffff974d, 0xff77e85d,
		0xfff36ad7, 0xff658bff, 0xffff7863, 0xff6ce1ff
    };

    private Piece[] dockPieces = new Piece[3];
    private Piece selectedCard;
    private int selectedCardIndex = -1;

    private float touchX, touchY;
    private float downX, downY;
    private float dragOffsetY;
    private int score;
    private int combo;
    private int bestCombo;
    private int lastClearedCount;
    private long lastClearTime;
    private long gameStartTime;

    private int cellSize;
    private int boardLeft;
    private int boardTop;
    private int boardPixelSize;
    private int dockTop;
    private int dockCellSize;

    private RectF boardRect = new RectF();
    private RectF dockRect = new RectF();
    private RectF restartRect = new RectF();

    private boolean showGameOver;
    private boolean validPreview;
    private int previewRow = -1;
    private int previewCol = -1;

    public class Piece {
        int[][] shape;
        int color;
        boolean available = true;

        Piece(int[][] shape, int color) {
            this.shape = copyShape(shape);
            this.color = color;
        }
    }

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

    public BlockBlastView(Context context) {
        super(context);
        getHolder().addCallback(this);
        setFocusable(true);

        synth = new AudioSynthesizer();
        synth.start();

        textPaint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.CENTER);

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1.2f);
        gridPaint.setColor(0x263e6a8c);
    }

    public void setTetrisListener(TetrisListener listener) {
        this.listener = listener;
    }

    public void startGame() {
        stopThread();
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) board[r][c] = 0;
        }

        score = 0;
        combo = 0;
        bestCombo = 0;
        lastClearedCount = 0;
        lastClearTime = 0;
        gameStartTime = SystemClock.elapsedRealtime();
        particles.clear();
        selectedCard = null;
        selectedCardIndex = -1;
        isGameOver = false;
        showGameOver = false;

        generateNewDockPieces();
        isPlaying = true;
        gameRunning = true;

        if (listener != null) {
            listener.onGameStart();
            listener.onScoreChanged(score);
        }

        gameThread = new Thread(this, "BlockBlastLoop");
        gameThread.start();
    }

    public void pauseGame() {
        isPlaying = false;
        stopThread();
    }

    private void stopThread() {
        gameRunning = false;
        Thread old = gameThread;
        if (old != null && old != Thread.currentThread()) {
            old.interrupt();
            try {
                old.join(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        gameThread = null;
    }

    private void generateNewDockPieces() {
        for (int i = 0; i < 3; i++) {
            int shapeIdx = random.nextInt(possibleShapes.length);
            dockPieces[i] = new Piece(possibleShapes[shapeIdx],
									  shapeColors[random.nextInt(shapeColors.length)]);
        }
        checkGameOver();
    }

    private boolean allDockPiecesUsed() {
        for (Piece piece : dockPieces) {
            if (piece != null && piece.available) return false;
        }
        return true;
    }

    private void checkGameOver() {
        if (allDockPiecesUsed()) {
            generateNewDockPieces();
            return;
        }

        boolean canPlaceAny = false;
        for (Piece piece : dockPieces) {
            if (piece != null && piece.available && canFitAnywhere(piece.shape)) {
                canPlaceAny = true;
                break;
            }
        }

        if (!canPlaceAny) {
            isPlaying = false;
            isGameOver = true;
            showGameOver = true;
            playSound(300, 100, 500, 0.5);
            if (listener != null) listener.onGameOver(score);
        }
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

    private int[][] copyShape(int[][] src) {
        int[][] dst = new int[src.length][];
        for (int r = 0; r < src.length; r++) dst[r] = src[r].clone();
        return dst;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();

        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                touchX = x;
                touchY = y;

                if (!isPlaying && restartRect.contains(x, y)) {
                    startGame();
                    return true;
                }

                if (!isPlaying) return true;

                if (selectedCard == null) {
                    int index = findDockPiece(x, y);
                    if (index >= 0) {
                        selectedCardIndex = index;
                        selectedCard = dockPieces[index];
                        dragOffsetY = Math.max(0, y - dockTop);
                        touchX = x;
                        touchY = y;
                        updatePreview(x, y);
                    }
                }
                invalidate();
                return true;

            case MotionEvent.ACTION_MOVE:
                if (selectedCard != null) {
                    touchX = x;
                    touchY = y;
                    updatePreview(x, y);
                    invalidate();
                }
                return true;

            case MotionEvent.ACTION_UP:
                if (selectedCard != null) {
                    updatePreview(x, y);
                    if (validPreview) {
                        placePiece(selectedCard, previewRow, previewCol);
                        selectedCard.available = false;
                        selectedCard = null;
                        selectedCardIndex = -1;
                        validPreview = false;

                        playSound(420, 820, 90, 0.28);
                        spawnPlacementParticles();
                        checkLinesAndClear();
                        checkGameOver();
                    } else {
                        selectedCard = null;
                        selectedCardIndex = -1;
                        validPreview = false;
                        playSound(180, 130, 80, 0.18);
                    }
                }
                invalidate();
                return true;
        }
        return true;
    }

    private int findDockPiece(float x, float y) {
        if (!dockRect.contains(x, y)) return -1;
        int section = getWidth() / 3;
        for (int i = 0; i < 3; i++) {
            if (dockPieces[i] != null && dockPieces[i].available) {
                float left = i * section;
                float right = left + section;
                if (x >= left && x <= right) return i;
            }
        }
        return -1;
    }

    private void updatePreview(float x, float y) {
        if (selectedCard == null || y < boardTop || y > boardTop + boardPixelSize) {
            validPreview = false;
            previewRow = previewCol = -1;
            return;
        }

        // La ficha se centra en el punto de contacto, compensando el dedo.
        float boardX = x - boardLeft;
        float boardY = y - boardTop - cellSize * 0.8f;
        previewCol = Math.round(boardX / cellSize - selectedCard.shape[0].length / 2f);
        previewRow = Math.round(boardY / cellSize - selectedCard.shape.length / 2f);
        validPreview = canPlacePiece(selectedCard.shape, previewRow, previewCol);
    }

    private void placePiece(Piece piece, int row, int col) {
        for (int r = 0; r < piece.shape.length; r++) {
            for (int c = 0; c < piece.shape[r].length; c++) {
                if (piece.shape[r][c] == 1) {
                    board[row + r][col + c] = piece.color;
                }
            }
        }
        score += countBlocks(piece.shape) * 10;
        if (listener != null) listener.onScoreChanged(score);
    }

    private int countBlocks(int[][] shape) {
        int count = 0;
        for (int[] row : shape) {
            for (int value : row) if (value != 0) count++;
        }
        return count;
    }

    private void spawnPlacementParticles() {
        if (selectedCard == null) return;
        for (int r = 0; r < selectedCard.shape.length; r++) {
            for (int c = 0; c < selectedCard.shape[r].length; c++) {
                if (selectedCard.shape[r][c] == 1) {
                    float px = boardLeft + (previewCol + c + 0.5f) * cellSize;
                    float py = boardTop + (previewRow + r + 0.5f) * cellSize;
                    for (int k = 0; k < 4; k++) particles.add(new Particle(px, py, selectedCard.color));
                }
            }
        }
    }

    private void checkLinesAndClear() {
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
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                if (fullRows[r] || fullCols[c]) {
                    if (board[r][c] != 0) {
                        float px = boardLeft + (c + 0.5f) * cellSize;
                        float py = boardTop + (r + 0.5f) * cellSize;
                        for (int k = 0; k < 6; k++) particles.add(new Particle(px, py, board[r][c]));
                        board[r][c] = 0;
                        cellsCleared++;
                    }
                }
            }
        }

        int totalLines = rowCount + colCount;
        if (cellsCleared > 0) {
            long now = SystemClock.elapsedRealtime();
            if (now - lastClearTime < 2500) combo++;
            else combo = 1;
            lastClearTime = now;
            bestCombo = Math.max(bestCombo, combo);
            lastClearedCount = totalLines;

            int lineBonus = 100 * totalLines;
            int comboBonus = Math.max(0, combo - 1) * 50;
            score += lineBonus + comboBonus + cellsCleared * 5;

            if (listener != null) listener.onScoreChanged(score);
            playSound(650, 1250, 220, 0.42);
        } else {
            combo = 0;
            lastClearedCount = 0;
        }
    }

    @Override
    public void run() {
        while (gameRunning) {
            if (!getHolder().getSurface().isValid()) {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
                continue;
            }

            Canvas canvas = null;
            try {
                canvas = getHolder().lockCanvas();
                if (canvas != null) {
                    synchronized (getHolder()) {
                        drawGame(canvas);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (canvas != null) getHolder().unlockCanvasAndPost(canvas);
            }

            try {
                Thread.sleep(16);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void drawGame(Canvas canvas) {
        drawBackground(canvas);
        drawHeader(canvas);
        drawBoard(canvas);
        drawDock(canvas);
        drawDraggedPiece(canvas);
        drawParticles(canvas);
        if (!isPlaying && isGameOver) drawGameOver(canvas);
    }

    private void drawBackground(Canvas canvas) {
        canvas.drawColor(0xff070b17);
        paint.setShader(new LinearGradient(0, 0, getWidth(), getHeight(),
										   new int[]{0xff111a35, 0xff070b17, 0xff150b24},
										   null, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        paint.setShader(null);

        paint.setColor(0x0d4dbdff);
        paint.setStrokeWidth(1);
        for (int x = -getHeight(); x < getWidth(); x += 34) {
            canvas.drawLine(x, 0, x + getHeight(), getHeight(), paint);
        }
    }

    private void drawHeader(Canvas canvas) {
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(Math.max(20, getWidth() * 0.055f));
        textPaint.setColor(0xff67eaff);
        textPaint.setShadowLayer(12, 0, 0, 0xff168cff);
        canvas.drawText("BLOCK BLAST", getWidth() / 2f, boardTop * 0.48f, textPaint);
        textPaint.clearShadowLayer();

        textPaint.setTextSize(Math.max(11, getWidth() * 0.032f));
        textPaint.setColor(0xffb5cbe4);
        canvas.drawText("SCORE", getWidth() * 0.22f, boardTop * 0.82f, textPaint);
        textPaint.setTextSize(Math.max(15, getWidth() * 0.042f));
        textPaint.setColor(Color.WHITE);
        canvas.drawText(String.valueOf(score), getWidth() * 0.22f, boardTop * 1.12f, textPaint);

        textPaint.setTextSize(Math.max(10, getWidth() * 0.028f));
        textPaint.setColor(combo > 1 ? 0xffffd84a : 0xff75a9d8);
        canvas.drawText(combo > 1 ? "COMBO x" + combo : "10 x 10", getWidth() * 0.78f,
						boardTop * 1.03f, textPaint);
    }

    private void drawBoard(Canvas canvas) {
        // Marco neon y panel de tablero.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff0c1425);
        canvas.drawRoundRect(boardRect, 10, 10, paint);

        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeWidth(6);
        glowPaint.setColor(0x3322cfff);
        canvas.drawRoundRect(boardRect, 10, 10, glowPaint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setColor(0xff3d79a8);
        canvas.drawRoundRect(boardRect, 10, 10, paint);
        paint.setStyle(Paint.Style.FILL);

        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                float x = boardLeft + c * cellSize;
                float y = boardTop + r * cellSize;
                RectF cell = new RectF(x, y, x + cellSize, y + cellSize);

                paint.setColor(0xff0a1020);
                canvas.drawRect(cell, paint);
                canvas.drawRect(cell, gridPaint);

                if (board[r][c] != 0) {
                    drawBlock(canvas, cell, board[r][c], false);
                }
            }
        }

        if (selectedCard != null && validPreview) {
            drawPlacementPreview(canvas);
        }
    }

    private void drawPlacementPreview(Canvas canvas) {
        for (int r = 0; r < selectedCard.shape.length; r++) {
            for (int c = 0; c < selectedCard.shape[r].length; c++) {
                if (selectedCard.shape[r][c] == 1) {
                    float x = boardLeft + (previewCol + c) * cellSize;
                    float y = boardTop + (previewRow + r) * cellSize;
                    RectF cell = new RectF(x + 2, y + 2, x + cellSize - 2, y + cellSize - 2);

                    paint.setColor(0x5538fff2);
                    canvas.drawRoundRect(cell, 5, 5, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2);
                    paint.setColor(0xff6effe9);
                    canvas.drawRoundRect(cell, 5, 5, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
            }
        }
    }

    private void drawBlock(Canvas canvas, RectF cell, int color, boolean active) {
        float pad = Math.max(2, cellSize * 0.07f);
        RectF block = new RectF(cell.left + pad, cell.top + pad,
								cell.right - pad, cell.bottom - pad);

        if (active) {
            glowPaint.setStyle(Paint.Style.FILL);
            glowPaint.setColor(0x5533ddff);
            canvas.drawRoundRect(block, 6, 6, glowPaint);
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(block.left, block.top, block.right, block.bottom,
										   brighten(color, 1.25f), darken(color, 0.68f), Shader.TileMode.CLAMP));
        canvas.drawRoundRect(block, Math.max(3, cellSize * 0.12f), Math.max(3, cellSize * 0.12f), paint);
        paint.setShader(null);

        // Brillo superior y pequeño reflejo lateral.
        paint.setColor(0x77ffffff);
        canvas.drawRoundRect(block.left + 2, block.top + 2, block.right - 2,
							 block.top + Math.max(3, cellSize * 0.13f), 3, 3, paint);
        paint.setColor(0x33ffffff);
        canvas.drawRect(block.left + 2, block.top + 2,
						block.left + Math.max(3, cellSize * 0.10f), block.bottom - 2, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1, cellSize * 0.04f));
        paint.setColor(darken(color, 0.45f));
        canvas.drawRoundRect(block, 5, 5, paint);
        paint.setStyle(Paint.Style.FILL);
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

    private void drawDock(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff101a2d);
        canvas.drawRoundRect(dockRect, 12, 12, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f);
        paint.setColor(0xff304d70);
        canvas.drawRoundRect(dockRect, 12, 12, paint);
        paint.setStyle(Paint.Style.FILL);

        textPaint.setTextSize(Math.max(10, getWidth() * 0.028f));
        textPaint.setColor(0xff9bb8d7);
        canvas.drawText("ELIGE UNA PIEZA", getWidth() / 2f, dockRect.top + 20, textPaint);

        int sectionWidth = getWidth() / 3;
        for (int i = 0; i < 3; i++) {
            if (dockPieces[i] == null || !dockPieces[i].available || dockPieces[i] == selectedCard) continue;

            float centerX = sectionWidth * i + sectionWidth / 2f;
            float centerY = dockRect.centerY() + 10;
            drawPieceCentered(canvas, dockPieces[i], centerX, centerY, dockCellSize);

            if (i < 2) {
                paint.setColor(0x223d79a8);
                canvas.drawLine(sectionWidth * (i + 1), dockRect.top + 28,
								sectionWidth * (i + 1), dockRect.bottom - 12, paint);
            }
        }
    }

    private void drawPieceCentered(Canvas canvas, Piece piece, float centerX, float centerY, int size) {
        int rows = piece.shape.length;
        int cols = piece.shape[0].length;
        float startX = centerX - cols * size / 2f;
        float startY = centerY - rows * size / 2f;

        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (piece.shape[r][c] == 1) {
                    RectF cell = new RectF(startX + c * size, startY + r * size,
										   startX + (c + 1) * size, startY + (r + 1) * size);
                    drawBlock(canvas, cell, piece.color, false);
                }
            }
        }
    }

    private void drawDraggedPiece(Canvas canvas) {
        if (selectedCard == null) return;

        int size = Math.max(12, (int) (cellSize * 0.82f));
        float startX = touchX - selectedCard.shape[0].length * size / 2f;
        float startY = touchY - selectedCard.shape.length * size / 2f - cellSize * 0.9f;

        // Sombra suave detrás de la pieza que se arrastra.
        paint.setColor(0x99060a12);
        canvas.drawRoundRect(startX - 5, startY - 5,
							 startX + selectedCard.shape[0].length * size + 5,
							 startY + selectedCard.shape.length * size + 5, 8, 8, paint);

        for (int r = 0; r < selectedCard.shape.length; r++) {
            for (int c = 0; c < selectedCard.shape[r].length; c++) {
                if (selectedCard.shape[r][c] == 1) {
                    RectF cell = new RectF(startX + c * size, startY + r * size,
										   startX + (c + 1) * size, startY + (r + 1) * size);
                    drawBlock(canvas, cell, selectedCard.color, true);
                }
            }
        }
    }

    private void drawParticles(Canvas canvas) {
        for (int i = particles.size() - 1; i >= 0; i--) {
            Particle p = particles.get(i);
            p.update();

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(p.color);
            paint.setAlpha(p.alpha);
            canvas.drawCircle(p.x, p.y, p.size, paint);

            paint.setColor(Color.WHITE);
            paint.setAlpha(p.alpha / 2);
            canvas.drawCircle(p.x, p.y, Math.max(1, p.size * 0.35f), paint);
            paint.setAlpha(255);

            if (p.life <= 0) particles.remove(i);
        }
    }

    private void drawGameOver(Canvas canvas) {
        paint.setColor(0xb9000000);
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);

        textPaint.setTextSize(Math.max(22, getWidth() * 0.06f));
        textPaint.setColor(0xffff607c);
        textPaint.setShadowLayer(12, 0, 0, 0xffff1745);
        canvas.drawText("SIN MOVIMIENTOS", getWidth() / 2f, getHeight() * 0.43f, textPaint);
        textPaint.clearShadowLayer();

        textPaint.setTextSize(Math.max(14, getWidth() * 0.04f));
        textPaint.setColor(Color.WHITE);
        canvas.drawText("PUNTUACION: " + score, getWidth() / 2f, getHeight() * 0.49f, textPaint);

        paint.setColor(0xff20c8e8);
        canvas.drawRoundRect(restartRect, 12, 12, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setColor(0xffa5f5ff);
        canvas.drawRoundRect(restartRect, 12, 12, paint);
        paint.setStyle(Paint.Style.FILL);

        textPaint.setTextSize(Math.max(13, getWidth() * 0.038f));
        textPaint.setColor(Color.WHITE);
        canvas.drawText("VOLVER A JUGAR", restartRect.centerX(),
						restartRect.centerY() + textPaint.getTextSize() * 0.35f, textPaint);
    }

    private void playSound(int start, int end, int duration, double volume) {
        if (synth != null) synth.playSound(start, end, duration, volume);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        // No iniciar automáticamente: la Activity llama a startGame().
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        calculateLayout(width, height);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        pauseGame();
    }

    private void calculateLayout(int w, int h) {
        if (w <= 0 || h <= 0) return;

        // Tablero cuadrado adaptable: se reserva espacio arriba y abajo para HUD y bandeja.
        int maxBoard = Math.min(w - 18, (int) (h * 0.61f));
        cellSize = Math.max(1, maxBoard / COLS);
        boardPixelSize = cellSize * COLS;
        boardLeft = (w - boardPixelSize) / 2;
        boardTop = (int) (h * 0.13f);

        boardRect.set(boardLeft - 5, boardTop - 5,
					  boardLeft + boardPixelSize + 5, boardTop + boardPixelSize + 5);

        dockTop = boardTop + boardPixelSize + (int) (h * 0.045f);
        dockRect.set(12, dockTop, w - 12, h - 12);
        dockCellSize = Math.max(8, Math.min(cellSize / 3, (int) (w / 18f)));

        restartRect.set(w * 0.18f, h * 0.57f, w * 0.82f, h * 0.64f);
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
}

