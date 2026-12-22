package raccoon;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.io.PrintWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.spi.ToolProvider;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

/**
 * Makes a zip of the game that runs on a computer without Java. In every zip there is:
 *
 *   the engine (raccoon.jar and the Lua library), the game (data.rpk), a copy of Java for
 *   that system, and something to double-click that starts it all.
 *
 * Windows: jpackage, a tool that comes with the JDK, makes an .exe. It can only do that on Windows.
 * Linux and Mac: we put the pieces together here, so that works on any computer. Their copy of
 * Java is downloaded from adoptium.net the first time and kept in the .raccoon folder in your
 * home folder.
 */
public class Exporter {

	public enum Target {
		WINDOWS("Windows", null),
		LINUX("Linux", "linux/x64"),
		MAC_ARM("Mac (Apple chip)", "mac/aarch64"),
		MAC_INTEL("Mac (Intel chip)", "mac/x64");

		final String label;
		/** Which Java to download. null = none, jpackage uses the one we are running on. */
		final String java;

		Target(String label, String java) {
			this.label = label;
			this.java = java;
		}

		boolean needsDownload() {
			return java != null && !Files.exists(javaFile());
		}

		private Path javaFile() {
			return Path.of(System.getProperty("user.home"), ".raccoon", "java25-" + java.replace('/', '-') + ".tar.gz");
		}
	}

	/** The parts of Java the engine and the Lua library use. */
	private static final String JAVA_MODULES = "java.base,java.desktop,java.scripting";

	/** Makes the zip, in an export folder next to the game's data folder. Takes a while. */
	public static File export(File game_folder, String name, Target target) throws IOException {
		Path zip_file = game_folder.toPath().resolve("export/" + name + "-"
				+ target.name().toLowerCase() + ".zip");
		Files.createDirectories(zip_file.getParent());
		Path work = Files.createTempDirectory("raccoon-export");
		try {
			Path game = Files.createDirectory(work.resolve("game"));
			copyEngine(game);
			Rpk.pack(new File(game_folder, "data"), game.resolve("data.rpk").toFile(),
					ResourceManager.ALL_FOLDERS);
			Path unfinished = work.resolve("game.zip");
			try (FileSystem zip = newZip(unfinished)) {
				if (target == Target.WINDOWS) {
					copyFolder(windowsApp(name, game, work), zip.getPath("/"));
				} else if (target == Target.LINUX) {
					copyFolder(game, zip.getPath(name, "game"));
					addJava(target, zip.getPath(name, "java"));
					addProgram(zip.getPath(name, name), LINUX_START);
				} else {
					Path contents = zip.getPath(name + ".app", "Contents");
					copyFolder(game, contents.resolve("game"));
					addJava(target, contents.resolve("java"));
					addProgram(contents.resolve("MacOS/" + name), MAC_START.replace("NAME", name));
					Files.writeString(contents.resolve("Info.plist"), MAC_INFO.replace("NAME", name));
				}
			}
			Files.move(unfinished, zip_file, StandardCopyOption.REPLACE_EXISTING);
		} finally {
			deleteFolder(work);
		}
		return zip_file.toFile();
	}

	// ================================================================ what starts the game

	private static final String LINUX_START = """
			#!/bin/sh
			cd "$(dirname "$(readlink -f "$0")")"
			exec java/bin/java -Draccoon.game=game -cp "game/*" raccoon.Main
			""";

	/** A Mac app may not write in its own folder, so saved games go to the player's Library. */
	private static final String MAC_START = """
			#!/bin/sh
			app="$(cd "$(dirname "$0")/.." && pwd)"
			saves="$HOME/Library/Application Support/NAME"
			mkdir -p "$saves" && cd "$saves"
			exec "$app/java/bin/java" -Xdock:name="NAME" -Draccoon.game="$app/game" -cp "$app/game/*" raccoon.Main
			""";

	private static final String MAC_INFO = """
			<?xml version="1.0" encoding="UTF-8"?>
			<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
			<plist version="1.0"><dict>
				<key>CFBundleName</key><string>NAME</string>
				<key>CFBundleExecutable</key><string>NAME</string>
				<key>CFBundleIdentifier</key><string>raccoon.NAME</string>
				<key>CFBundlePackageType</key><string>APPL</string>
				<key>CFBundleShortVersionString</key><string>1.0</string>
				<key>NSHighResolutionCapable</key><true/>
			</dict></plist>
			""";

	/** Has jpackage make a folder with an .exe in it. Returns the folder that one is in. */
	private static Path windowsApp(String name, Path game, Path work) throws IOException {
		ToolProvider jpackage = ToolProvider.findFirst("jpackage")
				.orElseThrow(() -> new IOException("This needs a full JDK, and the editor runs on a smaller Java."));
		StringWriter output = new StringWriter();
		PrintWriter out = new PrintWriter(output);
		int result = jpackage.run(out, out, "--type", "app-image", "--name", name,
				"--input", game.toString(), "--main-jar", "raccoon.jar", "--main-class", "raccoon.Main",
				"--add-modules", JAVA_MODULES, "--java-options", "-Draccoon.game=$APPDIR",
				"--dest", work.resolve("windows").toString());
		if (result != 0) throw new IOException("jpackage failed: " + output);
		return work.resolve("windows");
	}

