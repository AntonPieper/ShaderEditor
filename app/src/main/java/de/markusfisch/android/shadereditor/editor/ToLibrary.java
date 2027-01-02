package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.PassOutputs;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.project.SourceAssembly;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * The declarations of a text a selection touches, each whole, to go into
 * a library or a file beside the shader: one piece of the text, from start
 * to end, in whose very place its #include goes, so that the compiler reads
 * the same as before. In a library it has to stand alone, as other shaders
 * read it too; problem says why it cannot go, with the names that are in
 * the way. functions are what goes, in a file all it declares and includes.
 * shader is the text where that is a whole shader, with no other file, or
 * null.
 */
public record ToLibrary(Problem problem, List<String> names,
		int start, int end, String code, List<String> functions,
		String shader) {
	public enum Problem {
		NONE,
		/** The selection touches no function. */
		NO_FUNCTION,
		/** Names was not read, or an #if is cut. */
		UNREAD,
		/** The text is too large to be read. */
		LARGE,
		/** Names can only stand in the shader. */
		STAYS,
		/** It needs names, which would stay behind. */
		NEEDS
	}

	private static final Pattern NAME = Pattern.compile(
			"[A-Za-z_][A-Za-z0-9_]*");
	// What a shader has from outside or gives away.
	private static final Pattern OWN = Pattern.compile(
			"(.* )?(varying|attribute|in|out)( .*)?");

	private static final Pattern INCLUDE = Pattern.compile(
			"(?m)^\\s*#\\s*include\\b");
	private static final Pattern BLOCK = Pattern.compile(
			"\\buniform\\s+(\\w+)\\s*\\{[^}]*\\}");
	// The same as a whole declaration, without a name for itself.
	private static final Pattern WHOLE_BLOCK = Pattern.compile(
			"(layout\\s*\\([^)]*\\)\\s*)?" + BLOCK.pattern() + "\\s*;");

	// called: named with "()", as a function or a macro with parameters.
	private record Item(String name, boolean function, boolean called,
			int gap, int from, int to) {
	}

	/** The selection from from to to of text for a library. Not on main. */
	public static ToLibrary of(String text, int from, int to) {
		return of(text, from, to, true);
	}

	/**
	 * As of, for a file of the shader: what stays behind is no matter.
	 * vertex: text is a vertex shader, whose out variables are no outputs.
	 */
	public static ToLibrary file(String text, int from, int to,
			boolean vertex) {
		ToLibrary cut = of(text, from, to, false);
		List<String> outputs = vertex ? List.of()
				: PassOutputs.names(cut.code);
		return outputs.isEmpty() ? cut : problem(Problem.STAYS, outputs);
	}

	private static ToLibrary of(String text, int from, int to,
			boolean library) {
		ShaderTree tree = ShaderTree.read(text);
		if (tree.large()) {
			return problem(Problem.LARGE, List.of());
		}
		String code = PreprocessorScan.code(text);
		List<Item> items = new ArrayList<>();
		Set<Integer> fields = new HashSet<>();
		tree.declarations(new ShaderTree.Declarations() {
			private String name;
			private boolean function;

			@Override
			public void declare(String name, int at, int from, int to,
					boolean function, String type) {
				this.name = at < 0 ? null : name;
				this.function = function;
			}

			@Override
			public void field(String struct, String name, int at,
					String type) {
				fields.add(at);
				this.name = null;
			}

			@Override
			public void written(int gap, int from, int start, int end,
					int to) {
				if (name != null) {
					items.add(new Item(name, function, function, gap,
							from, to));
				}
				name = null;
			}

			@Override
			public void defined(String name, int at, int gap, int from,
					int to, int[] parameters) {
				items.add(new Item(name, false, text.startsWith("(",
						at + name.length()), gap, from, to));
			}
		});
		if (!library) {
			items.addAll(lines(text, code, items));
		}
		while (from < to && text.charAt(from) <= ' ') {
			++from;
		}
		while (from < to && text.charAt(to - 1) <= ' ') {
			--to;
		}
		int start = Integer.MAX_VALUE;
		int end = -1;
		int gap = 0;
		// One it touches may reach over another.
		for (boolean grows = true; grows; ) {
			grows = false;
			for (Item item : items) {
				if (item.from < Math.max(to, end) &&
						item.to > Math.min(from, start) &&
						(item.from < start || item.to > end)) {
					gap = item.from < start ? item.gap : gap;
					start = Math.min(start, item.from);
					end = Math.max(end, item.to);
					grows = true;
				}
			}
		}
		List<String> functions = library ? new ArrayList<>()
				: names(items, start, end);
		for (Item item : items) {
			if (library && item.function && item.from >= start &&
					item.to <= end &&
					!functions.contains(item.name + "()")) {
				functions.add(item.name + "()");
			}
		}
		if (functions.isEmpty()) {
			return problem(Problem.NO_FUNCTION, List.of());
		}
		start = withComment(text, gap, start);
		end = withLineEnd(text, end);
		ToLibrary stays = stays(tree, text, code, start, end,
				Math.min(from, start), Math.max(to, end), functions, library);
		if (stays != null) {
			return stays;
		} else if (!library) {
			return new ToLibrary(Problem.NONE, List.of(), start, end,
					text.substring(start, end), functions, null);
		}
		Set<String> needs = needs(tree, text, code, start, end, items, fields);
		if (needs != null && !needs.isEmpty()) {
			return problem(Problem.NEEDS, List.copyOf(needs));
		}
		String piece = text.substring(start, end);
		// Read by itself, as an error above would hide its own.
		return needs == null || ShaderTree.readIn(piece, tree.endVersion())
				.firstError() != null
				? problem(Problem.UNREAD, List.of())
				: new ToLibrary(Problem.NONE, List.of(), start, end, piece,
						functions, isWhole(tree, text) ? text : null);
	}

	// The lines of text that are to go whole as well, each with its
	// continuations, and one of the host that says something of the
	// declaration below it with that; and blocks of uniforms, whose members
	// alone are items.
	private static List<Item> lines(String text, String code,
			List<Item> items) {
		List<String> lines = Arrays.asList(text.split("\n", -1));
		int[] starts = new int[lines.size() + 1];
		for (int i = 0; i < lines.size(); ++i) {
			starts[i + 1] = starts[i] + lines.get(i).length() + 1;
		}
		List<Item> found = new ArrayList<>();
		Matcher block = WHOLE_BLOCK.matcher(code);
		while (block.find()) {
			found.add(new Item(block.group(2), false, false,
					behind(code, block.start()), block.start(), block.end()));
		}
		for (PreprocessorScan.Directive directive : PreprocessorScan.scan(
				lines, null).directives()) {
			boolean include = directive.kind() ==
					PreprocessorScan.Kind.INCLUDE;
			if (!include && directive.kind() != PreprocessorScan.Kind.VERSION &&
					directive.kind() != PreprocessorScan.Kind.EXTENSION &&
					directive.kind() != PreprocessorScan.Kind.PRAGMA) {
				continue;
			}
			int from = starts[directive.line() - 1];
			int to = starts[directive.end()] - 1;
			HostDirective.Command command = command(directive);
			if (command == HostDirective.Command.INPUT ||
					command == HostDirective.Command.CONTROL) {
				Item below = null;
				for (Item item : items) {
					if (item.from >= to && (below == null ||
							item.from < below.from ||
							item.from == below.from && item.to > below.to)) {
						below = item;
					}
				}
				to = below != null ? below.to : to;
			}
			found.add(new Item(include ? "#include " + directive.argument()
					: null, false, false, behind(code, from), from, to));
		}
		return found;
	}

	// Where what stands before at ends.
	private static int behind(String code, int at) {
		while (at > 0 && code.charAt(at - 1) <= ' ') {
			--at;
		}
		return at;
	}

	// What a line of the host says, or null for any other.
	private static HostDirective.Command command(
			PreprocessorScan.Directive directive) {
		return directive.kind() == PreprocessorScan.Kind.PRAGMA &&
				HostDirective.isHostPragma(directive.argument())
				? HostDirective.parse(directive.argument(), new SourceLocation(
						ProjectPath.of("main.frag"), directive.line(), null))
						.command() : null;
	}

	// What is declared and included from start to end, in order, but nothing
	// within a declaration.
	private static List<String> names(List<Item> items, int start, int end) {
		List<Item> sorted = new ArrayList<>();
		for (Item item : items) {
			if (item.name != null && item.from >= start && item.to <= end) {
				sorted.add(item);
			}
		}
		Collections.sort(sorted, (a, b) -> a.from != b.from
				? Integer.compare(a.from, b.from)
				: Integer.compare(b.to, a.to));
		Set<String> names = new LinkedHashSet<>();
		Item outer = null;
		for (Item item : sorted) {
			if (outer == null || item.from >= outer.to ||
					item.from == outer.from && item.to == outer.to) {
				outer = item;
				names.add(item.name + (item.called ? "()" : ""));
			}
		}
		return new ArrayList<>(names);
	}

	/** The name to suggest: that of its first function, or of what it has. */
	public String name() {
		String first = null;
		for (String name : functions) {
			if (name.endsWith("()")) {
				return name.substring(0, name.length() - 2);
			}
			first = first == null && NAME.matcher(name).matches() ? name
					: first;
		}
		return first != null ? first : "code";
	}

	/**
	 * The main.frag that shows the library name: the shader it is made of,
	 * which reads it there; null where that has other files.
	 */
	public String main(String name) {
		return shader == null ? null : shader.substring(0, start) +
				line(shader, start, "#include \"" + name +
						ShaderLanguage.INCLUDE + "\"") + shader.substring(end);
	}

	// Whether text is a shader that names no other file.
	private static boolean isWhole(ShaderTree tree, String text) {
		ProjectPath path = ProjectPath.of("main.frag");
		for (PreprocessorScan.Directive directive : PreprocessorScan.scan(
				Arrays.asList(text.split("\n", -1)), path).directives()) {
			if (directive.kind() == PreprocessorScan.Kind.INCLUDE ||
					directive.kind() == PreprocessorScan.Kind.PRAGMA &&
					HostDirective.isHostPragma(directive.argument()) &&
					!HostDirective.parse(directive.argument(),
							new SourceLocation(path, directive.line(), null))
							.paths().isEmpty()) {
				return false;
			}
		}
		return tree.definesMain();
	}

	/**
	 * The file of the library name: the code, read once however often it
	 * is included.
	 */
	public String file(String name) {
		String word = name.toUpperCase(Locale.ROOT);
		if (!word.matches("[A-Z0-9]+(_[A-Z0-9]+)*")) {
			// No other library may have its guard.
			word = Integer.toHexString(name.hashCode())
					.toUpperCase(Locale.ROOT);
		}
		String guard = "LIB_" + word + "_GLSL";
		return "#ifndef " + guard + "\n#define " + guard + "\n\n" + code +
				"\n\n#endif\n";
	}

	/**
	 * Puts line where the code stands, at at; return where it stands then,
	 * or -1 where the code is not there any more.
	 */
	public int replace(Document document, int at, String line) {
		String text = document.text().toString();
		if (!text.startsWith(code, at)) {
			return -1;
		}
		String put = line(text, at, line);
		return document.replace(at, at + code.length(), Text.of(put))
				? at + put.indexOf(line) : -1;
	}

	// The include in the place of the code at at, on a line of its own.
	private String line(String text, int at, String line) {
		int behind = at + code.length();
		return (at > 0 && text.charAt(at - 1) != '\n' ? "\n" : "") + line +
				(behind < text.length() && text.charAt(behind) != '\n'
						? "\n" : "");
	}

	private static ToLibrary problem(Problem problem, List<String> names) {
		return new ToLibrary(problem, names, 0, 0, "", List.of(), null);
	}

	// The comment right above a declaration that starts at from is its own;
	// an empty line parts it from what stands there from gap on.
	private static int withComment(String text, int gap, int from) {
		int start = gap == 0 ? 0 : text.indexOf('\n', gap) + 1;
		if (start > from || gap > 0 && start == 0) {
			return from;
		}
		String above = text.substring(start, from);
		int cut = 0;
		Matcher empty = Pattern.compile("(?m)^[ \t\r]*\n").matcher(above);
		while (empty.find()) {
			String before = above.substring(0, empty.end());
			if (before.lastIndexOf("/*") <= before.lastIndexOf("*/")) {
				cut = empty.end();
			}
		}
		// Of a comment that goes on over the line of the gap, nothing.
		String own = above.substring(cut);
		return own.indexOf("*/") > -1 && (own.indexOf("/*") < 0 ||
				own.indexOf("*/") < own.indexOf("/*"))
				? from : start + cut;
	}

	// A comment behind a declaration in its line is its own as well.
	private static int withLineEnd(String text, int end) {
		int line = text.indexOf('\n', end);
		line = line < 0 ? text.length() : line;
		String rest = text.substring(end, line).trim();
		return rest.isEmpty() || rest.startsWith("//") && !rest.endsWith("\\")
				? line : end;
	}

	private static ToLibrary stays(ShaderTree tree, String text, String code,
			int start, int end, int from, int to, List<String> functions,
			boolean library) {
		Set<String> names = new LinkedHashSet<>();
		if (functions.contains("main()")) {
			names.add("main()");
		}
		// Of a line that belongs to the declaration below it.
		String above = code.substring(0, start).stripTrailing();
		above = above.substring(above.lastIndexOf('\n') + 1).trim();
		Matcher pragma = Pattern.compile("#\\s*pragma\\b(.*)").matcher(above);
		if (library && pragma.matches() &&
				HostDirective.isHostPragma(pragma.group(1).trim())) {
			names.add(above);
		}
		PreprocessorScan scan = PreprocessorScan.scan(Arrays.asList(
				text.substring(start, end).split("\n", -1)), null);
		// The line that makes an #if the guard of the file, counted from start.
		int guard = library ? 0 : SourceAssembly.guard(text) -
				text.substring(0, start).split("\n", -1).length + 1;
		for (PreprocessorScan.Directive directive : scan.directives()) {
			HostDirective.Command command = command(directive);
			boolean moves = !library
					? directive.line() != guard &&
							directive.kind() != PreprocessorScan.Kind.VERSION &&
							directive.kind() != PreprocessorScan.Kind.EXTENSION &&
							(command == null ||
							command == HostDirective.Command.INPUT ||
							command == HostDirective.Command.CONTROL)
					: switch (directive.kind()) {
				case IF, IFDEF, IFNDEF, ELIF, ELSE, ENDIF -> true;
				case OTHER -> directive.name().equals("define") ||
						directive.name().equals("undef");
				default -> false;
			};
			if (!moves) {
				names.add(("#" + directive.name() + " " +
						directive.argument()).trim());
			}
		}
		for (Knowledge.Symbol symbol : library ? GlslKnowledge.outline(tree,
				text, new int[0]) : List.<Knowledge.Symbol>of()) {
			if (symbol.start() >= start && symbol.start() < end &&
					(symbol.kind() == Knowledge.Kind.UNIFORM ||
							symbol.kind() == Knowledge.Kind.VARIABLE &&
							OWN.matcher(symbol.detail()).matches())) {
				names.add(symbol.name());
			}
		}
		// One without a name for itself declares nothing but its members.
		Matcher block = BLOCK.matcher(code);
		while (library && block.find()) {
			if (block.start() < to && block.end() > from) {
				names.add(block.group(1));
			}
		}
		return !names.isEmpty()
				? problem(Problem.STAYS, List.copyOf(names))
				: !scan.diagnostics().isEmpty()
				? problem(Problem.UNREAD, List.of()) : null;
	}

	// What the piece needs of what is declared outside of it, or in no text
	// the tree has, as in an included file; and what that needs. Null where
	// it was not read.
	private static Set<String> needs(ShaderTree tree, String text, String code,
			int start, int end, List<Item> items, Set<Integer> fields) {
		Set<String> names = new LinkedHashSet<>();
		List<int[]> ranges = new ArrayList<>(List.of(new int[]{start, end}));
		for (int i = 0; i < ranges.size(); ++i) {
			int[] range = ranges.get(i);
			Set<String> words = new LinkedHashSet<>();
			Matcher word = NAME.matcher(code).region(range[0], range[1]);
			while (word.find()) {
				words.add(word.group());
			}
			for (String name : words) {
				for (ShaderTree.Reference use : tree.references(name)) {
					ShaderTree.Meaning means = use.meaning();
					if (use.start() < range[0] || use.start() >= range[1] ||
							means == null) {
						continue;
					}
					switch (means.kind()) {
						case DECLARED, MACRO -> {
							// A field is not a name of its own, but for that
							// of a uniform block without one.
							if (within(ranges, means.start()) ||
									fields.contains(means.start()) &&
									code.substring(0, use.start())
											.stripTrailing().endsWith(".")) {
								continue;
							}
							Item item = item(items, name, means.start());
							names.add(name + (item != null && item.called
									? "()" : ""));
							if (item != null) {
								ranges.add(new int[]{item.from, item.to});
							}
						}
						case NOT_DECLARED, NOT_COMPILED -> {
							String line = code.substring(code.lastIndexOf('\n',
									use.start()) + 1, use.start()).trim();
							if (line.matches(
									"#\\s*(if|ifdef|ifndef|elif)\\b.*")) {
								if (!isKnown(tree, code, name, range)) {
									names.add(name);
								}
							} else if (means.kind() == ShaderTree.Meaning.Kind
									.NOT_DECLARED) {
								names.add(name + (code.substring(use.end())
										.stripLeading().startsWith("(")
										? "()" : ""));
							}
						}
						case NOT_READ, DECLARED_TWICE -> {
							if (i == 0) {
								return null;
							}
						}
						default -> {
						}
					}
				}
			}
		}
		return names;
	}

	// Whether a name of a condition that nothing here defines means the same
	// in every shader: one of GLSL, one the piece defines itself, or one of
	// a shader that is this text alone.
	private static boolean isKnown(ShaderTree tree, String code, String name,
			int[] range) {
		return name.startsWith("GL_") || name.startsWith("__") ||
				name.equals("defined") ||
				tree.definesMain() && !INCLUDE.matcher(code).find() ||
				Pattern.compile("(?m)^\\s*#\\s*define\\s+" + name + "\\b")
						.matcher(code).region(range[0], range[1]).find();
	}

	private static boolean within(List<int[]> ranges, int at) {
		for (int[] range : ranges) {
			if (range[0] <= at && at < range[1]) {
				return true;
			}
		}
		return false;
	}

	private static Item item(List<Item> items, String name, int at) {
		for (Item item : items) {
			if (item.name.equals(name) && item.from <= at && at < item.to) {
				return item;
			}
		}
		return null;
	}
}
