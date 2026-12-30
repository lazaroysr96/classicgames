package cu.lazaroysr96.classicgames;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;

public class MenuView extends View
{
    public interface OnGameListener { void onGame(int index); }

    private static final String[] NOMBRES = {"Tetris", "Block Blast", "Gemas", "Snake", "Pixel Dungeon",
        "Conectar", "Reto Mental"};
    private static final String[] TEXTOS = {"Encaja y limpia líneas", "Llena filas y columnas",
        "Combina tres o más", "Come y no te choques", "Explora la mazmorra",
        "Une puntos del mismo color", "Pon a prueba tu memoria"};
    private static final int[] COLOR_A = {0xffff6b8b, 0xff3d8bfd, 0xff9b5de5, 0xff2fbf71, 0xffe09f3e, 0xff5e60ce, 0xffd6457a};
    private static final int[] COLOR_B = {0xffff8e53, 0xff22c1e6, 0xffe056a0, 0xff1c9c8c, 0xffc8553d, 0xff4895ef, 0xff7b4bd1};

    // Iconos 5x5: cada '#' es un bloque
    private static final String[][] ICONOS = {
        {".....", "###..", ".#...", "...##", "...##"},
        {"##...", "##...", "..###", "#.###", "#.###"},
        {"..#..", ".###.", "#####", ".###.", "..#.."},
        {"####.", "#....", "####.", "...#.", "####."},
        {"....#", "...#.", "#.#..", ".#...", "#.#.."},
        {"##...", ".#...", ".###.", "...#.", "...##"},
        {".###.", "...#.", "..##.", ".....", "..#.."}
    };

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fondo = new Paint();
    private final Paint[] cardPaint = new Paint[NOMBRES.length];
    private final RectF[] cards = new RectF[NOMBRES.length];
    private final RectF tmp = new RectF();
    private final float[] escala = new float[NOMBRES.length];
    private final float d;
    private final Typeface normal, negrita;
    private OnGameListener listener;
    private int presionado = -1;
    private long inicio;
    private float tituloY, tituloSize;

    public MenuView(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        normal = Typeface.createFromAsset(c.getAssets(), "Inter.ttf");
        negrita = Typeface.create(normal, Typeface.BOLD);
        for (int i = 0; i < NOMBRES.length; i++) {
            cards[i] = new RectF();
            cardPaint[i] = new Paint(Paint.ANTI_ALIAS_FLAG);
            escala[i] = 1f;
        }
    }

    public void setOnGameListener(OnGameListener l) { listener = l; }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        inicio = SystemClock.uptimeMillis();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        fondo.setShader(new LinearGradient(0, 0, 0, h,
										   new int[]{0xff0f0c29, 0xff302b63, 0xff24243e}, null, Shader.TileMode.CLAMP));

        boolean horizontal = w > h;
        int columnas = horizontal ? 2 : 1;
        int filas = (NOMBRES.length + columnas - 1) / columnas;
        float margen = 16 * d, espacio = 10 * d;
        float cabecera = horizontal ? h * 0.2f : h * 0.18f;
        float ancho = Math.min((w - 2 * margen - (columnas - 1) * espacio) / columnas, 440 * d);
        float alto = Math.min((h - cabecera - margen - (filas - 1) * espacio) / filas, 100 * d);

        float total = filas * alto + (filas - 1) * espacio;
        float x0 = (w - columnas * ancho - (columnas - 1) * espacio) / 2f;
        float y0 = cabecera + Math.max(0, (h - cabecera - margen - total) / 2f);

        for (int i = 0; i < NOMBRES.length; i++) {
            float x = x0 + (i % columnas) * (ancho + espacio);
            float y = y0 + (i / columnas) * (alto + espacio);
            cards[i].set(x, y, x + ancho, y + alto);
            cardPaint[i].setShader(new LinearGradient(x, y, x + ancho, y + alto,
													  COLOR_A[i], COLOR_B[i], Shader.TileMode.CLAMP));
        }
        tituloSize = Math.min(34 * d, cabecera * 0.38f);
        tituloY = y0 / 2f + tituloSize * 0.35f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long t = SystemClock.uptimeMillis() - inicio;
        int w = getWidth(), h = getHeight();
        canvas.drawRect(0, 0, w, h, fondo);

