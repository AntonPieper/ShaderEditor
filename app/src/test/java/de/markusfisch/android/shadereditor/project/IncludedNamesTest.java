package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge.Symbol;
import de.markusfisch.android.shadereditor.syntax.Syntax.Names;

public class IncludedNamesTest {
	private static final String NOISE =
			"// A number in 0..1 for each p.\n" +
					"float hash(vec2 p) { return fract(p.x); }\n" +
					"#define OCTAVES 4\n";
	private static final String SHAPES =
			"#include \"noise.glsl\"\n" +
					"float disc(vec2 p) { return hash(p); }\n" +
					"float disc(vec2 p, float r) { return time; }\n";
	private static final String MAIN =
			"// The shapes.\n" +
					"#include \"lib/shapes.glsl\"\n" +
					"#pragma se input \"blur.frag\"\n" +
					"uniform sampler2D blur;\n" +
					"uniform float time; // seconds since load\n" +
					"void main() { disc(vec2(0.0)); }\n";
	private static final String BLUR =
			"#include \"lib/noise.glsl\"\n" +
					"float disc(vec3 own) { return 1.0; }\n" +
					"void main() {}\n";

	private static MemoryProjectFiles project() {
		return new MemoryProjectFiles()
				.put("main.frag", MAIN)
				.put("lib/shapes.glsl", SHAPES)
				.put("lib/noise.glsl", NOISE)
				.put("blur.frag", BLUR);
	}

	@Test
	public void aFileSeesWhatItsIncludesDeclare() {
		MemoryProjectFiles files = project();
		// Directly and through other includes, each name once, sorted.
		assertEquals(List.of("OCTAVES", "disc", "hash"),
				read(files, "main.frag", "main.frag").names(path("main.frag")));
		assertEquals(List.of("OCTAVES", "hash"), read(files, "main.frag",
				"lib/shapes.glsl").names(path("lib/shapes.glsl")));
		assertEquals(List.of(), read(files, "main.frag", "lib/noise.glsl")
				.names(path("lib/noise.glsl")));
		// An input is another program: nothing of it is seen.
		assertEquals(List.of("OCTAVES", "hash"), read(files, "main.frag",
				"blur.frag").names(path("blur.frag")));
		IncludedNames main = read(files, "main.frag", "main.frag");
		// The same list every time, so a keypress makes none; another
		// file than the one read sees nothing.
		assertSame(main.names(path("main.frag")), main.names(path("main.frag")));
		assertEquals(List.of(), main.names(path("lib/shapes.glsl")));
	}

	@Test
	public void aFileTellsTheFirstParagraphOfItsComment() {
		MemoryProjectFiles files = project()
				.put("lib/noise.glsl", "\n// Random numbers\n" +
						"// and noise.\n//\n// MIT licence.\n" + NOISE)
				.put("lib/shapes.glsl", "/*\n * Shapes.\n *\n * More.\n */\n" +
						SHAPES);
		IncludedNames main = read(files, "main.frag", "main.frag");
		assertEquals("Random numbers and noise.",
				main.header(path("lib/noise.glsl")));
		assertEquals("Shapes.", main.header(path("lib/shapes.glsl")));
		assertEquals("The shapes.", main.header(path("main.frag")));
		// Code first: the comments below belong to what they stand above.
		assertNull(read(project(), "main.frag", "main.frag")
				.header(path("lib/shapes.glsl")));
		assertNull(main.header(path("lib/none.glsl")));
		files.put("lib/noise.glsl", "/* Never closed.\n" + NOISE);
		files.put("lib/shapes.glsl", "/**/ float one() { return 1.0; }\n");
		main = read(files, "main.frag", "main.frag");
		assertNull(main.header(path("lib/shapes.glsl")));
	}

