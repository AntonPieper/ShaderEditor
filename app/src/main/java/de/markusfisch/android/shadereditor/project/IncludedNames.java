package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.syntax.DocComment;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge.Symbol;

/**
 * What one file sees of the others in the programs that compile it, as
 * those programs compile them ({@link BuiltTrees}): an include is read
 * with the macros the including file defined before, and what an arm
 * that is off declares is not there. It sees what the files it includes
 * declare, directly or not; where those do not explain a word, what the
 * programs that include it declare before the line that includes it.
 *
 * A file that several programs compile, or that is included twice,
 * declares what any of them compiles, each declaration once. Made on
 * any thread, asked on any other; it never changes.
 */
public final class IncludedNames {
	public static final IncludedNames NONE = new IncludedNames(null);

	// The most names a file completes from other files.
	static final int MAX_NAMES = 2000;
	// How a line of code looks beside words: a directive, a statement or
	// a brace at its end, a value given to a name, or nothing but a call.
	private static final Pattern CODE = Pattern.compile("^#\\s*[a-z]+\\b|" +
			"^(?![-*+] |\\d+\\. ).*[;{}]\\s*(//.*)?$|" +
			"^(\\w+ ){0,3}[\\w.\\[\\]]+ ?[-+*/]?= ?[^= ]|^\\w+\\(.*\\)$");

	private final ProjectPath path;
	// In the order of its lines.
	private final Map<ProjectPath, List<Symbol>> declared =
			new LinkedHashMap<>();
	private final Map<Symbol, Integer> lines = new IdentityHashMap<>();
	// The first paragraph of the comment each file starts with.
	private final Map<ProjectPath, String> headers = new HashMap<>();
	// The files path includes, in the order their text comes in; what a
	// word refers to in them; and in the programs that include path.
	private final Set<ProjectPath> below = new LinkedHashSet<>();
	private final Map<String, List<Symbol>> found = new HashMap<>();
	private final Map<String, List<Symbol>> around = new HashMap<>();
	private List<String> names = Collections.emptyList();
	// A program that compiles path with another file was read.
	private boolean told;
	// Of each file the programs include, the highest of theirs.
	private final Map<ProjectPath, Integer> versions = new HashMap<>();

	private IncludedNames(ProjectPath path) {
		this.path = path;
	}

	// Null where no program of trees compiles it.
	public static IncludedNames of(BuiltTrees trees, ProjectPath path) {
		IncludedNames read = new IncludedNames(path);
		Map<BuiltTrees.Place, Symbol> places = new LinkedHashMap<>();
		boolean compiled = false;
		Set<ProjectPath> above = new LinkedHashSet<>();
		// The places compiled before path is included.
		Set<BuiltTrees.Place> early = new HashSet<>();
		for (BuiltTrees.Program program : trees.programs) {
			Set<ProjectPath> files = new LinkedHashSet<>();
			boolean included = false;
			List<SourceLocation> lines = program.plan().sourceMap().lines();
			int version = program.compiled().version();
			int last = -1;
			for (int n = 0; n < lines.size(); ++n) {
				SourceLocation at = lines.get(n);
				files.add(at.file());
				if (at.includedFrom() != null &&
						read.version(at.file()) < version) {
					read.versions.put(at.file(), version);
				}
				if (path.equals(at.file()) && at.includedFrom() != null) {
					included = true;
					last = n;
				}
				for (SourceLocation site = at.includedFrom(); site != null &&
						!path.equals(at.file()); site = site.includedFrom()) {
					if (path.equals(site.file())) {
						read.below.add(at.file());
					}
				}
			}
			if (!files.contains(path)) {
				continue;
			} else if (included) {
				above.addAll(files);
			}
			compiled = true;
			for (ProjectPath file : files) {
				if (file != null && !read.headers.containsKey(file)) {
					read.headers.put(file, header(program.plan(), file));
				}
			}
			if (files.size() == 1) {
				// No other file to tell of.
				continue;
			}
			read.told = true;
			Set<SourceLocation> before = new HashSet<>();
			for (SourceLocation at : lines.subList(0, last + 1)) {
				before.add(new SourceLocation(at.file(), at.line(), null));
			}
			for (Map.Entry<BuiltTrees.Place, Symbol> d :
					program.declared().entrySet()) {
				if (!path.equals(d.getKey().file()) && before.contains(
						new SourceLocation(d.getKey().file(),
								d.getKey().line() + 1, null))) {
					early.add(d.getKey());
				}
				if (!places.containsKey(d.getKey())) {
					places.put(d.getKey(), d.getValue().in(
							d.getKey().file().toString()));
				}
			}
		}
		List<BuiltTrees.Place> sorted = new ArrayList<>(places.keySet());
		Collections.sort(sorted, (a, b) -> a.line() != b.line()
				? Integer.compare(a.line(), b.line())
				: Integer.compare(a.start(), b.start()));
		for (BuiltTrees.Place place : sorted) {
			List<Symbol> of = read.declared.get(place.file());
			if (of == null) {
				of = new ArrayList<>();
				read.declared.put(place.file(), of);
			}
			Symbol symbol = places.get(place);
			of.add(symbol);
			read.lines.put(symbol, place.line());
		}
		Set<String> names = new TreeSet<>();
		for (ProjectPath file : read.below) {
			for (Symbol symbol : read.declared(file)) {
				index(read.found, symbol);
				names.add(symbol.name());
			}
		}
		above.remove(path);
		for (ProjectPath file : above) {
			for (Symbol symbol : read.declared(file)) {
				index(read.around, symbol);
			}
		}
		Set<String> more = new TreeSet<>();
		for (BuiltTrees.Place place : early) {
			more.add(places.get(place).name());
		}
		for (String name : more) {
			if (names.size() >= MAX_NAMES) {
				break;
			}
			names.add(name);
		}
		read.names = Collections.unmodifiableList(new ArrayList<>(names)
				.subList(0, Math.min(names.size(), MAX_NAMES)));
		return compiled ? read : null;
	}

