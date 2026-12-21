package cu.lazaroysr96.classicgames;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

import java.util.HashMap;
import java.util.Random;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Efectos de sonido sintetizados. Cada sonido se genera una vez (se guarda en
 * cache) y se reproduce en un pool pequeno de hilos; el AudioTrack siempre se
 * libera al terminar (la version anterior no lo hacia y terminaba agotando los
 * recursos de audio).
 */
public class SoundSynth {

    private static final int RATE = 22050;

    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(
            1, 3, 5L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(6),
            new ThreadPoolExecutor.DiscardPolicy());
    private final HashMap<String, short[]> cache = new HashMap<String, short[]>();
    private final Random noise = new Random(1);
    private volatile boolean enabled = true;

    public void setEnabled(boolean e) {
        enabled = e;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void release() {
        pool.shutdownNow();
    }

    public void select() { play("select"); }
    public void swap() { play("swap"); }
    public void invalid() { play("invalid"); }
    public void special() { play("special"); }
    public void boom() { play("boom"); }
    public void win() { play("win"); }
    public void lose() { play("lose"); }
    public void click() { play("click"); }

    public void match(int chain) {
        play("match" + Math.max(1, Math.min(chain, 6)));
    }

    // ------------------------------------------------------------------

    private void play(final String key) {
        if (!enabled) return;
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    short[] pcm = buffer(key);
                    if (pcm != null) playBuffer(pcm);
                }
            });
        } catch (RuntimeException ignored) {
        }
    }

    private void playBuffer(short[] pcm) {
        AudioTrack track = null;
        try {
            track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    pcm.length * 2, AudioTrack.MODE_STATIC);
            track.write(pcm, 0, pcm.length);
            track.play();
            Thread.sleep(pcm.length * 1000L / RATE + 60);
        } catch (Exception e) {
            // sin audio disponible: se ignora
        } finally {
            if (track != null) {
                try {
                    track.stop();
                } catch (Exception ignored) {
                }
                try {
                    track.release();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private short[] buffer(String key) {
        synchronized (cache) {
            short[] b = cache.get(key);
            if (b == null) {
                b = build(key);
                cache.put(key, b);
            }
            return b;
        }
    }

    private short[] build(String key) {
        if (key.equals("select")) return tone(700, 900, 60, 0.30);
        if (key.equals("swap")) return tone(300, 450, 80, 0.30);
        if (key.equals("invalid")) return tone(220, 150, 150, 0.30);
        if (key.equals("click")) return tone(520, 520, 35, 0.30);
        if (key.equals("special")) {
            return concat(tone(600, 620, 60, 0.35), tone(800, 820, 60, 0.35), tone(1050, 1100, 110, 0.35));
        }
        if (key.equals("boom")) return buildBoom();
        if (key.equals("win")) {
            return concat(tone(523.25, 523.25, 130, 0.40), tone(659.25, 659.25, 130, 0.40),
                    tone(783.99, 783.99, 130, 0.40), tone(1046.5, 1046.5, 320, 0.40));
        }
        if (key.equals("lose")) {
            return concat(tone(400, 400, 170, 0.40), tone(350, 350, 170, 0.40),
                    tone(300, 300, 170, 0.40), tone(200, 190, 320, 0.40));
        }
        if (key.startsWith("match")) {
            int n = key.charAt(5) - '0';
            double base = 480 + 70 * n;
            return concat(tone(base, base * 1.45, 80, 0.38), tone(base * 1.26, base * 1.9, 120, 0.38));
        }
        return null;
    }

    private static short[] tone(double f0, double f1, int ms, double vol) {
        int n = ms * RATE / 1000;
        short[] out = new short[n];
        double phase = 0;
        int attack = Math.max(1, RATE / 200);
        int release = Math.max(1, RATE / 200);
        for (int i = 0; i < n; i++) {
            double f = f0 + (f1 - f0) * i / (double) n;
            phase += 2.0 * Math.PI * f / RATE;
            double env = Math.min(1.0, i / (double) attack) * Math.exp(-2.5 * i / (double) n);
            if (i > n - release) env *= (n - i) / (double) release;
            out[i] = (short) (Math.sin(phase) * 32767 * vol * env);
        }
        return out;
    }

    private short[] buildBoom() {
        int n = 300 * RATE / 1000;
        short[] out = new short[n];
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double t = i / (double) n;
            double env = Math.exp(-5.0 * t);
            phase += 2.0 * Math.PI * (160 - 110 * t) / RATE;
            double v = (noise.nextDouble() * 2 - 1) * 0.55 + Math.sin(phase) * 0.55;
            out[i] = (short) (v * env * 32767 * 0.55);
        }
        return out;
    }

    private static short[] concat(short[]... parts) {
        int total = 0;
        for (short[] p : parts) total += p.length;
        short[] out = new short[total];
        int pos = 0;
        for (short[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }
}
