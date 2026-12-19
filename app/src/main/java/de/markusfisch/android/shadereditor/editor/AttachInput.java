package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.PreprocessorScan;

/**
 * Attaches an input to a sampler a file declares already: the
 * {@code #pragma se input} lines of the statement Add input made go
 * above its declaration, whose name and type stay; a declaration of
 * several names is split, as a directive annotates one. Only a plain
 * declaration outside any #if is annotated (SPEC 3.1).
 */
public final class AttachInput {
	private static final Pattern DECLARATION = Pattern.compile(
			"uniform\\s+(?:(lowp|mediump|highp)\\s+)?" +
					"(sampler2D|samplerCube)\\s+(\\w+(?:\\s*,\\s*\\w+)*)\\s*;");

	/** Replace start to end by text; declaration is where it then starts. */
	public record Edit(int start, int end, String text, int declaration) {
	}

	private record Spot(int start, int end, String precision, String type,
			List<String> names, int index) {
	}

	private AttachInput() {
	}

	public static boolean offered(String text, String sampler) {
		return spot(text, sampler) != null;
	}

	/** The type, sampler2D or samplerCube, of sampler; null if none. */
	public static String type(String text, String sampler) {
		Spot spot = spot(text, sampler);
		return spot != null ? spot.type() : null;
	}

	/**
	 * The edit that makes statement, directive lines then a declaration,
	 * the input of sampler; null where none can be made.
	 */
	public static Edit edit(String text, String sampler, String statement) {
		Spot spot = spot(text, sampler);
		String[] lines = statement.split("\n");
		if (spot == null || lines.length < 2 ||
				!lines[0].startsWith("#pragma se input")) {
			return null;
		}
		int eol = text.indexOf('\n', spot.start());
		String lineEnd = eol > 0 && text.charAt(eol - 1) == '\r'
				? "\r\n"
				: "\n";
		String lead = text.substring(
				text.lastIndexOf('\n', spot.start() - 1) + 1, spot.start());
		String indent = lead.isBlank() ? lead : "";
		List<String> names = spot.names();
		String before = declare(spot, names.subList(0, spot.index()));
		String after = declare(spot, names.subList(spot.index() + 1,
				names.size()));
		StringBuilder out = new StringBuilder();
		if (before != null) {
			out.append(before).append(lineEnd).append(indent);
		} else if (!lead.isBlank()) {
			out.append(lineEnd);
		}
		for (int i = 0; i < lines.length - 1; ++i) {
			out.append(lines[i]).append(lineEnd).append(indent);
		}
		int declaration = spot.start() + out.length();
		out.append(names.size() == 1
				? text.substring(spot.start(), spot.end())
				: declare(spot, List.of(sampler)));
		if (after != null) {
			out.append(lineEnd).append(indent).append(after);
		}
		return new Edit(spot.start(), spot.end(), out.toString(),
				declaration);
	}

	private static String declare(Spot spot, List<String> names) {
		return names.isEmpty() ? null : "uniform " +
				(spot.precision() != null ? spot.precision() + " " : "") +
				spot.type() + " " + String.join(", ", names) + ";";
	}

	// The first declaration of sampler, as the build's warning finds it.
	private static Spot spot(String text, String sampler) {
		String code = PreprocessorScan.code(text);
		Matcher found = Pattern.compile("\\buniform\\b[^;{}]*?\\b" +
				Pattern.quote(sampler) + "\\b").matcher(code);
		int end = found.find() ? code.indexOf(';', found.end()) + 1 : 0;
		// A comment inside the declaration is not moved.
		if (end == 0 || !text.regionMatches(found.start(), code,
				found.start(), end - found.start())) {
			return null;
		}
		Matcher declaration = DECLARATION.matcher(code).region(
				found.start(), end);
		if (!declaration.matches() || depth(code, found.start()) > 0) {
			return null;
		}
		List<String> names = new ArrayList<>(List.of(
				declaration.group(3).split("\\s*,\\s*")));
		int index = names.indexOf(sampler);
		return index < 0 ? null : new Spot(found.start(), end,
				declaration.group(1), declaration.group(2), names, index);
	}

	// How many #if blocks are open at offset of code.
	private static int depth(String code, int offset) {
		int depth = 0;
		for (String line : code.substring(0, offset).split("\n")) {
			String directive = line.trim();
			if (directive.startsWith("#")) {
				directive = directive.substring(1).trim();
				if (directive.startsWith("if")) {
					++depth;
				} else if (directive.startsWith("endif")) {
					depth = Math.max(0, depth - 1);
				}
			}
		}
		return depth;
	}
}
