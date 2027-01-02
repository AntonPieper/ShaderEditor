package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.SourceLocation;

/**
 * Attaches an input to a sampler a file declares already: the
 * {@code #pragma se input} lines of the statement Add to shader made go
 * above its declaration, whose name and type stay; a declaration of
 * several names is split, as a directive annotates one. Only a plain
 * declaration outside any #if is annotated (SPEC 3.1). Where it has an
 * input line already, only the path of that line is replaced, and how it
 * is read where that was asked.
 */
public final class AttachInput {
	private static final Pattern DECLARATION = Pattern.compile(
			"uniform\\s+(?:(lowp|mediump|highp)\\s+)?" +
					"(sampler2D|samplerCube)\\s+(\\w+(?:\\s*,\\s*\\w+)*)\\s*;");

	// An input line with its path and the declaration it annotates;
	// group 1 is another input line above it, 2 the path, 3 the rest of
	// the line, 4 the sampler.
	private static final String INPUT =
			"[ \\t]*#[ \\t]*pragma[ \\t]+se[ \\t]+input\\b";
	private static final Pattern ANNOTATED = Pattern.compile("(" + INPUT +
			"[^\\n]*\\s*)?" + INPUT + "[ \\t]+(\"[^\"\\n]*\")([^\\n]*)\\s*" +
			"uniform\\s+(?:(?:lowp|mediump|highp)\\s+)?" +
			"(?:sampler2D|samplerCube)\\s+(\\w+)\\s*;");
	private static final Pattern FRAME = Pattern.compile("\\sframe=\\S*");
	private static final Pattern FRAME_AND_SAMPLING = Pattern.compile(
			"\\s(?:frame|filter|min|mag|mipmap|wrap)=\\S*");

	// A channel of a tab in ShaderToy's form, and a line that reads a
	// picture.
	private static final Pattern CHANNEL = Pattern.compile("iChannel[0-3]");
	private static final Pattern MAIN_IMAGE =
			Pattern.compile("\\bvoid\\s+mainImage\\s*\\(");
	private static final Pattern PICTURE = Pattern.compile(
			"#pragma se input \"[^\"]*\\.(?i:png|jpe?g|webp|gif|bmp|exr)\"");

	private static final Pattern EXACT = Pattern.compile(
			"\n(uniform highp u?sampler2D )");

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
	 * the input of sampler; null where none can be made. An input line
	 * there is keeps how it reads its file.
	 */
	public static Edit edit(String text, String sampler, String statement) {
		return edit(text, sampler, statement, false);
	}

	/** The same; with sampling the picture is read as statement says. */
	public static Edit edit(String text, String sampler, String statement,
			boolean sampling) {
		Spot spot = spot(text, sampler);
		String[] lines = statement.split("\n");
		if (spot == null || lines.length < 2 ||
				!lines[0].startsWith("#pragma se input")) {
			return null;
		}
		Matcher old = annotation(text, m -> sampler.equals(m.group(4)));
		if (old != null) {
			return rename(text, replace(text, old, spot, statement,
							sampling),
					sampler, old.group(2), lines[0]);
		}
		int eol = text.indexOf('\n', spot.start());
		String lineEnd = eol > 0 && text.charAt(eol - 1) == '\r'
				? "\r\n"
				: "\n";
		String lead = text.substring(
				text.lastIndexOf('\n', spot.start() - 1) + 1, spot.start());
		String indent = lead.isBlank() ? lead : "";
		if (!sampling && !lines[0].contains(" wrap=") &&
				PICTURE.matcher(lines[0]).lookingAt() &&
				repeats(text, sampler)) {
			lines[0] += " wrap=repeat";
		}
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
		String exact = exact(statement);
		out.append(exact != null ? exact + sampler + ";" : names.size() == 1
				? text.substring(spot.start(), spot.end())
				: declare(spot, List.of(sampler)));
		if (after != null) {
			out.append(lineEnd).append(indent).append(after);
		}
		return new Edit(spot.start(), spot.end(), out.toString(),
				declaration);
	}

	/**
	 * The sampler of the input line at line, from 0, where Replace is
	 * offered: its declaration is one Add to shader reads, and no other
	 * input line stands above it.
	 */
	public static String annotated(String text, int line) {
		Matcher old = annotation(text, m -> line(text, m.start()) == line);
		return old != null ? old.group(4) : null;
	}

	/** An input line, from 0, and the sampler it is for. */
	public record At(int line, String sampler) {
	}

	/**
	 * The input line of the declaration at line, from 0, one Replace can
	 * change; null where there is none.
	 */
	public static At above(String text, int line) {
		Matcher old = annotation(text, m -> line(text, m.start(4)) == line);
		return old != null
				? new At(line(text, old.start(2)), old.group(4))
				: null;
	}

	private static int line(String text, int offset) {
		return text.substring(0, offset).split("\n", -1).length - 1;
	}

	/**
	 * The path on the input line of sampler that Replace changes, as
	 * written; null where sampler has none.
	 */
	public static String path(String text, String sampler) {
		Matcher old = annotation(text, m -> sampler.equals(m.group(4)));
		return old != null ? old.group(2).replace("\"", "") : null;
	}

	/**
	 * How the input line of sampler that Replace changes reads a picture;
	 * where sampler has none, as every picture is read, or repeated where
	 * it is a channel of a ShaderToy tab.
	 */
	public static Sampling sampling(String text, String sampler) {
		Matcher old = annotation(text, m -> sampler.equals(m.group(4)));
		return sampling(old != null ? old.group(3)
				: repeats(text, sampler) ? " wrap=repeat" : "");
	}

