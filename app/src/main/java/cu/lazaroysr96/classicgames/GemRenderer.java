package cu.lazaroysr96.classicgames;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;

/**
 * Dibuja una sola vez (al conocer el tamano de casilla) todas las fichas en
 * bitmaps. Durante el juego solo se hace drawBitmap, asi no se crean Paths ni
 * gradientes por fotograma (importante en telefonos modestos).
 *
 * Cada color tiene una silueta distinta (rombo, octogono, circulo, hexagono,
 * pentagono, cuadrado) para que se distingan tambien sin depender del color.
 */
public class GemRenderer {

    public static final int[] BASE = {
            0,
            0xFFE63946, // 1 rojo
            0xFF2EC27E, // 2 verde
            0xFF2F80ED, // 3 azul
            0xFFFFC53D, // 4 amarillo
            0xFFA259F7, // 5 morado
            0xFFFF8A3D  // 6 naranja
    };

    private static final int[] SIDES = {0, 4, 8, 12, 6, 5, 4};
    private static final float[] ROT = {0, 0f, (float) (Math.PI / 8), 0f, 0f, 0f, (float) (Math.PI / 4)};
    private static final float[] RAD = {0, 0.46f, 0.43f, 0.43f, 0.44f, 0.43f, 0.52f};

    public final int tile;
    public final Bitmap[] gem = new Bitmap[7];
    public final Bitmap rockFull;
    public final Bitmap rockCracked;
    public final Bitmap wild;
    public final Bitmap ovRow;
    public final Bitmap ovCol;
    public final Bitmap ovBomb;
    public final Bitmap glow;
    /** indices 1..6 = color, 8 = bomba de color */
    public final Paint[] glowPaint = new Paint[9];

