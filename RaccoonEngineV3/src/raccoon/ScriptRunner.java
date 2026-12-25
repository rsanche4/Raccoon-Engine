package raccoon;

import java.util.HashMap;

import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.lib.jse.CoerceJavaToLua;
import org.luaj.vm2.lib.jse.JsePlatform;

/** Runs Lua scripts. What is outside update() runs once; update() runs every frame. Without an update(), the whole file runs every frame. */
public class ScriptRunner {

	/** The variables of every script that has started, and its compiled code. */
	private static final HashMap<String, Globals> envs = new HashMap<>();
	private static final HashMap<String, LuaValue> chunks = new HashMap<>();

	/** What each script brought in with RA:scriptImport returned. */
	private static final HashMap<String, LuaValue> imported = new HashMap<>();

	/** Runs one script for this frame. */
	public static void run(String script_name, Varargs args) {
		try {
			Globals globals = envs.get(script_name);
			boolean first_time = globals == null;
			if (first_time) {
				globals = newGlobals();
				LuaValue chunk = globals.load(ResourceManager.getText(script_name), script_name);
				envs.put(script_name, globals);
				chunks.put(script_name, chunk);
				chunk.invoke(args);
			}
			LuaValue update = globals.get("update");
			if (!update.isnil()) {
				update.invoke(args);
			} else if (!first_time) {
				chunks.get(script_name).invoke(args);
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	private static Globals newGlobals() {
		Globals globals = JsePlatform.standardGlobals();
		globals.set("RA", CoerceJavaToLua.coerce(RaccoonAPI.instance()));
		return globals;
	}

	/** Runs a script once, the first time it is asked for, and returns what it returned. */
	public static LuaValue importScript(String script_name) {
		LuaValue result = imported.get(script_name);
		if (result == null) {
			result = newGlobals().load(ResourceManager.getText(script_name), script_name).call();
			imported.put(script_name, result);
		}
		return result;
	}

	/** Forgets a script, so it starts again from the top. */
	public static void forget(String script_name) {
		envs.remove(script_name);
		chunks.remove(script_name);
		imported.remove(script_name);
	}

	public static void forgetAll() {
		envs.clear();
		chunks.clear();
		imported.clear();
	}
}
