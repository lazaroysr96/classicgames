package cu.lazaroysr96.classicgames;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

public class ConectarView extends View {
    private static final int[] COLORES = {0xFFEF4444, 0xFF3B82F6, 0xFF22C55E, 0xFFFACC15,
            0xFFF97316, 0xFFA855F7, 0xFF06B6D4, 0xFFEC4899, 0xFFF8FAFC};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SharedPreferences prefs;
    private final float dp;
    private ConectarNivel nivel;
    private final List<List<Integer>> caminos = new ArrayList<>();
    private final RectF tablero = new RectF();
    private final RectF btnReiniciar = new RectF(), btnPista = new RectF(), btnNivel = new RectF();
    private int numero, activo = -1, ultimoColor = -1, movimientos, estrellas;
    private boolean ganado;

    public ConectarView(Context c) {
        super(c);
        dp = getResources().getDisplayMetrics().density;
        prefs = c.getSharedPreferences("conectar", Context.MODE_PRIVATE);
        cargar(prefs.getInt("nivel", 1));
    }

    private void cargar(int n) {
        numero = n;
        nivel = new ConectarNivel(n);
        caminos.clear();
        for (int i = 0; i < nivel.solucion.size(); i++) caminos.add(new ArrayList<Integer>());
        activo = ultimoColor = -1;
        movimientos = 0;
        ganado = false;
        prefs.edit().putInt("nivel", n).apply();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        float m = 16 * dp;
        float lado = Math.min(w - 2 * m, h - 200 * dp);
        float x = (w - lado) / 2, y = 96 * dp;
        tablero.set(x, y, x + lado, y + lado);
        float ancho = (w - 4 * m) / 3, abajo = h - m, arriba = abajo - 56 * dp;
        btnReiniciar.set(m, arriba, m + ancho, abajo);
        btnPista.set(2 * m + ancho, arriba, 2 * m + 2 * ancho, abajo);
        btnNivel.set(3 * m + 2 * ancho, arriba, w - m, abajo);
    }

    private float cx(int celda) {
        return tablero.left + (celda % nivel.size + .5f) * tablero.width() / nivel.size;
    }

    private float cy(int celda) {
        return tablero.top + (celda / nivel.size + .5f) * tablero.width() / nivel.size;
    }

    private int extremo(int celda) {
        for (int c = 0; c < caminos.size(); c++) {
            List<Integer> s = nivel.solucion.get(c);
            if (s.get(0) == celda || s.get(s.size() - 1) == celda) return c;
        }
        return -1;
    }

    private boolean conectado(int c) {
        List<Integer> p = caminos.get(c);
        return p.size() > 1 && extremo(p.get(0)) == c && extremo(p.get(p.size() - 1)) == c;
    }

