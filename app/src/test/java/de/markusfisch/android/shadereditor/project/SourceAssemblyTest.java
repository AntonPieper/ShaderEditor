package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class SourceAssemblyTest {
	private static final ProjectPath MAIN = path("main.frag");

	@Test
	public void expandsNestedAndRepeatedIncludesWithGuards() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(
						"#version 300 es",
						"#include \"lib/a.glsl\"",
						"#include \"lib/a.glsl\"",
						"void main() {}"))
				.put("lib/a.glsl", lines(
						"#ifndef A",
						"#define A",
						"#include \"b.glsl\"",
						"#endif"))
				.put("lib/b.glsl", "float b;\n");
		SourceAssembly assembly = assemble(files);
		assertTrue(assembly.diagnostics().isEmpty());
		String guarded = "#ifndef A\n#define A\nfloat b;\n#endif\n";
		assertEquals("#version 300 es\n" + guarded + guarded +
				"void main() {}\n", text(assembly));
		assertLocation(assembly, 4, "lib/b.glsl", 1);
		assertEquals(List.of("main.frag:2", "lib/a.glsl:3"), chain(assembly, 4));
		assertLocation(assembly, 8, "lib/b.glsl", 1);
		assertEquals(List.of("main.frag:3", "lib/a.glsl:3"), chain(assembly, 8));
		assertLocation(assembly, 10, "main.frag", 4);
		assertEquals(3, files.reads);
		assertEquals(List.of(MAIN, path("lib/a.glsl"), path("lib/b.glsl")),
				files.readPaths);
	}

	@Test
	public void warnsAboutPragmaOnce() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", "#include \"a.glsl\"\n")
				.put("a.glsl", "float a;\n  #  pragma once\n"));
		assertWarnsAboutPragmaOnce(assembly);
		assertEquals("float a;\n  #  pragma once\n", text(assembly));
	}

	// A comment behind it is none of its words.
	@Test
	public void warnsAboutPragmaOnceWithACommentBehind() {
		for (String once : List.of("once // guard", "once//guard",
				"once/*guard*/", "once a\u2028b")) {
			assertWarnsAboutPragmaOnce(assemble(new MemoryProjectFiles()
					.put("main.frag", "#include \"a.glsl\"\n")
					.put("a.glsl", "float a;\n#pragma " + once + "\n")));
		}
		for (String other : List.of("onceSuffix", "once(1)", "once.x")) {
			assertTrue(assemble(new MemoryProjectFiles()
					.put("main.frag", "#pragma " + other + "\n"))
					.diagnostics().isEmpty());
		}
	}

	private static void assertWarnsAboutPragmaOnce(SourceAssembly assembly) {
		ProjectDiagnostic warning = single(assembly);
		assertEquals(ProjectDiagnostic.Severity.WARNING, warning.severity());
		assertEquals(path("a.glsl"), warning.file());
		assertEquals(2, warning.line());
		assertTrue(warning.message().contains("include guard"));
		assertTrue(errors(assembly).isEmpty());
	}

	@Test
	public void requiresMissingIncludeInsideIfZero() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(
						"#if 0",
						"#include \"missing.glsl\"",
						"#endif"));
		SourceAssembly assembly = assemble(files);
		assertError(single(assembly), "main.frag", 2, "missing.glsl");
		assertEquals(List.of(MAIN, path("missing.glsl")), files.readPaths);
	}

	@Test
	public void rejectsGuardedCycleWithChain() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", "#include \"a.glsl\"\n")
				.put("a.glsl", lines(
						"#ifndef A",
						"#define A",
						"#include \"b.glsl\"",
						"#endif"))
				.put("b.glsl", "#include \"a.glsl\"\n"));
		ProjectDiagnostic error = single(assembly);
		assertError(error, "b.glsl", 1,
				"main.frag -> a.glsl -> b.glsl -> a.glsl");
		assertTrue(error.message().contains(
				"included from a.glsl:3, main.frag:1"));
	}

	@Test
	public void rejectsMacroIncludesAndAngleOfNoProject() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#define LIB \"a.glsl\"",
						"#include LIB",
						"#include <a.glsl",
						"#include \"a.glsl\" extra")));
		assertEquals(3, assembly.diagnostics().size());
		assertError(assembly.diagnostics().get(0), "main.frag", 2, "macros");
		assertError(assembly.diagnostics().get(1), "main.frag", 3, ">");
		assertError(assembly.diagnostics().get(2), "main.frag", 4, "extra");
	}

	@Test
	public void rejectsBlockCommentOnIncludeLine() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("lib.glsl", "float x;\n");
		assertError(single(assemble(files.put("main.frag", lines(
						"/* hello",
						"*/ #include \"lib.glsl\"",
						"void main() {}")))),
				"main.frag", 2, "Block comments");
		assertError(single(assemble(files.put("main.frag", lines(
						"#include \"lib.glsl\" /* start",
						"end */",
						"void main() {}")))),
				"main.frag", 1, "Block comments");
		assertTrue(assemble(files.put("main.frag",
				"#include \"lib.glsl\" // a /* comment\n"))
				.diagnostics().isEmpty());
	}

	@Test
	public void rejectsInvalidIncludePathAtIncludeLine() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", "\n#include \"../out.glsl\"\n"));
		assertError(single(assembly), "main.frag", 2, "leaves the project");
	}

	@Test
	public void rejectsConditionalCrossingFileBoundary() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#include \"a.glsl\"",
						"float x;",
						"#endif"))
				.put("a.glsl", "#ifdef X\n"));
		assertEquals(2, assembly.diagnostics().size());
		assertError(assembly.diagnostics().get(0), "main.frag", 3, "#endif");
		assertError(assembly.diagnostics().get(1), "a.glsl", 1, "not closed");
	}

	@Test
	public void rejectsVersionInInclude() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", "#version 300 es\n#include \"a.glsl\"\n")
				.put("a.glsl", "// lib\n#version 300 es\n"));
		assertError(single(assembly), "a.glsl", 2, "#version");
		assertEquals(1, assembly.versionLine());
	}

	@Test
	public void insertsGeneratedLinesAfterVersion() {
		CompiledSource compiled = compiled(assemble(new MemoryProjectFiles()
				.put("main.frag", lines(
						"// header",
						"#version 300 es",
						"#extension GL_EXT_shader_texture_lod : enable",
						"uniform samplerExternalOES cam;",
						"void main() {}"))));
		assertEquals(lines(
				"// header",
				"#version 300 es",
				"#define SHADER_EDITOR 1",
				"#extension GL_OES_EGL_image_external_essl3 : require",
				"#extension GL_EXT_shader_texture_lod : enable",
				"uniform samplerExternalOES cam;",
				"void main() {}"), compiled.text());
		SourceMap map = compiled.sourceMap();
		assertLocation(map, 2, "main.frag", 2);
		assertTrue(map.locate(3).isGenerated());
		assertTrue(map.locate(4).isGenerated());
		assertLocation(map, 5, "main.frag", 3);
		assertLocation(map, 6, "main.frag", 4);
		assertLocation(map, 7, "main.frag", 5);
		assertNull(map.locate(8));
	}

	@Test
	public void insertsGeneratedLinesAfterCommentContinuingFromVersion() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#version 300 es /* note",
						"still the note",
						"*/",
						"void main() {}")));
		assertEquals(3, assembly.versionLine());
		assertEquals(lines(
				"#version 300 es /* note",
				"still the note",
				"*/",
				"#define SHADER_EDITOR 1",
				"void main() {}"), compiled(assembly).text());
		assertEquals(1, assemble(new MemoryProjectFiles()
				.put("main.frag", "#version 300 es /* a */\n/* b\n*/\n"))
				.versionLine());
	}

	@Test
	public void insertsGeneratedLinesAtTopWithoutVersion() {
		CompiledSource compiled = compiled(assemble(new MemoryProjectFiles()
				.put("main.frag", "void main() {}\n")));
		assertEquals("#define SHADER_EDITOR 1\nvoid main() {}\n",
				compiled.text());
		assertTrue(compiled.sourceMap().locate(1).isGenerated());
		assertLocation(compiled.sourceMap(), 2, "main.frag", 1);
	}

	@Test
	public void locatesErrorInsideNestedInclude() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", "#include \"a/a.glsl\"\nvoid main() {}\n")
				.put("a/a.glsl", "float a;\n#include \"../b/b.glsl\"\n")
				.put("b/b.glsl", "float b;\n#include \"gone.glsl\"\n"));
		assertError(single(assembly), "b/b.glsl", 2,
				"included from a/a.glsl:2, main.frag:1");
		assertLocation(assembly, 2, "b/b.glsl", 1);
		assertEquals(List.of("main.frag:1", "a/a.glsl:2"), chain(assembly, 2));
	}

	@Test
	public void boundsIncludeDepth() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#include \"1.glsl\"\n")
				.put("1.glsl", "#include \"2.glsl\"\n")
				.put("2.glsl", "#include \"3.glsl\"\n")
				.put("3.glsl", "float x;\n");
		SourceAssembly assembly = SourceAssembly.assemble(files, MAIN,
				new ProjectLimits(2, 1000, 100, 10, 16, 100));
		assertError(single(assembly), "2.glsl", 1, "limit of 2");
	}

	// What may be opened may run: the last line has no end to count.
	@Test
	public void aFileOfExactlyTheLimitIsAssembled() {
		for (String text : List.of("float a;\nfloat b;",
				"float a;\nfloat b;\n")) {
			int size = text.length();
			MemoryProjectFiles files = new MemoryProjectFiles()
					.put("main.frag", text);
			assertEquals(List.of(), errors(SourceAssembly.assemble(files,
					MAIN, new ProjectLimits(4, size, 100, 10, 16, 100))));
		}
		assertError(single(SourceAssembly.assemble(new MemoryProjectFiles()
						.put("main.frag", "float a;\nfloat b;"), MAIN,
				new ProjectLimits(4, 16, 100, 10, 16, 100))), "main.frag", 2,
				"limit of 16 bytes");
	}

	@Test
	public void boundsExpandedSourceBytes() {
		SourceAssembly assembly = SourceAssembly.assemble(
				new MemoryProjectFiles()
						.put("main.frag", lines(
								"#include \"a.glsl\"",
								"#include \"a.glsl\"",
								"#include \"a.glsl\""))
						.put("a.glsl", "float aaaa;\n"),
				MAIN, new ProjectLimits(4, 30, 100, 10, 16, 100));
		assertError(single(assembly), "a.glsl", 1, "limit of 30 bytes");
		assertFalse(errors(assembly).isEmpty());
		assertEquals(2, assembly.lines().size());
	}

	@Test
	public void boundsFilesRead() {
		ProjectLimits limits = new ProjectLimits(4, 1000, 100, 2, 16, 100);
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#include \"a.glsl\"\n" +
						"#include \"b.glsl\"\n")
				.put("a.glsl", "float a;\n")
				.put("b.glsl", "float b;\n");
		SourceAssembly assembly = SourceAssembly.assemble(
				new CapturedFiles(files, limits), MAIN, limits);
		assertError(single(assembly), "main.frag", 2,
				"Could not read b.glsl: the build reads more than the " +
						"limit of 2 files");
		assertEquals(List.of(MAIN, path("a.glsl")), files.readPaths);
	}

	@Test
	public void boundsIncludeExpansionsAlsoWithoutOutput() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#include \"a.glsl\"\n".repeat(3))
				.put("a.glsl", "#include \"b.glsl\"\n".repeat(3))
				.put("b.glsl", "");
		SourceAssembly assembly = SourceAssembly.assemble(files, MAIN,
				new ProjectLimits(4, 1000, 12, 10, 16, 100));
		assertTrue(assembly.diagnostics().isEmpty());
		assembly = SourceAssembly.assemble(files, MAIN,
				new ProjectLimits(4, 1000, 11, 10, 16, 100));
		assertError(single(assembly), "a.glsl", 3,
				"Includes are expanded more often than the limit of 11");
	}

	// boundsIncludeExpansionsAlsoWithoutOutput shows the limit stop the
	// expansion; here the default limit is reached long before 5^15 expansions.
	@Test
	public void boundsExponentialIncludesWithDefaultLimits() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#include \"i1.glsl\"\n".repeat(5))
				.put("i16.glsl", "");
		for (int i = 1; i < 16; ++i) {
			files.put("i" + i + ".glsl",
					("#include \"i" + (i + 1) + ".glsl\"\n").repeat(5));
		}
		SourceAssembly assembly = assemble(files);
		assertTrue(single(assembly).message().contains("limit of 20000"));
		assertEquals(17, files.reads);
	}

	@Test
	public void normalizesBomAndLineEndingsPerFile() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", "\uFEFF#version 300 es\r\n" +
						"#include \"a.glsl\"\r\nvoid main() {}\r\n")
				.put("a.glsl", "float a;\rfloat b;\r"));
		assertEquals(lines(
				"#version 300 es",
				"float a;",
				"float b;",
				"void main() {}"), text(assembly));
		assertEquals(1, assembly.versionLine());
		assertLocation(assembly, 3, "a.glsl", 2);
		assertLocation(assembly, 4, "main.frag", 3);
	}

	@Test
	public void resolvesUtf8PathInNfc() {
		String decomposed = "lib/U\u0308bung.glsl";
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", "#include \"" + decomposed + "\"\n")
				.put("lib/\u00DCbung.glsl", "float \u00FC;\n"));
		assertTrue(assembly.diagnostics().isEmpty());
		assertEquals("float \u00FC;\n", text(assembly));
		assertLocation(assembly, 1, "lib/\u00DCbung.glsl", 1);
	}

	@Test
	public void rejectsIncludeThatIsNotUtf8() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", "#include \"a.glsl\"\n#include \"a.glsl\"\n")
				.put("a.glsl", new byte[]{(byte) 0xFF}));
		assertEquals(2, assembly.diagnostics().size());
		assertError(assembly.diagnostics().get(1), "main.frag", 2, "UTF-8");
	}

	@Test
	public void reportsMissingEntry() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles());
		assertError(single(assembly), "main.frag", 0, "not found");
		assertEquals("", text(assembly));
	}

	private static SourceAssembly assemble(MemoryProjectFiles files) {
		return SourceAssembly.assemble(files, MAIN, ProjectLimits.DEFAULT);
	}

	private static ProjectDiagnostic single(SourceAssembly assembly) {
		assertEquals(assembly.diagnostics().toString(), 1,
				assembly.diagnostics().size());
		return assembly.diagnostics().get(0);
	}

	private static void assertError(
			ProjectDiagnostic diagnostic,
			String file,
			int line,
			String messagePart) {
		assertEquals(ProjectDiagnostic.Severity.ERROR, diagnostic.severity());
		assertEquals(path(file), diagnostic.file());
		assertEquals(line, diagnostic.line());
		assertTrue(diagnostic.message(),
				diagnostic.message().contains(messagePart));
	}

	private static void assertLocation(
			SourceAssembly assembly,
			int preparedLine,
			String file,
			int line) {
		assertLocation(assembly.sourceMap(), preparedLine, file, line);
	}

	private static void assertLocation(SourceMap map, int preparedLine,
			String file, int line) {
		SourceLocation location = map.locate(preparedLine);
		assertEquals(path(file), location.file());
		assertEquals(line, location.line());
	}

	// What the driver gets: the engine's lines go after the version line.
	private static CompiledSource compiled(SourceAssembly assembly) {
		return CompiledSource.of(assembly.lines(), assembly.versionLine(),
				assembly.sourceMap());
	}

	// The #include lines that led to line, outermost first.
	private static List<String> chain(SourceAssembly assembly, int line) {
		List<String> chain = new ArrayList<>();
		for (SourceLocation site = assembly.sourceMap().locate(line)
				.includedFrom(); site != null; site = site.includedFrom()) {
			chain.add(0, site.toString());
		}
		return chain;
	}

	private static String lines(String... lines) {
		return String.join("\n", lines) + "\n";
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private static String text(SourceAssembly assembly) {
		return assembly.lines().isEmpty() ? ""
				: String.join("\n", assembly.lines()) + "\n";
	}

	private static List<ProjectDiagnostic> errors(SourceAssembly assembly) {
		List<ProjectDiagnostic> errors = new ArrayList<>();
		for (ProjectDiagnostic d : assembly.diagnostics()) {
			if (d.severity() == ProjectDiagnostic.Severity.ERROR) {
				errors.add(d);
			}
		}
		return errors;
	}
}
