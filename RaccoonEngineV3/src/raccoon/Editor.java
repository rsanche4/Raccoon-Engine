package raccoon;

import java.awt.BorderLayout;
import java.awt.CardLayout;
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
 *   bottom  - the map from above, where you paint cells and edges (MapView).
 *   right   - the settings of the selected sprite, or of the cells or edges to paint.
 *
 * Scripts never run in here, so whatever they add only shows up in the game itself (Play).
 *
 * THREADING: everything runs on Swing's own thread. A timer calls tick() 60 times a second.
 */
public class Editor {

	private final int[] game_pixels = new int[Main.GAME_WID * Main.GAME_HEI];
	private final BufferedImage game_image =
			new BufferedImage(Main.GAME_WID, Main.GAME_HEI, BufferedImage.TYPE_INT_RGB);

	/** What the left mouse button does. The keys 1 to 4 pick these too. */
	enum Tool { SELECT, PAINT_CELLS, FILL_CELLS, PAINT_EDGES }
	Tool tool = Tool.SELECT;

	/** The open map. Screen shows these same cells, edges and sprites. null when none is open. */
	Rmap.World world = null;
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

	/** The open game's files, for the panels to choose from. */
	final ArrayList<String> sprite_names = new ArrayList<>();
	final ArrayList<String> script_names = new ArrayList<>();
	final ArrayList<String> texture_names = new ArrayList<>();
	private final HashMap<String, ImageIcon> pictures = new HashMap<>();

	private final Screen screen = new Screen();
	private final Camera camera = new Camera();
	/** The running game started by Play, or null. */
	private Process game = null;

	private final JFrame frame = new JFrame("Raccoon Engine");
	private final DefaultListModel<String> map_names = new DefaultListModel<>();
	private final JList<String> map_list = new JList<>(map_names);
	private final JLabel status = new JLabel(" ");
	private final SpritePanel sprite_panel = new SpritePanel(this);
	final CellPanel cell_panel = new CellPanel(this);
	final EdgePanel edge_panel = new EdgePanel(this);
	/** Holds the three panels and shows the one that goes with the tool. */
	private final JPanel panels = new JPanel(new CardLayout());
	private final JPanel game_view = new JPanel() {
		@Override
		protected void paintComponent(Graphics g) {
			super.paintComponent(g);
			paintGameView(g);
		}
	};
	private final MapView map_view = new MapView(this);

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
		tools.addSeparator();
		ButtonGroup group = new ButtonGroup();
		addTool(tools, group, "Select", Tool.SELECT, sprite_panel);
		addTool(tools, group, "Paint cells", Tool.PAINT_CELLS, cell_panel);
		addTool(tools, group, "Fill cells", Tool.FILL_CELLS, cell_panel);
		addTool(tools, group, "Paint edges", Tool.PAINT_EDGES, edge_panel);
		for (SettingsPanel panel : new SettingsPanel[] { sprite_panel, cell_panel, edge_panel }) {
			panels.add(new JScrollPane(panel), panel.getClass().getName());
		}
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

