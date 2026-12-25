package raccoon;

import java.util.HashMap;
import java.util.function.BooleanSupplier;

import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.lib.jse.CoerceJavaToLua;
import org.luaj.vm2.lib.jse.JsePlatform;

/** Runs Lua scripts. What is outside update() runs once; update() runs every frame. Without an update(), the whole file runs every frame. */
public class ScriptRunner {

	private static final HashMap<String, Globals> envs = new HashMap<>();
	private static final HashMap<String, LuaValue> chunks = new HashMap<>();

	/** Set once the file body has been run for a script. */
	private static final HashMap<String, Boolean> initialised = new HashMap<>();

	/** What each script brought in with RA:scriptImport returned. */
	private static final HashMap<String, LuaValue> imported = new HashMap<>();

	private static final String UPDATE_FUNCTION = "update";

	/** Runs one script for this frame. still_wanted: is it still active, or did it end itself? */
	public static void run(String script_name, Varargs args, BooleanSupplier still_wanted) {
		String source = ResourceManager.getText(script_name);
		if (source == null) {
			System.err.println("[ScriptRunner] No such script: " + script_name);
			return;
		}

		try {
			Globals globals = envs.get(script_name);
			if (globals == null) {
				globals = newGlobals();
				envs.put(script_name, globals);
			}

			LuaValue chunk = chunks.get(script_name);
			if (chunk == null) {
				// Compiled against this script's own globals, once.
				chunk = globals.load(source, script_name);
				chunks.put(script_name, chunk);
			}

			if (initialised.get(script_name) == null) {
				initialised.put(script_name, Boolean.TRUE);
				chunk.invoke(args);
				// A script can end itself during setup. Don't call update() on it if so.
				if (still_wanted.getAsBoolean()) {
					LuaValue update = globals.get(UPDATE_FUNCTION);
					if (!update.isnil()) {
						update.invoke(args);
					}
				}
				return;
			}

			LuaValue update = globals.get(UPDATE_FUNCTION);
			if (!update.isnil()) {
				update.invoke(args);
			} else {
				chunk.invoke(args);
			}
		} catch (Exception e) {
			// One bad script should not take the whole frame down.
			System.err.println("[ScriptRunner] Error in '" + script_name + "': " + e.getMessage());
			e.printStackTrace();
		} catch (StackOverflowError e) {
			System.err.println("[ScriptRunner] Error in '" + script_name + "': a function keeps calling itself.");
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
			String source = ResourceManager.getText(script_name);
			if (source == null) throw new LuaError("There is no script called " + script_name);
			imported.put(script_name, LuaValue.NIL);   // two scripts that import each other don't go round forever
			result = newGlobals().load(source, script_name).call();
			imported.put(script_name, result);
		}
		return result;
	}

	/** Forgets a script, so it starts again from the top. */
	public static void forget(String script_name) {
		envs.remove(script_name);
		chunks.remove(script_name);
		initialised.remove(script_name);
		imported.remove(script_name);
	}

	public static void forgetAll() {
		envs.clear();
		chunks.clear();
		initialised.clear();
		imported.clear();
	}

	public static int cachedCount() {
		return chunks.size();
	}
}
