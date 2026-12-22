package raccoon;

/** The settings of the selected sprite. */
public class SpritePanel extends SettingsPanel {

	public SpritePanel(Editor editor) {
		super(editor, "Selected sprite");
		int limit = Screen.LIMIT_MAP_COORD;

		addText("Id", () -> sprite().ID, id -> editor.renameSelected(id));
		addChoice("Image", editor.sprite_names, () -> sprite().spritename, name -> sprite().spritename = name);
		addNumber("X", 0, limit, () -> sprite().sprite_x_pos, x -> editor.moveSelected(x, sprite().sprite_z_pos));
		addNumber("Z", 0, limit, () -> sprite().sprite_z_pos, z -> editor.moveSelected(sprite().sprite_x_pos, z));
		addNumber("Y (its middle)", -limit, limit, () -> sprite().sprite_y_pos, y -> {
			sprite().sprite_y_pos = y;
			sprite().stand_on_floor = false;
		});
		addCheck("Stand on floor", () -> sprite().stand_on_floor, on -> sprite().stand_on_floor = on);
		addNumber("Size (320 = 1 cell)", 1, 1_000_000, () -> sprite().sprite_length, size -> sprite().sprite_length = size);
		addBrightness(() -> sprite().sprite_brightness, light -> sprite().sprite_brightness = light);
		addNumber("Facing (degrees)", -360, 360, () -> Math.toDegrees(sprite().direction_rad),
				degrees -> sprite().direction_rad = Math.toRadians(degrees));
		addNumber("Collision radius", 0, limit, () -> sprite().collision_radius, r -> sprite().collision_radius = r);
		addChoice("Script", editor.script_names, () -> sprite().behavior_script == null ? "" : sprite().behavior_script,
				name -> sprite().behavior_script = name.isEmpty() ? null : name);
		refresh();
	}

	private Sprite sprite() {
		return editor.selected;
	}

	@Override
	protected boolean hasTarget() {
		return sprite() != null;
	}

	@Override
	protected void changed() {
		editor.spriteChanged();
	}
}
