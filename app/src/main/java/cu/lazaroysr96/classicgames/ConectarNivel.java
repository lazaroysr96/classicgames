package cu.lazaroysr96.classicgames;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Niveles deterministas: se corta un camino que recorre todo el tablero, así siempre hay solución. */
final class ConectarNivel {
    final int size;
    final List<List<Integer>> solucion = new ArrayList<>();

    ConectarNivel(int nivel) {
        size = Math.min(9, 5 + (nivel - 1) / 10);
        Random r = new Random(nivel * 7919L);
        int n = size * size;
        int[] p = new int[n];
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++)
                p[y * size + x] = y * size + (y % 2 == 0 ? x : size - 1 - x);

        do {
            for (int i = 0; i < n * 20; i++) mezclar(p, r);
        } while (!cortar(p, r));
    }

    static boolean adyacentes(int a, int b, int size) {
        return Math.abs(a / size - b / size) + Math.abs(a % size - b % size) == 1;
    }

    /** Movimiento "backbite": altera el recorrido sin dejar de cubrir todas las celdas. */
    private void mezclar(int[] p, Random r) {
        boolean cola = r.nextBoolean();
        int n = p.length;
        int fin = cola ? p[n - 1] : p[0];
        int[][] d = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int[] v = d[r.nextInt(4)];
        int x = fin % size + v[0], y = fin / size + v[1];
        if (x < 0 || y < 0 || x >= size || y >= size) return;
        int i = 0;
        while (p[i] != y * size + x) i++;
        if (cola && i < n - 2) invertir(p, i + 1, n - 1);
        else if (!cola && i > 1) invertir(p, 0, i - 1);
    }

    private static void invertir(int[] p, int a, int b) {
        while (a < b) {
            int t = p[a];
            p[a++] = p[b];
            p[b--] = t;
        }
    }

    private boolean cortar(int[] p, Random r) {
        int k = size;
        int[] largo = new int[k];
        java.util.Arrays.fill(largo, 3);
        for (int i = 3 * k; i < p.length; i++) largo[r.nextInt(k)]++;
        solucion.clear();
        int ini = 0;
        for (int len : largo) {
            if (adyacentes(p[ini], p[ini + len - 1], size)) return false;
            List<Integer> s = new ArrayList<>();
            for (int i = ini; i < ini + len; i++) s.add(p[i]);
            solucion.add(s);
            ini += len;
        }
        Collections.shuffle(solucion, r);
        return true;
    }
}
