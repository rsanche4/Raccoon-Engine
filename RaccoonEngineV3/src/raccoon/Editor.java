package raccoon;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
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
 *             go up and down (the game's own fly mode, see Camera). Click a sprite to
 *             select it, drag it along the floor, and turn the wheel to resize it.
 *   bottom  - the map from above, +X to the right and +Z up. Click a cell to stand in it,
 *             at the height the player's eyes would be. Sprites are the dots: click one to
 *             select it, or drag it.
 *   right   - the selected sprite's settings (SpritePanel).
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

	/** The open map. Screen shows these same cells, edges and sprites. null when none is open. */
	private Rmap.World world = null;
	private String map_name = null;
	/** Are there changes that Save hasn't written yet? */
	private boolean unsaved = false;

	/** The sprite the settings panel shows, or null. */
	Sprite selected = null;
	/** Is the left button holding the selected sprite? If so, how far from where it grabbed it. */
	private boolean dragging = false;
	private double grab_x;
	private double grab_y;
	/** Shown at the bottom of the window. */
	String message = "";

	private final Screen screen = new Screen();
	private final Camera camera = new Camera();
	/** The running game started by Play, or null. */
	private Process game = null;

	private final JFrame frame = new JFrame("Raccoon Engine");
	private final DefaultListModel<String> map_names = new DefaultListModel<>();
	private final JList<String> map_list = new JList<>(map_names);
	private final JLabel status = new JLabel(" ");
	private final SpritePanel sprite_panel = new SpritePanel(this);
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
		addButton(tools, "Save", () -> save());
		addButton(tools, "Play", () -> play());
		addButton(tools, "Add sprite", () -> addSprite());
		addButton(tools, "Delete sprite", () -> deleteSprite());
		frame.getRootPane().registerKeyboardAction(e -> save(),
				KeyStroke.getKeyStroke("ctrl S"), JComponent.WHEN_IN_FOCUSED_WINDOW);
		game_view.registerKeyboardAction(e -> deleteSprite(),
				KeyStroke.getKeyStroke("DELETE"), JComponent.WHEN_FOCUSED);

		map_list.setFocusable(false);   // the keyboard always belongs to the game view
		map_list.addListSelectionListener(e -> {
			String name = map_list.getSelectedValue();
			if (e.getValueIsAdjusting() || name == null || name.equals(map_name)) return;
			if (!okToLeave() || !openMap(name)) map_list.setSelectedValue(map_name, true);
		});

		listenToGameView();
		listenToMapView();

		JSplitPane views = new JSplitPane(JSplitPane.VERTICAL_SPLIT, game_view, map_view);
		views.setResizeWeight(0.6);
		JSplitPane all = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(map_list), views);
		all.setDividerLocation(180);

		frame.add(tools, BorderLayout.NORTH);
		frame.add(all, BorderLayout.CENTER);
		frame.add(sprite_panel, BorderLayout.EAST);
		frame.add(status, BorderLayout.SOUTH);
		frame.setSize(1300, 900);
		frame.setLocationRelativeTo(null);
		frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
		frame.addWindowListener(new WindowAdapter() {
			@Override
			public void windowClosing(WindowEvent e) {
				if (okToLeave()) System.exit(0);
			}
		});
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

	/**
	 * The keyboard, and the mouse while its right button is down, go to the Camera.
	 * The left button and the wheel are for sprites.
	 */
	private void listenToGameView() {
		game_view.setBackground(Color.BLACK);
		game_view.setFocusable(true);
		game_view.addKeyListener(camera);
		game_view.addMouseMotionListener(camera);
		MouseAdapter mouse = new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				game_view.requestFocusInWindow();
				if (SwingUtilities.isRightMouseButton(e)) camera.mousePressed(e);
				if (SwingUtilities.isLeftMouseButton(e)) grabInGameView(gameX(e.getX()), gameY(e.getY()));
			}
			@Override
			public void mouseDragged(MouseEvent e) {
				if (dragging) dragInGameView(gameX(e.getX()), gameY(e.getY()));
			}
			@Override
			public void mouseWheelMoved(MouseWheelEvent e) {
				if (selected == null) return;
				selected.sprite_length = Math.max(10, selected.sprite_length - 10 * e.getWheelRotation());
				spriteChanged();
			}
			@Override
			public void mouseReleased(MouseEvent e) {
				if (SwingUtilities.isLeftMouseButton(e)) dragging = false;
				if (!SwingUtilities.isRightMouseButton(e)) return;
				camera.mouseReleased(e);
				camera.releaseMouse(game_view);
			}
		};
		game_view.addMouseListener(mouse);
		game_view.addMouseMotionListener(mouse);
		game_view.addMouseWheelListener(mouse);
		game_view.addFocusListener(new FocusAdapter() {
			@Override
			public void focusLost(FocusEvent e) {
				camera.releaseKeys();
				camera.releaseMouse(game_view);
			}
		});
	}

	private void listenToMapView() {
		map_view.setBackground(Color.DARK_GRAY);
		MouseAdapter mouse = new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				game_view.requestFocusInWindow();
				if (world != null && SwingUtilities.isLeftMouseButton(e)) grabInMapView(e.getX(), e.getY());
			}
			@Override
			public void mouseDragged(MouseEvent e) {
				if (dragging) moveSelected(worldX(e.getX()) - grab_x, worldZ(e.getY()) - grab_y);
			}
			@Override
			public void mouseReleased(MouseEvent e) {
				dragging = false;
			}
		};
		map_view.addMouseListener(mouse);
		map_view.addMouseMotionListener(mouse);
	}

	// ============================================= opening and saving games and maps

	private void chooseGameFolder() {
		if (!okToLeave()) return;
		JFileChooser chooser = new JFileChooser(ResourceManager.game_folder);
		chooser.setDialogTitle("Choose the folder that has data in it");
		chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
		if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
			openGame(chooser.getSelectedFile());
		}
	}

	private void openGame(File folder) {
		select(null);
		world = null;
		map_name = null;
		setUnsaved(false);
		map_names.clear();
		map_image = null;
		Screen.cells = null;
		ResourceManager.unloadAll();
		ResourceManager.game_folder = folder;
		try {
			ResourceManager.index();
		} catch (RuntimeException e) {
			showError(e.getMessage());
			return;
		}
		sprite_panel.images.removeAllElements();
		sprite_panel.images.addAll(namesIn(ResourceManager.FOLDER_SPRITES));
		sprite_panel.scripts.removeAllElements();
		sprite_panel.scripts.addElement("");   // no script
		sprite_panel.scripts.addAll(namesIn(ResourceManager.FOLDER_SCRIPTS));
		map_names.addAll(namesIn(ResourceManager.FOLDER_MAPS));
		map_list.setSelectedIndex(0);   // opens the first map, if there is one
	}

	/** The names of a data folder's files, sorted. */
	private ArrayList<String> namesIn(String folder) {
		ArrayList<String> names = new ArrayList<>();
		for (ResourceManager.AssetEntry entry : ResourceManager.catalog.values()) {
			if (entry.folder.equals(folder)) names.add(entry.name);
		}
		Collections.sort(names);
		return names;
	}

	/** Opens a map. If it can't be read, says why, keeps the old one open and returns false. */
	private boolean openMap(String name) {
		ResourceManager.unload(name);   // read the file again, it may have changed
		byte[] data = ResourceManager.getBytes(name);
		if (data == null) {
			showError("Could not read " + name + ".");
			return false;
		}
		Rmap.World opened;
		try {
			opened = Rmap.read(data);
		} catch (IOException e) {
			showError("Could not open " + name + ": " + e.getMessage());
			return false;
		}
		select(null);
		world = opened;
		map_name = name;
		Screen.installWorld(world);
		setUnsaved(false);
		makeMapImage();
		standIn(Screen.map_width / 2, Screen.map_height / 2);
		return true;
	}

	/** Writes the open map to its file. Returns false, after saying why, if that didn't work. */
	private boolean save() {
		if (world == null) return true;
		sprite_panel.applyAll();
		File file = ResourceManager.catalog.get(map_name).file;
		if (file == null) {
			showError("This game is packed in data.rpk, so its maps can't be changed.");
			return false;
		}
		try {
			Files.write(file.toPath(), Rmap.write(world));
		} catch (IOException e) {
			showError("Could not save " + map_name + ": " + e.getMessage());
			return false;
		}
		setUnsaved(false);
		message = "Saved " + map_name + ".";
		return true;
	}

	/** Offers to save unsaved changes. False means "stay here": Cancel, or the save failed. */
	private boolean okToLeave() {
		sprite_panel.applyAll();
		if (!unsaved) return true;
		int answer = JOptionPane.showConfirmDialog(frame, "Save the changes to " + map_name + "?",
				"Raccoon Engine", JOptionPane.YES_NO_CANCEL_OPTION);
		if (answer == JOptionPane.YES_OPTION) return save();
		return answer == JOptionPane.NO_OPTION;
	}

	private void setUnsaved(boolean unsaved) {
		this.unsaved = unsaved;
		frame.setTitle((unsaved ? "* " : "") + (map_name == null ? "" : map_name + " - ")
				+ ResourceManager.game_folder + " - Raccoon Engine");
	}

	private void showError(String message) {
		JOptionPane.showMessageDialog(frame, message, "Raccoon Engine", JOptionPane.ERROR_MESSAGE);
	}

	// ======================================================================= play

	/** Starts the game as its own program, so nothing it does can take the editor down. */
	private void play() {
		if (game != null && game.isAlive() || !okToLeave()) return;   // the game plays the saved map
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

	// ==================================================================== sprites

	private void select(Sprite sprite) {
		sprite_panel.applyAll();   // half-typed text belongs to the old selection
		selected = sprite;
		sprite_panel.refresh();
	}

	/** Call after changing anything about the selected sprite. */
	void spriteChanged() {
		if (selected.stand_on_floor) {
			Cell under = Screen.cells[Screen.cellIndexAt(selected.sprite_x_pos, selected.sprite_z_pos)];
			selected.sprite_y_pos = Rmap.yOnFloor(under, selected.sprite_length);
		}
		message = "";
		setUnsaved(true);
		sprite_panel.refresh();
	}

	/** Moves the selected sprite, keeping it inside the map. */
	private void moveSelected(double x, double z) {
		selected.sprite_x_pos = Math.max(0, Math.min(Math.nextDown((double) Screen.map_width), x));
		selected.sprite_z_pos = Math.max(0, Math.min(Math.nextDown((double) Screen.map_height), z));
		spriteChanged();
	}

	/** Puts a new sprite two cells in front of the camera, with the selected sprite's settings. */
	private void addSprite() {
		if (world == null) return;
		if (sprite_panel.images.getSize() == 0) {
			showError("There are no images in data/sprites yet, so there is nothing to add.");
			return;
		}
		int n = 1;
		while (isIdTaken("sprite_" + n)) n++;
		Sprite like = selected;
		Sprite added = like != null
				? new Sprite("sprite_" + n, 0, like.sprite_y_pos, 0, like.sprite_length, like.spritename,
						like.behavior_script, like.sprite_brightness, like.collision_radius, like.direction_rad)
				: new Sprite("sprite_" + n, 0, 0, 0, 320, sprite_panel.images.getElementAt(0),
						null, Table.NUM_LIGHT_LEVELS / 2, 0, 0);
		added.stand_on_floor = like == null || like.stand_on_floor;
		world.sprites.add(added);
		Screen.installWorld(world);
		select(added);
		moveSelected(Camera.player_x + 2 * Math.cos(Camera.direction_rad),
				Camera.player_z + 2 * Math.sin(Camera.direction_rad));
	}

	private void deleteSprite() {
		if (selected == null) return;
		world.sprites.remove(selected);
		Screen.installWorld(world);
		message = "Deleted " + selected.ID + ".";
		selected = null;
		setUnsaved(true);
		sprite_panel.refresh();
	}

	void renameSelected(String id) {
		if (id.isEmpty()) throw new IllegalArgumentException("a sprite needs an id.");
		if (isIdTaken(id)) throw new IllegalArgumentException("another sprite is called " + id + ".");
		selected.ID = id;
		Screen.installWorld(world);
	}

	private boolean isIdTaken(String id) {
		for (Sprite s : world.sprites) {
			if (s.ID.equals(id)) return true;
		}
		return false;
	}

	/** Selects the sprite at a game pixel, if there is one, ready to be dragged. */
	private void grabInGameView(double x, double y) {
		if (world == null || x < 0 || y < 0 || x >= Main.GAME_WID || y >= Main.GAME_HEI) return;
		// A sprite was drawn at this pixel if the pixel is exactly as far away as the sprite.
		double depth = screen.depth_buffer[(int) y * Main.GAME_WID + (int) x];
		Sprite hit = null;
		for (Sprite s : world.sprites) {
			if (Math.abs(ahead(s) - depth) < 1e-9) hit = s;
		}
		select(hit);
		dragging = hit != null;
		if (dragging) {
			grab_x = x - gamePixelX(hit);
			grab_y = y - gamePixelY(hit, feet(hit));
		}
	}

	/** Slides the selected sprite over the floor so its feet follow the mouse. */
	private void dragInGameView(double x, double y) {
		double rows_below_horizon = y - grab_y - horizon();
		double feet_below_eye = Camera.player_y - feet(selected);
		if (rows_below_horizon < 1 || feet_below_eye <= 0) return;   // no floor there
		double ahead = feet_below_eye * Camera.retina_dist / rows_below_horizon;
		double left = (Table.half_screen_width - (x - grab_x)) * ahead / Camera.retina_dist;
		double cos = Math.cos(Camera.direction_rad);
		double sin = Math.sin(Camera.direction_rad);
		moveSelected(Camera.player_x + ahead * cos - left * sin, Camera.player_z + ahead * sin + left * cos);
	}

	/** Selects the sprite whose dot is at a map view pixel, or else stands there. */
	private void grabInMapView(int view_x, int view_y) {
		for (Sprite s : world.sprites) {
			if (Math.hypot(viewX(s.sprite_x_pos) - view_x, viewY(s.sprite_z_pos) - view_y) > 6) continue;
			select(s);
			dragging = true;
			grab_x = worldX(view_x) - s.sprite_x_pos;
			grab_y = worldZ(view_y) - s.sprite_z_pos;
			return;
		}
		standAt(worldX(view_x), worldZ(view_y));
	}

	// Where a sprite is on the game's screen. The same sums as Screen.drawSprites.

	/** How far in front of the camera a sprite is. */
	private double ahead(Sprite s) {
		return (s.sprite_x_pos - Camera.player_x) * Math.cos(Camera.direction_rad)
				+ (s.sprite_z_pos - Camera.player_z) * Math.sin(Camera.direction_rad);
	}

	private double gamePixelX(Sprite s) {
		double left = (s.sprite_z_pos - Camera.player_z) * Math.cos(Camera.direction_rad)
				- (s.sprite_x_pos - Camera.player_x) * Math.sin(Camera.direction_rad);
		return Table.half_screen_width - left / ahead(s) * Camera.retina_dist;
	}

	private double gamePixelY(Sprite s, double world_y) {
		return horizon() - (world_y - Camera.player_y) / ahead(s) * Camera.retina_dist;
	}

	private int horizon() {
		return Table.half_screen_height + (int) Camera.pitch;
	}

	/** The height of a sprite's bottom edge. */
	private double feet(Sprite s) {
		return s.sprite_y_pos - s.sprite_length / (2 * Camera.retina_dist);
	}

	// ================================================================== the views

	private void tick() {
		camera.update();
		try {
			screen.drawWorld(game_pixels);
			status.setText(String.format(" x %.2f   y %.2f   z %.2f   direction %.2f      %s",
					Camera.player_x, Camera.player_y, Camera.player_z, Camera.direction_rad, message));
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
		double scale = gameScale();
		int w = (int) (Main.GAME_WID * scale);
		int h = (int) (Main.GAME_HEI * scale);
		int left = (game_view.getWidth() - w) / 2;
		int top = (game_view.getHeight() - h) / 2;
		g.drawImage(game_image, left, top, w, h, null);

		if (selected == null || ahead(selected) <= 0) return;
		int size = (int) (selected.sprite_length / ahead(selected) * scale);
		g.setClip(left, top, w, h);
		g.setColor(Color.CYAN);
		g.drawRect(left + (int) (gamePixelX(selected) * scale) - size / 2,
				top + (int) (gamePixelY(selected, selected.sprite_y_pos) * scale) - size / 2, size, size);
	}

	/** How many window pixels wide a game pixel is: as big as fits. */
	private double gameScale() {
		return Math.min(game_view.getWidth() / (double) Main.GAME_WID,
				game_view.getHeight() / (double) Main.GAME_HEI);
	}

	/** The game pixel under a position in the game view. */
	private double gameX(int view_x) {
		return (view_x - game_view.getWidth() / 2.0) / gameScale() + Table.half_screen_width;
	}

	private double gameY(int view_y) {
		return (view_y - game_view.getHeight() / 2.0) / gameScale() + Table.half_screen_height;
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

	/** The world position of a map view pixel. */
	private double worldX(int view_x) {
		return (view_x - map_view.getWidth() / 2.0) / cellSize() + Screen.map_width / 2.0;
	}

	private double worldZ(int view_y) {
		return (map_view.getHeight() / 2.0 - view_y) / cellSize() + Screen.map_height / 2.0;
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

		for (Sprite s : world.sprites) {
			g.setColor(s == selected ? Color.CYAN : Color.YELLOW);
			g.fillOval(viewX(s.sprite_x_pos) - 5, viewY(s.sprite_z_pos) - 5, 10, 10);
			g.setColor(Color.BLACK);
			g.drawOval(viewX(s.sprite_x_pos) - 5, viewY(s.sprite_z_pos) - 5, 10, 10);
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

	/** Stands in the cell at a world position, if there is one. */
	private void standAt(double x, double z) {
		if (Screen.cellIndexAt(x, z) >= 0) standIn((int) x, (int) z);
	}

	/** Puts the camera in the middle of a cell, at eye height. */
	private void standIn(int x, int z) {
		Camera.player_x = x + 0.5;
		Camera.player_z = z + 0.5;
		Camera.player_y = Screen.cells[z * Screen.map_width + x].floor_height + Camera.FLOOR_OFFSET;
	}
}
