package raccoon;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;

/** Finds the game's files and loads each one the first time it is needed. File names must be unique, even across folders. */
public class ResourceManager {

	// ---------------------------------------------------------- where stuff is

	public static final String FOLDER_BGM = "bgm";
	public static final String FOLDER_FONTS = "fonts";
	public static final String FOLDER_MAPS = "maps";
	public static final String FOLDER_PICS = "pics";
	public static final String FOLDER_SCRIPTS = "scripts";
	public static final String FOLDER_SE = "se";
	public static final String FOLDER_SKYBOX = "skybox";
	public static final String FOLDER_SPRITES = "sprites";
	public static final String FOLDER_TEX = "tex";

	public static final String[] ALL_FOLDERS = {
		FOLDER_BGM, FOLDER_FONTS, FOLDER_MAPS, FOLDER_PICS,
		FOLDER_SCRIPTS, FOLDER_SE, FOLDER_SKYBOX, FOLDER_SPRITES, FOLDER_TEX
	};

	private static final String IMG_TYPE = ".png";
	private static final String FONT_TYPE = ".ttf";
	private static final String SOUND_TYPE = ".wav";
	private static final String MAP_TYPE = ".rmap";
	private static final String SCRIPT_TYPE = ".lua";

	private static final HashMap<String, String> REQUIRED_EXT = new HashMap<>();
	static {
		REQUIRED_EXT.put(FOLDER_BGM, SOUND_TYPE);
		REQUIRED_EXT.put(FOLDER_SE, SOUND_TYPE);
		REQUIRED_EXT.put(FOLDER_FONTS, FONT_TYPE);
		REQUIRED_EXT.put(FOLDER_MAPS, MAP_TYPE);
		REQUIRED_EXT.put(FOLDER_SCRIPTS, SCRIPT_TYPE);
		REQUIRED_EXT.put(FOLDER_PICS, IMG_TYPE);
		REQUIRED_EXT.put(FOLDER_SKYBOX, IMG_TYPE);
		REQUIRED_EXT.put(FOLDER_SPRITES, IMG_TYPE);
		REQUIRED_EXT.put(FOLDER_TEX, IMG_TYPE);
	}

	private static final String DATA_RPK = "data.rpk";
	private static final String DATA_FOLDER = "data";

	/** The folder that holds data/. */
	public static File game_folder = new File(System.getProperty("raccoon.game", "")).getAbsoluteFile();

	/** Flip to true (or pass --pack on the command line) to write data.rpk at startup. */
	public static boolean pack_into_rpk = false;

	// ------------------------------------------------------------- the catalog

	/** One known asset. Either file != null (loose folder) or rpk_entry != null (packed). */
	public static class AssetEntry {
		public String name;
		public String folder;
		public String type;
		public File file;
		public Rpk.Entry rpk_entry;
	}

	/** Everything the engine knows exists, keyed by bare filename ("wood.png"). */
	public static final HashMap<String, AssetEntry> catalog = new HashMap<>();
	private static Rpk rpk = null;

	// -------------------------------------------------------------- the caches

	public static final ConcurrentHashMap<String, Texture> images = new ConcurrentHashMap<>();
	/** Font glyphs, keyed "<char>_<fontfile>" e.g. "A_system_font.ttf". */
	public static final ConcurrentHashMap<String, Texture> fonts = new ConcurrentHashMap<>();
	/** Scripts (plain text), keyed by filename. */
	public static final ConcurrentHashMap<String, String> level_data = new ConcurrentHashMap<>();
	public static final ConcurrentHashMap<String, byte[]> sounds = new ConcurrentHashMap<>();
	/** Raw file bytes, keyed by filename. Used for maps (.rmap). */
	public static final ConcurrentHashMap<String, byte[]> raw_data = new ConcurrentHashMap<>();

	public static ArrayList<Event> active_scripts = new ArrayList<>();
	public static HashMap<String, Sprite> sprites = new HashMap<>();

