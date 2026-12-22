package raccoon;

/** The settings of the whole map. Shown while no sprite is selected. */
public class MapPanel extends SettingsPanel {

	public MapPanel(Editor editor) {
		super(editor, "Map");
		int limit = Screen.LIMIT_MAP_COORD;

		// Cells keep their place from the bottom left corner.
		addNumber("Width (X)", 1, limit, () -> (double) map().map_width,
				width -> editor.resizeMap((int) Math.round(width), map().map_height));
		addNumber("Height (Z)", 1, limit, () -> (double) map().map_height,
				height -> editor.resizeMap(map().map_width, (int) Math.round(height)));

		addTitle("Outer wall");
		addChoice("Texture", editor.texture_names, () -> map().boundary_texture, t -> map().boundary_texture = t);
		addBrightness(() -> map().boundary_brightness, b -> map().boundary_brightness = b);
		addNumber("Tiled", 0, limit, () -> map().boundary_tiled, t -> map().boundary_tiled = t);
		addCheck("Skip (draw nothing)", () -> map().boundary_skip_texture, s -> map().boundary_skip_texture = s);
		refresh();
	}

	private Rmap.World map() {
		return editor.world;
	}

	@Override
	protected boolean hasTarget() {
		return map() != null;
	}

	@Override
	protected void changed() {
		Screen.installWorld(map());   // Screen has its own copy of the outer wall's settings
		editor.mapChanged();
	}
}