	@Test
	public void aWordIsFoundWithItsFileItsTextAndItsComment() {
		IncludedNames main = read(project(), "main.frag", "main.frag");
		List<Symbol> hash = main.find(path("main.frag"), "hash");
		assertEquals(1, hash.size());
		assertEquals("lib/noise.glsl", hash.get(0).file());
		assertEquals("float hash(vec2 p)", hash.get(0).detail());
		assertEquals("A number in 0..1 for each p.",
				hash.get(0).documentation());
		// Its line in its own file, from 0.
		assertEquals(1, main.line(hash.get(0)));
		assertEquals(2, main.line(main.find(path("main.frag"),
				"OCTAVES").get(0)));
		// A function with every form.
		assertEquals(List.of("float disc(vec2 p)",
				"float disc(vec2 p, float r)"), details(main.find(
				path("main.frag"), "disc")));
		assertEquals(List.of("#define OCTAVES 4"), details(main.find(
				path("main.frag"), "OCTAVES")));
		assertEquals(List.of(), main.find(path("main.frag"), "main"));
		assertEquals(List.of(), main.find(path("main.frag"), "own"));
		// Go to's list: every declaration of the files included, by file
		// in the order the program has them.
		assertEquals(List.of("hash", "OCTAVES", "disc", "disc"),
				names(main.declarations(path("main.frag"))));
		assertEquals(List.of("hash", "OCTAVES"),
				names(main.declared(path("lib/noise.glsl"))));
	}

