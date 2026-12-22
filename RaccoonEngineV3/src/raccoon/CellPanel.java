package raccoon;

/** The settings that painting and filling put in cells. See Cell for what each one means. */
public class CellPanel extends SettingsPanel {

	/** Never part of the map itself: cells get copies of it. */
	Cell brush = new Cell();

	public CellPanel(Editor editor) {
		super(editor, "Cells to paint");
		int limit = Screen.LIMIT_MAP_COORD;

		// The floor can't be above the ceiling, so moving one past the other takes it along.
		addNumber("Floor height", 0, limit, () -> brush.floor_height, h -> {
			brush.floor_height = h;
			brush.ceil_height = Math.max(h, brush.ceil_height);
		});
		addNumber("Ceiling height", 0, limit, () -> brush.ceil_height, h -> {
			brush.ceil_height = h;
			brush.floor_height = Math.min(h, brush.floor_height);
		});

		addTitle("Floor");
		addChoice("Texture", editor.texture_names, () -> brush.floor_texture, t -> brush.floor_texture = t);
		addBrightness(() -> brush.floor_brightness, b -> brush.floor_brightness = b);
		addNumber("Tiled", 0, limit, () -> brush.floor_tiled, t -> brush.floor_tiled = t);
		addCheck("Skip (draw nothing)", () -> brush.floor_skip_texture, s -> brush.floor_skip_texture = s);

		addTitle("Ceiling");
		addChoice("Texture", editor.texture_names, () -> brush.ceil_texture, t -> brush.ceil_texture = t);
		addBrightness(() -> brush.ceil_brightness, b -> brush.ceil_brightness = b);
		addNumber("Tiled", 0, limit, () -> brush.ceil_tiled, t -> brush.ceil_tiled = t);
		addCheck("Skip (show the sky)", () -> brush.ceil_skip_texture, s -> brush.ceil_skip_texture = s);

		addTitle("Lower wall (floor sticks up)");
		addChoice("Texture", editor.texture_names, () -> brush.lower_texture, t -> brush.lower_texture = t);
		addBrightness(() -> brush.lower_brightness, b -> brush.lower_brightness = b);
		addNumber("Tiled", 0, limit, () -> brush.lower_tiled, t -> brush.lower_tiled = t);
		addCheck("Skip (draw nothing)", () -> brush.lower_skip_texture, s -> brush.lower_skip_texture = s);

		addTitle("Upper wall (ceiling hangs)");
		addChoice("Texture", editor.texture_names, () -> brush.upper_texture, t -> brush.upper_texture = t);
		addBrightness(() -> brush.upper_brightness, b -> brush.upper_brightness = b);
		addNumber("Tiled", 0, limit, () -> brush.upper_tiled, t -> brush.upper_tiled = t);
		addCheck("Skip (draw nothing)", () -> brush.upper_skip_texture, s -> brush.upper_skip_texture = s);
	}

	/** Copies a cell of the map into the brush. */
	public void pick(Cell cell) {
		brush = Rmap.copyCell(cell);
		refresh();
	}
}
