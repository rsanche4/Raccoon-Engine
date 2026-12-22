package raccoon;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.HashMap;
import javax.swing.*;

/**
 * The map from above, +X to the right and +Z up. The wheel zooms, and dragging with the
 * right button moves the map. What the left button does depends on the editor's tool:
 *
 *   Select      - click a sprite's dot to select it, drag it to move it. Click anywhere
 *                 else to stand there.
 *   Paint cells - put CellPanel's settings in the cells you drag over.
 *   Fill cells  - the same, for the whole area of connected cells that look the same.
 *   Paint edges - put EdgePanel's settings on the lines you drag along.
 *
 * Shift + click copies the cell or edge under the mouse into the panel instead.
 */
public class MapView extends JPanel {

	private final Editor editor;
	/** One pixel per cell, in the average colour of its floor. null while no map is open. */
	private BufferedImage image = null;
	/** The average colour of each texture used so far, as a palette index. */
	private final HashMap<String, Integer> averages = new HashMap<>();

	/** 1 = the whole map fits. */
	private double zoom = 1;
	/** The world position in the middle of the view. */
	private double center_x;
	private double center_z;

	/** The world position under the mouse, now and at the last mouse event. */
	private double mouse_x;
	private double mouse_z;
	private boolean painting = false;
	/** Has painting changed anything the editor hasn't been told about? */
	private boolean painted = false;
	/** Is the left button holding the selected sprite? If so, how far from its middle. */
	private boolean dragging = false;
	private double grab_x;
	private double grab_z;

