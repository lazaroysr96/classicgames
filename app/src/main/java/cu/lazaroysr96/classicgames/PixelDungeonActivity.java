package cu.lazaroysr96.classicgames;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.Log;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Random;

/**
 * PixelDungeonActivity
 *
 * Roguelike por turnos en Java nativo (API 21+, sin librerias).
 *
 * - Aventura de MAX_DEPTH pisos (5 por ahora) con jefe final.
 * - Mazmorra procedural, vision real (niebla de guerra), camara que sigue al heroe.
 * - Controles: cruceta (mantener para repetir), tocar el mapa para caminar
 *   automaticamente, pellizcar para zoom, arrastrar para mirar.
 * - Combate con criticos, ataque sorpresa a enemigos dormidos, armas, armaduras,
 *   pociones, llaves + camara del tesoro y corazones de vida.
 *
 * COMO AMPLIAR A MAS NIVELES
 *  1. Sube MAX_DEPTH. Los pisos usan los temas LV_* de forma ciclica y los enemigos
 *     escalan solos con la profundidad (ver spawnEnemy).
 *  2. Hay jefe en los pisos multiplos de 5 y en el ultimo piso (isBossLevel).
 *  3. Para temas/enemigos nuevos: agrega una fila a LV_* y a E_* (y un sprite).
 *
 * Recomendado en el AndroidManifest de esta actividad, para no perder la partida
 * al rotar la pantalla:
 *   android:configChanges="orientation|screenSize|keyboardHidden"
 */
public class PixelDungeonActivity extends Activity {

