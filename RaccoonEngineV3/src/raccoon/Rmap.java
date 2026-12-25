package raccoon;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;

/** Reads and writes .rmap map files (format version 1) - the files the map editor saves into data/maps/. */
public class Rmap {

	public static final int VERSION = 1;

	/** One map file, read and ready for Screen.installWorld. */
	public static class World {
		public int map_width;
		public int map_height;
		public Cell[] cells;
		public Edge[] verticals;
		public boolean[] line_active;
		public String boundary_texture;
		public int boundary_brightness;
		public double boundary_tiled;
		public boolean boundary_skip_texture;
		public ArrayList<Sprite> sprites = new ArrayList<>();

		/** A copy to go back to with Undo. It shares the cells and edges, which the editor never changes, only replaces. */
		public World copy() {
			World w = new World();
			w.map_width = map_width;
			w.map_height = map_height;
			w.cells = cells.clone();
			w.verticals = verticals.clone();
			w.line_active = line_active.clone();
			w.boundary_texture = boundary_texture;
			w.boundary_brightness = boundary_brightness;
			w.boundary_tiled = boundary_tiled;
			w.boundary_skip_texture = boundary_skip_texture;
			for (Sprite s : sprites) w.sprites.add(s.copy());
			return w;
		}

		/** This map in another size. */
		public World resized(int width, int height, Cell fill) {
			World w = copy();
			w.map_width = width;
			w.map_height = height;
			w.cells = new Cell[width * height];
			w.verticals = new Edge[(width + 1) * (height + 1) * 2];
			for (int z = 0; z < height; z++) {
				for (int x = 0; x < width; x++) {
					boolean is_new = x >= map_width || z >= map_height;
					w.cells[z * width + x] = is_new ? copyCell(fill) : cells[z * map_width + x];
					if (is_new) continue;
					for (int orientation = 0; orientation <= 1; orientation++) {
						if (!isInteriorLine(width, height, x, z, orientation)) continue;
						w.verticals[Screen.lineSlot(width, x, z, orientation)] =
								verticals[Screen.lineSlot(map_width, x, z, orientation)];
					}
				}
			}
			w.sprites.removeIf(s -> s.sprite_x_pos >= width || s.sprite_z_pos >= height);
			w.findActiveLines();
			return w;
		}

		/** Works out which lines the renderer has to stop at. */
		private void findActiveLines() {
			line_active = new boolean[verticals.length];
			for (int z = 0; z <= map_height; z++) {
				for (int x = 0; x <= map_width; x++) {
					if (z < map_height) {
						line_active[Screen.lineSlot(map_width, x, z, 0)] =
								Screen.isLineActive(cells, verticals, map_width, map_height, x, z, 0);
					}
					if (x < map_width) {
						line_active[Screen.lineSlot(map_width, x, z, 1)] =
								Screen.isLineActive(cells, verticals, map_width, map_height, x, z, 1);
					}
				}
			}
		}
	}

	/** An empty map: a flat floor, a ceiling 4 cells up, and one texture everywhere. */
	public static World newWorld(int width, int height, String texture) {
		Cell plain = new Cell();
		plain.ceil_height = 4;
		plain.floor_texture = plain.ceil_texture = plain.lower_texture = plain.upper_texture = texture;
		plain.floor_brightness = plain.ceil_brightness = Table.NUM_LIGHT_LEVELS / 2;
		plain.lower_brightness = plain.upper_brightness = Table.NUM_LIGHT_LEVELS / 2;
		plain.floor_tiled = plain.ceil_tiled = plain.lower_tiled = plain.upper_tiled = 1;

		World w = new World();   // 0 x 0 cells, then grown to size
		w.cells = new Cell[0];
		w.verticals = new Edge[0];
		w.line_active = new boolean[0];
		w.boundary_texture = texture;
		w.boundary_brightness = Table.NUM_LIGHT_LEVELS / 2;
		w.boundary_tiled = 1;
		return w.resized(width, height, plain);
	}

