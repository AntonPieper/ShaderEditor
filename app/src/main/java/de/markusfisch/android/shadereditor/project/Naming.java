package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * What a new name of a file or folder may be. Names are compared
 * ignoring case, because many folders a phone offers, like its shared
 * storage, cannot hold two names that differ only in case.
 */
public final class Naming {
	public enum Problem {
		NONE,
		EMPTY,
		// A character no folder may hold in a name.
		INVALID_CHARACTER,
		// It starts with a dot, so the drawer would not show it.
		HIDDEN,
		TAKEN,
		// A vertex shader X.vert without the pass X.frag it belongs to.
		NO_PASS
	}

	private static final String INVALID = "/\\\":*?<>|";
	// The longest stem made from a title.
	private static final int LONGEST = 100;
	// And the most bytes of it in UTF-8: phone storage takes names of 255
	// bytes, and an ending and a number come behind it.
	private static final int LONGEST_BYTES = 200;

	private final Set<String> taken = new HashSet<>();
	// As they are spelled.
	private final Set<String> names = new HashSet<>();

	// By its name alone: named as GLSL, and not as code meant to be
	// included. For a count or a guess, never for what runs.
	public static boolean namesShader(String name) {
		return ShaderLanguage.listed(name) == ShaderLanguage.GLSL &&
				!name.toLowerCase(Locale.ROOT).endsWith(
						ShaderLanguage.INCLUDE);
	}

	// As a picture or the row of files calls it: a shader is told by where
	// it stands, any other file by its ending.
	public static String shown(String name) {
		int stem = name.length() - ".frag".length();
		return stem > 0 && name.regionMatches(true, stem, ".frag", 0, 5)
				? name.substring(0, stem)
				: name;
	}

	// names: those in the folder now.
	public Naming(Iterable<String> names) {
		for (String name : names) {
			taken.add(fold(name));
			this.names.add(name);
		}
	}

	public Problem check(String name) {
		if (name.trim().isEmpty()) {
			return Problem.EMPTY;
		}
		for (int i = 0, length = name.length(); i < length; ++i) {
			char c = name.charAt(i);
			if (INVALID.indexOf(c) > -1 || Character.isISOControl(c)) {
				return Problem.INVALID_CHARACTER;
			}
		}
		if (name.startsWith(".")) {
			return Problem.HIDDEN;
		} else if (taken.contains(fold(name))) {
			return Problem.TAKEN;
		}
		return Problem.NONE;
	}

	/**
	 * As check, for a pass Add pass makes: X.vert is the vertex stage of
	 * the pass X.frag, so it is taken only beside it, spelled the same.
	 */
	public Problem checkPass(String name) {
		Problem problem = check(name);
		String pass = ShaderLanguage.passOf(name.trim());
		return problem == Problem.NONE && pass != null &&
				!names.contains(pass) ? Problem.NO_PASS : problem;
	}

	/**
	 * The pass that {@link #checkPass} wants beside vertex: the file that
	 * is there where only its case differs, else X.frag for X.vert.
	 */
	public String passNamed(String vertex) {
		String pass = ShaderLanguage.passOf(vertex);
		for (String name : names) {
			if (fold(name).equals(fold(pass))) {
				return name;
			}
		}
		return pass;
	}

	/**
	 * The stem of a file name made from title, anything a shader was once
	 * called, or null: a character {@link #check} would refuse becomes '_',
	 * white space at both ends, dots at the start and a shader ending go,
	 * and what is too long is cut; fallback when nothing is left. Whether
	 * it is taken is {@link #unused}'s to see.
	 */
	public static String stem(String title, String fallback) {
		StringBuilder sb = new StringBuilder();
		String text = title != null
				? Normalizer.normalize(title, Normalizer.Form.NFC).trim()
				: "";
		for (int i = 0, length = text.length(); i < length; ++i) {
			char c = text.charAt(i);
			sb.append(INVALID.indexOf(c) > -1 || Character.isISOControl(c)
					? '_'
					: c);
		}
		String stem = sb.toString().trim();
		int start = 0;
		while (start < stem.length() && stem.charAt(start) == '.') {
			++start;
		}
		stem = stem.substring(start).trim();
		int dot = stem.lastIndexOf('.');
		if (dot > 0 && ShaderLanguage.listed(stem) == ShaderLanguage.GLSL) {
			stem = stem.substring(0, dot).trim();
		}
		if (stem.length() > LONGEST) {
			int end = Character.isHighSurrogate(stem.charAt(LONGEST - 1))
					? LONGEST - 1
					: LONGEST;
			stem = stem.substring(0, end).trim();
		}
		while (stem.getBytes(StandardCharsets.UTF_8).length >
				LONGEST_BYTES) {
			stem = stem.substring(0, stem.offsetByCodePoints(
					stem.length(), -1)).trim();
		}
		return stem.isEmpty() ? fallback : stem;
	}

	/**
	 * The name of a new shader typed as name: without an ending it gets
	 * {@link ShaderLanguage#PASS}, which the drawer lists as a shader. Only
	 * an ending the app knows counts as one: "plasma.v2" has none.
	 */
	public static String shader(String name) {
		return ending(name, ShaderLanguage.PASS);
	}

	/**
	 * The new name of the file called old, typed as name: who renames a
	 * shader names the shader, so its ending stays unless name has one
	 * the app knows. The name of any other file is as typed.
	 */
	public static String renamed(String old, String name) {
		String lower = old.toLowerCase(Locale.ROOT);
		return ShaderLanguage.listed(old) == ShaderLanguage.GLSL ||
				lower.endsWith(ShaderLanguage.VERTEX)
				? ending(name, old.substring(old.lastIndexOf('.')))
				: name;
	}

	// Dots and spaces at the end go first: "ink." is "ink.frag".
	private static String ending(String name, String ending) {
		int end = name.length();
		while (end > 0 && ". ".indexOf(name.charAt(end - 1)) > -1) {
			--end;
		}
		String bare = name.substring(0, end);
		String lower = bare.toLowerCase(Locale.ROOT);
		return bare.isEmpty() || ShaderLanguage.listed(bare) != null ||
				lower.endsWith(ShaderLanguage.VERTEX) || lower.endsWith(".txt")
				? bare
				: bare + ending;
	}

	public void take(String name) {
		taken.add(fold(name));
	}

	// The first of "stem.ext", "stem 2.ext" and so on that is not taken;
	// extension starts with its dot, or is empty.
	public String unused(String stem, String extension) {
		String name = stem + extension;
		for (int n = 2; taken.contains(fold(name)); ++n) {
			name = stem + " " + n + extension;
		}
		return name;
	}

	// The first of "stem 1.ext", "stem 2.ext" and so on that is not taken.
	public String numbered(String stem, String extension) {
		int n = 1;
		while (taken.contains(fold(stem + " " + n + extension))) {
			++n;
		}
		return stem + " " + n + extension;
	}

	// "name copy.ext", or the first of "name copy 2.ext" and on that is not
	// taken.
	public String copyOf(String name) {
		int dot = name.lastIndexOf('.');
		if (dot < 1) {
			dot = name.length();
		}
		return unused(name.substring(0, dot) + " copy", name.substring(dot));
	}

	private static String fold(String name) {
		return name.toLowerCase(Locale.ROOT);
	}
}
