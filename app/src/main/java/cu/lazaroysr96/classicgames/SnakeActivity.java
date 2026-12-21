package cu.lazaroysr96.classicgames;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;

/**
 * Snake mejorado (Java 7+, API 21+, sin librerías).
 *
 * Controles:
 *  - Deslizar el dedo: cambia la dirección (se pueden encadenar giros sin levantar el dedo).
 *  - Toque corto: dispara en la dirección actual (cuesta SHOT_COST puntos).
 *
 * Reglas:
 *  - El muro exterior mata.
 *  - Ladrillo: se rompe, pero la serpiente pierde BRICK_DAMAGE segmentos de cola.
 *  - Enemigo que la alcanza: explota y le quita ENEMY_DAMAGE segmentos de cola.
 *  - Si la cola llega a cero, la serpiente muere.
 */
public class SnakeActivity extends Activity {

    private SnakeGameView gameView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        gameView = new SnakeGameView(this);
        setContentView(gameView);
        if (getActionBar() != null) {
            getActionBar().hide();
        }
        enterImmersiveMode();
    }

    // Pantalla completa: el juego usa todo el alto/ancho disponible
    private void enterImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enterImmersiveMode();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        gameView.pause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        gameView.resume();
    }

    // =====================================================================
    //  Vista del juego
    // =====================================================================
    static class SnakeGameView extends SurfaceView implements Runnable {

        // ---------- Parámetros ajustables ----------
        // Mundo y cámara
        private static final int WORLD_COLS = 40;
        private static final int WORLD_ROWS = 40;
        private static final float VIEW_CELLS_SHORT_SIDE = 12f; // casillas visibles en el lado corto de la pantalla
        private static final float CAMERA_MARGIN = 0.6f;        // casillas de "afuera" visibles junto al muro
        private static final float CAMERA_SMOOTHING = 10f;      // mayor = cámara más pegada a la serpiente

        // Serpiente
        private static final int START_LENGTH = 5;
        private static final int SNAKE_STEP_MS = 125;           // 8 pasos por segundo (igual que el original)
        private static final int FOOD_POINTS = 10;

        // Ladrillos
        private static final int BRICK_WALLS = 30;              // cantidad de tiras de ladrillos
        private static final int BRICK_SAFE_RADIUS = 5;         // zona sin ladrillos alrededor del inicio
        private static final int BRICK_DAMAGE = 1;              // segmentos de cola perdidos por ladrillo

        // Enemigos y disparos
        private static final int MAX_ENEMIES = 6;
        private static final int ENEMY_DAMAGE = 2;              // segmentos de cola perdidos por contacto
        private static final int ENEMY_SPAWN_MS = 5000;
        private static final int ENEMY_MIN_SPAWN_DIST = 10;     // distancia mínima (casillas) a la cabeza al aparecer
        private static final float ENEMY_RANDOMNESS = 0.2f;     // probabilidad de moverse al azar (evita atascos)
        private static final int SHOT_COST = 5;                 // puntos por disparo
        private static final int KILL_REWARD = 10;              // puntos por enemigo eliminado
        private static final float BULLET_SPEED = 20f;          // casillas por segundo
        private static final float BULLET_RANGE = 14f;          // casillas

        // Entrada
        private static final int TAP_MAX_MS = 300;
        private static final int RESTART_DELAY_MS = 600;
        private static final int MAX_QUEUED_TURNS = 3;
        private static final int MAX_PARTICLES = 250;

        // Estados
        private static final int STATE_READY = 0;
        private static final int STATE_PLAYING = 1;
        private static final int STATE_GAME_OVER = 2;

        // Direcciones: 0 arriba, 1 derecha, 2 abajo, 3 izquierda
        private static final int[] DX = {0, 1, 0, -1};
        private static final int[] DY = {-1, 0, 1, 0};

        // Colores
        private static final int COLOR_OUTSIDE = Color.parseColor("#0E0B1F");
        private static final int COLOR_FIELD = Color.parseColor("#1F1A3A");
        private static final int COLOR_GRID = Color.parseColor("#2A2450");
        private static final int COLOR_WALL = Color.parseColor("#7C4DFF");
        private static final int COLOR_WALL_LIGHT = Color.parseColor("#B388FF");
        private static final int COLOR_FOOD = Color.parseColor("#FF5252");
        private static final int COLOR_HEAD = Color.parseColor("#00E676");
        private static final int COLOR_BODY_NEAR = Color.parseColor("#4CAF50");
        private static final int COLOR_BODY_FAR = Color.parseColor("#1B5E20");
        private static final int COLOR_ENEMY = Color.parseColor("#E040FB");
        private static final int COLOR_ENEMY_DARK = Color.parseColor("#6A1B9A");
        private static final int COLOR_BULLET = Color.parseColor("#FFEB3B");
        private static final int COLOR_MORTAR = Color.parseColor("#5C2E22");
        private static final int[] COLOR_BRICKS = {
            Color.parseColor("#B5533C"),
            Color.parseColor("#A3472F"),
            Color.parseColor("#C2603F")
        };

        // ---------- Hilo y dibujo ----------
        private Thread gameThread;
        private final SurfaceHolder surfaceHolder;
        private volatile boolean playing;
        private final Paint paint = new Paint();
        private final RectF rect = new RectF();
        private final Random random = new Random();

        // ---------- Pantalla y cámara (unidades de cámara = casillas) ----------
        private int screenW, screenH;
        private float cell;          // tamaño de una casilla en píxeles
        private float viewW, viewH;  // casillas visibles en cada eje (pueden ser fraccionarias)
        private float camX, camY;    // esquina superior izquierda de la cámara, en casillas
        private boolean snapCamera = true;
        private final float swipeThreshold;

        // ---------- Mundo ----------
        private final boolean[][] bricks = new boolean[WORLD_COLS][WORLD_ROWS];
        private final ArrayList<Point> snake = new ArrayList<Point>();
        private final int[] prevX = new int[WORLD_COLS * WORLD_ROWS + 1]; // posiciones previas (interpolación)
        private final int[] prevY = new int[WORLD_COLS * WORLD_ROWS + 1];
        private int prevSize;
        private volatile int direction = 1;
        private Point food = new Point(0, 0);
        private final ArrayList<Enemy> enemies = new ArrayList<Enemy>();
        private final ArrayList<Bullet> bullets = new ArrayList<Bullet>();
        private final ArrayList<Particle> particles = new ArrayList<Particle>();
        private final int[] enemyCandidates = new int[4];

        // ---------- Estado de partida ----------
        private int state = STATE_READY;
        private boolean fresh = true;
        private int score = 0;
        private long gameOverTime;
        private float tickAccum, enemyAccum, spawnAccum;
        private float snakeT = 1f, enemyT = 1f;
        private float animTime;
        private String hudMessage;
        private long hudMessageUntil;

        // ---------- Entrada (hilo de UI -> hilo de juego) ----------
        private final Object inputLock = new Object();
        private final int[] dirQueue = new int[MAX_QUEUED_TURNS];
        private int dirQueueSize;
        private boolean tapRequested, swipeRequested;
        private float downX, downY, anchorX, anchorY;
        private long downTime;
        private boolean swiped;

        public SnakeGameView(Context context) {
            super(context);
            surfaceHolder = getHolder();
            paint.setAntiAlias(true);
            swipeThreshold = 24f * context.getResources().getDisplayMetrics().density;
            resetGame();
        }

        // =================================================================
        //  Ciclo de vida
        // =================================================================
        public void resume() {
            playing = true;
            gameThread = new Thread(this);
            gameThread.start();
        }

        public void pause() {
            playing = false;
            if (gameThread != null) {
                try {
                    gameThread.join();
                } catch (InterruptedException e) {
                }
                gameThread = null;
            }
            // Al volver de segundo plano se espera un gesto antes de continuar
            if (state == STATE_PLAYING) {
                state = STATE_READY;
            }
        }

        @Override
        public void run() {
            long last = System.nanoTime();
            while (playing) {
                long frameStart = System.nanoTime();
                float dt = (frameStart - last) / 1000000000f;
                last = frameStart;
                if (dt > 0.05f) dt = 0.05f; // evita saltos tras una pausa larga

                if (ensureLayout() && surfaceHolder.getSurface().isValid()) {
                    update(dt);
                    draw();
                }

                long elapsedMs = (System.nanoTime() - frameStart) / 1000000L;
                long sleepMs = 16L - elapsedMs; // ~60 FPS
                if (sleepMs > 0) {
                    try {
                        Thread.sleep(sleepMs);
                    } catch (InterruptedException e) {
                    }
                }
            }
        }

        // =================================================================
        //  Proporciones de pantalla
        // =================================================================
        // Siempre se ven VIEW_CELLS_SHORT_SIDE casillas en el lado corto de la pantalla y
        // las casillas son cuadradas: en cualquier tamaño/orientación se mantiene la proporción.
        private boolean ensureLayout() {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return false;
            if (w != screenW || h != screenH) {
                screenW = w;
                screenH = h;
                cell = Math.min(w, h) / VIEW_CELLS_SHORT_SIDE;
                viewW = w / cell;
                viewH = h / cell;
                snapCamera = true;
            }
            return true;
        }

        // =================================================================
        //  Lógica
        // =================================================================
        private void update(float dt) {
            animTime += dt;
            long now = SystemClock.uptimeMillis();
            float dtMs = dt * 1000f;

            boolean tap;
            boolean swipe;
            synchronized (inputLock) {
                tap = tapRequested;
                swipe = swipeRequested;
                tapRequested = false;
                swipeRequested = false;
            }

            if (state == STATE_READY) {
                if (tap || swipe) {
                    state = STATE_PLAYING;
                    fresh = false;
                    tickAccum = SNAKE_STEP_MS; // primer paso inmediato
                }
            } else if (state == STATE_GAME_OVER) {
                if (tap && now - gameOverTime > RESTART_DELAY_MS) {
                    resetGame();
                }
            } else if (state == STATE_PLAYING) {
                if (tap) tryShoot();
                updateWorld(dtMs, dt);
            }

            if (state != STATE_PLAYING) {
                snakeT = 1f;
                enemyT = 1f;
            }

            updateParticles(dt);
            updateCamera(dt);
        }

        private void updateWorld(float dtMs, float dt) {
            // Pasos de la serpiente (rejilla)
            tickAccum += dtMs;
            while (tickAccum >= SNAKE_STEP_MS && state == STATE_PLAYING) {
                tickAccum -= SNAKE_STEP_MS;
                stepSnake();
            }

            // Pasos de los enemigos (más lentos; se aceleran un poco con los puntos)
            int enemyStepMs = currentEnemyStepMs();
            enemyAccum += dtMs;
            while (enemyAccum >= enemyStepMs && state == STATE_PLAYING) {
                enemyAccum -= enemyStepMs;
                stepEnemies();
            }

            // Factores de interpolación para dibujar movimiento fluido entre pasos
            snakeT = clamp01(tickAccum / SNAKE_STEP_MS);
            enemyT = clamp01(enemyAccum / enemyStepMs);

            if (state == STATE_PLAYING) {
                spawnAccum += dtMs;
                if (spawnAccum >= ENEMY_SPAWN_MS) {
                    spawnAccum = 0;
                    if (enemies.size() < maxEnemies()) spawnEnemy();
                }
                updateBullets(dt);
            }
        }

        private int currentEnemyStepMs() {
            return Math.max(120, 210 - score / 4);
        }

        private int maxEnemies() {
            return Math.min(MAX_ENEMIES, 2 + score / 80);
        }

        private void resetGame() {
            synchronized (inputLock) {
                dirQueueSize = 0;
                tapRequested = false;
                swipeRequested = false;
            }
            int cx = WORLD_COLS / 2;
            int cy = WORLD_ROWS / 2;
            snake.clear();
            for (int i = 0; i < START_LENGTH; i++) {
                snake.add(new Point(cx - i, cy));
            }
            direction = 1;
            savePrev();
            generateBricks(cx, cy);
            enemies.clear();
            bullets.clear();
            particles.clear();
            spawnFood();
            for (int i = 0; i < 2; i++) spawnEnemy();
            score = 0;
            tickAccum = 0;
            enemyAccum = 0;
            spawnAccum = 0;
            snakeT = 1f;
            enemyT = 1f;
            hudMessage = null;
            fresh = true;
            state = STATE_READY;
            snapCamera = true;
        }

        private void savePrev() {
            prevSize = snake.size();
            for (int i = 0; i < prevSize; i++) {
                prevX[i] = snake.get(i).x;
                prevY[i] = snake.get(i).y;
            }
        }

        // Tiras de 1 a 4 ladrillos, horizontales o verticales, lejos del punto de inicio
        private void generateBricks(int startX, int startY) {
            for (int x = 0; x < WORLD_COLS; x++) {
                Arrays.fill(bricks[x], false);
            }
            int placed = 0;
            int attempts = 0;
            while (placed < BRICK_WALLS && attempts < 600) {
                attempts++;
                int len = 1 + random.nextInt(4);
                boolean horizontal = random.nextBoolean();
                int x = random.nextInt(WORLD_COLS);
                int y = random.nextInt(WORLD_ROWS);
                boolean ok = true;
                for (int i = 0; i < len && ok; i++) {
                    int bx = x + (horizontal ? i : 0);
                    int by = y + (horizontal ? 0 : i);
                    if (bx >= WORLD_COLS || by >= WORLD_ROWS) {
                        ok = false;
                    } else if (Math.abs(bx - startX) <= BRICK_SAFE_RADIUS
                               && Math.abs(by - startY) <= BRICK_SAFE_RADIUS) {
                        ok = false;
                    }
                }
                if (!ok) continue;
                for (int i = 0; i < len; i++) {
                    bricks[x + (horizontal ? i : 0)][y + (horizontal ? 0 : i)] = true;
                }
                placed++;
            }
        }

        private void spawnFood() {
            for (int tries = 0; tries < 500; tries++) {
                int x = random.nextInt(WORLD_COLS);
                int y = random.nextInt(WORLD_ROWS);
                if (bricks[x][y] || snakeOccupies(x, y) || enemyAt(x, y, null)) continue;
                food = new Point(x, y);
                return;
            }
        }

        private void spawnEnemy() {
            Point head = snake.get(0);
            for (int tries = 0; tries < 200; tries++) {
                int x = random.nextInt(WORLD_COLS);
                int y = random.nextInt(WORLD_ROWS);
                int dist = Math.abs(x - head.x) + Math.abs(y - head.y);
                if (dist < ENEMY_MIN_SPAWN_DIST) continue;
                if (bricks[x][y] || snakeOccupies(x, y) || enemyAt(x, y, null)) continue;
                if (x == food.x && y == food.y) continue;
                enemies.add(new Enemy(x, y, random.nextFloat() * 6.28f));
                return;
            }
        }

        private boolean snakeOccupies(int x, int y) {
            for (int i = 0; i < snake.size(); i++) {
                Point p = snake.get(i);
                if (p.x == x && p.y == y) return true;
            }
            return false;
        }

        private boolean enemyAt(int x, int y, Enemy ignore) {
            for (int i = 0; i < enemies.size(); i++) {
                Enemy e = enemies.get(i);
                if (e != ignore && e.x == x && e.y == y) return true;
            }
            return false;
        }

        // ---------- Un paso de la serpiente ----------
        private void stepSnake() {
            // Aplicar el siguiente giro pendiente (si lo hay)
            synchronized (inputLock) {
                if (dirQueueSize > 0) {
                    direction = dirQueue[0];
                    for (int i = 1; i < dirQueueSize; i++) {
                        dirQueue[i - 1] = dirQueue[i];
                    }
                    dirQueueSize--;
                }
            }

            Point head = snake.get(0);
            int nx = head.x + DX[direction];
            int ny = head.y + DY[direction];

            // Muro exterior
            if (nx < 0 || nx >= WORLD_COLS || ny < 0 || ny >= WORLD_ROWS) {
                gameOver();
                return;
            }

            boolean hitBrick = bricks[nx][ny];
            boolean grow = (nx == food.x && ny == food.y);

            // Colisión consigo misma (la punta de la cola se libera al avanzar, salvo que crezca)
            int limit = grow ? snake.size() : snake.size() - 1;
            for (int i = 0; i < limit; i++) {
                Point p = snake.get(i);
                if (p.x == nx && p.y == ny) {
                    gameOver();
                    return;
                }
            }

            savePrev();
            snake.add(0, new Point(nx, ny));
            if (grow) {
                score += FOOD_POINTS;
                playTone(600, 100);
                burst(nx + 0.5f, ny + 0.5f, COLOR_BULLET, 14);
                spawnFood();
            } else {
                snake.remove(snake.size() - 1);
            }

            if (hitBrick) {
                bricks[nx][ny] = false;
                burst(nx + 0.5f, ny + 0.5f, COLOR_BRICKS[0], 12);
                playTone(220, 90);
                damageSnake(BRICK_DAMAGE);
                if (state == STATE_GAME_OVER) return;
            }

            checkEnemyContacts();
        }

        // Quita segmentos desde la punta de la cola; si no queda cola, muere
        private void damageSnake(int segments) {
            int remove = Math.min(segments, snake.size() - 1);
            for (int i = 0; i < remove; i++) {
                Point p = snake.remove(snake.size() - 1);
                burst(p.x + 0.5f, p.y + 0.5f, COLOR_BODY_NEAR, 6);
            }
            if (snake.size() <= 1) {
                gameOver();
            }
        }

        private void gameOver() {
            state = STATE_GAME_OVER;
            gameOverTime = SystemClock.uptimeMillis();
            Point h = snake.get(0);
            burst(h.x + 0.5f, h.y + 0.5f, COLOR_HEAD, 24);
            playTone(150, 300);
        }

        // ---------- Enemigos ----------
        private void stepEnemies() {
            Point head = snake.get(0);
            for (int i = 0; i < enemies.size(); i++) {
                Enemy e = enemies.get(i);
                e.px = e.x;
                e.py = e.y;

                int dx = head.x - e.x;
                int dy = head.y - e.y;
                int primary;
                int secondary;
                if (Math.abs(dx) >= Math.abs(dy)) {
                    primary = dx > 0 ? 1 : 3;
                    secondary = (dy == 0) ? (random.nextBoolean() ? 0 : 2) : (dy > 0 ? 2 : 0);
                } else {
                    primary = dy > 0 ? 2 : 0;
                    secondary = (dx == 0) ? (random.nextBoolean() ? 1 : 3) : (dx > 0 ? 1 : 3);
                }

                enemyCandidates[0] = random.nextFloat() < ENEMY_RANDOMNESS ? random.nextInt(4) : primary;
                enemyCandidates[1] = primary;
                enemyCandidates[2] = secondary;
                enemyCandidates[3] = (secondary + 2) % 4;

                for (int k = 0; k < 4; k++) {
                    int d = enemyCandidates[k];
                    int nx = e.x + DX[d];
                    int ny = e.y + DY[d];
                    if (nx < 0 || nx >= WORLD_COLS || ny < 0 || ny >= WORLD_ROWS) continue;
                    if (bricks[nx][ny] || enemyAt(nx, ny, e)) continue;
                    e.x = nx;
                    e.y = ny;
                    break;
                }
            }
            checkEnemyContacts();
        }

        // Un enemigo que toca cualquier segmento explota y hiere a la serpiente
        private void checkEnemyContacts() {
            for (int i = enemies.size() - 1; i >= 0; i--) {
                Enemy e = enemies.get(i);
                if (snakeOccupies(e.x, e.y)) {
                    enemies.remove(i);
                    burst(e.x + 0.5f, e.y + 0.5f, COLOR_ENEMY, 16);
                    playTone(180, 150);
                    damageSnake(ENEMY_DAMAGE);
                    if (state == STATE_GAME_OVER) return;
                }
            }
        }

        // ---------- Disparos ----------
        private void tryShoot() {
            if (score < SHOT_COST) {
                showMessage("Necesitas " + SHOT_COST + " puntos para disparar");
                playTone(120, 80);
                return;
            }
            score -= SHOT_COST;
            Point head = snake.get(0);
            float hx = lerp(prevX[0], head.x, snakeT) + 0.5f;
            float hy = lerp(prevY[0], head.y, snakeT) + 0.5f;
            int d = direction;
            bullets.add(new Bullet(hx + DX[d] * 0.5f, hy + DY[d] * 0.5f, DX[d], DY[d]));
            playTone(900, 50);
        }

        private void updateBullets(float dt) {
            for (int i = bullets.size() - 1; i >= 0; i--) {
                Bullet b = bullets.get(i);
                float remaining = BULLET_SPEED * dt;
                boolean dead = false;
                // Sub-pasos para que la bala no atraviese enemigos ni ladrillos
                while (remaining > 0f && !dead) {
                    float step = Math.min(remaining, 0.25f);
                    remaining -= step;
                    b.x += b.dx * step;
                    b.y += b.dy * step;
                    b.dist += step;

                    int cx = (int) Math.floor(b.x);
                    int cy = (int) Math.floor(b.y);
                    if (cx < 0 || cx >= WORLD_COLS || cy < 0 || cy >= WORLD_ROWS
                        || bricks[cx][cy] || b.dist > BULLET_RANGE) {
                        burst(b.x, b.y, COLOR_BULLET, 4);
                        dead = true;
                        break;
                    }

                    for (int j = enemies.size() - 1; j >= 0; j--) {
                        Enemy e = enemies.get(j);
                        float ex = enemyX(e) + 0.5f;
                        float ey = enemyY(e) + 0.5f;
                        float ddx = b.x - ex;
                        float ddy = b.y - ey;
                        if (ddx * ddx + ddy * ddy < 0.55f * 0.55f) {
                            enemies.remove(j);
                            score += KILL_REWARD;
                            burst(ex, ey, COLOR_ENEMY, 16);
                            playTone(400, 120);
                            dead = true;
                            break;
                        }
                    }
                }
                if (dead) bullets.remove(i);
            }
        }

        private void showMessage(String msg) {
            hudMessage = msg;
            hudMessageUntil = SystemClock.uptimeMillis() + 1500;
        }

        // ---------- Partículas ----------
        private void burst(float cx, float cy, int color, int count) {
            for (int i = 0; i < count && particles.size() < MAX_PARTICLES; i++) {
                double a = random.nextDouble() * Math.PI * 2.0;
                float sp = 2f + random.nextFloat() * 5f;
                particles.add(new Particle(cx, cy,
                                           (float) Math.cos(a) * sp, (float) Math.sin(a) * sp,
                                           color, 1.5f + random.nextFloat() * 1.5f));
            }
        }

        private void updateParticles(float dt) {
            for (int i = particles.size() - 1; i >= 0; i--) {
                Particle p = particles.get(i);
                p.x += p.vx * dt;
                p.y += p.vy * dt;
                p.life -= p.decay * dt;
                if (p.life <= 0f) particles.remove(i);
            }
        }

        // ---------- Cámara ----------
        private void updateCamera(float dt) {
            Point head = snake.get(0);
            float hx = lerp(prevX[0], head.x, snakeT) + 0.5f;
            float hy = lerp(prevY[0], head.y, snakeT) + 0.5f;
            float tx = clampCamera(hx - viewW / 2f, WORLD_COLS, viewW);
            float ty = clampCamera(hy - viewH / 2f, WORLD_ROWS, viewH);
            if (snapCamera) {
                camX = tx;
                camY = ty;
                snapCamera = false;
                return;
            }
            float k = 1f - (float) Math.exp(-CAMERA_SMOOTHING * dt);
            camX += (tx - camX) * k;
            camY += (ty - camY) * k;
        }

        // Limita la cámara al mundo; si el mundo cabe entero en pantalla, lo centra
        private float clampCamera(float v, int worldSize, float viewSize) {
            float total = worldSize + 2f * CAMERA_MARGIN;
            if (viewSize >= total) return (worldSize - viewSize) / 2f;
            return Math.max(-CAMERA_MARGIN, Math.min(v, worldSize + CAMERA_MARGIN - viewSize));
        }

        // ---------- Utilidades ----------
        private float enemyX(Enemy e) {
            return lerp(e.px, e.x, enemyT);
        }

        private float enemyY(Enemy e) {
            return lerp(e.py, e.y, enemyT);
        }

        private static float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }

        private static float clamp01(float v) {
            return v < 0f ? 0f : (v > 1f ? 1f : v);
        }

        private static int lerpColor(int a, int b, float t) {
            int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
            int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
            int r = (int) (ar + (br - ar) * t);
            int g = (int) (ag + (bg - ag) * t);
            int bl = (int) (ab + (bb - ab) * t);
            return 0xFF000000 | (r << 16) | (g << 8) | bl;
        }

        // =================================================================
        //  Dibujo
        // =================================================================
        private void draw() {
            Canvas canvas = surfaceHolder.lockCanvas();
            if (canvas == null) return;
            try {
                render(canvas);
            } finally {
                surfaceHolder.unlockCanvasAndPost(canvas);
            }
        }

        private void render(Canvas canvas) {
            canvas.drawColor(COLOR_OUTSIDE);

            // Mundo (se desplaza con la cámara)
            canvas.save();
            canvas.translate(-camX * cell, -camY * cell);

            int c0 = Math.max(0, (int) Math.floor(camX));
            int c1 = Math.min(WORLD_COLS, (int) Math.ceil(camX + viewW));
            int r0 = Math.max(0, (int) Math.floor(camY));
            int r1 = Math.min(WORLD_ROWS, (int) Math.ceil(camY + viewH));

            drawField(canvas, c0, c1, r0, r1);
            drawBricks(canvas, c0, c1, r0, r1);
            drawFood(canvas);
            drawEnemies(canvas);
            drawSnake(canvas);
            drawBullets(canvas);
            drawParticles(canvas);

            canvas.restore();

            // Interfaz (fija en pantalla)
            drawHud(canvas);
            drawMinimap(canvas);
            if (state == STATE_READY) {
                drawReadyOverlay(canvas);
            } else if (state == STATE_GAME_OVER) {
                drawGameOverOverlay(canvas);
            }
        }

        private void drawField(Canvas canvas, int c0, int c1, int r0, int r1) {
            float w = WORLD_COLS * cell;
            float h = WORLD_ROWS * cell;

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(COLOR_FIELD);
            canvas.drawRect(0f, 0f, w, h, paint);

            // Cuadrícula (solo la parte visible)
            paint.setColor(COLOR_GRID);
            paint.setStrokeWidth(Math.max(1f, cell * 0.02f));
            for (int c = c0; c <= c1; c++) {
                canvas.drawLine(c * cell, r0 * cell, c * cell, r1 * cell, paint);
            }
            for (int r = r0; r <= r1; r++) {
                canvas.drawLine(c0 * cell, r * cell, c1 * cell, r * cell, paint);
            }

            // Muro que delimita el área de juego
            float sw = cell * 0.35f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(sw);
            paint.setColor(COLOR_WALL);
            canvas.drawRect(-sw / 2f, -sw / 2f, w + sw / 2f, h + sw / 2f, paint);
            paint.setStrokeWidth(Math.max(1f, cell * 0.05f));
            paint.setColor(COLOR_WALL_LIGHT);
            canvas.drawRect(0f, 0f, w, h, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawBricks(Canvas canvas, int c0, int c1, int r0, int r1) {
            paint.setStyle(Paint.Style.FILL);
            paint.setStrokeWidth(Math.max(1f, cell * 0.06f));
            float inset = cell * 0.03f;
            for (int x = c0; x < c1; x++) {
                for (int y = r0; y < r1; y++) {
                    if (!bricks[x][y]) continue;
                    float px = x * cell;
                    float py = y * cell;
                    float mid = py + cell / 2f;
                    paint.setColor(COLOR_BRICKS[(x * 7 + y * 13) % COLOR_BRICKS.length]);
                    canvas.drawRect(px + inset, py + inset, px + cell - inset, py + cell - inset, paint);
                    // Juntas de mortero: dos hileras con ladrillos desfasados
                    paint.setColor(COLOR_MORTAR);
                    canvas.drawLine(px + inset, mid, px + cell - inset, mid, paint);
                    canvas.drawLine(px + cell / 2f, py + inset, px + cell / 2f, mid, paint);
                    canvas.drawLine(px + cell / 4f, mid, px + cell / 4f, py + cell - inset, paint);
                    canvas.drawLine(px + cell * 0.75f, mid, px + cell * 0.75f, py + cell - inset, paint);
                }
            }
        }

        private void drawFood(Canvas canvas) {
            float pulse = 1f + 0.08f * (float) Math.sin(animTime * 6f);
            float cx = (food.x + 0.5f) * cell;
            float cy = (food.y + 0.5f) * cell;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(COLOR_FOOD);
            canvas.drawCircle(cx, cy, cell * 0.36f * pulse, paint);
            paint.setColor(0x66FFFFFF);
            canvas.drawCircle(cx - cell * 0.1f, cy - cell * 0.1f, cell * 0.1f, paint);
        }

        private void drawSnake(Canvas canvas) {
            int n = snake.size();
            float inset = cell * 0.05f;
            float radius = cell * 0.25f;
            paint.setStyle(Paint.Style.FILL);
            float headX = 0f;
            float headY = 0f;
            for (int i = n - 1; i >= 0; i--) { // de la cola a la cabeza
                Point p = snake.get(i);
                int pi = Math.min(i, prevSize - 1);
                float sx = lerp(prevX[pi], p.x, snakeT);
                float sy = lerp(prevY[pi], p.y, snakeT);
                if (i == 0) {
                    paint.setColor(COLOR_HEAD);
                    headX = sx;
                    headY = sy;
                } else {
                    float f = n > 1 ? (float) i / (n - 1) : 0f;
                    paint.setColor(lerpColor(COLOR_BODY_NEAR, COLOR_BODY_FAR, f));
                }
                rect.set(sx * cell + inset, sy * cell + inset,
                         (sx + 1f) * cell - inset, (sy + 1f) * cell - inset);
                canvas.drawRoundRect(rect, radius, radius, paint);
            }

            // Ojos orientados según la dirección
            float cx = (headX + 0.5f) * cell;
            float cy = (headY + 0.5f) * cell;
            int d = direction;
            float fx = DX[d];
            float fy = DY[d];
            float perpX = -fy;
            float perpY = fx;
            for (int side = -1; side <= 1; side += 2) {
                float ex = cx + fx * cell * 0.15f + perpX * side * cell * 0.2f;
                float ey = cy + fy * cell * 0.15f + perpY * side * cell * 0.2f;
                paint.setColor(Color.WHITE);
                canvas.drawCircle(ex, ey, cell * 0.12f, paint);
                paint.setColor(Color.BLACK);
                canvas.drawCircle(ex + fx * cell * 0.04f, ey + fy * cell * 0.04f, cell * 0.06f, paint);
            }
        }

        private void drawEnemies(Canvas canvas) {
            if (enemies.isEmpty()) return;
            Point head = snake.get(0);
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < enemies.size(); i++) {
                Enemy e = enemies.get(i);
                float ex = enemyX(e);
                float ey = enemyY(e);
                float cx = (ex + 0.5f) * cell;
                float cy = (ey + 0.5f) * cell;
                float wobble = 1f + 0.06f * (float) Math.sin(animTime * 10f + e.phase);
                float r = cell * 0.4f * wobble;

                // Pinchos giratorios
                paint.setColor(COLOR_ENEMY_DARK);
                for (int k = 0; k < 8; k++) {
                    float a = (float) (k * Math.PI / 4.0) + animTime * 2f;
                    canvas.drawCircle(cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r,
                                      cell * 0.08f, paint);
                }
                // Cuerpo
                paint.setColor(COLOR_ENEMY);
                canvas.drawCircle(cx, cy, r, paint);

                // Ojos que miran hacia la serpiente
                float lx = head.x - ex;
                float ly = head.y - ey;
                float len = (float) Math.sqrt(lx * lx + ly * ly);
                if (len > 0.001f) {
                    lx /= len;
                    ly /= len;
                } else {
                    lx = 0f;
                    ly = 0f;
                }
                for (int side = -1; side <= 1; side += 2) {
                    float eyeX = cx + side * cell * 0.15f;
                    float eyeY = cy - cell * 0.05f;
                    paint.setColor(Color.WHITE);
                    canvas.drawCircle(eyeX, eyeY, cell * 0.11f, paint);
                    paint.setColor(Color.BLACK);
                    canvas.drawCircle(eyeX + lx * cell * 0.05f, eyeY + ly * cell * 0.05f, cell * 0.055f, paint);
                }
            }
        }

        private void drawBullets(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < bullets.size(); i++) {
                Bullet b = bullets.get(i);
                paint.setColor(0x66FFEB3B);
                canvas.drawCircle(b.x * cell, b.y * cell, cell * 0.28f, paint);
                paint.setColor(COLOR_BULLET);
                canvas.drawCircle(b.x * cell, b.y * cell, cell * 0.14f, paint);
            }
        }

        private void drawParticles(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < particles.size(); i++) {
                Particle p = particles.get(i);
                float life = Math.max(0f, p.life);
                paint.setColor(p.color);
                paint.setAlpha((int) (255 * life));
                canvas.drawCircle(p.x * cell, p.y * cell, cell * 0.12f * (0.4f + life), paint);
            }
            paint.setAlpha(255);
        }

        private void drawHud(Canvas canvas) {
            float pad = cell * 0.4f;
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.LEFT);

            paint.setColor(Color.WHITE);
            paint.setTextSize(cell * 0.6f);
            canvas.drawText("Puntos: " + score, pad, pad + cell * 0.6f, paint);

            paint.setTextSize(cell * 0.45f);
            paint.setColor(COLOR_BODY_NEAR);
            canvas.drawText("Cola: " + Math.max(0, snake.size() - 1), pad, pad + cell * 1.25f, paint);
            paint.setColor(COLOR_BULLET);
            canvas.drawText("Disparos: " + (score / SHOT_COST), pad, pad + cell * 1.8f, paint);

            if (hudMessage != null && SystemClock.uptimeMillis() < hudMessageUntil) {
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setColor(Color.WHITE);
                paint.setTextSize(cell * 0.5f);
                canvas.drawText(hudMessage, screenW / 2f, screenH - cell * 1.2f, paint);
                paint.setTextAlign(Paint.Align.LEFT);
            }
        }

        // Minimapa: ayuda a orientarse en un mapa más grande que la pantalla
        private void drawMinimap(Canvas canvas) {
            float pad = cell * 0.4f;
            float mmW = cell * 3f;
            float mmH = mmW * WORLD_ROWS / WORLD_COLS;
            float left = screenW - pad - mmW;
            float top = pad;
            float s = mmW / WORLD_COLS;

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x99000000);
            canvas.drawRect(left, top, left + mmW, top + mmH, paint);

            paint.setColor(COLOR_BRICKS[0]);
            for (int x = 0; x < WORLD_COLS; x++) {
                for (int y = 0; y < WORLD_ROWS; y++) {
                    if (bricks[x][y]) {
                        canvas.drawRect(left + x * s, top + y * s, left + (x + 1) * s, top + (y + 1) * s, paint);
                    }
                }
            }

            float dot = Math.max(2f, s * 1.6f);
            paint.setColor(COLOR_FOOD);
            canvas.drawRect(left + food.x * s, top + food.y * s, left + food.x * s + dot, top + food.y * s + dot, paint);
            paint.setColor(COLOR_ENEMY);
            for (int i = 0; i < enemies.size(); i++) {
                Enemy e = enemies.get(i);
                canvas.drawRect(left + e.x * s, top + e.y * s, left + e.x * s + dot, top + e.y * s + dot, paint);
            }
            Point h = snake.get(0);
            paint.setColor(COLOR_HEAD);
            canvas.drawRect(left + h.x * s, top + h.y * s, left + h.x * s + dot, top + h.y * s + dot, paint);

            // Zona visible actual
            canvas.save();
            canvas.clipRect(left, top, left + mmW, top + mmH);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, cell * 0.03f));
            paint.setColor(0xCCFFFFFF);
            canvas.drawRect(left + camX * s, top + camY * s,
                            left + (camX + viewW) * s, top + (camY + viewH) * s, paint);
            canvas.restore();
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawReadyOverlay(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x99000000);
            canvas.drawRect(0f, 0f, screenW, screenH, paint);

            paint.setTextAlign(Paint.Align.CENTER);
            float cx = screenW / 2f;
            float cy = screenH / 2f;

            paint.setColor(COLOR_HEAD);
            paint.setTextSize(cell * 1.2f);
            canvas.drawText("SNAKE", cx, cy - cell * 1.4f, paint);

            paint.setColor(Color.WHITE);
            paint.setTextSize(cell * 0.6f);
            canvas.drawText(fresh ? "Desliza para empezar" : "Desliza para continuar", cx, cy, paint);

            paint.setColor(0xCCFFFFFF);
            paint.setTextSize(cell * 0.45f);
            canvas.drawText("Toca la pantalla para disparar (-" + SHOT_COST + " pts)", cx, cy + cell * 0.9f, paint);
            canvas.drawText("Ladrillo: -" + BRICK_DAMAGE + " cola  |  Enemigo: -" + ENEMY_DAMAGE + " cola", cx, cy + cell * 1.6f, paint);
            canvas.drawText("Sin cola, la serpiente muere", cx, cy + cell * 2.3f, paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }

        private void drawGameOverOverlay(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x99000000);
            canvas.drawRect(0f, 0f, screenW, screenH, paint);

            paint.setTextAlign(Paint.Align.CENTER);
            float cx = screenW / 2f;
            float cy = screenH / 2f;

            paint.setColor(Color.RED);
            paint.setTextSize(cell * 1.1f);
            canvas.drawText("FIN DEL JUEGO", cx, cy - cell * 0.4f, paint);

            paint.setColor(Color.WHITE);
            paint.setTextSize(cell * 0.7f);
            canvas.drawText("Puntos: " + score, cx, cy + cell * 0.6f, paint);

            if (SystemClock.uptimeMillis() - gameOverTime > RESTART_DELAY_MS) {
                paint.setTextSize(cell * 0.5f);
                canvas.drawText("Toca la pantalla para reiniciar", cx, cy + cell * 1.5f, paint);
            }
            paint.setTextAlign(Paint.Align.LEFT);
        }

        // =================================================================
        //  Entrada táctil: deslizar = girar, toque corto = disparar
        // =================================================================
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = anchorX = event.getX();
                    downY = anchorY = event.getY();
                    downTime = event.getEventTime();
                    swiped = false;
                    return true;

                case MotionEvent.ACTION_MOVE: {
						float dx = event.getX() - anchorX;
						float dy = event.getY() - anchorY;
						if (Math.abs(dx) >= swipeThreshold || Math.abs(dy) >= swipeThreshold) {
							int dir;
							if (Math.abs(dx) > Math.abs(dy)) {
								dir = dx > 0 ? 1 : 3;
							} else {
								dir = dy > 0 ? 2 : 0;
							}
							enqueueDirection(dir);
							swiped = true;
							// Re-anclar: permite encadenar giros sin levantar el dedo
							anchorX = event.getX();
							anchorY = event.getY();
						}
						return true;
					}

                case MotionEvent.ACTION_UP: {
						boolean shortTap = !swiped
							&& Math.abs(event.getX() - downX) < swipeThreshold
							&& Math.abs(event.getY() - downY) < swipeThreshold
							&& event.getEventTime() - downTime < TAP_MAX_MS;
						if (shortTap) {
							synchronized (inputLock) {
								tapRequested = true;
							}
						}
						return true;
					}

                default:
                    return true;
            }
        }

        // Cola de giros: evita perder gestos rápidos y los reversos de 180 grados
        private void enqueueDirection(int dir) {
            synchronized (inputLock) {
                swipeRequested = true;
                int last = dirQueueSize > 0 ? dirQueue[dirQueueSize - 1] : direction;
                if (dir == last || dir == (last + 2) % 4) return;
                if (dirQueueSize < dirQueue.length) {
                    dirQueue[dirQueueSize++] = dir;
                }
            }
        }

        // =================================================================
        //  Sonido (generado por código, API 21+)
        // =================================================================
        private void playTone(final int hz, final int durationMs) {
            new Thread(new Runnable() {
					@Override
					public void run() {
						AudioTrack track = null;
						try {
							int sampleRate = 8000;
							int numSamples = (durationMs * sampleRate) / 1000;
							byte[] snd = new byte[2 * numSamples];
							for (int i = 0; i < numSamples; i++) {
								double angle = 2.0 * Math.PI * hz * i / sampleRate;
								double envelope = 1.0 - (double) i / numSamples; // fundido final: evita el "clic"
								short val = (short) (Math.sin(angle) * 20000 * envelope);
								snd[2 * i] = (byte) (val & 0x00ff);
								snd[2 * i + 1] = (byte) ((val & 0xff00) >>> 8);
							}
							track = new AudioTrack(AudioManager.STREAM_MUSIC,
												   sampleRate, AudioFormat.CHANNEL_OUT_MONO,
												   AudioFormat.ENCODING_PCM_16BIT, snd.length,
												   AudioTrack.MODE_STATIC);
							track.write(snd, 0, snd.length);
							track.play();
							Thread.sleep(durationMs + 60);
						} catch (Exception e) {
						} finally {
							if (track != null) {
								try {
									track.release(); // el original no liberaba el AudioTrack
								} catch (Exception e) {
								}
							}
						}
					}
				}).start();
        }
    }

    // =====================================================================
    //  Clases auxiliares
    // =====================================================================
    private static final class Point {
        int x, y;

        Point(int x, int y) {
            this.x = x;
            this.y = y;
        }
    }

    private static final class Enemy {
        int x, y;     // casilla actual
        int px, py;   // casilla anterior (para interpolar)
        float phase;  // desfase de la animación

        Enemy(int x, int y, float phase) {
            this.x = x;
            this.y = y;
            this.px = x;
            this.py = y;
            this.phase = phase;
        }
    }

    private static final class Bullet {
        float x, y;   // en casillas (coordenadas del mundo)
        float dx, dy; // dirección unitaria
        float dist;

        Bullet(float x, float y, int dx, int dy) {
            this.x = x;
            this.y = y;
            this.dx = dx;
            this.dy = dy;
        }
    }

    private static final class Particle {
        float x, y, vx, vy; // casillas y casillas/segundo
        float life = 1f;
        float decay;
        int color;

        Particle(float x, float y, float vx, float vy, int color, float decay) {
            this.x = x;
            this.y = y;
            this.vx = vx;
            this.vy = vy;
            this.color = color;
            this.decay = decay;
        }
    }
}

