package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.editor.AddPrecision;
import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.tree.OneText;
import de.markusfisch.android.shadereditor.tree.OneText.Refused;
import de.markusfisch.android.shadereditor.tree.OneText.Why;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * The syntax trees of the programs of a build, and what a name in one of
 * their files means in them. A tree is read of the text the engine
 * compiles ({@link CompiledSource}), includes put in as the build puts
 * them, so a name means what it means to the compiler; places go back to
 * the files by the origin of each compiled line. A file compiled by
 * several programs, or included more than once, is read in each place
 * and the answers are put together.
 *
 * The compiled text has one space for each character a compiler cannot
 * read, also for one the editor counts as two (a surrogate pair);
 * columns are counted over here, in both directions.
 *
 * A temporary build, as tuning makes one, has uniforms the engine adds
 * that this text lacks: it is not what to read here. Once read, the
 * trees may be asked for {@link #off} on any thread.
 */
public final class BuiltTrees implements BuiltLines {
	// Where the trees place an error its driver reported, or what its
	// engine showed wrong there; null for one of another build.
	public interface Located {
		Place at(ProjectDiagnostic error);
	}

	// line is 0-based, code is the line as written; file is null for a text
	// without a folder.
	public record Place(ProjectPath file, int line, int start, int end,
			String code) {
		String spelled() {
			return code.substring(start, end);
		}
	}


	// As OneText.Definition says it in the programs that compile it; with
	// why UNREAD, unread is the file that cannot be read.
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

	// The compiled lines that are surely not compiled, where the first error
	// is (ShaderTree.firstError), the token a ';' is missing behind
	// (ShaderTree.missingSemicolon), and what it declares, read when first
	// asked for.
	record Program(RenderPlan.Program plan, CompiledSource compiled,
			ShaderTree tree, int[] lineStarts, BitSet off, int[] error,
			int[] semicolon, AtomicReference<Map<Place, Knowledge.Symbol>> outline)
			implements OneText.Placed<Place> {
		// The engine's own lines stand behind the head.
		String written(int n) {
			int generated = compiled.sourceMap().lines().size() -
					plan.lines().size();
			return plan.lines().get(n < plan.head() ? n : n - generated);
		}

		// Of a name that goes on behind a backslash, the part in its first line;
		// null in a line the engine wrote.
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

		// What it declares outside of functions and its macros, by where each
		// name is written, in text order, but those of lines the engine wrote;
		// symbol offsets are of the compiled text. Detail and comment are as
		// written, where the compiled text has spaces; and no comment of a file
		// goes to a declaration of the file that includes it.
		Map<Place, Knowledge.Symbol> declared() {
			Map<Place, Knowledge.Symbol> found = outline.get();
			if (found != null) {
				return found;
			} else if (tree.large()) {
				return Map.of();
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

		// Of a program that is not whole, read while the shader cannot be put
		// together, a name may be declared in what it lacks.
		@Override
		public Why undeclared() {
			ProjectPath lacks = plan.lacks();
			return lacks != null && !lacks.equals(plan.file()) ? Why.UNREAD
					: lacks != null ? Why.BROKEN
					: OneText.Placed.super.undeclared();
		}
	}

	final List<Program> programs = new ArrayList<>();
	// Of each pass with a vertex shader, the indices of its fragment and
	// its vertex program.
	private final List<int[]> stages = new ArrayList<>();

	private BuiltTrees() {
	}

	/**
	 * before, if not null, are the trees of an earlier build: what an edit
	 * did not reach is taken from them. Trees read again from others are
	 * used by one thread at a time. A program that did not change is kept as
	 * plan has it, which whoever has plan holds.
	 */
	public static BuiltTrees of(RenderPlan plan, BuiltTrees before) {
		return of(plan.allPrograms(), before, true);
	}

	// One that did not change is kept as before has it.
	public static BuiltTrees of(List<RenderPlan.Program> programs,
			BuiltTrees before) {
		return of(programs, before, false);
	}

	// If newer, one that did not change is kept as programs has it, which
	// whoever has programs holds.
	static BuiltTrees of(List<RenderPlan.Program> programs,
			BuiltTrees before, boolean newer) {
		BuiltTrees built = new BuiltTrees();
		List<RenderPlan.Program> read = new ArrayList<>();
		for (RenderPlan.Program program : programs) {
			read.add(program);
			RenderPlan.Vertex vertex = program.vertex();
			if (vertex != null) {
				// Read as a program of its own, which the fragment shader's
				// stage links to.
				built.stages.add(new int[]{read.size() - 1, read.size()});
				read.add(new RenderPlan.Program(vertex.file(), vertex.lines(),
						vertex.sourceMap(), vertex.head(), vertex.lacks()));
			}
		}
		for (RenderPlan.Program program : read) {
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
			// A text that did not change keeps its tree; not what it declares,
			// whose files, lines and comments the compiled text does not hold.
			boolean same = old != null && old.compiled.text().equals(text);
			ShaderTree tree = same ? old.tree : old == null
					? ShaderTree.read(text) : old.tree.edit(text);
			if (tree.large()) {
				// The tree is that of no text: nothing asks for it.
				compiled = new CompiledSource("", compiled.sourceMap(),
						compiled.version());
			}
			built.programs.add(new Program(program, compiled, tree,
					same ? old.lineStarts : lineStarts(text),
					same ? old.off : tree.offLines(),
					same ? old.error : tree.firstError(),
					same ? old.semicolon : tree.missingSemicolon(),
					new AtomicReference<>()));
		}
		return built;
	}

	private boolean isVertex(Program program) {
		for (int[] stage : stages) {
			if (programs.get(stage[1]) == program) {
				return true;
			}
		}
		return false;
	}

	// A warning for every global a program reads that nothing gives a value
	// (ShaderTree.unsetGlobals), at its declaration and each once; sentence
	// takes its name and its zero. And one where a fragment shader needs more
	// bits of a whole number than it may have (ShaderTree.narrowNumbers).
	// Null once not wanted, which is asked before every program.
	List<ProjectDiagnostic> warnings(String sentence,
			OpenProject.Wanted wanted) {
		List<ProjectDiagnostic> found = new ArrayList<>();
		for (Program program : programs) {
			if (!wanted.wanted()) {
				return null;
			}
			for (ShaderTree.Unset global : program.tree.unsetGlobals()) {
				Place at = program.place(global.at(), global.at());
				if (at != null) {
					found.add(new ProjectDiagnostic(
							ProjectDiagnostic.Severity.WARNING,
							String.format(Locale.ROOT, sentence,
									global.name(), global.zero()),
							at.file(), at.line() + 1));
				}
			}
			// A vertex shader has all the bits.
			List<ShaderTree.Narrow> numbers = isVertex(program) ? List.of()
					: program.tree.narrowNumbers();
			boolean cured = !numbers.isEmpty() &&
					AddPrecision.takesInt(program.plan.lines());
			for (ShaderTree.Narrow number : numbers) {
				Place at = program.place(number.at(), number.at());
				if (at != null) {
					found.add(new ProjectDiagnostic(
							ProjectDiagnostic.Severity.WARNING,
							Said.of(Said.Kind.NARROW_HIGHP, number.name(),
									number.byHand() || !cured ? ""
											: program.plan.file().toString()),
							at.file(), at.line() + 1));
				}
			}
		}
		return ProjectDiagnostic.distinct(found);
	}

	/**
	 * A name of a file that nothing uses, where it is declared. What is from
	 * from to to of the file's text can be taken out, with its lines where
	 * nothing else is in them; from is -1 where the name cannot go.
	 */
	public record Unused(Place at, ShaderTree.Unused.Kind kind,
			boolean namesake, int from, int to) {
	}

	/**
	 * The names of file, which has text, that no program it starts
	 * uses (ShaderTree.unusedNames). None for a file that is included, as
	 * what it has is for others, or whose program lacks something.
	 */
	public List<Unused> unusedNames(ProjectPath file, Text text) {
		List<String> lines = new ArrayList<>();
		for (int i = 0; i < text.lineCount(); ++i) {
			lines.add(text.line(i));
		}
		PreprocessorScan scan = null;
		List<Unused> unused = null;
		for (int p = 0; p < programs.size(); ++p) {
			Program program = programs.get(p);
			boolean has = false;
			for (SourceLocation origin : program.compiled.sourceMap().lines()) {
				if (!origin.isGenerated() && origin.file().equals(file)) {
					if (origin.includedFrom() != null ||
							program.plan.lacks() != null) {
						return List.of();
					}
					has = true;
				}
			}
			if (!has) {
				continue;
			}
			List<Unused> found = new ArrayList<>();
			for (ShaderTree.Unused name : program.tree.unusedNames()) {
				Place at = program.place(name.start(), name.end());
				if (at == null || !at.file().equals(file)) {
					continue;
				}
				scan = scan != null ? scan : PreprocessorScan.scan(lines, file);
				if ((name.kind() == ShaderTree.Unused.Kind.UNIFORM ||
						name.kind() == ShaderTree.Unused.Kind.INPUT) &&
						inOtherStage(p, name.name()) ||
						isBelowPragma(scan, at.line())) {
					continue;
				}
				int[] goes = goes(program, name, scan, text, file);
				found.add(new Unused(at, name.kind(), name.namesake(), goes[0],
						goes[1]));
			}
			if (unused == null) {
				unused = found;
			} else {
				unused.retainAll(found);
			}
		}
		return unused != null ? unused : List.of();
	}

	// From where to where name can be taken out of text, or -1 and -1.
	private static int[] goes(Program program, ShaderTree.Unused name,
			PreprocessorScan scan, Text text, ProjectPath file) {
		int[] stays = {-1, -1};
		Place from = name.from() < 0 ? null
				: program.place(name.from(), name.from() + 1);
		Place to = from == null ? null
				: program.place(name.to() - 1, name.to());
		if (to == null || !from.file().equals(file) ||
				!to.file().equals(file)) {
			return stays;
		}
		boolean define = name.kind() == ShaderTree.Unused.Kind.DEFINE;
		int first = from.line();
		int last = to.line();
		for (PreprocessorScan.Directive directive : scan.directives()) {
			if (directive.line() <= last + 1 && directive.end() > first) {
				if (!define) {
					// An #if or an #include in it is more than the name.
					return stays;
				}
				first = directive.line() - 1;
				last = directive.end() - 1;
			}
		}
		// A backslash joins the lines around.
		if (first > 0 && text.line(first - 1).endsWith("\\") ||
				text.line(last).endsWith("\\")) {
			return stays;
		}
		String behind = scan.code().get(last).substring(define
				? scan.code().get(last).length() : to.end());
		if (!define && !(text.line(first).substring(0, from.start()).isBlank() &&
				behind.isBlank() && !scan.openComments().get(last))) {
			return new int[]{text.lineStart(first) + from.start(),
					text.lineStart(last) + to.end()};
		}
		// What is said of a function right above it goes with it, but not
		// what the file starts with.
		int top = first;
		while (name.kind() == ShaderTree.Unused.Kind.FUNCTION && top > 0 &&
				scan.code().get(top - 1).isBlank() &&
				!text.line(top - 1).isBlank()) {
			--top;
		}
		first = top > 0 && !scan.openComments().get(top - 1) ? top : first;
		if (first > 0 && scan.openComments().get(first - 1)) {
			return stays;
		}
		// One of two empty lines goes too.
		if (last + 2 < text.lineCount() && text.line(last + 1).isBlank() &&
				(first == 0 || text.line(first - 1).isBlank())) {
			++last;
		}
		return last + 1 < text.lineCount()
				? new int[]{text.lineStart(first), text.lineStart(last + 1)}
				: new int[]{Math.max(0, text.lineStart(first) - 1),
				text.length()};
	}

	// A uniform written in one of a pass's two shaders is that of both, and
	// a varying read in the one has to be written in the other.
	private boolean inOtherStage(int program, String name) {
		for (int[] stage : stages) {
			int other = stage[0] == program ? stage[1]
					: stage[1] == program ? stage[0] : -1;
			if (other >= 0 && Word.find(programs.get(other).compiled.text(),
					name, 0) >= 0) {
				return true;
			}
		}
		return false;
	}

	// Whether a #pragma is for the declaration whose name is in line, from
	// 0: an input has a pass drawn, a control of time sets the clock of all
	// passes, and without the declaration the line has none, or takes the
	// next one.
	private static boolean isBelowPragma(PreprocessorScan scan, int line) {
		for (int l = line; l-- > 0; ) {
			for (PreprocessorScan.Directive directive : scan.directives()) {
				if (directive.line() <= l + 1 && l < directive.end()) {
					return directive.kind() == PreprocessorScan.Kind.PRAGMA;
				}
			}
			String code = scan.code().get(l);
			if (code.indexOf(';') >= 0 || code.indexOf('{') >= 0 ||
					code.indexOf('}') >= 0) {
				return false;
			}
		}
		return false;
	}

	// Without the trees, so that what keeps it does not keep them.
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
	 * In order; none for a file that is included, as another shader may
	 * include it with other macros, or that is not compiled. A program the
	 * engine refuses before compiling, as GLSL ES 3.00 on OpenGL ES 2.0, was
	 * not compiled.
	 */
	@Override
	public List<Integer> off(ProjectPath file, int language) {
		Set<Integer> off = null;
		for (Program program : programs) {
			List<SourceLocation> origins = program.compiled.sourceMap().lines();
			boolean compiles = CompiledSource.compiles(
					program.compiled.version(), language);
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
	 * Where the trees place an error a driver reported, or what the engine
	 * showed wrong there: the first ERROR or MISSING node, the token before
	 * the MISSING ';', or from the first of the whole numbers to the last,
	 * of every program that compiles the line, if it is the same in all and
	 * written in file at or before the line; else null, as the driver may
	 * have refused what no tree can see. A program that compiles the line
	 * twice, as a file included twice, cannot tell which the driver meant.
	 */
	@Override
	public Place located(ProjectPath file, ProjectDiagnostic reported,
			int language) {
		int line = reported.line();
		List<Integer> numbers = reported.wholeNumberColumns();
		Place found = null;
		for (Program program : programs) {
			if (!CompiledSource.compiles(program.compiled.version(),
					language)) {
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
			int start = program.lineStarts[last];
			int[] error = reported.isMissingSemicolon() ? program.semicolon
					: numbers.isEmpty() ? program.error
					: new int[]{start + numbers.get(0),
							start + numbers.get(numbers.size() - 1) + 1};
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
				// A line that ends in what a compiler cannot read is compiled without
				// it.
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
	 * meanings: what the name at each place means, in order; null for one
	 * that tells nothing, as a word of #extension. renamed: the places a
	 * rename changes, by index; none where it is refused, and refused says
	 * why. files: those a rename changes, and that of the place asked.
	 */
	public record Uses(List<Definition> meanings, Set<Integer> renamed,
			Refusal refused, Set<ProjectPath> files) {
		Uses refuse(Refusal refusal) {
			return refused != null ? this
					: new Uses(meanings, Set.of(), refusal, files);
		}
	}

	// line is 0-based.
	public record Refusal(Refused why, ProjectPath file, int line) {
	}

	/**
	 * As {@link OneText#uses(List, OneText.Places, List, int, Set)} says it
	 * of the programs' texts. A place no program compiles is NOT_COMPILED;
	 * a name in a line the engine wrote is not written as one name.
	 */
	public static Uses uses(List<BuiltTrees> builds, List<Place> places,
			int anchor, Set<String> uniforms) {
		List<Program> trees = new ArrayList<>();
		Set<ProjectPath> compiled = new HashSet<>();
		List<OneText.Join<Place>> joined = new ArrayList<>();
		for (BuiltTrees build : builds) {
			build.join(places, joined);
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
		}, places, anchor, uniforms, joined);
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

	/**
	 * What is one name in two files, in joined: of a pass with a vertex
	 * shader, the in of its fragment shader and the out of the same name
	 * of its vertex shader, and a uniform declared in both; the word of
	 * output= among places and the out variable it names.
	 */
	private void join(List<Place> places, List<OneText.Join<Place>> joined) {
		for (int[] stage : stages) {
			Map<Place, Knowledge.Symbol> fragment =
					programs.get(stage[0]).declared();
			Map<Place, Knowledge.Symbol> vertex =
					programs.get(stage[1]).declared();
			for (Map.Entry<Place, Knowledge.Symbol> in : fragment.entrySet()) {
				Knowledge.Symbol a = in.getValue();
				boolean uniform = a.kind() == Knowledge.Kind.UNIFORM;
				if (!uniform && !qualified(a, "in")) {
					continue;
				}
				for (Map.Entry<Place, Knowledge.Symbol> out :
						vertex.entrySet()) {
					Knowledge.Symbol b = out.getValue();
					if (b.name().equals(a.name()) && (uniform
							? b.kind() == Knowledge.Kind.UNIFORM
							: qualified(b, "out"))) {
						joined.add(new OneText.Join<>(in.getKey(),
								out.getKey()));
					}
				}
			}
		}
		for (Place place : places) {
			ProjectPath source = outputOf(place);
			for (Program program : programs) {
				if (source == null || !program.plan.file().equals(
						ShaderLanguage.passFile(source))) {
					continue;
				}
				for (Map.Entry<Place, Knowledge.Symbol> out :
						program.declared().entrySet()) {
					if (out.getValue().name().equals(place.spelled()) &&
							qualified(out.getValue(), "out")) {
						joined.add(new OneText.Join<>(place, out.getKey()));
					}
				}
			}
		}
	}

	// The pass whose out variable the word at place names, when it is that
	// of the output= the input line of a program has: a program has the
	// line blank, and one in a comment not at all.
	private ProjectPath outputOf(Place place) {
		String code = place.code();
		int at = place.start() - 7;
		if (!code.startsWith("output=", at)) {
			return null;
		}
		SourceLocation line = new SourceLocation(place.file(),
				place.line() + 1, null);
		for (Program program : programs) {
			int n = program.plan.sourceMap().lines().indexOf(line);
			if (n < 0 || !program.plan.lines().get(n).isEmpty()) {
				continue;
			}
			for (PreprocessorScan.Directive pragma : PreprocessorScan.scan(
					List.of(code), place.file()).directives()) {
				// Without comments; the path stands before the options.
				String argument = pragma.argument();
				HostDirective.Input input = HostDirective.parse(argument,
						line).input();
				if (input != null && at == code.indexOf(argument) +
						argument.lastIndexOf("output=")) {
					return input.source();
				}
			}
		}
		return null;
	}

	// Whether the declaration of symbol has the qualifier word.
	private static boolean qualified(Knowledge.Symbol symbol, String word) {
		String detail = symbol.detail();
		int name = detail != null ? Word.find(detail, symbol.name(), 0) : -1;
		return name > 0 && Word.find(detail.substring(0, name), word, 0) >= 0;
	}

	// The text's length last.
	private static int[] lineStarts(String text) {
		int[] starts = new int[16];
		int lines = 1;
		Room room = new Room();
		for (int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', i + 1)) {
			if (lines + 1 >= starts.length) {
				starts = Arrays.copyOf(starts, lines * 2);
			}
			room.take(16);
			starts[lines++] = i + 1;
		}
		starts[lines] = text.length() + 1;
		return Arrays.copyOf(starts, lines + 1);
	}
}
