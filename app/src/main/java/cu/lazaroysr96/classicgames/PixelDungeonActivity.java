package cu.lazaroysr96.classicgames;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.DisplayCutout;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;

/**
 * PixelDungeonActivity
 *
 * Roguelike por turnos en Java nativo (API 21+, sin librerias).
 *
 * - Aventura de MAX_DEPTH pisos (10: dos regiones de 5) con un jefe al final de cada una.
 *   Region I: Las Catacumbas (Rey Hueso). Region II: El Bosque Elfico (Reina Silvana).
 * - Mazmorra procedural, vision real (niebla de guerra), camara que sigue al heroe.
 * - Controles: cruceta (mantener para repetir), tocar el mapa para caminar
 *   automaticamente, pellizcar para zoom, arrastrar para mirar.
 * - Combate con criticos, ataque sorpresa a enemigos dormidos, armas, armaduras,
 *   pociones, llaves + camara del tesoro y corazones de vida.
 * - Tendero: acercate al mostrador para comprar con el oro recogido (pociones,
 *   municion, armas, armaduras, corazones). Aparece en casi todos los pisos.
 * - Armas a distancia (honda, arcos, ballesta) con municion: boton DISPARAR
 *   (apunta al enemigo mas cercano) o toca un enemigo lejano para disparar.
 * - Sonido: efectos sintetizados en tiempo de ejecucion (ondas cuadrada, triangular,
 *   sierra y ruido LFSR, estilo consola de 8 bits) en la clase RetroSfx. Se silencia
 *   con el boton del altavoz y la preferencia se recuerda.
 *
 * COMO AMPLIAR A MAS NIVELES
 *  0. Region II (pisos 6-10): arqueros en torres (solo se les puede disparar), enemigos
 *     acorazados (solo cuerpo a cuerpo), veneno, confusion, raices, manadas de lobos y
 *     una jefa que alterna fases (acorazada / en el aire).
 *  1. Sube MAX_DEPTH. Los pisos usan los temas LV_* de forma ciclica y los enemigos
 *     escalan solos con la profundidad (ver spawnEnemy).
 *  2. Hay jefe en los pisos multiplos de 5 y en el ultimo piso (isBossLevel).
 *  3. Para temas/enemigos nuevos: agrega una fila a LV_* y a E_* (y un sprite).
 *
 * Recomendado en el AndroidManifest de esta actividad, para no perder la partida
 * al rotar la pantalla:
 *   android:configChanges="orientation|screenSize|keyboardHidden"
 */
public class PixelDungeonActivity extends Activity {

