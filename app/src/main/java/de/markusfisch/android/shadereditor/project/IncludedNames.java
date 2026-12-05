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

import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge.Symbol;

/**
 * What one file sees of the others in the programs that compile it, as
 * those programs compile them ({@link BuiltTrees}): an include is read
 * with the macros the file that includes it defined before, and what
 * an arm that is off declares is not there. It sees what the files it
 * includes declare, directly or through other includes; where those do
 * not explain a word, what the programs that include it declare.
 * Its names are those of its includes, then what the programs that
 * include it declare before the line that includes it.
 *
 * A file that several programs compile, or that is included twice,
 * declares what any of them compiles, each declaration once. Made on
 * any thread, asked on any other; it never changes.
 */
public final class IncludedNames {
	/** Knows no file. */
	public static final IncludedNames NONE = new IncludedNames(null);

	/** The most names a file completes from other files. */
	static final int MAX_NAMES = 2000;

	private final ProjectPath path;
	// What each file of the programs declares, in the order of its lines.
	private final Map<ProjectPath, List<Symbol>> declared =
			new LinkedHashMap<>();
	private final Map<Symbol, Integer> lines = new IdentityHashMap<>();
	// The files path includes, in the order their text comes in; what
	// a word refers to in them; and in the programs that include path.
	private final Set<ProjectPath> below = new LinkedHashSet<>();
	private final Map<String, List<Symbol>> found = new HashMap<>();
	private final Map<String, List<Symbol>> around = new HashMap<>();
	private List<String> names = Collections.emptyList();
	// Whether a program that compiles path with another file was read.
	private boolean told;

	private IncludedNames(ProjectPath path) {
		this.path = path;
	}

	/**
	 * Read what path sees in the programs of trees that compile it; null
	 * where none does.
	 */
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
			int last = -1;
			for (int n = 0; n < lines.size(); ++n) {
				SourceLocation at = lines.get(n);
				files.add(at.file());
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

	/**
	 * Return what file declares outside of functions, and its macros, in
	 * the order of its lines; none for a file the programs do not
	 * compile.
	 */
	public List<Symbol> declared(ProjectPath file) {
		List<Symbol> symbols = declared.get(file);
		return symbols != null ? symbols : Collections.emptyList();
	}

	/**
	 * Return what path itself declares, as {@link #declared}, where
	 * a program that compiles it with another file tells; else null, as
	 * its own text tells as much.
	 */
	public List<Symbol> compiled(ProjectPath path) {
		return told && path.equals(this.path) ? declared(path) : null;
	}

	/**
	 * Return the names path sees of the files it includes and, before
	 * its {@code #include}, of the programs that include it, each once,
	 * sorted, at most {@link #MAX_NAMES}, those of its includes first;
	 * none for another file than the one read.
	 */
	public List<String> names(ProjectPath path) {
		return path.equals(this.path) ? names : Collections.emptyList();
	}

	/**
	 * Return every declaration of the files path includes, by file in
	 * the order their text comes in.
	 */
	public List<Symbol> declarations(ProjectPath path) {
		List<Symbol> all = new ArrayList<>();
		for (ProjectPath file : path.equals(this.path) ? below
				: Collections.<ProjectPath>emptySet()) {
			all.addAll(declared(file));
		}
		return all;
	}

	/**
	 * Return what word refers to in path as other files tell, each
	 * symbol with its file: what the files path includes declare, a
	 * function with every form; else, for a file that is included
	 * itself, what the programs that include it declare.
	 */
	public List<Symbol> find(ProjectPath path, CharSequence word) {
		List<Symbol> forms = !path.equals(this.path) ? null
				: found.containsKey(word.toString()) ? found.get(word.toString())
				: around.get(word.toString());
		return forms != null ? forms : Collections.emptyList();
	}

	/**
	 * Return the line, from 0, the name of symbol stands in in its
	 * file, for a symbol this gave; -1 for another.
	 */
	public int line(Symbol symbol) {
		Integer line = lines.get(symbol);
		return line != null ? line : -1;
	}
}
