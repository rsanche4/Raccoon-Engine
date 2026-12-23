package raccoon;

import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.LockSupport;

import javax.swing.JPanel;

public class Main implements Runnable {

	public static int frame_num = 0;
	public static int GAME_WID = 640;
    public static int GAME_HEI = 480;
    public static int MAX_FPS = 60;
    public static int cores = Runtime.getRuntime().availableProcessors();
    public static ExecutorService executor_threads = Executors.newFixedThreadPool(cores);
    private Thread thread;
    private boolean running;
    private int[] game_pixels = new int[GAME_WID * GAME_HEI];
    private Renderer renderer;
    private Camera camera;
    private Screen screen;
    public static final long start_time = System.currentTimeMillis();

    public Main(Renderer renderer) {
        this.renderer = renderer;
        thread = new Thread(this, "game_loop_thread");
    	// Builds the asset catalog only. Assets themselves load when first used.
        ResourceManager.index();
        camera = new Camera();
        JPanel panel = ((JavaSwingRenderer) renderer).panel;
        panel.addKeyListener(camera);
        panel.addMouseListener(camera);
        panel.addMouseMotionListener(camera);
        panel.addMouseWheelListener(camera);
        // The game has the mouse for as long as its window is in front.
        panel.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                camera.captureMouse(panel);
            }

            @Override
            public void focusLost(FocusEvent e) {
                camera.releaseMouse(panel);
                camera.releaseKeys();
            }
        });
        if (panel.isFocusOwner()) camera.captureMouse(panel);
        panel.setFocusable(true);
        panel.requestFocusInWindow();
        screen = new Screen();
        running = true;
        thread.start();
    }

    private void render() {
    	renderer.render(game_pixels);
    }

    @Override
    public void run() {
        final double targetFPS = MAX_FPS;
        final double nsPerFrame = 1_000_000_000.0 / targetFPS;
        long lastTime = System.nanoTime();
        double delta = 0;
        while (running) {
            long now = System.nanoTime();
            delta += (now - lastTime) / nsPerFrame;
            lastTime = now;
            boolean updated = false;
            while (delta >= 1) {
                update();
                delta--;
                updated = true;
            }
            if (updated) render();
            else LockSupport.parkNanos(1_000_000);   // rest 1 ms instead of spinning
        }
    }

    private void update() {
    	screen.update(frame_num, game_pixels);
        camera.update();
        frame_num++;
    }

    public static void main(String[] args) {
        // "--pack" writes data/ out as a single data.rpk and exits.
        boolean pack_only = false;
        for (String arg : args) {
            if (arg.equals("--pack")) {
                pack_only = true;
            }
        }
        if (pack_only) {
            Table.init();
            ResourceManager.pack_into_rpk = true;
            ResourceManager.index();
            System.out.println("[Main] Pack complete.");
            return;
        }

        Table.init();
        Renderer renderer = new JavaSwingRenderer();
        new Main(renderer);
    }
}