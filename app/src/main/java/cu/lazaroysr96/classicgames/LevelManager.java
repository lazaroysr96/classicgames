package cu.lazaroysr96.classicgames;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;

/**
 * Carga los niveles y guarda el progreso (estrellas / mejor puntaje).
 *
 * Orden de busqueda de la definicion de niveles:
 *   1. getFilesDir()/levels.json   (permite actualizar niveles sin recompilar)
 *   2. assets/levels.json
 *   3. LevelConfig.builtIn()
 */
public class LevelManager {

    private static final String PREFS = "jewel_progress";

    private final SharedPreferences prefs;
    private final ArrayList<LevelConfig> levels = new ArrayList<LevelConfig>();

    public LevelManager(Context ctx) {
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load(ctx);
    }

    private void load(Context ctx) {
        String json = null;
        File f = new File(ctx.getFilesDir(), "levels.json");
        if (f.exists()) {
            try {
                json = readAll(new FileInputStream(f));
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        if (json == null) {
            try {
                json = readAll(ctx.getAssets().open("levels.json"));
            } catch (IOException e) {
                // sin asset: se usan los niveles integrados
            }
        }
        if (json != null) {
            try {
                levels.addAll(LevelConfig.parseAll(json));
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        if (levels.isEmpty()) levels.addAll(LevelConfig.builtIn());
    }

    private static String readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
    }

    public int count() {
        return levels.size();
    }

    public LevelConfig get(int index) {
        return levels.get(index);
    }

    public int getStars(int levelId) {
        return prefs.getInt("stars_" + levelId, 0);
    }

    public int getBest(int levelId) {
        return prefs.getInt("best_" + levelId, 0);
    }

    /** Guarda solo si mejora lo anterior. */
    public void saveResult(int levelId, int stars, int score) {
        SharedPreferences.Editor e = prefs.edit();
        if (stars > getStars(levelId)) e.putInt("stars_" + levelId, stars);
        if (score > getBest(levelId)) e.putInt("best_" + levelId, score);
        e.commit();
    }

    /** El primer nivel siempre; los demas cuando el anterior tiene al menos 1 estrella. */
    public boolean isUnlocked(int index) {
        if (index <= 0) return true;
        if (index >= levels.size()) return false;
        return getStars(levels.get(index - 1).id) > 0;
    }

    public boolean isSoundOn() {
        return prefs.getBoolean("sound", true);
    }

    public void setSoundOn(boolean on) {
        prefs.edit().putBoolean("sound", on).commit();
    }
}