	/** Pink and black squares, drawn where a picture is missing. */
	private static final Texture MISSING_TEXTURE = new Texture(new int[] { 0xF0F, 0, 0, 0xF0F }, 2, 2);

	// ----------------------------------------------------- loading-screen state

	/** Read by Screen every frame. While true the world is not drawn. */
	public static volatile boolean is_loading = false;
	public static volatile String loading_message = "LOADING";
	/** 0.0 to 1.0, or negative for "no idea how long this takes". */
	public static volatile double loading_progress = -1;

	// =============================================================== start up

	/** Builds the catalog. */
	public static void index() {
		ImageIO.setUseCache(false);   // no temporary files
		catalog.clear();

		File rpk_file = new File(game_folder, DATA_RPK);
		File data_folder_file = new File(game_folder, DATA_FOLDER);

		if (data_folder_file.exists() && data_folder_file.isDirectory()) {
			indexFolder(data_folder_file);
			if (pack_into_rpk) {
				packNow();
			}
		} else if (rpk_file.exists()) {
			indexRpk(rpk_file);
		} else {
			throw new RuntimeException("[ResourceManager] Fatal: neither '" + DATA_FOLDER
					+ "/' nor '" + DATA_RPK + "' were found. Cannot load game data.");
		}

		if (!catalog.containsKey("init" + SCRIPT_TYPE)) {
			throw new RuntimeException("[ResourceManager] Fatal: 'init.lua' not found in "
					+ FOLDER_SCRIPTS + "/. An init script is required.");
		}
		active_scripts.add(new Event("init" + SCRIPT_TYPE, 1));
	}

	private static void indexFolder(File data_folder_file) {
		for (String folder : ALL_FOLDERS) {
			File dir = new File(data_folder_file, folder);
			String required = REQUIRED_EXT.get(folder);
			File[] files = dir.listFiles(File::isFile);
			if (files == null) continue;   // no such folder: a game without music needs no bgm/
			for (File f : files) {
				if (!f.getName().toLowerCase().endsWith(required)) {
					throw new RuntimeException("[ResourceManager] Fatal: unsupported file format '"
							+ f.getName() + "' found in '" + folder + "'. Only " + required
							+ " files are supported here.");
				}
				AssetEntry e = new AssetEntry();
				e.name = f.getName();
				e.folder = folder;
				e.type = required;
				e.file = f;
				catalog.put(e.name, e);
			}
		}
	}

	private static void indexRpk(File rpk_file) {
		try {
			rpk = Rpk.open(rpk_file);
		} catch (IOException ex) {
			throw new RuntimeException("[ResourceManager] Fatal: could not open '"
					+ DATA_RPK + "': " + ex.getMessage());
		}
		for (Rpk.Entry re : rpk.entries()) {
			AssetEntry e = new AssetEntry();
			e.name = re.name;
			e.folder = re.folder;
			e.type = REQUIRED_EXT.get(re.folder);
			e.rpk_entry = re;
			catalog.put(e.name, e);
		}
	}

	/** Writes the current data/ folder out as data.rpk. */
	public static void packNow() {
		File src = new File(game_folder, DATA_FOLDER);
		if (!src.isDirectory()) {
			throw new RuntimeException("[ResourceManager] There is no '" + DATA_FOLDER + "/' folder to pack.");
		}
		try {
			Rpk.pack(src, new File(game_folder, DATA_RPK), ALL_FOLDERS);
			System.out.println("[ResourceManager] Wrote " + DATA_RPK + " ("
					+ catalog.size() + " assets). You can ship just that one file now.");
		} catch (IOException ex) {
			System.err.println("[ResourceManager] Failed to write " + DATA_RPK + ": " + ex.getMessage());
		}
	}

	// ========================================================= raw byte access

	private static AssetEntry find(String name) {
		AssetEntry e = catalog.get(name);
		if (e == null) {
			throw new RuntimeException("[ResourceManager] There is no file called '" + name + "'.");
		}
		return e;
	}

