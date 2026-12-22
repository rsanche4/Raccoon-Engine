package raccoon;

/**
 * The settings that painting puts on edges, the lines between cells. See Edge for what each
 * one means. With nothing ticked, painting clears edges.
 */
public class EdgePanel extends SettingsPanel {

	/** Never part of the map itself: edges get copies of it. */
	Edge brush = new Edge();

	public EdgePanel(Editor editor) {
		super(editor, "Edges to paint");
		int limit = Screen.LIMIT_MAP_COORD;

		addCheck("Solid (blocks player)", () -> brush.solid, s -> brush.solid = s);

		addTitle("Middle (fence, glass)");
		addCheck("Use", () -> brush.middle_enabled, on -> brush.middle_enabled = on);
		addChoice("Texture", editor.texture_names, () -> brush.middle_texture, t -> brush.middle_texture = t);
		addBrightness(() -> brush.middle_brightness, b -> brush.middle_brightness = b);
		addNumber("Tiled", 0, limit, () -> brush.middle_tiled, t -> brush.middle_tiled = t);
		addCheck("Skip (draw nothing)", () -> brush.middle_skip_texture, s -> brush.middle_skip_texture = s);

		addTitle("Instead of the lower wall");
		addCheck("Use", () -> brush.bottom_enabled, on -> brush.bottom_enabled = on);
		addChoice("Texture", editor.texture_names, () -> brush.bottom_texture, t -> brush.bottom_texture = t);
		addBrightness(() -> brush.bottom_brightness, b -> brush.bottom_brightness = b);
		addNumber("Tiled", 0, limit, () -> brush.bottom_tiled, t -> brush.bottom_tiled = t);
		addCheck("Skip (draw nothing)", () -> brush.bottom_skip_texture, s -> brush.bottom_skip_texture = s);

		addTitle("Instead of the upper wall");
		addCheck("Use", () -> brush.top_enabled, on -> brush.top_enabled = on);
		addChoice("Texture", editor.texture_names, () -> brush.top_texture, t -> brush.top_texture = t);
		addBrightness(() -> brush.top_brightness, b -> brush.top_brightness = b);
		addNumber("Tiled", 0, limit, () -> brush.top_tiled, t -> brush.top_tiled = t);
		addCheck("Skip (draw nothing)", () -> brush.top_skip_texture, s -> brush.top_skip_texture = s);
	}

	/** Copies an edge of the map into the brush. null, an edge with nothing set, unticks everything. */
	public void pick(Edge edge) {
		if (edge != null) {
			brush = edge.copy();
		} else {
			brush.solid = false;
			brush.bottom_enabled = false;
			brush.middle_enabled = false;
			brush.top_enabled = false;
		}
		refresh();
	}

	/** Starts again with nothing set, using one texture for all three bands. */
	public void reset(String texture) {
		brush = new Edge();
		brush.bottom_texture = brush.middle_texture = brush.top_texture = texture;
		brush.bottom_brightness = brush.middle_brightness = brush.top_brightness = Table.NUM_LIGHT_LEVELS / 2;
		brush.bottom_tiled = brush.middle_tiled = brush.top_tiled = 1;
		refresh();
	}
}
