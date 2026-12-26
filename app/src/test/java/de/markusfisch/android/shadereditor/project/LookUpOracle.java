package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Syntax;
import de.markusfisch.android.shadereditor.tree.OneText;

/**
 * Look up against Go to definition (stage 4, PR 4), over the files of
 * the examples: at every name of a file of a program, the declaration
 * Look up shows from the file's own knowledge ({@link Knowledge#at}),
 * and the place Go to definition goes to in the program
 * ({@link BuiltTrees#definition}). Where Go to definition goes to
 * another file, Look up answers from what the file sees of the others
 * in the program ({@link IncludedNames}, behind {@link Knowledge.Scope}):
 * that is compared too. Prints the totals by
 * class with examples; a class that is not "alike" or "include" is a
 * defect.
 */
public final class LookUpOracle {
	private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z_0-9]*");
	private static final int EXAMPLES = 4;

	private final Map<String, Integer> totals = new TreeMap<>();
	private final Map<String, List<String>> examples = new TreeMap<>();

	public static void main(String[] args) throws IOException {
		for (LookUpOracle oracle : List.of(run(), runUnread())) {
			oracle.totals.forEach((name, count) -> {
				System.out.printf("%7d  %s%n", count, name);
				for (String example : oracle.examples.get(name)) {
					System.out.println("           " + example);
				}
			});
		}
	}

	/** The totals by class over the examples. */
	static Map<String, Integer> totals() throws IOException {
		return run().totals;
	}

	/**
	 * Go to definition while a file cannot be read, against the same
	 * with every file: in each example, for each file it is made of but
	 * the one that runs, at every name of the files left that the whole program declares,
	 * the answer of the programs that can be put together without it
	 * ({@link Preparation#programs}). A class that starts with "defect"
	 * says a name is declared nowhere that is.
	 */
	static Map<String, Integer> unread() throws IOException {
		return runUnread().totals;
	}

	private static LookUpOracle runUnread() throws IOException {
		LookUpOracle oracle = new LookUpOracle();
		File folder = ExamplesTest.folder();
		DirectoryProjectFiles files = new DirectoryProjectFiles(folder);
		for (ProjectPath entry : ExamplesTest.shaders()) {
			RenderPlan plan = Preparation.prepare(files, entry,
					ProjectLimits.DEFAULT, BuiltinNames.ALL).plan();
			if (plan == null) {
				continue;
			}
			BuiltTrees whole = BuiltTrees.of(plan, null);
			TreeSet<String> read = files(plan.programs());
			for (String gone : read) {
				if (gone.equals(entry.toString())) {
					continue;
				}
				BuiltTrees without = BuiltTrees.of(Preparation.programs(
						path -> path.toString().equals(gone) ? null
								: files.read(path), entry,
						ProjectLimits.DEFAULT, BuiltinNames.ALL), null);
				for (String file : read) {
					if (!file.equals(gone)) {
						oracle.unread(whole, without, folder, file, gone);
					}
				}
			}
		}
		return oracle;
	}

	private void unread(BuiltTrees whole, BuiltTrees without, File folder,
			String file, String gone) throws IOException {
		String text = read(folder, file);
		ProjectPath path = ProjectPath.parse(file).value();
		int line = 0;
		int lineStart = 0;
		for (Matcher m = NAME.matcher(text); m.find(); ) {
			for (int i = lineStart; i < m.start(); ++i) {
				if (text.charAt(i) == '\n') {
					++line;
					lineStart = i + 1;
				}
			}
			int column = m.start() - lineStart;
			List<BuiltTrees.Place> places = whole.definition(path, line,
					column).places();
			if (places.isEmpty()) {
				continue;
			}
			BuiltTrees.Definition told = without.definition(path, line,
					column);
			String where = gone + " gone: " + file + ":" + (line + 1) +
					" " + m.group();
			count(told.places().equals(places) ? "unread: alike"
					: !told.places().isEmpty() ? "unread: elsewhere"
					: told.why() == OneText.Why.UNREAD &&
					told.unread().toString().equals(gone)
					? "unread: may be declared in the file gone"
					: told.why() == OneText.Why.NOT_DECLARED
					? "defect: declared nowhere"
					: "unread: " + told.why(), where);
		}
	}

	private static LookUpOracle run() throws IOException {
		LookUpOracle oracle = new LookUpOracle();
		File folder = ExamplesTest.folder();
		DirectoryProjectFiles files = new DirectoryProjectFiles(folder);
		for (ProjectPath entry : ExamplesTest.shaders()) {
			RenderPlan plan = Preparation.prepare(files, entry,
					ProjectLimits.DEFAULT, BuiltinNames.ALL).plan();
			if (plan == null) {
				continue;
			}
			BuiltTrees trees = BuiltTrees.of(plan, null);
			for (String file : files(plan.programs())) {
				oracle.file(trees, IncludedNames.of(trees, ProjectPath.parse(
						file).value()), folder, file, entry.toString());
			}
		}
		return oracle;
	}

	private void file(BuiltTrees trees, IncludedNames outside, File folder,
			String file, String entry) throws IOException {
		String text = read(folder, file);
		ProjectPath path = ProjectPath.parse(file).value();
		Syntax.Names reading = GlslSyntax.INSTANCE.names(text,
				Syntax.Names.NONE, outside.version(path));
		Knowledge known = GlslSyntax.INSTANCE.knowledge(reading);
		Knowledge.Scope scope = scope(outside, path);
		int line = 0;
		int lineStart = 0;
		for (Matcher m = NAME.matcher(text); m.find(); ) {
			for (int i = lineStart; i < m.start(); ++i) {
				if (text.charAt(i) == '\n') {
					++line;
					lineStart = i + 1;
				}
			}
			String word = m.group();
			List<Knowledge.Symbol> look = known.at(m.start(), word);
			BuiltTrees.Definition definition = trees.definition(path, line,
					m.start() - lineStart);
			List<BuiltTrees.Place> places = definition.places();
			if (look.isEmpty() && places.isEmpty()) {
				continue;
			}
			String where = entry + " " + file + ":" + (line + 1) + " " + word;
			BuiltTrees.Place place = places.isEmpty() ? null : places.get(0);
			if (place == null) {
				// In a comment or a path Look up tells what is seen there.
				String code = text.substring(lineStart, Math.max(lineStart,
						text.indexOf('\n', lineStart))).trim();
				count(definition.why() == OneText.Why.NO_NAME ||
						code.matches("#\\s*(pragma\\b|include\\b.*[\"<][^\">]*" +
						word + ").*")
						? "no name to go to (a comment or a path): only Look up answers"
						// As the other GLSL version's line of a library:
						// Go to definition says why it goes nowhere.
						: definition.why() == OneText.Why.NOT_COMPILED
						? "not compiled: only Look up answers"
						: "defect: only Look up has a declaration, " +
						definition.why(), where);
			} else if (!place.file().equals(path) &&
					isPrototype(text, look) &&
					place.code().contains(word + "(")) {
				// Look up shows the declaration here, with what it says
				// of it; Go to definition goes to the body.
				count("include: a declaration here, the body elsewhere", where);
			} else if (!place.file().equals(path)) {
				// Look up asks what the file sees of the others.
				List<Knowledge.Symbol> field = GlslSyntax.field(reading,
						m.start(), word, scope);
				List<Knowledge.Symbol> there = !look.isEmpty() ? look
						: field != null ? field : outside.find(path, word);
				// A field has no line: its type stands in the line gone to.
				count(look.isEmpty() && !there.isEmpty() &&
						place.file().toString().equals(there.get(0).file()) &&
						(field != null
								? place.code().contains(
								there.get(0).type().replace("[]", ""))
								: place.line() == outside.line(there.get(0)))
						? "include: alike, from the included file"
						: "include: other", where);
			} else if (look.isEmpty()) {
				count("defect: only Go to definition has a declaration", where);
			} else {
				boolean alike = false;
				for (BuiltTrees.Place p : places) {
					alike |= at(text, p, look.get(0));
				}
				count(alike ? "alike" : "defect: another declaration", where);
			}
		}
	}

	// As the editor asks what a file sees of the others.
	private static Knowledge.Scope scope(IncludedNames names,
			ProjectPath path) {
		return new Knowledge.Scope() {
			@Override
			public List<String> names() {
				return names.names(path);
			}

			@Override
			public List<Knowledge.Symbol> find(CharSequence word) {
				return names.find(path, word);
			}

			@Override
			public int line(Knowledge.Symbol symbol) {
				return names.line(symbol);
			}
		};
	}

	// The files programs are made of.
	private static TreeSet<String> files(List<RenderPlan.Program> programs) {
		TreeSet<String> read = new TreeSet<>();
		for (RenderPlan.Program program : programs) {
			for (SourceLocation at : program.sourceMap().lines()) {
				if (!at.isGenerated()) {
					read.add(at.file().toString());
				}
			}
		}
		return read;
	}

	// Whether symbol is named at place of text.
	// Whether what Look up shows is a function of this text without a body.
	private static boolean isPrototype(String text,
			List<Knowledge.Symbol> look) {
		if (look.isEmpty() || look.get(0).file() != null) {
			return false;
		}
		int end = text.indexOf(';', look.get(0).start());
		int body = text.indexOf('{', look.get(0).start());
		return end >= 0 && (body < 0 || end < body);
	}

	private static boolean at(String text, BuiltTrees.Place place,
			Knowledge.Symbol symbol) {
		int start = 0;
		for (int i = 0; i < place.line(); ++i) {
			start = text.indexOf('\n', start) + 1;
		}
		return start + place.start() == symbol.start();
	}

	private void count(String name, String where) {
		totals.merge(name, 1, Integer::sum);
		List<String> list = examples.computeIfAbsent(name, k -> new ArrayList<>());
		if (list.size() < EXAMPLES) {
			list.add(where);
		}
	}

	private static String read(File folder, String file) throws IOException {
		return Files.readString(new File(folder, file).toPath());
	}
}
