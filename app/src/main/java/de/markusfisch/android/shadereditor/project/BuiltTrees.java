package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.tree.ShaderTree;
import de.markusfisch.android.shadereditor.tree.ShaderTree.Meaning;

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
	/** What finds the off lines of one file for another text of it. */
	public interface Again {
		List<Integer> off(String text);

		/** Whether the other files still have the texts it reads. */
		default boolean holds() {
			return true;
		}
	}

	/**
	 * Where the trees of a build place an error its driver reported, or
	 * the ';' its engine showed missing; null for one of another build.
	 */
	public interface Located {
		Place at(ProjectDiagnostic error);
	}

	/**
	 * A name in a file: its 0-based line, where it starts and ends in
	 * it, and the line as it is written.
	 */
	public record Place(ProjectPath file, int line, int start, int end,
			String code) {
		String spelled() {
			return code.substring(start, end);
		}
	}

	/** Why a name has no place it is declared at. */
	public enum Why {
		/** No name is written there. */
		NO_NAME,
		/** The language or the app itself has the name. */
		LANGUAGE,
		/** No program compiles the place. */
		NOT_COMPILED,
		/** Nothing declares it. */
		NOT_DECLARED,
		/** The text has errors: its declaration may not have been read. */
		BROKEN,
		/** It is a member of a value whose type the text does not say. */
		UNKNOWN_TYPE,
		/** A shader of the database: the build changed its line before it. */
		CONVERTED,
		/** A file the program includes cannot be read: it may declare it. */
		UNREAD
	}

	/**
	 * What a name means.
	 *
	 * @param places where it is declared: one place, or several for a
	 *               name in a macro's text that means one thing here
	 *               and another there, or in programs that differ
	 * @param why    with no place: why; with places, a program where
	 *               it is compiled that cannot tell, as with BROKEN,
	 *               or says it is declared nowhere; else null
	 * @param guess  whether a conditional that could not be decided
	 *               has a part in the answer, so that a driver may
	 *               compile something else; or a macro on the way was
	 *               left as written for the budget
	 * @param orLanguage whether the name may as well be the language's:
	 *               a call of a function that has the name of one of its
	 *               own, or a name that is the language's in another
	 *               place where the text is compiled
	 * @param unread with why UNREAD, the file that cannot be read
	 */
	public record Definition(List<Place> places, Why why, boolean guess,
			boolean orLanguage, ProjectPath unread) {
		public Definition(List<Place> places, Why why, boolean guess,
				boolean orLanguage) {
			this(places, why, guess, orLanguage, null);
		}
	}

	// The compiled lines of a program that are surely not compiled, where
	// its first error is (ShaderTree.firstError), the token a ';' is
	// missing behind (ShaderTree.missingSemicolon), and what it declares,
	// read when first asked for.
	record Program(RenderPlan.Program plan, CompiledSource compiled,
			ShaderTree tree, int[] lineStarts, BitSet off, int[] error,
			int[] semicolon, AtomicReference<Map<Place, Knowledge.Symbol>> outline) {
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
		Place place(int start, int end) {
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

		// Adds what each place of word in its files means here; those
		// in lines the engine wrote under null.
		void index(String word, Map<Place, Told> index) {
			for (ShaderTree.Reference reference : tree.references(word)) {
				Place place = place(reference.start(), reference.end());
				Told told = index.get(place);
				if (told == null) {
					told = new Told();
					index.put(place, told);
				}
				if (reference.meaning() != null) {
					told.add(this, reference.meaning());
				}
			}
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
	 * Return what prepares again what preparation, the build of entry,
	 * prepared, from the files it read and the text it is given for path,
	 * and returns the lines of path that no program compiles on OpenGL
	 * ES glesVersion. It does a build's work but compiling, so it runs
	 * off the main thread. It keeps no trees from one call to the next.
	 */
	public static Again again(Preparation preparation, ProjectPath entry,
			Builtins builtins, ProjectPath path, int glesVersion) {
		Map<ProjectPath, ProjectFiles.Content> read = preparation.files();
		return text -> {
			ProjectFiles files = p -> p.equals(path)
					? new ProjectFiles.Content(
							text.getBytes(StandardCharsets.UTF_8), "edited")
					: read.get(p);
			List<RenderPlan.Program> programs = Preparation.prepare(files,
					entry, ProjectLimits.DEFAULT, builtins).offLinesOf(files,
					entry, ProjectLimits.DEFAULT, builtins);
			if (programs == null) {
				return List.of();
			}
			return of(programs, null).off(path, glesVersion);
		};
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

	/**
	 * Return what the name means that is written in a 0-based line of
	 * file at column.
	 */
	public Definition definition(ProjectPath file, int line, int column) {
		Told told = new Told();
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
				List<Meaning> meanings = program.tree.meanings(
						program.lineStarts[n] + at);
				if (meanings.isEmpty()) {
					told.why = worse(told.why, Why.NO_NAME);
				}
				for (Meaning meaning : meanings) {
					told.add(program, meaning);
				}
			}
		}
		return told.definition();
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

	/** See {@link Refusal}. */
	public enum Refused {
		/** The name asked is not compiled. */
		NOT_COMPILED,
		/** It may be the language's: a call of a built-in's name. */
		BUILT_IN,
		/** What it means cannot be told exactly: a guess, errors. */
		UNTOLD,
		/**
		 * It is not written as one name there: a line continuation
		 * splits it, a macro pastes it, or the engine wrote it.
		 */
		UNWRITTEN,
		/** A declaration is global and has the name of an app uniform. */
		APP_UNIFORM,
		/** A shader that compiles a file of it cannot be put together. */
		UNREAD
	}

	/**
	 * Return what the names written at places mean in the programs of
	 * builds, read in one pass over each program for each word the
	 * places spell, and what a rename of the name at places[anchor]
	 * changes. A place no program compiles is NOT_COMPILED; one in a
	 * file a program compiles where it reads no name as the place has
	 * it is NO_NAME, as in a comment.
	 *
	 * The rename is a class of declarations: those the name at anchor
	 * means, and every one a name means together with one of them, as
	 * a name in a macro's text that means two, or a place that means
	 * one thing in one program and another in another. It changes
	 * every place where a program compiles a name that means one of
	 * them, and the declarations. It changes none if one of those is
	 * not one of places, or not written there as one name; if one may
	 * mean something else as well, or cannot be told; if a name of the
	 * word anywhere is a guess, as in an arm an #if the device decides
	 * may compile; or if the name is one of uniforms, the app's, and a
	 * declaration is global.
	 */
	public static Uses uses(List<BuiltTrees> builds, List<Place> places,
			int anchor, Set<String> uniforms) {
		Map<String, Map<Place, Told>> index = new HashMap<>();
		Set<ProjectPath> compiled = new HashSet<>();
		for (Place place : places) {
			index.put(place.spelled(), new LinkedHashMap<>());
		}
		for (BuiltTrees build : builds) {
			for (Program program : build.programs) {
				for (SourceLocation origin : program.compiled.sourceMap().lines()) {
					compiled.add(origin.isGenerated() ? null : origin.file());
				}
				for (Map.Entry<String, Map<Place, Told>> word : index.entrySet()) {
					program.index(word.getKey(), word.getValue());
				}
			}
		}
		List<Definition> meanings = new ArrayList<>();
		Map<Place, Integer> rows = new HashMap<>();
		for (Place place : places) {
			Told told = index.get(place.spelled()).get(place);
			rows.put(place, meanings.size());
			meanings.add(told != null ? told.any ? told.definition() : null
					: new Definition(
					List.of(), compiled.contains(place.file) ? Why.NO_NAME
					: Why.NOT_COMPILED, false, false));
		}
		if (anchor < 0) {
			return new Uses(meanings, Set.of(), null, Set.of());
		}
		Place asked = places.get(anchor);
		Definition at = meanings.get(anchor);
		Refusal refused = at == null || at.guess || at.orLanguage ||
				(at.why != null && at.why != Why.NOT_COMPILED)
				? refusal(asked, at) : at.why != null ? new Refusal(
				Refused.NOT_COMPILED, asked.file, asked.line) : null;
		// The declarations meant together, by the one that stands for
		// them all.
		Map<Place, Place> up = new HashMap<>();
		Map<Place, Told> told = index.get(asked.spelled());
		for (Told one : told.values()) {
			for (Place declared : one.places) {
				Place a = root(up, one.places.iterator().next());
				Place b = root(up, declared);
				if (!a.equals(b)) {
					up.put(a, b);
				}
			}
		}
		Place root = at == null || at.places.isEmpty() ? null
				: root(up, at.places.get(0));
		Set<Integer> renamed = new TreeSet<>();
		Set<ProjectPath> files = new HashSet<>(Set.of(asked.file));
		// A declaration is a reference of the word too, that means it.
		for (Map.Entry<Place, Told> one : told.entrySet()) {
			Place place = one.getKey() != null ? one.getKey() : asked;
			Told t = one.getValue();
			if (refused == null && t.guess) {
				refused = new Refusal(Refused.UNTOLD, place.file, place.line);
			}
			if (root == null || t.places.isEmpty() ||
					!root(up, t.places.iterator().next()).equals(root)) {
				continue;
			}
			files.add(place.file);
			Integer row = one.getKey() == null ? null : rows.get(place);
			Definition d = t.definition();
			if (refused == null && (row == null || d.why != null || d.orLanguage)) {
				refused = row == null ? new Refusal(Refused.UNWRITTEN,
						place.file, place.line) : refusal(place, d);
			} else if (refused == null && !t.globals.isEmpty() &&
					uniforms.contains(asked.spelled())) {
				Place global = t.globals.iterator().next();
				refused = new Refusal(Refused.APP_UNIFORM, global.file,
						global.line);
			}
			if (row != null) {
				renamed.add(row);
			}
		}
		return new Uses(meanings, refused == null ? renamed : Set.of(),
				refused, files);
	}

	// Why a rename of what d says a name at place means changes nothing.
	private static Refusal refusal(Place place, Definition d) {
		return new Refusal(d != null && !d.guess && (d.orLanguage ||
				d.why == Why.LANGUAGE) ? Refused.BUILT_IN : Refused.UNTOLD,
				place.file, place.line);
	}

	// The declaration that stands for those meant together with place.
	private static Place root(Map<Place, Place> up, Place place) {
		Place root = place;
		for (Place next; (next = up.get(root)) != null; ) {
			root = next;
		}
		for (Place next; (next = up.get(place)) != null; place = next) {
			up.put(place, root);
		}
		return root;
	}

	// What the meanings of a name add up to, in every program and at
	// every place it is compiled.
	private static final class Told {
		final Set<Place> places = new LinkedHashSet<>();
		// Those of places that are global variables.
		final Set<Place> globals = new HashSet<>();
		Why why = Why.NOT_COMPILED;
		boolean guess;
		boolean orLanguage;
		boolean language;
		boolean any;
		ProjectPath unread;

		void add(Program program, Meaning meaning) {
			any = true;
			guess |= meaning.guess();
			orLanguage |= meaning.orLanguage();
			Why reason = switch (meaning.kind()) {
				case DECLARED, MACRO -> {
					Place place = program.place(meaning.start(), meaning.end());
					if (place != null) {
						places.add(place);
						if (meaning.global()) {
							globals.add(place);
						}
					}
					yield place == null ? Why.LANGUAGE : null;
				}
				case LANGUAGE -> Why.LANGUAGE;
				// Of a program that is not whole, read while the shader
				// cannot be put together, it may be in what it lacks.
				case NOT_DECLARED -> {
					ProjectPath lacks = program.plan.lacks();
					yield lacks != null && !lacks.equals(program.plan.file())
							? unread(lacks)
							: lacks != null || program.tree.isBroken()
							? Why.BROKEN : Why.NOT_DECLARED;
				}
				case NOT_READ, DECLARED_TWICE -> Why.BROKEN;
				case UNKNOWN_TYPE -> Why.UNKNOWN_TYPE;
				default -> Why.NOT_COMPILED;
			};
			why = worse(why, reason);
			language |= reason == Why.LANGUAGE;
		}

		Why unread(ProjectPath file) {
			unread = unread == null ? file : unread;
			return Why.UNREAD;
		}

		Definition definition() {
			Why told = places.isEmpty() ||
					worse(why, Why.LANGUAGE) != Why.LANGUAGE ? why : null;
			return new Definition(new ArrayList<>(places), told, guess,
					orLanguage || (language && !places.isEmpty()),
					told == Why.UNREAD ? unread : null);
		}
	}

	/**
	 * Return what the name written in a 0-based line of written, the
	 * lines of a shader of the database, at column means in the build
	 * of conversion, its conversion: the lines go through its line map
	 * both ways. CONVERTED where the conversion changed the line before
	 * column, or did not keep it.
	 */
	public Definition definition(LegacyShaderConverter.Result conversion,
			List<String> written, int line, int column) {
		List<Integer> lines = conversion.lines();
		List<String> converted = SourceText.lines(conversion.shader());
		for (int n = 0; n < lines.size(); ++n) {
			if (lines.get(n) != line + 1 || !converted.get(n)
					.regionMatches(0, written.get(line), 0, column)) {
				continue;
			}
			Definition asked = definition(LegacyShaderConverter.SHADER, n, column);
			List<Place> places = new ArrayList<>();
			for (Place place : asked.places) {
				int to = place.file().equals(LegacyShaderConverter.SHADER)
						? conversion.originalLine(place.line() + 1) : 0;
				if (to > 0) {
					// Where the name is in the line as written: as in the
					// build where the text before it is the same, else
					// counted from the end; else nowhere.
					String in = written.get(to - 1);
					String built = converted.get(place.line());
					int start = built.regionMatches(0, in, 0, place.start())
							? place.start() : in.endsWith(built.substring(place.start()))
							? in.length() - built.length() + place.start() : in.length();
					places.add(new Place(place.file(), to - 1, start,
							start + place.end() - place.start(), in));
				}
			}
			// Declared only where the conversion wrote: the app has it.
			return new Definition(places, places.isEmpty() &&
					!asked.places.isEmpty() ? Why.LANGUAGE : asked.why,
					asked.guess, asked.orLanguage);
		}
		return new Definition(List.of(), Why.CONVERTED, false, false);
	}

	// Of two reasons, the one to tell: what cannot be told comes before
	// what is surely so.
	private static Why worse(Why a, Why b) {
		List<Why> order = List.of(Why.NOT_COMPILED, Why.NO_NAME, Why.LANGUAGE,
				Why.NOT_DECLARED, Why.UNKNOWN_TYPE, Why.BROKEN, Why.UNREAD);
		return a == null ? b : b == null ? a
				: order.indexOf(a) >= order.indexOf(b) ? a : b;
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
