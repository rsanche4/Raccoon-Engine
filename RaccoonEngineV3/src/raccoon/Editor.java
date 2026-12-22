package raccoon;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import javax.swing.*;

/**
 * The map editor. Run this class instead of Main to edit a game rather than play it.
 *
 *   left    - the game's maps. Click one to open it.
 *   top     - the game view: the open map, drawn by Screen exactly as the game draws it.
 *             Hold the right mouse button to look around. W A S D move, Space and Ctrl
 *             go up and down (the game's own fly mode, see Camera).
 *   bottom  - the map from above, +X to the right and +Z up. Click a cell to stand in it,
 *             at the height the player's eyes would be.
 *
 * Scripts never run in here, so whatever they add only shows up in the game itself (Play).
 *
 * THREADING: everything runs on Swing's own thread. A timer calls tick() 60 times a second.
 */
public class Editor {

	private final int[] game_pixels = new int[Main.GAME_WID * Main.GAME_HEI];
	private final BufferedImage game_image =
			new BufferedImage(Main.GAME_WID, Main.GAME_HEI, BufferedImage.TYPE_INT_RGB);
	/** One pixel per cell, in the average colour of its floor. null until a map is open. */
	private BufferedImage map_image = null;

	private final Screen screen = new Screen();
	private final Camera camera = new Camera();
	/** The running game started by Play, or null. */
	private Process game = null;

	private final JFrame frame = new JFrame("Raccoon Engine");
	private final DefaultListModel<String> map_names = new DefaultListModel<>();
	private final JList<String> map_list = new JList<>(map_names);
	private final JLabel status = new JLabel(" ");
	private final JPanel game_view = new JPanel() {
		@Override
		protected void paintComponent(Graphics g) {
			super.paintComponent(g);
			paintGameView(g);
		}
	};
	private final JPanel map_view = new JPanel() {
		@Override
		protected void paintComponent(Graphics g) {
			super.paintComponent(g);
			paintMapView(g);
		}
	};

	public static void main(String[] args) {
		Table.init();
		SwingUtilities.invokeLater(() -> new Editor());
	}