	/** Reads an asset's raw bytes, from the folder or out of the pack. */
	private static byte[] readBytes(String name) {
		AssetEntry e = find(name);
		try {
			return e.file != null ? Files.readAllBytes(e.file.toPath()) : rpk.read(e.rpk_entry);
		} catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	// =============================================================== accessors

	/** Returns a texture, loading it on first use. */
	public static Texture getImage(String name) {
		Texture cached = images.get(name);
		if (cached != null) {
			cached.used = true;
			return cached;
		}

		AssetEntry e = catalog.get(name);
		if (e == null) {
			System.err.println("[ResourceManager] Unknown image '" + name + "'.");
			return MISSING_TEXTURE;
		}
		// computeIfAbsent is atomic per key, so two render threads asking at the
		// same moment decode it exactly once.
		return images.computeIfAbsent(name, n -> loadImage(e));
	}

	private static Texture loadImage(AssetEntry e) {
		try {
			BufferedImage image = ImageIO.read(new ByteArrayInputStream(readBytes(e.name)));
			validateImage(e, image);
			return toTexture(image);
		} catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** Turns every pixel into a palette colour, or -1 if it is see-through. */
	private static Texture toTexture(BufferedImage image) {
		int IMG_WID = image.getWidth();
		int IMG_HEI = image.getHeight();
		// Drawing it into this format is much faster than image.getRGB.
		BufferedImage argb = new BufferedImage(IMG_WID, IMG_HEI, BufferedImage.TYPE_INT_ARGB);
		argb.createGraphics().drawImage(image, 0, 0, null);
		int[] pixels = ((DataBufferInt) argb.getRaster().getDataBuffer()).getData();
		for (int i = 0; i < pixels.length; i++) {
			int color = pixels[i];
			if ((color >>> 24) == 0) {
				pixels[i] = -1;
			} else {
				int r = (color >> 16) & 0xFF;
				int g = (color >> 8) & 0xFF;
				int b = color & 0xFF;
				pixels[i] = Table.findClosestColorIndex(r, g, b);
			}
		}
		return new Texture(pixels, IMG_WID, IMG_HEI);
	}

	/** Sprites and skies must have the right size. */
	private static void validateImage(AssetEntry e, BufferedImage bi) {
		if (FOLDER_SPRITES.equals(e.folder)) {
			int h = bi.getHeight();
			int expected_w = Table.SPRITE_NUM_DIRECTIONS * h;
			if (bi.getWidth() != expected_w) {
				throw new RuntimeException("[ResourceManager] Sprite '" + e.name + "' has wrong dimensions ("
						+ bi.getWidth() + "x" + h + "). Expected width = "
						+ Table.SPRITE_NUM_DIRECTIONS + " * height = " + expected_w + ".");
			}
		} else if (FOLDER_SKYBOX.equals(e.folder)) {
			if (bi.getWidth() != Table.SKYBOX_WID) {
				throw new RuntimeException("[ResourceManager] Skybox '" + e.name + "' has wrong width ("
						+ bi.getWidth() + "). Expected " + Table.SKYBOX_WID + " (4 * GAME_WID).");
			}
			if (bi.getHeight() < Main.GAME_HEI) {
				throw new RuntimeException("[ResourceManager] Skybox '" + e.name + "' is too short ("
						+ bi.getHeight() + "). Needs at least GAME_HEI = " + Main.GAME_HEI
						+ ", and " + Table.SKYBOX_HEI + " to get the full look up/down range.");
			}
		}
	}

	/** Script text, loaded on first use. */
	public static String getText(String name) {
		return level_data.computeIfAbsent(name,
				n -> new String(readBytes(n), StandardCharsets.UTF_8).replace("\r\n", "\n"));
	}

	/** WAV bytes, loaded on first use. Sound plays straight from these. */
	public static byte[] getSoundBytes(String name) {
		return sounds.computeIfAbsent(name, n -> readBytes(n));
	}

	/** A file's raw bytes (maps), loaded on first use. */
	public static byte[] getBytes(String name) {
		return raw_data.computeIfAbsent(name, n -> readBytes(n));
	}

	/** One glyph of a font. */
	public static Texture getGlyph(char c, String font_file) {
		String key = c + "_" + font_file;
		Texture cached = fonts.get(key);
		if (cached != null) return cached;
		loadFont(font_file);
		return fonts.get(key);
	}

	private static synchronized void loadFont(String font_file) {
		// Another thread may have finished while we waited on the lock.
		if (fonts.containsKey("A_" + font_file)) return;

		try {
			Font font = Font.createFont(Font.TRUETYPE_FONT,
					new ByteArrayInputStream(readBytes(font_file))).deriveFont(16f);
			BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
			Graphics2D probe_g = probe.createGraphics();
			probe_g.setFont(font);
			FontMetrics metrics = probe_g.getFontMetrics();
			probe_g.dispose();
			int glyph_height = metrics.getAscent() + metrics.getDescent();
			for (int code = 32; code <= 126; code++) {
				char c = (char) code;
				int glyph_width = metrics.charWidth(c);
				if (glyph_width <= 0) continue;
				BufferedImage glyph_image = new BufferedImage(glyph_width, glyph_height, BufferedImage.TYPE_INT_ARGB);
				Graphics2D g = glyph_image.createGraphics();
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
				g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
				g.setFont(font);
				g.setColor(Color.WHITE);
				g.drawString(String.valueOf(c), 0, metrics.getAscent());
				g.dispose();
				fonts.put(c + "_" + font_file, toTexture(glyph_image));
			}
		} catch (FontFormatException | IOException ex) {
			throw new RuntimeException("[ResourceManager] Could not read font '" + font_file + "'.", ex);
		}
	}

	// ============================================================ load / unload

	/** Force something into memory ahead of time. */
	public static void load(String name) {
		AssetEntry e = find(name);
		if (IMG_TYPE.equals(e.type)) getImage(name);
		else if (FONT_TYPE.equals(e.type)) loadFont(name);
		else if (SOUND_TYPE.equals(e.type)) getSoundBytes(name);
		else if (MAP_TYPE.equals(e.type)) getBytes(name);
		else getText(name);
	}

	/** Drop one asset from memory. It reloads by itself if something asks again. */
	public static void unload(String name) {
		images.remove(name);
		sounds.remove(name);
		level_data.remove(name);
		raw_data.remove(name);
		fonts.keySet().removeIf(k -> k.endsWith("_" + name));
		ScriptRunner.forget(name);
	}

	/** Frees the pictures that nothing has drawn since the last map change. */
	public static void unloadOldImages() {
		images.values().removeIf(image -> !image.used);
		images.values().forEach(image -> image.used = false);
	}

	/** Drop everything cached. The catalog stays, so nothing is permanently lost. */
	public static void unloadAll() {
		images.clear();
		sounds.clear();
		level_data.clear();
		raw_data.clear();
		fonts.clear();
		ScriptRunner.forgetAll();
	}

	public static boolean isLoaded(String name) {
		return images.containsKey(name) || sounds.containsKey(name) || level_data.containsKey(name)
				|| raw_data.containsKey(name) || fonts.containsKey("A_" + name);
	}

	public static int loadedCount() {
		return images.size() + sounds.size() + level_data.size() + raw_data.size() + fonts.size();
	}

	/** Every asset in one folder, reporting progress for a loading screen. */
	public static void loadFolder(String folder) {
		ArrayList<String> names = new ArrayList<>();
		for (Map.Entry<String, AssetEntry> en : catalog.entrySet()) {
			if (folder.equals(en.getValue().folder)) names.add(en.getKey());
		}
		for (int i = 0; i < names.size(); i++) {
			load(names.get(i));
			loading_progress = (i + 1) / (double) names.size();
		}
	}

	/** Loads every catalogued asset and runs all the size checks. */
	public static void validateAll() {
		for (String name : new ArrayList<>(catalog.keySet())) {
			load(name);
		}
	}
}
