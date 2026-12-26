package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What the person said files of a project are, in place of their endings:
 * only of the file in the editor and of what runs, and only until neither
 * is true anymore. Kept for the next start with {@link #encode}, so it
 * outlasts the process; nothing of it is in the folder. Main thread only.
 */
final class ChosenLanguages {
	private final Map<ProjectPath, ShaderLanguage> said =
			new LinkedHashMap<>();

	ShaderLanguage get(ProjectPath file) {
		return said.get(file);
	}

	/** All that was said, as it is now. */
	Map<ProjectPath, ShaderLanguage> all() {
		return new LinkedHashMap<>(said);
	}

	/** Return whether that changed anything. */
	boolean put(ProjectPath file, ShaderLanguage language) {
		return said.put(file, language) != language;
	}

	/** Forget all but of shown and running; whether there was more. */
	boolean retain(ProjectPath shown, ProjectPath running) {
		boolean changed = false;
		for (ProjectPath file : new ArrayList<>(said.keySet())) {
			if (!Objects.equals(file, shown) &&
					!Objects.equals(file, running)) {
				said.remove(file);
				changed = true;
			}
		}
		return changed;
	}

	/**
	 * A rename takes it along unless the ending changes what the file is,
	 * which then counts again; a deletion drops it.
	 */
	boolean follow(Journal.Move move) {
		boolean changed = false;
		Map<ProjectPath, ShaderLanguage> moved = new LinkedHashMap<>();
		for (ProjectPath file : new ArrayList<>(said.keySet())) {
			if (!move.touches(file)) {
				continue;
			}
			ShaderLanguage language = said.remove(file);
			ProjectPath to = move.moved(file);
			if (to != null && sameEnding(file.toString(), to.toString())) {
				moved.put(to, language);
			}
			changed = true;
		}
		said.putAll(moved);
		return changed;
	}

	private static boolean sameEnding(String from, String to) {
		return ShaderLanguage.listed(from) == ShaderLanguage.listed(to) &&
				ShaderLanguage.shown(from) == ShaderLanguage.shown(to) &&
				from.endsWith(ShaderLanguage.VERTEX) ==
						to.endsWith(ShaderLanguage.VERTEX);
	}

	byte[] encode() {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(said.size());
			for (Map.Entry<ProjectPath, ShaderLanguage> one : said.entrySet()) {
				out.writeUTF(one.getKey().toString());
				out.writeUTF(one.getValue().name());
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		return bytes.toByteArray();
	}

	// Nothing for null or what cannot be read.
	static ChosenLanguages read(byte[] bytes) {
		ChosenLanguages languages = new ChosenLanguages();
		if (bytes == null) {
			return languages;
		}
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(bytes))) {
			for (int left = in.readInt(); left > 0; --left) {
				ProjectPath file = ProjectPath.parse(in.readUTF()).value();
				ShaderLanguage language = ShaderLanguage.valueOf(in.readUTF());
				if (file != null) {
					languages.said.put(file, language);
				}
			}
		} catch (IOException | IllegalArgumentException e) {
			languages.said.clear();
		}
		return languages;
	}
}
