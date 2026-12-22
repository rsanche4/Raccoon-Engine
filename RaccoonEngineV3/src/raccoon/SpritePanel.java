package raccoon;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.*;

/**
 * The settings of the selected sprite, on the right of the editor.
 *
 * Every row is one setting: a label, a way to show it (get) and a way to change it (set).
 * A text row takes effect on Enter or when you click elsewhere. A set that can't use the
 * text throws IllegalArgumentException; the reason is shown and the old value comes back.
 */
public class SpritePanel extends JPanel {

	private final Editor editor;
	private final JPanel rows = new JPanel(new GridLayout(0, 2, 4, 4));
	/** One per row: puts the sprite's value in the row. */
	private final ArrayList<Runnable> refreshers = new ArrayList<>();
	/** One per row: puts the row's value in the sprite, if it was changed. */
	private final ArrayList<Runnable> appliers = new ArrayList<>();

	public final DefaultComboBoxModel<String> images = new DefaultComboBoxModel<>();
	public final DefaultComboBoxModel<String> scripts = new DefaultComboBoxModel<>();

	public SpritePanel(Editor editor) {
		super(new BorderLayout());
		this.editor = editor;
		setBorder(BorderFactory.createTitledBorder("Selected sprite"));
		add(rows, BorderLayout.NORTH);

		addText("Id", () -> sprite().ID, text -> editor.renameSelected(text));
		addChoice("Image", images, () -> sprite().spritename, name -> sprite().spritename = name);
		addText("X", () -> show(sprite().sprite_x_pos),
				text -> sprite().sprite_x_pos = number(text, 0, Math.nextDown((double) Screen.map_width)));
		addText("Z", () -> show(sprite().sprite_z_pos),
				text -> sprite().sprite_z_pos = number(text, 0, Math.nextDown((double) Screen.map_height)));
		addText("Y (its middle)", () -> show(sprite().sprite_y_pos), text -> {
			sprite().sprite_y_pos = number(text, -Screen.LIMIT_MAP_COORD, Screen.LIMIT_MAP_COORD);
			sprite().stand_on_floor = false;
		});
		addCheck("Stand on floor", () -> sprite().stand_on_floor, on -> sprite().stand_on_floor = on);
		addText("Size (320 = 1 cell)", () -> show(sprite().sprite_length),
				text -> sprite().sprite_length = number(text, 1, 1_000_000));
		addText("Brightness (0 to 1)", () -> show(sprite().sprite_brightness / (Table.NUM_LIGHT_LEVELS - 1.0)),
				text -> sprite().sprite_brightness =
						(int) Math.round(number(text, 0, 1) * (Table.NUM_LIGHT_LEVELS - 1)));
		addText("Facing (degrees)", () -> show(Math.toDegrees(sprite().direction_rad)),
				text -> sprite().direction_rad = Math.toRadians(number(text, -360, 360)));
		addText("Collision radius", () -> show(sprite().collision_radius),
				text -> sprite().collision_radius = number(text, 0, Screen.LIMIT_MAP_COORD));
		addChoice("Script", scripts, () -> sprite().behavior_script == null ? "" : sprite().behavior_script,
				name -> sprite().behavior_script = name.isEmpty() ? null : name);
		refresh();
	}

	private Sprite sprite() {
		return editor.selected;
	}

	/** Shows the selected sprite's settings, or empty rows when nothing is selected. */
	public void refresh() {
		for (Runnable refresher : refreshers) refresher.run();
	}

	/** Applies text that was typed but not entered yet. Call before selecting or saving. */
	public void applyAll() {
		for (Runnable applier : appliers) applier.run();
	}

	// ==================================================================== rows

	private void addText(String label, Supplier<String> get, Consumer<String> set) {
		JTextField field = new JTextField();
		refreshers.add(() -> field.setText(sprite() == null ? "" : get.get()));
		Runnable apply = () -> change(field.getText().trim(), get, set);
		appliers.add(apply);
		field.addActionListener(e -> apply.run());
		field.addFocusListener(new FocusAdapter() {
			@Override
			public void focusLost(FocusEvent e) {
				apply.run();
			}
		});
		addRow(label, field);
	}

	private void addChoice(String label, DefaultComboBoxModel<String> names, Supplier<String> get, Consumer<String> set) {
		JComboBox<String> box = new JComboBox<>(names);
		refreshers.add(() -> {
			String name = sprite() == null ? null : get.get();
			// The map may name a file that is gone. Show it anyway.
			if (name != null && names.getIndexOf(name) < 0) names.addElement(name);
			box.setSelectedItem(name);
		});
		box.addActionListener(e -> {
			if (box.getSelectedItem() != null) change((String) box.getSelectedItem(), get, set);
		});
		addRow(label, box);
	}

	private void addCheck(String label, Supplier<Boolean> get, Consumer<Boolean> set) {
		JCheckBox box = new JCheckBox();
		refreshers.add(() -> box.setSelected(sprite() != null && get.get()));
		box.addActionListener(e -> {
			set.accept(box.isSelected());
			editor.spriteChanged();
		});
		addRow(label, box);
	}

	private void addRow(String label, JComponent component) {
		refreshers.add(() -> component.setEnabled(sprite() != null));
		rows.add(new JLabel(label));
		rows.add(component);
	}

	/** Changes one setting, unless it already has that value. */
	private void change(String value, Supplier<String> get, Consumer<String> set) {
		if (sprite() == null || value.equals(get.get())) return;
		try {
			set.accept(value);
			editor.spriteChanged();
		} catch (IllegalArgumentException e) {
			editor.message = "Not changed: " + e.getMessage();
			refresh();
		}
	}

	// ================================================================= numbers

	/** At most three decimals, and no ".0" on whole numbers. */
	private static String show(double value) {
		double rounded = Math.round(value * 1000) / 1000.0;
		return rounded == (long) rounded ? String.valueOf((long) rounded) : String.valueOf(rounded);
	}

	private static double number(String text, double min, double max) {
		double value;
		try {
			value = Double.parseDouble(text);
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("\"" + text + "\" is not a number.");
		}
		if (!(value >= min && value <= max)) {
			throw new IllegalArgumentException("it must be from " + show(min) + " to " + show(max) + ".");
		}
		return value;
	}
}
