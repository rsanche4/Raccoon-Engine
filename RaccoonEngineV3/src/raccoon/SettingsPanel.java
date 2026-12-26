package raccoon;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.GridLayout;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.*;

/** A panel of settings for the right side of the editor. */
public class SettingsPanel extends JPanel {

	protected final Editor editor;
	private final JPanel rows = new JPanel(new GridLayout(0, 2, 4, 2));
	/** One per row: puts the setting's value in the row. */
	private final ArrayList<Runnable> refreshers = new ArrayList<>();
	/** One per text row: puts the row's text in the setting, if it was changed. */
	private final ArrayList<Runnable> appliers = new ArrayList<>();

	public SettingsPanel(Editor editor, String title) {
		super(new BorderLayout());
		this.editor = editor;
		setBorder(BorderFactory.createTitledBorder(title));
		add(rows, BorderLayout.NORTH);
	}

	/** Is there something to show the settings of? If not, the rows are empty and switched off. */
	protected boolean hasTarget() {
		return true;
	}

	/** Runs after every change made in the panel. */
	protected void changed() {
		refresh();
	}

	public void refresh() {
		for (Runnable refresher : refreshers) refresher.run();
	}

	/** Applies text that was typed but not entered yet. Call before using the settings. */
	public void applyAll() {
		for (Runnable applier : appliers) applier.run();
	}

	// ==================================================================== rows

	protected void addTitle(String title) {
		JLabel label = new JLabel(title);
		label.setForeground(Color.BLUE);
		rows.add(label);
		rows.add(new JLabel());
	}

	protected void addText(String label, Supplier<String> get, Consumer<String> set) {
		JTextField field = new JTextField();
		refreshers.add(() -> field.setText(hasTarget() ? get.get() : ""));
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

	protected void addNumber(String label, double min, double max, Supplier<Double> get, Consumer<Double> set) {
		addText(label, () -> show(get.get()), text -> set.accept(number(text, min, max)));
	}

	/** Light levels are shown as 0 to 2, as in scripts: 1 is the true colours. */
	protected void addBrightness(Supplier<Integer> get, Consumer<Integer> set) {
		double normal = Table.NUM_LIGHT_LEVELS / 2;
		addNumber("Brightness (0 to 2)", 0, 2, () -> get.get() / normal,
				value -> set.accept((int) Math.round(value * normal)));
	}

	/** A choice from the names of some files, with a small picture if they are images. */
	protected void addChoice(String label, ArrayList<String> names, Supplier<String> get, Consumer<String> set) {
		JComboBox<String> box = new JComboBox<>();
		refreshers.add(() -> {
			String name = hasTarget() ? get.get() : null;
			ArrayList<String> choices = new ArrayList<>(names);
			// The map may name a file that is gone. Show it anyway.
			if (name != null && !choices.contains(name)) choices.add(name);
			DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
			model.addAll(choices);
			model.setSelectedItem(name);
			box.setModel(model);
		});
		box.setRenderer(new DefaultListCellRenderer() {
			@Override
			public Component getListCellRendererComponent(JList<?> list, Object name, int index,
					boolean is_selected, boolean has_focus) {
				super.getListCellRendererComponent(list, name, index, is_selected, has_focus);
				setIcon(editor.pictureOf((String) name));
				return this;
			}
		});
		box.addActionListener(e -> {
			if (box.getSelectedItem() != null) change((String) box.getSelectedItem(), get, set);
		});
		addRow(label, box);
	}

	protected void addCheck(String label, Supplier<Boolean> get, Consumer<Boolean> set) {
		JCheckBox box = new JCheckBox();
		refreshers.add(() -> box.setSelected(hasTarget() && get.get()));
		box.addActionListener(e -> {
			set.accept(box.isSelected());
			changed();
		});
		addRow(label, box);
	}

	private void addRow(String label, JComponent component) {
		refreshers.add(() -> component.setEnabled(hasTarget()));
		rows.add(new JLabel(label));
		rows.add(component);
	}

	/** Changes one setting, unless it already has that value. */
	private void change(String value, Supplier<String> get, Consumer<String> set) {
		if (!hasTarget() || value.equals(get.get())) return;
		try {
			set.accept(value);
			changed();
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
