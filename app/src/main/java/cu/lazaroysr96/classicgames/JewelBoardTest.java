package cu.lazaroysr96.classicgames;

import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Random;

public class JewelBoardTest {

    static int failures = 0;
    static int checks = 0;

    static void check(boolean ok, String msg) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL: " + msg);
        }
    }

    static LevelConfig cfg(int cols, int rows, int colors) {
        LevelConfig c = new LevelConfig();
        c.id = 99;
        c.cols = cols;
        c.rows = rows;
        c.colors = colors;
        c.moves = 20;
        c.normalize();
        return c;
    }

    /** Tablero limpio sin combinaciones: colores 2..5 en patron, 1 y 6 reservados. */
    static JewelBoard clean(int cols, int rows) {
        JewelBoard b = new JewelBoard(cfg(cols, rows, 6), new Random(5));
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < rows; y++) {
                b.type[x][y] = ((x + 2 * y) % 4) + 2;
                b.special[x][y] = 0;
                b.rockHp[x][y] = 0;
                b.jelly[x][y] = 0;
            }
        }
        return b;
    }

    static void set(JewelBoard b, int x, int y, int t) {
        b.type[x][y] = t;
    }

    static JewelBoard.Step play(JewelBoard b, int x1, int y1, int x2, int y2) {
        check(b.isValidSwap(x1, y1, x2, y2), "swap valido " + x1 + "," + y1 + "->" + x2 + "," + y2);
        b.commitSwap(x1, y1, x2, y2);
        return b.nextStep();
    }

    static void assertStable(JewelBoard b, String ctx) {
        for (int x = 0; x < b.cols; x++) {
            for (int y = 0; y < b.rows; y++) {
                if (b.active[x][y]) {
                    check(b.type[x][y] != JewelBoard.EMPTY, ctx + ": casilla vacia en " + x + "," + y);
                }
            }
        }
    }

    static void testLine4() {
        JewelBoard b = clean(7, 7);
        set(b, 0, 3, 1); set(b, 1, 3, 1); set(b, 3, 3, 1); set(b, 2, 3, 6); set(b, 2, 2, 1);
        JewelBoard.Step s = play(b, 2, 2, 2, 3);
        check(s != null, "line4 step");
        check(b.special[2][3] == JewelBoard.SP_COL, "4 en fila crea SP_COL en el swap, fue " + b.special[2][3]);
        check(b.type[2][3] == 1, "el especial conserva color 1");
        check(s.cleared.size() == 4, "line4 limpia 4 (incluye la celda del especial) fue " + s.cleared.size());
        check(s.spawned.size() == 1 && s.spawned.get(0)[0] == 2 && s.spawned.get(0)[1] == 3, "spawn pos");
        check(b.created[JewelBoard.SP_COL] == 1, "contador created");
        assertStable(b, "line4");
    }

    static void testBombT() {
        JewelBoard b = clean(7, 7);
        set(b, 1, 3, 1); set(b, 3, 3, 1); set(b, 2, 3, 6); set(b, 2, 2, 1); set(b, 2, 4, 1); set(b, 2, 5, 1);
        JewelBoard.Step s = play(b, 2, 2, 2, 3);
        check(s.spawned.size() == 1, "un especial nuevo");
        int[] sp = s.spawned.get(0);
        // la bomba nace en (2,3) pero cae hasta (2,5) porque debajo se limpiaron 2 casillas
        check(sp[0] == 2 && sp[1] == 5, "posicion final de la bomba tras caer: " + sp[0] + "," + sp[1]);
        check(b.special[sp[0]][sp[1]] == JewelBoard.SP_BOMB, "forma T crea bomba, fue " + b.special[sp[0]][sp[1]]);
        check(s.cleared.size() == 5, "T limpia 5 casillas, fue " + s.cleared.size());
    }

    static void testColor5() {
        JewelBoard b = clean(7, 7);
        set(b, 0, 3, 1); set(b, 1, 3, 1); set(b, 3, 3, 1); set(b, 4, 3, 1); set(b, 2, 3, 6); set(b, 2, 2, 1);
        play(b, 2, 2, 2, 3);
        check(b.special[2][3] == JewelBoard.SP_COLOR, "5 en linea crea bomba de color");
        check(b.type[2][3] == JewelBoard.WILD, "tipo WILD");
    }

    static void testLineActivation() {
        // una fila especial dentro de una combinacion de 3 limpia toda su fila
        JewelBoard b = clean(7, 7);
        set(b, 0, 3, 1); set(b, 1, 3, 1); set(b, 2, 3, 6); set(b, 2, 2, 1);
        b.special[0][3] = JewelBoard.SP_ROW;
        JewelBoard.Step s = play(b, 2, 2, 2, 3);
        check(s.activations == 1, "activa la fila");
        check(b.used[JewelBoard.SP_ROW] == 1, "used contado");
        check(s.cleared.size() == 7, "limpia la fila completa (7) fue " + s.cleared.size());
    }

    static void testColorPlain() {
        JewelBoard b = clean(7, 7);
        int c = b.type[4][3];
        int expect = 0;
        b.special[3][3] = JewelBoard.SP_COLOR;
        b.type[3][3] = JewelBoard.WILD;
        for (int x = 0; x < 7; x++) for (int y = 0; y < 7; y++) if (b.type[x][y] == c) expect++;
        JewelBoard.Step s = play(b, 3, 3, 4, 3);
        check(s.combo == JewelBoard.COMBO_COLOR, "combo color");
        // limpia todas las gemas del color + la bomba (aprox, ademas de cadenas del primer paso)
        check(s.cleared.size() == expect + 1, "color+gema limpia " + (expect + 1) + " fue " + s.cleared.size());
    }

    static void testColorColor() {
        JewelBoard b = clean(7, 7);
        b.special[3][3] = JewelBoard.SP_COLOR; b.type[3][3] = JewelBoard.WILD;
        b.special[4][3] = JewelBoard.SP_COLOR; b.type[4][3] = JewelBoard.WILD;
        JewelBoard.Step s = play(b, 3, 3, 4, 3);
        check(s.combo == JewelBoard.COMBO_ALL, "combo all");
        check(s.cleared.size() == 49, "limpia todo el tablero 49, fue " + s.cleared.size());
    }

    static void testColorSpecial() {
        JewelBoard b = clean(7, 7);
        b.special[3][3] = JewelBoard.SP_COLOR; b.type[3][3] = JewelBoard.WILD;
        b.special[4][3] = JewelBoard.SP_BOMB;
        int c = b.type[4][3];
        JewelBoard.Step s = play(b, 3, 3, 4, 3);
        check(s.combo == JewelBoard.COMBO_COLOR_SPECIAL, "combo color+especial");
        check(s.cleared.size() > 25, "limpia mucho: " + s.cleared.size());
        check(s.activations >= 5, "varias activaciones: " + s.activations);
    }

    static void testCombos() {
        JewelBoard b = clean(7, 7);
        b.special[3][3] = JewelBoard.SP_ROW; b.special[4][3] = JewelBoard.SP_COL;
        JewelBoard.Step s = play(b, 3, 3, 4, 3);
        check(s.combo == JewelBoard.COMBO_CROSS, "cruz");
        check(s.cleared.size() == 13, "cruz 7+7-1 = 13, fue " + s.cleared.size());

        b = clean(7, 7);
        b.special[3][3] = JewelBoard.SP_ROW; b.special[4][3] = JewelBoard.SP_BOMB;
        s = play(b, 3, 3, 4, 3);
        check(s.combo == JewelBoard.COMBO_BIG_CROSS, "cruz gruesa");
        // filas 2..4 (21) + columnas 3..5 (21) - interseccion 9 = 33
        check(s.cleared.size() == 33, "cruz gruesa 33, fue " + s.cleared.size());

        b = clean(7, 7);
        b.special[3][3] = JewelBoard.SP_BOMB; b.special[4][3] = JewelBoard.SP_BOMB;
        s = play(b, 3, 3, 4, 3);
        check(s.combo == JewelBoard.COMBO_BIG_BOMB, "bomba grande");
        int n = 0;
        for (int dx = -4; dx <= 4; dx++) for (int dy = -4; dy <= 4; dy++) {
            int x = 4 + dx, y = 3 + dy;
            if (dx * dx + dy * dy <= JewelBoard.BOMB_COMBO_R2 && x >= 0 && y >= 0 && x < 7 && y < 7) n++;
        }
        check(s.cleared.size() == n, "bomba grande " + n + " fue " + s.cleared.size());
    }

    static void testBombChain() {
        // una bomba atrapada en el radio de otra se activa
        JewelBoard b = clean(8, 8);
        b.special[3][3] = JewelBoard.SP_BOMB;
        b.special[3][1] = JewelBoard.SP_ROW; // dentro del radio de la bomba
        set(b, 3, 4, 1); set(b, 3, 5, 1); set(b, 3, 6, 6);
        // hacer una combinacion que incluya la bomba (3,3): fila (1,3),(2,3),(3,3) de color
        set(b, 1, 3, 1); set(b, 2, 3, 1); set(b, 3, 3, 1); set(b, 4, 3, 1);
        // esto ya es 4 en fila sin swap; verificamos que nextStep sin swap lo resuelva
        JewelBoard.Step s = b.nextStep();
        check(s != null, "resuelve sin swap");
        check(s.activations >= 2, "la bomba activa la fila: " + s.activations);
    }

    static void testRocksAndJelly() {
        LevelConfig c = cfg(7, 7, 6);
        c.layout = new String[]{".......", ".......", ".......", "..r....", ".......", ".......", "......."};
        c.normalize();
        JewelBoard b = new JewelBoard(c, new Random(3));
        check(b.rocksLeft == 1, "una roca");
        for (int x = 0; x < 7; x++) for (int y = 0; y < 7; y++) {
            if (b.type[x][y] != JewelBoard.ROCK) b.type[x][y] = ((x + 2 * y) % 4) + 2;
            b.special[x][y] = 0;
        }
        b.jelly[4][3] = 2; b.jellyLeft = 2;
        // match horizontal en y=3 a la derecha de la roca: (3,3) adyacente a la roca (2,3)
        set(b, 3, 3, 1); set(b, 4, 3, 1); set(b, 5, 3, 6); set(b, 5, 2, 1);
        JewelBoard.Step s = play(b, 5, 2, 5, 3);
        check(s != null, "step rocas");
        check(b.rocksLeft == 0, "la roca de 1 golpe se rompe por adyacencia");
        check(b.jelly[4][3] == 1, "gelatina doble baja a 1, fue " + b.jelly[4][3]);
        check(b.jellyLeft == 1, "jellyLeft");
    }

    static void testGravityHoles() {
        LevelConfig c = cfg(7, 7, 5);
        c.layout = new String[]{"...#...", ".......", ".......", "...#...", ".......", ".......", "......."};
        c.normalize();
        JewelBoard b = new JewelBoard(c, new Random(11));
        check(!b.active[3][0] && !b.active[3][3], "huecos");
        check(b.type[3][0] == JewelBoard.EMPTY, "hueco sin ficha");
        for (int i = 0; i < 40; i++) {
            int[] h = b.findHint();
            if (h == null) { b.shuffle(); continue; }
            b.commitSwap(h[0], h[1], h[2], h[3]);
            while (b.nextStep() != null) { }
            assertStable(b, "huecos");
            check(b.type[3][3] == JewelBoard.EMPTY && !b.active[3][3], "hueco intacto");
        }
    }

    static String read(String path) throws Exception {
        FileInputStream in = new FileInputStream(path);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return bo.toString("UTF-8");
    }

    static void testLevelsJsonAndSimulation(String path) throws Exception {
        ArrayList<LevelConfig> levels = LevelConfig.parseAll(read(path));
        check(levels.size() == 10, "10 niveles, hay " + levels.size());
        LevelConfig l2 = levels.get(1);
        check(l2.objectives.size() == 2 && l2.objectives.get(0).color == 1 && l2.objectives.get(1).color == 4, "colores por nombre");
        LevelConfig l4 = levels.get(3);
        check(l4.objectives.get(0).type == LevelConfig.OBJ_SPECIAL && l4.objectives.get(0).kind == 3, "objetivo especial bomba");
        LevelConfig l7 = levels.get(6);
        check(l7.initialSpecials.size() == 4, "especiales iniciales");
        check(levels.get(7).cols == 9 && levels.get(7).layout.length == 9, "nivel diamante");

        int wins = 0, total = 0, specials = 0, shuffles = 0;
        int[] created = new int[5];
        for (int li = 0; li < levels.size(); li++) {
            for (int g = 0; g < 60; g++) {
                LevelConfig lc = levels.get(li);
                Random r = new Random(1000L * li + g);
                JewelBoard b = new JewelBoard(lc, r);
                total++;
                int guard = 0;
                while (b.movesLeft > 0 && !b.allObjectivesDone() && guard++ < 500) {
                    if (!b.hasPossibleMove()) { b.shuffle(); shuffles++; check(b.hasPossibleMove(), "shuffle deja jugadas"); }
                    int[] h = b.findHint();
                    check(h != null, "hay pista");
                    if (h == null) break;
                    b.commitSwap(h[0], h[1], h[2], h[3]);
                    int steps = 0;
                    JewelBoard.Step s;
                    while ((s = b.nextStep()) != null) {
                        steps++;
                        check(steps < 200, "cascada infinita");
                        if (steps >= 200) break;
                        check(s.points > 0, "puntos positivos");
                    }
                    assertStable(b, "nivel " + lc.id);
                    check(!anyRunPublic(b), "tablero estable sin combinaciones");
                    check(b.jellyLeft >= 0 && b.rocksLeft >= 0, "contadores no negativos");
                }
                if (b.allObjectivesDone()) wins++;
                for (int k = 1; k <= 4; k++) created[k] += b.created[k];
            }
        }
        System.out.println("simulacion: " + total + " partidas, victorias(random) " + wins
                + ", especiales creados fila/col/bomba/color = " + created[1] + "/" + created[2] + "/" + created[3] + "/" + created[4]
                + ", mezclas " + shuffles);
        check(created[1] + created[2] > 0, "se crean especiales de linea");
        check(created[3] > 0, "se crean bombas");
        check(created[4] > 0, "se crean bombas de color");
    }

    static boolean anyRunPublic(JewelBoard b) {
        for (int y = 0; y < b.rows; y++) {
            for (int x = 0; x < b.cols; x++) {
                if (!b.active[x][y]) continue;
                int t = b.type[x][y];
                if (t < 1 || t > 6) continue;
                if (x + 2 < b.cols && b.active[x + 1][y] && b.active[x + 2][y] && b.type[x + 1][y] == t && b.type[x + 2][y] == t) return true;
                if (y + 2 < b.rows && b.active[x][y + 1] && b.active[x][y + 2] && b.type[x][y + 1] == t && b.type[x][y + 2] == t) return true;
            }
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        testLine4();
        testBombT();
        testColor5();
        testLineActivation();
        testColorPlain();
        testColorColor();
        testColorSpecial();
        testCombos();
        testBombChain();
        testRocksAndJelly();
        testGravityHoles();
        testLevelsJsonAndSimulation(args[0]);
        System.out.println(checks + " comprobaciones, " + failures + " fallos");
        System.exit(failures == 0 ? 0 : 1);
    }
}
