package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter;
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
public final class BuiltTrees {
	/** What finds the off lines of one file for another text of it. */
	public interface Again {
		List<Integer> off(String text);

		/** Whether the other files still have the texts it reads. */
		default boolean holds() {
			return true;
		}
	}

	/**
	 * A name in a file: its 0-based line, where it starts and ends in
	 * it, and the line as it is written.
	 */
	public record Place(ProjectPath file, int line, int start, int end,
			String code) {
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
		CONVERTED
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
	 */
	public record Definition(List<Place> places, Why why, boolean guess,
			boolean orLanguage) {
	}

	// The compiled lines of a program that are surely not compiled.
	private record Program(RenderPlan.Program plan, CompiledSource compiled,
			ShaderTree tree, int[] lineStarts, BitSet off) {
		// Compiled line n as it is written in its file. The engine's
		// own lines stand behind the head.
		String written(int n) {
			int generated = compiled.sourceMap().lines().size() -
					plan.lines().size();
			return plan.lines().get(n < plan.head() ? n : n - generated);
		}
	}

	private final List<Program> programs = new ArrayList<>();

	private BuiltTrees() {
	}

	/**
	 * Read the programs of plan. before, if not null, are the trees of
	 * an earlier build: what an edit did not reach is taken from them.
	 * Trees that are read again from others are used by one thread at
	 * a time.
	 */
	public static BuiltTrees of(RenderPlan plan, BuiltTrees before) {
		BuiltTrees built = new BuiltTrees();
		for (RenderPlan.Program program : plan.programs()) {
			Program old = null;
			for (int i = 0; before != null && i < before.programs.size(); ++i) {
				Program was = before.programs.get(i);
				old = was.plan.file().equals(program.file()) ? was : old;
			}
			if (old != null && old.plan.equals(program)) {
				// Nothing of it changed.
				built.programs.add(old);
				continue;
			}
			CompiledSource compiled = CompiledSource.of(program.lines(),
					program.head(), program.sourceMap());
			String text = compiled.text();
			// A text that did not change keeps its tree as it is.
			boolean same = old != null && old.compiled.text().equals(text);
			ShaderTree tree = same ? old.tree : old == null
					? ShaderTree.read(text) : old.tree.edit(text);
			built.programs.add(new Program(program, compiled, tree,
					same ? old.lineStarts : lineStarts(text),
					same ? old.off : tree.offLines()));
		}
		return built;
	}

	/**
	 * Return what prepares again what preparation, the build of entry,
	 * prepared, from the files it read and the text it is given for path,
	 * and returns the lines of path that no program compiles on OpenGL
	 * ES glesVersion. It does a build's work but compiling, so it runs
	 * off the main thread, on one thread at a time: it reads the trees
	 * again from those it read last.
	 */
	public static Again again(Preparation preparation, ProjectPath entry,
			Builtins builtins, ProjectPath path, int glesVersion) {
		Map<ProjectPath, ProjectFiles.Content> read = preparation.files();
		BuiltTrees[] last = {null};
		return text -> {
			ProjectFiles files = p -> p.equals(path)
					? new ProjectFiles.Content(
							text.getBytes(StandardCharsets.UTF_8), "edited")
					: read.get(p);
			RenderPlan plan = Preparation.prepare(files, entry,
					ProjectLimits.DEFAULT, builtins).plan();
			if (plan == null) {
				return List.of();
			}
			last[0] = of(plan, last[0]);
			return last[0].off(path, glesVersion);
		};
	}

	/**
	 * Return the 0-based lines of file that no program compiles on OpenGL
	 * ES glesVersion, in order; none for a file that is included, as
	 * another shader may include it with other macros, or that is not
	 * compiled. A program the engine refuses before compiling it, as one
	 * of GLSL ES 3.00 on OpenGL ES 2.0, was not compiled.
	 */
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
	 * Return what the name means that is written in a 0-based line of
	 * file at column.
	 */
	public Definition definition(ProjectPath file, int line, int column) {
		return definition(file, line, column, null);
	}

	/**
	 * Return what the name written at a place means, as at its start:
	 * only where a program has the place's line as its code is and
	 * reads one name from start to end there, else NO_NAME.
	 */
	public Definition definition(Place name) {
		return definition(name.file, name.line, name.start, name);
	}

	/**
	 * Return which of places a rename of the name at places[asked]
	 * changes, by index; meanings are what the places mean, null for
	 * nothing known. Those are the places that mean what it means
	 * there, and with them those that mean a declaration one of them
	 * means, as a name in a macro's text that means two. None where it
	 * cannot be told exactly: the name at asked, or at one of those,
	 * may mean something else as well, being maybe the language's, or
	 * what a program cannot tell; a place is a guess, as in an arm an
	 * #if the device decides may compile; or a declaration is written
	 * at none of places, so that a rename cannot reach it. Then doubt
	 * is the place that says why, else -1.
	 */
	public static Together together(List<Place> places,
			List<Definition> meanings, int asked) {
		Set<Integer> together = new TreeSet<>();
		if (asked < 0 || !exact(meanings.get(asked))) {
			return new Together(together, asked);
		}
		for (int i = 0; i < places.size(); ++i) {
			if (meanings.get(i) != null && meanings.get(i).guess) {
				return new Together(together, i);
			}
		}
		Set<Place> declared = new HashSet<>(meanings.get(asked).places);
		for (boolean grew = true; grew; ) {
			grew = false;
			for (int i = 0; i < places.size(); ++i) {
				Definition meaning = meanings.get(i);
				if (meaning == null || together.contains(i) ||
						Collections.disjoint(meaning.places, declared)) {
					continue;
				} else if (!exact(meaning)) {
					return new Together(Set.of(), i);
				}
				together.add(i);
				grew |= declared.addAll(meaning.places);
			}
		}
		for (int i : together) {
			declared.remove(places.get(i));
		}
		return declared.isEmpty() ? new Together(together, -1)
				: new Together(Set.of(), asked);
	}

	/** What a rename changes, see {@link #together}. */
	public record Together(Set<Integer> places, int doubt) {
	}

	private static boolean exact(Definition meaning) {
		return meaning != null && meaning.why == null && !meaning.guess &&
				!meaning.orLanguage;
	}

	private Definition definition(ProjectPath file, int line, int column,
			Place name) {
		Set<Place> places = new LinkedHashSet<>();
		Why why = Why.NOT_COMPILED;
		boolean guess = false;
		boolean orLanguage = false;
		boolean language = false;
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
				int offset = program.lineStarts[n] + at;
				String written = program.written(n);
				if (name != null && (!written.equals(name.code) ||
						program.tree.nameEnd(offset) != program.lineStarts[n] +
								written.codePointCount(0, name.end))) {
					why = worse(why, Why.NO_NAME);
					continue;
				}
				List<Meaning> meanings = program.tree.meanings(offset);
				if (meanings.isEmpty()) {
					why = worse(why, Why.NO_NAME);
				}
				for (Meaning meaning : meanings) {
					guess |= meaning.guess;
					orLanguage |= meaning.orLanguage;
					Why reason = switch (meaning.kind) {
						case DECLARED, MACRO -> place(program, meaning, places);
						case LANGUAGE -> Why.LANGUAGE;
						case NOT_DECLARED -> program.tree.isBroken()
								? Why.BROKEN : Why.NOT_DECLARED;
						case NOT_READ, DECLARED_TWICE -> Why.BROKEN;
						case UNKNOWN_TYPE -> Why.UNKNOWN_TYPE;
						default -> Why.NOT_COMPILED;
					};
					why = worse(why, reason);
					language |= reason == Why.LANGUAGE;
				}
			}
		}
		return new Definition(new ArrayList<>(places), places.isEmpty() ||
				worse(why, Why.LANGUAGE) != Why.LANGUAGE ? why : null, guess,
				orLanguage || (language && !places.isEmpty()));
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
			return new Definition(places, places.isEmpty() && asked.why == null
					? Why.LANGUAGE : asked.why, asked.guess, asked.orLanguage);
		}
		return new Definition(List.of(), Why.CONVERTED, false, false);
	}

	// Of two reasons, the one to tell: what cannot be told comes before
	// what is surely so.
	private static Why worse(Why a, Why b) {
		List<Why> order = List.of(Why.NOT_COMPILED, Why.NO_NAME, Why.LANGUAGE,
				Why.NOT_DECLARED, Why.UNKNOWN_TYPE, Why.BROKEN);
		return a == null ? b : b == null ? a
				: order.indexOf(a) >= order.indexOf(b) ? a : b;
	}

	// Adds the place of a declaration, unless it is in a line the
	// engine wrote: then the app has the name.
	private static Why place(Program program, Meaning meaning,
			Set<Place> places) {
		int n = Arrays.binarySearch(program.lineStarts, meaning.start);
		n = n >= 0 ? n : -n - 2;
		SourceLocation origin = program.compiled.sourceMap().lines().get(n);
		if (origin.isGenerated()) {
			return Why.LANGUAGE;
		}
		// Of a name that goes on in the next line behind a backslash,
		// the part in its first line.
		int cut = program.compiled.text().substring(meaning.start, meaning.end)
				.indexOf("\\\n");
		int end = cut < 0 ? meaning.end : meaning.start + cut;
		String written = program.written(n);
		places.add(new Place(origin.file(), origin.line() - 1,
				written.offsetByCodePoints(0, meaning.start - program.lineStarts[n]),
				written.offsetByCodePoints(0, end - program.lineStarts[n]),
				written));
		return null;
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