	// ================================================================== the pieces

	/** Copies what the editor itself runs on: our classes, as raccoon.jar, and the libraries. */
	private static void copyEngine(Path to) throws IOException {
		for (String part : System.getProperty("java.class.path").split(File.pathSeparator)) {
			Path from = Path.of(part);
			if (Files.isRegularFile(from)) {
				Files.copy(from, to.resolve(from.getFileName()));
			} else if (Files.isDirectory(from.resolve("raccoon"))) {
				try (FileSystem jar = newZip(to.resolve("raccoon.jar"))) {
					copyFolder(from.resolve("raccoon"), jar.getPath("raccoon"));
				}
			}
		}
	}

	/** Copies Java for Linux or Mac into the zip, straight out of the .tar.gz it comes in. */
	private static void addJava(Target target, Path to) throws IOException {
		Path file = target.javaFile();
		if (target.needsDownload()) {
			Files.createDirectories(file.getParent());
			Path unfinished = file.resolveSibling(file.getFileName() + ".part");
			URI from = URI.create("https://api.adoptium.net/v3/binary/latest/25/ga/" + target.java
					+ "/jre/hotspot/normal/eclipse");
			try (InputStream in = from.toURL().openStream()) {
				Files.copy(in, unfinished, StandardCopyOption.REPLACE_EXISTING);
			}
			Files.move(unfinished, file);
		}
		try (DataInputStream tar = new DataInputStream(new BufferedInputStream(
				new GZIPInputStream(Files.newInputStream(file))))) {
			// A tar file is, for each file in it, 512 bytes about it and then the file itself,
			// filled up to a multiple of 512. An empty name means the end.
			byte[] about = new byte[512];
			String long_name = null;
			while (true) {
				tar.readFully(about);
				String name = text(about, 0, 100);
				if (name.isEmpty()) break;
				if (!text(about, 345, 155).isEmpty()) name = text(about, 345, 155) + "/" + name;
				int size = Integer.parseInt(text(about, 124, 12).trim(), 8);
				byte[] data = new byte[size];
				tar.readFully(data);
				tar.skipNBytes((512 - size % 512) % 512);

				char type = (char) about[156];
				if (type == 'L') {   // the next file's name, when it is too long for its own place
					long_name = text(data, 0, size);
					continue;
				}
				if (long_name != null) name = long_name;
				long_name = null;
				// Leave out the folders around Java: jdk-25/bin/java or jdk-25/Contents/Home/bin/java
				name = name.replaceFirst("^(\\./)?[^/]+/(Contents/Home/)?", "");
				if (type != '0' || name.startsWith("Contents/")) continue;   // not a file, or only for installing
				Path copy = to.resolve(name);
				Files.createDirectories(copy.getParent());
				Files.write(copy, data);
				boolean is_program = (Integer.parseInt(text(about, 100, 8).trim(), 8) & 0100) != 0;
				if (is_program) makeProgram(copy);
			}
		}
	}

	/** The text in part of a tar header. It ends at the first 0. */
	private static String text(byte[] bytes, int from, int length) {
		String s = new String(bytes, from, length, StandardCharsets.UTF_8);
		int end = s.indexOf(0);
		return end < 0 ? s : s.substring(0, end);
	}

	private static void addProgram(Path file, String script) throws IOException {
		Files.createDirectories(file.getParent());
		Files.writeString(file, script);
		makeProgram(file);
	}

	/** Linux and Mac only start a file that is marked as a program. Windows can't, but a zip can. */
	private static void makeProgram(Path file) throws IOException {
		Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));
	}

	// ==================================================================== files

	/** Opens a new zip that can be used like a folder. A .jar is a zip too. */
	private static FileSystem newZip(Path file) throws IOException {
		return FileSystems.newFileSystem(file, Map.of("create", true, "enablePosixFileAttributes", true));
	}

	private static void copyFolder(Path from, Path to) throws IOException {
		Files.createDirectories(to);
		for (Path file : allIn(from)) {
			Path copy = to.resolve(from.relativize(file).toString().replace('\\', '/'));
			if (Files.isDirectory(file)) Files.createDirectories(copy);
			else Files.copy(file, copy);
		}
	}

	private static void deleteFolder(Path folder) throws IOException {
		for (Path file : allIn(folder).reversed()) {
			file.toFile().setWritable(true);   // jpackage's .exe is read-only
			Files.delete(file);
		}
	}

	/** The folder and everything in it, folders before what is in them. */
	private static List<Path> allIn(Path folder) throws IOException {
		try (Stream<Path> files = Files.walk(folder)) {
			return new ArrayList<>(files.toList());
		}
	}
}
