package cu.lazaroysr96.classicgames;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;

/**
 * Logica pura del tablero (sin dependencias de Android, se puede probar en JVM).
 *
 * Flujo de una jugada:
 *   1. isValidSwap(...)  -> la vista decide si anima un swap valido o uno rechazado.
 *   2. commitSwap(...)   -> intercambia las casillas y descuenta un movimiento.
 *   3. nextStep()        -> se llama en bucle; cada llamada resuelve UNA ronda
 *                           (limpiar, crear especiales, gravedad, rellenar) y
 *                           devuelve los datos para animarla. null = tablero estable.
 *
 * Especiales (se crean al combinar):
 *   4 en linea           -> SP_ROW / SP_COL  (limpia fila / columna)
 *   forma L, T o +       -> SP_BOMB          (explosion en area)
 *   5 o mas en linea     -> SP_COLOR         (bomba de color)
 *
 * Combos al intercambiar dos especiales:
 *   color + color        -> limpia todo el tablero
 *   color + linea/bomba  -> todas las gemas de ese color se vuelven linea/bomba y explotan
 *   color + gema normal  -> limpia todas las gemas de ese color
 *   linea + linea        -> cruz (fila + columna)
 *   linea + bomba        -> cruz gruesa (3 filas + 3 columnas)
 *   bomba + bomba        -> explosion grande
 */
public class JewelBoard {

    // ---- tipos de casilla (type[][]) ----
    public static final int EMPTY = 0;
    /** 1..6 = gemas de color */
    public static final int ROCK = 7;
    /** portador de la bomba de color */
    public static final int WILD = 8;

    // ---- especiales (special[][]) ----
    public static final int SP_NONE = 0;
    public static final int SP_ROW = 1;
    public static final int SP_COL = 2;
    public static final int SP_BOMB = 3;
    public static final int SP_COLOR = 4;

    // ---- combos por swap (Step.combo) ----
    public static final int COMBO_NONE = 0;
    public static final int COMBO_COLOR = 1;
    public static final int COMBO_COLOR_SPECIAL = 2;
    public static final int COMBO_ALL = 3;
    public static final int COMBO_CROSS = 4;
    public static final int COMBO_BIG_CROSS = 5;
    public static final int COMBO_BIG_BOMB = 6;

    /**
     * true  = 4 en fila crea especial de COLUMNA (y 4 en columna crea de FILA),
     *         como Candy Crush. false = misma orientacion que la combinacion.
     */
    public static final boolean LINE_BOMB_PERPENDICULAR = true;

    /** Radio al cuadrado de la bomba (5 = cuadro 5x5 sin esquinas) y de bomba+bomba. */
    public static final int BOMB_R2 = 5;
    public static final int BOMB_COMBO_R2 = 13;

    public static final int POINTS_GEM = 10;
    public static final int POINTS_CHAIN_BONUS = 5;
    public static final int POINTS_SPECIAL_CREATE = 50;
    public static final int POINTS_SPECIAL_USE = 40;
    public static final int POINTS_COMBO = 200;
    public static final int POINTS_PER_MOVE_LEFT = 50;

    /** Resultado de una ronda de resolucion, pensado para animar. */
    public static class Step {
        /** {x, y, type, special} de cada casilla eliminada */
        public final ArrayList<int[]> cleared = new ArrayList<int[]>();
        /** {x, y} (posicion final) de cada especial recien creado */
        public final ArrayList<int[]> spawned = new ArrayList<int[]>();
        /** {x, toY, fromY}; fromY negativo = ficha nueva que entra por arriba */
        public final ArrayList<int[]> moves = new ArrayList<int[]>();
        public int points;
        public int chain;
        public int activations;
        public int combo = COMBO_NONE;
        public boolean rockHit;
        public boolean jellyBroken;
    }

    private static class Run {
        int x, y, len, color;
        boolean horiz;
    }

    public final LevelConfig config;
    public final int cols, rows, numColors;
    public final int[][] type;
    public final int[][] special;
    public final int[][] jelly;
    public final int[][] rockHp;
    public final boolean[][] active;

    public int score;
    public int movesLeft;
    public int chain;
    public int jellyLeft;
    public int rocksLeft;
    public final int[] collected = new int[9];
    public final int[] created = new int[5];
    public final int[] used = new int[5];

