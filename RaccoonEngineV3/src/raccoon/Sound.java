package raccoon;

import javax.sound.sampled.*;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One playing sound.
 *
 * Java takes up to a tenth of a second to open a sound, and 2 whole seconds to close one that
 * is still playing. So all of that happens on background threads, and the game never waits.
 */
public class Sound implements AutoCloseable {
    private static final ExecutorService background = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "sound_thread");
        thread.setDaemon(true);   // doesn't keep the game open
        return thread;
    });

    private Clip clip;
    private boolean looping;
    private volatile float volume;
    /** Has it ended, or been told to stop? */
    private volatile boolean ended = false;
    
    public Sound(File file, boolean loop, float volume) {
        this.looping = loop;
        this.volume = Math.max(0.0f, Math.min(1.0f, volume));
        background.execute(() -> {
            try {
                playStream(AudioSystem.getAudioInputStream(file));
            } catch (Exception e) {
                reportFailure(e);
            }
        });
    }

    /**
     * Plays straight from WAV bytes in memory. This is the path the engine
     * actually uses, because assets can come out of a data.rpk where there is
     * no File to point at.
     */
    public Sound(byte[] wav_bytes, boolean loop, float volume) {
        this.looping = loop;
        this.volume = Math.max(0.0f, Math.min(1.0f, volume));
        background.execute(() -> {
            try {
                // AudioSystem needs mark/reset to sniff the format, hence the buffer.
                playStream(AudioSystem.getAudioInputStream(
                        new BufferedInputStream(new ByteArrayInputStream(wav_bytes))));
            } catch (Exception e) {
                reportFailure(e);
            }
        });
    }

    private synchronized void playStream(AudioInputStream audio_stream) {
        if (ended) return;   // stopped before it could start
        try {
            clip = AudioSystem.getClip();
            clip.open(audio_stream);
            
            applyVolume();
            if (!looping) {
                clip.addLineListener(event -> {
                    if (event.getType() == LineEvent.Type.STOP && !clip.isRunning()) {
                        close(); 
                    }
                });
            }
            
            if (looping) {
                clip.loop(Clip.LOOP_CONTINUOUSLY);
            }
            
            clip.start();
        } catch (Exception e) {
            // Catch broadly on purpose. A machine with no sound device makes
            // AudioSystem.getClip() throw IllegalArgumentException, which is
            // not a LineUnavailableException - letting that escape would take
            // down whichever Lua script asked for the sound. A game with no
            // audio should keep running, just silently.
            reportFailure(e);
        }
    }

    private void reportFailure(Exception e) {
        System.err.println("[Sound] Could not play audio (" + e.getClass().getSimpleName()
                + ": " + e.getMessage() + "). Continuing without sound.");
        clip = null;
        ended = true;
    }

    /** True until the sound has ended or was stopped. */
    public boolean isPlaying() {
        return !ended;
    }
    
    public void setVolume(float volume) {
        this.volume = Math.max(0.0f, Math.min(1.0f, volume));
        background.execute(this::applyVolume);
    }

    private synchronized void applyVolume() {
        if (clip != null && !ended && clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
            FloatControl volume_control = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
            float dB = volumeToDecibels(this.volume, volume_control.getMinimum(), volume_control.getMaximum());
            volume_control.setValue(dB);
        }
    }
    
    private float volumeToDecibels(float volume, float min, float max) {
        if (volume <= 0) {
            return min;
        }
        return (float) (min + (max - min) * Math.pow(volume, 2));
    }
    
    public float getVolume() {
        return volume;
    }
    
    public void stopSound() {
        close();
    }
    
    @Override
    public void close() {
        if (ended) return;
        ended = true;
        background.execute(this::closeClip);
    }

    private synchronized void closeClip() {
        if (clip != null) {
            clip.stop();
            clip.close();
        }
    }
}