        // Bloques que caen detrás del menú
        for (int i = 0; i < 14; i++) {
            float lado = (10 + (i * 7) % 18) * d;
            float x = ((i * 73) % 100) / 100f * w;
            float vel = (18 + (i * 11) % 30) * d / 1000f;
            float y = (t * vel + i * 137 * d) % (h + lado * 2) - lado;
            p.setColor(COLOR_A[i % COLOR_A.length]);
            p.setAlpha(36);
            canvas.drawRoundRect(tmp(x, y, x + lado, y + lado), 4 * d, 4 * d, p);
        }

        p.setTypeface(negrita);
        p.setTextAlign(Paint.Align.CENTER);
        p.setColor(Color.WHITE);
        p.setTextSize(tituloSize);
        canvas.drawText("Juegos clásicos", w / 2f, tituloY, p);

        for (int i = 0; i < NOMBRES.length; i++) {
            // Entrada escalonada
            float e = Math.max(0f, Math.min(1f, (t - i * 70) / 350f));
            e = 1 - (1 - e) * (1 - e) * (1 - e);
            float meta = presionado == i ? 0.95f : 1f;
            escala[i] += (meta - escala[i]) * 0.35f;
            dibujarCard(canvas, i, (1 - e) * w);
        }
        postInvalidateOnAnimation();
    }

    private void dibujarCard(Canvas canvas, int i, float dx) {
        RectF r = cards[i];
        float radio = 20 * d, alto = r.height();
        canvas.save();
        canvas.translate(dx, 0);
        canvas.scale(escala[i], escala[i], r.centerX(), r.centerY());

        // Borde inferior sólido: aspecto de tecla física
        float hundido = presionado == i ? 1 * d : 5 * d;
        p.setColor(0x66000000);
        canvas.drawRoundRect(tmp(r.left, r.top + hundido, r.right, r.bottom + hundido), radio, radio, p);
        canvas.drawRoundRect(r, radio, radio, cardPaint[i]);

        float caja = alto * 0.68f;
        float ix = r.left + alto * 0.16f, iy = r.centerY() - caja / 2f;
        p.setColor(0x33000000);
        canvas.drawRoundRect(tmp(ix, iy, ix + caja, iy + caja), 14 * d, 14 * d, p);

        float celda = caja * 0.14f, origen = (caja - celda * 5) / 2f;
        p.setColor(Color.WHITE);
        for (int f = 0; f < 5; f++) {
            for (int c = 0; c < 5; c++) {
                if (ICONOS[i][f].charAt(c) != '#') continue;
                float x = ix + origen + c * celda, y = iy + origen + f * celda;
                canvas.drawRoundRect(tmp(x + d / 2, y + d / 2, x + celda - d / 2, y + celda - d / 2),
									 2 * d, 2 * d, p);
            }
        }

        float tx = ix + caja + 14 * d;
        float disponible = r.right - tx - 12 * d;
        p.setTextAlign(Paint.Align.LEFT);
        p.setTypeface(negrita);
        ajustar(NOMBRES[i], Math.min(21 * d, alto * 0.27f), disponible);
        canvas.drawText(NOMBRES[i], tx, r.centerY() - alto * 0.04f, p);
        p.setTypeface(normal);
        p.setColor(0xe6ffffff);
        ajustar(TEXTOS[i], Math.min(14 * d, alto * 0.18f), disponible);
        canvas.drawText(TEXTOS[i], tx, r.centerY() + alto * 0.23f, p);
        canvas.restore();
    }

    private void ajustar(String texto, float size, float max) {
        p.setTextSize(size);
        float ancho = p.measureText(texto);
        if (ancho > max) p.setTextSize(size * max / ancho);
    }

    private RectF tmp(float l, float t, float r, float b) {
        tmp.set(l, t, r, b);
        return tmp;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int tocado = -1;
        for (int i = 0; i < cards.length; i++) {
            if (cards[i].contains(ev.getX(), ev.getY())) tocado = i;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                presionado = tocado;
                break;
            case MotionEvent.ACTION_MOVE:
                if (tocado != presionado) presionado = -1;
                break;
            case MotionEvent.ACTION_UP:
                if (presionado >= 0 && presionado == tocado && listener != null) {
                    playSoundEffect(SoundEffectConstants.CLICK);
                    listener.onGame(presionado);
                }
                presionado = -1;
                break;
            case MotionEvent.ACTION_CANCEL:
                presionado = -1;
                break;
        }
        return true;
    }
}

