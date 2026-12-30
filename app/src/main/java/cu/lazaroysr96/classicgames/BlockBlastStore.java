package cu.lazaroysr96.classicgames;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistencia de Block Blast: récord, monedas e inventario de potenciadores.
 * SharedPreferences, sin librerías. Todas las operaciones son atómicas respecto a este objeto.
 */
public final class BlockBlastStore {

    public static final int MAX_ITEM_STACK = 99;

    public static final int BUY_OK = 0;
    public static final int BUY_NO_COINS = 1;
    public static final int BUY_STACK_FULL = 2;

    /** Regalo de la primera partida (para que el jugador descubra los potenciadores). */
    private static final int STARTER_COINS = 30;

    private static final String PREFS = "block_blast_store";
    private static final String KEY_BEST = "best_score";
    private static final String KEY_COINS = "coins";
    private static final String KEY_STARTER = "starter_granted";
    private static final String KEY_SAVED_GAME = "saved_game";
    private static final String KEY_ITEM_PREFIX = "item_";

    private final SharedPreferences prefs;

    public BlockBlastStore(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ récord

    public synchronized int getBestScore() {
        return prefs.getInt(KEY_BEST, 0);
    }

    /** @return true si superó el récord guardado. */
    public synchronized boolean submitScore(int score) {
        if (score > getBestScore()) {
            prefs.edit().putInt(KEY_BEST, score).apply();
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ partida en curso

    /** Guarda la partida en curso (cadena opaca que genera y lee BlockBlastView). */
    public synchronized void saveGame(String data) {
        prefs.edit().putString(KEY_SAVED_GAME, data).apply();
    }

    /** @return la partida guardada o null si no hay ninguna. */
    public synchronized String loadSavedGame() {
        return prefs.getString(KEY_SAVED_GAME, null);
    }

    public synchronized void clearSavedGame() {
        prefs.edit().remove(KEY_SAVED_GAME).apply();
    }

    // ------------------------------------------------------------------ monedas

    public synchronized int getCoins() {
        return prefs.getInt(KEY_COINS, 0);
    }

    public synchronized void addCoins(int amount) {
        if (amount <= 0) return;
        long total = (long) getCoins() + amount;
        prefs.edit().putInt(KEY_COINS, (int) Math.min(total, Integer.MAX_VALUE)).apply();
    }

    // ------------------------------------------------------------------ potenciadores

    public synchronized int getItemCount(BlockBlastItem item) {
        return prefs.getInt(KEY_ITEM_PREFIX + item.id, 0);
    }

    /** Regala potenciadores (recompensas por combinaciones). Respeta el máximo por tipo. */
    public synchronized void addItem(BlockBlastItem item, int amount) {
        if (amount <= 0) return;
        int total = Math.min(MAX_ITEM_STACK, getItemCount(item) + amount);
        prefs.edit().putInt(KEY_ITEM_PREFIX + item.id, total).apply();
    }

    /** Gasta una unidad. @return false si no quedaban. */
    public synchronized boolean consumeItem(BlockBlastItem item) {
        int have = getItemCount(item);
        if (have <= 0) return false;
        prefs.edit().putInt(KEY_ITEM_PREFIX + item.id, have - 1).apply();
        return true;
    }

    /** Compra una unidad: descuenta monedas y suma el potenciador en una sola escritura. */
    public synchronized int buyItem(BlockBlastItem item) {
        int have = getItemCount(item);
        if (have >= MAX_ITEM_STACK) return BUY_STACK_FULL;
        int coins = getCoins();
        if (coins < item.price) return BUY_NO_COINS;
        prefs.edit()
                .putInt(KEY_COINS, coins - item.price)
                .putInt(KEY_ITEM_PREFIX + item.id, have + 1)
                .apply();
        return BUY_OK;
    }

    // ------------------------------------------------------------------ primera vez

    /** Una sola vez en la vida de la instalación: monedas + 1 martillo + 1 bomba. */
    public synchronized void grantStarterPackOnce() {
        if (prefs.getBoolean(KEY_STARTER, false)) return;
        prefs.edit()
                .putBoolean(KEY_STARTER, true)
                .putInt(KEY_COINS, getCoins() + STARTER_COINS)
                .putInt(KEY_ITEM_PREFIX + BlockBlastItem.HAMMER.id,
                        getItemCount(BlockBlastItem.HAMMER) + 1)
                .putInt(KEY_ITEM_PREFIX + BlockBlastItem.BOMB.id,
                        getItemCount(BlockBlastItem.BOMB) + 1)
                .apply();
    }
}