	public MapView(Editor editor) {
		this.editor = editor;
		setBackground(Color.DARK_GRAY);
		MouseAdapter mouse = new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				if (editor.world == null) return;
				remember(e);
				if (SwingUtilities.isLeftMouseButton(e)) press(e.isShiftDown());
			}
			@Override
			public void mouseDragged(MouseEvent e) {
				if (editor.world == null) return;
				double old_x = mouse_x;
				double old_z = mouse_z;
				remember(e);
				if (SwingUtilities.isRightMouseButton(e)) {
					center_x -= mouse_x - old_x;
					center_z -= mouse_z - old_z;
					remember(e);
				}
				if (dragging) editor.moveSelected(mouse_x - grab_x, mouse_z - grab_z);
				if (painting) paintTo(old_x, old_z);
			}
			@Override
			public void mouseMoved(MouseEvent e) {
				if (editor.world != null) remember(e);
			}
			@Override
			public void mouseReleased(MouseEvent e) {
				if (!SwingUtilities.isLeftMouseButton(e)) return;
				dragging = false;
				painting = false;
			}
			@Override
			public void mouseWheelMoved(MouseWheelEvent e) {
				if (editor.world == null) return;
				remember(e);
				double old_x = mouse_x;
				double old_z = mouse_z;
				zoom = Math.max(1, Math.min(Math.max(Screen.map_width, Screen.map_height),
						zoom * Math.pow(1.2, -e.getPreciseWheelRotation())));
				remember(e);
				center_x += old_x - mouse_x;   // keep the same spot under the mouse
				center_z += old_z - mouse_z;
				remember(e);
			}
		};
		addMouseListener(mouse);
		addMouseMotionListener(mouse);
		addMouseWheelListener(mouse);
	}

	private void remember(MouseEvent e) {
		mouse_x = worldX(e.getX());
		mouse_z = worldZ(e.getY());
	}

	// =================================================================== the tools

	private void press(boolean pick) {
		editor.startEdit();
		if (editor.tool == Editor.Tool.SELECT) {
			grabSprite();
		} else if (pick) {
			pick();
		} else if (editor.tool == Editor.Tool.FILL_CELLS) {
			fill();
		} else {
			painting = true;
			paintAt(mouse_x, mouse_z);
			tellEditor();
		}
	}

	/** Selects the sprite whose dot is under the mouse, or else stands there. */
	private void grabSprite() {
		for (Sprite s : editor.world.sprites) {
			if (Math.hypot(s.sprite_x_pos - mouse_x, s.sprite_z_pos - mouse_z) * cellSize() > 6) continue;
			editor.select(s);
			dragging = true;
			grab_x = mouse_x - s.sprite_x_pos;
			grab_z = mouse_z - s.sprite_z_pos;
			return;
		}
		if (Screen.cellIndexAt(mouse_x, mouse_z) >= 0) editor.standIn((int) mouse_x, (int) mouse_z);
	}

	private void pick() {
		if (editor.tool == Editor.Tool.PAINT_EDGES) {
			int line = lineAt(mouse_x, mouse_z);
			if (line >= 0) editor.edge_panel.pick(Screen.verticals[line]);
		} else {
			int cell = Screen.cellIndexAt(mouse_x, mouse_z);
			if (cell >= 0) editor.cell_panel.pick(Screen.cells[cell]);
		}
	}

	/** Paints from the last mouse position to this one, in small steps so a fast drag leaves no gaps. */
	private void paintTo(double old_x, double old_z) {
		int steps = 1 + (int) (4 * Math.hypot(mouse_x - old_x, mouse_z - old_z));
		for (int i = 1; i <= steps; i++) {
			paintAt(old_x + (mouse_x - old_x) * i / steps, old_z + (mouse_z - old_z) * i / steps);
		}
		tellEditor();
	}

	private void paintAt(double x, double z) {
		if (editor.tool == Editor.Tool.PAINT_EDGES) {
			int line = lineAt(x, z);
			if (line >= 0) paintEdge(line);
		} else if (Screen.cellIndexAt(x, z) >= 0) {
			paintCell((int) x, (int) z);
		}
	}

	private void paintCell(int x, int z) {
		int index = z * Screen.map_width + x;
		if (Screen.cells[index].looksSameAs(editor.cell_panel.brush)) return;
		Screen.cells[index] = Rmap.copyCell(editor.cell_panel.brush);
		Screen.refreshCellLines(x, z);
		drawCell(x, z);
		painted = true;
	}

	private void paintEdge(int line) {
		Edge brush = editor.edge_panel.brush;
		if (Screen.verticals[line] == null && brush.isEmpty()) return;   // nothing to clear
		Screen.verticals[line] = brush.isEmpty() ? null : brush.copy();
		Screen.refreshLine(lineX(line), lineZ(line), line % 2);
		painted = true;
	}

	private void tellEditor() {
		if (painted) editor.mapChanged();
		painted = false;
	}

	/** Paints the clicked cell and every connected cell that looks the same as it. */
	private void fill() {
		int start = Screen.cellIndexAt(mouse_x, mouse_z);
		if (start < 0) return;
		Cell old = Screen.cells[start];
		if (old.looksSameAs(editor.cell_panel.brush)) return;
		ArrayDeque<Integer> to_do = new ArrayDeque<>();
		to_do.add(start);
		while (!to_do.isEmpty()) {
			int index = to_do.pop();
			if (!Screen.cells[index].looksSameAs(old)) continue;   // painted already, or different
			int x = index % Screen.map_width;
			int z = index / Screen.map_width;
			paintCell(x, z);
			if (x > 0) to_do.push(index - 1);
			if (x < Screen.map_width - 1) to_do.push(index + 1);
			if (z > 0) to_do.push(index - Screen.map_width);
			if (z < Screen.map_height - 1) to_do.push(index + Screen.map_width);
		}
		tellEditor();
	}

	/**
	 * The line between cells nearest a world position, as a Screen.lineSlot. -1 for the map's
	 * outer lines, which can't have edge settings, and close to a corner: two lines are about
	 * equally near there, and dragging along one would also paint a bit of all it crosses.
	 */
	private int lineAt(double x, double z) {
		double to_x_line = Math.abs(x - Math.round(x));
		double to_z_line = Math.abs(z - Math.round(z));
		if (to_x_line < 0.2 && to_z_line < 0.2) return -1;
		int orientation = to_x_line <= to_z_line ? 0 : 1;
		int line_x = (int) (orientation == 0 ? Math.round(x) : Math.floor(x));
		int line_z = (int) (orientation == 0 ? Math.floor(z) : Math.round(z));
		if (Screen.isOuterLine(Screen.map_width, Screen.map_height, line_x, line_z, orientation)) return -1;
		return Screen.lineIndex(line_x, line_z, orientation);
	}

	/** Screen.lineSlot, backwards. The orientation is line % 2. */
	private static int lineX(int line) {
		return line / 2 % (Screen.map_width + 1);
	}

	private static int lineZ(int line) {
		return line / 2 / (Screen.map_width + 1);
	}

	// ===================================================================== drawing

	/** Is the left button painting or dragging something right now? */
	public boolean isBusy() {
		return painting || dragging;
	}

	/** Draws the open map from scratch, or nothing if there is none. A new size resets the zoom. */
	public void showMap() {
		averages.clear();
		boolean same_size = editor.world != null && image != null
				&& image.getWidth() == Screen.map_width && image.getHeight() == Screen.map_height;
		image = null;
		if (editor.world == null) return;
		image = new BufferedImage(Screen.map_width, Screen.map_height, BufferedImage.TYPE_INT_RGB);
		for (int z = 0; z < Screen.map_height; z++) {
			for (int x = 0; x < Screen.map_width; x++) drawCell(x, z);
		}
		if (same_size) return;
		zoom = 1;
		center_x = Screen.map_width / 2.0;
		center_z = Screen.map_height / 2.0;
	}

	/** Puts one cell in the image: its floor, or its wall if it is closed from floor to ceiling. */
	private void drawCell(int x, int z) {
		Cell cell = Screen.cells[z * Screen.map_width + x];
		boolean closed = cell.floor_height == cell.ceil_height;
		boolean skip = closed ? cell.lower_skip_texture : cell.floor_skip_texture;
		int color = averages.computeIfAbsent(closed ? cell.lower_texture : cell.floor_texture, name -> averageColor(name));
		int light = closed ? cell.lower_brightness : cell.floor_brightness;
		image.setRGB(x, Screen.map_height - 1 - z, skip ? 0 : Table.PALETTE[Table.SHADE_TABLE[light][color]]);
	}

	/** The palette index closest to a texture's average colour. */
	private static int averageColor(String texture) {
		long r = 0, g = 0, b = 0, count = 1;   // starts at 1 so an empty image can't divide by 0
		for (int index : ResourceManager.getImage(texture).pixels) {
			if (index < 0) continue;
			int color = Table.PALETTE[index];
			r += (color >> 16) & 0xFF;
			g += (color >> 8) & 0xFF;
			b += color & 0xFF;
			count++;
		}
		return Table.findClosestColorIndex((int) (r / count), (int) (g / count), (int) (b / count));
	}

	/** How many pixels wide a cell is. */
	private double cellSize() {
		return zoom * Math.min(getWidth() / (double) Screen.map_width, getHeight() / (double) Screen.map_height);
	}

	/** The view pixel of a world position. Z grows up, but pixel rows grow down. */
	private int viewX(double x) {
		return (int) Math.round(getWidth() / 2.0 + (x - center_x) * cellSize());
	}

	private int viewY(double z) {
		return (int) Math.round(getHeight() / 2.0 - (z - center_z) * cellSize());
	}

	/** The world position of a view pixel. */
	private double worldX(int view_x) {
		return (view_x - getWidth() / 2.0) / cellSize() + center_x;
	}

	private double worldZ(int view_y) {
		return (getHeight() / 2.0 - view_y) / cellSize() + center_z;
	}

	@Override
	protected void paintComponent(Graphics g) {
		super.paintComponent(g);
		if (image == null) return;
		int left = viewX(0);
		int top = viewY(Screen.map_height);
		g.drawImage(image, left, top, viewX(Screen.map_width) - left, viewY(0) - top, null);

		((Graphics2D) g).setStroke(new BasicStroke(2));   // one pixel is hard to see
		if (cellSize() >= 4) drawLines(g);   // any smaller and the lines would cover everything
		drawTarget(g);

		for (Sprite s : editor.world.sprites) {
			int x = viewX(s.sprite_x_pos);
			int y = viewY(s.sprite_z_pos);
			g.setColor(s == editor.selected ? Color.CYAN : Color.YELLOW);
			g.fillOval(x - 5, y - 5, 10, 10);
			g.setColor(Color.BLACK);
			g.drawOval(x - 5, y - 5, 10, 10);
		}

		g.setColor(Color.RED);
		int x = viewX(Camera.player_x);
		int y = viewY(Camera.player_z);
		g.fillOval(x - 4, y - 4, 8, 8);
		g.drawLine(x, y, x + (int) (20 * Math.cos(Camera.direction_rad)),
				y - (int) (20 * Math.sin(Camera.direction_rad)));
	}

	/** Edges in magenta, and lines where the floor or ceiling height changes in orange. */
	private void drawLines(Graphics g) {
		int last_x = Math.min(Screen.map_width - 1, (int) worldX(getWidth()));
		int last_z = Math.min(Screen.map_height - 1, (int) worldZ(0));
		for (int z = Math.max(0, (int) worldZ(getHeight())); z <= last_z; z++) {
			for (int x = Math.max(0, (int) worldX(0)); x <= last_x; x++) {
				for (int orientation = 0; orientation <= 1; orientation++) {
					int line = Screen.lineIndex(x, z, orientation);
					if (Screen.verticals[line] != null) g.setColor(Color.MAGENTA);
					else if (heightChanges(x, z, orientation)) g.setColor(Color.ORANGE);
					else continue;
					drawLine(g, line);
				}
			}
		}
	}

	private void drawLine(Graphics g, int line) {
		int x = lineX(line);
		int z = lineZ(line);
		g.drawLine(viewX(x), viewY(z), viewX(line % 2 == 0 ? x : x + 1), viewY(line % 2 == 0 ? z + 1 : z));
	}

	/** Shows which cell or edge a click would paint. */
	private void drawTarget(Graphics g) {
		if (editor.tool == Editor.Tool.SELECT) return;
		g.setColor(Color.CYAN);
		if (editor.tool == Editor.Tool.PAINT_EDGES) {
			int line = lineAt(mouse_x, mouse_z);
			if (line >= 0) drawLine(g, line);
		} else if (Screen.cellIndexAt(mouse_x, mouse_z) >= 0) {
			int left = viewX((int) mouse_x);
			int top = viewY((int) mouse_z + 1);
			g.drawRect(left, top, viewX((int) mouse_x + 1) - left, viewY((int) mouse_z) - top);
		}
	}

	private static boolean heightChanges(int x, int z, int orientation) {
		if (Screen.isOuterLine(Screen.map_width, Screen.map_height, x, z, orientation)) return true;
		int here = z * Screen.map_width + x;
		Cell a = Screen.cells[here];
		Cell b = Screen.cells[orientation == 0 ? here - 1 : here - Screen.map_width];
		return a.floor_height != b.floor_height || a.ceil_height != b.ceil_height;
	}
}