    private final int[] objTarget;
    private final Random random;

    private boolean hasSwap;
    private final int[] swapA = new int[2];
    private final int[] swapB = new int[2];

    // buffers de una ronda
    private boolean[][] cl;
    private boolean[][] rh;
    private final ArrayList<int[]> queue = new ArrayList<int[]>();

    public JewelBoard(LevelConfig cfg, Random rnd) {
        config = cfg;
        random = rnd;
        cols = cfg.cols;
        rows = cfg.rows;
        numColors = cfg.colors;
        type = new int[cols][rows];
        special = new int[cols][rows];
        jelly = new int[cols][rows];
        rockHp = new int[cols][rows];
        active = new boolean[cols][rows];
        movesLeft = cfg.moves;
        objTarget = new int[cfg.objectives.size()];
        build();
    }

    // ------------------------------------------------------------------
    // Construccion
    // ------------------------------------------------------------------

    private void build() {
        String[] lay = config.layout;
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                char ch = '.';
                if (lay != null && y < lay.length && lay[y] != null && x < lay[y].length()) {
                    ch = lay[y].charAt(x);
                }
                active[x][y] = true;
                switch (ch) {
                    case '#': active[x][y] = false; break;
                    case 'j': jelly[x][y] = 1; break;
                    case 'J': jelly[x][y] = 2; break;
                    case 'r': type[x][y] = ROCK; rockHp[x][y] = 1; break;
                    case 'R': type[x][y] = ROCK; rockHp[x][y] = 2; break;
                    default: break;
                }
            }
        }
        int tries = 0;
        do {
            fillGems();
            applyInitialSpecials();
            tries++;
        } while (!hasPossibleMove() && tries < 200);

        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < rows; y++) {
                jellyLeft += jelly[x][y];
                if (type[x][y] == ROCK) rocksLeft++;
            }
        }
        int initialJelly = jellyLeft;
        int initialRocks = rocksLeft;
        for (int i = 0; i < objTarget.length; i++) {
            LevelConfig.Objective o = config.objectives.get(i);
            if (o.type == LevelConfig.OBJ_JELLY) {
                objTarget[i] = o.target > 0 ? Math.min(o.target, initialJelly) : initialJelly;
            } else if (o.type == LevelConfig.OBJ_ROCK) {
                objTarget[i] = o.target > 0 ? Math.min(o.target, initialRocks) : initialRocks;
            } else {
                objTarget[i] = o.target;
            }
        }
        this.initialJelly = initialJelly;
        this.initialRocks = initialRocks;
    }

    private int initialJelly, initialRocks;

    private int randomGem() {
        return 1 + random.nextInt(numColors);
    }

    private void fillGems() {
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                if (!active[x][y]) {
                    type[x][y] = EMPTY;
                    continue;
                }
                if (type[x][y] == ROCK) continue;
                special[x][y] = SP_NONE;
                int t;
                int guard = 0;
                do {
                    t = randomGem();
                    guard++;
                } while (guard < 30 && makesRun(x, y, t));
                type[x][y] = t;
            }
        }
    }

    private boolean makesRun(int x, int y, int t) {
        if (x >= 2 && type[x - 1][y] == t && type[x - 2][y] == t) return true;
        if (y >= 2 && type[x][y - 1] == t && type[x][y - 2] == t) return true;
        return false;
    }

    private void applyInitialSpecials() {
        for (int i = 0; i < config.initialSpecials.size(); i++) {
            LevelConfig.InitialSpecial s = config.initialSpecials.get(i);
            if (!inBounds(s.x, s.y) || !active[s.x][s.y] || type[s.x][s.y] == ROCK) continue;
            special[s.x][s.y] = s.kind;
            if (s.kind == SP_COLOR) type[s.x][s.y] = WILD;
        }
    }

    // ------------------------------------------------------------------
    // Consultas
    // ------------------------------------------------------------------

    public boolean inBounds(int x, int y) {
        return x >= 0 && y >= 0 && x < cols && y < rows;
    }

    /** Casilla que se puede mover: existe, tiene gema (no roca, no vacia). */
    public boolean isSwappable(int x, int y) {
        if (!inBounds(x, y) || !active[x][y]) return false;
        int t = type[x][y];
        return t != EMPTY && t != ROCK;
    }

    private int matchColor(int x, int y) {
        if (!active[x][y]) return 0;
        int t = type[x][y];
        return (t >= 1 && t <= 6) ? t : 0;
    }

    private boolean anyRun() {
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                int t = matchColor(x, y);
                if (t == 0) continue;
                if (x + 2 < cols && matchColor(x + 1, y) == t && matchColor(x + 2, y) == t) return true;
                if (y + 2 < rows && matchColor(x, y + 1) == t && matchColor(x, y + 2) == t) return true;
            }
        }
        return false;
    }

    private void swapCells(int x1, int y1, int x2, int y2) {
        int t = type[x1][y1];
        type[x1][y1] = type[x2][y2];
        type[x2][y2] = t;
        int s = special[x1][y1];
        special[x1][y1] = special[x2][y2];
        special[x2][y2] = s;
    }

    public boolean isValidSwap(int x1, int y1, int x2, int y2) {
        if (!inBounds(x1, y1) || !inBounds(x2, y2)) return false;
        if (Math.abs(x1 - x2) + Math.abs(y1 - y2) != 1) return false;
        if (!isSwappable(x1, y1) || !isSwappable(x2, y2)) return false;
        int s1 = special[x1][y1];
        int s2 = special[x2][y2];
        if (s1 == SP_COLOR || s2 == SP_COLOR) return true;
        if (s1 != SP_NONE && s2 != SP_NONE) return true;
        swapCells(x1, y1, x2, y2);
        boolean ok = anyRun();
        swapCells(x1, y1, x2, y2);
        return ok;
    }

    public boolean hasPossibleMove() {
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                if (isValidSwap(x, y, x + 1, y)) return true;
                if (isValidSwap(x, y, x, y + 1)) return true;
            }
        }
        return false;
    }

    /** Un movimiento valido al azar {x1,y1,x2,y2}, o null si no hay. */
    public int[] findHint() {
        ArrayList<int[]> list = new ArrayList<int[]>();
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                if (isValidSwap(x, y, x + 1, y)) list.add(new int[]{x, y, x + 1, y});
                if (isValidSwap(x, y, x, y + 1)) list.add(new int[]{x, y, x, y + 1});
            }
        }
        if (list.isEmpty()) return null;
        return list.get(random.nextInt(list.size()));
    }

    /** Mezcla las gemas cuando no quedan movimientos. */
    public void shuffle() {
        ArrayList<int[]> pos = new ArrayList<int[]>();
        ArrayList<int[]> items = new ArrayList<int[]>();
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                if (!active[x][y]) continue;
                int t = type[x][y];
                if ((t >= 1 && t <= 6) || t == WILD) {
                    pos.add(new int[]{x, y});
                    items.add(new int[]{t, special[x][y]});
                }
            }
        }
        for (int attempt = 0; attempt < 100; attempt++) {
            Collections.shuffle(items, random);
            for (int i = 0; i < pos.size(); i++) {
                int[] p = pos.get(i);
                type[p[0]][p[1]] = items.get(i)[0];
                special[p[0]][p[1]] = items.get(i)[1];
            }
            if (!anyRun() && hasPossibleMove()) return;
        }
        // ultimo recurso: regenerar colores (pierde especiales)
        int tries = 0;
        do {
            fillGems();
            tries++;
        } while (!hasPossibleMove() && tries < 200);
    }

    // ------------------------------------------------------------------
    // Objetivos
    // ------------------------------------------------------------------

    public int objectiveCount() {
        return objTarget.length;
    }

    public int objectiveTarget(int i) {
        return objTarget[i];
    }

    public int objectiveProgress(int i) {
        LevelConfig.Objective o = config.objectives.get(i);
        int v;
        switch (o.type) {
            case LevelConfig.OBJ_SCORE:
                v = score;
                break;
            case LevelConfig.OBJ_COLLECT:
                v = collected[o.color];
                break;
            case LevelConfig.OBJ_SPECIAL: {
                int[] src = o.mode == LevelConfig.MODE_USE ? used : created;
                if (o.kind == LevelConfig.KIND_ANY) {
                    v = src[1] + src[2] + src[3] + src[4];
                } else if (o.kind == LevelConfig.KIND_LINE) {
                    v = src[1] + src[2];
                } else {
                    v = src[o.kind];
                }
                break;
            }
            case LevelConfig.OBJ_JELLY:
                v = initialJelly - jellyLeft;
                break;
            case LevelConfig.OBJ_ROCK:
                v = initialRocks - rocksLeft;
                break;
            default:
                v = 0;
        }
        return Math.min(v, objTarget[i]);
    }

    public boolean objectiveDone(int i) {
        return objectiveProgress(i) >= objTarget[i];
    }

    public boolean allObjectivesDone() {
        for (int i = 0; i < objTarget.length; i++) {
            if (!objectiveDone(i)) return false;
        }
        return true;
    }

    /** Estrellas segun el puntaje final (minimo 1 si se gano). */
    public int starsFor(int finalScore) {
        int n = 0;
        for (int i = 0; i < 3; i++) if (finalScore >= config.stars[i]) n++;
        return Math.max(1, n);
    }

    // ------------------------------------------------------------------
    // Jugada
    // ------------------------------------------------------------------

    public void commitSwap(int x1, int y1, int x2, int y2) {
        swapCells(x1, y1, x2, y2);
        movesLeft--;
        chain = 0;
        hasSwap = true;
        swapA[0] = x1;
        swapA[1] = y1;
        swapB[0] = x2;
        swapB[1] = y2;
    }

    /** Resuelve una ronda. null cuando ya no hay nada que resolver. */
    public Step nextStep() {
        cl = new boolean[cols][rows];
        rh = new boolean[cols][rows];
        queue.clear();
        Step step = new Step();

        int[] sA = null;
        int[] sB = null;
        if (hasSwap) {
            sA = new int[]{swapA[0], swapA[1]};
            sB = new int[]{swapB[0], swapB[1]};
            hasSwap = false;
            applySwapCombo(sA, sB, step);
        }

        int[][] hIdx = new int[cols][rows];
        int[][] vIdx = new int[cols][rows];
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < rows; y++) {
                hIdx[x][y] = -1;
                vIdx[x][y] = -1;
            }
        }
        ArrayList<Run> runs = findRuns(hIdx, vIdx);
        ArrayList<int[]> spawns = new ArrayList<int[]>();
        if (!runs.isEmpty()) processGroups(runs, hIdx, vIdx, sA, sB, spawns);

        if (queue.isEmpty()) return null;

        drainQueue(step);

        // dano a rocas: golpe directo o gema adyacente eliminada
        boolean[][] rd = new boolean[cols][rows];
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < rows; y++) {
                if (type[x][y] == ROCK) {
                    rd[x][y] = rh[x][y] || adjacentCleared(x, y);
                }
            }
        }

        int clearedCount = 0;
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < rows; y++) {
                if (!cl[x][y]) continue;
                int t = type[x][y];
                int sp = special[x][y];
                step.cleared.add(new int[]{x, y, t, sp});
                if (t >= 1 && t <= 6) collected[t]++;
                if (jelly[x][y] > 0) {
                    jelly[x][y]--;
                    jellyLeft--;
                    step.jellyBroken = true;
                }
                type[x][y] = EMPTY;
                special[x][y] = SP_NONE;
                clearedCount++;
            }
        }
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < rows; y++) {
                if (!rd[x][y] || type[x][y] != ROCK) continue;
                step.rockHit = true;
                rockHp[x][y]--;
                if (rockHp[x][y] <= 0) {
                    step.cleared.add(new int[]{x, y, ROCK, 0});
                    type[x][y] = EMPTY;
                    rockHp[x][y] = 0;
                    rocksLeft--;
                    clearedCount++;
                    if (jelly[x][y] > 0) {
                        jelly[x][y]--;
                        jellyLeft--;
                        step.jellyBroken = true;
                    }
                }
            }
        }

        chain++;
        step.chain = chain;
        int perGem = POINTS_GEM + POINTS_CHAIN_BONUS * (chain - 1);
        int points = clearedCount * perGem + step.activations * POINTS_SPECIAL_USE;
        if (step.combo != COMBO_NONE) points += POINTS_COMBO;

        for (int i = 0; i < spawns.size(); i++) {
            int[] s = spawns.get(i);
            int x = s[0];
            int y = s[1];
            int kind = s[2];
            type[x][y] = kind == SP_COLOR ? WILD : s[3];
            special[x][y] = kind;
            rockHp[x][y] = 0;
            created[kind]++;
            points += POINTS_SPECIAL_CREATE;
            step.spawned.add(new int[]{x, y});
        }
        score += points;
        step.points = points;

        applyGravity(step);

        // las posiciones de los especiales nuevos cambian si caen
        for (int i = 0; i < step.spawned.size(); i++) {
            int[] sp = step.spawned.get(i);
            for (int j = 0; j < step.moves.size(); j++) {
                int[] mv = step.moves.get(j);
                if (mv[0] == sp[0] && mv[2] == sp[1]) {
                    sp[1] = mv[1];
                    break;
                }
            }
        }
        return step;
    }

    private boolean adjacentCleared(int x, int y) {
        return (x > 0 && cl[x - 1][y]) || (x < cols - 1 && cl[x + 1][y])
                || (y > 0 && cl[x][y - 1]) || (y < rows - 1 && cl[x][y + 1]);
    }

    // ------------------------------------------------------------------
    // Marcado / cadena de activaciones
    // ------------------------------------------------------------------

    private void mark(int x, int y) {
        if (!inBounds(x, y) || !active[x][y]) return;
        int t = type[x][y];
        if (t == EMPTY) return;
        if (t == ROCK) {
            rh[x][y] = true;
            return;
        }
        if (cl[x][y]) return;
        cl[x][y] = true;
        queue.add(new int[]{x, y});
    }

    private void blast(int cx, int cy, int r2) {
        int r = (int) Math.ceil(Math.sqrt(r2));
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                if (dx * dx + dy * dy <= r2) mark(cx + dx, cy + dy);
            }
        }
    }

    private void clearColor(int c) {
        if (c < 1 || c > 6) return;
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < rows; y++) {
                if (active[x][y] && type[x][y] == c) mark(x, y);
            }
        }
    }

    private int mostCommonColor() {
        int[] cnt = new int[7];
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < rows; y++) {
                if (!active[x][y] || cl[x][y]) continue;
                int t = type[x][y];
                if (t >= 1 && t <= 6) cnt[t]++;
            }
        }
        int best = 0;
        int bestC = 0;
        for (int t = 1; t <= numColors; t++) {
            if (cnt[t] > bestC || (cnt[t] == bestC && cnt[t] > 0 && random.nextBoolean())) {
                bestC = cnt[t];
                best = t;
            }
        }
        return best;
    }

    /** Recorre la cola: cada especial eliminado dispara su efecto (reaccion en cadena). */
    private void drainQueue(Step step) {
        int head = 0;
        while (head < queue.size()) {
            int[] c = queue.get(head++);
            int x = c[0];
            int y = c[1];
            int sp = special[x][y];
            if (sp == SP_NONE) continue;
            used[sp]++;
            step.activations++;
            switch (sp) {
                case SP_ROW:
                    for (int i = 0; i < cols; i++) mark(i, y);
                    break;
                case SP_COL:
                    for (int j = 0; j < rows; j++) mark(x, j);
                    break;
                case SP_BOMB:
                    blast(x, y, BOMB_R2);
                    break;
                case SP_COLOR:
                    clearColor(mostCommonColor());
                    break;
                default:
                    break;
            }
        }
    }

    // ------------------------------------------------------------------
    // Combos por swap de especiales
    // ------------------------------------------------------------------

    private void applySwapCombo(int[] a, int[] b, Step step) {
        int ax = a[0], ay = a[1], bx = b[0], by = b[1];
        int sa = special[ax][ay];
        int sb = special[bx][by];

        if (sa == SP_COLOR || sb == SP_COLOR) {
            int cx, cy, ox, oy;
            if (sa == SP_COLOR) {
                cx = ax; cy = ay; ox = bx; oy = by;
            } else {
                cx = bx; cy = by; ox = ax; oy = ay;
            }
            int so = special[ox][oy];
            special[cx][cy] = SP_NONE;
            used[SP_COLOR]++;
            step.activations++;
            mark(cx, cy);
            if (so == SP_COLOR) {
                special[ox][oy] = SP_NONE;
                used[SP_COLOR]++;
                step.activations++;
                for (int x = 0; x < cols; x++) {
                    for (int y = 0; y < rows; y++) mark(x, y);
                }
                step.combo = COMBO_ALL;
            } else if (so == SP_NONE) {
                clearColor(type[ox][oy]);
                step.combo = COMBO_COLOR;
            } else {
                int c = type[ox][oy];
                for (int x = 0; x < cols; x++) {
                    for (int y = 0; y < rows; y++) {
                        if (active[x][y] && type[x][y] == c) {
                            special[x][y] = (so == SP_BOMB) ? SP_BOMB : (((x + y) & 1) == 0 ? SP_ROW : SP_COL);
                            mark(x, y);
                        }
                    }
                }
                step.combo = COMBO_COLOR_SPECIAL;
            }
        } else if (sa != SP_NONE && sb != SP_NONE) {
            special[ax][ay] = SP_NONE;
            special[bx][by] = SP_NONE;
            used[sa]++;
            used[sb]++;
            step.activations += 2;
            mark(ax, ay);
            mark(bx, by);
            boolean la = sa == SP_ROW || sa == SP_COL;
            boolean lb = sb == SP_ROW || sb == SP_COL;
            if (la && lb) {
                for (int i = 0; i < cols; i++) mark(i, by);
                for (int j = 0; j < rows; j++) mark(bx, j);
                step.combo = COMBO_CROSS;
            } else if (la || lb) {
                for (int d = -1; d <= 1; d++) {
                    for (int i = 0; i < cols; i++) mark(i, by + d);
                    for (int j = 0; j < rows; j++) mark(bx + d, j);
                }
                step.combo = COMBO_BIG_CROSS;
            } else {
                blast(bx, by, BOMB_COMBO_R2);
                step.combo = COMBO_BIG_BOMB;
            }
        }
    }

    // ------------------------------------------------------------------
    // Deteccion de combinaciones
    // ------------------------------------------------------------------

    private ArrayList<Run> findRuns(int[][] hIdx, int[][] vIdx) {
        ArrayList<Run> runs = new ArrayList<Run>();
        for (int y = 0; y < rows; y++) {
            int x = 0;
            while (x < cols) {
                int t = matchColor(x, y);
                if (t == 0) {
                    x++;
                    continue;
                }
                int x2 = x;
                while (x2 + 1 < cols && matchColor(x2 + 1, y) == t) x2++;
                int len = x2 - x + 1;
                if (len >= 3) {
                    Run r = new Run();
                    r.x = x; r.y = y; r.len = len; r.color = t; r.horiz = true;
                    for (int k = x; k <= x2; k++) hIdx[k][y] = runs.size();
                    runs.add(r);
                }
                x = x2 + 1;
            }
        }
        for (int x = 0; x < cols; x++) {
            int y = 0;
            while (y < rows) {
                int t = matchColor(x, y);
                if (t == 0) {
                    y++;
                    continue;
                }
                int y2 = y;
                while (y2 + 1 < rows && matchColor(x, y2 + 1) == t) y2++;
                int len = y2 - y + 1;
                if (len >= 3) {
                    Run r = new Run();
                    r.x = x; r.y = y; r.len = len; r.color = t; r.horiz = false;
                    for (int k = y; k <= y2; k++) vIdx[x][k] = runs.size();
                    runs.add(r);
                }
                y = y2 + 1;
            }
        }
        return runs;
    }

    private static int find(int[] p, int i) {
        while (p[i] != i) {
            p[i] = p[p[i]];
            i = p[i];
        }
        return i;
    }

    private void processGroups(ArrayList<Run> runs, int[][] hIdx, int[][] vIdx,
                               int[] sA, int[] sB, ArrayList<int[]> spawns) {
        int n = runs.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < rows; y++) {
                if (hIdx[x][y] >= 0 && vIdx[x][y] >= 0) {
                    int a = find(parent, hIdx[x][y]);
                    int b = find(parent, vIdx[x][y]);
                    if (a != b) parent[a] = b;
                }
            }
        }
        int[] groupOf = new int[n];
        for (int i = 0; i < n; i++) groupOf[i] = -1;
        ArrayList<ArrayList<Run>> groups = new ArrayList<ArrayList<Run>>();
        for (int i = 0; i < n; i++) {
            int r = find(parent, i);
            if (groupOf[r] < 0) {
                groupOf[r] = groups.size();
                groups.add(new ArrayList<Run>());
            }
            groups.get(groupOf[r]).add(runs.get(i));
        }

        boolean[][] seen = new boolean[cols][rows];
        for (int gi = 0; gi < groups.size(); gi++) {
            ArrayList<Run> g = groups.get(gi);
            ArrayList<int[]> cells = new ArrayList<int[]>();
            boolean hasH = false;
            boolean hasV = false;
            Run best = g.get(0);
            for (int ri = 0; ri < g.size(); ri++) {
                Run r = g.get(ri);
                if (r.len > best.len) best = r;
                if (r.horiz) hasH = true; else hasV = true;
                for (int k = 0; k < r.len; k++) {
                    int cx = r.horiz ? r.x + k : r.x;
                    int cy = r.horiz ? r.y : r.y + k;
                    if (!seen[cx][cy]) {
                        seen[cx][cy] = true;
                        cells.add(new int[]{cx, cy});
                    }
                }
            }
            for (int i = 0; i < cells.size(); i++) mark(cells.get(i)[0], cells.get(i)[1]);

            int kind = SP_NONE;
            if (best.len >= 5) {
                kind = SP_COLOR;
            } else if (hasH && hasV) {
                kind = SP_BOMB;
            } else if (best.len == 4) {
                boolean row = best.horiz ? !LINE_BOMB_PERPENDICULAR : LINE_BOMB_PERPENDICULAR;
                kind = row ? SP_ROW : SP_COL;
            }
            if (kind == SP_NONE) continue;

            int px = -1;
            int py = -1;
            if (sB != null && contains(cells, sB[0], sB[1])) {
                px = sB[0];
                py = sB[1];
            } else if (sA != null && contains(cells, sA[0], sA[1])) {
                px = sA[0];
                py = sA[1];
            } else if (kind == SP_BOMB) {
                for (int i = 0; i < cells.size(); i++) {
                    int cx = cells.get(i)[0];
                    int cy = cells.get(i)[1];
                    if (hIdx[cx][cy] >= 0 && vIdx[cx][cy] >= 0) {
                        px = cx;
                        py = cy;
                        break;
                    }
                }
            } else if (kind == SP_COLOR) {
                px = best.horiz ? best.x + best.len / 2 : best.x;
                py = best.horiz ? best.y : best.y + best.len / 2;
            } else {
                px = best.horiz ? best.x + 1 : best.x;
                py = best.horiz ? best.y : best.y + 1;
            }
            spawns.add(new int[]{px, py, kind, best.color});
        }
    }

    private static boolean contains(ArrayList<int[]> cells, int x, int y) {
        for (int i = 0; i < cells.size(); i++) {
            if (cells.get(i)[0] == x && cells.get(i)[1] == y) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Gravedad + relleno (por segmentos, para soportar huecos)
    // ------------------------------------------------------------------

    private void applyGravity(Step step) {
        for (int x = 0; x < cols; x++) {
            int y = rows - 1;
            while (y >= 0) {
                if (!active[x][y]) {
                    y--;
                    continue;
                }
                int bottom = y;
                int top = y;
                while (top - 1 >= 0 && active[x][top - 1]) top--;
                int write = bottom;
                for (int yy = bottom; yy >= top; yy--) {
                    if (type[x][yy] != EMPTY) {
                        if (yy != write) {
                            type[x][write] = type[x][yy];
                            special[x][write] = special[x][yy];
                            rockHp[x][write] = rockHp[x][yy];
                            type[x][yy] = EMPTY;
                            special[x][yy] = SP_NONE;
                            rockHp[x][yy] = 0;
                            step.moves.add(new int[]{x, write, yy});
                        }
                        write--;
                    }
                }
                int count = write - top + 1;
                for (int yy = write; yy >= top; yy--) {
                    type[x][yy] = randomGem();
                    special[x][yy] = SP_NONE;
                    rockHp[x][yy] = 0;
                    step.moves.add(new int[]{x, yy, yy - count});
                }
                y = top - 1;
            }
        }
    }
}