	// A comment of the file that includes, right above the line that
	// includes, is not the included file's.
	@Test
	public void aCommentDoesNotCrossFromTheFileThatIncludes() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "// About lib.\n#include \"lib.glsl\"\n" +
						"void main() {}\n")
				.put("lib.glsl", "float noise(float x) { return x; }\n" +
						"// Größe in °.\nfloat size;\n");
		IncludedNames main = read(files, "main.frag", "main.frag");
		assertEquals(null, main.find(path("main.frag"), "noise").get(0)
				.documentation());
		// Written as it is, though the compiler gets spaces.
		assertEquals("Größe in °.", main.find(path("main.frag"),
				"size").get(0).documentation());
	}

	// Without a #version of its own, what only GLSL ES 3.00 has is no
	// error in a file a 3.00 shader includes.
	@Test
	public void anIncludedFileIsReadInTheVersionOfItsShader() {
		String pick = "float pick(int i) {\n\tswitch (i) {\n\tcase 0:\n" +
				"\t\treturn 1.0;\n\t}\n\treturn 0.0;\n}\n";
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("new.frag", "#version 300 es\n#include \"lib.glsl\"\n" +
						"void main() {}\n")
				.put("old.frag", "#include \"lib.glsl\"\nvoid main() {}\n")
				.put("lib.glsl", "#include \"pick.glsl\"\n")
				.put("pick.glsl", pick);
		IncludedNames names = read(files, "new.frag", "pick.glsl");
		int version = names.version(path("pick.glsl"));
		assertEquals(300, version);
		assertEquals(null, GlslSyntax.tree(GlslSyntax.INSTANCE.names(pick,
				Names.NONE, version)).firstError());
		assertEquals(100, read(files, "old.frag", "pick.glsl")
				.version(path("pick.glsl")));
		// Nothing includes what runs, and only the file read is told of.
		assertEquals(100, read(files, "new.frag", "new.frag")
				.version(path("new.frag")));
		// Known of the other files read before one of them is opened, so
		// that it is not read as GLSL ES 1.00 first.
		assertEquals(300, read(files, "new.frag", "new.frag")
				.version(path("pick.glsl")));
	}

	// Behind a ".", a field of a struct another file declares, by the type
	// of the value, as completion offers it; never a global of that name.
	@Test
	public void aFieldOfAStructOfAnIncludedFileIsFound() {
		String main = "#include \"cell.glsl\"\n" +
				"void main() {\n\tCell c;\n\tc.id = next(c) . heat + c.none;\n}\n" +
				"// The end.\nCell last() { Cell d; return d; }\n";
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", main)
				.put("cell.glsl", "struct Cell {\n\tint id;\n\tfloat heat;\n" +
						"};\nCell next(Cell c) { return c; }\nfloat none;\n");
		IncludedNames names = read(files, "main.frag", "main.frag");
		Knowledge.Scope scope = new Knowledge.Scope() {
			@Override
			public List<String> names() {
				return names.names(path("main.frag"));
			}

			@Override
			public List<Symbol> find(CharSequence word) {
				return names.find(path("main.frag"), word);
			}

			@Override
			public int line(Symbol symbol) {
				return names.line(symbol);
			}
		};
		Names reading = GlslSyntax.INSTANCE.names(main, Names.NONE);
		Symbol id = GlslSyntax.field(reading, main.indexOf("id ="), "id",
				scope).get(0);
		assertEquals(Knowledge.Kind.FIELD, id.kind());
		assertEquals("int id", id.detail());
		assertEquals("cell.glsl", id.file());
		assertEquals("float heat", GlslSyntax.field(reading,
				main.indexOf("heat"), "heat", scope).get(0).detail());
		assertEquals(List.of(), GlslSyntax.field(reading,
				main.indexOf("none"), "none", scope));
		assertEquals(null, GlslSyntax.field(reading, main.indexOf("next"),
				"next", scope));
		// The "." of a comment makes no member of the word below it.
		assertEquals(null, GlslSyntax.field(reading, main.indexOf("Cell last"),
				"Cell", scope));
	}

	// A library that uses what its includer declares.
	@Test
	public void anIncludedFileFindsWhatAFileThatIncludesItSees() {
		IncludedNames shapes = read(project(), "main.frag", "lib/shapes.glsl");
		List<Symbol> time = shapes.find(path("lib/shapes.glsl"), "time");
		assertEquals("main.frag", time.get(0).file());
		assertEquals("uniform float time", time.get(0).detail());
		assertEquals("seconds since load", time.get(0).documentation());
		// What its own includes declare comes first.
		assertEquals("lib/noise.glsl", shapes.find(
				path("lib/shapes.glsl"), "hash").get(0).file());
		// Completion offers what is declared before its #include, here
		// nothing: time is declared after it.
		assertEquals(List.of("OCTAVES", "hash"),
				shapes.names(path("lib/shapes.glsl")));
		// The file that runs is included by nothing.
		assertEquals(List.of(), read(project(), "main.frag", "main.frag")
				.find(path("main.frag"), "blur"));
	}

	// main.frag includes noise.glsl, then use.glsl: use.glsl completes
	// what the compiler has read before its #include, of the includer
	// and of the files included earlier; not what comes after it, nor
	// what an arm that is off declares.
	@Test
	public void aFileCompletesWhatItsIncluderDeclaresBeforeIt() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#define FINE\nuniform float time;\n" +
						"#include \"noise.glsl\"\n#include \"use.glsl\"\n" +
						"float after;\nvoid main() {}\n")
				.put("noise.glsl", "#ifdef FINE\nfloat fineStep(float x) " +
						"{ return x; }\n#else\nfloat coarse;\n#endif\n")
				.put("use.glsl", "#include \"own.glsl\"\n" +
						"float use() { return fineStep(time); }\n")
				.put("own.glsl", "float own;\n");
		IncludedNames use = read(files, "main.frag", "use.glsl");
		assertEquals(List.of("FINE", "fineStep", "own", "time"),
				use.names(path("use.glsl")));
		// Nothing is before noise.glsl but the includer's lines.
		assertEquals(List.of("FINE", "time"), read(files, "main.frag",
				"noise.glsl").names(path("noise.glsl")));

		// Included twice: what is before any of the two, each once.
		files.put("main.frag", "#include \"use.glsl\"\nfloat mid;\n" +
				"#include \"use.glsl\"\nfloat after;\nvoid main() {}\n");
		assertEquals(List.of("mid", "own"), read(files, "main.frag",
				"use.glsl").names(path("use.glsl")));
	}

	@Test
	public void filesThatIncludeEachOtherEnd() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("a.glsl", "#include \"b.glsl\"\nfloat a;\n")
				.put("b.glsl", "#include \"a.glsl\"\n#include \"b.glsl\"\n" +
						"#include \"../outside.glsl\"\nfloat b;\n");
		assertEquals(List.of("b"), read(files, "a.glsl", "a.glsl")
				.names(path("a.glsl")));
		assertEquals(List.of("a"), read(files, "b.glsl", "b.glsl")
				.names(path("b.glsl")));
	}

	// The macros the file that includes defined before decide the
	// arms of the included file: what is not compiled is not offered.
	@Test
	public void anIncludeIsReadWithTheMacrosOfTheFileThatIncludesIt() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#define USE_NOISE\n#include \"lib.glsl\"\n" +
						"void main() { gl_FragColor = vec4(noise(1.)); }\n")
				.put("lib.glsl", "#ifdef USE_NOISE\nfloat noise(float x) " +
						"{ return x; }\n#endif\nfloat always(float x) " +
						"{ return x; }\n");
		IncludedNames main = read(files, "main.frag", "main.frag");
		assertEquals(List.of("always", "noise"), main.names(path("main.frag")));
		assertEquals(1, main.find(path("main.frag"), "noise").size());

		files.put("main.frag", "#define QUALITY 2\n#include \"lib.glsl\"\n" +
				"void main() { gl_FragColor = vec4(hq(1.)); }\n");
		files.put("lib.glsl", "#if QUALITY > 1\nfloat hq(float x) " +
				"{ return x; }\n#else\nfloat lq(float x) { return x; }\n" +
				"#endif\n");
		main = read(files, "main.frag", "main.frag");
		assertEquals(List.of("hq"), main.names(path("main.frag")));
		assertEquals(List.of(), main.find(path("main.frag"), "lq"));
		assertEquals(1, main.line(main.find(path("main.frag"), "hq").get(0)));
	}

	// A file included twice with other macros declares what each
	// compiles; a pass that includes it otherwise is another program,
	// which the file that runs does not see.
	@Test
	public void whatAnyReadingCompilesCounts() {
		String lib = "#if QUALITY > 1\nfloat hq;\n#else\nfloat lq;\n#endif\n";
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#define QUALITY 2\n#include \"lib.glsl\"\n" +
						"#pragma se input \"low.frag\"\nuniform sampler2D low;\n" +
						"void main() {}\n")
				.put("low.frag", "#define QUALITY 0\n#include \"lib.glsl\"\n" +
						"void main() {}\n")
				.put("lib.glsl", lib);
		assertEquals(List.of("hq"), read(files, "main.frag", "main.frag")
				.names(path("main.frag")));
		assertEquals(List.of("lq"), read(files, "main.frag", "low.frag")
				.names(path("low.frag")));
		assertEquals(List.of("hq", "lq"), names(read(files, "main.frag",
				"lib.glsl").declared(path("lib.glsl"))));

		files.put("main.frag", "#define QUALITY 2\n#include \"lib.glsl\"\n" +
				"#undef QUALITY\n#include \"lib.glsl\"\nvoid main() {}\n");
		assertEquals(List.of("hq", "lq"), read(files, "main.frag",
				"main.frag").names(path("main.frag")));
	}

	// What cannot run is read all the same: a line that names a file
	// that is not there, or not yet.
	@Test
	public void whatCannotRunIsReadAllTheSame() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#include \"lib.glsl\"\n#include \"li\n" +
						"#include \"gone.glsl\"\nvoid main() { x }\n")
				.put("lib.glsl", "float noise(float x) { return x; }\n");
		assertEquals(null, Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan());
		assertEquals(List.of("noise"), read(files, "main.frag", "main.frag")
				.names(path("main.frag")));
	}

	// A function half typed in an include costs what the parser cannot
	// read around it: the names before and after it stay.
	@Test
	public void aFunctionHalfTypedInAnIncludeKeepsTheOthers() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#include \"lib.glsl\"\nvoid main() {}\n")
				.put("lib.glsl", "float before(float x) { return x; }\n" +
						"vec3 half(vec3 p) {\n\tfloat d = length(p\n" +
						"float after(float y) { return y; }\n" +
						"uniform float last;\n");
		assertEquals(List.of("after", "before", "half", "last"),
				read(files, "main.frag", "main.frag").names(path("main.frag")));
	}

	// The file that runs reads the files of what runs; another file
	// shown on its own is read on its own.
	@Test
	public void aFileThatWhatRunsDoesNotCompileIsReadOnItsOwn() {
		MemoryProjectFiles files = project()
				.put("other.glsl", "#include \"lib/noise.glsl\"\n" +
						"float other;\n");
		assertEquals(List.of("OCTAVES", "hash"), read(files, "other.glsl",
				"other.glsl").names(path("other.glsl")));
	}

	// Read again from the trees before, what changed only where the
	// compiled text does not show is read as it is now: a renamed
	// include named by its new name, a comment in other letters, a line
	// moved into the include right where it is included.
	@Test
	public void whatTheCompiledTextDoesNotShowIsReadAgain() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#include \"lib.glsl\"\nfloat moved;\n" +
						"void main() {}\n")
				.put("lib.glsl", "// Größe.\nfloat size;\n");
		BuiltTrees before = trees(files, null);
		IncludedNames main = IncludedNames.of(before, path("main.frag"));
		assertEquals(List.of("size"), main.names(path("main.frag")));
		assertEquals("Größe.", main.find(path("main.frag"), "size").get(0)
				.documentation());

		files.put("lib.glsl", "// Grüße.\nfloat size;\n");
		before = trees(files, before);
		assertEquals("Grüße.", IncludedNames.of(before, path("main.frag"))
				.find(path("main.frag"), "size").get(0).documentation());

		files.put("main.frag", "#include \"lib.glsl\"\nvoid main() {}\n");
		files.put("lib.glsl", "// Grüße.\nfloat size;\nfloat moved;\n");
		before = trees(files, before);
		assertEquals(List.of("moved", "size"), IncludedNames.of(before,
				path("main.frag")).names(path("main.frag")));

		MemoryProjectFiles renamed = new MemoryProjectFiles()
				.put("main.frag", "#include \"noise.glsl\"\nvoid main() {}\n")
				.put("noise.glsl", "// Grüße.\nfloat size;\nfloat moved;\n");
		List<Symbol> size = IncludedNames.of(trees(renamed, before),
				path("main.frag")).find(path("main.frag"), "size");
		assertEquals("noise.glsl", size.get(0).file());
	}

	// A shader of one file has no other file to tell of.
	@Test
	public void aShaderOfOneFileTellsNothing() {
		IncludedNames alone = read("main.frag", "main.frag",
				"float x;\nvoid main() {}\n");
		assertEquals(List.of(), alone.names(path("main.frag")));
		assertEquals(List.of(), alone.declared(path("main.frag")));
	}

	@Test
	public void codeInTheCommentAFileStartsWithStaysCode() {
		assertEquals("Call it so:\n```\nfloat n = noise(p);\n```",
				read("main.frag", "main.frag", "// Call it so:\n" +
						"//     float n = noise(p);\n\n" + NOISE)
						.header(path("main.frag")));
	}

	@Test
	public void theCommentAFileStartsWithIsCutToo() {
		String header = read("main.frag", "main.frag",
				"// " + "word ".repeat(900) + "\n\n" + NOISE)
				.header(path("main.frag"));
		assertTrue(header, header.length() <= 1000 &&
				header.endsWith(" word\u2026"));
	}

	/**
	 * Return what the program of entry tells of its files, each a path
	 * followed by its text.
	 */
	public static IncludedNames read(String entry, String... files) {
		MemoryProjectFiles memory = new MemoryProjectFiles();
		for (int i = 0; i < files.length; i += 2) {
			memory.put(files[i], files[i + 1]);
		}
		return read(memory, entry, entry);
	}

	private static IncludedNames read(MemoryProjectFiles files, String entry,
			String path) {
		return IncludedNames.of(BuiltTrees.of(Preparation.programs(files,
				path(entry), ProjectLimits.DEFAULT, BuiltinNames.ALL), null),
				path(path));
	}

	private static BuiltTrees trees(MemoryProjectFiles files,
			BuiltTrees before) {
		return BuiltTrees.of(Preparation.programs(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL), before);
	}

	private static List<String> details(List<Symbol> symbols) {
		List<String> details = new ArrayList<>();
		for (Symbol symbol : symbols) {
			details.add(symbol.detail());
		}
		return details;
	}

	private static List<String> names(List<Symbol> symbols) {
		List<String> names = new ArrayList<>();
		for (Symbol symbol : symbols) {
			names.add(symbol.name());
		}
		return names;
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
