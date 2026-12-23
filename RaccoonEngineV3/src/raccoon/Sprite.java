package raccoon;

import org.luaj.vm2.LuaTable;

public class Sprite {

	String ID;
	double sprite_x_pos;
	double sprite_y_pos;
	double sprite_z_pos;
	double sprite_length;
	int sprite_brightness;
	String spritename;
	String behavior_script;
	double collision_radius;
	double direction_rad;
	/** Set from the map file. Only the editor needs it: sprite_y_pos is already worked out. */
	boolean stand_on_floor = false;
	/** How far it is still drawn from its real height after a step up or down. */
	double step_lag = 0;
	/** For scripts to keep things about this sprite in, like its health. See RA:entityData. */
	LuaTable data = new LuaTable();
	
	public Sprite(String ID, double sprite_x_pos, double sprite_y_pos, double sprite_z_pos, double sprite_length, String spritename, String behavior_script, int sprite_brightness, double collision_radius, double direction_rad) {
		this.ID = ID;
		this.sprite_x_pos = sprite_x_pos;
		this.sprite_y_pos = sprite_y_pos;
		this.sprite_z_pos = sprite_z_pos;
		this.sprite_length = sprite_length;
		this.sprite_brightness = sprite_brightness;
		this.spritename = spritename;
		this.behavior_script = behavior_script;
		this.collision_radius = collision_radius;
		this.direction_rad = direction_rad;
	}

	public Sprite copy() {
		Sprite s = new Sprite(ID, sprite_x_pos, sprite_y_pos, sprite_z_pos, sprite_length, spritename,
				behavior_script, sprite_brightness, collision_radius, direction_rad);
		s.stand_on_floor = stand_on_floor;
		return s;
	}
	
}



