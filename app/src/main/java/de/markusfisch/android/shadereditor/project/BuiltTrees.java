package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.tree.OneText;
import de.markusfisch.android.shadereditor.tree.OneText.Refused;
import de.markusfisch.android.shadereditor.tree.OneText.Why;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * The syntax trees of the programs of a build, and what a name in one
 * of their files means in them. A tree is read of the text the engine
 * compiles ({@link CompiledSource}), with the includes in it as the
 * build puts them in, so a name means what it means to the compiler;
 * places go back to the files by the origin of each compiled line.
 *
 * A file that several programs compile, or that is included more than
 * once, is read in each place; the answers are put together.
 *
 * The compiled text has one space for each character a compiler
 * cannot read, also for one the editor counts as two (a surrogate
 * pair); columns are counted over here, in both directions.
 *
 * The trees are those of the build of the texts as they are. A
 * temporary build, as tuning makes one, has uniforms the engine adds
 * that this text lacks: it is not what to read here.
 *
 * Once read, the trees of a build may be asked for the lines that are
 * not compiled ({@link #off}) on any thread.
 */
public final class BuiltTrees implements BuiltLines {
	/**
	 * Where the trees of a build place an error its driver reported, or
	 * the ';' its engine showed missing; null for one of another build.
	 */
	public interface Located {
		Place at(ProjectDiagnostic error);
	}

	/**
	 * A name in a file: its 0-based line, where it starts and ends in
	 * it, and the line as it is written; file is null for a text
	 * without a folder.
	 */
	public record Place(ProjectPath file, int line, int start, int end,
			String code) {
		String spelled() {
			return code.substring(start, end);
		}
	}


	/**
	 * What a name means, as {@link OneText.Definition} says it in the
	 * programs that compile it; with why UNREAD, unread is the file that
	 * cannot be read.
	 */
	public record Definition(List<Place> places, Why why, boolean guess,
			boolean orLanguage, ProjectPath unread) {
		public Definition(List<Place> places, Why why, boolean guess,
				boolean orLanguage) {
			this(places, why, guess, orLanguage, null);
		}

		static Definition of(OneText.Definition<Place> d) {
			return new Definition(d.places(), d.why(), d.guess(),
					d.orLanguage(), d.unread() == null ? null
					: ((Program) d.unread()).plan.lacks());
		}
	}

	// The compiled lines of a program that are surely not compiled, where
	// its first error is (ShaderTree.firstError), the token a ';' is
	// missing behind (ShaderTree.missingSemicolon), and what it declares,
	// read when first asked for.
	record Program(RenderPlan.Program plan, CompiledSource compiled,
			ShaderTree tree, int[] lineStarts, BitSet off, int[] error,
			int[] semicolon, AtomicReference<Map<Place, Knowledge.Symbol>> outline)
			implements OneText.Placed<Place> {
		// Compiled line n as it is written in its file. The engine's
		// own lines stand behind the head.
		String written(int n) {
			int generated = compiled.sourceMap().lines().size() -
					plan.lines().size();
			return plan.lines().get(n < plan.head() ? n : n - generated);
		}

		// Where the name from start to end of the compiled text is
		// written in its file, of one that goes on behind a backslash
		// the part in its first line; null in a line the engine wrote.
		@Override
		public Place place(int start, int end) {
			int n = Arrays.binarySearch(lineStarts, start);
			n = n >= 0 ? n : -n - 2;
			SourceLocation origin = compiled.sourceMap().lines().get(n);
			if (origin.isGenerated()) {
				return null;
			}
			int cut = compiled.text().substring(start, end).indexOf("\\\n");
			String written = written(n);
			return new Place(origin.file(), origin.line() - 1,
					written.offsetByCodePoints(0, start - lineStarts[n]),
					written.offsetByCodePoints(0, (cut < 0 ? end : start + cut) -
							lineStarts[n]), written);
		}

		// What it declares outside of functions and its macros, by where
		// each name is written, in the order of its text, but those of
		// lines the engine wrote; the offsets of a symbol are of the
		// compiled text. Its detail and comment are as written, where the
		// compiled text has spaces; and of a file's comments none goes
		// to a declaration of the file that includes it.
		Map<Place, Knowledge.Symbol> declared() {
			Map<Place, Knowledge.Symbol> found = outline.get();
			if (found != null) {
				return found;
			}
			String compiledText = compiled.text();
			StringBuilder text = new StringBuilder(compiledText.length());
			List<SourceLocation> origins = compiled.sourceMap().lines();
			int[] parts = new int[origins.size()];
			int count = 0;
			for (int n = 0; n < origins.size(); ++n) {
				SourceLocation at = origins.get(n);
				SourceLocation before = n > 0 ? origins.get(n - 1) : null;
				if (at.isGenerated() || before == null || before.isGenerated() ||
						!before.file().equals(at.file()) ||
						before.line() + 1 != at.line()) {
					parts[count++] = lineStarts[n];
				}
				int start = lineStarts[n], end = lineStarts[n + 1] - 1;
				if (!at.isGenerated() && written(n).length() == end - start) {
					text.append(written(n)).append('\n');
				} else {
					text.append(compiledText, start, end + 1);
				}
			}
			found = new LinkedHashMap<>();
			for (Knowledge.Symbol symbol : GlslKnowledge.outline(tree, text,
					Arrays.copyOf(parts, count))) {
				found.put(place(symbol.start(), symbol.end()), symbol);
			}
			found.remove(null);
			outline.set(found);
			return found;
		}

		// Of a program that is not whole, read while the shader cannot
		// be put together, a name may be declared in what it lacks.
		@Override
		public Why undeclared() {
			ProjectPath lacks = plan.lacks();
			return lacks != null && !lacks.equals(plan.file()) ? Why.UNREAD
					: lacks != null ? Why.BROKEN
					: OneText.Placed.super.undeclared();
		}
	}

	final List<Program> programs = new ArrayList<>();

	private BuiltTrees() {
	}

	/**
	 * Read the programs of plan. before, if not null, are the trees of
	 * an earlier build: what an edit did not reach is taken from them.
	 * Trees that are read again from others are used by one thread at
	 * a time. A program that did not change is kept as plan has it,
	 * which whoever has plan holds.
	 */
	public static BuiltTrees of(RenderPlan plan, BuiltTrees before) {
		return of(plan.programs(), before, true);
	}

	/**
	 * As {@link #of(RenderPlan, BuiltTrees)}, of programs; one that did
	 * not change is kept as before has it.
	 */
	public static BuiltTrees of(List<RenderPlan.Program> programs,
			BuiltTrees before) {
		return of(programs, before, false);
	}

	/**
	 * As {@link #of(List, BuiltTrees)}; if newer, a program that did not
	 * change is kept as programs has it, which whoever has programs holds.
	 */
	static BuiltTrees of(List<RenderPlan.Program> programs,
			BuiltTrees before, boolean newer) {
		BuiltTrees built = new BuiltTrees();
		for (RenderPlan.Program program : programs) {
			Program old = null;
			for (int i = 0; before != null && i < before.programs.size(); ++i) {
				Program was = before.programs.get(i);
				old = was.plan.file().equals(program.file()) ? was : old;
			}
			if (old != null && old.plan.equals(program)) {
				// Nothing of it changed.
				built.programs.add(!newer || old.plan == program ? old
						: new Program(program, old.compiled, old.tree,
						old.lineStarts, old.off, old.error, old.semicolon,
						old.outline));
				continue;
			}
			CompiledSource compiled = CompiledSource.of(program.lines(),
					program.head(), program.sourceMap());
			String text = compiled.text();
			// A text that did not change keeps its tree as it is; not
			// what it declares, whose files, lines and comments the
			// compiled text does not hold.
			boolean same = old != null && old.compiled.text().equals(text);
			ShaderTree tree = same ? old.tree : old == null
					? ShaderTree.read(text) : old.tree.edit(text);
			built.programs.add(new Program(program, compiled, tree,
					same ? old.lineStarts : lineStarts(text),
					same ? old.off : tree.offLines(),
					same ? old.error : tree.firstError(),
					same ? old.semicolon : tree.missingSemicolon(),
					new AtomicReference<>()));
		}
		return built;
	}

	/**
	 * Return what these trees tell of the lines, without the trees, so
	 * that what keeps it does not keep them.
	 */
	public BuiltLines lines() {
		BuiltTrees lines = new BuiltTrees();
		for (Program program : programs) {
			lines.programs.add(new Program(program.plan, program.compiled,
					null, program.lineStarts, program.off, program.error,
					program.semicolon, null));
		}
		return lines;
	}

	/**
	 * Return the 0-based lines of file that no program compiles on OpenGL
	 * ES glesVersion, in order; none for a file that is included, as
	 * another shader may include it with other macros, or that is not
	 * compiled. A program the engine refuses before compiling it, as one
	 * of GLSL ES 3.00 on OpenGL ES 2.0, was not compiled.
	 */
	@Override
	public List<Integer> off(ProjectPath file, int glesVersion) {
		Set<Integer> off = null;
		for (Program program : programs) {
			List<SourceLocation> origins = program.compiled.sourceMap().lines();
			boolean compiles = CompiledSource.compiles(
					program.compiled.version(), glesVersion);
			Set<Integer> lines = new TreeSet<>();
			boolean has = false;
			for (int n = 0; n < origins.size(); ++n) {
				SourceLocation origin = origins.get(n);
				if (origin.isGenerated() || !origin.file().equals(file)) {
					continue;
				} else if (origin.includedFrom() != null) {
					return List.of();
				}
				has = true;
				if (program.off.get(n)) {
					lines.add(origin.line() - 1);
				}
			}
			if (!has || !compiles) {
				continue;
			} else if (off == null) {
				off = lines;
			} else {
				off.retainAll(lines);
			}
		}
		return off != null ? new ArrayList<>(off) : List.of();
	}

	/**
	 * Return where the trees place the error a driver reported on a
	 * 1-based line of file, or for semicolon, the token the engine
	 * showed a ';' missing behind on that line: the first ERROR or
	 * MISSING node, or the token before the MISSING ';' it is, of every
	 * program that compiles the line on OpenGL ES glesVersion, if it is
	 * the same in all and written in file at or before the line; else
	 * null, as the driver may have refused what no tree can see. Where
	 * the line is surely off, a program does not compile it; one that
	 * compiles it twice, as a file included twice, cannot tell which of
	 * the two the driver meant.
	 */
	@Override
	public Place located(ProjectPath file, int line, int glesVersion,
			boolean semicolon) {
		Place found = null;
		for (Program program : programs) {
			if (!CompiledSource.compiles(program.compiled.version(),
					glesVersion)) {
				continue;
			}
			List<SourceLocation> origins = program.compiled.sourceMap().lines();
			int last = -1;
			// Every line of the program is looked at: the line first.
			for (int n = 0, size = origins.size(); n < size; ++n) {
				SourceLocation origin = origins.get(n);
				if (origin.line() == line && !origin.isGenerated() &&
						origin.file().equals(file) && !program.off.get(n)) {
					if (last >= 0) {
						return null;
					}
					last = n;
				}
			}
			if (last < 0) {
				continue;
			}
			int[] error = semicolon ? program.semicolon : program.error;
			Place place = error == null ? null : program.place(error[0], error[1]);
			int at = error == null ? 0 : Arrays.binarySearch(program.lineStarts,
					error[0]);
			// A compiler counts a line a backslash continues as the first.
			at = at >= 0 ? at : -at - 2;
			while (at > 0 && program.compiled.text().startsWith("\\\n",
					program.lineStarts[at] - 2)) {
				--at;
			}
			if (place == null || !place.file().equals(file) || at > last ||
					(found != null && !found.equals(place))) {
				return null;
			}
			found = place;
		}
		return found;
	}

	/** Whether a program compiles a line of file. */
	public boolean compiles(ProjectPath file) {
		for (Program program : programs) {
			for (SourceLocation origin : program.compiled.sourceMap().lines()) {
				if (file.equals(origin.file())) {
					return true;
				}
			}
		}
		return false;
	}

	// line and column count from 0.
	public Definition definition(ProjectPath file, int line, int column) {
		OneText.Told<Place> told = new OneText.Told<>();
		for (Program program : programs) {
			List<SourceLocation> origins = program.compiled.sourceMap().lines();
			for (int n = 0; n < origins.size(); ++n) {
				SourceLocation origin = origins.get(n);
				if (origin.isGenerated() || !origin.file().equals(file) ||
						origin.line() != line + 1 || column < 0 ||
						column > program.written(n).length()) {
					continue;
				}
				// A line that ends in what a compiler cannot read is
				// compiled without it.
				int at = program.written(n).codePointCount(0, column);
				if (at > program.lineStarts[n + 1] - 1 - program.lineStarts[n]) {
					continue;
				}
				told.at(program, program.lineStarts[n] + at);
			}
		}
		return Definition.of(told.definition());
	}

	/**
	 * What Uses tells of the places of a word, and what a rename of the
	 * name at one of them changes.
	 *
	 * @param meanings what the name written at each place means, in
	 *                 order; null for one that tells nothing, as a word
	 *                 of #extension
	 * @param renamed  the places a rename changes, by index; none where
	 *                 it is refused
	 * @param refused  why none, else null
	 * @param files    those of what a rename changes, and of the place
	 *                 asked
	 */
	public record Uses(List<Definition> meanings, Set<Integer> renamed,
			Refusal refused, Set<ProjectPath> files) {
		Uses refuse(Refusal refusal) {
			return refused != null ? this
					: new Uses(meanings, Set.of(), refusal, files);
		}
	}

	/** Why a rename changes nothing, and the 0-based line that says it. */
	public record Refusal(Refused why, ProjectPath file, int line) {
	}

	/**
	 * What the names written at places mean in the programs of builds,
	 * and what a rename of the name at places[anchor] changes, as
	 * {@link OneText#uses(List, OneText.Places, List, int, Set)} says it
	 * of the programs' texts. A place no program compiles is
	 * NOT_COMPILED; a name in a line the engine wrote is not written as
	 * one name.
	 */
	public static Uses uses(List<BuiltTrees> builds, List<Place> places,
			int anchor, Set<String> uniforms) {
		List<Program> trees = new ArrayList<>();
		Set<ProjectPath> compiled = new HashSet<>();
		for (BuiltTrees build : builds) {
			for (Program program : build.programs) {
				trees.add(program);
				for (SourceLocation origin : program.compiled.sourceMap().lines()) {
					compiled.add(origin.isGenerated() ? null : origin.file());
				}
			}
		}
		OneText.Uses<Place> uses = OneText.uses(trees, new OneText.Places<>() {
			@Override
			public String spelled(Place place) {
				return place.spelled();
			}

			@Override
			public Why unseen(Place place) {
				return compiled.contains(place.file) ? Why.NO_NAME
						: Why.NOT_COMPILED;
			}
		}, places, anchor, uniforms);
		List<Definition> meanings = new ArrayList<>();
		for (OneText.Definition<Place> d : uses.meanings()) {
			meanings.add(d == null ? null : Definition.of(d));
		}
		Set<ProjectPath> files = new HashSet<>();
		if (anchor >= 0) {
			files.add(places.get(anchor).file);
		}
		for (int row : uses.renamed()) {
			files.add(places.get(row).file);
		}
		OneText.Refusal<Place> refused = uses.refused();
		return new Uses(meanings, uses.renamed(), refused == null ? null
				: new Refusal(refused.why(), refused.at().file,
				refused.at().line), files);
	}

	// Where each line of a text starts, and the text's length last.
	private static int[] lineStarts(String text) {
		int[] starts = new int[16];
		int lines = 1;
		for (int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', i + 1)) {
			if (lines + 1 >= starts.length) {
				starts = Arrays.copyOf(starts, lines * 2);
			}
			starts[lines++] = i + 1;
		}
		starts[lines] = text.length() + 1;
		return Arrays.copyOf(starts, lines + 1);
	}
}
