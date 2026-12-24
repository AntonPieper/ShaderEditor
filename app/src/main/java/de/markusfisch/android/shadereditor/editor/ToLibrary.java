package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * The declarations of a text a selection touches, each whole, to go into
 * a library: one piece of the text, from start to end, in whose very place
 * its #include goes, so that the compiler reads the same as before. It has
 * to stand alone there, as other shaders read it too; problem says why it
 * does not, with the names that are in the way and what needs them.
 */
public record ToLibrary(Problem problem, String by, List<String> names,
		int start, int end, String code, List<String> functions) {
	public enum Problem {
		NONE,
		/** The selection touches no function. */
		NO_FUNCTION,
		/** Names was not read, or an #if is cut. */
		UNREAD,
		/** Names can only stand in the shader. */
		STAYS,
		/** by needs names, which would stay behind. */
		NEEDS
	}

	private static final Pattern NAME = Pattern.compile(
			"[A-Za-z_][A-Za-z0-9_]*");
	// What a shader has from outside or gives away.
	private static final Pattern OWN = Pattern.compile(
			"(.* )?(varying|attribute|in|out)( .*)?");

	private record Item(String name, boolean function, int gap, int from,
			int to) {
	}

	/** What the selection from from to to of text is. Not on main. */
	public static ToLibrary of(String text, int from, int to) {
		ShaderTree tree = ShaderTree.read(text);
		if (tree.large()) {
			return problem(Problem.UNREAD, null, List.of());
		}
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
					items.add(new Item(name, function, gap, from, to));
				}
				name = null;
			}

			@Override
			public void defined(String name, int at, int gap, int from,
					int to, int[] parameters) {
				items.add(new Item(name, false, gap, from, to));
			}
		});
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
		List<String> functions = new ArrayList<>();
		for (Item item : items) {
			if (item.function && item.from >= start && item.to <= end &&
					!functions.contains(item.name + "()")) {
				functions.add(item.name + "()");
			}
		}
		if (functions.isEmpty()) {
			return problem(Problem.NO_FUNCTION, null, List.of());
		}
		start = withComment(text, gap, start);
		end = withLineEnd(text, end);
		ToLibrary stays = stays(tree, text, start, end, functions);
		if (stays != null) {
			return stays;
		}
		ToLibrary needs = needs(tree, text, start, end, items, fields);
		return needs != null ? needs : new ToLibrary(Problem.NONE, null,
				List.of(), start, end, text.substring(start, end), functions);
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

	/** Puts line where the code stands; return whether it stands there. */
	public boolean replace(Document document, String line) {
		String text = document.text().toString();
		int at = text.startsWith(code, start) ? start : text.indexOf(code);
		if (at < 0) {
			return false;
		}
		int behind = at + code.length();
		document.replace(at, behind, Text.of(
				(at > 0 && text.charAt(at - 1) != '\n' ? "\n" : "") + line +
				(behind < text.length() && text.charAt(behind) != '\n'
						? "\n" : "")));
		return true;
	}

	private static ToLibrary problem(Problem problem, String by,
			List<String> names) {
		return new ToLibrary(problem, by, names, 0, 0, "", List.of());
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

	private static ToLibrary stays(ShaderTree tree, String text, int start,
			int end, List<String> functions) {
		Set<String> names = new LinkedHashSet<>();
		if (functions.contains("main()")) {
			names.add("main()");
		}
		// Of a line that belongs to the declaration below it.
		String above = PreprocessorScan.code(text.substring(0, start))
				.stripTrailing();
		above = above.substring(above.lastIndexOf('\n') + 1).trim();
		Matcher pragma = Pattern.compile("#\\s*pragma\\b(.*)").matcher(above);
		if (pragma.matches() &&
				HostDirective.isHostPragma(pragma.group(1).trim())) {
			names.add(above);
		}
		PreprocessorScan scan = PreprocessorScan.scan(Arrays.asList(
				text.substring(start, end).split("\n", -1)), null);
		for (PreprocessorScan.Directive directive : scan.directives()) {
			boolean moves = switch (directive.kind()) {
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
		for (Knowledge.Symbol symbol : GlslKnowledge.outline(tree, text,
				new int[0])) {
			if (symbol.start() >= start && symbol.start() < end &&
					(symbol.kind() == Knowledge.Kind.UNIFORM ||
							symbol.kind() == Knowledge.Kind.VARIABLE &&
							OWN.matcher(symbol.detail()).matches())) {
				names.add(symbol.name());
			}
		}
		return !names.isEmpty()
				? problem(Problem.STAYS, null, List.copyOf(names))
				: !scan.diagnostics().isEmpty()
				? problem(Problem.UNREAD, null, List.of()) : null;
	}

	// What of the piece is declared outside of it, or in no text the tree
	// has, as in an included file.
	private static ToLibrary needs(ShaderTree tree, String text, int start,
			int end, List<Item> items, Set<Integer> fields) {
		String code = PreprocessorScan.code(text);
		Set<String> words = new LinkedHashSet<>();
		Matcher word = NAME.matcher(code).region(start, end);
		while (word.find()) {
			words.add(word.group());
		}
		String by = null;
		Set<String> names = new LinkedHashSet<>();
		for (String name : words) {
			for (ShaderTree.Reference use : tree.references(name)) {
				ShaderTree.Meaning means = use.meaning();
				if (use.start() < start || use.start() >= end ||
						means == null) {
					continue;
				}
				boolean outside = switch (means.kind()) {
					case DECLARED, MACRO -> (means.start() < start ||
							means.start() >= end) &&
							!fields.contains(means.start());
					// A condition may ask for what is nowhere.
					case NOT_DECLARED -> !code.substring(code.lastIndexOf(
							'\n', use.start()) + 1, use.start()).trim()
							.startsWith("#");
					default -> false;
				};
				if (means.kind() == ShaderTree.Meaning.Kind.NOT_READ ||
						means.kind() ==
								ShaderTree.Meaning.Kind.DECLARED_TWICE) {
					return problem(Problem.UNREAD, null, List.of());
				} else if (!outside) {
					continue;
				}
				String user = holder(items, use.start());
				by = by == null ? user : by;
				if (by.equals(user)) {
					names.add(name + (code.substring(use.end()).stripLeading()
							.startsWith("(") ? "()" : ""));
				}
			}
		}
		return by != null
				? problem(Problem.NEEDS, by, List.copyOf(names)) : null;
	}

	// The function that has the place at, else what else is declared there.
	private static String holder(List<Item> items, int at) {
		String holder = "";
		for (Item item : items) {
			if (item.from <= at && at < item.to) {
				if (item.function) {
					return item.name + "()";
				}
				holder = item.name;
			}
		}
		return holder;
	}
}