	// The lines of file, in their order, and the comment they start with.
	private static String header(RenderPlan.Program program, ProjectPath file) {
		List<SourceLocation> at = program.sourceMap().lines();
		List<String> own = new ArrayList<>();
		for (int n = 0; n < at.size() && n < program.lines().size(); ++n) {
			if (file.equals(at.get(n).file()) &&
					at.get(n).line() == own.size() + 1) {
				own.add(program.lines().get(n));
			}
		}
		return commentWithCode(own);
	}

	/**
	 * The comment on the first of lines, to its first empty line, as one
	 * line without its marks; null for none.
	 */
	public static String comment(List<String> lines) {
		return comment(lines, false);
	}

	/**
	 * As {@link #comment}, but code stays lines of its own between two
	 * lines "```": what is in such a fence, and what is indented further
	 * than the words and begins as {@link #CODE} does. Not by the indent
	 * alone: notes, tables and licences are indented too.
	 */
	public static String commentWithCode(List<String> lines) {
		return comment(lines, true);
	}

	private static String comment(List<String> lines, boolean marks) {
		StringBuilder said = new StringBuilder();
		// The words, or the code, since the other of them ended.
		StringBuilder part = new StringBuilder();
		StringBuilder written = new StringBuilder();
		boolean block = false;
		boolean doc = false;
		boolean code = false;
		boolean fenced = false;
		// The columns where words begin, and the code.
		int base = Integer.MAX_VALUE;
		int cut = 0;
		for (String whole : lines) {
			String line = whole.trim();
			boolean opens = !block && line.startsWith("/*");
			if (!block && !opens && !line.startsWith("//")) {
				if (line.isEmpty() && said.length() + part.length() == 0) {
					continue;
				}
				break;
			}
			doc |= !block && DocComment.is(line, 0, line.length());
			int end = line.indexOf("*/", opens ? 2 : 0);
			boolean closes = (block || opens) && end > -1;
			block = (block || opens) && !closes;
			String words = (closes ? line.substring(0, end) : line)
					.replaceFirst("^(/[*/!]+|\\*+)", "").trim();
			if (words.isEmpty() && !fenced &&
					said.length() + part.length() > 0) {
				break;
			}
			boolean fence = marks && words.startsWith("```");
			int column = column(whole, words);
			boolean is = marks && !fence && (fenced || column > base &&
					(code || CODE.matcher(words).find()));
			if (is != code) {
				end(said, part, written, code, doc);
				code = is;
			}
			fenced ^= fence;
			if (!fence && !words.isEmpty()) {
				if (!is) {
					base = Math.min(base, column);
				} else if (part.length() == 0) {
					cut = column;
				}
				part.append(part.length() == 0 ? "" : is ? "\n" : " ");
				for (int i = is ? cut : column; i < column; ++i) {
					part.append(' ');
				}
				part.append(words);
				written.append(closes ? line.substring(0, end + 2) : line)
						.append('\n');
			} else if (is && part.length() > 0) {
				part.append('\n');
			}
			if (closes) {
				break;
			}
		}
		end(said, part, written, code, doc);
		return said.length() == 0 ? null : GlslKnowledge.whole(said.toString());
	}

