package cu.lazaroysr96.classicgames;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.HapticFeedbackConstants;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public class MemoriaActivity extends Activity {
    private static final int DESTELLO = 0, ESCRIBIR = 1, DISTRAER = 2, INVERSA = 3, POSICIONES = 4;
    private static final String[] NOMBRES = {"Destello", "Escribe la secuencia",
		"Con distracción", "Al revés", "Posiciones",
		"Series numéricas", "Cálculo mental", "Matriz lógica", "Rotación de figuras"};
    private static final String AVISO = "Esta aplicación no constituye un test psicométrico "
	+ "certificado ni sustituye una evaluación profesional.\n\nSus ejercicios están "
	+ "inspirados en pruebas y experimentos que se utilizan en la vida real para evaluar "
	+ "distintas capacidades cognitivas.\n\nÚsala como referencia orientativa y, sobre "
	+ "todo, para entrenar memoria, atención, percepción visual, retención y agilidad "
	+ "mental.\n\nNo es un diagnóstico. Es un reto para tu cerebro.";
    // Sin caracteres que se confunden (0/O, 1/I)
    private static final String ABC = "ACEFHKLMNPRTX23456789";

    private final Handler handler = new Handler();
    private final Random random = new Random();
    private SharedPreferences prefs;
    private LinearLayout root;
    private int mode, level, lives, frames, gen;
    private boolean inMenu;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("memoria", MODE_PRIVATE);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = (int) (16 * getResources().getDisplayMetrics().density);
        root.setPadding(p, p, p, p);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(16, 24, 40));
        scroll.addView(root);
        setContentView(scroll);
        if (on("aviso")) menu();
        else aviso();
    }

    // Salir de la app anula la ronda: evita trampas y tiempos falsos
    @Override
    protected void onPause() {
        super.onPause();
        if (!inMenu) menu();
    }

    @Override
    public void onBackPressed() {
        if (inMenu) super.onBackPressed();
        else menu();
    }

    private void clear() {
        gen++;
        inMenu = false;
        handler.removeCallbacksAndMessages(null);
        root.removeAllViews();
        root.setBackgroundColor(on("hc") ? Color.BLACK : Color.rgb(16, 24, 40));
    }

    private void menu() {
        clear();
        inMenu = true;
        text("🧠 Reto Mental", 32);
        text("No es un diagnóstico. Es un reto para tu cerebro.", 14);
        for (int i = 0; i < NOMBRES.length; i++) {
            final int m = i;
            int best = prefs.getInt("m" + i, 0);
            String r = best == 0 ? "sin marca"
				: i == DESTELLO ? best + " ms" : i >= 5 ? "nivel " + best : best + " elementos";
            button(root, NOMBRES[i] + "\nMejor: " + r, new Runnable() {
					public void run() {
						mode = m;
						level = 1;
						lives = 3;
						frames = 12;
						round();
					}
				});
        }
        text("Accesibilidad", 18);
        toggle("hc", "Alto contraste");
        toggle("big", "Texto grande");
        toggle("calm", "Menos movimiento");
        button(root, "Aviso importante", new Runnable() {
				public void run() {
					aviso();
				}
			});
    }

    private void toggle(final String key, String name) {
        button(root, name + ": " + (on(key) ? "sí" : "no"), new Runnable() {
				public void run() {
					prefs.edit().putBoolean(key, !on(key)).apply();
					menu();
				}
			});
    }

    private boolean on(String key) {
        return prefs.getBoolean(key, false);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private int fg() {
        return on("hc") ? Color.YELLOW : Color.WHITE;
    }

    private float scale() {
        return on("big") ? 1.3f : 1f;
    }

    private GradientDrawable shape(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(16));
        if (on("hc")) d.setStroke(dp(3), Color.YELLOW);
        return d;
    }

    private StageView stage(int height) {
        StageView v = new StageView(this);
        root.addView(v, new LinearLayout.LayoutParams(-1, height));
        return v;
    }

    private void round() {
        clear();
        String dato = mode == DESTELLO ? ms(frames) + " ms" : mode >= 5 ? "Nivel " + level : (level + 2) + " elementos";
        text(NOMBRES[mode] + "\n" + dato + " · Vidas: " + lives, 18);
        button(root, "Listo", new Runnable() {
				public void run() {
					if (mode >= 5) logic();
					else if (mode == POSICIONES) positions();
					else show();
				}
			});
    }

    private void show() {
        clear();
        final int len = mode == DESTELLO ? 1 : level + 2;
        final String seq = random(len);
        final StageView tv = stage(dp(220));
        tv.show("+");
        after(800, new Runnable() {
				public void run() {
					if (mode == DESTELLO) {
						flash(tv, seq);
					} else {
						tv.show(seq);
						tv.countdown(350 * len);
						after(350 * len, new Runnable() {
								public void run() {
									if (mode == DISTRAER) distract(seq);
									else keyboard(seq);
								}
							});
					}
				}
			});
    }

    // Exposición contada en fotogramas y seguida de una máscara
    private void flash(final StageView tv, final String seq) {
        final int g = gen;
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
				int n = 0;

				public void doFrame(long time) {
					if (g != gen) return;
					if (n == 0) tv.show(seq);
					if (n == frames) {
						tv.show("▓▓▓");
						after(300, new Runnable() {
								public void run() {
									options(seq, 6);
								}
							});
						return;
					}
					n++;
					Choreographer.getInstance().postFrameCallback(this);
				}
			});
    }

    private void distract(final String seq) {
        clear();
        text("Mira la animación…", 18);
        stage(getResources().getDisplayMetrics().heightPixels / 2).balls();
        after(Math.min(7000, 2500 + level * 500), new Runnable() {
				public void run() {
					options(seq, 8);
				}
			});
    }

    private void options(final String seq, int total) {
        clear();
        text("¿Cuál viste?", 22);
        Set<String> set = new LinkedHashSet<>();
        set.add(seq);
        while (set.size() < total) {
            char[] c = seq.toCharArray();
            int i = random.nextInt(c.length);
            if (c.length > 1 && random.nextBoolean()) {
                int j = (i + 1) % c.length;
                char aux = c[i];
                c[i] = c[j];
                c[j] = aux;
            } else {
                c[i] = ABC.charAt(random.nextInt(ABC.length()));
            }
            set.add(new String(c));
        }
        List<String> list = new ArrayList<>(set);
        Collections.shuffle(list);
        for (final String s : list) {
            button(root, s, new Runnable() {
					public void run() {
						result(s.equals(seq), seq);
					}
				});
        }
    }

    private void keyboard(String seq) {
        clear();
        final String target = mode == INVERSA
			? new StringBuilder(seq).reverse().toString() : seq;
        text(mode == INVERSA ? "Escríbela AL REVÉS" : "Escribe la secuencia", 20);
        final TextView typed = text("", 30);
        final StringBuilder sb = new StringBuilder();
        LinearLayout row = null;
        for (int i = 0; i < ABC.length(); i++) {
            if (i % 5 == 0) row = row();
            final char c = ABC.charAt(i);
            button(row, String.valueOf(c), new Runnable() {
					public void run() {
						if (sb.length() >= target.length()) return;
						sb.append(c);
						typed.setText(sb);
						if (sb.length() == target.length()) {
							result(sb.toString().equals(target), target);
						}
					}
				});
        }
        button(root, "Borrar", new Runnable() {
				public void run() {
					if (sb.length() > 0) sb.deleteCharAt(sb.length() - 1);
					typed.setText(sb);
				}
			});
    }

    private void positions() {
        clear();
        final TextView info = text("Observa", 22);
        final Button[] cells = new Button[9];
        final List<Integer> seq = new ArrayList<>();
        final int[] pos = {0};
        final boolean[] turn = {false};
        int last = -1;
        while (seq.size() < level + 2) {
            int n = random.nextInt(9);
            if (n != last) seq.add(last = n);
        }
        LinearLayout row = null;
        for (int i = 0; i < 9; i++) {
            if (i % 3 == 0) row = row();
            final int id = i;
            cells[i] = button(row, " ", new Runnable() {
					public void run() {
						if (!turn[0]) return;
						if (seq.get(pos[0]) != id) {
							turn[0] = false;
							result(false, "otra casilla");
						} else if (++pos[0] == seq.size()) {
							turn[0] = false;
							result(true, "");
						}
					}
				});
            cells[i].setMinHeight(dp(96));
            cells[i].setTextSize(36);
            cells[i].setContentDescription("Fila " + (i / 3 + 1) + ", columna " + (i % 3 + 1));
            cells[i].setBackground(cell(false));
        }
        for (int i = 0; i < seq.size(); i++) {
            final Button b = cells[seq.get(i)];
            after(600 + i * 700, new Runnable() {
					public void run() {
						b.setBackground(cell(true));
						b.setText("●"); // forma además de color
					}
				});
            after(1100 + i * 700, new Runnable() {
					public void run() {
						b.setBackground(cell(false));
						b.setText(" ");
					}
				});
        }
        after(600 + seq.size() * 700, new Runnable() {
				public void run() {
					turn[0] = true;
					info.setText("Repite el orden");
				}
			});
    }

    private void aviso() {
        clear();
        inMenu = true;
        text("Aviso sobre la aplicación", 24);
        text(AVISO, 17);
        button(root, "Entendido", new Runnable() {
				public void run() {
					prefs.edit().putBoolean("aviso", true).apply();
					menu();
				}
			});
    }

    private int between(int min, int max) {
        return min + random.nextInt(max - min + 1);
    }

    private void logic() {
        if (mode == 5) series();
        else if (mode == 6) calculo();
        else if (mode == 7) matriz();
        else rotacion();
    }

    private void series() {
        int type = random.nextInt(Math.min(level, 5));
        int a = between(1, 9), d = between(2, 3 + level), k = between(2, 3);
        int[] n = new int[6];
        for (int i = 0; i < 6; i++) {
            if (type == 0) n[i] = a + i * d;                    // suma fija
            else if (type == 1) n[i] = a * (int) Math.pow(k, i); // multiplicación
            else if (type == 2) n[i] = a + d * i * (i - 1) / 2;  // salto creciente
            else if (type == 3) n[i] = i < 2 ? a + i * d : n[i - 1] + n[i - 2];
            else n[i] = (i + k) * (i + k) + a;                  // cuadrados
        }
        numeric(n[0] + "  " + n[1] + "  " + n[2] + "\n" + n[3] + "  " + n[4] + "  ?", n[5]);
    }

    private void calculo() {
        int a = between(3, 9 + level * 2), b = between(3, 9 + level);
        int c = between(2, 9), d = between(2, 9);
        if (level < 3) numeric(a + " + " + b, a + b);
        else if (level < 6) numeric(a + " × " + c + "\n+ " + b, a * c + b);
        else numeric(a + " × " + c + "\n− " + b + " × " + d, a * c - b * d);
    }

    private void numeric(String question, int answer) {
        Set<String> set = new LinkedHashSet<>();
        set.add(String.valueOf(answer));
        int spread = Math.max(4, Math.abs(answer) / 8);
        while (set.size() < 4) set.add(String.valueOf(answer + between(-spread, spread)));
        ask(question, String.valueOf(answer), new ArrayList<>(set));
    }

    private void matriz() {
        List<String> shapes = new ArrayList<>();
        Collections.addAll(shapes, "▲", "●", "■");
        Collections.shuffle(shapes);
        int step = between(1, 2);
        boolean counted = level >= 3;
        StringBuilder grid = new StringBuilder();
        String answer = "";
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                String cell = shapes.get((r * step + c) % 3);
                if (counted) cell = times(cell, level < 6 ? c + 1 : (r + c) % 3 + 1);
                if (r == 2 && c == 2) {
                    answer = cell;
                    cell = "?";
                }
                while (cell.length() < 3) cell += " ";
                grid.append(cell).append(c < 2 ? " " : "");
            }
            if (r < 2) grid.append('\n');
        }
        List<String> wrong = new ArrayList<>();
        for (String f : shapes) {
            for (int i = 1; i <= (counted ? 3 : 1); i++) {
                if (!times(f, i).equals(answer)) wrong.add(times(f, i));
            }
        }
        Collections.shuffle(wrong);
        List<String> list = new ArrayList<>(wrong.subList(0, Math.min(3, wrong.size())));
        list.add(answer);
        ask(grid.toString(), answer, list);
    }

    private String times(String s, int n) {
        return n == 1 ? s : s + times(s, n - 1);
    }

    private void rotacion() {
        // Figuras sin simetría: su reflejo nunca coincide con un giro
        String[] figures = {"□■■\n■■□\n□■□", "■□□\n■□□\n■■□",
			"■■□\n■■□\n■□□"};
        String base = figures[random.nextInt(figures.length)];
        String mirror = "";
        for (String line : base.split("\n")) {
            mirror += new StringBuilder(line).reverse() + "\n";
        }
        mirror = mirror.trim();
        String answer = rotate(base, between(1, 3));
        List<String> list = new ArrayList<>();
        list.add(answer);
        int skip = random.nextInt(4);
        for (int i = 0; i < 4; i++) {
            if (i != skip) list.add(rotate(mirror, i));
        }
        ask(base, answer, list);
    }

    private String rotate(String figure, int turns) {
        for (int t = 0; t < turns; t++) {
            String[] g = figure.split("\n");
            StringBuilder out = new StringBuilder();
            for (int c = 0; c < 3; c++) {
                for (int r = 2; r >= 0; r--) out.append(g[r].charAt(c));
                if (c < 2) out.append('\n');
            }
            figure = out.toString();
        }
        return figure;
    }

    private void ask(String question, final String answer, List<String> list) {
        clear();
        text(mode == 8 ? "¿Cuál es la misma figura girada?" : "¿Qué falta o cuánto es?", 18);
        StageView board = stage(dp(190));
        board.show(question);
        int limit = Math.max(12, 32 - level) * 1000;
        board.countdown(limit);
        Collections.shuffle(list);
        LinearLayout row = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % 2 == 0) row = row();
            final String option = list.get(i);
            Button b = button(row, option, new Runnable() {
					public void run() {
						result(option.equals(answer), answer);
					}
				});
            b.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        }
        after(limit, new Runnable() {
				public void run() {
					result(false, answer);
				}
			});
    }

    private void result(boolean ok, String correct) {
        clear();
        int best = prefs.getInt("m" + mode, 0);
        if (ok) {
            int score = mode == DESTELLO ? ms(frames) : mode >= 5 ? level : level + 2;
            boolean better = best == 0 || (mode == DESTELLO ? score < best : score > best);
            if (better) prefs.edit().putInt("m" + mode, score).apply();
            level++;
            if (mode == DESTELLO) frames = Math.max(1, frames - 1);
        } else {
            lives--;
            if (mode == DESTELLO) frames += 2;
        }
        StageView mark = stage(dp(180));
        mark.color = on("hc") ? fg() : ok ? Color.rgb(71, 205, 137) : Color.rgb(253, 162, 155);
        mark.show(ok ? "✓" : "✗");
        if (!on("calm")) {
            mark.setScaleX(0.4f);
            mark.setScaleY(0.4f);
            mark.animate().scaleX(1).scaleY(1).setDuration(350);
        }
        mark.performHapticFeedback(ok ? HapticFeedbackConstants.VIRTUAL_KEY
								   : HapticFeedbackConstants.LONG_PRESS);
        text(ok ? "Correcto" : "Era: " + correct, 28);
        after(1600, new Runnable() {
				public void run() {
					// Nivel 15 como tope para que la secuencia quepa en pantalla
					if (lives > 0 && level <= 15) round();
					else menu();
				}
			});
    }

    private int ms(int f) {
        float hz = getWindowManager().getDefaultDisplay().getRefreshRate();
        return Math.round(f * 1000 / hz);
    }

    private String random(int len) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < len; i++) s.append(ABC.charAt(random.nextInt(ABC.length())));
        return s.toString();
    }

    private void after(long millis, Runnable r) {
        handler.postDelayed(r, millis);
    }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size * scale());
        t.setTextColor(fg());
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 24, 0, 24);
        root.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        root.addView(r, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    private Button button(LinearLayout parent, String label, final Runnable action) {
        Context context = this;
        Button b = new Button(context);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(18 * scale());
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(on("hc") ? Color.YELLOW : Color.WHITE);
        b.setMinHeight(dp(56));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(4), dp(8), dp(4), dp(8));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x66FFFFFF),
										   shape(on("hc") ? Color.BLACK : Color.rgb(68, 76, 231)), null));
        b.setOnClickListener(new View.OnClickListener() {
				public void onClick(View v) {
					action.run();
				}
			});
        boolean horizontal = parent.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams lp = horizontal
			? new LinearLayout.LayoutParams(0, -2, 1)
			: new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        parent.addView(b, lp);
        // Entrada escalonada de los botones
        if (!on("calm")) {
            b.setAlpha(0);
            b.setTranslationY(dp(24));
            b.animate().alpha(1).translationY(0)
				.setStartDelay(parent.getChildCount() * 30L).setDuration(220);
        }
        return b;
    }

    private RippleDrawable cell(boolean lit) {
        int off = on("hc") ? Color.BLACK : Color.rgb(52, 64, 84);
        return new RippleDrawable(ColorStateList.valueOf(0x88FFFFFF),
								  shape(lit ? Color.rgb(247, 144, 9) : off), null);
    }

    /** Escenario: estímulo, barra de tiempo y animación distractora. */
    private class StageView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private String value = "";
        private long barStart, barTime, ballStart;
        int color = fg();

        StageView(Context context) {
            super(context);
        }

        void show(String s) {
            value = s;
            invalidate();
        }

        void countdown(long millis) {
            barStart = System.currentTimeMillis();
            barTime = millis;
            invalidate();
        }

        void balls() {
            ballStart = System.currentTimeMillis();
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            box.set(dp(2), dp(2), w - dp(2), h - dp(2));
            paint.setColor(on("hc") ? Color.BLACK : Color.rgb(29, 41, 57));
            c.drawRoundRect(box, dp(24), dp(24), paint);
            long now = System.currentTimeMillis();
            if (ballStart > 0) {
                boolean calm = on("calm");
                float t = (now - ballStart) / (calm ? 4000f : 1000f);
                for (int i = 0; i < (calm ? 6 : 16); i++) {
                    paint.setColor(Color.HSVToColor(new float[]{(i * 47 + t * 90) % 360, 0.8f, 1}));
                    float x = (float) (Math.sin(t * (1 + i * 0.23) + i) + 1) / 2;
                    float y = (float) (Math.cos(t * (1.4 + i * 0.17) + i * 2) + 1) / 2;
                    float r = w / 20;
                    c.drawCircle(r + x * (w - 2 * r), r + y * (h - 2 * r), r, paint);
                }
                postInvalidateOnAnimation();
                return;
            }
            // Secuencias largas en dos líneas
            String text = value;
            if (text.indexOf('\n') < 0 && text.length() > 8) {
                int cut = (text.length() + 1) / 2;
                text = text.substring(0, cut) + "\n" + text.substring(cut);
            }
            String[] lines = text.split("\n");
            int max = 1;
            for (String line : lines) max = Math.max(max, line.length());
            float size = Math.min(Math.min(h * 0.33f, h * 0.7f / (lines.length * 1.2f)),
								  w * 0.85f / (max * 0.62f));
            paint.setColor(color);
            paint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            paint.setTextSize(size);
            paint.setTextAlign(Paint.Align.CENTER);
            float y = h / 2 - (paint.ascent() + paint.descent()) / 2
				- (lines.length - 1) * size * 0.6f;
            for (String line : lines) {
                c.drawText(line, w / 2, y, paint);
                y += size * 1.2f;
            }
            float left = barTime == 0 ? 0 : 1 - (now - barStart) / (float) barTime;
            if (left > 0) {
                c.drawRect(dp(24), h - dp(16), dp(24) + (w - dp(48)) * left, h - dp(10), paint);
                postInvalidateOnAnimation();
            }
        }
    }
}