	private Editor() {
		Camera.jetpack = true;   // fly

		JToolBar tools = new JToolBar();
		tools.setFloatable(false);
		addButton(tools, "Open game folder", () -> chooseGameFolder());
		addButton(tools, "Play", () -> play());

		map_list.setFocusable(false);   // the keyboard always belongs to the game view
		map_list.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting() && map_list.getSelectedValue() != null) {
				openMap(map_list.getSelectedValue());
			}
		});

		listenToGameView();
		map_view.setBackground(Color.DARK_GRAY);
		map_view.addMouseListener(new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				game_view.requestFocusInWindow();
				standAt(e.getX(), e.getY());
			}
		});

		JSplitPane views = new JSplitPane(JSplitPane.VERTICAL_SPLIT, game_view, map_view);
		views.setResizeWeight(0.6);
		JSplitPane all = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(map_list), views);
		all.setDividerLocation(180);

		frame.add(tools, BorderLayout.NORTH);
		frame.add(all, BorderLayout.CENTER);
		frame.add(status, BorderLayout.SOUTH);
		frame.setSize(1100, 900);
		frame.setLocationRelativeTo(null);
		frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
		frame.setVisible(true);
		views.setDividerLocation(0.6);
		game_view.requestFocusInWindow();

		if (new File(ResourceManager.game_folder, "data").isDirectory()) {
			openGame(ResourceManager.game_folder);
		} else {
			chooseGameFolder();
		}
		new Timer(1000 / Main.MAX_FPS, e -> tick()).start();
	}

	private void addButton(JToolBar tools, String text, Runnable action) {
		JButton button = new JButton(text);
		button.setFocusable(false);
		button.addActionListener(e -> action.run());
		tools.add(button);
	}

	/** Passes the keyboard, and the mouse while its right button is down, on to the Camera. */
	private void listenToGameView() {
		game_view.setBackground(Color.BLACK);
		game_view.setFocusable(true);
		game_view.addKeyListener(camera);
		game_view.addMouseMotionListener(camera);
		game_view.addMouseListener(new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				game_view.requestFocusInWindow();
				if (SwingUtilities.isRightMouseButton(e)) camera.mousePressed(e);
			}
			@Override
			public void mouseReleased(MouseEvent e) {
				if (!SwingUtilities.isRightMouseButton(e)) return;
				camera.mouseReleased(e);
				camera.releaseMouse(game_view);
			}
		});
		game_view.addFocusListener(new FocusAdapter() {
			@Override
			public void focusLost(FocusEvent e) {
				camera.releaseKeys();
				camera.releaseMouse(game_view);
			}
		});
	}

	// ===================================================== opening games and maps

	private void chooseGameFolder() {
		JFileChooser chooser = new JFileChooser(ResourceManager.game_folder);
		chooser.setDialogTitle("Choose the folder that has data in it");
		chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
		if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
			openGame(chooser.getSelectedFile());
		}
	}

	private void openGame(File folder) {
		map_names.clear();
		map_image = null;
		Screen.cells = null;
		ResourceManager.unloadAll();
		ResourceManager.game_folder = folder;
		frame.setTitle("Raccoon Engine - " + folder);
		try {
			ResourceManager.index();
		} catch (RuntimeException e) {
			showError(e.getMessage());
			return;
		}
		ArrayList<String> names = new ArrayList<>();
		for (ResourceManager.AssetEntry entry : ResourceManager.catalog.values()) {
			if (entry.folder.equals(ResourceManager.FOLDER_MAPS)) names.add(entry.name);
		}
		Collections.sort(names);
		map_names.addAll(names);
		map_list.setSelectedIndex(0);   // opens the first map, if there is one
	}

	private void openMap(String name) {
		ResourceManager.unload(name);   // read the file again, it may have changed
		byte[] data = ResourceManager.getBytes(name);
		if (data == null) {
			showError("Could not read " + name + ".");
			return;
		}
		try {
			Screen.installWorld(Rmap.read(data));
		} catch (IOException e) {
			showError("Could not open " + name + ": " + e.getMessage());
			return;
		}
		makeMapImage();
		standIn(Screen.map_width / 2, Screen.map_height / 2);
	}

	private void showError(String message) {
		JOptionPane.showMessageDialog(frame, message, "Raccoon Engine", JOptionPane.ERROR_MESSAGE);
	}

	// ======================================================================= play

	/** Starts the game as its own program, so nothing it does can take the editor down. */
	private void play() {
		if (game != null && game.isAlive()) return;
		// The game runs inside the game folder, so the class path has to be absolute.
		ArrayList<String> class_path = new ArrayList<>();
		for (String part : System.getProperty("java.class.path").split(File.pathSeparator)) {
			class_path.add(new File(part).getAbsolutePath());
		}
		try {
			game = new ProcessBuilder(System.getProperty("java.home") + "/bin/java",
					"-cp", String.join(File.pathSeparator, class_path), "raccoon.Main")
					.directory(ResourceManager.game_folder).inheritIO().start();
		} catch (IOException e) {
			showError("Could not start the game: " + e.getMessage());
		}
	}

	// ================================================================== the views

	private void tick() {
		camera.update();
		try {
			screen.drawWorld(game_pixels);
			status.setText(String.format(" x %.2f   y %.2f   z %.2f   direction %.2f",
					Camera.player_x, Camera.player_y, Camera.player_z, Camera.direction_rad));
		} catch (RuntimeException e) {
			status.setText(" " + e.getMessage());   // a sprite image with the wrong size, say
		}
		game_view.repaint();
		map_view.repaint();
	}

	private void paintGameView(Graphics g) {
		int[] pixels = ((DataBufferInt) game_image.getRaster().getDataBuffer()).getData();
		for (int i = 0; i < pixels.length; i++) {
			pixels[i] = Table.PALETTE[Math.max(0, game_pixels[i])];
		}
		double scale = Math.min(game_view.getWidth() / (double) Main.GAME_WID,
				game_view.getHeight() / (double) Main.GAME_HEI);
		int w = (int) (Main.GAME_WID * scale);
		int h = (int) (Main.GAME_HEI * scale);
		g.drawImage(game_image, (game_view.getWidth() - w) / 2, (game_view.getHeight() - h) / 2, w, h, null);
	}

	/** How many pixels wide a cell is in the map view: as big as fits. */
	private double cellSize() {
		return Math.min(map_view.getWidth() / (double) Screen.map_width,
				map_view.getHeight() / (double) Screen.map_height);
	}

	/** Map view pixel of a world position. Z grows up, but pixel rows grow down. */
	private int viewX(double x) {
		return (int) (map_view.getWidth() / 2.0 + (x - Screen.map_width / 2.0) * cellSize());
	}

	private int viewY(double z) {
		return (int) (map_view.getHeight() / 2.0 - (z - Screen.map_height / 2.0) * cellSize());
	}

	private void paintMapView(Graphics g) {
		if (map_image == null) return;
		int left = viewX(0);
		int top = viewY(Screen.map_height);
		g.drawImage(map_image, left, top, viewX(Screen.map_width) - left, viewY(0) - top, null);

		if (cellSize() >= 4) {   // any smaller and the lines would cover everything
			g.setColor(Color.ORANGE);
			for (int z = 0; z < Screen.map_height; z++) {
				for (int x = 0; x < Screen.map_width; x++) {
					if (hasWall(x, z, 0)) g.drawLine(viewX(x), viewY(z), viewX(x), viewY(z + 1));
					if (hasWall(x, z, 1)) g.drawLine(viewX(x), viewY(z), viewX(x + 1), viewY(z));
				}
			}
		}

		g.setColor(Color.YELLOW);
		for (Sprite s : ResourceManager.sprites.values()) {
			g.fillOval(viewX(s.sprite_x_pos) - 3, viewY(s.sprite_z_pos) - 3, 6, 6);
		}

		g.setColor(Color.RED);
		int x = viewX(Camera.player_x);
		int y = viewY(Camera.player_z);
		g.fillOval(x - 4, y - 4, 8, 8);
		g.drawLine(x, y, x + (int) (20 * Math.cos(Camera.direction_rad)),
				y - (int) (20 * Math.sin(Camera.direction_rad)));
	}

	/** Do the heights change at this grid line, or does it have edge settings? See Screen.lineSlot. */
	private boolean hasWall(int x, int z, int orientation) {
		if (Screen.isOuterLine(Screen.map_width, Screen.map_height, x, z, orientation)) return true;
		if (Screen.verticals[Screen.lineIndex(x, z, orientation)] != null) return true;
		int here = z * Screen.map_width + x;
		Cell a = Screen.cells[here];
		Cell b = Screen.cells[orientation == 0 ? here - 1 : here - Screen.map_width];
		return a.floor_height != b.floor_height || a.ceil_height != b.ceil_height;
	}

	private void makeMapImage() {
		map_image = new BufferedImage(Screen.map_width, Screen.map_height, BufferedImage.TYPE_INT_RGB);
		HashMap<String, Integer> averages = new HashMap<>();
		for (int z = 0; z < Screen.map_height; z++) {
			for (int x = 0; x < Screen.map_width; x++) {
				Cell cell = Screen.cells[z * Screen.map_width + x];
				if (cell.floor_skip_texture) continue;   // stays black
				int color = averages.computeIfAbsent(cell.floor_texture, name -> averageColor(name));
				map_image.setRGB(x, Screen.map_height - 1 - z,
						Table.PALETTE[Table.SHADE_TABLE[cell.floor_brightness][color]]);
			}
		}
	}

	/** The palette index closest to a texture's average colour. */
	private int averageColor(String texture) {
		long r = 0, g = 0, b = 0, count = 1;   // starts at 1 so an empty image can't divide by 0
		for (int index : ResourceManager.getImage(texture).pixels) {
			if (index < 0) continue;
			int color = Table.PALETTE[index];
			r += (color >> 16) & 0xFF;
			g += (color >> 8) & 0xFF;
			b += color & 0xFF;
			count++;
		}
		return Table.findClosestColorIndex((int) (r / count), (int) (g / count), (int) (b / count));
	}

	// ================================================================== the camera

	/** Stands in the cell under a map view pixel, if there is one. */
	private void standAt(int view_x, int view_y) {
		if (map_image == null) return;
		int x = (int) Math.floor((view_x - viewX(0)) / cellSize());
		int z = (int) Math.floor((viewY(0) - view_y) / cellSize());
		if (Screen.cellIndexAt(x, z) >= 0) standIn(x, z);
	}

	/** Puts the camera in the middle of a cell, at eye height. */
	private void standIn(int x, int z) {
		Camera.player_x = x + 0.5;
		Camera.player_z = z + 0.5;
		Camera.player_y = Screen.cells[z * Screen.map_width + x].floor_height + Camera.FLOOR_OFFSET;
	}
}