		JSplitPane views = new JSplitPane(JSplitPane.VERTICAL_SPLIT, game_view, map_view);
		views.setResizeWeight(0.6);
		JSplitPane all = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(map_list), views);
		all.setDividerLocation(180);

		frame.add(tools, BorderLayout.NORTH);
		frame.add(all, BorderLayout.CENTER);
		frame.add(panels, BorderLayout.EAST);
		frame.add(status, BorderLayout.SOUTH);
		frame.setSize(1350, 950);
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

	private void addTool(JToolBar tools, ButtonGroup group, String text, Tool tool, SettingsPanel panel) {
		JToggleButton button = new JToggleButton(text, tool == this.tool);
		button.setFocusable(false);
		button.addActionListener(e -> {
			if (tool != Tool.SELECT) select(null);
			this.tool = tool;
			((CardLayout) panels.getLayout()).show(panels, panel.getClass().getName());
			message = tool == Tool.SELECT ? "" : "Shift + click on the map copies what is there.";
		});
		game_view.registerKeyboardAction(e -> button.doClick(),
				KeyStroke.getKeyStroke(Character.forDigit(tool.ordinal() + 1, 10)), JComponent.WHEN_FOCUSED);
		group.add(button);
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
				if (SwingUtilities.isLeftMouseButton(e) && tool == Tool.SELECT) {
					grabInGameView(gameX(e.getX()), gameY(e.getY()));
				}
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
		Screen.cells = null;
		map_view.showMap();
		pictures.clear();
		ResourceManager.unloadAll();
		ResourceManager.game_folder = folder;
		try {
			ResourceManager.index();
		} catch (RuntimeException e) {
			showError(e.getMessage());
			return;
		}
		setNames(sprite_names, ResourceManager.FOLDER_SPRITES);
		setNames(texture_names, ResourceManager.FOLDER_TEX);
		setNames(script_names, ResourceManager.FOLDER_SCRIPTS);
		script_names.add(0, "");   // no script
		ArrayList<String> maps = new ArrayList<>();
		setNames(maps, ResourceManager.FOLDER_MAPS);
		map_names.addAll(maps);
		map_list.setSelectedIndex(0);   // opens the first map, if there is one
	}

	/** Fills a list with the names of a data folder's files, sorted. */
	private void setNames(ArrayList<String> names, String folder) {
		names.clear();
		for (ResourceManager.AssetEntry entry : ResourceManager.catalog.values()) {
			if (entry.folder.equals(folder)) names.add(entry.name);
		}
		Collections.sort(names);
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
		map_view.showMap();
		standIn(Screen.map_width / 2, Screen.map_height / 2);
		// Start with settings that already fit this map: those of the cell in the middle.
		cell_panel.pick(Screen.cells[Screen.cellIndexAt(Camera.player_x, Camera.player_z)]);
		edge_panel.reset(cell_panel.brush.lower_texture);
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

	void select(Sprite sprite) {
		sprite_panel.applyAll();   // half-typed text belongs to the old selection
		selected = sprite;
		sprite_panel.refresh();
	}

	/** Call after changing anything about the selected sprite. */
	void spriteChanged() {
		message = "";
		mapChanged();
	}

	/** Call after changing anything in the map. Sprites follow the floor they stand on. */
	void mapChanged() {
		for (Sprite s : world.sprites) {
			if (!s.stand_on_floor) continue;
			Cell under = Screen.cells[Screen.cellIndexAt(s.sprite_x_pos, s.sprite_z_pos)];
			s.sprite_y_pos = Rmap.yOnFloor(under, s.sprite_length);
		}
		setUnsaved(true);
		sprite_panel.refresh();
	}

	/** Makes text that was typed in a panel count, even without Enter. */
	void applyPanels() {
		sprite_panel.applyAll();
		cell_panel.applyAll();
		edge_panel.applyAll();
	}

	/** A small picture of an image file for the panels, or null for other files. */
	ImageIcon pictureOf(String name) {
		if (!sprite_names.contains(name) && !texture_names.contains(name)) return null;
		return pictures.computeIfAbsent(name, n -> {
			BufferedImage picture = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
			try {
				Texture tex = ResourceManager.getImage(n);
				int size = Math.min(tex.IMG_WID, tex.IMG_HEI);   // a sprite's first direction
				for (int i = 0; i < 400; i++) {
					int color = tex.pixels[i / 20 * size / 20 * tex.IMG_WID + i % 20 * size / 20];
					if (color >= 0) picture.setRGB(i % 20, i / 20, Table.PALETTE[color]);
				}
			} catch (RuntimeException e) {
				message = e.getMessage();   // the image has the wrong size
			}
			return new ImageIcon(picture);
		});
	}

	/** Moves the selected sprite, keeping it inside the map. */
	void moveSelected(double x, double z) {
		selected.sprite_x_pos = Math.max(0, Math.min(Math.nextDown((double) Screen.map_width), x));
		selected.sprite_z_pos = Math.max(0, Math.min(Math.nextDown((double) Screen.map_height), z));
		spriteChanged();
	}

	/** Puts a new sprite two cells in front of the camera, with the selected sprite's settings. */
	private void addSprite() {
		if (world == null) return;
		if (sprite_names.isEmpty()) {
			showError("There are no images in data/sprites yet, so there is nothing to add.");
			return;
		}
		int n = 1;
		while (isIdTaken("sprite_" + n)) n++;
		Sprite like = selected;
		Sprite added = like != null
				? new Sprite("sprite_" + n, 0, like.sprite_y_pos, 0, like.sprite_length, like.spritename,
						like.behavior_script, like.sprite_brightness, like.collision_radius, like.direction_rad)
				: new Sprite("sprite_" + n, 0, 0, 0, 320, sprite_names.get(0),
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

	// ================================================================== the camera

	/** Puts the camera in the middle of a cell, at eye height. */
	void standIn(int x, int z) {
		Camera.player_x = x + 0.5;
		Camera.player_z = z + 0.5;
		Camera.player_y = Screen.cells[z * Screen.map_width + x].floor_height + Camera.FLOOR_OFFSET;
	}
}