	// Part, as written in the file, goes behind what was said before.
	private static void end(StringBuilder said, StringBuilder part,
			StringBuilder written, boolean code, boolean doc) {
		String words = code ? "```\n" + part + "\n```"
				: doc ? DocComment.words(written.toString())
				: part.toString();
		if (part.length() > 0 && !words.isEmpty()) {
			said.append(said.length() > 0 ? "\n" : "").append(words);
		}
		part.setLength(0);
		written.setLength(0);
	}

	// Where words begin in line; a tab is as four blanks.
	private static int column(String line, String words) {
		int column = 0;
		for (int i = line.indexOf(words); i > 0; --i) {
			column += line.charAt(i - 1) == '\t' ? 4 : 1;
		}
		return column;
	}

	// A function gathers its forms from every file; of anything else the
	// first declaration stands.
	private static void index(Map<String, List<Symbol>> index, Symbol symbol) {
		List<Symbol> forms = index.get(symbol.name());
		if (forms == null) {
			forms = new ArrayList<>();
			index.put(symbol.name(), forms);
			forms.add(symbol);
		} else if (symbol.kind() == Knowledge.Kind.FUNCTION &&
				forms.get(0).kind() == Knowledge.Kind.FUNCTION) {
			forms.add(symbol);
		}
	}

	// Outside of functions, and its macros, in the order of its lines; none
	// for a file the programs do not compile.
	public List<Symbol> declared(ProjectPath file) {
		List<Symbol> symbols = declared.get(file);
		return symbols != null ? symbols : Collections.emptyList();
	}

	// The first paragraph of the comment file starts with, or null.
	public String header(ProjectPath file) {
		return headers.get(file);
	}

	// Where a program that compiles it with another file tells; else null,
	// as its own text tells as much.
	public List<Symbol> compiled(ProjectPath path) {
		return told && path.equals(this.path) ? declared(path) : null;
	}

	/**
	 * The names path sees of the files it includes and, before its
	 * {@code #include}, of the programs that include it, each once, sorted,
	 * at most {@link #MAX_NAMES}, its includes' first; none for another
	 * file than the one read.
	 */
	public List<String> names(ProjectPath path) {
		return path.equals(this.path) ? names : Collections.emptyList();
	}

	// The GLSL ES version path is in where it says none
	// (Knowledge.Scope.version), of any file of the programs read.
	public int version(ProjectPath path) {
		Integer version = versions.get(path);
		return version != null ? version : 100;
	}

	// By file in the order their text comes in.
	public List<Symbol> declarations(ProjectPath path) {
		List<Symbol> all = new ArrayList<>();
		for (ProjectPath file : path.equals(this.path) ? below
				: Collections.<ProjectPath>emptySet()) {
			all.addAll(declared(file));
		}
		return all;
	}

	// What the files path includes declare, a function with every form;
	// else, for a file that is included itself, what the programs that
	// include it declare.
	public List<Symbol> find(ProjectPath path, CharSequence word) {
		List<Symbol> forms = !path.equals(this.path) ? null
				: found.containsKey(word.toString()) ? found.get(word.toString())
				: around.get(word.toString());
		return forms != null ? forms : Collections.emptyList();
	}

	// The 0-based line the name stands in, for a symbol this gave; -1 for
	// another.
	public int line(Symbol symbol) {
		Integer line = lines.get(symbol);
		return line != null ? line : -1;
	}
}
