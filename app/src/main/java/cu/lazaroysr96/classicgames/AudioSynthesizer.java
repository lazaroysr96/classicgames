package cu.lazaroysr96.classicgames;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

public class AudioSynthesizer {
    private Thread workerThread;
    private boolean isRunning = false;

    public void start() {
        isRunning = true;
    }

    public void stop() {
        isRunning = false;
    }

    public void playSound(final double freqStart, final double freqEnd, final int durationMs, final double volume) {
        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						int sampleRate = 44100;
						int numSamples = (durationMs * sampleRate) / 1000;
						byte[] generatedSnd = new byte[2 * numSamples];

						double freq = freqStart;
						double freqStep = (freqEnd - freqStart) / numSamples;

						for (int i = 0; i < numSamples; ++i) {
							double angle = (i / (double) sampleRate) * 2.0 * Math.PI * freq;
							short val = (short) (Math.sin(angle) * 32767 * volume);
							generatedSnd[2 * i] = (byte) (val & 0x00ff);
							generatedSnd[2 * i + 1] = (byte) ((val & 0xff00) >>> 8);
							freq += freqStep;
						}

						AudioTrack audioTrack = new AudioTrack(
							AudioManager.STREAM_MUSIC,
							sampleRate,
							AudioFormat.CHANNEL_OUT_MONO,
							AudioFormat.ENCODING_PCM_16BIT,
							generatedSnd.length,
							AudioTrack.MODE_STATIC
						);
						audioTrack.write(generatedSnd, 0, generatedSnd.length);
						audioTrack.play();
					} catch (Exception e) {
						e.printStackTrace();
					}
				}
			}).start();
    }
}

