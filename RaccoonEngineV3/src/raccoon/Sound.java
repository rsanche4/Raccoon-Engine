package raccoon;

import javax.sound.sampled.*;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One sound file, kept open so it can start at once. Never close a clip that is still playing: Java can
 * take 2 seconds for that, and other sounds have to wait. All the work is done in the background, in order.
 */
public class Sound {
    private static final int MOST_AT_ONCE = 4;
    private static final ExecutorService background = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "sound_thread");
        thread.setDaemon(true);   // doesn't keep the game open
        return thread;
    });

    private final String name;
    /** A sound that is played again before it has ended gets another clip, so the two overlap. */
    private final List<Clip> clips = new ArrayList<>();
    private boolean looping = false;

    public Sound(String name) {
        this.name = name;
    }

    public void play(boolean loop, float volume) {
        background.execute(() -> {
            try {
                if (loop || looping) stopClips();
                looping = loop;
                Clip clip = freeClip();
                if (clip == null) return;
                applyVolume(clip, volume);
                clip.setFramePosition(0);
                clip.loop(loop ? Clip.LOOP_CONTINUOUSLY : 0);
                // It says it is active a moment later. Wait for that, or unload() could close it.
                for (int i = 0; i < 50 && !clip.isActive(); i++) Thread.sleep(1);
            } catch (Exception e) {
                // Without a sound device, the game goes on in silence.
                System.err.println("[Sound] Could not play audio (" + e.getClass().getSimpleName()
                        + ": " + e.getMessage() + "). Continuing without sound.");
            }
        });
    }

    /** A clip that isn't playing, or null if there are too many already. */
    private Clip freeClip() throws Exception {
        for (Clip clip : clips) {
            if (!clip.isActive()) return clip;
        }
        if (clips.size() == MOST_AT_ONCE) return null;
        Clip clip = AudioSystem.getClip();
        // AudioSystem needs mark/reset to sniff the format, hence the buffer.
        clip.open(AudioSystem.getAudioInputStream(new BufferedInputStream(new ByteArrayInputStream(ResourceManager.getSoundBytes(name)))));
        clips.add(clip);
        return clip;
    }

    public void stop() {
        background.execute(this::stopClips);
    }

    /** Frees the memory it uses, except for what is playing. It can still be played again. */
    public void unload() {
        background.execute(() -> {
            clips.removeIf(clip -> {
                if (clip.isActive()) return false;
                clip.close();
                return true;
            });
            ResourceManager.sounds.remove(name);
        });
    }

    private void stopClips() {
        boolean was_playing = false;
        for (Clip clip : clips) {
            was_playing |= clip.isActive();
            clip.stop();
        }
        if (!was_playing) return;
        try {
            Thread.sleep(20);   // a clip started again right after stop() often stays silent
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public void setVolume(float volume) {
        background.execute(() -> clips.forEach(clip -> applyVolume(clip, volume)));
    }

    private static void applyVolume(Clip clip, float volume) {
        if (!clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) return;
        FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
        float v = Math.max(0.0f, Math.min(1.0f, volume));
        gain.setValue(gain.getMinimum() + (gain.getMaximum() - gain.getMinimum()) * v * v);
    }
}