    public GemRenderer(int tileSize) {
        tile = Math.max(8, tileSize);
        for (int t = 1; t <= 6; t++) gem[t] = buildGem(t);
        rockFull = buildRock(false);
        rockCracked = buildRock(true);
        wild = buildWild();
        ovRow = buildArrows(false);
        ovCol = buildArrows(true);
        ovBomb = buildBurst();
        glow = buildGlow();
        for (int t = 1; t <= 6; t++) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            p.setColorFilter(new PorterDuffColorFilter(lighten(BASE[t], 0.35f), PorterDuff.Mode.SRC_IN));
            glowPaint[t] = p;
        }
        Paint w = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        w.setColorFilter(new PorterDuffColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN));
        glowPaint[8] = w;
    }

    // ------------------------------------------------------------------
    // utilidades de color
    // ------------------------------------------------------------------

    public static int blend(int a, int b, float t) {
        if (t < 0f) t = 0f;
        if (t > 1f) t = 1f;
        int aa = (int) (((a >>> 24) & 0xFF) * (1 - t) + ((b >>> 24) & 0xFF) * t);
        int ar = (int) (((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int ag = (int) (((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int ab = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return (aa << 24) | (ar << 16) | (ag << 8) | ab;
    }

    public static int lighten(int c, float t) {
        return blend(c, 0xFFFFFFFF, t);
    }

    public static int darken(int c, float t) {
        return blend(c, 0xFF000000, t);
    }

    private static Path poly(float[] xs, float[] ys) {
        Path p = new Path();
        p.moveTo(xs[0], ys[0]);
        for (int i = 1; i < xs.length; i++) p.lineTo(xs[i], ys[i]);
        p.close();
        return p;
    }

    // ------------------------------------------------------------------
    // gemas facetadas
    // ------------------------------------------------------------------

    private Bitmap buildGem(int type) {
        Bitmap bmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        int n = SIDES[type];
        float rot = ROT[type];
        float R = tile * RAD[type];
        float cx = tile * 0.5f;
        float cy = tile * 0.5f;
        int base = BASE[type];

        float[] ox = new float[n];
        float[] oy = new float[n];
        float[] ix = new float[n];
        float[] iy = new float[n];
        for (int i = 0; i < n; i++) {
            float a = rot + (float) (2 * Math.PI * i / n) - (float) (Math.PI / 2);
            ox[i] = cx + R * (float) Math.cos(a);
            oy[i] = cy + R * (float) Math.sin(a);
            ix[i] = cx + (ox[i] - cx) * 0.55f;
            iy[i] = cy + (oy[i] - cy) * 0.55f;
        }

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeJoin(Paint.Join.ROUND);

        // silueta + sombra
        Path outer = poly(ox, oy);
        p.setStyle(Paint.Style.FILL);
        p.setColor(darken(base, 0.25f));
        p.setShadowLayer(tile * 0.05f, 0, tile * 0.03f, 0x99000000);
        c.drawPath(outer, p);
        p.clearShadowLayer();

        // facetas (luz arriba a la izquierda)
        float lx = -0.55f;
        float ly = -0.83f;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float mx = (ox[i] + ox[j]) * 0.5f - cx;
            float my = (oy[i] + oy[j]) * 0.5f - cy;
            float len = (float) Math.sqrt(mx * mx + my * my);
            float d = (mx / len) * lx + (my / len) * ly;
            int col = d >= 0 ? lighten(base, 0.12f + d * 0.5f) : darken(base, -d * 0.45f);
            Path f = new Path();
            f.moveTo(ox[i], oy[i]);
            f.lineTo(ox[j], oy[j]);
            f.lineTo(ix[j], iy[j]);
            f.lineTo(ix[i], iy[i]);
            f.close();
            p.setColor(col);
            c.drawPath(f, p);
        }

        // lineas de union de facetas
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, tile * 0.012f));
        p.setColor(0x44FFFFFF);
        for (int i = 0; i < n; i++) c.drawLine(ox[i], oy[i], ix[i], iy[i], p);

        // mesa central con degradado
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx - R * 0.18f, cy - R * 0.22f, R * 0.8f,
                lighten(base, 0.65f), blend(base, 0xFF000000, 0.08f), Shader.TileMode.CLAMP));
        c.drawPath(poly(ix, iy), p);
        p.setShader(null);

        // contorno
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, tile * 0.03f));
        p.setColor(darken(base, 0.55f));
        c.drawPath(outer, p);

        // brillo
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xB3FFFFFF);
        c.save();
        c.rotate(-35f, cx - R * 0.3f, cy - R * 0.4f);
        c.drawOval(new RectF(cx - R * 0.58f, cy - R * 0.52f, cx - R * 0.02f, cy - R * 0.28f), p);
        c.restore();
        p.setColor(0xFFFFFFFF);
        c.drawCircle(cx + R * 0.30f, cy + R * 0.30f, Math.max(1.2f, R * 0.07f), p);
        return bmp;
    }

    // ------------------------------------------------------------------
    // roca
    // ------------------------------------------------------------------

    private Bitmap buildRock(boolean cracked) {
        Bitmap bmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        RectF r = new RectF(tile * 0.10f, tile * 0.10f, tile * 0.90f, tile * 0.90f);
        float rad = tile * 0.18f;

        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom, 0xFFB4BCCD, 0xFF565F73, Shader.TileMode.CLAMP));
        p.setShadowLayer(tile * 0.05f, 0, tile * 0.03f, 0x99000000);
        c.drawRoundRect(r, rad, rad, p);
        p.clearShadowLayer();
        p.setShader(null);

        // textura
        p.setColor(0x33000000);
        c.drawCircle(tile * 0.32f, tile * 0.34f, tile * 0.07f, p);
        c.drawCircle(tile * 0.66f, tile * 0.28f, tile * 0.05f, p);
        c.drawCircle(tile * 0.58f, tile * 0.68f, tile * 0.08f, p);
        c.drawCircle(tile * 0.30f, tile * 0.70f, tile * 0.045f, p);
        p.setColor(0x33FFFFFF);
        c.drawCircle(tile * 0.40f, tile * 0.26f, tile * 0.035f, p);
        c.drawCircle(tile * 0.72f, tile * 0.55f, tile * 0.03f, p);

        // bisel
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, tile * 0.035f));
        p.setColor(0x55FFFFFF);
        RectF in = new RectF(r.left + tile * 0.03f, r.top + tile * 0.03f, r.right - tile * 0.03f, r.bottom - tile * 0.03f);
        c.drawRoundRect(in, rad * 0.8f, rad * 0.8f, p);
        p.setColor(0xFF39404F);
        p.setStrokeWidth(Math.max(1.5f, tile * 0.03f));
        c.drawRoundRect(r, rad, rad, p);

        if (cracked) {
            p.setColor(0xDD1E222B);
            p.setStrokeWidth(Math.max(2f, tile * 0.04f));
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeCap(Paint.Cap.ROUND);
            Path k = new Path();
            k.moveTo(tile * 0.52f, tile * 0.12f);
            k.lineTo(tile * 0.44f, tile * 0.34f);
            k.lineTo(tile * 0.58f, tile * 0.50f);
            k.lineTo(tile * 0.46f, tile * 0.70f);
            k.lineTo(tile * 0.54f, tile * 0.88f);
            c.drawPath(k, p);
            Path k2 = new Path();
            k2.moveTo(tile * 0.58f, tile * 0.50f);
            k2.lineTo(tile * 0.78f, tile * 0.58f);
            c.drawPath(k2, p);
        }
        return bmp;
    }

    // ------------------------------------------------------------------
    // bomba de color (arcoiris)
    // ------------------------------------------------------------------

    private Bitmap buildWild() {
        Bitmap bmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = tile * 0.5f;
        float cy = tile * 0.5f;
        float R = tile * 0.43f;

        int[] cols = {BASE[1], BASE[6], BASE[4], BASE[2], BASE[3], BASE[5], BASE[1]};
        p.setStyle(Paint.Style.FILL);
        p.setShader(new SweepGradient(cx, cy, cols, null));
        p.setShadowLayer(tile * 0.05f, 0, tile * 0.03f, 0x99000000);
        c.drawCircle(cx, cy, R, p);
        p.clearShadowLayer();
        p.setShader(null);

        // centro luminoso
        p.setShader(new RadialGradient(cx, cy, R * 0.8f, 0xF2FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, R * 0.8f, p);
        p.setShader(null);

        // estrella de 4 puntas
        Path s = new Path();
        float a = R * 0.62f;
        float b = R * 0.16f;
        s.moveTo(cx, cy - a);
        s.lineTo(cx + b, cy - b);
        s.lineTo(cx + a, cy);
        s.lineTo(cx + b, cy + b);
        s.lineTo(cx, cy + a);
        s.lineTo(cx - b, cy + b);
        s.lineTo(cx - a, cy);
        s.lineTo(cx - b, cy - b);
        s.close();
        p.setColor(0xFFFFFFFF);
        c.drawPath(s, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, tile * 0.03f));
        p.setColor(0xCC2B2142);
        c.drawCircle(cx, cy, R, p);
        p.setColor(0x66FFFFFF);
        p.setStrokeWidth(Math.max(1f, tile * 0.02f));
        c.drawCircle(cx, cy, R * 0.88f, p);
        return bmp;
    }

    // ------------------------------------------------------------------
    // superposiciones de especiales
    // ------------------------------------------------------------------

    private Bitmap buildArrows(boolean vertical) {
        Bitmap bmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeJoin(Paint.Join.ROUND);
        float cx = tile * 0.5f;
        float cy = tile * 0.5f;
        float R = tile * 0.42f;
        if (vertical) c.rotate(90f, cx, cy);

        Path arrows = new Path();
        // flecha izquierda
        arrows.moveTo(cx - R * 0.98f, cy);
        arrows.lineTo(cx - R * 0.50f, cy - R * 0.34f);
        arrows.lineTo(cx - R * 0.50f, cy - R * 0.12f);
        // barra central
        arrows.lineTo(cx + R * 0.50f, cy - R * 0.12f);
        // flecha derecha
        arrows.lineTo(cx + R * 0.50f, cy - R * 0.34f);
        arrows.lineTo(cx + R * 0.98f, cy);
        arrows.lineTo(cx + R * 0.50f, cy + R * 0.34f);
        arrows.lineTo(cx + R * 0.50f, cy + R * 0.12f);
        arrows.lineTo(cx - R * 0.50f, cy + R * 0.12f);
        arrows.lineTo(cx - R * 0.50f, cy + R * 0.34f);
        arrows.close();

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, tile * 0.05f));
        p.setColor(0xAA101020);
        c.drawPath(arrows, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xF2FFFFFF);
        c.drawPath(arrows, p);
        return bmp;
    }

    private Bitmap buildBurst() {
        Bitmap bmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeJoin(Paint.Join.ROUND);
        float cx = tile * 0.5f;
        float cy = tile * 0.5f;
        float ro = tile * 0.38f;
        float ri = tile * 0.17f;
        Path s = new Path();
        int points = 8;
        for (int i = 0; i < points * 2; i++) {
            float a = (float) (Math.PI * i / points) - (float) (Math.PI / 2);
            float r = (i & 1) == 0 ? ro : ri;
            float x = cx + r * (float) Math.cos(a);
            float y = cy + r * (float) Math.sin(a);
            if (i == 0) s.moveTo(x, y); else s.lineTo(x, y);
        }
        s.close();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, tile * 0.05f));
        p.setColor(0xAA101020);
        c.drawPath(s, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xF2FFFFFF);
        c.drawPath(s, p);
        p.setColor(0xCC101020);
        c.drawCircle(cx, cy, tile * 0.065f, p);
        return bmp;
    }

    private Bitmap buildGlow() {
        int g = (int) (tile * 1.4f);
        Bitmap bmp = Bitmap.createBitmap(g, g, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(g / 2f, g / 2f, g / 2f,
                new int[]{0xFFFFFFFF, 0x66FFFFFF, 0x00FFFFFF},
                new float[]{0.35f, 0.65f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(g / 2f, g / 2f, g / 2f, p);
        return bmp;
    }
}