	public static World read(byte[] data) throws IOException {
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
		if (!new String(in.readNBytes(4), StandardCharsets.US_ASCII).equals("RMAP")
				|| in.readUnsignedShort() != VERSION) {
			throw new IOException("This is not a version " + VERSION + " .rmap file.");
		}
		World w = new World();
		w.map_width = in.readUnsignedShort();
		w.map_height = in.readUnsignedShort();
		w.boundary_texture = readString(in);
		w.boundary_brightness = readBrightness(in);
		w.boundary_tiled = in.readDouble();
		w.boundary_skip_texture = in.readBoolean();

		// The cell settings table: every different cell once.
		Cell[] table = new Cell[in.readInt()];
		for (int i = 0; i < table.length; i++) {
			table[i] = readCell(in);
		}
		// Every cell gets its OWN copy of its table entry, so a script changing one
		// cell can never change another.
		w.cells = new Cell[w.map_width * w.map_height];
		for (int i = 0; i < w.cells.length; i++) {
			w.cells[i] = copyCell(table[in.readInt()]);
		}

		w.verticals = new Edge[(w.map_width + 1) * (w.map_height + 1) * 2];
		int edge_count = in.readInt();
		for (int i = 0; i < edge_count; i++) {
			int x = in.readUnsignedShort();
			int z = in.readUnsignedShort();
			int orientation = in.readUnsignedByte();
			Edge e = new Edge();
			e.solid = in.readBoolean();
			e.bottom_enabled = in.readBoolean();
			e.bottom_texture = readString(in);
			e.bottom_brightness = readBrightness(in);
			e.bottom_tiled = in.readDouble();
			e.bottom_skip_texture = in.readBoolean();
			e.middle_enabled = in.readBoolean();
			e.middle_texture = readString(in);
			e.middle_brightness = readBrightness(in);
			e.middle_tiled = in.readDouble();
			e.middle_skip_texture = in.readBoolean();
			e.top_enabled = in.readBoolean();
			e.top_texture = readString(in);
			e.top_brightness = readBrightness(in);
			e.top_tiled = in.readDouble();
			e.top_skip_texture = in.readBoolean();
			w.verticals[Screen.lineSlot(w.map_width, x, z, orientation)] = e;
		}

		int sprite_count = in.readUnsignedShort();
		for (int i = 0; i < sprite_count; i++) {
			String id = readString(in);
			String image = readString(in);
			double x = in.readDouble();
			double z = in.readDouble();
			boolean stand_on_floor = in.readBoolean();
			double y = in.readDouble();
			double size = in.readDouble();
			int light = readBrightness(in);
			String behavior_script = readString(in);
			double collision_radius = in.readDouble();
			double direction = in.readDouble();
			if (stand_on_floor) {
				// Heights never change at runtime, so working this out once here is enough.
				y = yOnFloor(w.cells[(int) z * w.map_width + (int) x], size);
			}
			// "" in the file means "no behaviour script"; the engine uses null for that.
			Sprite sprite = new Sprite(id, x, y, z, size, image, behavior_script.isEmpty() ? null : behavior_script,
					light, collision_radius, direction);
			sprite.stand_on_floor = stand_on_floor;
			w.sprites.add(sprite);
		}

		// Done here, on whatever thread is loading, so the swap on the game thread stays instant.
		w.findActiveLines();
		return w;
	}

	/** The y of the middle of a sprite that stands on a cell's floor. */
	public static double yOnFloor(Cell under, double size) {
		return under.floor_height + size / (2 * Camera.retina_dist);
	}

	// =============================================================== writing

	/** Turns a world back into the bytes of a map file. */
	public static byte[] write(World w) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		out.writeBytes("RMAP");
		out.writeShort(VERSION);
		out.writeShort(w.map_width);
		out.writeShort(w.map_height);
		writeSurface(out, w.boundary_texture, w.boundary_brightness, w.boundary_tiled, w.boundary_skip_texture);

		// The cell settings table: every different cell once, in the order they turn up.
		LinkedHashMap<ByteBuffer, Integer> table = new LinkedHashMap<>();
		int[] indexes = new int[w.cells.length];
		for (int i = 0; i < w.cells.length; i++) {
			ByteBuffer cell = ByteBuffer.wrap(cellBytes(w.cells[i]));
			table.putIfAbsent(cell, table.size());
			indexes[i] = table.get(cell);
		}
		out.writeInt(table.size());
		for (ByteBuffer cell : table.keySet()) out.write(cell.array());
		for (int index : indexes) out.writeInt(index);

		int edge_count = 0;
		for (Edge e : w.verticals) {
			if (e != null) edge_count++;
		}
		out.writeInt(edge_count);
		for (int slot = 0; slot < w.verticals.length; slot++) {
			Edge e = w.verticals[slot];
			if (e == null) continue;
			// Screen.lineSlot, backwards.
			out.writeShort(slot / 2 % (w.map_width + 1));
			out.writeShort(slot / 2 / (w.map_width + 1));
			out.writeByte(slot % 2);
			out.writeBoolean(e.solid);
			out.writeBoolean(e.bottom_enabled);
			writeSurface(out, e.bottom_texture, e.bottom_brightness, e.bottom_tiled, e.bottom_skip_texture);
			out.writeBoolean(e.middle_enabled);
			writeSurface(out, e.middle_texture, e.middle_brightness, e.middle_tiled, e.middle_skip_texture);
			out.writeBoolean(e.top_enabled);
			writeSurface(out, e.top_texture, e.top_brightness, e.top_tiled, e.top_skip_texture);
		}

