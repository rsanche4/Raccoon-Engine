package raccoon;

import java.util.Arrays;

public class Texture {
	public int[] pixels;
	public int IMG_WID;
	public int IMG_HEI;
	/** Are there see-through pixels in it? Then sight and shots go through, as with a fence. */
	public final boolean has_holes;
	/** Drawn or loaded since the last map change? If not, the next one frees it. */
	public boolean used = true;

	public Texture(int[] pixels, int IMG_WID, int IMG_HEI) {
		this.pixels = pixels;
		this.IMG_WID = IMG_WID;
		this.IMG_HEI = IMG_HEI;
		this.has_holes = Arrays.stream(pixels).anyMatch(p -> p < 0);
	}
}