package cu.lazaroysr96.classicgames;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

/**
 * Definicion de un nivel. Se construye desde JSON (assets/levels.json o
 * filesDir/levels.json) o por codigo. Ver levels.json para la plantilla.
 *
 * Caracteres de "layout" (una cadena por fila, una letra por columna):
 *   .  casilla normal        #  hueco (no existe la casilla)
 *   j  gelatina (1 capa)     J  gelatina (2 capas)
 *   r  roca (1 golpe)        R  roca (2 golpes)
 */
public class LevelConfig {

    public static final int OBJ_SCORE = 0;
    public static final int OBJ_COLLECT = 1;
    public static final int OBJ_SPECIAL = 2;
    public static final int OBJ_JELLY = 3;
    public static final int OBJ_ROCK = 4;

    public static final int MODE_CREATE = 0;
    public static final int MODE_USE = 1;

    /** kind: 0 = cualquiera, 1..4 = JewelBoard.SP_*, 5 = fila o columna. */
    public static final int KIND_ANY = 0;
    public static final int KIND_LINE = 5;

    public static final String[] COLOR_NAMES = {"", "red", "green", "blue", "yellow", "purple", "orange"};
    public static final String[] COLOR_NAMES_ES = {"", "rojo", "verde", "azul", "amarillo", "morado", "naranja"};

    public static class Objective {
        public int type = OBJ_SCORE;
        public int color = 1;
        public int kind = KIND_ANY;
        public int mode = MODE_CREATE;
        /** Para jelly/rock, 0 significa "todas las que haya en el tablero". */
        public int target = 0;
    }

    public static class InitialSpecial {
        public int x, y, kind;
    }

    public int id;
    public String name = "";
    public int cols = 8, rows = 8, colors = 5, moves = 20;
    public int[] stars = new int[]{1000, 2000, 3500};
    /** 0 = aleatorio cada vez; otro valor = tablero reproducible. */
    public long seed = 0;
    public String[] layout = null;
    public final ArrayList<Objective> objectives = new ArrayList<Objective>();
    public final ArrayList<InitialSpecial> initialSpecials = new ArrayList<InitialSpecial>();

    // ------------------------------------------------------------------
    // JSON
    // ------------------------------------------------------------------