    private PixelDungeonView view;
    private long lastBackPress = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getActionBar() != null) getActionBar().hide();
        view = new PixelDungeonView(this);
        setContentView(view);
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
			View.SYSTEM_UI_FLAG_LAYOUT_STABLE
			| View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
			| View.SYSTEM_UI_FLAG_FULLSCREEN
			| View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onBackPressed() {
        if (view != null && view.isRunInProgress()) {
            long now = System.currentTimeMillis();
            if (now - lastBackPress > 2000) {
                lastBackPress = now;
                Toast.makeText(this, "Pulsa atrás otra vez para salir", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        super.onBackPressed();
    }

    public static class PixelDungeonView extends SurfaceView
	implements SurfaceHolder.Callback, Runnable {

        // =====================================================================
        //  CONFIGURACION
        // =====================================================================
        private static final int MAX_DEPTH = 5;
        private static final int MAP_W = 44, MAP_H = 32;
        private static final int FOV_RADIUS = 7;
        private static final long FRAME_MS = 33;
        private static final long REPEAT_FIRST_MS = 260, REPEAT_MS = 150, AUTO_STEP_MS = 90;

        private static final int MENU = 0, PLAYING = 1, DEAD = 2, VICTORY = 3;
        private static final int T_FLOOR = 0, T_WALL = 1, T_STAIRS = 2, T_LOCKED = 3;
        private static final int I_POTION = 1, I_GOLD = 2, I_WEAPON = 3, I_ARMOR = 4,
		I_KEY = 5, I_CHEST = 6, I_HEART = 7;
        private static final int E_RATA = 0, E_LIMO = 1, E_BAT = 2, E_GOBLIN = 3,
		E_SKEL = 4, E_ORC = 5, E_BOSS = 6;
        private static final int BTN_POTION = 0, BTN_WAIT = 1, BTN_MAP = 2;

        private static final int[] DX = {0, 0, -1, 1};
        private static final int[] DY = {-1, 1, 0, 0};

        private static final int C_WHITE = Color.WHITE;
        private static final int C_RED = Color.rgb(255, 96, 96);
        private static final int C_GREEN = Color.rgb(120, 230, 120);
        private static final int C_YELLOW = Color.rgb(255, 224, 90);
        private static final int C_CYAN = Color.rgb(110, 225, 255);
        private static final int C_GRAY = Color.rgb(170, 170, 185);
        private static final int C_ORANGE = Color.rgb(255, 170, 70);
        private static final int COLOR_VOID = Color.rgb(8, 7, 14);

        // ----- paleta de sprites (cada letra = un color; '.' = transparente) -----
        private static final int[] PAL = new int[128];

        static {
            PAL['k'] = Color.rgb(24, 18, 32);
            PAL['w'] = Color.rgb(245, 245, 250);
            PAL['g'] = Color.rgb(184, 190, 208);
            PAL['G'] = Color.rgb(104, 110, 132);
            PAL['r'] = Color.rgb(220, 56, 66);
            PAL['R'] = Color.rgb(138, 28, 44);
            PAL['o'] = Color.rgb(240, 144, 52);
            PAL['y'] = Color.rgb(252, 214, 64);
            PAL['Y'] = Color.rgb(192, 142, 32);
            PAL['b'] = Color.rgb(64, 124, 224);
            PAL['B'] = Color.rgb(36, 68, 146);
            PAL['c'] = Color.rgb(100, 224, 232);
            PAL['n'] = Color.rgb(96, 192, 84);
            PAL['N'] = Color.rgb(52, 132, 62);
            PAL['p'] = Color.rgb(166, 96, 204);
            PAL['P'] = Color.rgb(98, 54, 132);
            PAL['t'] = Color.rgb(232, 190, 150);
            PAL['T'] = Color.rgb(132, 86, 50);
            PAL['e'] = Color.rgb(228, 222, 196);
            PAL['E'] = Color.rgb(168, 158, 132);
            PAL['m'] = Color.rgb(255, 172, 192);
        }

        // ----- sprites (todos miran hacia la derecha) -----
        private static final String[] SPR_PLAYER = {
            "...rrrr...",
            "..gGggGg.w",
            "..gkttkg.w",
            "..gttttg.w",
            "..bbbbbbtw",
            ".bBbbbbByY",
            ".bBbbbbB.T",
            "..BbbbbB..",
            "..kBkkBk..",
            "..kk..kk.."};
        private static final String[] SPR_RATA = {
            "..........",
            "..........",
            "......T.T.",
            ".....TTTT.",
            "..TTTTTTkm",
            ".TTTTTTTT.",
            "TTTTTTTTT.",
            "mT.TTTT.T.",
            "...T..T...",
            ".........."};
        private static final String[] SPR_LIMO = {
            "..........",
            "..........",
            "...nnnn...",
            "..nwnnwn..",
            "..nknnkn..",
            ".nnnnnnnn.",
            ".nnnnnnnn.",
            "nnNnnnnNnn",
            "nNNNNNNNNn",
            ".NNNNNNNN."};
        private static final String[] SPR_BAT = {
            "..........",
            "P..p..p..P",
            "PP.pppp.PP",
            "PPPprrpPPP",
            "PPPPppPPPP",
            ".PPPppPPP.",
            "..P.pp.P..",
            "....ww....",
            "..........",
            ".........."};
        private static final String[] SPR_GOBLIN = {
            "..........",
            "nn.nnnn.nn",
            ".nnnnnnnn.",
            "..nrnnrn..",
            "..nnwwnn..",
            "..TTTTTT..",
            ".nTTTTTTn.",
            "..TTTTTT..",
            "..kk..kk..",
            ".........."};
        private static final String[] SPR_SKEL = {
            "...eeee...",
            "..eeeeee..",
            "..ekeeke..",
            "..eeeeee..",
            "...eEEe...",
            "..eeeeee..",
            ".eEeeeeEe.",
            "..eeEEee..",
            "..e.ee.e..",
            "..ee..ee.."};
        private static final String[] SPR_ORC = {
            "...NNNN...",
            "..NNNNNN..",
            "..NrNNrN..",
            "..NwNNwN..",
            ".GGGGGGGG.",
            "GGGTTTTGGG",
            "NGGTTTTGGN",
            ".NGTTTTGN.",
            "..TT..TT..",
            "..kk..kk.."};
        private static final String[] SPR_BOSS = {
            ".y.y..y.y.",
            ".yyyyyyyy.",
            "..eeeeee..",
            "..erEEre..",
            "..eeEEee..",
            "pppeeeeppp",
            "pPpeEEeppP",
            "pPPeeeePPp",
            "pPP.ee.PPp",
            "pP..ee..Pp"};
        private static final String[] SPR_POTION = {
            "...TT...",
            "...gg...",
            "...gg...",
            "..rrrr..",
            ".rrmrrr.",
            ".rrmrrr.",
            ".rrrrRr.",
            "..RRRR.."};
        private static final String[] SPR_GOLD = {
            "........",
            "........",
            "..yyyy..",
            ".yywyyY.",
            ".yyyyYY.",
            "yyyYyyyY",
            "yYyyyYyY",
            ".YYYYYY."};
        private static final String[] SPR_WEAPON = {
            ".......w",
            "......wg",
            ".....wg.",
            "....wg..",
            ".y.wg...",
            "..yg....",
            ".Ty.....",
            "T......."};
        private static final String[] SPR_ARMOR = {
            "gggggggg",
            "gbbbbbbg",
            "gbwbbbBg",
            "gbwbbbBg",
            ".gbbbBg.",
            ".gbbBBg.",
            "..gbBg..",
            "...gg..."};
        private static final String[] SPR_KEY = {
            "..yyy...",
            ".yY.Yy..",
            ".yY.Yy..",
            "..yyy...",
            "...y....",
            "...yy...",
            "...y....",
            "...yy..."};
        private static final String[] SPR_CHEST = {
            "........",
            "..TTTT..",
            ".TTTTTT.",
            "TYTTTTYT",
            "TTTyyTTT",
            "TTTyyTTT",
            "TTTTTTTT",
            "kkkkkkkk"};
        private static final String[] SPR_HEART = {
            "........",
            ".rr..rr.",
            "rrrrrrrr",
            "rwrrrrrr",
            "rrrrrrrr",
            ".rrrrrr.",
            "..rrrr..",
            "...rr..."};

        private static final String[][] ITEM_SPR = {
            null, SPR_POTION, SPR_GOLD, SPR_WEAPON, SPR_ARMOR, SPR_KEY, SPR_CHEST, SPR_HEART};

        // ----- enemigos: nombre, vida, ataque, exp, velocidad (acciones por turno) -----
        private static final String[] E_NAME = {
            "Rata", "Limo", "Murciélago", "Goblin", "Esqueleto", "Orco", "Rey Hueso"};
        private static final int[] E_HP = {11, 20, 10, 25, 35, 57, 185};
        private static final int[] E_ATK = {4, 4, 4, 7, 10, 14, 18};
        private static final int[] E_XP = {6, 9, 8, 14, 18, 30, 150};
        private static final float[] E_SPEED = {1f, 0.5f, 2f, 1f, 1f, 1f, 1f};
        private static final String[][] E_SPR = {
            SPR_RATA, SPR_LIMO, SPR_BAT, SPR_GOBLIN, SPR_SKEL, SPR_ORC, SPR_BOSS};

        // ----- equipo -----
        private static final String[] W_NAME = {
            "Daga", "Espada corta", "Espada", "Hacha de guerra", "Mandoble rúnico"};
        private static final int[] W_POW = {2, 4, 6, 9, 12};
        private static final String[] A_NAME = {
            "Chaleco de cuero", "Cota de malla", "Peto de hierro", "Coraza rúnica"};
        private static final int[] A_POW = {1, 2, 3, 4};

        // ----- temas de piso (se repiten ciclicamente si MAX_DEPTH > 5) -----
        private static final String[] LV_NAME = {
            "Sótano húmedo", "Cuevas goblin", "Cripta olvidada",
            "Fortaleza orca", "Guarida del Rey Hueso"};
        private static final int[] LV_FLOOR = {
            Color.rgb(66, 60, 74), Color.rgb(78, 62, 46), Color.rgb(58, 66, 84),
            Color.rgb(84, 54, 54), Color.rgb(62, 46, 82)};
        private static final int[] LV_WALL = {
            Color.rgb(92, 82, 108), Color.rgb(118, 92, 62), Color.rgb(84, 100, 126),
            Color.rgb(130, 76, 70), Color.rgb(102, 66, 128)};
        private static final int[][] LV_POOL = {
            {E_RATA, E_RATA, E_RATA, E_LIMO},
            {E_RATA, E_LIMO, E_BAT, E_GOBLIN, E_GOBLIN},
            {E_GOBLIN, E_BAT, E_SKEL, E_SKEL},
            {E_SKEL, E_GOBLIN, E_ORC, E_ORC},
            {E_ORC, E_SKEL, E_BAT, E_ORC}};

        // =====================================================================
        //  ESTADO
        // =====================================================================
        private final Object lock = new Object();
        private Thread thread;
        private final SurfaceHolder holder;
        private volatile boolean running;
        private final Random random = new Random();
        private final float density;
        private final SharedPreferences prefs;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint px = new Paint();
        private final Paint bmpPaint = new Paint();
        private final Paint dimPaint = new Paint();
        private final RectF rect = new RectF();
        private final Path path = new Path();
        private ScaleGestureDetector scaleDetector;

        private int state = MENU;
        private long stateSince = 0;
        private int pendingState = -1;
        private long pendingAt = 0;
        private float time = 0f;

        private final int[][] map = new int[MAP_W][MAP_H];
        private final boolean[][] explored = new boolean[MAP_W][MAP_H];
        private final boolean[][] visible = new boolean[MAP_W][MAP_H];
        private final int[][] dist = new int[MAP_W][MAP_H];
        private final int[] queue = new int[MAP_W * MAP_H];
        private final int[] parent = new int[MAP_W * MAP_H];
        private final int[] pathX = new int[MAP_W * MAP_H];
        private final int[] pathY = new int[MAP_W * MAP_H];
        private int pathLen, pathIdx;
        private boolean autoWalking;
        private long nextAutoAt;

        private final ArrayList<Enemy> enemies = new ArrayList<Enemy>();
        private final ArrayList<Item> items = new ArrayList<Item>();
        private final ArrayList<Room> rooms = new ArrayList<Room>();
        private final ArrayList<FloatText> texts = new ArrayList<FloatText>();
        private final ArrayList<LogMsg> log = new ArrayList<LogMsg>();
        private Room bossRoom;

        // heroe
        private int playerX, playerY;
        private float pvx, pvy, pBumpX, pBumpY, pBumpT, pFlash;
        private boolean faceLeft;
        private int hp, maxHp, level, xp, gold, potions, keys;
        private int weaponPower, armorPower;
        private String weaponName = "", armorName = "";
        private int kills, turns, depth, regenCount;
        private int lastScore, bestScore, bestDepth;
        private boolean newRecord;
        private long lastWallMsgAt;

        // camara
        private float camX, camY, zoom = 1f, shake;
        private boolean camFree;
        private int tile = 32, mapOx, mapOy;

        // aviso de piso
        private String bannerTitle = "", bannerSub = "";
        private long bannerStart, bannerUntil;

        // tiles en cache
        private final Bitmap[] floorBmp = new Bitmap[4];
        private final Bitmap[] wallFaceBmp = new Bitmap[3];
        private Bitmap wallTopBmp, stairsBmp, lockedBmp;
        private int bmpTile = -1, bmpTheme = -1;
        private final int[] torchX = new int[96];
        private final int[] torchY = new int[96];
        private int torchCount;

        // layout
        private int viewW, viewH;
        private boolean portrait;
        private float hudH, panelH, vpL, vpT, vpR, vpB;
        private RectF btnPotion, btnWait, btnMap, btnPlay, btnRetry, btnMenu;
        private final RectF[] dirBtns = new RectF[4];

        // entrada
        private int dpadPointer = -1, heldDir = -1, mapPointer = -1;
        private long nextRepeatAt;
        private float downX, downY, lastX, lastY;
        private boolean dragging, tapCancelled, showMap;
        private final long[] btnFlashUntil = new long[3];

        public PixelDungeonView(Context context) {
            super(context);
            density = context.getResources().getDisplayMetrics().density;
            prefs = context.getSharedPreferences("pixel_dungeon", Context.MODE_PRIVATE);
            bestScore = prefs.getInt("best_score", 0);
            bestDepth = prefs.getInt("best_depth", 0);
            holder = getHolder();
            holder.addCallback(this);
            setFocusable(true);

            px.setAntiAlias(false);
            bmpPaint.setFilterBitmap(false);
            paint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            ColorMatrix cm = new ColorMatrix(new float[]{
												 0.42f, 0, 0, 0, 0,
												 0, 0.42f, 0, 0, 0,
												 0, 0, 0.56f, 0, 0,
												 0, 0, 0, 1, 0});
            dimPaint.setColorFilter(new ColorMatrixColorFilter(cm));
            dimPaint.setFilterBitmap(false);

            scaleDetector = new ScaleGestureDetector(context,
				new ScaleGestureDetector.SimpleOnScaleGestureListener() {
					@Override
					public boolean onScale(ScaleGestureDetector d) {
						zoom = clampf(zoom * d.getScaleFactor(), 0.6f, 2.4f);
						return true;
					}
				});
        }

        public boolean isRunInProgress() {
            synchronized (lock) {
                return state == PLAYING;
            }
        }

        // =====================================================================
        //  CICLO DE VIDA / BUCLE
        // =====================================================================
        @Override
        public void surfaceCreated(SurfaceHolder h) {
            synchronized (lock) {
                viewW = getWidth();
                viewH = getHeight();
                if (viewW > 0 && viewH > 0) layout();
            }
            running = true;
            thread = new Thread(this);
            thread.start();
        }

        @Override
        public void surfaceChanged(SurfaceHolder h, int format, int w, int he) {
            synchronized (lock) {
                viewW = w;
                viewH = he;
                layout();
            }
        }

        @Override
        public void surfaceDestroyed(SurfaceHolder h) {
            running = false;
            if (thread != null) {
                try {
                    thread.join();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                thread = null;
            }
        }

        @Override
        public void run() {
            long last = System.nanoTime();
            while (running) {
                long start = System.nanoTime();
                float dt = Math.min(0.05f, (start - last) / 1000000000f);
                last = start;
                Canvas c = null;
                try {
                    if (holder.getSurface().isValid()) {
                        c = holder.lockCanvas();
                        if (c != null) {
                            synchronized (lock) {
                                update(dt);
                                drawGame(c);
                            }
                        }
                    }
                } catch (Exception ex) {
                    Log.e("PixelDungeon", "Error en el bucle de juego", ex);
                } finally {
                    if (c != null) {
                        try {
                            holder.unlockCanvasAndPost(c);
                        } catch (Exception ignored) {
                        }
                    }
                }
                long elapsed = (System.nanoTime() - start) / 1000000L;
                long sleep = FRAME_MS - elapsed;
                if (sleep > 2) {
                    try {
                        Thread.sleep(sleep);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }

        private float dp(float v) {
            return v * density;
        }

        private static float clampf(float v, float lo, float hi) {
            return v < lo ? lo : (v > hi ? hi : v);
        }

        private static int clampi(int v, int lo, int hi) {
            return v < lo ? lo : (v > hi ? hi : v);
        }

        private static int shade(int color, float f) {
            int r = Math.min(255, (int) (Color.red(color) * f));
            int g = Math.min(255, (int) (Color.green(color) * f));
            int b = Math.min(255, (int) (Color.blue(color) * f));
            return Color.rgb(r, g, b);
        }

        // =====================================================================
        //  LAYOUT RESPONSIVO
        // =====================================================================
        private void layout() {
            float w = viewW, h = viewH;
            portrait = h >= w;
            hudH = dp(64);
            float cell = clampf(Math.min(w, h) * 0.16f, dp(48), dp(76));
            float m = dp(10);
            float dx0 = w - m - cell * 3, dy0 = h - m - cell * 3;
            dirBtns[0] = new RectF(dx0 + cell, dy0, dx0 + cell * 2, dy0 + cell);
            dirBtns[1] = new RectF(dx0 + cell, dy0 + cell * 2, dx0 + cell * 2, dy0 + cell * 3);
            dirBtns[2] = new RectF(dx0, dy0 + cell, dx0 + cell, dy0 + cell * 2);
            dirBtns[3] = new RectF(dx0 + cell * 2, dy0 + cell, dx0 + cell * 3, dy0 + cell * 2);

            float bw = cell * 1.5f, bh = cell * 0.95f, gap = dp(8);
            btnWait = new RectF(m, h - m - bh, m + bw, h - m);
            btnPotion = new RectF(m, h - m - bh * 2 - gap, m + bw, h - m - bh - gap);

            panelH = portrait ? cell * 3 + m * 2 : 0;
            vpL = 0;
            vpR = w;
            vpT = hudH;
            vpB = h - panelH;
            btnMap = new RectF(vpR - dp(72), vpT + dp(8), vpR - dp(8), vpT + dp(42));

            float bwM = Math.min(w * 0.7f, dp(280)), bhM = dp(52);
            btnPlay = new RectF((w - bwM) / 2f, h * 0.60f, (w + bwM) / 2f, h * 0.60f + bhM);
            if (portrait) {
                float y = h * 0.68f;
                btnRetry = new RectF((w - bwM) / 2f, y, (w + bwM) / 2f, y + bhM);
                btnMenu = new RectF((w - bwM) / 2f, y + bhM + dp(12), (w + bwM) / 2f, y + bhM * 2 + dp(12));
            } else {
                float y = h - dp(68);
                float half = Math.min(w * 0.4f, dp(240));
                btnRetry = new RectF(w / 2f - half - dp(8), y, w / 2f - dp(8), y + bhM);
                btnMenu = new RectF(w / 2f + dp(8), y, w / 2f + half + dp(8), y + bhM);
            }
        }

        // =====================================================================
        //  NUEVA PARTIDA / GENERACION DE PISOS
        // =====================================================================
        private void newGame() {
            hp = maxHp = 50;
            level = 1;
            xp = 0;
            gold = 0;
            potions = 2;
            keys = 0;
            weaponPower = 2;
            weaponName = "Daga oxidada";
            armorPower = 0;
            armorName = "Ninguna";
            kills = 0;
            turns = 0;
            depth = 1;
            regenCount = 0;
            log.clear();
            zoom = 1f;
            showMap = false;
            heldDir = -1;
            state = PLAYING;
            stateSince = System.currentTimeMillis();
            pendingState = -1;
            generateLevel();
        }

        private int themeIndex() {
            return Math.max(0, depth - 1) % LV_NAME.length;
        }

        private boolean isBossLevel(int d) {
            return d % 5 == 0 || d >= MAX_DEPTH;
        }

        private void generateLevel() {
            boolean bossLevel = isBossLevel(depth);
            for (int tries = 0; tries < 20; tries++) {
                buildRooms();
                if (rooms.size() >= 6) break;
            }

            Room start = rooms.get(0);
            Room far = start;
            int bestD = -1;
            for (Room r : rooms) {
                int d = Math.abs(r.cx() - start.cx()) + Math.abs(r.cy() - start.cy());
                if (d > bestD) {
                    bestD = d;
                    far = r;
                }
            }
            bossRoom = far;
            playerX = start.cx();
            playerY = start.cy();
            pvx = playerX;
            pvy = playerY;

            if (bossLevel) {
                Enemy boss = spawnEnemy(E_BOSS, far.cx(), far.cy());
                boss.awake = false;
            } else {
                map[far.cx()][far.cy()] = T_STAIRS;
            }

            // enemigos
            for (Room r : rooms) {
                if (r == start) continue;
                if (r == far && bossLevel) continue;
                int n = (random.nextInt(100) < 70 ? 1 : 0) + (random.nextInt(100) < 15 * depth ? 1 : 0);
                for (int k = 0; k < n; k++) {
                    int[] p = freeTile(r);
                    if (p != null) spawnEnemy(pickType(), p[0], p[1]);
                }
            }

            // objetos
            int potionCount = 1 + depth / 2 + random.nextInt(2);
            for (int i = 0; i < potionCount; i++) placeItem(randomRoom(), I_POTION, 0, null);
            int goldPiles = 4 + random.nextInt(3);
            for (int i = 0; i < goldPiles; i++) {
                placeItem(randomRoom(), I_GOLD, 10 + random.nextInt(15) + depth * 6, null);
            }
            if (random.nextInt(100) < 45) {
                int t = clampi(depth - 1 + random.nextInt(3) - 1, 0, W_NAME.length - 1);
                placeItem(randomRoom(), I_WEAPON, W_POW[t], W_NAME[t]);
            }
            if (random.nextInt(100) < 35) {
                int t = Math.min(A_NAME.length - 1, depth - 1 + random.nextInt(2));
                placeItem(randomRoom(), I_ARMOR, A_POW[t], A_NAME[t]);
            }
            if (depth >= 2 && random.nextInt(100) < 20) placeItem(randomRoom(), I_HEART, 10, null);
            if (depth >= 2 && random.nextInt(100) < 70 && makeVault()) {
                placeItem(randomRoom(), I_KEY, 0, null);
            }

            texts.clear();
            autoWalking = false;
            heldDir = -1;
            dpadPointer = -1;
            showMap = false;
            computeFov();

            long now = System.currentTimeMillis();
            camX = playerX + 0.5f;
            camY = playerY + 0.5f;
            camFree = false;
            bannerTitle = "PISO " + depth + " / " + MAX_DEPTH;
            bannerSub = LV_NAME[themeIndex()];
            bannerStart = now;
            bannerUntil = now + 2800;
            say(bossLevel ? "Sientes una presencia maligna..." : "Encuentra la escalera", C_YELLOW);
        }

        private void buildRooms() {
            for (int x = 0; x < MAP_W; x++) {
                for (int y = 0; y < MAP_H; y++) {
                    map[x][y] = T_WALL;
                    explored[x][y] = false;
                    visible[x][y] = false;
                }
            }
            enemies.clear();
            items.clear();
            rooms.clear();

            int target = 9 + random.nextInt(4);
            for (int i = 0; i < 200 && rooms.size() < target; i++) {
                int rw = 5 + random.nextInt(6);
                int rh = 4 + random.nextInt(5);
                int rx = 1 + random.nextInt(MAP_W - rw - 2);
                int ry = 1 + random.nextInt(MAP_H - rh - 2);
                Room room = new Room(rx, ry, rw, rh);
                boolean overlap = false;
                for (Room o : rooms) {
                    if (room.intersects(o, 2)) {
                        overlap = true;
                        break;
                    }
                }
                if (overlap) continue;
                carve(room);
                Room nearest = null;
                int bd = Integer.MAX_VALUE;
                for (Room o : rooms) {
                    int d = Math.abs(o.cx() - room.cx()) + Math.abs(o.cy() - room.cy());
                    if (d < bd) {
                        bd = d;
                        nearest = o;
                    }
                }
                if (nearest != null) connect(nearest, room);
                rooms.add(room);
            }
            // pasillos extra para crear circuitos
            int n = rooms.size();
            if (n >= 4) {
                for (int i = 0; i < 2; i++) {
                    Room a = rooms.get(random.nextInt(n));
                    Room b = rooms.get(random.nextInt(n));
                    if (a != b) connect(a, b);
                }
            }
        }

        private void carve(Room r) {
            for (int x = r.x; x < r.x + r.w; x++)
                for (int y = r.y; y < r.y + r.h; y++)
                    map[x][y] = T_FLOOR;
        }

        private void connect(Room a, Room b) {
            int x1 = a.cx(), y1 = a.cy(), x2 = b.cx(), y2 = b.cy();
            if (random.nextBoolean()) {
                carveH(x1, x2, y1);
                carveV(y1, y2, x2);
            } else {
                carveV(y1, y2, x1);
                carveH(x1, x2, y2);
            }
        }

        private void carveH(int x1, int x2, int y) {
            for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
                if (inside(x, y) && map[x][y] == T_WALL) map[x][y] = T_FLOOR;
        }

        private void carveV(int y1, int y2, int x) {
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++)
                if (inside(x, y) && map[x][y] == T_WALL) map[x][y] = T_FLOOR;
        }

        /** Camara del tesoro 3x3 pegada a una sala, cerrada con puerta con llave. */
        private boolean makeVault() {
            for (int attempt = 0; attempt < 40; attempt++) {
                Room r = rooms.get(random.nextInt(rooms.size()));
                int side = random.nextInt(4);
                int dx = DX[side], dy = DY[side];
                int doorX, doorY;
                if (dy != 0) {
                    doorX = r.cx();
                    doorY = dy < 0 ? r.y - 1 : r.y + r.h;
                } else {
                    doorY = r.cy();
                    doorX = dx < 0 ? r.x - 1 : r.x + r.w;
                }
                int cx = doorX + dx * 2, cy = doorY + dy * 2;
                if (cx - 2 < 1 || cx + 2 > MAP_W - 2 || cy - 2 < 1 || cy + 2 > MAP_H - 2) continue;
                boolean ok = true;
                for (int x = cx - 2; x <= cx + 2 && ok; x++) {
                    for (int y = cy - 2; y <= cy + 2; y++) {
                        if (map[x][y] != T_WALL) {
                            ok = false;
                            break;
                        }
                    }
                }
                if (!ok) continue;
                if (!inside(doorX - dx, doorY - dy) || map[doorX - dx][doorY - dy] != T_FLOOR) continue;
                for (int x = cx - 1; x <= cx + 1; x++)
                    for (int y = cy - 1; y <= cy + 1; y++)
                        map[x][y] = T_FLOOR;
                map[doorX][doorY] = T_LOCKED;
                Item chest = new Item();
                chest.x = cx;
                chest.y = cy;
                chest.type = I_CHEST;
                items.add(chest);
                return true;
            }
            return false;
        }

        private Room randomRoom() {
            int n = rooms.size();
            if (n <= 1) return rooms.get(0);
            return rooms.get(1 + random.nextInt(n - 1));
        }

        private int[] freeTile(Room r) {
            for (int i = 0; i < 30; i++) {
                int x = r.x + random.nextInt(r.w);
                int y = r.y + random.nextInt(r.h);
                if (!occupied(x, y)) return new int[]{x, y};
            }
            return null;
        }

        private boolean placeItem(Room r, int type, int power, String name) {
            int[] p = freeTile(r);
            if (p == null) return false;
            Item it = new Item();
            it.x = p[0];
            it.y = p[1];
            it.type = type;
            it.power = power;
            it.name = name;
            items.add(it);
            return true;
        }

        private int pickType() {
            int[] pool = LV_POOL[themeIndex()];
            return pool[random.nextInt(pool.length)];
        }

        private Enemy spawnEnemy(int type, int x, int y) {
            Enemy e = new Enemy();
            e.type = type;
            e.x = x;
            e.y = y;
            e.vx = x;
            e.vy = y;
            e.phase = random.nextFloat() * 6.28f;
            if (type == E_BOSS) {
                int mult = Math.max(1, depth / 5);
                e.maxHp = E_HP[type] * mult;
                e.atk = E_ATK[type] + 4 * (mult - 1);
                e.xp = E_XP[type] * mult;
            } else {
                e.maxHp = Math.round(E_HP[type] * (1f + 0.10f * (depth - 1)));
                e.atk = E_ATK[type] + (depth - 1) / 2;
                e.xp = E_XP[type] + (depth - 1) * 2;
            }
            e.hp = e.maxHp;
            enemies.add(e);
            return e;
        }

        private boolean inside(int x, int y) {
            return x >= 0 && x < MAP_W && y >= 0 && y < MAP_H;
        }

        private boolean occupied(int x, int y) {
            if (map[x][y] != T_FLOOR) return true;
            if (x == playerX && y == playerY) return true;
            for (Enemy e : enemies) if (e.x == x && e.y == y) return true;
            for (Item i : items) if (i.x == x && i.y == y) return true;
            return false;
        }

        private Enemy enemyAt(int x, int y) {
            for (Enemy e : enemies) if (e.x == x && e.y == y) return e;
            return null;
        }

        private boolean enemyWalkable(int x, int y) {
            int t = map[x][y];
            return t == T_FLOOR || t == T_STAIRS;
        }

        // =====================================================================
        //  VISION Y BUSQUEDA DE CAMINOS
        // =====================================================================
        private boolean opaque(int x, int y) {
            int t = map[x][y];
            return t == T_WALL || t == T_LOCKED;
        }

        private void computeFov() {
            for (int x = 0; x < MAP_W; x++)
                for (int y = 0; y < MAP_H; y++)
                    visible[x][y] = false;
            int r = FOV_RADIUS;
            for (int dy = -r; dy <= r; dy++) {
                for (int dx = -r; dx <= r; dx++) {
                    if (dx * dx + dy * dy > r * r + r) continue;
                    int tx = playerX + dx, ty = playerY + dy;
                    if (!inside(tx, ty)) continue;
                    if (lineClear(playerX, playerY, tx, ty)) {
                        visible[tx][ty] = true;
                        explored[tx][ty] = true;
                    }
                }
            }
        }

        private boolean lineClear(int x0, int y0, int x1, int y1) {
            int dx = Math.abs(x1 - x0), dy = Math.abs(y1 - y0);
            int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1;
            int err = dx - dy;
            int x = x0, y = y0;
            while (true) {
                if (x == x1 && y == y1) return true;
                if (!(x == x0 && y == y0) && opaque(x, y)) return false;
                int e2 = 2 * err;
                if (e2 > -dy) {
                    err -= dy;
                    x += sx;
                }
                if (e2 < dx) {
                    err += dx;
                    y += sy;
                }
            }
        }

        private void computeDistMap() {
            for (int x = 0; x < MAP_W; x++)
                for (int y = 0; y < MAP_H; y++)
                    dist[x][y] = -1;
            int head = 0, tail = 0;
            queue[tail++] = playerX + playerY * MAP_W;
            dist[playerX][playerY] = 0;
            while (head < tail) {
                int cur = queue[head++];
                int cx = cur % MAP_W, cy = cur / MAP_W;
                int d = dist[cx][cy];
                if (d >= 26) continue;
                for (int k = 0; k < 4; k++) {
                    int nx = cx + DX[k], ny = cy + DY[k];
                    if (!inside(nx, ny) || dist[nx][ny] != -1 || !enemyWalkable(nx, ny)) continue;
                    dist[nx][ny] = d + 1;
                    queue[tail++] = nx + ny * MAP_W;
                }
            }
        }

        private int visibleEnemyCount() {
            int n = 0;
            for (Enemy e : enemies) if (visible[e.x][e.y]) n++;
            return n;
        }

        private void startAutoPath(int tx, int ty) {
            for (int i = 0; i < parent.length; i++) parent[i] = -1;
            int start = playerX + playerY * MAP_W;
            int target = tx + ty * MAP_W;
            int head = 0, tail = 0;
            queue[tail++] = start;
            parent[start] = start;
            while (head < tail && parent[target] == -1) {
                int cur = queue[head++];
                int cx = cur % MAP_W, cy = cur / MAP_W;
                for (int k = 0; k < 4; k++) {
                    int nx = cx + DX[k], ny = cy + DY[k];
                    if (!inside(nx, ny)) continue;
                    int ni = nx + ny * MAP_W;
                    if (parent[ni] != -1 || !explored[nx][ny]) continue;
                    boolean isTarget = nx == tx && ny == ty;
                    int t = map[nx][ny];
                    if (t == T_WALL) continue;
                    if (t == T_LOCKED && !isTarget) continue;
                    if (t == T_STAIRS && !isTarget) continue;
                    if (!isTarget && visible[nx][ny] && enemyAt(nx, ny) != null) continue;
                    parent[ni] = cur;
                    queue[tail++] = ni;
                }
            }
            if (parent[target] == -1) {
                say("No hay camino hasta allí", C_GRAY);
                return;
            }
            int n = 0;
            int cur = target;
            while (cur != start) {
                pathX[n] = cur % MAP_W;
                pathY[n] = cur / MAP_W;
                n++;
                cur = parent[cur];
            }
            // invertir a orden de recorrido
            for (int i = 0; i < n / 2; i++) {
                int tx2 = pathX[i], ty2 = pathY[i];
                pathX[i] = pathX[n - 1 - i];
                pathY[i] = pathY[n - 1 - i];
                pathX[n - 1 - i] = tx2;
                pathY[n - 1 - i] = ty2;
            }
            pathLen = n;
            pathIdx = 0;
            autoWalking = true;
            nextAutoAt = 0;
        }

        private void handleAutoWalk(long now) {
            if (!autoWalking) return;
            if (heldDir >= 0 || pendingState >= 0) {
                autoWalking = false;
                return;
            }
            if (now < nextAutoAt) return;
            if (pathIdx >= pathLen) {
                autoWalking = false;
                return;
            }
            int nx = pathX[pathIdx], ny = pathY[pathIdx];
            int dx = nx - playerX, dy = ny - playerY;
            if (Math.abs(dx) + Math.abs(dy) != 1) {
                autoWalking = false;
                return;
            }
            int hp0 = hp, seen0 = visibleEnemyCount(), depth0 = depth;
            boolean enemyThere = enemyAt(nx, ny) != null;
            boolean ok = tryMove(dx, dy);
            nextAutoAt = now + AUTO_STEP_MS;
            if (!ok || enemyThere || depth != depth0 || hp < hp0
				|| visibleEnemyCount() > seen0 || state != PLAYING) {
                autoWalking = false;
            } else {
                pathIdx++;
            }
        }

        // =====================================================================
        //  ACCIONES DEL JUGADOR
        // =====================================================================
        private int attackPower() {
            return 3 + level + weaponPower;
        }

        private int xpToNext() {
            return 35 + 25 * level;
        }

        private int regenInterval() {
            return Math.max(4, 10 - level / 2);
        }

        /** Devuelve true si se gasto un turno (o se cambio de piso). */
        private boolean tryMove(int dx, int dy) {
            if (state != PLAYING || pendingState >= 0) return false;
            int nx = playerX + dx, ny = playerY + dy;
            if (!inside(nx, ny)) return false;
            camFree = false;
            if (dx != 0) faceLeft = dx < 0;
            Enemy target = enemyAt(nx, ny);
            if (target != null) {
                attackEnemy(target, dx, dy);
                endTurn();
                return true;
            }
            int t = map[nx][ny];
            if (t == T_WALL) {
                long now = System.currentTimeMillis();
                if (now - lastWallMsgAt > 900) {
                    say("Una pared bloquea el camino", C_GRAY);
                    lastWallMsgAt = now;
                }
                return false;
            }
            if (t == T_LOCKED) {
                if (keys > 0) {
                    keys--;
                    map[nx][ny] = T_FLOOR;
                    say("Abres la puerta con la llave", C_YELLOW);
                    computeFov();
                    endTurn();
                    return true;
                }
                long now = System.currentTimeMillis();
                if (now - lastWallMsgAt > 900) {
                    say("Cerrada con llave. Busca una llave", C_ORANGE);
                    lastWallMsgAt = now;
                }
                return false;
            }
            playerX = nx;
            playerY = ny;
            pickupAt(nx, ny);
            if (map[nx][ny] == T_STAIRS) {
                descend();
                return true;
            }
            endTurn();
            return true;
        }

        private void attackEnemy(Enemy e, int dx, int dy) {
            pBumpX = dx;
            pBumpY = dy;
            pBumpT = 1f;
            boolean sneak = !e.awake;
            boolean crit = random.nextInt(100) < 12;
            e.awake = true;
            int dmg = attackPower() + random.nextInt(3);
            if (sneak || crit) dmg *= 2;
            e.hp -= dmg;
            e.flash = 0.15f;
            floatText(e.x + 0.5f, e.y, (sneak || crit) ? dmg + "!" : "" + dmg,
					  (sneak || crit) ? C_ORANGE : C_WHITE);
            shake = Math.max(shake, (sneak || crit) ? dp(5) : dp(2));
            if (e.hp <= 0) {
                killEnemy(e);
            } else if (sneak) {
                say("¡Ataque sorpresa! " + E_NAME[e.type] + " -" + dmg, C_ORANGE);
            } else if (crit) {
                say("¡Golpe crítico! " + E_NAME[e.type] + " -" + dmg, C_ORANGE);
            } else {
                say(E_NAME[e.type] + " -" + dmg, C_WHITE);
            }
        }

        private void killEnemy(Enemy e) {
            enemies.remove(e);
            kills++;
            xp += e.xp;
            int g = 1 + random.nextInt(3) + depth;
            gold += g;
            say(E_NAME[e.type] + " derrotado (+" + e.xp + " EXP)", C_GREEN);
            floatText(e.x + 0.5f, e.y - 0.3f, "+" + g, C_YELLOW);
            boolean hasItem = false;
            for (Item i : items) if (i.x == e.x && i.y == e.y) hasItem = true;
            if (!hasItem && e.type != E_BOSS && random.nextInt(100) < 10) {
                Item it = new Item();
                it.x = e.x;
                it.y = e.y;
                it.type = I_POTION;
                items.add(it);
            }
            while (xp >= xpToNext()) {
                xp -= xpToNext();
                level++;
                maxHp += 8;
                hp = Math.min(maxHp, hp + 8 + maxHp / 5);
                say("¡Nivel " + level + "! +8 vida máx.", C_CYAN);
                floatText(playerX + 0.5f, playerY - 0.4f, "NIVEL " + level, C_CYAN);
            }
            if (e.type == E_BOSS) bossDefeated(e);
        }

        private void bossDefeated(Enemy b) {
            enemies.clear();
            if (depth >= MAX_DEPTH) {
                say("¡Has derrotado al " + E_NAME[E_BOSS] + "!", C_YELLOW);
                finishRun(true);
                pendingState = VICTORY;
                pendingAt = System.currentTimeMillis() + 1400;
            } else {
                map[b.x][b.y] = T_STAIRS;
                say("Aparece una escalera hacia abajo", C_YELLOW);
            }
        }

        private void usePotion() {
            if (state != PLAYING || pendingState >= 0) return;
            if (potions <= 0) {
                say("No tienes pociones", C_GRAY);
                return;
            }
            if (hp >= maxHp) {
                say("Ya tienes la vida completa", C_GRAY);
                return;
            }
            potions--;
            int heal = Math.min(maxHp - hp, Math.max(20, maxHp * 45 / 100));
            hp += heal;
            say("Poción: +" + heal + " HP", C_GREEN);
            floatText(playerX + 0.5f, playerY, "+" + heal, C_GREEN);
            endTurn();
        }

        private void waitTurn() {
            if (state != PLAYING || pendingState >= 0) return;
            endTurn();
        }

        private void pickupAt(int x, int y) {
            for (int i = items.size() - 1; i >= 0; i--) {
                Item it = items.get(i);
                if (it.x != x || it.y != y) continue;
                items.remove(i);
                switch (it.type) {
                    case I_POTION:
                        potions++;
                        say("Recoges una poción", C_GREEN);
                        break;
                    case I_GOLD:
                        gold += it.power;
                        say("+" + it.power + " de oro", C_YELLOW);
                        floatText(x + 0.5f, y, "+" + it.power, C_YELLOW);
                        break;
                    case I_WEAPON:
                        giveWeapon(it.name, it.power);
                        break;
                    case I_ARMOR:
                        giveArmor(it.name, it.power);
                        break;
                    case I_KEY:
                        keys++;
                        say("Recoges una llave", C_YELLOW);
                        break;
                    case I_HEART:
                        maxHp += it.power;
                        hp = Math.min(maxHp, hp + it.power);
                        say("¡Corazón! +" + it.power + " vida máx.", C_RED);
                        break;
                    case I_CHEST:
                        openChest();
                        break;
                    default:
                        break;
                }
            }
        }

        private void giveWeapon(String name, int pow) {
            if (pow > weaponPower) {
                weaponPower = pow;
                weaponName = name;
                say("Empuñas: " + name + " (+" + pow + " ATQ)", C_CYAN);
            } else {
                gold += 8;
                say(name + " es peor: +8 de oro", C_GRAY);
            }
        }

        private void giveArmor(String name, int pow) {
            if (pow > armorPower) {
                armorPower = pow;
                armorName = name;
                say("Te equipas: " + name + " (+" + pow + " DEF)", C_CYAN);
            } else {
                gold += 8;
                say(name + " es peor: +8 de oro", C_GRAY);
            }
        }

        private void openChest() {
            potions += 2;
            int g = 40 + depth * 12;
            gold += g;
            say("¡Cofre! 2 pociones y " + g + " de oro", C_YELLOW);
            if (random.nextBoolean()) {
                int t = Math.min(W_NAME.length - 1, depth + random.nextInt(2));
                giveWeapon(W_NAME[t], W_POW[t]);
            } else {
                int t = Math.min(A_NAME.length - 1, depth + random.nextInt(2) - 1);
                t = Math.max(0, t);
                giveArmor(A_NAME[t], A_POW[t]);
            }
        }

        private void descend() {
            depth++;
            hp = Math.min(maxHp, hp + maxHp / 4);
            generateLevel();
        }

        private void endTurn() {
            turns++;
            computeFov();
            computeDistMap();
            enemyTurn();
            if (hp > 0 && hp < maxHp) {
                regenCount++;
                if (regenCount >= regenInterval()) {
                    regenCount = 0;
                    hp++;
                }
            }
        }

        // =====================================================================
        //  IA ENEMIGA
        // =====================================================================
        private void enemyTurn() {
            if (enemies.isEmpty()) return;
            Enemy[] snapshot = enemies.toArray(new Enemy[0]);
            for (Enemy e : snapshot) {
                if (pendingState >= 0 || state != PLAYING) break;
                if (!enemies.contains(e)) continue;
                e.energy += E_SPEED[e.type];
                while (e.energy >= 1f && pendingState < 0) {
                    e.energy -= 1f;
                    enemyAct(e);
                }
            }
        }

        private void enemyAct(Enemy e) {
            int d = Math.abs(e.x - playerX) + Math.abs(e.y - playerY);
            if (!e.awake) {
                if (visible[e.x][e.y] && d <= 6) {
                    int chance = d <= 2 ? 40 : 15;
                    if (random.nextInt(100) < chance) {
                        e.awake = true;
                        if (e.type == E_BOSS) say("¡El " + E_NAME[E_BOSS] + " despierta!", C_RED);
                    }
                }
                return;
            }
            if (e.type == E_BOSS) {
                e.counter++;
                if (e.counter % 8 == 0 && countType(E_SKEL) < 3 && summonAround(e)) return;
            }
            if (e.type == E_BAT && random.nextInt(100) < 35) {
                int k = random.nextInt(4);
                int nx = e.x + DX[k], ny = e.y + DY[k];
                if (inside(nx, ny) && enemyWalkable(nx, ny) && enemyAt(nx, ny) == null
					&& !(nx == playerX && ny == playerY)) {
                    e.x = nx;
                    e.y = ny;
                }
                return;
            }
            if (d == 1) {
                enemyAttack(e);
                return;
            }
            moveEnemyToward(e);
        }

        private int countType(int type) {
            int n = 0;
            for (Enemy e : enemies) if (e.type == type) n++;
            return n;
        }

        private boolean summonAround(Enemy boss) {
            int start = random.nextInt(4);
            for (int i = 0; i < 4; i++) {
                int k = (start + i) & 3;
                int nx = boss.x + DX[k], ny = boss.y + DY[k];
                if (inside(nx, ny) && map[nx][ny] == T_FLOOR && !occupied(nx, ny)) {
                    Enemy m = spawnEnemy(E_SKEL, nx, ny);
                    m.awake = true;
                    say("¡El " + E_NAME[E_BOSS] + " invoca un esqueleto!", C_RED);
                    return true;
                }
            }
            return false;
        }

        private void moveEnemyToward(Enemy e) {
            int here = dist[e.x][e.y];
            if (here < 0) return;
            int bestX = -1, bestY = -1, bestD = here;
            int start = random.nextInt(4);
            for (int i = 0; i < 4; i++) {
                int k = (start + i) & 3;
                int nx = e.x + DX[k], ny = e.y + DY[k];
                if (!inside(nx, ny) || dist[nx][ny] < 0) continue;
                if (nx == playerX && ny == playerY) continue;
                if (enemyAt(nx, ny) != null) continue;
                if (dist[nx][ny] < bestD) {
                    bestD = dist[nx][ny];
                    bestX = nx;
                    bestY = ny;
                }
            }
            if (bestX >= 0) {
                e.x = bestX;
                e.y = bestY;
            }
        }

        private void enemyAttack(Enemy e) {
            e.bumpX = Integer.compare(playerX, e.x);
            e.bumpY = Integer.compare(playerY, e.y);
            e.bumpT = 1f;
            if (random.nextInt(100) < 12) {
                floatText(playerX + 0.5f, playerY, "Esquivas", C_GRAY);
                say(E_NAME[e.type] + " falla", C_GRAY);
                return;
            }
            int dmg = Math.max(1, e.atk + random.nextInt(3) - 1 - armorPower);
            hp -= dmg;
            pFlash = 0.18f;
            shake = Math.max(shake, dp(4));
            floatText(playerX + 0.5f, playerY, "-" + dmg, C_RED);
            say(E_NAME[e.type] + " te golpea -" + dmg, C_RED);
            autoWalking = false;
            if (hp <= 0) {
                hp = 0;
                finishRun(false);
                pendingState = DEAD;
                pendingAt = System.currentTimeMillis() + 900;
            }
        }

        // =====================================================================
        //  PUNTUACION / MENSAJES
        // =====================================================================
        private void finishRun(boolean win) {
            lastScore = gold + depth * 100 + kills * 5 + level * 10 + (win ? 500 : 0);
            newRecord = lastScore > bestScore;
            SharedPreferences.Editor ed = prefs.edit();
            if (newRecord) {
                bestScore = lastScore;
                ed.putInt("best_score", bestScore);
            }
            if (depth > bestDepth) {
                bestDepth = depth;
                ed.putInt("best_depth", bestDepth);
            }
            ed.apply();
        }

        private void say(String s, int color) {
            LogMsg m = new LogMsg();
            m.text = s;
            m.color = color;
            m.time = System.currentTimeMillis();
            log.add(m);
            if (log.size() > 8) log.remove(0);
        }

        private void floatText(float tx, float ty, String s, int color) {
            FloatText t = new FloatText();
            t.x = tx;
            t.y = ty;
            t.text = s;
            t.color = color;
            t.life = 1.0f;
            texts.add(t);
            if (texts.size() > 24) texts.remove(0);
        }

        // =====================================================================
        //  ACTUALIZACION POR FOTOGRAMA
        // =====================================================================
        private void update(float dt) {
            long now = System.currentTimeMillis();
            time += dt;
            if (pendingState >= 0 && now >= pendingAt) {
                state = pendingState;
                stateSince = now;
                pendingState = -1;
                heldDir = -1;
                dpadPointer = -1;
                autoWalking = false;
                showMap = false;
                return;
            }
            if (state != PLAYING) return;

            float k = 1f - (float) Math.exp(-dt * 20f);
            pvx += (playerX - pvx) * k;
            pvy += (playerY - pvy) * k;
            if (pBumpT > 0) pBumpT = Math.max(0f, pBumpT - dt * 6f);
            if (pFlash > 0) pFlash -= dt;
            for (Enemy e : enemies) {
                e.vx += (e.x - e.vx) * k;
                e.vy += (e.y - e.vy) * k;
                if (e.bumpT > 0) e.bumpT = Math.max(0f, e.bumpT - dt * 6f);
                if (e.flash > 0) e.flash -= dt;
            }
            for (int i = texts.size() - 1; i >= 0; i--) {
                FloatText t = texts.get(i);
                t.life -= dt;
                t.y -= dt * 0.9f;
                if (t.life <= 0) texts.remove(i);
            }
            if (shake > 0) shake = Math.max(0f, shake - dt * dp(36));
            if (!camFree) {
                float kc = 1f - (float) Math.exp(-dt * 9f);
                camX += (pvx + 0.5f - camX) * kc;
                camY += (pvy + 0.5f - camY) * kc;
            }

            if (heldDir >= 0 && now >= nextRepeatAt) {
                tryMove(DX[heldDir], DY[heldDir]);
                nextRepeatAt = now + REPEAT_MS;
            }
            handleAutoWalk(now);
        }

        // =====================================================================
        //  DIBUJO
        // =====================================================================
        private void drawGame(Canvas c) {
            c.drawColor(COLOR_VOID);
            if (viewW <= 0 || btnPlay == null) return;
            if (state == MENU) {
                drawMenu(c);
                return;
            }
            if (state == DEAD || state == VICTORY) {
                drawEnd(c);
                return;
            }
            drawWorld(c);
            drawBossBar(c);
            drawHud(c);
            drawLog(c);
            drawControls(c);
            if (showMap) drawBigMap(c);
            drawBanner(c);
        }

        private void text(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
            textFit(c, s, x, y, size, color, align, 0f);
        }

        private void textFit(Canvas c, String s, float x, float y, float size, int color,
                             Paint.Align align, float maxW) {
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(align);
            paint.setTextSize(size);
            if (maxW > 0f) {
                float w = paint.measureText(s);
                if (w > maxW) {
                    size = size * maxW / w;
                    paint.setTextSize(size);
                }
            }
            float sh = Math.max(1f, size / 12f);
            paint.setColor(Color.argb(Color.alpha(color), 0, 0, 0));
            c.drawText(s, x + sh, y + sh, paint);
            paint.setColor(color);
            c.drawText(s, x, y, paint);
        }

        private void drawSprite(Canvas c, String[] rows, float left, float top, float size,
                                int override, boolean flip) {
            int h = rows.length;
            int w = rows[0].length();
            float step = size / Math.max(w, h);
            for (int j = 0; j < h; j++) {
                String row = rows[j];
                int y0 = Math.round(top + j * step), y1 = Math.round(top + (j + 1) * step);
                int n = Math.min(w, row.length());
                for (int i = 0; i < n; i++) {
                    char ch = row.charAt(i);
                    if (ch >= 128) continue;
                    int col = PAL[ch];
                    if (col == 0) continue;
                    int ii = flip ? (w - 1 - i) : i;
                    px.setColor(override != 0 ? override : col);
                    c.drawRect(Math.round(left + ii * step), y0, Math.round(left + (ii + 1) * step), y1, px);
                }
            }
        }

        // ---------- tiles en cache ----------
        private void ensureTileBitmaps() {
            int theme = themeIndex();
            if (tile == bmpTile && theme == bmpTheme) return;
            bmpTile = tile;
            bmpTheme = theme;
            for (int i = 0; i < floorBmp.length; i++) {
                if (floorBmp[i] != null) floorBmp[i].recycle();
                floorBmp[i] = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
                paintFloor(new Canvas(floorBmp[i]), tile, i, theme);
            }
            for (int i = 0; i < wallFaceBmp.length; i++) {
                if (wallFaceBmp[i] != null) wallFaceBmp[i].recycle();
                wallFaceBmp[i] = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
                paintWallFace(new Canvas(wallFaceBmp[i]), tile, i, theme);
            }
            if (wallTopBmp != null) wallTopBmp.recycle();
            wallTopBmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
            paintWallTop(new Canvas(wallTopBmp), tile, theme);
            if (stairsBmp != null) stairsBmp.recycle();
            stairsBmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
            paintStairs(new Canvas(stairsBmp), tile, theme);
            if (lockedBmp != null) lockedBmp.recycle();
            lockedBmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
            paintLocked(new Canvas(lockedBmp), tile, theme);
        }

        private void paintFloor(Canvas c, int s, int v, int th) {
            int base = LV_FLOOR[th];
            int m = Math.max(1, s / 14);
            px.setColor(base);
            c.drawRect(0, 0, s, s, px);
            px.setColor(shade(base, 1.15f));
            c.drawRect(0, 0, s, m, px);
            c.drawRect(0, 0, m, s, px);
            px.setColor(shade(base, 0.72f));
            c.drawRect(0, s - m, s, s, px);
            c.drawRect(s - m, 0, s, s, px);
            if (v == 1) {
                px.setColor(shade(base, 1.3f));
                c.drawRect(s * .18f, s * .22f, s * .32f, s * .32f, px);
                c.drawRect(s * .62f, s * .66f, s * .80f, s * .76f, px);
            } else if (v == 2) {
                px.setColor(shade(base, 0.6f));
                c.drawRect(s * .28f, s * .30f, s * .52f, s * .38f, px);
                c.drawRect(s * .48f, s * .38f, s * .58f, s * .66f, px);
                c.drawRect(s * .58f, s * .62f, s * .78f, s * .70f, px);
            } else if (v == 3) {
                px.setColor(shade(base, 0.85f));
                c.drawRect(s * .50f, s * .14f, s * .82f, s * .34f, px);
                c.drawRect(s * .16f, s * .58f, s * .40f, s * .78f, px);
            }
        }

        private void paintWallFace(Canvas c, int s, int v, int th) {
            int base = LV_WALL[th];
            int m = Math.max(1, s / 14);
            px.setColor(shade(base, 0.5f));
            c.drawRect(0, 0, s, s, px);
            int rows = 3;
            int rh = s / rows;
            int bw = s / 2;
            for (int row = 0; row < rows; row++) {
                int y = row * rh;
                int off = ((row + v) % 2 == 0) ? 0 : bw / 2;
                for (int k = -1; k < 3; k++) {
                    int bx = off + k * bw;
                    px.setColor(shade(base, 0.92f + 0.1f * ((k + row + v + 4) % 2)));
                    c.drawRect(bx + m, y + m, bx + bw, y + rh, px);
                    px.setColor(shade(base, 1.2f));
                    c.drawRect(bx + m, y + m, bx + bw, y + m + Math.max(1, m / 2), px);
                }
            }
        }

        private void paintWallTop(Canvas c, int s, int th) {
            int base = LV_WALL[th];
            px.setColor(shade(base, 0.40f));
            c.drawRect(0, 0, s, s, px);
            px.setColor(shade(base, 0.48f));
            c.drawRect(s * .15f, s * .25f, s * .35f, s * .35f, px);
            c.drawRect(s * .60f, s * .65f, s * .85f, s * .75f, px);
        }

        private void paintStairs(Canvas c, int s, int th) {
            paintFloor(c, s, 0, th);
            px.setColor(Color.rgb(100, 220, 255));
            c.drawRect(s * .10f, s * .10f, s * .90f, s * .90f, px);
            px.setColor(Color.rgb(14, 10, 20));
            c.drawRect(s * .14f, s * .14f, s * .86f, s * .86f, px);
            for (int i = 0; i < 4; i++) {
                px.setColor(Color.rgb(50 + i * 30, 44 + i * 26, 70 + i * 30));
                float inset = s * (.18f + i * .08f);
                float yy = s * (.18f + i * .17f);
                c.drawRect(inset, yy, s - inset, yy + s * .13f, px);
            }
        }

        private void paintLocked(Canvas c, int s, int th) {
            paintFloor(c, s, 0, th);
            px.setColor(Color.rgb(104, 66, 38));
            c.drawRect(s * .10f, s * .05f, s * .90f, s * .95f, px);
            px.setColor(Color.rgb(70, 42, 24));
            for (int i = 1; i < 4; i++) {
                c.drawRect(s * (.10f + .2f * i) - 1, s * .05f, s * (.10f + .2f * i) + 1, s * .95f, px);
            }
            px.setColor(Color.rgb(150, 150, 165));
            c.drawRect(s * .10f, s * .25f, s * .90f, s * .33f, px);
            c.drawRect(s * .10f, s * .67f, s * .90f, s * .75f, px);
            px.setColor(Color.rgb(250, 210, 60));
            c.drawRect(s * .42f, s * .42f, s * .58f, s * .58f, px);
            px.setColor(Color.rgb(30, 20, 10));
            c.drawRect(s * .48f, s * .47f, s * .52f, s * .54f, px);
        }

        private int hash(int x, int y) {
            int h = x * 73856093 ^ y * 19349663;
            return (h ^ (h >>> 13)) & 0x7fffffff;
        }

        private Bitmap tileBitmap(int x, int y) {
            int t = map[x][y];
            if (t == T_WALL) {
                if (y + 1 < MAP_H && map[x][y + 1] != T_WALL) return wallFaceBmp[hash(x, y) % 3];
                return wallTopBmp;
            }
            if (t == T_STAIRS) return stairsBmp;
            if (t == T_LOCKED) return lockedBmp;
            int h = hash(x, y) % 7;
            return floorBmp[h < 4 ? 0 : h - 3];
        }

        private boolean isTorch(int x, int y) {
            return y + 1 < MAP_H && map[x][y + 1] != T_WALL && hash(x, y) % 17 == 0;
        }

        // ---------- mundo ----------
        private void drawWorld(Canvas c) {
            float vw = vpR - vpL, vh = vpB - vpT;
            float base = clampf(Math.min(vw, vh) / 10f, dp(30), dp(56));
            tile = Math.max(10, Math.round(base * zoom));
            ensureTileBitmaps();

            c.save();
            c.clipRect(vpL, vpT, vpR, vpB);
            c.drawColor(COLOR_VOID);

            int shx = 0, shy = 0;
            if (shake > 0.5f) {
                shx = Math.round((random.nextFloat() - 0.5f) * 2f * shake);
                shy = Math.round((random.nextFloat() - 0.5f) * 2f * shake);
            }
            int ox = Math.round((vpL + vpR) / 2f - camX * tile) + shx;
            int oy = Math.round((vpT + vpB) / 2f - camY * tile) + shy;
            mapOx = ox;
            mapOy = oy;

            int x0 = Math.max(0, (int) Math.floor((vpL - ox) / (float) tile));
            int x1 = Math.min(MAP_W - 1, (int) Math.floor((vpR - ox) / (float) tile));
            int y0 = Math.max(0, (int) Math.floor((vpT - oy) / (float) tile));
            int y1 = Math.min(MAP_H - 1, (int) Math.floor((vpB - oy) / (float) tile));

            torchCount = 0;
            for (int ty = y0; ty <= y1; ty++) {
                for (int tx = x0; tx <= x1; tx++) {
                    if (!explored[tx][ty]) continue;
                    int sx = ox + tx * tile, sy = oy + ty * tile;
                    c.drawBitmap(tileBitmap(tx, ty), sx, sy, visible[tx][ty] ? bmpPaint : dimPaint);
                    if (visible[tx][ty] && map[tx][ty] == T_WALL && torchCount < torchX.length
						&& isTorch(tx, ty)) {
                        torchX[torchCount] = sx;
                        torchY[torchCount] = sy;
                        torchCount++;
                    }
                }
            }
            for (int i = 0; i < torchCount; i++) drawTorch(c, torchX[i], torchY[i], i);

            for (Item it : items) {
                if (it.x >= 0 && visible[it.x][it.y]) drawItem(c, it, ox, oy);
            }
            for (Enemy e : enemies) {
                if (visible[e.x][e.y]) drawEnemy(c, e, ox, oy);
            }
            drawPlayer(c, ox, oy);

            for (FloatText t : texts) {
                int alpha = (int) (255 * clampf(t.life / 0.4f, 0f, 1f));
                int col = (t.color & 0x00FFFFFF) | (alpha << 24);
                text(c, t.text, ox + t.x * tile, oy + t.y * tile, dp(15), col, Paint.Align.CENTER);
            }
            if (pFlash > 0) {
                px.setColor(Color.argb((int) (80 * clampf(pFlash / 0.18f, 0f, 1f)), 255, 0, 0));
                c.drawRect(vpL, vpT, vpR, vpB, px);
            }
            c.restore();
        }

        private void drawTorch(Canvas c, int sx, int sy, int idx) {
            float f = (float) (Math.sin(time * 9f + idx * 1.7f) * 0.5 + 0.5);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(28 + (int) (22 * f), 255, 150, 50));
            c.drawCircle(sx + tile / 2f, sy + tile * 0.55f, tile * (1.3f + 0.15f * f), paint);
            px.setColor(Color.rgb(255, 150, 40));
            c.drawRect(sx + tile * .40f, sy + tile * (.30f - .04f * f), sx + tile * .60f, sy + tile * .58f, px);
            px.setColor(Color.rgb(255, 230, 120));
            c.drawRect(sx + tile * .46f, sy + tile * .40f, sx + tile * .54f, sy + tile * .58f, px);
            px.setColor(Color.rgb(90, 60, 40));
            c.drawRect(sx + tile * .45f, sy + tile * .58f, sx + tile * .55f, sy + tile * .78f, px);
        }

        private void drawItem(Canvas c, Item it, int ox, int oy) {
            float sx = ox + it.x * tile, sy = oy + it.y * tile;
            float size = tile * 0.72f;
            float bob = (float) Math.sin(time * 3f + it.x * 1.3f + it.y) * tile * 0.03f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(70, 0, 0, 0));
            rect.set(sx + tile * .22f, sy + tile * .78f, sx + tile * .78f, sy + tile * .94f);
            c.drawOval(rect, paint);
            drawSprite(c, ITEM_SPR[it.type], sx + (tile - size) / 2f, sy + (tile - size) / 2f + bob,
					   size, 0, false);
        }

        private void drawEnemy(Canvas c, Enemy e, int ox, int oy) {
            float bx = 0f, by = 0f;
            if (e.bumpT > 0) {
                float o = (float) Math.sin(e.bumpT * Math.PI) * 0.35f;
                bx = e.bumpX * o;
                by = e.bumpY * o;
            }
            float sx = ox + (e.vx + bx) * tile;
            float sy = oy + (e.vy + by) * tile;
            float size = tile * (e.type == E_BOSS ? 1.0f : 0.9f);
            float bob = e.awake ? (float) Math.sin(time * 7f + e.phase) * tile * 0.03f : 0f;
            float left = sx + (tile - size) / 2f;
            float top = sy + (tile - size) / 2f + bob;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(70, 0, 0, 0));
            rect.set(left + size * .15f, sy + tile * .84f, left + size * .85f, sy + tile * .98f);
            c.drawOval(rect, paint);
            drawSprite(c, E_SPR[e.type], left, top, size, e.flash > 0 ? Color.WHITE : 0, playerX < e.x);
            if (e.hp < e.maxHp) {
                float bw = tile * 0.8f, bh = Math.max(2f, tile * 0.09f);
                float bxx = sx + tile * 0.1f, byy = top - bh - 1;
                px.setColor(Color.rgb(40, 10, 10));
                c.drawRect(bxx, byy, bxx + bw, byy + bh, px);
                px.setColor(Color.rgb(230, 60, 60));
                c.drawRect(bxx, byy, bxx + bw * e.hp / e.maxHp, byy + bh, px);
            }
            if (!e.awake) {
                float zf = (float) Math.sin(time * 2f + e.phase) * tile * 0.05f;
                text(c, "z", sx + tile * .82f, sy + tile * .28f + zf, tile * 0.32f,
					 Color.argb(210, 200, 220, 255), Paint.Align.CENTER);
            }
        }

        private void drawPlayer(Canvas c, int ox, int oy) {
            float bx = 0f, by = 0f;
            if (pBumpT > 0) {
                float o = (float) Math.sin(pBumpT * Math.PI) * 0.35f;
                bx = pBumpX * o;
                by = pBumpY * o;
            }
            float sx = ox + (pvx + bx) * tile;
            float sy = oy + (pvy + by) * tile;
            float size = tile * 0.92f;
            float bob = (float) Math.sin(time * 4f) * tile * 0.02f;
            float left = sx + (tile - size) / 2f;
            float top = sy + (tile - size) / 2f + bob;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(80, 0, 0, 0));
            rect.set(left + size * .15f, sy + tile * .84f, left + size * .85f, sy + tile * .98f);
            c.drawOval(rect, paint);
            drawSprite(c, SPR_PLAYER, left, top, size,
					   pFlash > 0 ? Color.rgb(255, 90, 90) : 0, faceLeft);
        }

        // ---------- HUD ----------
        private void bar(Canvas c, float x, float y, float w, float h, float frac, int fill, int back) {
            frac = clampf(frac, 0f, 1f);
            px.setColor(Color.rgb(8, 6, 12));
            c.drawRect(x - 1, y - 1, x + w + 1, y + h + 1, px);
            px.setColor(back);
            c.drawRect(x, y, x + w, y + h, px);
            px.setColor(fill);
            c.drawRect(x, y, x + w * frac, y + h, px);
            px.setColor(shade(fill, 1.35f));
            c.drawRect(x, y, x + w * frac, y + h * 0.3f, px);
        }

        private void drawHud(Canvas c) {
            px.setColor(Color.rgb(20, 16, 30));
            c.drawRect(0, 0, viewW, hudH, px);
            px.setColor(Color.rgb(60, 50, 90));
            c.drawRect(0, hudH - dp(2), viewW, hudH, px);
            float pad = dp(8);
            float barW = Math.min(viewW * 0.5f, dp(220));
            float y = dp(7), h = dp(18);
            bar(c, pad, y, barW, h, hp / (float) maxHp, Color.rgb(200, 40, 60), Color.rgb(60, 15, 25));
            text(c, "HP " + hp + "/" + maxHp, pad + barW / 2f, y + h * 0.78f, dp(12), C_WHITE, Paint.Align.CENTER);
            y = dp(30);
            h = dp(9);
            bar(c, pad, y, barW, h, xp / (float) xpToNext(), Color.rgb(80, 150, 255), Color.rgb(20, 30, 60));
            text(c, "Nv " + level, pad + barW + dp(6), y + h, dp(12), C_CYAN, Paint.Align.LEFT);
            text(c, "ATQ " + attackPower() + "  DEF " + armorPower, pad, dp(56), dp(11), C_GRAY, Paint.Align.LEFT);
            float rx = viewW - pad;
            text(c, "PISO " + depth + "/" + MAX_DEPTH, rx, dp(20), dp(15), C_YELLOW, Paint.Align.RIGHT);
            text(c, "ORO " + gold, rx, dp(37), dp(13), C_ORANGE, Paint.Align.RIGHT);
            if (keys > 0) {
                text(c, "LLAVE x" + keys, rx, dp(54), dp(11), C_YELLOW, Paint.Align.RIGHT);
            }
        }

        private void drawBossBar(Canvas c) {
            for (Enemy e : enemies) {
                if (e.type == E_BOSS && e.awake && visible[e.x][e.y]) {
                    float w = (vpR - vpL) * 0.6f;
                    float x = (vpL + vpR) / 2f - w / 2f;
                    float y = vpT + dp(26);
                    bar(c, x, y, w, dp(10), e.hp / (float) e.maxHp, Color.rgb(170, 60, 210), Color.rgb(40, 14, 54));
                    text(c, E_NAME[E_BOSS].toUpperCase(), (vpL + vpR) / 2f, y - dp(4), dp(12), C_WHITE, Paint.Align.CENTER);
                    return;
                }
            }
        }

        private void drawLog(Canvas c) {
            long now = System.currentTimeMillis();
            float x = dp(8), y = vpT + dp(16);
            float maxW = viewW - dp(16) - dp(76);
            int from = Math.max(0, log.size() - 4);
            for (int i = from; i < log.size(); i++) {
                LogMsg m = log.get(i);
                long age = now - m.time;
                if (age > 5000) continue;
                int alpha = age > 4000 ? (int) (255 * (5000 - age) / 1000f) : 255;
                int col = (m.color & 0x00FFFFFF) | (alpha << 24);
                textFit(c, m.text, x, y, dp(12), col, Paint.Align.LEFT, maxW);
                y += dp(16);
            }
        }

        // ---------- controles ----------
        private void drawBtnBase(Canvas c, RectF r, boolean pressed, boolean enabled) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(pressed ? Color.argb(235, 110, 96, 170) : Color.argb(enabled ? 185 : 110, 44, 38, 72));
            c.drawRoundRect(r, dp(10), dp(10), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(Color.argb(enabled ? 230 : 120, 160, 150, 215));
            c.drawRoundRect(r, dp(10), dp(10), paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawArrow(Canvas c, RectF r, int dir) {
            float cx = r.centerX(), cy = r.centerY();
            float a = Math.min(r.width(), r.height()) * 0.26f;
            float ux = DX[dir], uy = DY[dir];
            float vx = -uy, vy = ux;
            path.reset();
            path.moveTo(cx + ux * a, cy + uy * a);
            path.lineTo(cx - ux * a + vx * a, cy - uy * a + vy * a);
            path.lineTo(cx - ux * a - vx * a, cy - uy * a - vy * a);
            path.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            c.drawPath(path, paint);
        }

        private void drawControls(Canvas c) {
            long now = System.currentTimeMillis();
            if (portrait) {
                px.setColor(Color.rgb(20, 16, 30));
                c.drawRect(0, vpB, viewW, viewH, px);
                px.setColor(Color.rgb(60, 50, 90));
                c.drawRect(0, vpB, viewW, vpB + dp(2), px);
            }
            for (int i = 0; i < 4; i++) {
                drawBtnBase(c, dirBtns[i], heldDir == i, true);
                drawArrow(c, dirBtns[i], i);
            }
            boolean pressedPotion = now < btnFlashUntil[BTN_POTION];
            drawBtnBase(c, btnPotion, pressedPotion, potions > 0);
            float is = btnPotion.height() * 0.62f;
            drawSprite(c, SPR_POTION, btnPotion.left + dp(10), btnPotion.centerY() - is / 2f, is, 0, false);
            text(c, "x" + potions, btnPotion.right - dp(10), btnPotion.centerY() + dp(7), dp(20),
				 C_WHITE, Paint.Align.RIGHT);

            drawBtnBase(c, btnWait, now < btnFlashUntil[BTN_WAIT], true);
            textFit(c, "ESPERAR", btnWait.centerX(), btnWait.centerY() + dp(5), dp(13), C_WHITE,
                    Paint.Align.CENTER, btnWait.width() - dp(10));

            drawBtnBase(c, btnMap, now < btnFlashUntil[BTN_MAP], true);
            text(c, "MAPA", btnMap.centerX(), btnMap.centerY() + dp(5), dp(13), C_WHITE, Paint.Align.CENTER);
        }

        private void drawBigMap(Canvas c) {
            px.setColor(Color.argb(238, 8, 6, 14));
            c.drawRect(vpL, vpT, vpR, vpB, px);
            float sc = Math.min((vpR - vpL - dp(24)) / MAP_W, (vpB - vpT - dp(48)) / MAP_H);
            float mx = (vpL + vpR) / 2f - MAP_W * sc / 2f;
            float my = vpT + dp(30);
            for (int x = 0; x < MAP_W; x++) {
                for (int y = 0; y < MAP_H; y++) {
                    if (!explored[x][y]) continue;
                    int t = map[x][y];
                    if (t == T_WALL) px.setColor(Color.rgb(64, 58, 84));
                    else if (t == T_STAIRS) px.setColor(Color.rgb(100, 220, 255));
                    else if (t == T_LOCKED) px.setColor(Color.rgb(250, 190, 60));
                    else px.setColor(Color.rgb(150, 142, 172));
                    c.drawRect(mx + x * sc, my + y * sc, mx + (x + 1) * sc, my + (y + 1) * sc, px);
                }
            }
            for (Item it : items) {
                if (visible[it.x][it.y] && (it.type == I_CHEST || it.type == I_KEY)) {
                    px.setColor(Color.rgb(255, 220, 60));
                    c.drawRect(mx + it.x * sc, my + it.y * sc, mx + (it.x + 1) * sc, my + (it.y + 1) * sc, px);
                }
            }
            px.setColor(Color.rgb(230, 60, 60));
            for (Enemy e : enemies) {
                if (visible[e.x][e.y]) {
                    c.drawRect(mx + e.x * sc, my + e.y * sc, mx + (e.x + 1) * sc, my + (e.y + 1) * sc, px);
                }
            }
            boolean blink = ((int) (time * 4f)) % 2 == 0;
            px.setColor(blink ? Color.WHITE : Color.rgb(64, 124, 224));
            float pr = Math.max(sc, dp(4));
            c.drawRect(mx + (playerX + 0.5f) * sc - pr / 2f, my + (playerY + 0.5f) * sc - pr / 2f,
					   mx + (playerX + 0.5f) * sc + pr / 2f, my + (playerY + 0.5f) * sc + pr / 2f, px);
            text(c, "MAPA - toca para cerrar", (vpL + vpR) / 2f, vpT + dp(20), dp(13), C_WHITE, Paint.Align.CENTER);
        }

        private void drawBanner(Canvas c) {
            long now = System.currentTimeMillis();
            if (now >= bannerUntil) return;
            float left = (bannerUntil - now) / 1000f;
            float a = Math.min(1f, left / 0.7f) * Math.min(1f, (now - bannerStart) / 250f);
            int alpha = (int) (255 * clampf(a, 0f, 1f));
            float cy = vpT + (vpB - vpT) * 0.30f;
            px.setColor(Color.argb((int) (150 * clampf(a, 0f, 1f)), 0, 0, 0));
            c.drawRect(0, cy - dp(34), viewW, cy + dp(26), px);
            textFit(c, bannerTitle, viewW / 2f, cy, dp(26), Color.argb(alpha, 255, 224, 90),
                    Paint.Align.CENTER, viewW - dp(24));
            textFit(c, bannerSub, viewW / 2f, cy + dp(18), dp(14), Color.argb(alpha, 230, 230, 245),
                    Paint.Align.CENTER, viewW - dp(24));
        }

        // ---------- pantallas ----------
        private void drawBigButton(Canvas c, RectF r, String label) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(88, 66, 150));
            c.drawRoundRect(r, dp(12), dp(12), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(3));
            paint.setColor(Color.rgb(190, 170, 255));
            c.drawRoundRect(r, dp(12), dp(12), paint);
            paint.setStyle(Paint.Style.FILL);
            text(c, label, r.centerX(), r.centerY() + dp(7), dp(20), C_WHITE, Paint.Align.CENTER);
        }

        private void drawMenu(Canvas c) {
            float cx = viewW / 2f;
            float tsize = Math.min(dp(36), viewW * 0.10f);
            text(c, "PIXEL DUNGEON", cx, viewH * 0.17f, tsize, Color.rgb(190, 130, 255), Paint.Align.CENTER);
            textFit(c, "Desciende " + MAX_DEPTH + " pisos de la mazmorra", cx, viewH * 0.17f + dp(26), dp(14),
                    C_WHITE, Paint.Align.CENTER, viewW - dp(24));
            textFit(c, "y derrota al " + E_NAME[E_BOSS], cx, viewH * 0.17f + dp(44), dp(14),
                    C_WHITE, Paint.Align.CENTER, viewW - dp(24));
            float s = Math.min(dp(72), viewH * 0.13f);
            float gap = s * 0.3f;
            float x = cx - (s * 3 + gap * 2) / 2f;
            float y = viewH * 0.17f + dp(62);
            float bob = (float) Math.sin(time * 3f) * s * 0.04f;
            drawSprite(c, SPR_PLAYER, x, y + bob, s, 0, false);
            drawSprite(c, SPR_ORC, x + s + gap, y - bob, s, 0, true);
            drawSprite(c, SPR_BOSS, x + (s + gap) * 2, y + bob, s, 0, true);
            if (bestScore > 0) {
                text(c, "Récord: " + bestScore + " pts · piso " + bestDepth, cx, btnPlay.top - dp(14), dp(13),
					 C_YELLOW, Paint.Align.CENTER);
            }
            drawBigButton(c, btnPlay, "JUGAR");
            float hy = btnPlay.bottom + dp(28);
            float maxW = viewW - dp(20);
            textFit(c, "Toca el mapa o usa la cruceta para moverte", cx, hy, dp(12), C_GRAY, Paint.Align.CENTER, maxW);
            textFit(c, "Camina contra un enemigo para atacarlo", cx, hy + dp(18), dp(12), C_GRAY, Paint.Align.CENTER, maxW);
            textFit(c, "Pellizca para zoom · arrastra para mirar", cx, hy + dp(36), dp(12), C_GRAY, Paint.Align.CENTER, maxW);
        }

        private void drawEnd(Canvas c) {
            boolean win = state == VICTORY;
            float cx = viewW / 2f;
            float tsize = Math.min(dp(36), viewW * 0.10f);
            text(c, win ? "¡VICTORIA!" : "HAS MUERTO", cx, viewH * 0.16f, tsize,
				 win ? C_YELLOW : C_RED, Paint.Align.CENTER);
            textFit(c, win ? "Derrotaste al " + E_NAME[E_BOSS] : "Caíste en el piso " + depth + " de " + MAX_DEPTH,
                    cx, viewH * 0.16f + dp(28), dp(14), C_WHITE, Paint.Align.CENTER, viewW - dp(24));
            float y = viewH * 0.16f + dp(62);
            float ls = dp(20);
            text(c, "Nivel " + level + "   Oro " + gold, cx, y, dp(14), C_WHITE, Paint.Align.CENTER);
            text(c, "Enemigos derrotados: " + kills, cx, y + ls, dp(14), C_WHITE, Paint.Align.CENTER);
            text(c, "Turnos: " + turns, cx, y + ls * 2, dp(14), C_WHITE, Paint.Align.CENTER);
            text(c, "PUNTUACIÓN: " + lastScore, cx, y + ls * 3 + dp(8), dp(18), C_YELLOW, Paint.Align.CENTER);
            if (newRecord) {
                text(c, "¡NUEVO RÉCORD!", cx, y + ls * 4 + dp(10), dp(14), C_ORANGE, Paint.Align.CENTER);
            }
            drawBigButton(c, btnRetry, "REINTENTAR");
            drawBigButton(c, btnMenu, "MENÚ");
        }

        // =====================================================================
        //  ENTRADA TACTIL
        // =====================================================================
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            synchronized (lock) {
                scaleDetector.onTouchEvent(e);
                int action = e.getActionMasked();
                int idx = e.getActionIndex();
                switch (action) {
                    case MotionEvent.ACTION_DOWN:
                    case MotionEvent.ACTION_POINTER_DOWN:
                        pointerDown(e.getPointerId(idx), e.getX(idx), e.getY(idx));
                        break;
                    case MotionEvent.ACTION_MOVE:
                        for (int i = 0; i < e.getPointerCount(); i++) {
                            pointerMove(e.getPointerId(i), e.getX(i), e.getY(i));
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_POINTER_UP:
                        pointerUp(e.getPointerId(idx), e.getX(idx), e.getY(idx));
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        dpadPointer = -1;
                        heldDir = -1;
                        mapPointer = -1;
                        break;
                    default:
                        break;
                }
            }
            return true;
        }

        private int dpadDirAt(float x, float y) {
            for (int i = 0; i < 4; i++) if (dirBtns[i] != null && dirBtns[i].contains(x, y)) return i;
            return -1;
        }

        private void pointerDown(int id, float x, float y) {
            if (btnPlay == null) return;
            long now = System.currentTimeMillis();
            if (state == MENU) {
                if (btnPlay.contains(x, y)) newGame();
                return;
            }
            if (state == DEAD || state == VICTORY) {
                if (now - stateSince < 700) return;
                if (btnRetry.contains(x, y)) {
                    newGame();
                } else if (btnMenu.contains(x, y)) {
                    state = MENU;
                    stateSince = now;
                }
                return;
            }
            if (pendingState >= 0) return;
            if (showMap) {
                showMap = false;
                return;
            }
            int d = dpadDirAt(x, y);
            if (d >= 0) {
                dpadPointer = id;
                heldDir = d;
                autoWalking = false;
                tryMove(DX[d], DY[d]);
                nextRepeatAt = now + REPEAT_FIRST_MS;
                return;
            }
            if (btnPotion.contains(x, y)) {
                btnFlashUntil[BTN_POTION] = now + 120;
                autoWalking = false;
                usePotion();
                return;
            }
            if (btnWait.contains(x, y)) {
                btnFlashUntil[BTN_WAIT] = now + 120;
                autoWalking = false;
                waitTurn();
                return;
            }
            if (btnMap.contains(x, y)) {
                btnFlashUntil[BTN_MAP] = now + 120;
                showMap = true;
                return;
            }
            if (y >= vpT && y <= vpB) {
                if (mapPointer == -1) {
                    mapPointer = id;
                    downX = lastX = x;
                    downY = lastY = y;
                    dragging = false;
                    tapCancelled = false;
                } else {
                    tapCancelled = true;
                }
            }
        }

        private void pointerMove(int id, float x, float y) {
            if (state != PLAYING) return;
            long now = System.currentTimeMillis();
            if (id == dpadPointer) {
                int d = dpadDirAt(x, y);
                if (d != heldDir) {
                    heldDir = d;
                    if (d >= 0 && pendingState < 0) {
                        tryMove(DX[d], DY[d]);
                        nextRepeatAt = now + REPEAT_FIRST_MS;
                    }
                }
                return;
            }
            if (id == mapPointer) {
                float slop = dp(10);
                if (!dragging && (Math.abs(x - downX) > slop || Math.abs(y - downY) > slop)) {
                    dragging = true;
                }
                if (dragging && !tapCancelled && !scaleDetector.isInProgress()) {
                    camX = clampf(camX - (x - lastX) / tile, 0f, MAP_W);
                    camY = clampf(camY - (y - lastY) / tile, 0f, MAP_H);
                    camFree = true;
                }
                lastX = x;
                lastY = y;
            }
        }

        private void pointerUp(int id, float x, float y) {
            if (id == dpadPointer) {
                dpadPointer = -1;
                heldDir = -1;
            }
            if (id == mapPointer) {
                boolean tap = !dragging && !tapCancelled && !scaleDetector.isInProgress();
                mapPointer = -1;
                if (tap && state == PLAYING && pendingState < 0 && !showMap) mapTap(x, y);
            }
        }

        private void mapTap(float x, float y) {
            int tx = (int) Math.floor((x - mapOx) / (float) tile);
            int ty = (int) Math.floor((y - mapOy) / (float) tile);
            if (!inside(tx, ty)) return;
            if (tx == playerX && ty == playerY) {
                autoWalking = false;
                waitTurn();
                return;
            }
            int dx = tx - playerX, dy = ty - playerY;
            if (Math.abs(dx) + Math.abs(dy) == 1) {
                autoWalking = false;
                tryMove(dx, dy);
                return;
            }
            if (!explored[tx][ty]) {
                say("Aún no has explorado esa zona", C_GRAY);
                return;
            }
            startAutoPath(tx, ty);
        }

        // =====================================================================
        //  CLASES AUXILIARES
        // =====================================================================
        private static class Room {
            final int x, y, w, h;

            Room(int x, int y, int w, int h) {
                this.x = x;
                this.y = y;
                this.w = w;
                this.h = h;
            }

            int cx() {
                return x + w / 2;
            }

            int cy() {
                return y + h / 2;
            }

            boolean intersects(Room r, int pad) {
                return x - pad < r.x + r.w && x + w + pad > r.x
					&& y - pad < r.y + r.h && y + h + pad > r.y;
            }
        }

        private static class Enemy {
            int x, y, type, hp, maxHp, atk, xp, counter;
            float vx, vy, energy, bumpX, bumpY, bumpT, flash, phase;
            boolean awake;
        }

        private static class Item {
            int x, y, type, power;
            String name;
        }

        private static class FloatText {
            float x, y, life;
            String text;
            int color;
        }

        private static class LogMsg {
            String text;
            int color;
            long time;
        }
    }
}

