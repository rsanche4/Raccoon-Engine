package raccoon;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Graphics;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import javax.swing.*;

/**
 * The map editor. Run this class instead of Main to edit a game rather than play it.
 *
 *   left    - the game's maps and scripts. Click a map to open it. Double-click a script to
 *             open it in the program your computer uses for .lua files.
 *   top     - the game view: the open map, drawn by Screen exactly as the game draws it.
 *             Hold the right mouse button to look around. W A S D move, Space and C go
 *             up and down (the game's own fly mode, see Camera). Click a sprite to
 *             select it, drag it along the floor, and turn the wheel to resize it.
 *   bottom  - the map from above, where you paint cells and edges (MapView).
 *   right   - the settings of the map, the selected sprite, or the cells or edges to paint.
 *
 * Scripts never run in here, so whatever they add only shows up in the game itself (Play).
 *
 * THREADING: everything runs on Swing's own thread. A timer calls tick() 60 times a second.
 */
public class Editor {

	/** What a new script starts with. %s is its file name. */
	private static final String NEW_SCRIPT = """
			-- %1$s
			--
			-- To run it, start it from another script:   RA:scriptAdd("%1$s", 10)
			-- or choose it as a sprite's Script in the editor.
			--
			-- What is out here runs once, when the script starts. For a script that does one job
			-- and stops, do the job here, end with RA:scriptEndByName("%1$s") and delete update().
			--
			-- A sprite's script is told about its sprite every frame. To use that, write
			-- function update(x, y, z, size, light, image, id, collision_radius, direction)

			function update()
			    -- What is in here runs every frame.
			end
			""";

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

	/** The map as it was before each edit, newest first, and the same for edits taken back. */
	private final ArrayDeque<Rmap.World> undo_steps = new ArrayDeque<>();
	private final ArrayDeque<Rmap.World> redo_steps = new ArrayDeque<>();
	/** A copy of the map from before the edit going on now. */
	private Rmap.World before_edit = null;
	/** When the edit going on now last changed something, in milliseconds. 0 = no edit going on. */
	private long last_change = 0;

	/** Is a game being exported right now? Set by the export thread. */
	private volatile boolean exporting = false;

	/** The sprite the settings panel shows, or null. */
	Sprite selected = null;
	/** Is the left button holding the selected sprite? If so, how far from where it grabbed it. */
	private boolean dragging = false;
	private double grab_x;
	private double grab_y;
	/** Shown at the bottom of the window. */
	volatile String message = "";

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
	private final JList<String> script_list = new JList<>();
	private final JLabel status = new JLabel(" ");
	private final MapPanel map_panel = new MapPanel(this);
	private final SpritePanel sprite_panel = new SpritePanel(this);
	final CellPanel cell_panel = new CellPanel(this);
	final EdgePanel edge_panel = new EdgePanel(this);
	/** Holds the four panels and shows one of them. See showPanel. */
	private final JPanel panels = new JPanel(new CardLayout());
	private SettingsPanel shown_panel = map_panel;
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
		addButton(tools, "New map", () -> newMap());
		addButton(tools, "New script", () -> newScript());
		addButton(tools, "Save", () -> save());
		addButton(tools, "Undo", () -> undo());
		addButton(tools, "Redo", () -> redo());
		addButton(tools, "Play", () -> play());
		addButton(tools, "Export", () -> askExport());
		addButton(tools, "Add sprite", () -> addSprite());
		addButton(tools, "Delete sprite", () -> deleteSprite());
		tools.addSeparator();
		ButtonGroup group = new ButtonGroup();
		addTool(tools, group, "Select", Tool.SELECT);
		addTool(tools, group, "Paint cells", Tool.PAINT_CELLS);
		addTool(tools, group, "Fill cells", Tool.FILL_CELLS);
		addTool(tools, group, "Paint edges", Tool.PAINT_EDGES);
		for (SettingsPanel panel : new SettingsPanel[] { map_panel, sprite_panel, cell_panel, edge_panel }) {
			panels.add(new JScrollPane(panel), panel.getClass().getName());
		}
		addShortcut("ctrl S", () -> save());
		addShortcut("ctrl Z", () -> undo());
		addShortcut("ctrl Y", () -> redo());
		addShortcut("ctrl shift Z", () -> redo());
		game_view.registerKeyboardAction(e -> deleteSprite(),
				KeyStroke.getKeyStroke("DELETE"), JComponent.WHEN_FOCUSED);