    private PixelDungeonView view;
    private long lastBackPress = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getActionBar() != null) getActionBar().hide();
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        setupWindow();
        view = new PixelDungeonView(this);
        setContentView(view);
    }

    /**
     * Pantalla completa real: fondo negro (si no, el tema claro deja huecos blancos
     * donde el juego no llega), barras del sistema transparentes y contenido que se
     * dibuja tambien bajo la muesca/camara. El HUD respeta la zona segura (ver
     * PixelDungeonView.onApplyWindowInsets).
     */
    private void setupWindow() {
        Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.BLACK);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
    }

    @Override
    protected void onDestroy() {
        if (view != null) view.releaseAudio();
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemUi() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController ic = w.getInsetsController();
            if (ic != null) {
                ic.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                ic.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            // las banderas LAYOUT_* hacen que el contenido ocupe todo, tambien bajo las barras,
            // y que no se redimensione al mostrarlas u ocultarlas
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override
    public void onBackPressed() {
        if (view != null && view.closeOverlay()) return;
        if (view != null && view.isRunInProgress()) {
            long now = System.currentTimeMillis();
            if (now - lastBackPress > 2000) {
                lastBackPress = now;
                Toast.makeText(this, "Pulsa atrás otra vez para salir", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        super.onBackPressed();
    }

    /**
     * RetroSfx - efectos de sonido sinteticos estilo consola de 8 bits.
     *
     * Cada efecto se genera en memoria al iniciar (onda cuadrada con distintos ciclos de
     * trabajo, triangular de 4 bits, sierra y ruido LFSR como el de la NES) y se mezcla en
     * un unico AudioTrack, asi que varios sonidos pueden sonar a la vez, sin archivos de
     * audio ni SoundPool.
     *
     * El juego solo llama a play(id, ganancia, retrasoMs). Si prefieres usar el
     * AudioSynthesizer de los otros juegos, basta con redirigir ese metodo.
     */
    static final class RetroSfx implements Runnable {

        static final int STEP_A = 0, STEP_B = 1, WALL = 2, HIT = 3, CRIT = 4, KILL = 5,
                HURT = 6, DODGE = 7, SHOOT = 8, IMPACT = 9, COIN = 10, PICKUP = 11, AMMO = 12,
                POTION = 13, EQUIP = 14, LEVELUP = 15, UNLOCK = 16, CHEST = 17, STAIRS = 18,
                SHOP_OPEN = 19, BUY = 20, ERROR = 21, CLICK = 22, BOSS_WAKE = 23, SUMMON = 24,
                VICTORY = 25, DEATH = 26, ALERT = 27, HEART = 28, START = 29,
                TWANG = 30, AIM = 31, CLANG = 32, ROOT = 33, POISON = 34, CONFUSE = 35,
                HOWL = 36, MAGIC = 37, CHIME = 38, THUD = 39;
        static final int COUNT = 40;

        static final int RATE = 22050;
        private static final int CHUNK = 512;
        private static final int MAX_VOICES = 10;
        private static final float MASTER = 0.6f;
        private static final int SQ = 0, TRI = 1, SAW = 2;

        /** Volumen relativo de cada efecto (los pasos suenan mucho mas bajos que un golpe). */
        private static final float[] GAIN = {
            0.30f, 0.30f, 0.45f, 0.85f, 0.95f, 0.85f, 1.00f, 0.50f, 0.70f, 0.80f,
            0.60f, 0.60f, 0.55f, 0.70f, 0.75f, 0.80f, 0.70f, 0.80f, 0.70f, 0.65f,
            0.70f, 0.60f, 0.45f, 1.00f, 0.80f, 0.85f, 1.00f, 0.55f, 0.75f, 0.75f,
            0.65f, 0.50f, 0.70f, 0.70f, 0.60f, 0.60f, 0.90f, 0.80f, 0.80f, 0.60f};

        // notas (Hz)
        private static final float C3 = 130.81f, F3 = 174.61f, G3 = 196.00f, C4 = 261.63f,
                G4 = 392.00f, C5 = 523.25f, E5 = 659.25f, G5 = 783.99f, B5 = 987.77f,
                C6 = 1046.50f, E6 = 1318.51f, G6 = 1567.98f, C7 = 2093.00f, E7 = 2637.02f;

        private final Object lock = new Object();
        private final int[] vId = new int[MAX_VOICES];
        private final int[] vPos = new int[MAX_VOICES];
        private final float[] vGain = new float[MAX_VOICES];
        private short[][] bank;
        private volatile boolean ready;
        private volatile boolean enabled = true;
        private volatile boolean alive;
        private AudioTrack track;
        private Thread thread;
        private int idleChunks = 8;

        RetroSfx() {
            Arrays.fill(vId, -1);
        }

        void setEnabled(boolean on) {
            enabled = on;
        }

        /** Genera todos los efectos (unas decenas de milisegundos). */
        void prepare() {
            short[][] b = new short[COUNT][];
            for (int id = 0; id < COUNT; id++) b[id] = build(id);
            bank = b;
            ready = true;
        }

        /** Abre la salida de audio y arranca el mezclador. */
        void start() {
            synchronized (lock) {
                if (alive) return;
                AudioTrack t = null;
                try {
                    t = createTrack();
                } catch (Throwable e) {
                    Log.w("PixelDungeon", "Audio no disponible", e);
                }
                if (t == null) return;
                track = t;
                Arrays.fill(vId, -1);
                alive = true;
                thread = new Thread(this, "sfx-mixer");
                thread.setPriority(Thread.MAX_PRIORITY - 1);
                thread.start();
            }
        }

        /** Detiene el mezclador y libera el AudioTrack. */
        void stop() {
            Thread t;
            synchronized (lock) {
                if (!alive) return;
                alive = false;
                lock.notifyAll();
                t = thread;
                thread = null;
            }
            if (t != null) {
                try {
                    t.join(400);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        /** Dispara un efecto. delayMs permite sincronizarlo con una animacion. */
        void play(int id, float gain, int delayMs) {
            if (!enabled || !ready || !alive || id < 0 || id >= COUNT) return;
            synchronized (lock) {
                int slot = -1, oldest = 0, maxPos = Integer.MIN_VALUE;
                for (int v = 0; v < MAX_VOICES; v++) {
                    if (vId[v] < 0) {
                        slot = v;
                        break;
                    }
                    if (vPos[v] > maxPos) {
                        maxPos = vPos[v];
                        oldest = v;
                    }
                }
                if (slot < 0) slot = oldest;
                vId[slot] = id;
                vPos[slot] = -(delayMs * RATE / 1000);
                vGain[slot] = gain * GAIN[id] * MASTER;
                lock.notifyAll();
            }
        }

        @SuppressWarnings("deprecation")
        private AudioTrack createTrack() {
            int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) return null;
            int bytes = Math.max(min, CHUNK * 2 * 3);
            AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC, RATE,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, bytes,
                    AudioTrack.MODE_STREAM);
            if (t.getState() != AudioTrack.STATE_INITIALIZED) {
                t.release();
                return null;
            }
            idleChunks = bytes / (2 * CHUNK) + 3;
            return t;
        }

        @Override
        public void run() {
            short[] out = new short[CHUNK];
            int[] mix = new int[CHUNK];
            boolean playing = false;
            int idle = 0;
            AudioTrack tr = track;
            try {
                while (alive) {
                    boolean any = false;
                    synchronized (lock) {
                        for (int i = 0; i < CHUNK; i++) mix[i] = 0;
                        short[][] b = bank;
                        for (int v = 0; v < MAX_VOICES; v++) {
                            int id = vId[v];
                            if (id < 0 || b == null) continue;
                            any = true;
                            short[] pcm = b[id];
                            int pos = vPos[v];
                            float g = vGain[v];
                            for (int i = Math.max(0, -pos); i < CHUNK; i++) {
                                int pp = pos + i;
                                if (pp >= pcm.length) break;
                                mix[i] += (int) (pcm[pp] * g);
                            }
                            pos += CHUNK;
                            if (pos >= pcm.length) vId[v] = -1;
                            else vPos[v] = pos;
                        }
                        if (!any && idle >= idleChunks) {
                            // en silencio: pausar la salida y dormir hasta el proximo sonido
                            if (playing) {
                                tr.pause();
                                tr.flush();
                                playing = false;
                            }
                            try {
                                lock.wait();
                            } catch (InterruptedException e) {
                                return;
                            }
                            idle = 0;
                            continue;
                        }
                    }
                    for (int i = 0; i < CHUNK; i++) {
                        // limitador suave: evita el recorte seco cuando suenan muchos efectos a la vez
                        int sv = mix[i];
                        int av = sv < 0 ? -sv : sv;
                        if (av > 22000) {
                            av = 22000 + (av - 22000) / 3;
                            if (av > 32767) av = 32767;
                        }
                        out[i] = (short) (sv < 0 ? -av : av);
                    }
                    if (!playing) {
                        tr.play();
                        playing = true;
                    }
                    tr.write(out, 0, CHUNK);
                    idle = any ? 0 : idle + 1;
                }
            } catch (Throwable e) {
                Log.w("PixelDungeon", "Error en el mezclador de audio", e);
            } finally {
                try {
                    tr.stop();
                } catch (Throwable ignored) {
                }
                try {
                    tr.release();
                } catch (Throwable ignored) {
                }
                synchronized (lock) {
                    alive = false;
                }
            }
        }

        // -----------------------------------------------------------------
        //  SINTETIZADOR
        // -----------------------------------------------------------------
        private static final class Syn {
            final float[] buf;

            Syn(int ms) {
                buf = new float[ms * RATE / 1000 + 8];
            }

            Syn tone(int wave, float f0, float f1, int startMs, int durMs, float vol,
                     float duty, float decay) {
                return tone(wave, f0, f1, startMs, durMs, vol, duty, decay, 0f, 0f);
            }

            /** Tono con barrido exponencial f0 -> f1, envolvente (1-t)^decay y vibrato opcional. */
            Syn tone(int wave, float f0, float f1, int startMs, int durMs, float vol,
                     float duty, float decay, float vibHz, float vibDepth) {
                int s0 = startMs * RATE / 1000;
                if (s0 >= buf.length) return this;
                int n = Math.min(durMs * RATE / 1000, buf.length - s0);
                double phase = 0.0;
                float att = RATE * 0.0015f, rel = RATE * 0.002f;
                for (int i = 0; i < n; i++) {
                    float t = i / (float) n;
                    double f = (f0 == f1) ? f0 : f0 * Math.pow(f1 / f0, t);
                    if (vibHz > 0f) f *= 1.0 + vibDepth * Math.sin(2.0 * Math.PI * vibHz * i / RATE);
                    phase += f / RATE;
                    phase -= Math.floor(phase);
                    float v;
                    if (wave == SQ) {
                        // se resta la componente continua del ciclo de trabajo (como el filtro de la consola)
                        v = (phase < duty ? 1f : -1f) - (2f * duty - 1f);
                    } else if (wave == TRI) {
                        v = (float) (Math.abs(phase - 0.5) * 4.0 - 1.0);
                        v = Math.round(v * 7.5f) / 7.5f;      // 4 bits, como la NES
                    } else {
                        v = (float) (2.0 * phase - 1.0);
                    }
                    float env = (float) Math.pow(1f - t, decay);
                    float a = Math.min(1f, i / att);
                    float r = Math.min(1f, (n - i) / rel);
                    buf[s0 + i] += v * vol * env * a * r;
                }
                return this;
            }

            /** Ruido LFSR de 15 bits (o 7 bits en modo "metalico") con reloj variable. */
            Syn noise(float clk0, float clk1, int startMs, int durMs, float vol,
                      boolean shortMode, float decay) {
                int s0 = startMs * RATE / 1000;
                if (s0 >= buf.length) return this;
                int n = Math.min(durMs * RATE / 1000, buf.length - s0);
                int lfsr = 1;
                double acc = 0.0;
                float out = 1f;
                int tap = shortMode ? 6 : 1;
                float att = RATE * 0.001f, rel = RATE * 0.002f;
                for (int i = 0; i < n; i++) {
                    float t = i / (float) n;
                    double clk = clk0 * Math.pow(clk1 / clk0, t);
                    acc += clk / RATE;
                    while (acc >= 1.0) {
                        acc -= 1.0;
                        int bit = (lfsr ^ (lfsr >> tap)) & 1;
                        lfsr = (lfsr >> 1) | (bit << 14);
                        out = (lfsr & 1) == 0 ? 1f : -1f;
                    }
                    float env = (float) Math.pow(1f - t, decay);
                    float a = Math.min(1f, i / att);
                    float r = Math.min(1f, (n - i) / rel);
                    buf[s0 + i] += out * vol * env * a * r;
                }
                return this;
            }

            /** Normaliza al pico indicado y convierte a PCM de 16 bits. */
            short[] pcm(float peak) {
                float max = 1e-6f;
                for (int i = 0; i < buf.length; i++) max = Math.max(max, Math.abs(buf[i]));
                float k = peak / max;
                short[] out = new short[buf.length];
                for (int i = 0; i < buf.length; i++) {
                    float v = Math.max(-1f, Math.min(1f, buf[i] * k));
                    out[i] = (short) Math.round(v * 32767f);
                }
                return out;
            }
        }

        static short[] build(int id) {
            Syn s;
            switch (id) {
                case STEP_A:
                    s = new Syn(40).noise(3200, 1600, 0, 16, 0.5f, false, 2f)
                            .tone(TRI, 150, 95, 0, 30, 0.9f, 0.5f, 1.5f);
                    break;
                case STEP_B:
                    s = new Syn(40).noise(2600, 1300, 0, 16, 0.5f, false, 2f)
                            .tone(TRI, 125, 80, 0, 30, 0.9f, 0.5f, 1.5f);
                    break;
                case WALL:
                    s = new Syn(90).tone(SQ, 110, 70, 0, 80, 0.8f, 0.5f, 1.5f)
                            .noise(900, 400, 0, 40, 0.3f, false, 2f);
                    break;
                case HIT:
                    s = new Syn(130).noise(6000, 1200, 0, 90, 0.9f, false, 2f)
                            .tone(SQ, 420, 110, 0, 110, 0.7f, 0.25f, 1.2f);
                    break;
                case CRIT:
                    s = new Syn(380).noise(6500, 1500, 0, 100, 0.9f, false, 2f)
                            .tone(SQ, 700, 150, 0, 120, 0.7f, 0.5f, 1.2f)
                            .tone(SQ, E6, E6, 110, 70, 0.5f, 0.25f, 1f)
                            .tone(SQ, C7, C7, 170, 190, 0.5f, 0.25f, 1.5f);
                    break;
                case KILL:
                    s = new Syn(300).tone(SQ, 600, 600, 0, 45, 0.6f, 0.25f, 0.5f)
                            .tone(SQ, 450, 450, 45, 45, 0.6f, 0.25f, 0.5f)
                            .tone(SQ, 320, 320, 90, 50, 0.6f, 0.25f, 0.5f)
                            .tone(SQ, 200, 120, 140, 150, 0.7f, 0.25f, 1.5f)
                            .noise(2500, 600, 0, 260, 0.5f, false, 1.5f);
                    break;
                case HURT:
                    s = new Syn(260).tone(SQ, 300, 60, 0, 230, 0.8f, 0.5f, 1f, 30f, 0.06f)
                            .noise(5000, 800, 0, 170, 0.8f, false, 1.5f);
                    break;
                case DODGE:
                    s = new Syn(120).noise(1500, 9000, 0, 90, 0.35f, false, 1.2f)
                            .tone(TRI, 400, 800, 0, 80, 0.5f, 0.5f, 1f);
                    break;
                case SHOOT:
                    s = new Syn(140).tone(SQ, 1500, 260, 0, 120, 0.6f, 0.25f, 1f)
                            .noise(8000, 6000, 0, 25, 0.3f, false, 1f);
                    break;
                case IMPACT:
                    s = new Syn(110).noise(2500, 800, 0, 55, 0.8f, true, 2f)
                            .tone(TRI, 220, 110, 0, 80, 0.9f, 0.5f, 1.5f);
                    break;
                case COIN:
                    s = new Syn(280).tone(SQ, B5, B5, 0, 60, 0.55f, 0.5f, 0.5f)
                            .tone(SQ, E6, E6, 55, 220, 0.55f, 0.5f, 1.2f);
                    break;
                case PICKUP:
                    s = new Syn(220).tone(SQ, C5, C5, 0, 45, 0.55f, 0.25f, 0.3f)
                            .tone(SQ, E5, E5, 45, 45, 0.55f, 0.25f, 0.3f)
                            .tone(SQ, G5, G5, 90, 120, 0.55f, 0.25f, 1.3f);
                    break;
                case AMMO: {
                    s = new Syn(200);
                    for (int k = 0; k < 3; k++) {
                        s.noise(7000, 5000, k * 45, 18, 0.6f, true, 2f)
                                .tone(SQ, 1500, 1500, k * 45, 18, 0.3f, 0.5f, 1.5f);
                    }
                    break;
                }
                case POTION:
                    s = new Syn(450).tone(TRI, 260, 620, 0, 260, 0.9f, 0.5f, 0.3f, 18f, 0.08f)
                            .tone(SQ, 900, 900, 40, 25, 0.25f, 0.5f, 0.5f)
                            .tone(SQ, 1200, 1200, 110, 25, 0.25f, 0.5f, 0.5f)
                            .tone(SQ, 1000, 1000, 190, 25, 0.25f, 0.5f, 0.5f)
                            .tone(SQ, G6, G6, 260, 150, 0.4f, 0.25f, 1.5f);
                    break;
                case EQUIP:
                    s = new Syn(260).noise(4000, 3000, 0, 40, 0.8f, true, 2f)
                            .tone(SQ, 1200, 1200, 0, 170, 0.5f, 0.125f, 1.5f)
                            .tone(SQ, 1800, 1800, 55, 170, 0.4f, 0.125f, 1.5f);
                    break;
                case LEVELUP:
                    s = new Syn(720).tone(SQ, C5, C5, 0, 70, 0.5f, 0.25f, 0.4f)
                            .tone(SQ, E5, E5, 70, 70, 0.5f, 0.25f, 0.4f)
                            .tone(SQ, G5, G5, 140, 70, 0.5f, 0.25f, 0.4f)
                            .tone(SQ, C6, C6, 210, 70, 0.5f, 0.25f, 0.4f)
                            .tone(SQ, E6, E6, 280, 420, 0.55f, 0.25f, 1.2f, 6f, 0.012f)
                            .tone(SQ, G5, G5, 280, 420, 0.25f, 0.5f, 1.2f, 6f, 0.012f)
                            .tone(TRI, C4, C4, 280, 420, 0.7f, 0.5f, 1f);
                    break;
                case UNLOCK:
                    s = new Syn(300).noise(9000, 9000, 0, 14, 0.8f, true, 2f)
                            .noise(9000, 9000, 90, 14, 0.8f, true, 2f)
                            .tone(SQ, 700, 1400, 140, 150, 0.5f, 0.5f, 1f);
                    break;
                case CHEST:
                    s = new Syn(650).tone(SQ, G4, G4, 0, 60, 0.5f, 0.5f, 0.4f)
                            .tone(SQ, C5, C5, 60, 60, 0.5f, 0.5f, 0.4f)
                            .tone(SQ, E5, E5, 120, 60, 0.5f, 0.5f, 0.4f)
                            .tone(SQ, G5, G5, 180, 60, 0.5f, 0.5f, 0.4f)
                            .tone(SQ, C6, C6, 240, 330, 0.55f, 0.5f, 1.3f, 6f, 0.01f)
                            .tone(SQ, C7, C7, 300, 80, 0.3f, 0.125f, 1.5f)
                            .tone(SQ, E7, E7, 390, 100, 0.3f, 0.125f, 1.5f);
                    break;
                case STAIRS: {
                    s = new Syn(560);
                    float[] f = {440f, 392f, 349f, 330f, 294f, 262f, 220f, 196f};
                    for (int k = 0; k < f.length; k++) {
                        s.tone(TRI, f[k], f[k], k * 60, 60, 0.8f, 0.5f, 0.8f)
                                .noise(2500, 1500, k * 60, 12, 0.35f, false, 2f);
                    }
                    break;
                }
                case SHOP_OPEN:
                    s = new Syn(560).tone(TRI, E6, E6, 0, 300, 0.8f, 0.5f, 2f)
                            .tone(TRI, G6, G6, 110, 430, 0.8f, 0.5f, 2f)
                            .tone(SQ, E7, E7, 0, 70, 0.15f, 0.5f, 3f);
                    break;
                case BUY:
                    s = new Syn(380).noise(7000, 7000, 0, 20, 0.7f, true, 2f)
                            .tone(SQ, E6, E6, 30, 60, 0.5f, 0.5f, 0.5f)
                            .tone(SQ, 1760, 1760, 90, 280, 0.5f, 0.5f, 1.2f);
                    break;
                case ERROR:
                    s = new Syn(300).tone(SQ, 180, 180, 0, 80, 0.6f, 0.5f, 0.3f)
                            .tone(SQ, 130, 130, 100, 170, 0.6f, 0.5f, 0.8f);
                    break;
                case CLICK:
                    s = new Syn(40).tone(SQ, 1100, 900, 0, 22, 0.6f, 0.5f, 1f);
                    break;
                case BOSS_WAKE:
                    s = new Syn(1000).tone(SAW, 70, 55, 0, 950, 0.7f, 0.5f, 0.5f, 6f, 0.04f)
                            .tone(SQ, 110, 110, 0, 300, 0.5f, 0.5f, 0.3f)
                            .tone(SQ, 155.6f, 155.6f, 300, 600, 0.5f, 0.5f, 1f)
                            .noise(400, 200, 0, 800, 0.4f, false, 1f);
                    break;
                case SUMMON:
                    s = new Syn(450).tone(SQ, 200, 600, 0, 400, 0.6f, 0.25f, 0.4f, 14f, 0.12f)
                            .noise(1000, 4000, 0, 300, 0.25f, true, 1f);
                    break;
                case VICTORY: {
                    s = new Syn(1950);
                    int[] lt = {0, 120, 240, 360, 560, 680, 800};
                    float[] lf = {C5, E5, G5, C6, G5, C6, E6};
                    int[] ld = {100, 100, 100, 170, 100, 100, 170};
                    for (int k = 0; k < lt.length; k++) {
                        s.tone(SQ, lf[k], lf[k], lt[k], ld[k], 0.5f, 0.25f, 0.8f);
                    }
                    s.tone(SQ, G6, G6, 1000, 850, 0.55f, 0.25f, 1.2f, 6f, 0.012f)
                            .tone(SQ, E5, E5, 1000, 850, 0.22f, 0.125f, 1f)
                            .tone(SQ, C5, C5, 1000, 850, 0.22f, 0.125f, 1f)
                            .tone(TRI, C3, C3, 0, 360, 0.7f, 0.5f, 0.3f)
                            .tone(TRI, F3, F3, 360, 200, 0.7f, 0.5f, 0.3f)
                            .tone(TRI, G3, G3, 560, 440, 0.7f, 0.5f, 0.3f)
                            .tone(TRI, C3, C3, 1000, 900, 0.7f, 0.5f, 0.8f);
                    break;
                }
                case DEATH:
                    s = new Syn(1100).tone(SAW, 440, 45, 0, 1000, 0.7f, 0.5f, 0.8f, 9f, 0.05f)
                            .tone(SQ, 220, 30, 100, 900, 0.35f, 0.5f, 1f)
                            .noise(3000, 300, 0, 420, 0.5f, false, 1.5f);
                    break;
                case ALERT:
                    s = new Syn(180).tone(SQ, 880, 880, 0, 45, 0.5f, 0.125f, 0.5f)
                            .tone(SQ, 1175, 1175, 60, 100, 0.5f, 0.125f, 1.2f);
                    break;
                case HEART: {
                    s = new Syn(520);
                    float[] f = {C5, E5, G5, C6, E6, G6};
                    for (int k = 0; k < f.length; k++) {
                        s.tone(TRI, f[k], f[k], k * 45, 45, 0.8f, 0.5f, 0.4f)
                                .tone(SQ, f[k] * 2f, f[k] * 2f, k * 45, 45, 0.15f, 0.125f, 0.6f);
                    }
                    s.tone(TRI, G6, G6, 270, 240, 0.8f, 0.5f, 1.5f, 7f, 0.01f);
                    break;
                }
                case START:
                    s = new Syn(700).tone(SQ, C5, C5, 0, 80, 0.5f, 0.25f, 0.3f)
                            .tone(SQ, E5, E5, 90, 80, 0.5f, 0.25f, 0.3f)
                            .tone(SQ, G5, G5, 180, 80, 0.5f, 0.25f, 0.3f)
                            .tone(SQ, C6, C6, 270, 400, 0.55f, 0.25f, 1.2f, 6f, 0.01f)
                            .tone(TRI, C3, C3, 0, 620, 0.7f, 0.5f, 0.6f);
                    break;
                case TWANG:
                    s = new Syn(170).tone(SQ, 750, 170, 0, 110, 0.6f, 0.25f, 1.4f)
                            .noise(5000, 2500, 0, 35, 0.4f, false, 2f)
                            .tone(TRI, 140, 90, 0, 80, 0.5f, 0.5f, 1.5f);
                    break;
                case AIM:
                    s = new Syn(160).tone(SQ, 900, 900, 0, 40, 0.5f, 0.125f, 0.4f)
                            .tone(SQ, 1500, 1500, 70, 70, 0.5f, 0.125f, 1f);
                    break;
                case CLANG:
                    s = new Syn(240).noise(6000, 6000, 0, 25, 0.6f, true, 2f)
                            .tone(SQ, 2400, 1800, 0, 190, 0.4f, 0.125f, 1.5f)
                            .tone(SQ, 3200, 3200, 30, 140, 0.25f, 0.125f, 1.5f);
                    break;
                case ROOT:
                    s = new Syn(320).tone(SQ, 95, 55, 0, 280, 0.7f, 0.5f, 0.5f, 14f, 0.25f)
                            .noise(1200, 600, 0, 250, 0.4f, false, 0.8f);
                    break;
                case POISON:
                    s = new Syn(330).tone(TRI, 200, 90, 0, 300, 0.8f, 0.5f, 0.5f, 22f, 0.2f)
                            .tone(SQ, 700, 700, 60, 18, 0.25f, 0.5f, 0.5f)
                            .tone(SQ, 520, 520, 160, 18, 0.25f, 0.5f, 0.5f)
                            .tone(SQ, 640, 640, 240, 18, 0.25f, 0.5f, 0.5f);
                    break;
                case CONFUSE:
                    s = new Syn(430).tone(SQ, 600, 300, 0, 210, 0.5f, 0.5f, 0.3f, 16f, 0.25f)
                            .tone(SQ, 300, 600, 210, 210, 0.5f, 0.5f, 0.6f, 16f, 0.25f);
                    break;
                case HOWL:
                    s = new Syn(850).tone(TRI, 300, 650, 0, 350, 0.9f, 0.5f, 0.2f, 7f, 0.04f)
                            .tone(TRI, 650, 380, 350, 480, 0.9f, 0.5f, 1f, 7f, 0.04f);
                    break;
                case MAGIC:
                    s = new Syn(480).tone(SQ, G5, G5, 0, 70, 0.4f, 0.25f, 0.5f)
                            .tone(SQ, C6, C6, 60, 70, 0.4f, 0.25f, 0.5f)
                            .tone(SQ, E6, E6, 120, 70, 0.4f, 0.25f, 0.5f)
                            .tone(SQ, G6, G6, 180, 300, 0.45f, 0.25f, 1.4f, 9f, 0.03f)
                            .tone(TRI, C4, C6, 0, 400, 0.4f, 0.5f, 0.8f, 12f, 0.05f);
                    break;
                case CHIME: {
                    s = new Syn(1400);
                    float[] f = {E5, G5, 880f, C6, E6, G6};
                    for (int k = 0; k < f.length; k++) {
                        s.tone(TRI, f[k], f[k], k * 90, 160, 0.8f, 0.5f, 1.2f)
                                .tone(SQ, f[k] * 2f, f[k] * 2f, k * 90, 60, 0.12f, 0.125f, 1f);
                    }
                    s.tone(TRI, C6, C6, 560, 800, 0.7f, 0.5f, 1.5f, 6f, 0.01f)
                            .tone(TRI, E6, E6, 560, 800, 0.6f, 0.5f, 1.5f, 6f, 0.01f)
                            .tone(TRI, G6, G6, 560, 800, 0.6f, 0.5f, 1.5f, 6f, 0.01f)
                            .tone(TRI, C4, C4, 0, 1200, 0.5f, 0.5f, 0.7f);
                    break;
                }
                case THUD:
                    s = new Syn(140).noise(1500, 500, 0, 50, 0.6f, true, 2f)
                            .tone(TRI, 160, 80, 0, 90, 0.8f, 0.5f, 1.5f);
                    break;
                default:
                    s = new Syn(10);
                    break;
            }
            return s.pcm(0.95f);
        }
    }

    public static class PixelDungeonView extends SurfaceView
            implements SurfaceHolder.Callback, Runnable {

        // =====================================================================
        //  CONFIGURACION
        // =====================================================================
        private static final int MAX_DEPTH = 10;
        private static final int MAP_W = 44, MAP_H = 32;
        private static final int FOV_RADIUS = 7;
        private static final long FRAME_MS = 33;
        private static final long REPEAT_FIRST_MS = 260, REPEAT_MS = 150, AUTO_STEP_MS = 90;

        private static final int MENU = 0, PLAYING = 1, DEAD = 2, VICTORY = 3;
        private static final int T_FLOOR = 0, T_WALL = 1, T_STAIRS = 2, T_LOCKED = 3, T_COUNTER = 4, T_TREE = 5, T_TOWER = 6;
        private static final int I_POTION = 1, I_GOLD = 2, I_WEAPON = 3, I_ARMOR = 4,
                I_KEY = 5, I_CHEST = 6, I_HEART = 7, I_AMMO = 8, I_RANGED = 9;
        private static final int O_POTION = 0, O_AMMO = 1, O_RANGED = 2, O_ARMOR = 3,
                O_WEAPON = 4, O_HEART = 5;
        private static final int AMMO_MAX = 40;
        private static final float PROJ_TIME = 0.14f;
        private static final int E_RATA = 0, E_LIMO = 1, E_BAT = 2, E_GOBLIN = 3,
                E_SKEL = 4, E_ORC = 5, E_BOSS = 6,
                E_WOLF = 7, E_SPIDER = 8, E_FAIRY = 9, E_ARCHER = 10, E_ENT = 11,
                E_KNIGHT = 12, E_QUEEN = 13;
        private static final int ARCHER_RANGE = 7;      // alcance de los arqueros (casillas)
        private static final int QUEEN_PHASE = 7;       // acciones entre cambios de fase de la reina
        private static final int[] TOWERS_BY_K = {1, 2, 3, 3, 2};   // torres por piso dentro de la region
        private static final int BTN_POTION = 0, BTN_WAIT = 1, BTN_MAP = 2, BTN_FIRE = 3, BTN_SOUND = 4;

        private static final int[] DX = {0, 0, -1, 1};
        private static final int[] DY = {-1, 1, 0, 0};

        private static final int C_WHITE = Color.WHITE;
        private static final int C_RED = Color.rgb(255, 96, 96);
        private static final int C_GREEN = Color.rgb(120, 230, 120);
        private static final int C_YELLOW = Color.rgb(255, 224, 90);
        private static final int C_CYAN = Color.rgb(110, 225, 255);
        private static final int C_GRAY = Color.rgb(170, 170, 185);
        private static final int C_ORANGE = Color.rgb(255, 170, 70);
        private static final int COLOR_VOID = Color.rgb(8, 7, 14);

        // ----- paleta de sprites (cada letra = un color; '.' = transparente) -----
        private static final int[] PAL = new int[128];

        static {
            PAL['k'] = Color.rgb(24, 18, 32);
            PAL['w'] = Color.rgb(245, 245, 250);
            PAL['g'] = Color.rgb(184, 190, 208);
            PAL['G'] = Color.rgb(104, 110, 132);
            PAL['r'] = Color.rgb(220, 56, 66);
            PAL['R'] = Color.rgb(138, 28, 44);
            PAL['o'] = Color.rgb(240, 144, 52);
            PAL['y'] = Color.rgb(252, 214, 64);
            PAL['Y'] = Color.rgb(192, 142, 32);
            PAL['b'] = Color.rgb(64, 124, 224);
            PAL['B'] = Color.rgb(36, 68, 146);
            PAL['c'] = Color.rgb(100, 224, 232);
            PAL['n'] = Color.rgb(96, 192, 84);
            PAL['N'] = Color.rgb(52, 132, 62);
            PAL['p'] = Color.rgb(166, 96, 204);
            PAL['P'] = Color.rgb(98, 54, 132);
            PAL['t'] = Color.rgb(232, 190, 150);
            PAL['T'] = Color.rgb(132, 86, 50);
            PAL['e'] = Color.rgb(228, 222, 196);
            PAL['E'] = Color.rgb(168, 158, 132);
            PAL['m'] = Color.rgb(255, 172, 192);
        }

        // ----- sprites (todos miran hacia la derecha) -----
        private static final String[] SPR_PLAYER = {
            "...rrrr...",
            "..gGggGg.w",
            "..gkttkg.w",
            "..gttttg.w",
            "..bbbbbbtw",
            ".bBbbbbByY",
            ".bBbbbbB.T",
            "..BbbbbB..",
            "..kBkkBk..",
            "..kk..kk.."};
        private static final String[] SPR_RATA = {
            "..........",
            "..........",
            "......T.T.",
            ".....TTTT.",
            "..TTTTTTkm",
            ".TTTTTTTT.",
            "TTTTTTTTT.",
            "mT.TTTT.T.",
            "...T..T...",
            ".........."};
        private static final String[] SPR_LIMO = {
            "..........",
            "..........",
            "...nnnn...",
            "..nwnnwn..",
            "..nknnkn..",
            ".nnnnnnnn.",
            ".nnnnnnnn.",
            "nnNnnnnNnn",
            "nNNNNNNNNn",
            ".NNNNNNNN."};
        private static final String[] SPR_BAT = {
            "..........",
            "P..p..p..P",
            "PP.pppp.PP",
            "PPPprrpPPP",
            "PPPPppPPPP",
            ".PPPppPPP.",
            "..P.pp.P..",
            "....ww....",
            "..........",
            ".........."};
        private static final String[] SPR_GOBLIN = {
            "..........",
            "nn.nnnn.nn",
            ".nnnnnnnn.",
            "..nrnnrn..",
            "..nnwwnn..",
            "..TTTTTT..",
            ".nTTTTTTn.",
            "..TTTTTT..",
            "..kk..kk..",
            ".........."};
        private static final String[] SPR_SKEL = {
            "...eeee...",
            "..eeeeee..",
            "..ekeeke..",
            "..eeeeee..",
            "...eEEe...",
            "..eeeeee..",
            ".eEeeeeEe.",
            "..eeEEee..",
            "..e.ee.e..",
            "..ee..ee.."};
        private static final String[] SPR_ORC = {
            "...NNNN...",
            "..NNNNNN..",
            "..NrNNrN..",
            "..NwNNwN..",
            ".GGGGGGGG.",
            "GGGTTTTGGG",
            "NGGTTTTGGN",
            ".NGTTTTGN.",
            "..TT..TT..",
            "..kk..kk.."};
        private static final String[] SPR_BOSS = {
            ".y.y..y.y.",
            ".yyyyyyyy.",
            "..eeeeee..",
            "..erEEre..",
            "..eeEEee..",
            "pppeeeeppp",
            "pPpeEEeppP",
            "pPPeeeePPp",
            "pPP.ee.PPp",
            "pP..ee..Pp"};
        private static final String[] SPR_POTION = {
            "...TT...",
            "...gg...",
            "...gg...",
            "..rrrr..",
            ".rrmrrr.",
            ".rrmrrr.",
            ".rrrrRr.",
            "..RRRR.."};
        private static final String[] SPR_GOLD = {
            "........",
            "........",
            "..yyyy..",
            ".yywyyY.",
            ".yyyyYY.",
            "yyyYyyyY",
            "yYyyyYyY",
            ".YYYYYY."};
        private static final String[] SPR_WEAPON = {
            ".......w",
            "......wg",
            ".....wg.",
            "....wg..",
            ".y.wg...",
            "..yg....",
            ".Ty.....",
            "T......."};
        private static final String[] SPR_ARMOR = {
            "gggggggg",
            "gbbbbbbg",
            "gbwbbbBg",
            "gbwbbbBg",
            ".gbbbBg.",
            ".gbbBBg.",
            "..gbBg..",
            "...gg..."};
        private static final String[] SPR_KEY = {
            "..yyy...",
            ".yY.Yy..",
            ".yY.Yy..",
            "..yyy...",
            "...y....",
            "...yy...",
            "...y....",
            "...yy..."};
        private static final String[] SPR_CHEST = {
            "........",
            "..TTTT..",
            ".TTTTTT.",
            "TYTTTTYT",
            "TTTyyTTT",
            "TTTyyTTT",
            "TTTTTTTT",
            "kkkkkkkk"};
        private static final String[] SPR_HEART = {
            "........",
            ".rr..rr.",
            "rrrrrrrr",
            "rwrrrrrr",
            "rrrrrrrr",
            ".rrrrrr.",
            "..rrrr..",
            "...rr..."};

        private static final String[] SPR_WOLF = {
            "..........",
            "......G.G.",
            ".....GGGGg",
            "..GGGGGrGk",
            "GGGGGGGGgg",
            "GGGGGGGGg.",
            ".gGGGGGGG.",
            ".G.G..G.G.",
            ".G.G..G.G.",
            ".........."};
        private static final String[] SPR_SPIDER = {
            "..........",
            "P.P....P.P",
            ".P.PPPP.P.",
            "..PPnnPP..",
            "PPPPrPrPPP",
            "..PPPPPP..",
            ".P.PPPP.P.",
            "P..PPPP..P",
            "P...PP...P",
            ".........."};
        private static final String[] SPR_FAIRY = {
            "....yy....",
            "...yttty..",
            "...tktkt..",
            "cc.mmmm.cc",
            "ccwmmmmwcc",
            ".c.mmmm.c.",
            "....mm....",
            "...t..t...",
            "...t..t...",
            ".........."};
        private static final String[] SPR_ARCHER = {
            "..yyyyyy..",
            ".tyttttyt.",
            "..tkttktT.",
            "..ttttttTw",
            "..nnnnnnTw",
            ".nnNNNNnTw",
            "..nNNNNnTw",
            "..nn..nnT.",
            "..TT..TT..",
            ".........."};
        private static final String[] SPR_ENT = {
            "..nnnnnn..",
            ".nnNnnNnn.",
            "nnnnnnnnnn",
            ".nnTTTTnn.",
            "..TyTTyT..",
            "..TTkkTT..",
            ".TTTTTTTT.",
            "TTTTTTTTTT",
            ".TT.TT.TT.",
            "TT..TT..TT"};
        private static final String[] SPR_KNIGHT = {
            "...nnn....",
            "..gggggg..",
            "..gkkkkg..",
            "..gggggg..",
            "bbgggggggw",
            "bBgwwwwggw",
            "bbgggggggY",
            ".Bgg..gg..",
            "..gg..gg..",
            "..GG..GG.."};
        private static final String[] SPR_QUEEN = {
            ".y.y..y.y.",
            ".yyyyyyyy.",
            "c.tkttkt.c",
            "cc.tttt.cc",
            "ccppppppcc",
            "cwpPppPpwc",
            ".cppppppc.",
            "..pPPPPp..",
            "..pPppPp..",
            ".pP.pp.Pp."};

        private static final String[] SPR_AMMO = {
            "..w.w.w.",
            ".wgwgwg.",
            "..T.T.T.",
            "..T.T.T.",
            "..T.T.T.",
            "..TTTTT.",
            ".rTrTrT.",
            "........"};
        private static final String[] SPR_BOW = {
            "..TT....",
            ".T..w...",
            "T....w..",
            "Tyggggww",
            "T....w..",
            ".T..w...",
            "..TT....",
            "........"};
        private static final String[] SPR_SHOP = {
            "...pppp...",
            "..pppppp..",
            ".PPPPPPPP.",
            "..tkttkt..",
            "..tttttt..",
            "..wwwwww..",
            ".ooooooTT.",
            ".ooyyyoTT.",
            "..oooooo..",
            "..kk..kk.."};

        private static final String[][] ITEM_SPR = {
            null, SPR_POTION, SPR_GOLD, SPR_WEAPON, SPR_ARMOR, SPR_KEY, SPR_CHEST, SPR_HEART,
            SPR_AMMO, SPR_BOW};
        private static final String[][] OFFER_SPR = {
            SPR_POTION, SPR_AMMO, SPR_BOW, SPR_ARMOR, SPR_WEAPON, SPR_HEART};

        // ----- enemigos: nombre, vida, ataque, exp, velocidad (acciones por turno) -----
        private static final String[] E_NAME = {
            "Rata", "Limo", "Murciélago", "Goblin", "Esqueleto", "Orco", "Rey Hueso",
            "Lobo", "Araña", "Hada", "Arquero élfico", "Ent", "Caballero élfico", "Reina Silvana"};
        private static final int[] E_HP = {12, 22, 11, 27, 38, 62, 200,
            36, 52, 24, 34, 170, 110, 330};
        private static final int[] E_ATK = {4, 5, 4, 8, 11, 15, 19,
            10, 12, 8, 13, 24, 19, 34};
        private static final int[] E_XP = {6, 9, 8, 14, 18, 30, 150,
            18, 20, 16, 26, 50, 40, 250};
        private static final float[] E_SPEED = {1f, 0.5f, 2f, 1f, 1f, 1f, 1f,
            1.5f, 1f, 2f, 1f, 0.5f, 1f, 1f};
        /** Probabilidad (%) de moverse al azar en vez de perseguir (vuelo errático). */
        private static final int[] E_ERRATIC = {0, 0, 35, 0, 0, 0, 0,
            0, 0, 45, 0, 0, 0, 0};
        /** Coraza: las flechas no le entran (solo cuerpo a cuerpo). */
        private static final boolean[] E_ARMORED = {false, false, false, false, false, false, false,
            false, false, false, false, true, true, false};
        private static final String[][] E_SPR = {
            SPR_RATA, SPR_LIMO, SPR_BAT, SPR_GOBLIN, SPR_SKEL, SPR_ORC, SPR_BOSS,
            SPR_WOLF, SPR_SPIDER, SPR_FAIRY, SPR_ARCHER, SPR_ENT, SPR_KNIGHT, SPR_QUEEN};

        // ----- equipo -----
        private static final String[] W_NAME = {
            "Daga", "Espada corta", "Espada", "Hacha de guerra", "Mandoble rúnico",
            "Hoja de mithril", "Espada lunar"};
        private static final int[] W_POW = {2, 4, 6, 9, 12, 15, 19};
        private static final String[] A_NAME = {
            "Chaleco de cuero", "Cota de malla", "Peto de hierro", "Coraza rúnica",
            "Malla de mithril", "Manto de corteza dorada"};
        private static final int[] A_POW = {1, 2, 3, 4, 5, 6};

        // Nivel de equipo segun la region: tier = base[region] + (piso dentro de la region) + azar,
        // limitado por cap[region]. La region I conserva exactamente los niveles de siempre.
        private static final int[] W_BASE = {0, 3}, W_CAP = {4, 6};
        private static final int[] A_BASE = {0, 2}, A_CAP = {3, 5};
        private static final int[] R_BASE = {0, 2}, R_CAP = {3, 5};
        private static final int[] W_PRICE = {90, 170, 270, 390, 540, 720, 950};
        private static final int[] A_PRICE = {90, 180, 280, 400, 540, 700};

        // ----- armas a distancia: nombre, dano base, alcance (casillas), precio -----
        private static final String[] R_NAME = {"Honda", "Arco corto", "Ballesta", "Arco largo",
            "Arco compuesto", "Arco élfico"};
        private static final int[] R_POW = {2, 3, 5, 7, 9, 12};
        private static final int[] R_RANGE = {4, 5, 6, 7, 7, 8};
        private static final int[] R_PRICE = {60, 120, 200, 300, 420, 560};

        // ----- temas de piso (se repiten ciclicamente si MAX_DEPTH > 10) -----
        private static final String[] REGION_NAME = {"Las Catacumbas", "El Bosque Élfico"};
        private static final String[] ROMAN = {"I", "II", "III", "IV", "V"};
        private static final String[] LV_NAME = {
            "Sótano húmedo", "Cuevas goblin", "Cripta olvidada",
            "Fortaleza orca", "Guarida del Rey Hueso",
            "Linde del bosque", "Sendero de las hadas", "Atalaya de los arqueros",
            "Corazón del bosque", "Trono de la Reina Silvana"};
        /** 0 = mazmorra de piedra, 1 = bosque (hierba, arbustos, arboles, luces de hada). */
        private static final int[] LV_STYLE = {0, 0, 0, 0, 0, 1, 1, 1, 1, 1};
        private static final int[] LV_FLOOR = {
            Color.rgb(66, 60, 74), Color.rgb(78, 62, 46), Color.rgb(58, 66, 84),
            Color.rgb(84, 54, 54), Color.rgb(62, 46, 82),
            Color.rgb(58, 96, 52), Color.rgb(52, 90, 72), Color.rgb(78, 98, 52),
            Color.rgb(40, 72, 50), Color.rgb(62, 82, 94)};
        private static final int[] LV_WALL = {
            Color.rgb(92, 82, 108), Color.rgb(118, 92, 62), Color.rgb(84, 100, 126),
            Color.rgb(130, 76, 70), Color.rgb(102, 66, 128),
            Color.rgb(42, 96, 50), Color.rgb(40, 96, 92), Color.rgb(58, 88, 44),
            Color.rgb(30, 70, 46), Color.rgb(96, 70, 130)};
        private static final int[][] LV_POOL = {
            {E_RATA, E_RATA, E_RATA, E_LIMO},
            {E_RATA, E_LIMO, E_BAT, E_GOBLIN, E_GOBLIN},
            {E_GOBLIN, E_BAT, E_SKEL, E_SKEL},
            {E_SKEL, E_GOBLIN, E_ORC, E_ORC},
            {E_ORC, E_SKEL, E_BAT, E_ORC},
            {E_WOLF, E_WOLF, E_SPIDER, E_FAIRY},
            {E_FAIRY, E_FAIRY, E_SPIDER, E_WOLF, E_KNIGHT},
            {E_KNIGHT, E_SPIDER, E_WOLF, E_FAIRY},
            {E_ENT, E_KNIGHT, E_SPIDER, E_WOLF, E_FAIRY},
            {E_KNIGHT, E_ENT, E_FAIRY, E_WOLF}};

        // =====================================================================
        //  ESTADO
        // =====================================================================
        private final Object lock = new Object();
        private Thread thread;
        private final SurfaceHolder holder;
        private volatile boolean running;
        private final Random random = new Random();
        private final float density;
        private final SharedPreferences prefs;
        private final RetroSfx sfx = new RetroSfx();
        private boolean soundOn = true;
        private final long[] sfxLast = new long[RetroSfx.COUNT];
        private int stepAlt;
        private RectF btnSound, btnSoundMenu;
        private int insL, insT, insR, insB;   // zona segura (muesca, barras del sistema)
        // estados alterados del heroe (turnos restantes)
        private int poison, poisonDmg, confused, rooted;
        private long lastAimMsgAt;
        private final ArrayList<Shot> shots = new ArrayList<Shot>();

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint px = new Paint();
        private final Paint bmpPaint = new Paint();
        private final Paint dimPaint = new Paint();
        private final RectF rect = new RectF();
        private final Path path = new Path();
        private ScaleGestureDetector scaleDetector;

        private int state = MENU;
        private long stateSince = 0;
        private int pendingState = -1;
        private long pendingAt = 0;
        private float time = 0f;

        private final int[][] map = new int[MAP_W][MAP_H];
        private final boolean[][] explored = new boolean[MAP_W][MAP_H];
        private final boolean[][] visible = new boolean[MAP_W][MAP_H];
        private final int[][] dist = new int[MAP_W][MAP_H];
        private final int[] queue = new int[MAP_W * MAP_H];
        private final int[] parent = new int[MAP_W * MAP_H];
        private final int[] pathX = new int[MAP_W * MAP_H];
        private final int[] pathY = new int[MAP_W * MAP_H];
        private int pathLen, pathIdx;
        private boolean autoWalking;
        private long nextAutoAt;

        private final ArrayList<Enemy> enemies = new ArrayList<Enemy>();
        private final ArrayList<Item> items = new ArrayList<Item>();
        private final ArrayList<Room> rooms = new ArrayList<Room>();
        private final ArrayList<FloatText> texts = new ArrayList<FloatText>();
        private final ArrayList<LogMsg> log = new ArrayList<LogMsg>();
        private Room bossRoom;

        // heroe
        private int playerX, playerY;
        private float pvx, pvy, pBumpX, pBumpY, pBumpT, pFlash;
        private boolean faceLeft;
        private int hp, maxHp, level, xp, gold, potions, keys;
        private int weaponPower, armorPower;
        private String weaponName = "", armorName = "";
        private int rangedPower, rangedRange, ammo, goldEarned;
        private String rangedName = "";
        private Shop shop;
        private boolean shopOpen;
        private String shopMsg = "";
        private int shopMsgColor = C_WHITE;
        private final RectF[] shopRects = new RectF[8];
        private int shopRectCount;
        private final RectF shopClose = new RectF();
        private float projT, projX0, projY0, projX1, projY1;
        private int kills, turns, depth, regenCount;
        private int lastScore, bestScore, bestDepth;
        private boolean newRecord;
        private long lastWallMsgAt;

        // camara
        private float camX, camY, zoom = 1f, shake;
        private boolean camFree;
        private int tile = 32, mapOx, mapOy;

        // aviso de piso
        private String bannerTitle = "", bannerSub = "", bannerExtra = "";
        private long bannerStart, bannerUntil;

        // tiles en cache
        private final Bitmap[] floorBmp = new Bitmap[4];
        private final Bitmap[] wallFaceBmp = new Bitmap[3];
        private Bitmap wallTopBmp, stairsBmp, lockedBmp, treeBmp, towerBmp;
        private int bmpTile = -1, bmpTheme = -1;
        private final int[] torchX = new int[96];
        private final int[] torchY = new int[96];
        private int torchCount;

        // layout
        private int viewW, viewH;
        private boolean portrait;
        private float hudH, panelH, vpL, vpT, vpR, vpB;
        private RectF btnPotion, btnWait, btnMap, btnPlay, btnRetry, btnMenu, btnFire;
        private final RectF[] dirBtns = new RectF[4];

        // entrada
        private int dpadPointer = -1, heldDir = -1, mapPointer = -1;
        private long nextRepeatAt;
        private float downX, downY, lastX, lastY;
        private boolean dragging, tapCancelled, showMap;
        private final long[] btnFlashUntil = new long[5];

        public PixelDungeonView(Context context) {
            super(context);
            density = context.getResources().getDisplayMetrics().density;
            prefs = context.getSharedPreferences("pixel_dungeon", Context.MODE_PRIVATE);
            bestScore = prefs.getInt("best_score", 0);
            bestDepth = prefs.getInt("best_depth", 0);
            soundOn = prefs.getBoolean("sound_on", true);
            sfx.setEnabled(soundOn);
            Thread synth = new Thread(new Runnable() {
                @Override
                public void run() {
                    sfx.prepare();
                }
            }, "sfx-synth");
            synth.setPriority(Thread.MIN_PRIORITY);
            synth.start();
            holder = getHolder();
            holder.addCallback(this);
            setFocusable(true);

            for (int i = 0; i < shopRects.length; i++) shopRects[i] = new RectF();
            px.setAntiAlias(false);
            bmpPaint.setFilterBitmap(false);
            paint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            ColorMatrix cm = new ColorMatrix(new float[]{
                0.42f, 0, 0, 0, 0,
                0, 0.42f, 0, 0, 0,
                0, 0, 0.56f, 0, 0,
                0, 0, 0, 1, 0});
            dimPaint.setColorFilter(new ColorMatrixColorFilter(cm));
            dimPaint.setFilterBitmap(false);

            scaleDetector = new ScaleGestureDetector(context,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override
                        public boolean onScale(ScaleGestureDetector d) {
                            zoom = clampf(zoom * d.getScaleFactor(), 0.6f, 2.4f);
                            return true;
                        }
                    });
        }

        /** Recibe el tamano de las barras del sistema y la muesca para no dibujar UI debajo. */
        @SuppressWarnings("deprecation")
        @Override
        public WindowInsets onApplyWindowInsets(WindowInsets insets) {
            int l = insets.getSystemWindowInsetLeft(), t = insets.getSystemWindowInsetTop();
            int r = insets.getSystemWindowInsetRight(), b = insets.getSystemWindowInsetBottom();
            if (Build.VERSION.SDK_INT >= 28) {
                DisplayCutout dc = insets.getDisplayCutout();
                if (dc != null) {
                    l = Math.max(l, dc.getSafeInsetLeft());
                    t = Math.max(t, dc.getSafeInsetTop());
                    r = Math.max(r, dc.getSafeInsetRight());
                    b = Math.max(b, dc.getSafeInsetBottom());
                }
            }
            synchronized (lock) {
                insL = l;
                insT = t;
                insR = r;
                insB = b;
                if (viewW > 0 && viewH > 0) layout();
            }
            return super.onApplyWindowInsets(insets);
        }

        public boolean isRunInProgress() {
            synchronized (lock) {
                return state == PLAYING;
            }
        }

        /** Libera el audio (se llama desde onDestroy de la actividad). */
        public void releaseAudio() {
            sfx.stop();
        }

        /** Cierra la tienda o el mapa si estan abiertos. Devuelve true si cerro algo. */
        public boolean closeOverlay() {
            synchronized (lock) {
                if (shopOpen) {
                    shopOpen = false;
                    return true;
                }
                if (showMap) {
                    showMap = false;
                    return true;
                }
                return false;
            }
        }

        // =====================================================================
        //  CICLO DE VIDA / BUCLE
        // =====================================================================
        @Override
        public void surfaceCreated(SurfaceHolder h) {
            synchronized (lock) {
                viewW = getWidth();
                viewH = getHeight();
                if (viewW > 0 && viewH > 0) layout();
            }
            sfx.start();
            running = true;
            thread = new Thread(this);
            thread.start();
        }

        @Override
        public void surfaceChanged(SurfaceHolder h, int format, int w, int he) {
            synchronized (lock) {
                viewW = w;
                viewH = he;
                layout();
            }
        }

        @Override
        public void surfaceDestroyed(SurfaceHolder h) {
            sfx.stop();
            running = false;
            if (thread != null) {
                try {
                    thread.join();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                thread = null;
            }
        }

        @Override
        public void run() {
            long last = System.nanoTime();
            while (running) {
                long start = System.nanoTime();
                float dt = Math.min(0.05f, (start - last) / 1000000000f);
                last = start;
                Canvas c = null;
                try {
                    if (holder.getSurface().isValid()) {
                        c = holder.lockCanvas();
                        if (c != null) {
                            synchronized (lock) {
                                update(dt);
                                drawGame(c);
                            }
                        }
                    }
                } catch (Exception ex) {
                    Log.e("PixelDungeon", "Error en el bucle de juego", ex);
                } finally {
                    if (c != null) {
                        try {
                            holder.unlockCanvasAndPost(c);
                        } catch (Exception ignored) {
                        }
                    }
                }
                long elapsed = (System.nanoTime() - start) / 1000000L;
                long sleep = FRAME_MS - elapsed;
                if (sleep > 2) {
                    try {
                        Thread.sleep(sleep);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }

        private float dp(float v) {
            return v * density;
        }

        private static float clampf(float v, float lo, float hi) {
            return v < lo ? lo : (v > hi ? hi : v);
        }

        private static int clampi(int v, int lo, int hi) {
            return v < lo ? lo : (v > hi ? hi : v);
        }

        private static int shade(int color, float f) {
            int r = Math.min(255, (int) (Color.red(color) * f));
            int g = Math.min(255, (int) (Color.green(color) * f));
            int b = Math.min(255, (int) (Color.blue(color) * f));
            return Color.rgb(r, g, b);
        }

        // =====================================================================
        //  LAYOUT RESPONSIVO
        // =====================================================================
        private void layout() {
            float w = viewW, h = viewH;
            portrait = h >= w;
            hudH = insT + dp(64);
            float cell = clampf(Math.min(w, h) * 0.16f, dp(48), dp(76));
            float m = dp(10);
            float dx0 = w - m - insR - cell * 3, dy0 = h - m - insB - cell * 3;
            dirBtns[0] = new RectF(dx0 + cell, dy0, dx0 + cell * 2, dy0 + cell);
            dirBtns[1] = new RectF(dx0 + cell, dy0 + cell * 2, dx0 + cell * 2, dy0 + cell * 3);
            dirBtns[2] = new RectF(dx0, dy0 + cell, dx0 + cell, dy0 + cell * 2);
            dirBtns[3] = new RectF(dx0 + cell * 2, dy0 + cell, dx0 + cell * 3, dy0 + cell * 2);

            float bw = cell * 1.5f, bh = cell * 0.88f, gap = dp(8);
            float ml = m + insL, mb = m + insB;
            btnFire = new RectF(ml, h - mb - bh, ml + bw, h - mb);
            btnPotion = new RectF(ml, h - mb - bh * 2 - gap, ml + bw, h - mb - bh - gap);
            btnWait = new RectF(ml, h - mb - bh * 3 - gap * 2, ml + bw, h - mb - bh * 2 - gap * 2);

            panelH = portrait ? cell * 3 + m * 2 + insB : 0;
            vpL = 0;
            vpR = w;
            vpT = hudH;
            vpB = h - panelH;
            btnMap = new RectF(vpR - insR - dp(72), vpT + dp(8), vpR - insR - dp(8), vpT + dp(42));
            btnSound = new RectF(btnMap.left - dp(8) - dp(40), btnMap.top, btnMap.left - dp(8), btnMap.bottom);
            btnSoundMenu = new RectF(w - insR - dp(52), insT + dp(12), w - insR - dp(12), insT + dp(52));

            float bwM = Math.min(w * 0.7f, dp(280)), bhM = dp(52);
            btnPlay = new RectF((w - bwM) / 2f, h * 0.60f, (w + bwM) / 2f, h * 0.60f + bhM);
            if (portrait) {
                float y = h * 0.68f;
                btnRetry = new RectF((w - bwM) / 2f, y, (w + bwM) / 2f, y + bhM);
                btnMenu = new RectF((w - bwM) / 2f, y + bhM + dp(12), (w + bwM) / 2f, y + bhM * 2 + dp(12));
            } else {
                float y = h - insB - dp(68);
                float half = Math.min(w * 0.4f, dp(240));
                btnRetry = new RectF(w / 2f - half - dp(8), y, w / 2f - dp(8), y + bhM);
                btnMenu = new RectF(w / 2f + dp(8), y, w / 2f + half + dp(8), y + bhM);
            }
        }

        // =====================================================================
        //  NUEVA PARTIDA / GENERACION DE PISOS
        // =====================================================================
        private void newGame() {
            hp = maxHp = 50;
            level = 1;
            xp = 0;
            gold = 0;
            potions = 2;
            keys = 0;
            weaponPower = 2;
            weaponName = "Daga oxidada";
            armorPower = 0;
            armorName = "Ninguna";
            rangedPower = 0;
            rangedRange = 0;
            rangedName = "Ninguna";
            ammo = 0;
            goldEarned = 0;
            shop = null;
            shopOpen = false;
            kills = 0;
            turns = 0;
            depth = 1;
            regenCount = 0;
            log.clear();
            zoom = 1f;
            showMap = false;
            heldDir = -1;
            state = PLAYING;
            stateSince = System.currentTimeMillis();
            pendingState = -1;
            snd(RetroSfx.START);
            generateLevel();
        }

        private int themeIndex() {
            return Math.max(0, depth - 1) % LV_NAME.length;
        }

        private boolean isBossLevel(int d) {
            return d % 5 == 0 || d >= MAX_DEPTH;
        }

        private int regionOf(int d) {
            return Math.max(0, d - 1) / 5;
        }

        /** Tipo de jefe de un piso: Rey Hueso en la region I, Reina Silvana en la II (se alternan). */
        private int bossTypeFor(int d) {
            return d % 10 == 0 ? E_QUEEN : E_BOSS;
        }

        private boolean isBossType(int t) {
            return t == E_BOSS || t == E_QUEEN;
        }

        private String bossTitle(int type) {
            return (type == E_QUEEN ? "la " : "el ") + E_NAME[type];
        }

        private String bossAcc(int type) {
            return (type == E_QUEEN ? "a la " : "al ") + E_NAME[type];
        }

        private String capFirst(String t) {
            return Character.toUpperCase(t.charAt(0)) + t.substring(1);
        }

        /** Las flechas no le hacen dano: ent, caballero y la reina cuando esta acorazada. */
        private boolean rangedImmune(Enemy e) {
            return E_ARMORED[e.type] || (e.type == E_QUEEN && e.mode == 0);
        }

        /** No se le puede golpear cuerpo a cuerpo: arquero en su torre y reina en el aire. */
        private boolean meleeImmune(Enemy e) {
            return e.type == E_ARCHER || (e.type == E_QUEEN && e.mode == 1);
        }

        /** Nivel de equipo de la region actual (ver W_BASE/W_CAP...). */
        private int tierOf(int[] base, int[] cap, int jitter) {
            int r = Math.min(regionOf(depth), base.length - 1);
            int k = Math.max(0, depth - 1) % 5;
            return clampi(base[r] + k + jitter, 0, cap[r]);
        }

        private void generateLevel() {
            boolean bossLevel = isBossLevel(depth);
            for (int tries = 0; tries < 20; tries++) {
                buildRooms();
                if (rooms.size() >= 6) break;
            }

            Room start = rooms.get(0);
            Room far = start;
            int bestD = -1;
            for (Room r : rooms) {
                int d = Math.abs(r.cx() - start.cx()) + Math.abs(r.cy() - start.cy());
                if (d > bestD) {
                    bestD = d;
                    far = r;
                }
            }
            bossRoom = far;
            playerX = start.cx();
            playerY = start.cy();
            pvx = playerX;
            pvy = playerY;

            if (bossLevel) {
                Enemy boss = spawnEnemy(bossTypeFor(depth), far.cx(), far.cy());
                boss.awake = false;
            } else {
                map[far.cx()][far.cy()] = T_STAIRS;
            }

            // tienda (en el piso 1 siempre, luego casi siempre; nunca en pisos de jefe)
            Room shopRoom = null;
            shop = null;
            shopOpen = false;
            if (!bossLevel && rooms.size() >= 4
                    && (depth % 5 == 1 || depth % 5 == 4 || random.nextInt(100) < 70)) {
                shopRoom = pickShopRoom(start, far);
                if (shopRoom != null) createShop(shopRoom);
            }

            // arboles (cobertura) y torres de arqueros en el bosque
            plantTrees(start);
            placeTowers(start, far, shopRoom, bossLevel);

            // enemigos
            for (Room r : rooms) {
                if (r == shopRoom) continue;
                if (r == start) continue;
                if (r == far && bossLevel) continue;
                int n = (random.nextInt(100) < 70 ? 1 : 0) + (random.nextInt(100) < 15 * depth ? 1 : 0);
                for (int k = 0; k < n; k++) {
                    int[] p = freeTile(r);
                    if (p == null) continue;
                    int type = pickType();
                    spawnEnemy(type, p[0], p[1]);
                    if (type == E_WOLF) {            // los lobos cazan en manada
                        int extra = random.nextInt(2);
                        for (int q = 0; q < extra; q++) {
                            int[] p2 = freeTile(r);
                            if (p2 != null) spawnEnemy(E_WOLF, p2[0], p2[1]);
                        }
                    }
                }
            }

            // objetos
            int potionCount = 1 + depth / 2 + random.nextInt(2);
            for (int i = 0; i < potionCount; i++) placeItem(randomRoom(), I_POTION, 0, null);
            int goldPiles = 4 + random.nextInt(3);
            for (int i = 0; i < goldPiles; i++) {
                placeItem(randomRoom(), I_GOLD, 5 + random.nextInt(9) + depth * 4, null);
            }
            if (random.nextInt(100) < 45) {
                int t = tierOf(W_BASE, W_CAP, random.nextInt(3) - 1);
                placeItem(randomRoom(), I_WEAPON, W_POW[t], W_NAME[t]);
            }
            if (random.nextInt(100) < 35) {
                int t = tierOf(A_BASE, A_CAP, random.nextInt(2));
                placeItem(randomRoom(), I_ARMOR, A_POW[t], A_NAME[t]);
            }
            if (depth >= 2 && random.nextInt(100) < 20) placeItem(randomRoom(), I_HEART, 10, null);
            // municion: en la region del bosque hace falta (arqueros, reina en el aire)
            int ammoChance = regionOf(depth) >= 1 ? 100 : 60;
            if (random.nextInt(100) < ammoChance) placeItem(randomRoom(), I_AMMO, 4 + random.nextInt(3), null);
            if (regionOf(depth) >= 1 && random.nextInt(100) < 50) placeItem(randomRoom(), I_AMMO, 4 + random.nextInt(3), null);
            if (bossLevel && regionOf(depth) >= 1) {
                placeItem(randomRoom(), I_AMMO, 6, null);
                placeItem(randomRoom(), I_AMMO, 6, null);
            }
            if (depth >= 2 && random.nextInt(100) < 15) {
                int t = tierOf(R_BASE, R_CAP, random.nextInt(2) - 1);
                placeItem(randomRoom(), I_RANGED, t, R_NAME[t]);
            }
            if (depth >= 2 && random.nextInt(100) < 70 && makeVault()) {
                placeItem(randomRoom(), I_KEY, 0, null);
            }

            texts.clear();
            shots.clear();
            poison = 0;
            confused = 0;
            rooted = 0;
            autoWalking = false;
            heldDir = -1;
            dpadPointer = -1;
            showMap = false;
            projT = 0f;
            computeFov();

            long now = System.currentTimeMillis();
            camX = playerX + 0.5f;
            camY = playerY + 0.5f;
            camFree = false;
            bannerTitle = "PISO " + depth + " / " + MAX_DEPTH;
            bannerSub = LV_NAME[themeIndex()];
            if (depth % 5 == 1) {
                int rg = regionOf(depth);
                bannerExtra = "REGIÓN " + ROMAN[Math.min(rg, ROMAN.length - 1)] + ": "
                        + REGION_NAME[Math.min(rg, REGION_NAME.length - 1)];
                if (depth > 1) snd(RetroSfx.CHIME);
            } else {
                bannerExtra = "";
            }
            bannerStart = now;
            bannerUntil = now + 2800;
            say(bossLevel ? (bossTypeFor(depth) == E_QUEEN ? "El bosque calla... la Reina te espera"
                    : "Sientes una presencia maligna...") : "Encuentra la escalera", C_YELLOW);
        }

        private void buildRooms() {
            for (int x = 0; x < MAP_W; x++) {
                for (int y = 0; y < MAP_H; y++) {
                    map[x][y] = T_WALL;
                    explored[x][y] = false;
                    visible[x][y] = false;
                }
            }
            enemies.clear();
            items.clear();
            rooms.clear();

            int target = 9 + random.nextInt(4);
            for (int i = 0; i < 200 && rooms.size() < target; i++) {
                int rw = 5 + random.nextInt(6);
                int rh = 4 + random.nextInt(5);
                int rx = 1 + random.nextInt(MAP_W - rw - 2);
                int ry = 1 + random.nextInt(MAP_H - rh - 2);
                Room room = new Room(rx, ry, rw, rh);
                boolean overlap = false;
                for (Room o : rooms) {
                    if (room.intersects(o, 2)) {
                        overlap = true;
                        break;
                    }
                }
                if (overlap) continue;
                carve(room);
                Room nearest = null;
                int bd = Integer.MAX_VALUE;
                for (Room o : rooms) {
                    int d = Math.abs(o.cx() - room.cx()) + Math.abs(o.cy() - room.cy());
                    if (d < bd) {
                        bd = d;
                        nearest = o;
                    }
                }
                if (nearest != null) connect(nearest, room);
                rooms.add(room);
            }
            // pasillos extra para crear circuitos
            int n = rooms.size();
            if (n >= 4) {
                for (int i = 0; i < 2; i++) {
                    Room a = rooms.get(random.nextInt(n));
                    Room b = rooms.get(random.nextInt(n));
                    if (a != b) connect(a, b);
                }
            }
        }

        private void carve(Room r) {
            for (int x = r.x; x < r.x + r.w; x++)
                for (int y = r.y; y < r.y + r.h; y++)
                    map[x][y] = T_FLOOR;
        }

        private void connect(Room a, Room b) {
            int x1 = a.cx(), y1 = a.cy(), x2 = b.cx(), y2 = b.cy();
            if (random.nextBoolean()) {
                carveH(x1, x2, y1);
                carveV(y1, y2, x2);
            } else {
                carveV(y1, y2, x1);
                carveH(x1, x2, y2);
            }
        }

        private void carveH(int x1, int x2, int y) {
            for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
                if (inside(x, y) && map[x][y] == T_WALL) map[x][y] = T_FLOOR;
        }

        private void carveV(int y1, int y2, int x) {
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++)
                if (inside(x, y) && map[x][y] == T_WALL) map[x][y] = T_FLOOR;
        }

        /** Camara del tesoro 3x3 pegada a una sala, cerrada con puerta con llave. */
        private boolean makeVault() {
            for (int attempt = 0; attempt < 40; attempt++) {
                Room r = rooms.get(random.nextInt(rooms.size()));
                int side = random.nextInt(4);
                int dx = DX[side], dy = DY[side];
                int doorX, doorY;
                if (dy != 0) {
                    doorX = r.cx();
                    doorY = dy < 0 ? r.y - 1 : r.y + r.h;
                } else {
                    doorY = r.cy();
                    doorX = dx < 0 ? r.x - 1 : r.x + r.w;
                }
                int cx = doorX + dx * 2, cy = doorY + dy * 2;
                if (cx - 2 < 1 || cx + 2 > MAP_W - 2 || cy - 2 < 1 || cy + 2 > MAP_H - 2) continue;
                boolean ok = true;
                for (int x = cx - 2; x <= cx + 2 && ok; x++) {
                    for (int y = cy - 2; y <= cy + 2; y++) {
                        if (map[x][y] != T_WALL) {
                            ok = false;
                            break;
                        }
                    }
                }
                if (!ok) continue;
                if (!inside(doorX - dx, doorY - dy) || map[doorX - dx][doorY - dy] != T_FLOOR) continue;
                for (int x = cx - 1; x <= cx + 1; x++)
                    for (int y = cy - 1; y <= cy + 1; y++)
                        map[x][y] = T_FLOOR;
                map[doorX][doorY] = T_LOCKED;
                Item chest = new Item();
                chest.x = cx;
                chest.y = cy;
                chest.type = I_CHEST;
                items.add(chest);
                return true;
            }
            return false;
        }

        private Room randomRoom() {
            int n = rooms.size();
            if (n <= 1) return rooms.get(0);
            return rooms.get(1 + random.nextInt(n - 1));
        }

        private int[] freeTile(Room r) {
            for (int i = 0; i < 30; i++) {
                int x = r.x + random.nextInt(r.w);
                int y = r.y + random.nextInt(r.h);
                if (!occupied(x, y)) return new int[]{x, y};
            }
            return null;
        }

        private boolean placeItem(Room r, int type, int power, String name) {
            int[] p = freeTile(r);
            if (p == null) return false;
            Item it = new Item();
            it.x = p[0];
            it.y = p[1];
            it.type = type;
            it.power = power;
            it.name = name;
            items.add(it);
            return true;
        }

        private int pickType() {
            int[] pool = LV_POOL[themeIndex()];
            return pool[random.nextInt(pool.length)];
        }

        private Enemy spawnEnemy(int type, int x, int y) {
            Enemy e = new Enemy();
            e.type = type;
            e.x = x;
            e.y = y;
            e.vx = x;
            e.vy = y;
            e.phase = random.nextFloat() * 6.28f;
            if (isBossType(type)) {
                int mult = Math.max(1, depth / 5);
                e.maxHp = E_HP[type] * mult;
                e.atk = E_ATK[type] + 4 * (mult - 1);
                e.xp = E_XP[type] * mult;
            } else {
                e.maxHp = Math.round(E_HP[type] * (1f + 0.10f * (depth - 1)));
                e.atk = E_ATK[type] + (depth - 1) / 2;
                e.xp = E_XP[type] + (depth - 1) * 2;
            }
            e.hp = e.maxHp;
            enemies.add(e);
            return e;
        }

        private boolean inside(int x, int y) {
            return x >= 0 && x < MAP_W && y >= 0 && y < MAP_H;
        }

        private boolean occupied(int x, int y) {
            if (map[x][y] != T_FLOOR) return true;
            if (x == playerX && y == playerY) return true;
            for (Enemy e : enemies) if (e.x == x && e.y == y) return true;
            for (Item i : items) if (i.x == x && i.y == y) return true;
            return false;
        }

        private Enemy enemyAt(int x, int y) {
            for (Enemy e : enemies) if (e.x == x && e.y == y) return e;
            return null;
        }

        private boolean enemyWalkable(int x, int y) {
            int t = map[x][y];
            return t == T_FLOOR || t == T_STAIRS;
        }

        // =====================================================================
        //  VISION Y BUSQUEDA DE CAMINOS
        // =====================================================================
        private boolean opaque(int x, int y) {
            int t = map[x][y];
            return t == T_WALL || t == T_LOCKED || t == T_TREE;
        }

        private void computeFov() {
            for (int x = 0; x < MAP_W; x++)
                for (int y = 0; y < MAP_H; y++)
                    visible[x][y] = false;
            int r = FOV_RADIUS;
            for (int dy = -r; dy <= r; dy++) {
                for (int dx = -r; dx <= r; dx++) {
                    if (dx * dx + dy * dy > r * r + r) continue;
                    int tx = playerX + dx, ty = playerY + dy;
                    if (!inside(tx, ty)) continue;
                    if (lineClear(playerX, playerY, tx, ty)) {
                        visible[tx][ty] = true;
                        explored[tx][ty] = true;
                    }
                }
            }
        }

        private boolean lineClear(int x0, int y0, int x1, int y1) {
            int dx = Math.abs(x1 - x0), dy = Math.abs(y1 - y0);
            int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1;
            int err = dx - dy;
            int x = x0, y = y0;
            while (true) {
                if (x == x1 && y == y1) return true;
                if (!(x == x0 && y == y0) && opaque(x, y)) return false;
                int e2 = 2 * err;
                if (e2 > -dy) {
                    err -= dy;
                    x += sx;
                }
                if (e2 < dx) {
                    err += dx;
                    y += sy;
                }
            }
        }

        private void computeDistMap() {
            for (int x = 0; x < MAP_W; x++)
                for (int y = 0; y < MAP_H; y++)
                    dist[x][y] = -1;
            int head = 0, tail = 0;
            queue[tail++] = playerX + playerY * MAP_W;
            dist[playerX][playerY] = 0;
            while (head < tail) {
                int cur = queue[head++];
                int cx = cur % MAP_W, cy = cur / MAP_W;
                int d = dist[cx][cy];
                if (d >= 26) continue;
                for (int k = 0; k < 4; k++) {
                    int nx = cx + DX[k], ny = cy + DY[k];
                    if (!inside(nx, ny) || dist[nx][ny] != -1 || !enemyWalkable(nx, ny)) continue;
                    dist[nx][ny] = d + 1;
                    queue[tail++] = nx + ny * MAP_W;
                }
            }
        }

        private int visibleEnemyCount() {
            int n = 0;
            for (Enemy e : enemies) if (visible[e.x][e.y]) n++;
            return n;
        }

        private void startAutoPath(int tx, int ty) {
            for (int i = 0; i < parent.length; i++) parent[i] = -1;
            int start = playerX + playerY * MAP_W;
            int target = tx + ty * MAP_W;
            int head = 0, tail = 0;
            queue[tail++] = start;
            parent[start] = start;
            while (head < tail && parent[target] == -1) {
                int cur = queue[head++];
                int cx = cur % MAP_W, cy = cur / MAP_W;
                for (int k = 0; k < 4; k++) {
                    int nx = cx + DX[k], ny = cy + DY[k];
                    if (!inside(nx, ny)) continue;
                    int ni = nx + ny * MAP_W;
                    if (parent[ni] != -1 || !explored[nx][ny]) continue;
                    boolean isTarget = nx == tx && ny == ty;
                    int t = map[nx][ny];
                    if (t == T_WALL || t == T_TREE) continue;
                    if (t == T_LOCKED && !isTarget) continue;
                    if (t == T_STAIRS && !isTarget) continue;
                    if (t == T_COUNTER && !isTarget) continue;
                    if (t == T_TOWER && !isTarget) continue;
                    if (!isTarget && visible[nx][ny] && enemyAt(nx, ny) != null) continue;
                    parent[ni] = cur;
                    queue[tail++] = ni;
                }
            }
            if (parent[target] == -1) {
                say("No hay camino hasta allí", C_GRAY);
                return;
            }
            int n = 0;
            int cur = target;
            while (cur != start) {
                pathX[n] = cur % MAP_W;
                pathY[n] = cur / MAP_W;
                n++;
                cur = parent[cur];
            }
            // invertir a orden de recorrido
            for (int i = 0; i < n / 2; i++) {
                int tx2 = pathX[i], ty2 = pathY[i];
                pathX[i] = pathX[n - 1 - i];
                pathY[i] = pathY[n - 1 - i];
                pathX[n - 1 - i] = tx2;
                pathY[n - 1 - i] = ty2;
            }
            pathLen = n;
            pathIdx = 0;
            autoWalking = true;
            nextAutoAt = 0;
        }

        private void handleAutoWalk(long now) {
            if (!autoWalking) return;
            if (heldDir >= 0 || pendingState >= 0 || confused > 0 || rooted > 0) {
                autoWalking = false;
                return;
            }
            for (Enemy en : enemies) {            // un arquero apunta: hay que reaccionar
                if (en.aim > 0 && (visible[en.x][en.y] || visible[en.aimX][en.aimY])) {
                    autoWalking = false;
                    return;
                }
            }
            if (now < nextAutoAt) return;
            if (pathIdx >= pathLen) {
                autoWalking = false;
                return;
            }
            int nx = pathX[pathIdx], ny = pathY[pathIdx];
            int dx = nx - playerX, dy = ny - playerY;
            if (Math.abs(dx) + Math.abs(dy) != 1) {
                autoWalking = false;
                return;
            }
            int hp0 = hp, seen0 = visibleEnemyCount(), depth0 = depth;
            boolean enemyThere = enemyAt(nx, ny) != null;
            boolean ok = tryMove(dx, dy);
            nextAutoAt = now + AUTO_STEP_MS;
            if (!ok || enemyThere || depth != depth0 || hp < hp0
                    || visibleEnemyCount() > seen0 || state != PLAYING) {
                autoWalking = false;
            } else {
                pathIdx++;
            }
        }

        // =====================================================================
        //  ACCIONES DEL JUGADOR
        // =====================================================================
        private int attackPower() {
            return 3 + level + weaponPower;
        }

        private int xpToNext() {
            return 35 + 25 * level;
        }

        private int regenInterval() {
            return Math.max(4, 10 - level / 2);
        }

        /** Devuelve true si se gasto un turno (o se cambio de piso). */
        private boolean tryMove(int dx, int dy) {
            if (state != PLAYING || pendingState >= 0) return false;
            if (confused > 0 && random.nextInt(100) < 40) {      // confuso: a veces va a donde no quiere
                int kk = random.nextInt(4);
                dx = DX[kk];
                dy = DY[kk];
                sndLimited(RetroSfx.CONFUSE, 900);
            }
            int nx = playerX + dx, ny = playerY + dy;
            if (!inside(nx, ny)) return false;
            camFree = false;
            if (dx != 0) faceLeft = dx < 0;
            Enemy target = enemyAt(nx, ny);
            if (target != null) {
                if (meleeImmune(target)) {
                    long nowM = System.currentTimeMillis();
                    if (nowM - lastWallMsgAt > 700) {
                        say(target.type == E_ARCHER ? "¡Está en lo alto de la torre! Solo a distancia"
                                : "¡Vuela demasiado alto! Dispárale", C_ORANGE);
                        lastWallMsgAt = nowM;
                    }
                    sndLimited(RetroSfx.ERROR, 600);
                    return false;
                }
                attackEnemy(target, dx, dy);
                endTurn();
                return true;
            }
            if (rooted > 0) {                                      // enraizado: perder el turno forcejeando
                say("¡Las raíces te sujetan! Forcejeas", C_ORANGE);
                sndLimited(RetroSfx.ROOT, 500);
                endTurn();
                return true;
            }
            int t = map[nx][ny];
            if (t == T_WALL || t == T_TREE || t == T_TOWER) {
                sndLimited(RetroSfx.WALL, 250);
                long now = System.currentTimeMillis();
                if (now - lastWallMsgAt > 900) {
                    say(t == T_TREE ? "Un árbol bloquea el camino" : "Una pared bloquea el camino", C_GRAY);
                    lastWallMsgAt = now;
                }
                return false;
            }
            if (t == T_COUNTER) {
                openShop();
                return false;
            }
            if (t == T_LOCKED) {
                if (keys > 0) {
                    keys--;
                    map[nx][ny] = T_FLOOR;
                    say("Abres la puerta con la llave", C_YELLOW);
                    snd(RetroSfx.UNLOCK);
                    computeFov();
                    endTurn();
                    return true;
                }
                long now = System.currentTimeMillis();
                if (now - lastWallMsgAt > 900) {
                    say("Cerrada con llave. Busca una llave", C_ORANGE);
                    sndLimited(RetroSfx.ERROR, 600);
                    lastWallMsgAt = now;
                }
                return false;
            }
            playerX = nx;
            playerY = ny;
            snd((stepAlt++ & 1) == 0 ? RetroSfx.STEP_A : RetroSfx.STEP_B);
            pickupAt(nx, ny);
            if (map[nx][ny] == T_STAIRS) {
                descend();
                return true;
            }
            endTurn();
            return true;
        }

        private void attackEnemy(Enemy e, int dx, int dy) {
            pBumpX = dx;
            pBumpY = dy;
            pBumpT = 1f;
            boolean sneak = !e.awake;
            boolean crit = random.nextInt(100) < 12;
            e.awake = true;
            int dmg = attackPower() + random.nextInt(3);
            if (sneak || crit) dmg *= 2;
            e.hp -= dmg;
            e.flash = 0.15f;
            floatText(e.x + 0.5f, e.y, (sneak || crit) ? dmg + "!" : "" + dmg,
                    (sneak || crit) ? C_ORANGE : C_WHITE);
            snd(sneak || crit ? RetroSfx.CRIT : RetroSfx.HIT);
            shake = Math.max(shake, (sneak || crit) ? dp(5) : dp(2));
            if (e.hp <= 0) {
                killEnemy(e);
            } else if (sneak) {
                say("¡Ataque sorpresa! " + E_NAME[e.type] + " -" + dmg, C_ORANGE);
            } else if (crit) {
                say("¡Golpe crítico! " + E_NAME[e.type] + " -" + dmg, C_ORANGE);
            } else {
                say(E_NAME[e.type] + " -" + dmg, C_WHITE);
            }
        }

        private void killEnemy(Enemy e) {
            enemies.remove(e);
            kills++;
            xp += e.xp;
            int g = 1 + random.nextInt(3) + depth;
            addGold(g);
            say(E_NAME[e.type] + " derrotado (+" + e.xp + " EXP)", C_GREEN);
            snd(RetroSfx.KILL, 70);
            floatText(e.x + 0.5f, e.y - 0.3f, "+" + g, C_YELLOW);
            if (e.type == E_ARCHER && map[e.x][e.y] == T_TOWER) {      // la torre cae
                map[e.x][e.y] = T_FLOOR;
                say("¡La torre se derrumba!", C_GRAY);
            }
            boolean hasItem = false;
            for (Item i : items) if (i.x == e.x && i.y == e.y) hasItem = true;
            int roll = random.nextInt(100);
            if (!hasItem && !isBossType(e.type) && roll < 16) {
                Item it = new Item();
                it.x = e.x;
                it.y = e.y;
                it.type = roll < 10 ? I_POTION : I_AMMO;
                it.power = 3 + random.nextInt(3);
                items.add(it);
            }
            while (xp >= xpToNext()) {
                xp -= xpToNext();
                level++;
                maxHp += 8;
                hp = Math.min(maxHp, hp + 8 + maxHp / 5);
                say("¡Nivel " + level + "! +8 vida máx.", C_CYAN);
                snd(RetroSfx.LEVELUP, 300);
                floatText(playerX + 0.5f, playerY - 0.4f, "NIVEL " + level, C_CYAN);
            }
            if (isBossType(e.type)) bossDefeated(e);
        }

        private void bossDefeated(Enemy b) {
            enemies.clear();
            if (depth >= MAX_DEPTH) {
                say("¡Has derrotado " + bossAcc(b.type) + "!", C_YELLOW);
                snd(RetroSfx.VICTORY, 450);
                finishRun(true);
                pendingState = VICTORY;
                pendingAt = System.currentTimeMillis() + 1400;
            } else {
                map[b.x][b.y] = T_STAIRS;
                say(regionOf(depth + 1) > regionOf(depth)
                        ? "Aparece una escalera... el bosque te espera" : "Aparece una escalera hacia abajo", C_YELLOW);
                snd(RetroSfx.UNLOCK, 300);
            }
        }

        private void usePotion() {
            if (state != PLAYING || pendingState >= 0) return;
            if (potions <= 0) {
                say("No tienes pociones", C_GRAY);
                sndLimited(RetroSfx.ERROR, 500);
                return;
            }
            boolean afflicted = poison > 0 || confused > 0 || rooted > 0;
            if (hp >= maxHp && !afflicted) {
                say("Ya tienes la vida completa", C_GRAY);
                sndLimited(RetroSfx.ERROR, 500);
                return;
            }
            potions--;
            int heal = Math.min(maxHp - hp, potionHeal());
            hp += heal;
            poison = 0;
            confused = 0;
            rooted = 0;
            say("Poción: +" + heal + " HP" + (afflicted ? " y te curas" : ""), C_GREEN);
            snd(RetroSfx.POTION);
            floatText(playerX + 0.5f, playerY, "+" + heal, C_GREEN);
            endTurn();
        }

        private void waitTurn() {
            if (state != PLAYING || pendingState >= 0) return;
            endTurn();
        }

        private void pickupAt(int x, int y) {
            for (int i = items.size() - 1; i >= 0; i--) {
                Item it = items.get(i);
                if (it.x != x || it.y != y) continue;
                items.remove(i);
                switch (it.type) {
                    case I_POTION:
                        potions++;
                        say("Recoges una poción", C_GREEN);
                        snd(RetroSfx.PICKUP);
                        break;
                    case I_GOLD:
                        addGold(it.power);
                        say("+" + it.power + " de oro", C_YELLOW);
                        snd(RetroSfx.COIN);
                        floatText(x + 0.5f, y, "+" + it.power, C_YELLOW);
                        break;
                    case I_WEAPON:
                        giveWeapon(it.name, it.power);
                        break;
                    case I_ARMOR:
                        giveArmor(it.name, it.power);
                        break;
                    case I_KEY:
                        keys++;
                        say("Recoges una llave", C_YELLOW);
                        snd(RetroSfx.PICKUP);
                        break;
                    case I_HEART:
                        maxHp += it.power;
                        hp = Math.min(maxHp, hp + it.power);
                        say("¡Corazón! +" + it.power + " vida máx.", C_RED);
                        snd(RetroSfx.HEART);
                        break;
                    case I_AMMO: {
                        int add = addAmmo(it.power);
                        say("+" + add + " de munición", C_CYAN);
                        snd(RetroSfx.AMMO);
                        break;
                    }
                    case I_RANGED:
                        giveRanged(it.power);
                        break;
                    case I_CHEST:
                        openChest();
                        break;
                    default:
                        break;
                }
            }
        }

        private void giveWeapon(String name, int pow) {
            if (pow > weaponPower) {
                weaponPower = pow;
                weaponName = name;
                say("Empuñas: " + name + " (+" + pow + " ATQ)", C_CYAN);
                snd(RetroSfx.EQUIP);
            } else {
                addGold(8);
                say(name + " es peor: +8 de oro", C_GRAY);
                snd(RetroSfx.COIN);
            }
        }

        private void giveArmor(String name, int pow) {
            if (pow > armorPower) {
                armorPower = pow;
                armorName = name;
                say("Te equipas: " + name + " (+" + pow + " DEF)", C_CYAN);
                snd(RetroSfx.EQUIP);
            } else {
                addGold(8);
                say(name + " es peor: +8 de oro", C_GRAY);
                snd(RetroSfx.COIN);
            }
        }

        private void openChest() {
            potions += 2;
            int g = 40 + depth * 12;
            addGold(g);
            say("¡Cofre! 2 pociones y " + g + " de oro", C_YELLOW);
            snd(RetroSfx.CHEST);
            int roll = random.nextInt(3);
            if (roll == 0) {
                int t = tierOf(W_BASE, W_CAP, 1 + random.nextInt(2));
                giveWeapon(W_NAME[t], W_POW[t]);
            } else if (roll == 1) {
                int t = tierOf(A_BASE, A_CAP, random.nextInt(2));
                giveArmor(A_NAME[t], A_POW[t]);
            } else {
                int t = tierOf(R_BASE, R_CAP, random.nextInt(2));
                giveRanged(t);
                int add = addAmmo(8);
                say("+" + add + " de munición", C_CYAN);
            }
        }

        private void descend() {
            depth++;
            snd(RetroSfx.STAIRS);
            hp = Math.min(maxHp, hp + maxHp / 4);
            generateLevel();
        }

        private void endTurn() {
            turns++;
            computeFov();
            computeDistMap();
            enemyTurn();
            if (hp > 0 && poison > 0 && pendingState < 0) {
                poison--;
                hp -= poisonDmg;
                pFlash = Math.max(pFlash, 0.08f);
                floatText(playerX + 0.5f, playerY, "-" + poisonDmg, C_GREEN);
                sndLimited(RetroSfx.POISON, 700);
                if (hp <= 0) {
                    hp = 0;
                    say("El veneno acaba contigo", C_GREEN);
                    finishRun(false);
                    snd(RetroSfx.DEATH, 120);
                    pendingState = DEAD;
                    pendingAt = System.currentTimeMillis() + 900;
                } else if (poison == 0) {
                    say("El veneno se disipa", C_GRAY);
                }
            }
            if (confused > 0) confused--;
            if (rooted > 0) rooted--;
            if (hp > 0 && hp < maxHp && poison == 0) {
                regenCount++;
                if (regenCount >= regenInterval()) {
                    regenCount = 0;
                    hp++;
                }
            }
        }

        // =====================================================================
        //  BOSQUE: ARBOLES Y TORRES
        // =====================================================================
        private int walkableCount() {
            int n = 0;
            for (int x = 0; x < MAP_W; x++)
                for (int y = 0; y < MAP_H; y++)
                    if (map[x][y] == T_FLOOR || map[x][y] == T_STAIRS) n++;
            return n;
        }

        /** Casillas transitables alcanzables desde el heroe (no pasa por puertas ni mostrador). */
        private int reachableCount() {
            for (int x = 0; x < MAP_W; x++)
                for (int y = 0; y < MAP_H; y++)
                    dist[x][y] = -1;
            int head = 0, tail = 0, n = 0;
            queue[tail++] = playerX + playerY * MAP_W;
            dist[playerX][playerY] = 0;
            while (head < tail) {
                int cur = queue[head++];
                n++;
                int cx = cur % MAP_W, cy = cur / MAP_W;
                for (int k = 0; k < 4; k++) {
                    int nx = cx + DX[k], ny = cy + DY[k];
                    if (!inside(nx, ny) || dist[nx][ny] != -1 || !enemyWalkable(nx, ny)) continue;
                    dist[nx][ny] = 1;
                    queue[tail++] = nx + ny * MAP_W;
                }
            }
            return n;
        }

        /** Convierte una casilla de suelo en obstaculo solo si no aisla ninguna zona del piso. */
        private boolean placeBlocker(int x, int y, int type) {
            if (map[x][y] != T_FLOOR || (x == playerX && y == playerY)) return false;
            int before = walkableCount();
            map[x][y] = type;
            if (reachableCount() == before - 1) return true;
            map[x][y] = T_FLOOR;
            return false;
        }

        /** Arboles sueltos dentro de las salas: cobertura contra las flechas. */
        private void plantTrees(Room start) {
            if (LV_STYLE[themeIndex()] != 1) return;
            for (Room r : rooms) {
                if (r == start || r.w < 5 || r.h < 4) continue;
                int want = 1 + random.nextInt(4);
                for (int k = 0; k < want; k++) {
                    for (int attempt = 0; attempt < 8; attempt++) {
                        int x = r.x + 1 + random.nextInt(r.w - 2);
                        int y = r.y + 1 + random.nextInt(r.h - 2);
                        if (Math.abs(x - r.cx()) + Math.abs(y - r.cy()) <= 1) continue;
                        if (placeBlocker(x, y, T_TREE)) break;
                    }
                }
            }
        }

        /** Torres con arquero (solo region del bosque): uno o varios por piso. */
        private void placeTowers(Room start, Room far, Room shopRoom, boolean bossLevel) {
            if (regionOf(depth) < 1) return;
            int n = TOWERS_BY_K[Math.max(0, depth - 1) % 5];
            for (int i = 0; i < n; i++) {
                for (int attempt = 0; attempt < 40; attempt++) {
                    Room r = rooms.get(random.nextInt(rooms.size()));
                    if (r == start || r == shopRoom || (r == far && bossLevel)) continue;
                    int x = r.x + 1 + random.nextInt(Math.max(1, r.w - 2));
                    int y = r.y + 1 + random.nextInt(Math.max(1, r.h - 2));
                    if (map[x][y] != T_FLOOR || (x == r.cx() && y == r.cy())) continue;
                    if (Math.abs(x - playerX) + Math.abs(y - playerY) < 8) continue;
                    if (!placeBlocker(x, y, T_TOWER)) continue;
                    Enemy a = spawnEnemy(E_ARCHER, x, y);
                    a.awake = true;
                    break;
                }
            }
        }

        // =====================================================================
        //  TIENDA Y ARMAS A DISTANCIA
        // =====================================================================
        private int potionHeal() {
            return Math.max(20, maxHp * 45 / 100);
        }

        private void addGold(int n) {
            gold += n;
            goldEarned += n;
        }

        private int addAmmo(int n) {
            int add = Math.max(0, Math.min(n, AMMO_MAX - ammo));
            ammo += add;
            return add;
        }

        private void giveRanged(int tier) {
            if (R_POW[tier] > rangedPower) {
                rangedPower = R_POW[tier];
                rangedRange = R_RANGE[tier];
                rangedName = R_NAME[tier];
                say("Equipas: " + rangedName + " (alcance " + rangedRange + ")", C_CYAN);
                snd(RetroSfx.EQUIP);
            } else {
                addGold(8);
                say(R_NAME[tier] + " es peor: +8 de oro", C_GRAY);
                snd(RetroSfx.COIN);
            }
        }

        private boolean canShoot(Enemy e) {
            if (rangedPower <= 0 || ammo <= 0) return false;
            if (!visible[e.x][e.y] || rangedImmune(e)) return false;
            int dx = e.x - playerX, dy = e.y - playerY;
            if (dx * dx + dy * dy > rangedRange * rangedRange) return false;
            return lineClear(playerX, playerY, e.x, e.y);
        }

        /** Dispara al enemigo visible mas cercano (prefiere los despiertos). */
        private void fireNearest() {
            if (state != PLAYING || pendingState >= 0) return;
            if (rangedPower <= 0) {
                say("No tienes arma a distancia", C_GRAY);
                sndLimited(RetroSfx.ERROR, 500);
                return;
            }
            if (ammo <= 0) {
                say("Sin munición", C_ORANGE);
                sndLimited(RetroSfx.ERROR, 500);
                return;
            }
            Enemy best = null;
            int bd = Integer.MAX_VALUE;
            boolean armoredSeen = false;
            for (Enemy e : enemies) {
                if (visible[e.x][e.y] && rangedImmune(e)) armoredSeen = true;
                if (!canShoot(e)) continue;
                int dx = e.x - playerX, dy = e.y - playerY;
                int d = dx * dx + dy * dy + (e.awake ? 0 : 1000);
                if (d < bd) {
                    bd = d;
                    best = e;
                }
            }
            if (best == null) {
                if (armoredSeen) snd(RetroSfx.CLANG);
                say(armoredSeen ? "¡Su coraza desvía las flechas! Ataca cuerpo a cuerpo"
                        : "Ningún enemigo a tiro", C_GRAY);
                sndLimited(RetroSfx.ERROR, 500);
                return;
            }
            fireAt(best);
        }

        private void fireAt(Enemy e) {
            ammo--;
            camFree = false;
            if (e.x != playerX) faceLeft = e.x < playerX;
            projX0 = playerX + 0.5f;
            projY0 = playerY + 0.5f;
            projX1 = e.x + 0.5f;
            projY1 = e.y + 0.5f;
            projT = PROJ_TIME;
            snd(RetroSfx.SHOOT);
            snd(RetroSfx.IMPACT, (int) (PROJ_TIME * 1000f));
            boolean sneak = !e.awake;
            boolean crit = random.nextInt(100) < 12;
            e.awake = true;
            int dmg = rangedPower + level / 3 + random.nextInt(3);
            if (sneak || crit) dmg *= 2;
            e.hp -= dmg;
            e.flash = 0.15f;
            floatText(e.x + 0.5f, e.y, (sneak || crit) ? dmg + "!" : "" + dmg,
                    (sneak || crit) ? C_ORANGE : C_CYAN);
            // a veces la municion se puede recuperar
            if (random.nextInt(100) < 10) dropAmmoAt(e.x, e.y);
            if (e.hp <= 0) {
                killEnemy(e);
            } else if (sneak) {
                say("¡Disparo sorpresa! " + E_NAME[e.type] + " -" + dmg, C_ORANGE);
            } else if (crit) {
                say("¡Disparo crítico! " + E_NAME[e.type] + " -" + dmg, C_ORANGE);
            } else {
                say("Disparas: " + E_NAME[e.type] + " -" + dmg, C_CYAN);
            }
            endTurn();
        }

        private void dropAmmoAt(int x, int y) {
            if (map[x][y] != T_FLOOR) return;
            for (Item i : items) {
                if (i.x == x && i.y == y) {
                    if (i.type == I_AMMO) i.power++;
                    return;
                }
            }
            Item it = new Item();
            it.x = x;
            it.y = y;
            it.type = I_AMMO;
            it.power = 1;
            items.add(it);
        }

        private Room pickShopRoom(Room start, Room far) {
            ArrayList<Room> cand = new ArrayList<Room>();
            for (Room r : rooms) if (r != start && r != far) cand.add(r);
            if (cand.isEmpty()) return null;
            return cand.get(random.nextInt(cand.size()));
        }

        private void addOffer(Shop s, int kind, String name, int price, int stock, int power, int range) {
            Offer o = new Offer();
            o.kind = kind;
            o.name = name;
            o.price = price;
            o.stock = stock;
            o.power = power;
            o.range = range;
            s.offers.add(o);
        }

        private void createShop(Room r) {
            Shop s = new Shop();
            s.x = r.cx();
            s.y = r.cy();
            map[s.x][s.y] = T_COUNTER;
            addOffer(s, O_POTION, "Poción", 35 + depth * 12, 2 + random.nextInt(2), 0, 0);
            addOffer(s, O_AMMO, "Munición x5", 30, 1 + random.nextInt(2) + regionOf(depth), 5, 0);
            int rt = tierOf(R_BASE, R_CAP, random.nextInt(2));
            addOffer(s, O_RANGED, R_NAME[rt], R_PRICE[rt], 1, R_POW[rt], R_RANGE[rt]);
            int at = tierOf(A_BASE, A_CAP, random.nextInt(2));
            addOffer(s, O_ARMOR, A_NAME[at], A_PRICE[at], 1, A_POW[at], 0);
            int wt = Math.max(1, tierOf(W_BASE, W_CAP, 1 + random.nextInt(2)));
            addOffer(s, O_WEAPON, W_NAME[wt], W_PRICE[wt], 1, W_POW[wt], 0);
            if (depth >= 2 && random.nextInt(100) < 60) addOffer(s, O_HEART, "Corazón", 300, 1, 10, 0);
            shop = s;
        }

        private void openShop() {
            if (shop == null) return;
            shopOpen = true;
            snd(RetroSfx.SHOP_OPEN);
            shopRectCount = 0;
            heldDir = -1;
            dpadPointer = -1;
            mapPointer = -1;
            autoWalking = false;
            shopMsg = "Toca un objeto para comprarlo";
            shopMsgColor = C_GRAY;
        }

        private void shopFail(String msg, int color) {
            shopMsg = msg;
            shopMsgColor = color;
            if (color != C_GREEN) snd(RetroSfx.ERROR);
        }

        private void buy(int i) {
            if (shop == null || i < 0 || i >= shop.offers.size()) return;
            Offer o = shop.offers.get(i);
            if (o.stock <= 0) {
                shopFail("Agotado", C_GRAY);
                return;
            }
            if (gold < o.price) {
                shopFail("No tienes suficiente oro", C_RED);
                return;
            }
            switch (o.kind) {
                case O_POTION:
                    potions++;
                    break;
                case O_AMMO:
                    if (ammo >= AMMO_MAX) {
                        shopFail("No te cabe más munición", C_ORANGE);
                        return;
                    }
                    addAmmo(5);
                    break;
                case O_RANGED:
                    if (o.power <= rangedPower) {
                        shopFail("Ya tienes un arma mejor", C_ORANGE);
                        return;
                    }
                    rangedPower = o.power;
                    rangedRange = o.range;
                    rangedName = o.name;
                    break;
                case O_ARMOR:
                    if (o.power <= armorPower) {
                        shopFail("Tu armadura ya es mejor", C_ORANGE);
                        return;
                    }
                    armorPower = o.power;
                    armorName = o.name;
                    break;
                case O_WEAPON:
                    if (o.power <= weaponPower) {
                        shopFail("Tu arma ya es mejor", C_ORANGE);
                        return;
                    }
                    weaponPower = o.power;
                    weaponName = o.name;
                    break;
                case O_HEART:
                    maxHp += o.power;
                    hp = Math.min(maxHp, hp + o.power);
                    break;
                default:
                    return;
            }
            gold -= o.price;
            o.stock--;
            shopFail("Compraste: " + o.name, C_GREEN);
            snd(RetroSfx.BUY);
            say("Compras " + o.name + " (-" + o.price + " oro)", C_YELLOW);
        }

        private void shopTouch(float x, float y) {
            if (shopClose.contains(x, y) || y < vpT) {
                shopOpen = false;
                snd(RetroSfx.CLICK);
                return;
            }
            for (int i = 0; i < shopRectCount; i++) {
                if (shopRects[i].contains(x, y)) {
                    buy(i);
                    return;
                }
            }
        }

        private String offerDesc(Offer o) {
            switch (o.kind) {
                case O_POTION:
                    return "Cura " + potionHeal() + " HP";
                case O_AMMO:
                    return "+5 de munición (llevas " + ammo + "/" + AMMO_MAX + ")";
                case O_RANGED:
                    return "Daño " + (o.power + level / 3) + " · alcance " + o.range
                            + (rangedPower > 0 ? " (tienes " + (rangedPower + level / 3) + ")" : "");
                case O_ARMOR:
                    return "DEF +" + o.power + " (tienes +" + armorPower + ")";
                case O_WEAPON:
                    return "ATQ +" + o.power + " (tienes +" + weaponPower + ")";
                case O_HEART:
                    return "+" + o.power + " vida máxima";
                default:
                    return "";
            }
        }

        // =====================================================================
        //  IA ENEMIGA
        // =====================================================================
        private void enemyTurn() {
            if (enemies.isEmpty()) return;
            Enemy[] snapshot = enemies.toArray(new Enemy[0]);
            for (Enemy e : snapshot) {
                if (pendingState >= 0 || state != PLAYING) break;
                if (!enemies.contains(e)) continue;
                e.energy += E_SPEED[e.type];
                while (e.energy >= 1f && pendingState < 0) {
                    e.energy -= 1f;
                    enemyAct(e);
                }
            }
        }

        private void enemyAct(Enemy e) {
            int d = Math.abs(e.x - playerX) + Math.abs(e.y - playerY);
            if (!e.awake) {
                if (visible[e.x][e.y] && d <= 6) {
                    int chance = d <= 2 ? 40 : 15;
                    if (random.nextInt(100) < chance) {
                        e.awake = true;
                        if (isBossType(e.type)) {
                            say("¡" + capFirst(bossTitle(e.type)) + " despierta!", C_RED);
                            snd(RetroSfx.BOSS_WAKE);
                        } else if (e.type == E_WOLF) {
                            say("¡Un lobo aúlla! La manada te caza", C_RED);
                            snd(RetroSfx.HOWL);
                            for (Enemy o : enemies) {
                                if (o.type == E_WOLF && !o.awake
                                        && Math.abs(o.x - e.x) + Math.abs(o.y - e.y) <= 8) o.awake = true;
                            }
                        } else {
                            sndLimited(RetroSfx.ALERT, 400);
                        }
                    }
                }
                return;
            }
            if (e.type == E_ARCHER) {
                archerAct(e);
                return;
            }
            if (e.type == E_QUEEN) {
                queenAct(e, d);
                return;
            }
            if (e.type == E_BOSS) {
                e.counter++;
                if (e.counter % 8 == 0 && countType(E_SKEL) < 3
                        && summonAround(e, E_SKEL, "un esqueleto")) return;
            }
            int erratic = E_ERRATIC[e.type];
            if (erratic > 0 && random.nextInt(100) < erratic) {
                int k = random.nextInt(4);
                int nx = e.x + DX[k], ny = e.y + DY[k];
                if (inside(nx, ny) && enemyWalkable(nx, ny) && enemyAt(nx, ny) == null
                        && !(nx == playerX && ny == playerY)) {
                    e.x = nx;
                    e.y = ny;
                }
                return;
            }
            if (d == 1) {
                enemyAttack(e);
                return;
            }
            moveEnemyToward(e);
        }

        private int countType(int type) {
            int n = 0;
            for (Enemy e : enemies) if (e.type == type) n++;
            return n;
        }

        private boolean summonAround(Enemy boss, int type, String what) {
            int start = random.nextInt(4);
            for (int i = 0; i < 4; i++) {
                int k = (start + i) & 3;
                int nx = boss.x + DX[k], ny = boss.y + DY[k];
                if (inside(nx, ny) && map[nx][ny] == T_FLOOR && !occupied(nx, ny)) {
                    Enemy m = spawnEnemy(type, nx, ny);
                    m.awake = true;
                    say("¡" + capFirst(bossTitle(boss.type)) + " invoca " + what + "!", C_RED);
                    snd(RetroSfx.SUMMON);
                    return true;
                }
            }
            return false;
        }

        private void moveEnemyToward(Enemy e) {
            int here = dist[e.x][e.y];
            if (here < 0) return;
            int bestX = -1, bestY = -1, bestD = here;
            int start = random.nextInt(4);
            for (int i = 0; i < 4; i++) {
                int k = (start + i) & 3;
                int nx = e.x + DX[k], ny = e.y + DY[k];
                if (!inside(nx, ny) || dist[nx][ny] < 0) continue;
                if (nx == playerX && ny == playerY) continue;
                if (enemyAt(nx, ny) != null) continue;
                if (dist[nx][ny] < bestD) {
                    bestD = dist[nx][ny];
                    bestX = nx;
                    bestY = ny;
                }
            }
            if (bestX >= 0) {
                e.x = bestX;
                e.y = bestY;
            }
        }

        private void enemyAttack(Enemy e) {
            e.bumpX = Integer.compare(playerX, e.x);
            e.bumpY = Integer.compare(playerY, e.y);
            e.bumpT = 1f;
            if (random.nextInt(100) < 12) {
                floatText(playerX + 0.5f, playerY, "Esquivas", C_GRAY);
                snd(RetroSfx.DODGE);
                say(E_NAME[e.type] + " falla", C_GRAY);
                return;
            }
            int dmg = Math.max(1, e.atk + random.nextInt(3) - 1 - armorPower);
            hurtPlayer(dmg, E_NAME[e.type], "te golpea");
            if (hp > 0) applyHitEffect(e);
        }

        /** Dano al heroe (ya descontada la armadura) y comprobacion de muerte. */
        private void hurtPlayer(int dmg, String who, String verb) {
            hp -= dmg;
            pFlash = 0.18f;
            shake = Math.max(shake, dp(4));
            floatText(playerX + 0.5f, playerY, "-" + dmg, C_RED);
            say(who + " " + verb + " -" + dmg, C_RED);
            snd(RetroSfx.HURT);
            autoWalking = false;
            if (hp <= 0) {
                hp = 0;
                finishRun(false);
                snd(RetroSfx.DEATH, 120);
                pendingState = DEAD;
                pendingAt = System.currentTimeMillis() + 900;
            }
        }

        /** Efectos especiales de algunos enemigos al golpear. */
        private void applyHitEffect(Enemy e) {
            if (e.type == E_SPIDER && random.nextInt(100) < 60) {
                poison = Math.max(poison, 6);
                poisonDmg = 1 + depth / 5;
                say("¡Veneno! Una poción lo cura", C_GREEN);
                snd(RetroSfx.POISON, 80);
            } else if (e.type == E_FAIRY && random.nextInt(100) < 50) {
                confused = Math.max(confused, 6);
                say("¡Polvo de hada! Estás confuso", C_CYAN);
                snd(RetroSfx.CONFUSE, 80);
            } else if (e.type == E_ENT && random.nextInt(100) < 35) {
                rooted = Math.max(rooted, 3);
                say("¡Raíces te atrapan!", C_ORANGE);
                snd(RetroSfx.ROOT, 80);
            }
        }

        /**
         * Arquero en su torre: apunta (marca roja en la casilla donde estas) y en su siguiente
         * turno dispara a ESA casilla; si sigues viendolo, vuelve a apuntar de inmediato.
         * Moverse cada turno o ponerse tras un arbol/pared lo anula; quedarse quieto a su
         * vista cuesta un flechazo por turno. Solo se le puede danar a distancia.
         */
        private void archerAct(Enemy e) {
            if (e.aim > 0) {
                e.aim = 0;
                fireEnemyShot(e, e.aimX, e.aimY, Color.rgb(170, 230, 120), RetroSfx.TWANG, "te dispara");
                if (pendingState >= 0) return;
            }
            int dx = playerX - e.x, dy = playerY - e.y;
            if (dx * dx + dy * dy <= ARCHER_RANGE * ARCHER_RANGE && visible[e.x][e.y]
                    && lineClear(e.x, e.y, playerX, playerY)) {
                startAim(e);
            }
        }

        private void startAim(Enemy e) {
            e.aim = 1;
            e.aimX = playerX;
            e.aimY = playerY;
            sndLimited(RetroSfx.AIM, 350);
            long now = System.currentTimeMillis();
            if (now - lastAimMsgAt > 1800) {
                say("¡" + capFirst(E_NAME[e.type].toLowerCase()) + " te apunta! Muévete", C_ORANGE);
                lastAimMsgAt = now;
            }
        }

        private void fireEnemyShot(Enemy e, int tx, int ty, int color, int sound, String verb) {
            Shot sh = new Shot();
            sh.x0 = e.x + 0.5f;
            sh.y0 = e.y + 0.5f;
            sh.x1 = tx + 0.5f;
            sh.y1 = ty + 0.5f;
            sh.dur = 0.2f;
            sh.t = sh.dur;
            sh.color = color;
            shots.add(sh);
            if (shots.size() > 12) shots.remove(0);
            snd(sound);
            if (tx == playerX && ty == playerY) {
                if (random.nextInt(100) < 10) {
                    floatText(playerX + 0.5f, playerY, "Esquivas", C_GRAY);
                    snd(RetroSfx.DODGE, 120);
                    say(E_NAME[e.type] + " falla", C_GRAY);
                } else {
                    int dmg = Math.max(1, e.atk + random.nextInt(3) - 1 - armorPower);
                    hurtPlayer(dmg, E_NAME[e.type], verb);
                }
            } else {
                snd(RetroSfx.THUD, 160);
                say("¡Esquivaste el disparo!", C_GREEN);
            }
        }

        /**
         * Reina Silvana. Alterna cada QUEEN_PHASE acciones entre:
         *  - EN TIERRA (mode 0): acorazada (inmune a flechas), persigue y golpea.
         *  - EN EL AIRE (mode 1): inmune al cuerpo a cuerpo, lanza dardos de luz telegrafiados.
         * Ademas invoca hadas cada 9 acciones. Hay que combinar espada y arco.
         */
        private void queenAct(Enemy e, int d) {
            e.counter++;
            int c = e.counter;
            if (c % QUEEN_PHASE == QUEEN_PHASE - 1) {
                say(e.mode == 0 ? "¡La reina empieza a elevarse!" : "¡La reina va a descender!", C_ORANGE);
                snd(RetroSfx.MAGIC);
            }
            if (c % QUEEN_PHASE == 0) {
                e.mode ^= 1;
                e.aim = 0;
                e.flash = 0.2f;
                say(e.mode == 1 ? "Vuela: ¡solo puedes dispararle!" : "Se acoraza: ¡solo cuerpo a cuerpo!", C_YELLOW);
                snd(RetroSfx.MAGIC);
                return;
            }
            if (c % 7 == 3 && countType(E_FAIRY) < 4 && summonAround(e, E_FAIRY, "un hada")) return;
            if (e.mode == 1) {
                if (e.aim > 0) {
                    e.aim = 0;
                    fireEnemyShot(e, e.aimX, e.aimY, Color.rgb(170, 245, 255), RetroSfx.MAGIC,
                            "te lanza un dardo de luz");
                    return;
                }
                int dx = playerX - e.x, dy = playerY - e.y;
                if (dx * dx + dy * dy <= 64 && lineClear(e.x, e.y, playerX, playerY)) {
                    startAim(e);
                    return;
                }
                moveEnemyToward(e);
            } else if (d == 1) {
                enemyAttack(e);
            } else {
                moveEnemyToward(e);
            }
        }

        // =====================================================================
        //  PUNTUACION / MENSAJES
        // =====================================================================
        private void finishRun(boolean win) {
            lastScore = goldEarned + depth * 100 + kills * 5 + level * 10 + (win ? 500 : 0);
            newRecord = lastScore > bestScore;
            SharedPreferences.Editor ed = prefs.edit();
            if (newRecord) {
                bestScore = lastScore;
                ed.putInt("best_score", bestScore);
            }
            if (depth > bestDepth) {
                bestDepth = depth;
                ed.putInt("best_depth", bestDepth);
            }
            ed.apply();
        }

        private void snd(int id) {
            snd(id, 0);
        }

        private void snd(int id, int delayMs) {
            sfxLast[id] = System.currentTimeMillis();
            sfx.play(id, 1f, delayMs);
        }

        /** Como snd, pero ignora la peticion si el mismo efecto sono hace menos de gapMs. */
        private void sndLimited(int id, long gapMs) {
            if (System.currentTimeMillis() - sfxLast[id] < gapMs) return;
            snd(id);
        }

        private void toggleSound() {
            soundOn = !soundOn;
            sfx.setEnabled(soundOn);
            prefs.edit().putBoolean("sound_on", soundOn).apply();
            if (soundOn) snd(RetroSfx.CLICK);
        }

        private void say(String s, int color) {
            LogMsg m = new LogMsg();
            m.text = s;
            m.color = color;
            m.time = System.currentTimeMillis();
            log.add(m);
            if (log.size() > 8) log.remove(0);
        }

        private void floatText(float tx, float ty, String s, int color) {
            FloatText t = new FloatText();
            t.x = tx;
            t.y = ty;
            t.text = s;
            t.color = color;
            t.life = 1.0f;
            texts.add(t);
            if (texts.size() > 24) texts.remove(0);
        }

        // =====================================================================
        //  ACTUALIZACION POR FOTOGRAMA
        // =====================================================================
        private void update(float dt) {
            long now = System.currentTimeMillis();
            time += dt;
            if (pendingState >= 0 && now >= pendingAt) {
                state = pendingState;
                stateSince = now;
                pendingState = -1;
                heldDir = -1;
                dpadPointer = -1;
                autoWalking = false;
                showMap = false;
                return;
            }
            if (state != PLAYING) return;

            float k = 1f - (float) Math.exp(-dt * 20f);
            pvx += (playerX - pvx) * k;
            pvy += (playerY - pvy) * k;
            if (pBumpT > 0) pBumpT = Math.max(0f, pBumpT - dt * 6f);
            if (pFlash > 0) pFlash -= dt;
            if (projT > 0) projT -= dt;
            for (int i = shots.size() - 1; i >= 0; i--) {
                Shot sh = shots.get(i);
                sh.t -= dt;
                if (sh.t <= 0f) shots.remove(i);
            }
            for (Enemy e : enemies) {
                e.vx += (e.x - e.vx) * k;
                e.vy += (e.y - e.vy) * k;
                if (e.bumpT > 0) e.bumpT = Math.max(0f, e.bumpT - dt * 6f);
                if (e.flash > 0) e.flash -= dt;
            }
            for (int i = texts.size() - 1; i >= 0; i--) {
                FloatText t = texts.get(i);
                t.life -= dt;
                t.y -= dt * 0.9f;
                if (t.life <= 0) texts.remove(i);
            }
            if (shake > 0) shake = Math.max(0f, shake - dt * dp(36));
            if (!camFree) {
                float kc = 1f - (float) Math.exp(-dt * 9f);
                camX += (pvx + 0.5f - camX) * kc;
                camY += (pvy + 0.5f - camY) * kc;
            }

            if (heldDir >= 0 && now >= nextRepeatAt) {
                tryMove(DX[heldDir], DY[heldDir]);
                nextRepeatAt = now + REPEAT_MS;
            }
            handleAutoWalk(now);
        }

        // =====================================================================
        //  DIBUJO
        // =====================================================================
        private void drawGame(Canvas c) {
            c.drawColor(COLOR_VOID);
            if (viewW <= 0 || btnPlay == null) return;
            if (state == MENU) {
                drawMenu(c);
                return;
            }
            if (state == DEAD || state == VICTORY) {
                drawEnd(c);
                return;
            }
            drawWorld(c);
            drawBossBar(c);
            drawHud(c);
            drawLog(c);
            drawControls(c);
            if (showMap) drawBigMap(c);
            if (shopOpen) drawShop(c);
            drawBanner(c);
        }

        private void text(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
            textFit(c, s, x, y, size, color, align, 0f);
        }

        private void textFit(Canvas c, String s, float x, float y, float size, int color,
                             Paint.Align align, float maxW) {
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(align);
            paint.setTextSize(size);
            if (maxW > 0f) {
                float w = paint.measureText(s);
                if (w > maxW) {
                    size = size * maxW / w;
                    paint.setTextSize(size);
                }
            }
            float sh = Math.max(1f, size / 12f);
            paint.setColor(Color.argb(Color.alpha(color), 0, 0, 0));
            c.drawText(s, x + sh, y + sh, paint);
            paint.setColor(color);
            c.drawText(s, x, y, paint);
        }

        private void drawSprite(Canvas c, String[] rows, float left, float top, float size,
                                int override, boolean flip) {
            int h = rows.length;
            int w = rows[0].length();
            float step = size / Math.max(w, h);
            for (int j = 0; j < h; j++) {
                String row = rows[j];
                int y0 = Math.round(top + j * step), y1 = Math.round(top + (j + 1) * step);
                int n = Math.min(w, row.length());
                for (int i = 0; i < n; i++) {
                    char ch = row.charAt(i);
                    if (ch >= 128) continue;
                    int col = PAL[ch];
                    if (col == 0) continue;
                    int ii = flip ? (w - 1 - i) : i;
                    px.setColor(override != 0 ? override : col);
                    c.drawRect(Math.round(left + ii * step), y0, Math.round(left + (ii + 1) * step), y1, px);
                }
            }
        }

        // ---------- tiles en cache ----------
        private void ensureTileBitmaps() {
            int theme = themeIndex();
            if (tile == bmpTile && theme == bmpTheme) return;
            bmpTile = tile;
            bmpTheme = theme;
            for (int i = 0; i < floorBmp.length; i++) {
                if (floorBmp[i] != null) floorBmp[i].recycle();
                floorBmp[i] = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
                paintFloor(new Canvas(floorBmp[i]), tile, i, theme);
            }
            for (int i = 0; i < wallFaceBmp.length; i++) {
                if (wallFaceBmp[i] != null) wallFaceBmp[i].recycle();
                wallFaceBmp[i] = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
                paintWallFace(new Canvas(wallFaceBmp[i]), tile, i, theme);
            }
            if (wallTopBmp != null) wallTopBmp.recycle();
            wallTopBmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
            paintWallTop(new Canvas(wallTopBmp), tile, theme);
            if (stairsBmp != null) stairsBmp.recycle();
            stairsBmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
            paintStairs(new Canvas(stairsBmp), tile, theme);
            if (lockedBmp != null) lockedBmp.recycle();
            lockedBmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
            paintLocked(new Canvas(lockedBmp), tile, theme);
            if (treeBmp != null) treeBmp.recycle();
            treeBmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
            paintTree(new Canvas(treeBmp), tile, theme);
            if (towerBmp != null) towerBmp.recycle();
            towerBmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
            paintTower(new Canvas(towerBmp), tile, theme);
        }

        private void paintFloor(Canvas c, int s, int v, int th) {
            if (LV_STYLE[th] == 1) {
                paintGrass(c, s, v, th);
                return;
            }
            int base = LV_FLOOR[th];
            int m = Math.max(1, s / 14);
            px.setColor(base);
            c.drawRect(0, 0, s, s, px);
            px.setColor(shade(base, 1.15f));
            c.drawRect(0, 0, s, m, px);
            c.drawRect(0, 0, m, s, px);
            px.setColor(shade(base, 0.72f));
            c.drawRect(0, s - m, s, s, px);
            c.drawRect(s - m, 0, s, s, px);
            if (v == 1) {
                px.setColor(shade(base, 1.3f));
                c.drawRect(s * .18f, s * .22f, s * .32f, s * .32f, px);
                c.drawRect(s * .62f, s * .66f, s * .80f, s * .76f, px);
            } else if (v == 2) {
                px.setColor(shade(base, 0.6f));
                c.drawRect(s * .28f, s * .30f, s * .52f, s * .38f, px);
                c.drawRect(s * .48f, s * .38f, s * .58f, s * .66f, px);
                c.drawRect(s * .58f, s * .62f, s * .78f, s * .70f, px);
            } else if (v == 3) {
                px.setColor(shade(base, 0.85f));
                c.drawRect(s * .50f, s * .14f, s * .82f, s * .34f, px);
                c.drawRect(s * .16f, s * .58f, s * .40f, s * .78f, px);
            }
        }

        private void paintWallFace(Canvas c, int s, int v, int th) {
            if (LV_STYLE[th] == 1) {
                paintBush(c, s, v, th);
                return;
            }
            int base = LV_WALL[th];
            int m = Math.max(1, s / 14);
            px.setColor(shade(base, 0.5f));
            c.drawRect(0, 0, s, s, px);
            int rows = 3;
            int rh = s / rows;
            int bw = s / 2;
            for (int row = 0; row < rows; row++) {
                int y = row * rh;
                int off = ((row + v) % 2 == 0) ? 0 : bw / 2;
                for (int k = -1; k < 3; k++) {
                    int bx = off + k * bw;
                    px.setColor(shade(base, 0.92f + 0.1f * ((k + row + v + 4) % 2)));
                    c.drawRect(bx + m, y + m, bx + bw, y + rh, px);
                    px.setColor(shade(base, 1.2f));
                    c.drawRect(bx + m, y + m, bx + bw, y + m + Math.max(1, m / 2), px);
                }
            }
        }

        private void paintWallTop(Canvas c, int s, int th) {
            int base = LV_WALL[th];
            if (LV_STYLE[th] == 1) {
                px.setColor(shade(base, 0.36f));
                c.drawRect(0, 0, s, s, px);
                px.setColor(shade(base, 0.52f));
                c.drawRect(s * .10f, s * .15f, s * .38f, s * .38f, px);
                c.drawRect(s * .52f, s * .10f, s * .90f, s * .30f, px);
                c.drawRect(s * .20f, s * .58f, s * .62f, s * .84f, px);
                c.drawRect(s * .70f, s * .55f, s * .92f, s * .80f, px);
                return;
            }
            px.setColor(shade(base, 0.40f));
            c.drawRect(0, 0, s, s, px);
            px.setColor(shade(base, 0.48f));
            c.drawRect(s * .15f, s * .25f, s * .35f, s * .35f, px);
            c.drawRect(s * .60f, s * .65f, s * .85f, s * .75f, px);
        }

        private static final float[][] TUFTS = {
            {.15f, .20f}, {.60f, .12f}, {.30f, .62f}, {.74f, .68f}};

        private void paintGrass(Canvas c, int s, int v, int th) {
            int base = LV_FLOOR[th];
            px.setColor(base);
            c.drawRect(0, 0, s, s, px);
            px.setColor(shade(base, 0.9f));
            c.drawRect(s * .05f, s * .45f, s * .30f, s * .52f, px);
            c.drawRect(s * .55f, s * .85f, s * .90f, s * .92f, px);
            px.setColor(shade(base, 0.78f));
            for (int i = 0; i < TUFTS.length; i++) {
                float gx = TUFTS[i][0], gy = TUFTS[i][1];
                c.drawRect(s * gx, s * gy, s * (gx + .05f), s * (gy + .14f), px);
                c.drawRect(s * (gx + .09f), s * (gy + .04f), s * (gx + .14f), s * (gy + .14f), px);
            }
            px.setColor(shade(base, 1.22f));
            c.drawRect(s * .40f, s * .30f, s * .47f, s * .38f, px);
            c.drawRect(s * .84f, s * .44f, s * .90f, s * .50f, px);
            if (v == 1) {              // flores
                px.setColor(Color.rgb(255, 170, 200));
                c.drawRect(s * .20f, s * .55f, s * .29f, s * .64f, px);
                px.setColor(Color.rgb(250, 230, 120));
                c.drawRect(s * .68f, s * .28f, s * .76f, s * .36f, px);
                px.setColor(Color.rgb(250, 250, 255));
                c.drawRect(s * .50f, s * .78f, s * .58f, s * .86f, px);
            } else if (v == 2) {       // sendero de tierra
                px.setColor(Color.rgb(112, 90, 58));
                c.drawRect(s * .22f, s * .38f, s * .78f, s * .66f, px);
                px.setColor(Color.rgb(132, 108, 72));
                c.drawRect(s * .30f, s * .42f, s * .56f, s * .50f, px);
            } else if (v == 3) {       // seta
                px.setColor(Color.rgb(236, 230, 210));
                c.drawRect(s * .60f, s * .62f, s * .68f, s * .78f, px);
                px.setColor(Color.rgb(210, 64, 64));
                c.drawRect(s * .52f, s * .52f, s * .76f, s * .64f, px);
                px.setColor(Color.rgb(250, 240, 240));
                c.drawRect(s * .58f, s * .55f, s * .62f, s * .59f, px);
            }
        }

        private void paintBush(Canvas c, int s, int v, int th) {
            int base = LV_WALL[th];
            px.setColor(shade(base, 0.45f));
            c.drawRect(0, 0, s, s, px);
            px.setColor(Color.rgb(70, 48, 30));
            c.drawRect(s * .44f, s * .68f, s * .58f, s, px);
            float[][] blobs = {{0f, 0f, .56f, .46f}, {.40f, .04f, 1f, .52f},
                {.04f, .34f, .62f, .82f}, {.46f, .40f, 1f, .80f}};
            for (int i = 0; i < blobs.length; i++) {
                float[] b = blobs[i];
                px.setColor(shade(base, 0.82f + 0.13f * ((i + v) % 3)));
                c.drawRect(s * b[0], s * b[1], s * b[2], s * b[3], px);
                px.setColor(shade(base, 1.28f));
                c.drawRect(s * (b[0] + .06f), s * (b[1] + .06f), s * (b[0] + .20f), s * (b[1] + .13f), px);
            }
        }

        private void paintTree(Canvas c, int s, int th) {
            paintGrass(c, s, 0, th);
            int leaf = shade(LV_WALL[th], 1.5f);
            px.setColor(Color.argb(90, 0, 0, 0));
            c.drawRect(s * .18f, s * .80f, s * .82f, s * .93f, px);
            px.setColor(Color.rgb(96, 64, 38));
            c.drawRect(s * .42f, s * .50f, s * .58f, s * .88f, px);
            px.setColor(Color.rgb(68, 44, 26));
            c.drawRect(s * .52f, s * .50f, s * .58f, s * .88f, px);
            px.setColor(shade(leaf, 0.78f));
            c.drawRect(s * .10f, s * .16f, s * .90f, s * .58f, px);
            c.drawRect(s * .20f, s * .04f, s * .80f, s * .68f, px);
            px.setColor(shade(leaf, 1.08f));
            c.drawRect(s * .22f, s * .10f, s * .50f, s * .28f, px);
            c.drawRect(s * .56f, s * .22f, s * .80f, s * .36f, px);
            px.setColor(shade(leaf, 1.35f));
            c.drawRect(s * .26f, s * .13f, s * .38f, s * .19f, px);
            c.drawRect(s * .60f, s * .25f, s * .70f, s * .30f, px);
        }

        private void paintTower(Canvas c, int s, int th) {
            paintGrass(c, s, 0, th);
            px.setColor(Color.argb(90, 0, 0, 0));
            c.drawRect(s * .08f, s * .82f, s * .92f, s * .95f, px);
            px.setColor(Color.rgb(84, 56, 32));
            c.drawRect(s * .14f, s * .50f, s * .26f, s * .90f, px);
            c.drawRect(s * .74f, s * .50f, s * .86f, s * .90f, px);
            c.drawRect(s * .26f, s * .64f, s * .74f, s * .70f, px);
            px.setColor(Color.rgb(142, 100, 58));
            c.drawRect(s * .08f, s * .40f, s * .92f, s * .54f, px);
            px.setColor(Color.rgb(172, 128, 78));
            c.drawRect(s * .08f, s * .40f, s * .92f, s * .45f, px);
            px.setColor(Color.rgb(112, 78, 46));
            c.drawRect(s * .08f, s * .12f, s * .15f, s * .42f, px);
            c.drawRect(s * .85f, s * .12f, s * .92f, s * .42f, px);
            c.drawRect(s * .08f, s * .12f, s * .92f, s * .18f, px);
        }

        private void paintStairs(Canvas c, int s, int th) {
            paintFloor(c, s, 0, th);
            px.setColor(Color.rgb(100, 220, 255));
            c.drawRect(s * .10f, s * .10f, s * .90f, s * .90f, px);
            px.setColor(Color.rgb(14, 10, 20));
            c.drawRect(s * .14f, s * .14f, s * .86f, s * .86f, px);
            for (int i = 0; i < 4; i++) {
                px.setColor(Color.rgb(50 + i * 30, 44 + i * 26, 70 + i * 30));
                float inset = s * (.18f + i * .08f);
                float yy = s * (.18f + i * .17f);
                c.drawRect(inset, yy, s - inset, yy + s * .13f, px);
            }
        }

        private void paintLocked(Canvas c, int s, int th) {
            paintFloor(c, s, 0, th);
            px.setColor(Color.rgb(104, 66, 38));
            c.drawRect(s * .10f, s * .05f, s * .90f, s * .95f, px);
            px.setColor(Color.rgb(70, 42, 24));
            for (int i = 1; i < 4; i++) {
                c.drawRect(s * (.10f + .2f * i) - 1, s * .05f, s * (.10f + .2f * i) + 1, s * .95f, px);
            }
            px.setColor(Color.rgb(150, 150, 165));
            c.drawRect(s * .10f, s * .25f, s * .90f, s * .33f, px);
            c.drawRect(s * .10f, s * .67f, s * .90f, s * .75f, px);
            px.setColor(Color.rgb(250, 210, 60));
            c.drawRect(s * .42f, s * .42f, s * .58f, s * .58f, px);
            px.setColor(Color.rgb(30, 20, 10));
            c.drawRect(s * .48f, s * .47f, s * .52f, s * .54f, px);
        }

        private int hash(int x, int y) {
            int h = x * 73856093 ^ y * 19349663;
            return (h ^ (h >>> 13)) & 0x7fffffff;
        }

        private Bitmap tileBitmap(int x, int y) {
            int t = map[x][y];
            if (t == T_WALL) {
                if (y + 1 < MAP_H && map[x][y + 1] != T_WALL) return wallFaceBmp[hash(x, y) % 3];
                return wallTopBmp;
            }
            if (t == T_STAIRS) return stairsBmp;
            if (t == T_LOCKED) return lockedBmp;
            if (t == T_COUNTER) return floorBmp[0];
            if (t == T_TREE) return treeBmp;
            if (t == T_TOWER) return towerBmp;
            int h = hash(x, y) % 7;
            return floorBmp[h < 4 ? 0 : h - 3];
        }

        private boolean isTorch(int x, int y) {
            return y + 1 < MAP_H && map[x][y + 1] != T_WALL && hash(x, y) % 17 == 0;
        }

        // ---------- mundo ----------
        private void drawWorld(Canvas c) {
            float vw = vpR - vpL, vh = vpB - vpT;
            float base = clampf(Math.min(vw, vh) / 10f, dp(30), dp(56));
            tile = Math.max(10, Math.round(base * zoom));
            ensureTileBitmaps();

            c.save();
            c.clipRect(vpL, vpT, vpR, vpB);
            c.drawColor(COLOR_VOID);

            int shx = 0, shy = 0;
            if (shake > 0.5f) {
                shx = Math.round((random.nextFloat() - 0.5f) * 2f * shake);
                shy = Math.round((random.nextFloat() - 0.5f) * 2f * shake);
            }
            int ox = Math.round((vpL + vpR) / 2f - camX * tile) + shx;
            int oy = Math.round((vpT + vpB) / 2f - camY * tile) + shy;
            mapOx = ox;
            mapOy = oy;

            int x0 = Math.max(0, (int) Math.floor((vpL - ox) / (float) tile));
            int x1 = Math.min(MAP_W - 1, (int) Math.floor((vpR - ox) / (float) tile));
            int y0 = Math.max(0, (int) Math.floor((vpT - oy) / (float) tile));
            int y1 = Math.min(MAP_H - 1, (int) Math.floor((vpB - oy) / (float) tile));

            torchCount = 0;
            for (int ty = y0; ty <= y1; ty++) {
                for (int tx = x0; tx <= x1; tx++) {
                    if (!explored[tx][ty]) continue;
                    int sx = ox + tx * tile, sy = oy + ty * tile;
                    c.drawBitmap(tileBitmap(tx, ty), sx, sy, visible[tx][ty] ? bmpPaint : dimPaint);
                    if (visible[tx][ty] && map[tx][ty] == T_WALL && torchCount < torchX.length
                            && isTorch(tx, ty)) {
                        torchX[torchCount] = sx;
                        torchY[torchCount] = sy;
                        torchCount++;
                    }
                }
            }
            for (int i = 0; i < torchCount; i++) drawTorch(c, torchX[i], torchY[i], i);

            drawAimMarkers(c, ox, oy);
            if (shop != null && visible[shop.x][shop.y]) drawShopkeeper(c, ox, oy);
            for (Item it : items) {
                if (it.x >= 0 && visible[it.x][it.y]) drawItem(c, it, ox, oy);
            }
            for (Enemy e : enemies) {
                if (visible[e.x][e.y]) drawEnemy(c, e, ox, oy);
            }
            drawPlayer(c, ox, oy);
            drawProjectile(c, ox, oy);
            drawShots(c, ox, oy);

            for (FloatText t : texts) {
                int alpha = (int) (255 * clampf(t.life / 0.4f, 0f, 1f));
                int col = (t.color & 0x00FFFFFF) | (alpha << 24);
                text(c, t.text, ox + t.x * tile, oy + t.y * tile, dp(15), col, Paint.Align.CENTER);
            }
            if (pFlash > 0) {
                px.setColor(Color.argb((int) (80 * clampf(pFlash / 0.18f, 0f, 1f)), 255, 0, 0));
                c.drawRect(vpL, vpT, vpR, vpB, px);
            }
            c.restore();
        }

        /** Marca roja en la casilla donde caera la flecha/dardo enemigo en su proximo turno. */
        private void drawAimMarkers(Canvas c, int ox, int oy) {
            for (Enemy e : enemies) {
                if (e.aim <= 0) continue;
                if (!visible[e.x][e.y] && !visible[e.aimX][e.aimY]) continue;
                float pulse = (float) (Math.sin(time * 14f) * 0.5 + 0.5);
                float sx = ox + e.aimX * tile, sy = oy + e.aimY * tile;
                px.setColor(Color.argb(60 + (int) (60 * pulse), 255, 40, 40));
                c.drawRect(sx, sy, sx + tile, sy + tile, px);
                px.setColor(Color.argb(230, 255, 70, 60));
                float b = Math.max(2f, tile * 0.07f), q = tile * 0.28f;
                c.drawRect(sx, sy, sx + q, sy + b, px);
                c.drawRect(sx, sy, sx + b, sy + q, px);
                c.drawRect(sx + tile - q, sy, sx + tile, sy + b, px);
                c.drawRect(sx + tile - b, sy, sx + tile, sy + q, px);
                c.drawRect(sx, sy + tile - b, sx + q, sy + tile, px);
                c.drawRect(sx, sy + tile - q, sx + b, sy + tile, px);
                c.drawRect(sx + tile - q, sy + tile - b, sx + tile, sy + tile, px);
                c.drawRect(sx + tile - b, sy + tile - q, sx + tile, sy + tile, px);
                if (visible[e.x][e.y]) {
                    text(c, "!", ox + e.x * tile + tile / 2f, oy + e.y * tile - tile * 0.22f,
                            tile * 0.5f, C_RED, Paint.Align.CENTER);
                }
            }
        }

        /** Proyectiles enemigos en vuelo (flechas de los arqueros, dardos de luz de la reina). */
        private void drawShots(Canvas c, int ox, int oy) {
            for (Shot sh : shots) {
                float f = 1f - sh.t / sh.dur;
                float f2 = Math.max(0f, f - 0.2f);
                float x = ox + (sh.x0 + (sh.x1 - sh.x0) * f) * tile;
                float y = oy + (sh.y0 + (sh.y1 - sh.y0) * f) * tile;
                float x2 = ox + (sh.x0 + (sh.x1 - sh.x0) * f2) * tile;
                float y2 = oy + (sh.y0 + (sh.y1 - sh.y0) * f2) * tile;
                float r = Math.max(2f, tile * 0.08f);
                px.setColor((sh.color & 0x00FFFFFF) | 0x96000000);
                c.drawRect(x2 - r * 0.7f, y2 - r * 0.7f, x2 + r * 0.7f, y2 + r * 0.7f, px);
                px.setColor(sh.color);
                c.drawRect(x - r, y - r, x + r, y + r, px);
            }
        }

        private void drawShopkeeper(Canvas c, int ox, int oy) {
            float sx = ox + shop.x * tile, sy = oy + shop.y * tile;
            float size = tile * 0.95f;
            float bob = (float) Math.sin(time * 2.5f) * tile * 0.02f;
            drawSprite(c, SPR_SHOP, sx + (tile - size) / 2f, sy - tile * 0.12f + bob, size, 0, false);
            // mostrador (por delante del tendero)
            px.setColor(Color.rgb(112, 72, 42));
            c.drawRect(sx + tile * .06f, sy + tile * .60f, sx + tile * .94f, sy + tile * .94f, px);
            px.setColor(Color.rgb(160, 108, 62));
            c.drawRect(sx + tile * .06f, sy + tile * .60f, sx + tile * .94f, sy + tile * .68f, px);
            px.setColor(Color.rgb(78, 48, 28));
            c.drawRect(sx + tile * .06f, sy + tile * .86f, sx + tile * .94f, sy + tile * .94f, px);
            px.setColor(Color.rgb(252, 214, 64));
            c.drawRect(sx + tile * .20f, sy + tile * .54f, sx + tile * .30f, sy + tile * .60f, px);
            c.drawRect(sx + tile * .70f, sy + tile * .56f, sx + tile * .80f, sy + tile * .60f, px);
            text(c, "TIENDA", sx + tile / 2f, sy - tile * 0.16f, tile * 0.24f, C_YELLOW, Paint.Align.CENTER);
        }

        private void drawProjectile(Canvas c, int ox, int oy) {
            if (projT <= 0f) return;
            float f = 1f - projT / PROJ_TIME;
            float f2 = Math.max(0f, f - 0.18f);
            float x = ox + (projX0 + (projX1 - projX0) * f) * tile;
            float y = oy + (projY0 + (projY1 - projY0) * f) * tile;
            float x2 = ox + (projX0 + (projX1 - projX0) * f2) * tile;
            float y2 = oy + (projY0 + (projY1 - projY0) * f2) * tile;
            float r = Math.max(2f, tile * 0.08f);
            px.setColor(Color.argb(150, 255, 220, 120));
            c.drawRect(x2 - r * 0.7f, y2 - r * 0.7f, x2 + r * 0.7f, y2 + r * 0.7f, px);
            px.setColor(Color.rgb(255, 245, 170));
            c.drawRect(x - r, y - r, x + r, y + r, px);
        }

        private void drawTorch(Canvas c, int sx, int sy, int idx) {
            float f = (float) (Math.sin(time * 9f + idx * 1.7f) * 0.5 + 0.5);
            boolean forest = LV_STYLE[themeIndex()] == 1;       // luces de hada en el bosque
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(forest ? Color.argb(26 + (int) (22 * f), 110, 255, 200)
                    : Color.argb(28 + (int) (22 * f), 255, 150, 50));
            c.drawCircle(sx + tile / 2f, sy + tile * 0.55f, tile * (1.3f + 0.15f * f), paint);
            px.setColor(forest ? Color.rgb(90, 230, 190) : Color.rgb(255, 150, 40));
            c.drawRect(sx + tile * .40f, sy + tile * (.30f - .04f * f), sx + tile * .60f, sy + tile * .58f, px);
            px.setColor(forest ? Color.rgb(220, 255, 240) : Color.rgb(255, 230, 120));
            c.drawRect(sx + tile * .46f, sy + tile * .40f, sx + tile * .54f, sy + tile * .58f, px);
            px.setColor(forest ? Color.rgb(56, 84, 48) : Color.rgb(90, 60, 40));
            c.drawRect(sx + tile * .45f, sy + tile * .58f, sx + tile * .55f, sy + tile * .78f, px);
        }

        private void drawItem(Canvas c, Item it, int ox, int oy) {
            float sx = ox + it.x * tile, sy = oy + it.y * tile;
            float size = tile * 0.72f;
            float bob = (float) Math.sin(time * 3f + it.x * 1.3f + it.y) * tile * 0.03f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(70, 0, 0, 0));
            rect.set(sx + tile * .22f, sy + tile * .78f, sx + tile * .78f, sy + tile * .94f);
            c.drawOval(rect, paint);
            drawSprite(c, ITEM_SPR[it.type], sx + (tile - size) / 2f, sy + (tile - size) / 2f + bob,
                    size, 0, false);
        }

        private void drawEnemy(Canvas c, Enemy e, int ox, int oy) {
            float bx = 0f, by = 0f;
            if (e.bumpT > 0) {
                float o = (float) Math.sin(e.bumpT * Math.PI) * 0.35f;
                bx = e.bumpX * o;
                by = e.bumpY * o;
            }
            float sx = ox + (e.vx + bx) * tile;
            float sy = oy + (e.vy + by) * tile;
            boolean boss = isBossType(e.type);
            boolean airQueen = e.type == E_QUEEN && e.mode == 1;
            float size = tile * (boss ? 1.0f : (e.type == E_ARCHER ? 0.78f : 0.9f));
            float bob = e.awake ? (float) Math.sin(time * 7f + e.phase) * tile * 0.03f : 0f;
            float lift = 0f;
            if (e.type == E_ARCHER) lift = tile * 0.2f;       // de pie sobre la plataforma de la torre
            if (airQueen) {
                lift = tile * 0.16f;
                bob += (float) Math.sin(time * 3f) * tile * 0.04f;
            }
            float left = sx + (tile - size) / 2f;
            float top = sy + (tile - size) / 2f + bob - lift;
            paint.setStyle(Paint.Style.FILL);
            if (e.type == E_QUEEN) {
                float pulse = (float) (Math.sin(time * 5f) * 0.5 + 0.5);
                if (airQueen) {
                    paint.setColor(Color.argb(45 + (int) (30 * pulse), 120, 230, 255));
                    c.drawCircle(sx + tile / 2f, sy + tile * 0.5f - lift, tile * 0.78f, paint);
                } else {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(2f, tile * 0.06f));
                    paint.setColor(Color.argb(150 + (int) (60 * pulse), 70, 200, 90));
                    c.drawCircle(sx + tile / 2f, sy + tile * 0.52f, tile * 0.62f, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
            }
            if (e.type != E_ARCHER) {
                paint.setColor(Color.argb(airQueen ? 40 : 70, 0, 0, 0));
                rect.set(left + size * .15f, sy + tile * .84f, left + size * .85f, sy + tile * .98f);
                c.drawOval(rect, paint);
            }
            drawSprite(c, E_SPR[e.type], left, top, size, e.flash > 0 ? Color.WHITE : 0, playerX < e.x);
            if (e.hp < e.maxHp) {
                float bw = tile * 0.8f, bh = Math.max(2f, tile * 0.09f);
                float bxx = sx + tile * 0.1f, byy = top - bh - 1;
                px.setColor(Color.rgb(40, 10, 10));
                c.drawRect(bxx, byy, bxx + bw, byy + bh, px);
                px.setColor(Color.rgb(230, 60, 60));
                c.drawRect(bxx, byy, bxx + bw * e.hp / e.maxHp, byy + bh, px);
            }
            // icono de inmunidad: escudo = las flechas no le entran, arco = solo se le puede disparar
            boolean ri = rangedImmune(e), mi = meleeImmune(e);
            if (ri || mi) {
                float is = tile * 0.3f;
                drawSprite(c, ri ? SPR_ARMOR : SPR_BOW, sx + tile * 0.02f, sy + tile * 0.02f, is, 0, false);
            }
            if (!e.awake) {
                float zf = (float) Math.sin(time * 2f + e.phase) * tile * 0.05f;
                text(c, "z", sx + tile * .82f, sy + tile * .28f + zf, tile * 0.32f,
                        Color.argb(210, 200, 220, 255), Paint.Align.CENTER);
            }
        }

        private void drawPlayer(Canvas c, int ox, int oy) {
            float bx = 0f, by = 0f;
            if (pBumpT > 0) {
                float o = (float) Math.sin(pBumpT * Math.PI) * 0.35f;
                bx = pBumpX * o;
                by = pBumpY * o;
            }
            float sx = ox + (pvx + bx) * tile;
            float sy = oy + (pvy + by) * tile;
            float size = tile * 0.92f;
            float bob = (float) Math.sin(time * 4f) * tile * 0.02f;
            float left = sx + (tile - size) / 2f;
            float top = sy + (tile - size) / 2f + bob;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(80, 0, 0, 0));
            rect.set(left + size * .15f, sy + tile * .84f, left + size * .85f, sy + tile * .98f);
            c.drawOval(rect, paint);
            drawSprite(c, SPR_PLAYER, left, top, size,
                    pFlash > 0 ? Color.rgb(255, 90, 90) : 0, faceLeft);
        }

        // ---------- HUD ----------
        private void bar(Canvas c, float x, float y, float w, float h, float frac, int fill, int back) {
            frac = clampf(frac, 0f, 1f);
            px.setColor(Color.rgb(8, 6, 12));
            c.drawRect(x - 1, y - 1, x + w + 1, y + h + 1, px);
            px.setColor(back);
            c.drawRect(x, y, x + w, y + h, px);
            px.setColor(fill);
            c.drawRect(x, y, x + w * frac, y + h, px);
            px.setColor(shade(fill, 1.35f));
            c.drawRect(x, y, x + w * frac, y + h * 0.3f, px);
        }

        private void drawHud(Canvas c) {
            px.setColor(Color.rgb(20, 16, 30));
            c.drawRect(0, 0, viewW, hudH, px);
            px.setColor(Color.rgb(60, 50, 90));
            c.drawRect(0, hudH - dp(2), viewW, hudH, px);
            float pad = dp(8) + insL;
            float barW = Math.min(viewW * 0.5f, dp(220));
            float y = insT + dp(7), h = dp(18);
            bar(c, pad, y, barW, h, hp / (float) maxHp, Color.rgb(200, 40, 60), Color.rgb(60, 15, 25));
            text(c, "HP " + hp + "/" + maxHp, pad + barW / 2f, y + h * 0.78f, dp(12), C_WHITE, Paint.Align.CENTER);
            y = insT + dp(30);
            h = dp(9);
            bar(c, pad, y, barW, h, xp / (float) xpToNext(), Color.rgb(80, 150, 255), Color.rgb(20, 30, 60));
            text(c, "Nv " + level, pad + barW + dp(6), y + h, dp(12), C_CYAN, Paint.Align.LEFT);
            String stats = "ATQ " + attackPower() + "  DEF " + armorPower;
            if (rangedPower > 0) stats += "  TIRO " + (rangedPower + level / 3);
            text(c, stats, pad, insT + dp(56), dp(11), C_GRAY, Paint.Align.LEFT);
            float rx = viewW - dp(8) - insR;
            text(c, "PISO " + depth + "/" + MAX_DEPTH, rx, insT + dp(20), dp(15), C_YELLOW, Paint.Align.RIGHT);
            text(c, "ORO " + gold, rx, insT + dp(37), dp(13), C_ORANGE, Paint.Align.RIGHT);
            if (keys > 0) {
                text(c, "LLAVE x" + keys, rx, insT + dp(54), dp(11), C_YELLOW, Paint.Align.RIGHT);
            }
        }

        private void drawBossBar(Canvas c) {
            for (Enemy e : enemies) {
                if (isBossType(e.type) && e.awake && visible[e.x][e.y]) {
                    float w = (vpR - vpL) * 0.6f;
                    float x = (vpL + vpR) / 2f - w / 2f;
                    float y = vpT + dp(26);
                    boolean queen = e.type == E_QUEEN;
                    bar(c, x, y, w, dp(10), e.hp / (float) e.maxHp,
                            queen ? Color.rgb(70, 190, 110) : Color.rgb(170, 60, 210),
                            queen ? Color.rgb(14, 44, 28) : Color.rgb(40, 14, 54));
                    String label = E_NAME[e.type].toUpperCase();
                    if (queen) label += e.mode == 1 ? "  EN EL AIRE: SOLO DISPAROS" : "  ACORAZADA: SOLO CUERPO A CUERPO";
                    textFit(c, label, (vpL + vpR) / 2f, y - dp(4), dp(12), C_WHITE, Paint.Align.CENTER, w + dp(40));
                    return;
                }
            }
        }

        /** Etiquetas de estado (veneno, confusion, raices) en la esquina superior izquierda. */
        private boolean drawStatusChips(Canvas c) {
            float x = dp(8) + insL, y = vpT + dp(6);
            boolean any = false;
            if (poison > 0) {
                x = chip(c, x, y, "VENENO " + poison, Color.rgb(60, 140, 50));
                any = true;
            }
            if (confused > 0) {
                x = chip(c, x, y, "CONFUSO " + confused, Color.rgb(50, 120, 160));
                any = true;
            }
            if (rooted > 0) {
                x = chip(c, x, y, "ENRAIZADO " + rooted, Color.rgb(130, 90, 40));
                any = true;
            }
            return any;
        }

        private float chip(Canvas c, float x, float y, String label, int color) {
            paint.setTextSize(dp(11));
            paint.setTextAlign(Paint.Align.LEFT);
            float w = paint.measureText(label) + dp(14);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            rect.set(x, y, x + w, y + dp(18));
            c.drawRoundRect(rect, dp(9), dp(9), paint);
            text(c, label, x + dp(7), y + dp(13), dp(11), C_WHITE, Paint.Align.LEFT);
            return x + w + dp(6);
        }

        private void drawLog(Canvas c) {
            long now = System.currentTimeMillis();
            boolean chips = drawStatusChips(c);
            float x = dp(8) + insL, y = vpT + dp(16) + (chips ? dp(22) : 0f);
            float maxW = viewW - dp(16) - dp(124) - insL - insR;
            int from = Math.max(0, log.size() - 4);
            for (int i = from; i < log.size(); i++) {
                LogMsg m = log.get(i);
                long age = now - m.time;
                if (age > 5000) continue;
                int alpha = age > 4000 ? (int) (255 * (5000 - age) / 1000f) : 255;
                int col = (m.color & 0x00FFFFFF) | (alpha << 24);
                textFit(c, m.text, x, y, dp(12), col, Paint.Align.LEFT, maxW);
                y += dp(16);
            }
        }

        // ---------- controles ----------
        private void drawBtnBase(Canvas c, RectF r, boolean pressed, boolean enabled) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(pressed ? Color.argb(235, 110, 96, 170) : Color.argb(enabled ? 185 : 110, 44, 38, 72));
            c.drawRoundRect(r, dp(10), dp(10), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(Color.argb(enabled ? 230 : 120, 160, 150, 215));
            c.drawRoundRect(r, dp(10), dp(10), paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawArrow(Canvas c, RectF r, int dir) {
            float cx = r.centerX(), cy = r.centerY();
            float a = Math.min(r.width(), r.height()) * 0.26f;
            float ux = DX[dir], uy = DY[dir];
            float vx = -uy, vy = ux;
            path.reset();
            path.moveTo(cx + ux * a, cy + uy * a);
            path.lineTo(cx - ux * a + vx * a, cy - uy * a + vy * a);
            path.lineTo(cx - ux * a - vx * a, cy - uy * a - vy * a);
            path.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            c.drawPath(path, paint);
        }

        private void drawControls(Canvas c) {
            long now = System.currentTimeMillis();
            if (portrait) {
                px.setColor(Color.rgb(20, 16, 30));
                c.drawRect(0, vpB, viewW, viewH, px);
                px.setColor(Color.rgb(60, 50, 90));
                c.drawRect(0, vpB, viewW, vpB + dp(2), px);
            }
            for (int i = 0; i < 4; i++) {
                drawBtnBase(c, dirBtns[i], heldDir == i, true);
                drawArrow(c, dirBtns[i], i);
            }
            boolean pressedPotion = now < btnFlashUntil[BTN_POTION];
            drawBtnBase(c, btnPotion, pressedPotion, potions > 0);
            float is = btnPotion.height() * 0.62f;
            drawSprite(c, SPR_POTION, btnPotion.left + dp(10), btnPotion.centerY() - is / 2f, is, 0, false);
            text(c, "x" + potions, btnPotion.right - dp(10), btnPotion.centerY() + dp(7), dp(20),
                    C_WHITE, Paint.Align.RIGHT);

            drawBtnBase(c, btnWait, now < btnFlashUntil[BTN_WAIT], true);
            textFit(c, "ESPERAR", btnWait.centerX(), btnWait.centerY() + dp(5), dp(13), C_WHITE,
                    Paint.Align.CENTER, btnWait.width() - dp(10));

            boolean canFire = rangedPower > 0 && ammo > 0;
            drawBtnBase(c, btnFire, now < btnFlashUntil[BTN_FIRE], canFire);
            float fs = btnFire.height() * 0.62f;
            drawSprite(c, SPR_BOW, btnFire.left + dp(10), btnFire.centerY() - fs / 2f, fs, 0, false);
            text(c, rangedPower > 0 ? "x" + ammo : "--", btnFire.right - dp(10), btnFire.centerY() + dp(7),
                    dp(20), canFire ? C_WHITE : C_GRAY, Paint.Align.RIGHT);

            drawBtnBase(c, btnMap, now < btnFlashUntil[BTN_MAP], true);
            text(c, "MAPA", btnMap.centerX(), btnMap.centerY() + dp(5), dp(13), C_WHITE, Paint.Align.CENTER);

            drawBtnBase(c, btnSound, now < btnFlashUntil[BTN_SOUND], true);
            drawSpeaker(c, btnSound, soundOn);
        }

        private void drawSpeaker(Canvas c, RectF r, boolean on) {
            float cx = r.centerX(), cy = r.centerY();
            float s = Math.min(r.width(), r.height()) * 0.5f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            path.reset();
            path.moveTo(cx - 0.50f * s, cy - 0.20f * s);
            path.lineTo(cx - 0.25f * s, cy - 0.20f * s);
            path.lineTo(cx + 0.05f * s, cy - 0.48f * s);
            path.lineTo(cx + 0.05f * s, cy + 0.48f * s);
            path.lineTo(cx - 0.25f * s, cy + 0.20f * s);
            path.lineTo(cx - 0.50f * s, cy + 0.20f * s);
            path.close();
            c.drawPath(path, paint);
            if (on) {
                px.setColor(Color.WHITE);
                c.drawRect(cx + 0.22f * s, cy - 0.16f * s, cx + 0.32f * s, cy + 0.16f * s, px);
                c.drawRect(cx + 0.45f * s, cy - 0.32f * s, cx + 0.55f * s, cy + 0.32f * s, px);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2.5f));
                paint.setColor(C_RED);
                path.reset();
                path.moveTo(cx + 0.22f * s, cy - 0.30f * s);
                path.lineTo(cx + 0.62f * s, cy + 0.30f * s);
                path.moveTo(cx + 0.62f * s, cy - 0.30f * s);
                path.lineTo(cx + 0.22f * s, cy + 0.30f * s);
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }

        private void drawBigMap(Canvas c) {
            px.setColor(Color.argb(238, 8, 6, 14));
            c.drawRect(vpL, vpT, vpR, vpB, px);
            float sc = Math.min((vpR - vpL - dp(24)) / MAP_W, (vpB - vpT - dp(48)) / MAP_H);
            float mx = (vpL + vpR) / 2f - MAP_W * sc / 2f;
            float my = vpT + dp(30);
            for (int x = 0; x < MAP_W; x++) {
                for (int y = 0; y < MAP_H; y++) {
                    if (!explored[x][y]) continue;
                    int t = map[x][y];
                    if (t == T_WALL) px.setColor(Color.rgb(64, 58, 84));
                    else if (t == T_STAIRS) px.setColor(Color.rgb(100, 220, 255));
                    else if (t == T_LOCKED) px.setColor(Color.rgb(250, 190, 60));
                    else if (t == T_COUNTER) px.setColor(Color.rgb(255, 210, 90));
                    else if (t == T_TREE) px.setColor(Color.rgb(56, 120, 60));
                    else if (t == T_TOWER) px.setColor(Color.rgb(200, 140, 70));
                    else px.setColor(Color.rgb(150, 142, 172));
                    c.drawRect(mx + x * sc, my + y * sc, mx + (x + 1) * sc, my + (y + 1) * sc, px);
                }
            }
            for (Item it : items) {
                if (visible[it.x][it.y] && (it.type == I_CHEST || it.type == I_KEY)) {
                    px.setColor(Color.rgb(255, 220, 60));
                    c.drawRect(mx + it.x * sc, my + it.y * sc, mx + (it.x + 1) * sc, my + (it.y + 1) * sc, px);
                }
            }
            px.setColor(Color.rgb(230, 60, 60));
            for (Enemy e : enemies) {
                if (visible[e.x][e.y]) {
                    c.drawRect(mx + e.x * sc, my + e.y * sc, mx + (e.x + 1) * sc, my + (e.y + 1) * sc, px);
                }
            }
            boolean blink = ((int) (time * 4f)) % 2 == 0;
            px.setColor(blink ? Color.WHITE : Color.rgb(64, 124, 224));
            float pr = Math.max(sc, dp(4));
            c.drawRect(mx + (playerX + 0.5f) * sc - pr / 2f, my + (playerY + 0.5f) * sc - pr / 2f,
                    mx + (playerX + 0.5f) * sc + pr / 2f, my + (playerY + 0.5f) * sc + pr / 2f, px);
            text(c, "MAPA - toca para cerrar", (vpL + vpR) / 2f, vpT + dp(20), dp(13), C_WHITE, Paint.Align.CENTER);
        }

        private void drawShop(Canvas c) {
            if (shop == null) {
                shopOpen = false;
                return;
            }
            float top = vpT, bottom = viewH - insB;
            px.setColor(Color.argb(244, 14, 10, 22));
            c.drawRect(0, top, viewW, viewH, px);
            px.setColor(Color.rgb(120, 100, 170));
            c.drawRect(0, top, viewW, top + dp(2), px);
            float pad = dp(12) + Math.max(insL, insR);
            text(c, "TIENDA", pad, top + dp(26), dp(20), C_YELLOW, Paint.Align.LEFT);
            text(c, "ORO " + gold, viewW - pad, top + dp(26), dp(18), C_ORANGE, Paint.Align.RIGHT);
            textFit(c, "Pociones " + potions + "  ·  Munición " + ammo + "/" + AMMO_MAX, pad, top + dp(44),
                    dp(11), C_GRAY, Paint.Align.LEFT, viewW - pad * 2);

            float cw = Math.min(viewW * 0.5f, dp(200));
            shopClose.set((viewW - cw) / 2f, bottom - dp(8) - dp(44), (viewW + cw) / 2f, bottom - dp(8));
            float area0 = top + dp(52);
            float area1 = shopClose.top - dp(30);
            int n = Math.min(shop.offers.size(), shopRects.length);
            int cols = viewW > viewH * 1.15f ? 2 : 1;
            int rows = Math.max(1, (n + cols - 1) / cols);
            float gap = dp(6);
            float cellW = (viewW - pad * 2 - gap * (cols - 1)) / cols;
            float cellH = Math.min(dp(60), (area1 - area0 - gap * (rows - 1)) / rows);
            shopRectCount = n;
            for (int i = 0; i < n; i++) {
                Offer o = shop.offers.get(i);
                int col = i % cols, row = i / cols;
                RectF r = shopRects[i];
                float rl = pad + col * (cellW + gap);
                float rt = area0 + row * (cellH + gap);
                r.set(rl, rt, rl + cellW, rt + cellH);
                boolean soldOut = o.stock <= 0;
                boolean afford = gold >= o.price;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(soldOut ? Color.argb(120, 40, 34, 56) : Color.argb(235, 44, 38, 72));
                c.drawRoundRect(r, dp(8), dp(8), paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2));
                paint.setColor(soldOut ? Color.argb(120, 120, 110, 150)
                        : (afford ? Color.rgb(220, 190, 90) : Color.rgb(120, 110, 150)));
                c.drawRoundRect(r, dp(8), dp(8), paint);
                paint.setStyle(Paint.Style.FILL);
                float is = r.height() * 0.62f;
                drawSprite(c, OFFER_SPR[o.kind], r.left + dp(8), r.centerY() - is / 2f, is, 0, false);
                float tx = r.left + dp(8) + is + dp(8);
                float priceW = dp(60);
                float textW = r.right - priceW - dp(8) - tx;
                textFit(c, o.name + (o.stock > 1 ? " x" + o.stock : ""), tx, r.top + r.height() * 0.42f,
                        dp(13), soldOut ? C_GRAY : C_WHITE, Paint.Align.LEFT, textW);
                textFit(c, offerDesc(o), tx, r.top + r.height() * 0.78f, dp(10.5f), C_GRAY,
                        Paint.Align.LEFT, textW);
                textFit(c, soldOut ? "AGOTADO" : o.price + " $", r.right - dp(8), r.centerY() + dp(5), dp(14),
                        soldOut ? C_GRAY : (afford ? C_YELLOW : C_RED), Paint.Align.RIGHT, priceW);
            }
            textFit(c, shopMsg, viewW / 2f, shopClose.top - dp(10), dp(13), shopMsgColor,
                    Paint.Align.CENTER, viewW - pad * 2);
            drawBigButtonSmall(c, shopClose, "CERRAR");
        }

        private void drawBigButtonSmall(Canvas c, RectF r, String label) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(88, 66, 150));
            c.drawRoundRect(r, dp(10), dp(10), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(Color.rgb(190, 170, 255));
            c.drawRoundRect(r, dp(10), dp(10), paint);
            paint.setStyle(Paint.Style.FILL);
            text(c, label, r.centerX(), r.centerY() + dp(6), dp(16), C_WHITE, Paint.Align.CENTER);
        }

        private void drawBanner(Canvas c) {
            long now = System.currentTimeMillis();
            if (now >= bannerUntil) return;
            float left = (bannerUntil - now) / 1000f;
            float a = Math.min(1f, left / 0.7f) * Math.min(1f, (now - bannerStart) / 250f);
            int alpha = (int) (255 * clampf(a, 0f, 1f));
            float cy = vpT + (vpB - vpT) * 0.30f;
            boolean extra = bannerExtra.length() > 0;
            px.setColor(Color.argb((int) (150 * clampf(a, 0f, 1f)), 0, 0, 0));
            c.drawRect(0, cy - dp(34) - (extra ? dp(20) : 0f), viewW, cy + dp(26), px);
            if (extra) {
                textFit(c, bannerExtra, viewW / 2f, cy - dp(34), dp(14), Color.argb(alpha, 255, 170, 70),
                        Paint.Align.CENTER, viewW - dp(24));
            }
            textFit(c, bannerTitle, viewW / 2f, cy, dp(26), Color.argb(alpha, 255, 224, 90),
                    Paint.Align.CENTER, viewW - dp(24));
            textFit(c, bannerSub, viewW / 2f, cy + dp(18), dp(14), Color.argb(alpha, 230, 230, 245),
                    Paint.Align.CENTER, viewW - dp(24));
        }

        // ---------- pantallas ----------
        private void drawBigButton(Canvas c, RectF r, String label) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(88, 66, 150));
            c.drawRoundRect(r, dp(12), dp(12), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(3));
            paint.setColor(Color.rgb(190, 170, 255));
            c.drawRoundRect(r, dp(12), dp(12), paint);
            paint.setStyle(Paint.Style.FILL);
            text(c, label, r.centerX(), r.centerY() + dp(7), dp(20), C_WHITE, Paint.Align.CENTER);
        }

        private void drawMenu(Canvas c) {
            float cx = viewW / 2f;
            float tsize = Math.min(dp(36), viewW * 0.10f);
            text(c, "PIXEL DUNGEON", cx, viewH * 0.17f, tsize, Color.rgb(190, 130, 255), Paint.Align.CENTER);
            textFit(c, "Atraviesa " + MAX_DEPTH + " pisos en " + ((MAX_DEPTH + 4) / 5) + " regiones", cx, viewH * 0.17f + dp(26), dp(14),
                    C_WHITE, Paint.Align.CENTER, viewW - dp(24));
            textFit(c, "Derrota al " + E_NAME[E_BOSS] + " y a la " + E_NAME[E_QUEEN], cx, viewH * 0.17f + dp(44), dp(14),
                    C_WHITE, Paint.Align.CENTER, viewW - dp(24));
            float s = Math.min(dp(72), viewH * 0.13f);
            float gap = s * 0.3f;
            float x = cx - (s * 3 + gap * 2) / 2f;
            float y = viewH * 0.17f + dp(62);
            float bob = (float) Math.sin(time * 3f) * s * 0.04f;
            drawSprite(c, SPR_PLAYER, x, y + bob, s, 0, false);
            drawSprite(c, SPR_BOSS, x + s + gap, y - bob, s, 0, true);
            drawSprite(c, SPR_QUEEN, x + (s + gap) * 2, y + bob, s, 0, true);
            if (bestScore > 0) {
                text(c, "Récord: " + bestScore + " pts · piso " + bestDepth, cx, btnPlay.top - dp(14), dp(13),
                        C_YELLOW, Paint.Align.CENTER);
            }
            drawBigButton(c, btnPlay, "JUGAR");
            drawBtnBase(c, btnSoundMenu, false, true);
            drawSpeaker(c, btnSoundMenu, soundOn);
            float hy = btnPlay.bottom + dp(22);
            float maxW = viewW - dp(20);
            textFit(c, "Toca el mapa o usa la cruceta para moverte", cx, hy, dp(11), C_GRAY, Paint.Align.CENTER, maxW);
            textFit(c, "Camina contra un enemigo para atacarlo", cx, hy + dp(16), dp(11), C_GRAY, Paint.Align.CENTER, maxW);
            textFit(c, "Compra en la tienda y dispara de lejos", cx, hy + dp(32), dp(11), C_GRAY, Paint.Align.CENTER, maxW);
            textFit(c, "Pellizca para zoom · arrastra para mirar", cx, hy + dp(48), dp(11), C_GRAY, Paint.Align.CENTER, maxW);
        }

        private void drawEnd(Canvas c) {
            boolean win = state == VICTORY;
            float cx = viewW / 2f;
            float tsize = Math.min(dp(36), viewW * 0.10f);
            text(c, win ? "¡VICTORIA!" : "HAS MUERTO", cx, viewH * 0.16f, tsize,
                    win ? C_YELLOW : C_RED, Paint.Align.CENTER);
            textFit(c, win ? "Derrotaste " + bossAcc(bossTypeFor(MAX_DEPTH)) : "Caíste en el piso " + depth + " de " + MAX_DEPTH,
                    cx, viewH * 0.16f + dp(28), dp(14), C_WHITE, Paint.Align.CENTER, viewW - dp(24));
            float y = viewH * 0.16f + dp(62);
            float ls = dp(20);
            text(c, "Nivel " + level + "   Oro recogido " + goldEarned, cx, y, dp(14), C_WHITE, Paint.Align.CENTER);
            text(c, "Enemigos derrotados: " + kills, cx, y + ls, dp(14), C_WHITE, Paint.Align.CENTER);
            text(c, "Turnos: " + turns, cx, y + ls * 2, dp(14), C_WHITE, Paint.Align.CENTER);
            text(c, "PUNTUACIÓN: " + lastScore, cx, y + ls * 3 + dp(8), dp(18), C_YELLOW, Paint.Align.CENTER);
            if (newRecord) {
                text(c, "¡NUEVO RÉCORD!", cx, y + ls * 4 + dp(10), dp(14), C_ORANGE, Paint.Align.CENTER);
            }
            drawBigButton(c, btnRetry, "REINTENTAR");
            drawBigButton(c, btnMenu, "MENÚ");
        }

        // =====================================================================
        //  ENTRADA TACTIL
        // =====================================================================
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            synchronized (lock) {
                scaleDetector.onTouchEvent(e);
                int action = e.getActionMasked();
                int idx = e.getActionIndex();
                switch (action) {
                    case MotionEvent.ACTION_DOWN:
                    case MotionEvent.ACTION_POINTER_DOWN:
                        pointerDown(e.getPointerId(idx), e.getX(idx), e.getY(idx));
                        break;
                    case MotionEvent.ACTION_MOVE:
                        for (int i = 0; i < e.getPointerCount(); i++) {
                            pointerMove(e.getPointerId(i), e.getX(i), e.getY(i));
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_POINTER_UP:
                        pointerUp(e.getPointerId(idx), e.getX(idx), e.getY(idx));
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        dpadPointer = -1;
                        heldDir = -1;
                        mapPointer = -1;
                        break;
                    default:
                        break;
                }
            }
            return true;
        }

        private int dpadDirAt(float x, float y) {
            for (int i = 0; i < 4; i++) if (dirBtns[i] != null && dirBtns[i].contains(x, y)) return i;
            return -1;
        }

        private void pointerDown(int id, float x, float y) {
            if (btnPlay == null) return;
            long now = System.currentTimeMillis();
            if (state == MENU) {
                if (btnSoundMenu.contains(x, y)) toggleSound();
                else if (btnPlay.contains(x, y)) newGame();
                return;
            }
            if (state == DEAD || state == VICTORY) {
                if (now - stateSince < 700) return;
                if (btnRetry.contains(x, y)) {
                    newGame();
                } else if (btnMenu.contains(x, y)) {
                    snd(RetroSfx.CLICK);
                    state = MENU;
                    stateSince = now;
                }
                return;
            }
            if (pendingState >= 0) return;
            if (showMap) {
                showMap = false;
                return;
            }
            if (shopOpen) {
                shopTouch(x, y);
                return;
            }
            if (btnSound.contains(x, y)) {
                btnFlashUntil[BTN_SOUND] = now + 120;
                toggleSound();
                return;
            }
            int d = dpadDirAt(x, y);
            if (d >= 0) {
                dpadPointer = id;
                heldDir = d;
                autoWalking = false;
                tryMove(DX[d], DY[d]);
                nextRepeatAt = now + REPEAT_FIRST_MS;
                return;
            }
            if (btnPotion.contains(x, y)) {
                btnFlashUntil[BTN_POTION] = now + 120;
                autoWalking = false;
                usePotion();
                return;
            }
            if (btnWait.contains(x, y)) {
                btnFlashUntil[BTN_WAIT] = now + 120;
                autoWalking = false;
                waitTurn();
                return;
            }
            if (btnFire.contains(x, y)) {
                btnFlashUntil[BTN_FIRE] = now + 120;
                autoWalking = false;
                fireNearest();
                return;
            }
            if (btnMap.contains(x, y)) {
                btnFlashUntil[BTN_MAP] = now + 120;
                showMap = true;
                snd(RetroSfx.CLICK);
                return;
            }
            if (y >= vpT && y <= vpB) {
                if (mapPointer == -1) {
                    mapPointer = id;
                    downX = lastX = x;
                    downY = lastY = y;
                    dragging = false;
                    tapCancelled = false;
                } else {
                    tapCancelled = true;
                }
            }
        }

        private void pointerMove(int id, float x, float y) {
            if (state != PLAYING) return;
            long now = System.currentTimeMillis();
            if (id == dpadPointer) {
                int d = dpadDirAt(x, y);
                if (d != heldDir) {
                    heldDir = d;
                    if (d >= 0 && pendingState < 0) {
                        tryMove(DX[d], DY[d]);
                        nextRepeatAt = now + REPEAT_FIRST_MS;
                    }
                }
                return;
            }
            if (id == mapPointer) {
                float slop = dp(10);
                if (!dragging && (Math.abs(x - downX) > slop || Math.abs(y - downY) > slop)) {
                    dragging = true;
                }
                if (dragging && !tapCancelled && !scaleDetector.isInProgress()) {
                    camX = clampf(camX - (x - lastX) / tile, 0f, MAP_W);
                    camY = clampf(camY - (y - lastY) / tile, 0f, MAP_H);
                    camFree = true;
                }
                lastX = x;
                lastY = y;
            }
        }

        private void pointerUp(int id, float x, float y) {
            if (id == dpadPointer) {
                dpadPointer = -1;
                heldDir = -1;
            }
            if (id == mapPointer) {
                boolean tap = !dragging && !tapCancelled && !scaleDetector.isInProgress();
                mapPointer = -1;
                if (tap && state == PLAYING && pendingState < 0 && !showMap) mapTap(x, y);
            }
        }

        private void mapTap(float x, float y) {
            int tx = (int) Math.floor((x - mapOx) / (float) tile);
            int ty = (int) Math.floor((y - mapOy) / (float) tile);
            if (!inside(tx, ty)) return;
            if (tx == playerX && ty == playerY) {
                autoWalking = false;
                waitTurn();
                return;
            }
            int dx = tx - playerX, dy = ty - playerY;
            if (Math.abs(dx) + Math.abs(dy) == 1) {
                autoWalking = false;
                tryMove(dx, dy);
                return;
            }
            Enemy tgt = enemyAt(tx, ty);
            if (tgt != null && visible[tx][ty] && rangedPower > 0) {
                autoWalking = false;
                if (rangedImmune(tgt)) {
                    say("¡Su coraza desvía las flechas!", C_ORANGE);
                    sndLimited(RetroSfx.CLANG, 400);
                    return;
                }
                if (ammo <= 0) {
                    say("Sin munición", C_ORANGE);
                sndLimited(RetroSfx.ERROR, 500);
                    return;
                }
                if (canShoot(tgt)) {
                    fireAt(tgt);
                    return;
                }
            }
            if (!explored[tx][ty]) {
                say("Aún no has explorado esa zona", C_GRAY);
                return;
            }
            startAutoPath(tx, ty);
        }

        // =====================================================================
        //  CLASES AUXILIARES
        // =====================================================================
        private static class Room {
            final int x, y, w, h;

            Room(int x, int y, int w, int h) {
                this.x = x;
                this.y = y;
                this.w = w;
                this.h = h;
            }

            int cx() {
                return x + w / 2;
            }

            int cy() {
                return y + h / 2;
            }

            boolean intersects(Room r, int pad) {
                return x - pad < r.x + r.w && x + w + pad > r.x
                        && y - pad < r.y + r.h && y + h + pad > r.y;
            }
        }

        private static class Enemy {
            int x, y, type, hp, maxHp, atk, xp, counter;
            int aim, aimX, aimY, mode;   // apuntado enemigo (aim>0) y fase de la reina (0 tierra, 1 aire)
            float vx, vy, energy, bumpX, bumpY, bumpT, flash, phase;
            boolean awake;
        }

        private static class Item {
            int x, y, type, power;
            String name;
        }

        private static class FloatText {
            float x, y, life;
            String text;
            int color;
        }

        private static class Shop {
            int x, y;
            final ArrayList<Offer> offers = new ArrayList<Offer>();
        }

        private static class Offer {
            int kind, price, stock, power, range;
            String name;
        }

        private static class Shot {
            float x0, y0, x1, y1, t, dur;
            int color;
        }

        private static class LogMsg {
            String text;
            int color;
            long time;
        }
    }
}