    private static void truncar(List<Integer> p, int desde) {
        p.subList(desde, p.size()).clear();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            if (btnReiniciar.contains(x, y)) cargar(numero);
            else if (btnPista.contains(x, y)) pista();
            else if (btnNivel.contains(x, y)) {
                if (ganado || numero < prefs.getInt("max", 1)) cargar(numero + 1);
                else cargar(1);
            } else if (!ganado && tablero.contains(x, y)) empezar(celda(x, y));
        } else if (a == MotionEvent.ACTION_MOVE && activo >= 0) {
            float px = Math.max(tablero.left, Math.min(x, tablero.right - 1));
            float py = Math.max(tablero.top, Math.min(y, tablero.bottom - 1));
            avanzar(celda(px, py));
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            activo = -1;
            comprobar();
        }
        invalidate();
        return true;
    }

    private int celda(float x, float y) {
        float t = tablero.width() / nivel.size;
        int col = Math.min(nivel.size - 1, (int) ((x - tablero.left) / t));
        int fila = Math.min(nivel.size - 1, (int) ((y - tablero.top) / t));
        return fila * nivel.size + col;
    }

    private void empezar(int celda) {
        int c = extremo(celda);
        if (c >= 0) {
            caminos.get(c).clear();
            caminos.get(c).add(celda);
        } else {
            for (int i = 0; i < caminos.size(); i++) {
                int pos = caminos.get(i).indexOf(celda);
                if (pos >= 0) {
                    c = i;
                    truncar(caminos.get(i), pos + 1);
                }
            }
        }
        activo = c;
        if (c >= 0 && c != ultimoColor) {
            movimientos++;
            ultimoColor = c;
        }
    }

    /** Avanza de una celda vecina en otra para no perder pasos al deslizar rápido. */
    private void avanzar(int destino) {
        List<Integer> p = caminos.get(activo);
        for (int guard = 0; guard < 20 && !p.isEmpty(); guard++) {
            int ult = p.get(p.size() - 1);
            if (ult == destino) return;
            int dx = destino % nivel.size - ult % nivel.size;
            int dy = destino / nivel.size - ult / nivel.size;
            int sig = Math.abs(dx) >= Math.abs(dy)
                    ? ult + Integer.signum(dx) : ult + Integer.signum(dy) * nivel.size;
            int propio = p.indexOf(sig);
            if (propio >= 0) {
                truncar(p, propio + 1);
                continue;
            }
            int color = extremo(sig);
            if (conectado(activo) || (color >= 0 && color != activo)) return;
            for (List<Integer> otro : caminos) {
                int pos = otro.indexOf(sig);
                if (pos >= 0) truncar(otro, pos);
            }
            p.add(sig);
            if (conectado(activo)) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
    }

    private void pista() {
        if (ganado) return;
        for (int c = 0; c < caminos.size(); c++) {
            List<Integer> s = nivel.solucion.get(c), p = caminos.get(c);
            List<Integer> inversa = new ArrayList<>(s);
            java.util.Collections.reverse(inversa);
            if (p.equals(s) || p.equals(inversa)) continue;
            for (List<Integer> otro : caminos) {
                for (int i = 0; i < otro.size(); i++) {
                    if (s.contains(otro.get(i))) {
                        truncar(otro, i);
                        break;
                    }
                }
            }
            p.clear();
            p.addAll(s);
            movimientos += 2;
            ultimoColor = -1;
            comprobar();
            return;
        }
    }

    private void comprobar() {
        if (ganado) return;
        int llenas = 0;
        for (int c = 0; c < caminos.size(); c++) {
            if (!conectado(c)) return;
            llenas += caminos.get(c).size();
        }
        if (llenas != nivel.size * nivel.size) return;
        ganado = true;
        int k = caminos.size();
        estrellas = movimientos <= k ? 3 : movimientos <= k + 3 ? 2 : 1;
        prefs.edit().putInt("max", Math.max(prefs.getInt("max", 1), numero + 1)).apply();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(0xFF0F172A);
        float w = getWidth(), t = tablero.width() / nivel.size;
        texto(canvas, "Nivel " + numero, w / 2, 44 * dp, 26);
        int llenas = 0;
        for (List<Integer> p : caminos) llenas += p.size();
        texto(canvas, "Movimientos " + movimientos + "  ·  Tablero "
                + llenas * 100 / (nivel.size * nivel.size) + "%", w / 2, 74 * dp, 15);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp);
        paint.setColor(0xFF334155);
        for (int i = 0; i <= nivel.size; i++) {
            float x = tablero.left + i * t, y = tablero.top + i * t;
            canvas.drawLine(x, tablero.top, x, tablero.bottom, paint);
            canvas.drawLine(tablero.left, y, tablero.right, y, paint);
        }

        for (int c = 0; c < caminos.size(); c++) {
            List<Integer> p = caminos.get(c);
            paint.setColor(COLORES[c]);
            if (p.size() > 1) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(t * .34f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                Path ruta = new Path();
                ruta.moveTo(cx(p.get(0)), cy(p.get(0)));
                for (int i : p) ruta.lineTo(cx(i), cy(i));
                canvas.drawPath(ruta, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            List<Integer> s = nivel.solucion.get(c);
            for (int i : new int[]{s.get(0), s.get(s.size() - 1)})
                canvas.drawCircle(cx(i), cy(i), t * .34f, paint);
        }

        boton(canvas, btnReiniciar, "Reiniciar");
        boton(canvas, btnPista, "Pista");
        boton(canvas, btnNivel, ganado || numero < prefs.getInt("max", 1) ? "Siguiente" : "Nivel 1");
        if (ganado) {
            texto(canvas, "¡Completado!  " + "★★★".substring(0, estrellas),
                    w / 2, tablero.bottom + 36 * dp, 22);
        }
    }

    private void boton(Canvas canvas, RectF r, String s) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF1E293B);
        canvas.drawRoundRect(r, 14 * dp, 14 * dp, paint);
        texto(canvas, s, r.centerX(), r.centerY() + 6 * dp, 16);
    }

    private void texto(Canvas canvas, String s, float x, float y, float tam) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFF1F5F9);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(tam * dp);
        canvas.drawText(s, x, y, paint);
    }
}