		map_list.setFocusable(false);   // the keyboard always belongs to the game view
		map_list.addListSelectionListener(e -> {
			String name = map_list.getSelectedValue();
			if (e.getValueIsAdjusting() || name == null || name.equals(map_name)) return;
			if (!okToLeave() || !openMap(name)) map_list.setSelectedValue(map_name, true);
		});

		script_list.setFocusable(false);
		script_list.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				if (e.getClickCount() == 2 && script_list.getSelectedValue() != null) {
					openScript(script_list.getSelectedValue());
				}
			}
		});

		listenToGameView();

		JScrollPane maps = new JScrollPane(map_list);
		maps.setBorder(BorderFactory.createTitledBorder("Maps"));
		JScrollPane scripts = new JScrollPane(script_list);
		scripts.setBorder(BorderFactory.createTitledBorder("Scripts"));
		JSplitPane files = new JSplitPane(JSplitPane.VERTICAL_SPLIT, maps, scripts);
		files.setResizeWeight(0.5);

		JSplitPane views = new JSplitPane(JSplitPane.VERTICAL_SPLIT, game_view, map_view);
		views.setResizeWeight(0.6);
		JSplitPane all = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, files, views);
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
			@Override
			public void windowActivated(WindowEvent e) {
				// Back from another program, which may have added, changed or removed files.
				if (world == null) return;
				String problem = findFiles();
				if (problem != null) message = problem;
				showPanel();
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

	private void addShortcut(String keys, Runnable action) {
		frame.getRootPane().registerKeyboardAction(e -> action.run(),
				KeyStroke.getKeyStroke(keys), JComponent.WHEN_IN_FOCUSED_WINDOW);
	}

	private void addTool(JToolBar tools, ButtonGroup group, String text, Tool tool) {
		JToggleButton button = new JToggleButton(text, tool == this.tool);
		button.setFocusable(false);
		button.addActionListener(e -> {
			select(tool == Tool.SELECT ? selected : null);
			this.tool = tool;
			showPanel();
			message = tool == Tool.SELECT ? "" : "Shift + click on the map copies what is there.";
		});
		game_view.registerKeyboardAction(e -> button.doClick(),
				KeyStroke.getKeyStroke(Character.forDigit(tool.ordinal() + 1, 10)), JComponent.WHEN_FOCUSED);
		group.add(button);
		tools.add(button);
	}

	/** Shows the panel that goes with the tool and the selection, with up to date values. */
	private void showPanel() {
		shown_panel = cell_panel;
		if (tool == Tool.PAINT_EDGES) shown_panel = edge_panel;
		if (tool == Tool.SELECT) shown_panel = selected == null ? map_panel : sprite_panel;
		shown_panel.refresh();
		((CardLayout) panels.getLayout()).show(panels, shown_panel.getClass().getName());
	}

	/**
	 * The keyboard, and the mouse while its right button is down, go to the Camera.
	 * The left button and the wheel are for sprites.
	 */
	private void listenToGameView() {
		game_view.setBackground(Color.BLACK);
		game_view.setFocusable(true);
		game_view.addKeyListener(new KeyAdapter() {
			@Override
			public void keyPressed(KeyEvent e) {
				if (e.isControlDown()) return;   // a shortcut, not a move
				if (e.getKeyCode() == KeyEvent.VK_C) e.setKeyCode(KeyEvent.VK_CONTROL);   // Camera's key for down
				camera.keyPressed(e);
			}
			@Override
			public void keyReleased(KeyEvent e) {
				if (e.getKeyCode() == KeyEvent.VK_C) e.setKeyCode(KeyEvent.VK_CONTROL);
				camera.keyReleased(e);
			}
		});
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
		Screen.cells = null;
		map_view.showMap();
		ResourceManager.unloadAll();
		ResourceManager.catalog.clear();
		ResourceManager.game_folder = folder;
		String problem = findFiles();
		if (problem != null) showError(problem);
		map_list.setSelectedIndex(0);   // opens the first map, if there is one
	}

	/**
	 * Looks at which files the game has now. Returns what is wrong with them, or null. If
	 * something is, the files found last time stay in use.
	 */
	private String findFiles() {
		HashMap<String, ResourceManager.AssetEntry> last_time = new HashMap<>(ResourceManager.catalog);
		String problem = null;
		try {
			ResourceManager.index();
		} catch (RuntimeException e) {
			problem = e.getMessage();
			ResourceManager.catalog.clear();
			ResourceManager.catalog.putAll(last_time);
		}
		ResourceManager.images.clear();   // they may look different now
		pictures.clear();
		setNames(sprite_names, ResourceManager.FOLDER_SPRITES);
		setNames(texture_names, ResourceManager.FOLDER_TEX);
		setNames(script_names, ResourceManager.FOLDER_SCRIPTS);
		script_list.setListData(script_names.toArray(new String[0]));
		script_names.add(0, "");   // for a sprite without a script
		ArrayList<String> maps = new ArrayList<>();
		setNames(maps, ResourceManager.FOLDER_MAPS);
		map_names.clear();
		map_names.addAll(maps);
		if (map_name != null) map_list.setSelectedValue(map_name, true);
		return problem;
	}

	/** Asks for a name and a size, saves an empty map with them and opens it. */
	private void newMap() {
		if (!okToLeave()) return;
		JTextField name = new JTextField("new_map");
		JSpinner width = new JSpinner(new SpinnerNumberModel(50, 1, Screen.LIMIT_MAP_COORD, 1));
		JSpinner height = new JSpinner(new SpinnerNumberModel(50, 1, Screen.LIMIT_MAP_COORD, 1));
		Object[] form = { "Name", name, "Width (X)", width, "Height (Z)", height };
		if (JOptionPane.showConfirmDialog(frame, form, "New map", JOptionPane.OK_CANCEL_OPTION,
				JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
			createMap(name.getText().trim(), (int) width.getValue(), (int) height.getValue());
		}
	}

	private void createMap(String name, int width, int height) {
		File file = newFile("data/maps/", name, ".rmap");
		if (file == null) return;
		String texture = texture_names.isEmpty() || texture_names.contains("null.png")
				? "null.png" : texture_names.get(0);
		try {
			Files.write(file.toPath(), Rmap.write(Rmap.newWorld(width, height, texture)));
		} catch (IOException e) {
			showError("Could not make the map: " + e.getMessage());
			return;
		}
		openGame(ResourceManager.game_folder);   // finds the new file
		map_list.setSelectedValue(file.getName(), true);
	}

	/** Where a new file with this name goes. null, after saying why, if the name can't be used. */
	private File newFile(String folder, String name, String type) {
		if (!name.matches("[A-Za-z0-9_-]+")) {
			showError("A name can only have letters, digits, _ and - in it.");
			return null;
		}
		File file = new File(ResourceManager.game_folder, folder + name + type);
		if (file.exists()) {
			showError("There already is a file called " + name + type + ".");
			return null;
		}
		return file;
	}

	/** Asks for a name, and makes and opens a script with it. */
	private void newScript() {
		String name = JOptionPane.showInputDialog(frame, "Name", "New script", JOptionPane.PLAIN_MESSAGE);
		if (name != null) createScript(name.trim().replaceFirst("\\.lua$", ""));
	}

	private void createScript(String name) {
		File file = newFile("data/scripts/", name, ".lua");
		if (file == null) return;
		try {
			Files.writeString(file.toPath(), NEW_SCRIPT.formatted(file.getName()));
		} catch (IOException e) {
			showError("Could not make the script: " + e.getMessage());
			return;
		}
		findFiles();
		showPanel();
		openScript(file.getName());
	}

	/** Opens a script in the program this computer uses for .lua files. */
	private void openScript(String name) {
		File file = new File(ResourceManager.game_folder, "data/scripts/" + name);
		try {
			Desktop.getDesktop().open(file);
		} catch (IOException | IllegalArgumentException | UnsupportedOperationException e) {
			showError("Could not open " + file + ".\nChoose a program for .lua files on your computer, then try again.");
		}
	}

	/** Asks for a name and which systems to export the game for, and starts doing it. */
	private void askExport() {
		if (exporting || !okToLeave()) return;   // the saved map is what gets exported
		if (!new File(ResourceManager.game_folder, "data/scripts/init.lua").exists()) {
			showError("Open a game folder first. It needs a data folder with an init.lua script.");
			return;
		}
		JTextField name = new JTextField("MyGame");
		ArrayList<Object> form = new ArrayList<>(List.of("Name", name, "Export for"));
		ArrayList<JCheckBox> boxes = new ArrayList<>();
		for (Exporter.Target target : Exporter.Target.values()) {
			JCheckBox box = new JCheckBox(target.label + (target.needsDownload() ? " - downloads Java for it first, about 60 MB" : ""));
			if (target == Exporter.Target.WINDOWS && !System.getProperty("os.name").startsWith("Windows")) {
				box.setText(target.label + " - only from a Windows computer");
				box.setEnabled(false);
			}
			boxes.add(box);
			form.add(box);
		}
		if (JOptionPane.showConfirmDialog(frame, form.toArray(), "Export", JOptionPane.OK_CANCEL_OPTION,
				JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
		ArrayList<Exporter.Target> targets = new ArrayList<>();
		for (Exporter.Target target : Exporter.Target.values()) {
			if (boxes.get(target.ordinal()).isSelected()) targets.add(target);
		}
		export(name.getText().trim(), targets);
	}

	/** Exports on another thread, because it takes a while. The editor can be used meanwhile. */
	private void export(String name, ArrayList<Exporter.Target> targets) {
		if (targets.isEmpty()) return;
		if (!name.matches("[A-Za-z0-9_-]+")) {
			showError("A name can only have letters, digits, _ and - in it.");
			return;
		}
		exporting = true;
		File folder = ResourceManager.game_folder;   // another game may be opened meanwhile
		new Thread(() -> {
			String result = "Exported to the export folder in " + folder + ".";
			for (Exporter.Target target : targets) {
				message = "Exporting for " + target.label + "...";
				try {
					Exporter.export(folder, name, target);
				} catch (IOException | RuntimeException e) {
					result = "Could not export for " + target.label + ": " + e;
					SwingUtilities.invokeLater(() -> showError("Could not export for " + target.label + ".\n" + e));
					break;
				}
			}
			message = result;
			exporting = false;
		}, "export_thread").start();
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
		map_name = name;
		map_list.setSelectedValue(name, true);
		showWorld(opened);
		setUnsaved(false);
		undo_steps.clear();
		redo_steps.clear();
		before_edit = world.copy();
		last_change = 0;
		message = "";
		standIn(Screen.map_width / 2, Screen.map_height / 2);
		// Start with settings that already fit this map: those of the cell in the middle.
		cell_panel.pick(Screen.cells[Screen.cellIndexAt(Camera.player_x, Camera.player_z)]);
		edge_panel.reset(cell_panel.brush.lower_texture);
		return true;
	}

	/** Puts a map on screen: a new one, or another version of the open one. */
	private void showWorld(Rmap.World shown) {
		world = shown;
		Screen.installWorld(world);
		map_view.showMap();
		if (Screen.cellIndexAt(Camera.player_x, Camera.player_z) < 0) {
			standIn(Screen.map_width / 2, Screen.map_height / 2);
		}
		// These are other Sprite objects, so find the selected one again.
		String id = selected == null ? null : selected.ID;
		selected = null;
		for (Sprite s : world.sprites) {
			if (s.ID.equals(id)) selected = s;
		}
		showPanel();
	}

	/** Writes the open map to its file. Returns false, after saying why, if that didn't work. */
	private boolean save() {
		if (world == null) return true;
		applyTyped();
		File file = new File(ResourceManager.game_folder, "data/maps/" + map_name);
		if (!file.getParentFile().isDirectory()) {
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
		applyTyped();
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

	// ======================================================================= undo

	/** Call after changing anything in the map. Sprites follow the floor they stand on. */
	void mapChanged() {
		for (Sprite s : world.sprites) {
			if (!s.stand_on_floor) continue;
			Cell under = Screen.cells[Screen.cellIndexAt(s.sprite_x_pos, s.sprite_z_pos)];
			s.sprite_y_pos = Rmap.yOnFloor(under, s.sprite_length);
		}
		last_change = System.currentTimeMillis();
		setUnsaved(true);
		showPanel();
	}

	/**
	 * Makes the edit going on now one undo step. tick() calls this once nothing has changed
	 * for a moment, so a whole drag or a few turns of the wheel are taken back together.
	 */
	void finishEdit() {
		if (last_change == 0) return;
		last_change = 0;
		undo_steps.push(before_edit);
		redo_steps.clear();
		before_edit = world.copy();
		// Up to 100 steps, but fewer for giant maps so they don't fill the memory.
		int most = Math.max(3, Math.min(100, 20_000_000 / world.cells.length));
		if (undo_steps.size() > most) undo_steps.removeLast();
	}

	private void undo() {
		stepThrough(undo_steps, redo_steps);
	}

	private void redo() {
		stepThrough(redo_steps, undo_steps);
	}

	/** Goes to the newest version of the map in one pile, and puts the current one on the other. */
	private void stepThrough(ArrayDeque<Rmap.World> from, ArrayDeque<Rmap.World> to) {
		if (world == null || dragging || map_view.isBusy()) return;
		applyTyped();
		finishEdit();
		if (from.isEmpty()) return;
		to.push(before_edit);
		before_edit = from.pop();
		showWorld(before_edit.copy());
		setUnsaved(true);
	}

	/** Grows or shrinks the map. New cells get the settings of the Paint cells panel. */
	void resizeMap(int width, int height) {
		int sprites = world.sprites.size();
		showWorld(world.resized(width, height, cell_panel.brush));
		int lost = sprites - world.sprites.size();
		message = lost == 0 ? "" : lost + " sprites were outside the new size. Undo brings them back.";
	}

	// ==================================================================== sprites

	void select(Sprite sprite) {
		applyTyped();   // half-typed text belongs to the old selection
		selected = sprite;
		showPanel();
	}

	/** Call after changing anything about the selected sprite. */
	void spriteChanged() {
		message = "";
		mapChanged();
	}

	/** Makes text that was typed in the panel count, even without Enter. */
	private void applyTyped() {
		shown_panel.applyAll();
	}

	/** Call at the start of a click or button that changes the map, so it gets its own undo step. */
	void startEdit() {
		game_view.requestFocusInWindow();
		applyTyped();
		finishEdit();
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
		startEdit();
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
		startEdit();
		world.sprites.remove(selected);
		Screen.installWorld(world);
		message = "Deleted " + selected.ID + ".";
		selected = null;
		mapChanged();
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
		startEdit();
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
		if (last_change != 0 && !dragging && !map_view.isBusy()
				&& System.currentTimeMillis() - last_change > 300) finishEdit();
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
