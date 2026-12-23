package raccoon;

/** One 1x1 cell of the map grid. */
public class Cell {

	double floor_height;
	double ceil_height;

	String floor_texture;
	int floor_brightness;
	double floor_tiled;
	boolean floor_skip_texture;

	String ceil_texture;
	int ceil_brightness;
	double ceil_tiled;
	boolean ceil_skip_texture;

	String lower_texture;
	int lower_brightness;
	double lower_tiled;
	boolean lower_skip_texture;

	String upper_texture;
	int upper_brightness;
	double upper_tiled;
	boolean upper_skip_texture;

	/** True when every setting matches: both heights and all four surfaces. */
	public boolean looksSameAs(Cell other) {
		return floor_height == other.floor_height && ceil_height == other.ceil_height
				&& floor_texture.equals(other.floor_texture) && floor_brightness == other.floor_brightness
				&& floor_tiled == other.floor_tiled && floor_skip_texture == other.floor_skip_texture
				&& ceil_texture.equals(other.ceil_texture) && ceil_brightness == other.ceil_brightness
				&& ceil_tiled == other.ceil_tiled && ceil_skip_texture == other.ceil_skip_texture
				&& lower_texture.equals(other.lower_texture) && lower_brightness == other.lower_brightness
				&& lower_tiled == other.lower_tiled && lower_skip_texture == other.lower_skip_texture
				&& upper_texture.equals(other.upper_texture) && upper_brightness == other.upper_brightness
				&& upper_tiled == other.upper_tiled && upper_skip_texture == other.upper_skip_texture;
	}
}