    public static ArrayList<LevelConfig> parseAll(String json) throws JSONException {
        String s = json.trim();
        JSONArray arr;
        if (s.startsWith("[")) {
            arr = new JSONArray(s);
        } else {
            arr = new JSONObject(s).getJSONArray("levels");
        }
        ArrayList<LevelConfig> out = new ArrayList<LevelConfig>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            out.add(fromJson(o, i + 1));
        }
        return out;
    }

    public static LevelConfig fromJson(JSONObject o, int fallbackId) {
        LevelConfig c = new LevelConfig();
        c.id = o.optInt("id", fallbackId);
        c.name = o.optString("name", "");
        c.cols = clamp(o.optInt("cols", 8), 4, 10);
        c.rows = clamp(o.optInt("rows", 8), 4, 12);
        c.colors = clamp(o.optInt("colors", 5), 3, 6);
        c.moves = clamp(o.optInt("moves", 20), 1, 99);
        c.seed = o.optLong("seed", 0);

        JSONArray st = o.optJSONArray("stars");
        if (st != null && st.length() >= 3) {
            for (int i = 0; i < 3; i++) c.stars[i] = st.optInt(i, c.stars[i]);
        }

        JSONArray lay = o.optJSONArray("layout");
        if (lay != null) {
            c.layout = new String[lay.length()];
            for (int i = 0; i < lay.length(); i++) c.layout[i] = lay.optString(i, "");
        }

        JSONArray objs = o.optJSONArray("objectives");
        if (objs != null) {
            for (int i = 0; i < objs.length(); i++) {
                JSONObject ob = objs.optJSONObject(i);
                if (ob == null) continue;
                Objective obj = parseObjective(ob);
                if (obj != null) c.objectives.add(obj);
            }
        }

        JSONArray sp = o.optJSONArray("initial_specials");
        if (sp != null) {
            for (int i = 0; i < sp.length(); i++) {
                JSONObject so = sp.optJSONObject(i);
                if (so == null) continue;
                InitialSpecial is = new InitialSpecial();
                is.x = so.optInt("x", -1);
                is.y = so.optInt("y", -1);
                is.kind = parseKind(so.optString("kind", "bomb"));
                if (is.kind >= 1 && is.kind <= 4) c.initialSpecials.add(is);
            }
        }

        c.normalize();
        return c;
    }

    private static Objective parseObjective(JSONObject ob) {
        Objective obj = new Objective();
        String t = ob.optString("type", "score").toLowerCase(Locale.US);
        if (t.equals("score") || t.equals("puntos")) {
            obj.type = OBJ_SCORE;
        } else if (t.equals("collect") || t.equals("recoger")) {
            obj.type = OBJ_COLLECT;
            obj.color = parseColor(ob.opt("color"));
            if (obj.color == 0) return null;
        } else if (t.equals("special") || t.equals("especial")) {
            obj.type = OBJ_SPECIAL;
            obj.kind = parseKind(ob.optString("kind", "any"));
            String m = ob.optString("mode", "create").toLowerCase(Locale.US);
            obj.mode = (m.equals("use") || m.equals("usar") || m.equals("activate")) ? MODE_USE : MODE_CREATE;
        } else if (t.equals("jelly") || t.equals("gelatina")) {
            obj.type = OBJ_JELLY;
        } else if (t.equals("rock") || t.equals("roca")) {
            obj.type = OBJ_ROCK;
        } else {
            return null;
        }
        obj.target = Math.max(0, ob.optInt("target", 0));
        if ((obj.type == OBJ_SCORE || obj.type == OBJ_COLLECT || obj.type == OBJ_SPECIAL) && obj.target <= 0) {
            obj.target = 1;
        }
        return obj;
    }

    /** Acepta 1..6 o nombres en ingles/espanol. Devuelve 0 si no se reconoce. */
    public static int parseColor(Object v) {
        if (v instanceof Number) {
            int n = ((Number) v).intValue();
            return (n >= 1 && n <= 6) ? n : 0;
        }
        if (v == null) return 0;
        String s = String.valueOf(v).trim().toLowerCase(Locale.US);
        for (int i = 1; i <= 6; i++) {
            if (s.equals(COLOR_NAMES[i]) || s.equals(COLOR_NAMES_ES[i])) return i;
        }
        return 0;
    }

    public static int parseKind(String k) {
        String s = k == null ? "" : k.trim().toLowerCase(Locale.US);
        if (s.equals("row") || s.equals("fila")) return 1;
        if (s.equals("col") || s.equals("column") || s.equals("columna")) return 2;
        if (s.equals("bomb") || s.equals("bomba")) return 3;
        if (s.equals("color") || s.equals("rainbow") || s.equals("arcoiris")) return 4;
        if (s.equals("line") || s.equals("linea")) return KIND_LINE;
        return KIND_ANY;
    }

    // ------------------------------------------------------------------

    /** Deja el nivel en un estado valido aunque el JSON venga incompleto. */
    public void normalize() {
        if (objectives.size() > 6) {
            while (objectives.size() > 6) objectives.remove(objectives.size() - 1);
        }
        Arrays.sort(stars);
        if (objectives.isEmpty()) {
            Objective o = new Objective();
            o.type = OBJ_SCORE;
            o.target = Math.max(100, stars[0]);
            objectives.add(o);
        }
        if (layout != null) {
            String[] fixed = new String[rows];
            for (int y = 0; y < rows; y++) {
                String row = y < layout.length && layout[y] != null ? layout[y] : "";
                StringBuilder sb = new StringBuilder();
                for (int x = 0; x < cols; x++) sb.append(x < row.length() ? row.charAt(x) : '.');
                fixed[y] = sb.toString();
            }
            layout = fixed;
        }
        for (int i = initialSpecials.size() - 1; i >= 0; i--) {
            InitialSpecial s = initialSpecials.get(i);
            if (s.x < 0 || s.y < 0 || s.x >= cols || s.y >= rows) initialSpecials.remove(i);
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** Niveles minimos por si no hay levels.json. */
    public static ArrayList<LevelConfig> builtIn() {
        ArrayList<LevelConfig> list = new ArrayList<LevelConfig>();
        for (int i = 1; i <= 3; i++) {
            LevelConfig c = new LevelConfig();
            c.id = i;
            c.name = "Nivel " + i;
            c.moves = 16 + i * 2;
            c.colors = i == 1 ? 4 : 5;
            Objective o = new Objective();
            o.type = OBJ_SCORE;
            o.target = 700 * i;
            c.objectives.add(o);
            c.stars = new int[]{700 * i, 1200 * i, 1900 * i};
            c.normalize();
            list.add(c);
        }
        return list;
    }
}