	// ShaderToy repeats unless told otherwise.
	private static boolean repeats(String text, String sampler) {
		return CHANNEL.matcher(sampler).matches() &&
				MAIN_IMAGE.matcher(PreprocessorScan.code(text)).find();
	}

	// The same of the options of an input line.
	private static Sampling sampling(String options) {
		HostDirective.Input input = HostDirective.parse(
				"se input \"a.png\"" + options, new SourceLocation(
						ProjectPath.of("a.frag"), 1, null)).input();
		return input != null ? Sampling.of(input, true).value()
				: Sampling.IMAGE;
	}

	private interface Which { boolean test(Matcher found); }

	/**
	 * The sampler of the first input line of text, the file at edited,
	 * that reads image, both paths from the root, where Replace is
	 * offered. Two samplers may read one image; the sheet of the image
	 * does not know which it was opened for.
	 */
	public static String annotated(String text, ProjectPath edited,
			ProjectPath image) {
		Matcher old = annotation(text, m -> {
			var read = ProjectPath.resolve(edited, m.group(2).replace("\"", ""));
			return read.isSuccess() && read.value().equals(image);
		});
		return old != null ? old.group(4) : null;
	}

	// The first input line above a declaration Replace can change that
	// which accepts, or null.
	private static Matcher annotation(String text, Which which) {
		Matcher found = ANNOTATED.matcher(PreprocessorScan.code(text));
		while (found.find()) {
			Spot spot = found.group(1) == null
					? spot(text, found.group(4))
					: null;
			if (spot != null && spot.end() == found.end() &&
					spot.names().size() == 1 && which.test(found)) {
				return found;
			}
		}
		return null;
	}

	// The edit that puts the path of directive in place of that of
	// old, and its frame in place of the one old has, with sampling also
	// how it is read where that differs: what else the line says stays as
	// written.
	private static Edit replace(String text, Matcher old, Spot spot,
			String statement, boolean sampling) {
		String directive = statement.substring(0, statement.indexOf('\n'));
		String exact = exact(statement);
		Matcher path = Pattern.compile("\"[^\"\n]*\"").matcher(directive);
		if (!path.find()) {
			return null;
		}
		// The match is of the code, where a comment is blank.
		int options = old.start(3);
		int end = options + old.group(3).stripTrailing().length();
		String now = directive.substring(path.end());
		// What a line without options means differs for exact numbers.
		Pattern taken = exact != null || sampling && !sampling(old.group(3))
				.equals(sampling(now)) ? FRAME_AND_SAMPLING : FRAME;
		StringBuilder line = new StringBuilder(path.group());
		int from = options;
		for (Matcher had = taken.matcher(old.group(3)); had.find(); ) {
			line.append(text, from, options + had.start());
			from = options + had.end();
		}
		line.append(text, from, end);
		for (Matcher has = taken.matcher(now); has.find(); ) {
			line.append(has.group());
		}
		int declaration = spot.start() + line.length() -
				(end - old.start(2));
		if (exact != null) {
			line.append(text, end, spot.start()).append(exact)
					.append(old.group(4)).append(';');
			end = spot.end();
		}
		return new Edit(old.start(2), end, line.toString(), declaration);
	}

	// The sampler takes the name the app gives to the new file where
	// it bears the one it gave to the old, and the rename cannot change
	// what else the text means (UseBuiltin); one edit with the path.
	private static Edit rename(String text, Edit path, String sampler,
			String oldPath, String directive) {
		Matcher now = Pattern.compile("\"[^\"\n]*\"").matcher(directive);
		String base = InsertTexture.name("", oldPath.replace("\"", ""));
		String name = now.find()
				? InsertTexture.name(text, now.group().replace("\"", ""))
				: null;
		if (path == null || name == null || name.equals(sampler) ||
				!sampler.matches(Pattern.quote(base) + "|" +
						Pattern.quote(base) + "(?:[2-9]|[1-9]\\d+)") ||
				InsertTexture.name("", now.group().replace("\"", ""))
						.equals(base)) {
			return path;
		}
		String done = text.substring(0, path.start()) + path.text() +
				text.substring(path.end());
		UseBuiltin.Edit use = UseBuiltin.edit(done, sampler, name);
		if (use == null) {
			return path;
		}
		String all = done.substring(0, use.start()) + use.text() +
				done.substring(use.end());
		int head = 0;
		int tail = 0;
		while (head < text.length() && head < all.length() &&
				text.charAt(head) == all.charAt(head)) {
			++head;
		}
		while (tail < text.length() - head && tail < all.length() - head &&
				text.charAt(text.length() - 1 - tail) ==
						all.charAt(all.length() - 1 - tail)) {
			++tail;
		}
		// Only the line of the declaration is asked: a rename keeps lines.
		int at = 0;
		for (int i = done.indexOf('\n'); i > -1 && i < path.declaration();
				i = done.indexOf('\n', i + 1)) {
			at = all.indexOf('\n', at) + 1;
		}
		return new Edit(head, text.length() - tail,
				all.substring(head, all.length() - tail), at);
	}

	// How a statement of exact numbers declares its sampler, up to the
	// name; null for any other, where the declaration stays as written.
	private static String exact(String statement) {
		Matcher found = EXACT.matcher(statement);
		return found.find() ? found.group(1) : null;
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