		out.writeShort(w.sprites.size());
		for (Sprite s : w.sprites) {
			writeString(out, s.ID);
			writeString(out, s.spritename);
			out.writeDouble(s.sprite_x_pos);
			out.writeDouble(s.sprite_z_pos);
			out.writeBoolean(s.stand_on_floor);
			out.writeDouble(s.sprite_y_pos);
			out.writeDouble(s.sprite_length);
			writeBrightness(out, s.sprite_brightness);
			writeString(out, s.behavior_script == null ? "" : s.behavior_script);
			out.writeDouble(s.collision_radius);
			out.writeDouble(s.direction_rad);
		}
		out.writeBytes("END!");
		return bytes.toByteArray();
	}

	private static byte[] cellBytes(Cell c) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		out.writeDouble(c.floor_height);
		out.writeDouble(c.ceil_height);
		writeSurface(out, c.floor_texture, c.floor_brightness, c.floor_tiled, c.floor_skip_texture);
		writeSurface(out, c.ceil_texture, c.ceil_brightness, c.ceil_tiled, c.ceil_skip_texture);
		writeSurface(out, c.lower_texture, c.lower_brightness, c.lower_tiled, c.lower_skip_texture);
		writeSurface(out, c.upper_texture, c.upper_brightness, c.upper_tiled, c.upper_skip_texture);
		return bytes.toByteArray();
	}

	private static void writeSurface(DataOutputStream out, String texture, int brightness, double tiled,
			boolean skip_texture) throws IOException {
		writeString(out, texture);
		writeBrightness(out, brightness);
		out.writeDouble(tiled);
		out.writeBoolean(skip_texture);
	}

	/** A light level as 0.0 - 1.0. Reading it back gives the same light level. */
	private static void writeBrightness(DataOutputStream out, int light) throws IOException {
		out.writeDouble(light / (double) (Table.NUM_LIGHT_LEVELS - 1));
	}

	private static void writeString(DataOutputStream out, String text) throws IOException {
		byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		out.writeShort(bytes.length);
		out.write(bytes);
	}

	// ======================================================== pieces of read()

	private static Cell readCell(DataInputStream in) throws IOException {
		Cell c = new Cell();
		c.floor_height = in.readDouble();
		c.ceil_height = in.readDouble();
		c.floor_texture = readString(in);
		c.floor_brightness = readBrightness(in);
		c.floor_tiled = in.readDouble();
		c.floor_skip_texture = in.readBoolean();
		c.ceil_texture = readString(in);
		c.ceil_brightness = readBrightness(in);
		c.ceil_tiled = in.readDouble();
		c.ceil_skip_texture = in.readBoolean();
		c.lower_texture = readString(in);
		c.lower_brightness = readBrightness(in);
		c.lower_tiled = in.readDouble();
		c.lower_skip_texture = in.readBoolean();
		c.upper_texture = readString(in);
		c.upper_brightness = readBrightness(in);
		c.upper_tiled = in.readDouble();
		c.upper_skip_texture = in.readBoolean();
		return c;
	}

	static Cell copyCell(Cell from) {
		Cell c = new Cell();
		c.floor_height = from.floor_height;
		c.ceil_height = from.ceil_height;
		c.floor_texture = from.floor_texture;
		c.floor_brightness = from.floor_brightness;
		c.floor_tiled = from.floor_tiled;
		c.floor_skip_texture = from.floor_skip_texture;
		c.ceil_texture = from.ceil_texture;
		c.ceil_brightness = from.ceil_brightness;
		c.ceil_tiled = from.ceil_tiled;
		c.ceil_skip_texture = from.ceil_skip_texture;
		c.lower_texture = from.lower_texture;
		c.lower_brightness = from.lower_brightness;
		c.lower_tiled = from.lower_tiled;
		c.lower_skip_texture = from.lower_skip_texture;
		c.upper_texture = from.upper_texture;
		c.upper_brightness = from.upper_brightness;
		c.upper_tiled = from.upper_tiled;
		c.upper_skip_texture = from.upper_skip_texture;
		return c;
	}

	/** Edges can only be between two cells, not on the outside of the map. */
	private static boolean isInteriorLine(int width, int height, int x, int z, int orientation) {
		if (orientation == 0) {
			return x >= 1 && x <= width - 1 && z >= 0 && z <= height - 1;
		}
		return z >= 1 && z <= height - 1 && x >= 0 && x <= width - 1;
	}

	/** Brightness is 0.0 - 1.0 in the file and a light level int in the engine. */
	private static int readBrightness(DataInputStream in) throws IOException {
		return (int) (in.readDouble() * (Table.NUM_LIGHT_LEVELS - 1));
	}

	/** A u16 byte length, then that many bytes of UTF-8. */
	private static String readString(DataInputStream in) throws IOException {
		return new String(in.readNBytes(in.readUnsignedShort()), StandardCharsets.UTF_8);
	}
}
