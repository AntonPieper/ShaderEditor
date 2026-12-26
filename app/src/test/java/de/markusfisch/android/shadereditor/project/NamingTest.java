package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class NamingTest {
	private final Naming naming = new Naming(List.of("main.frag",
			"Untitled.glsl", "lib"));

	@Test
	public void aNameThatDiffersOnlyInCaseIsTaken() {
		assertEquals(Naming.Problem.TAKEN, naming.check("MAIN.frag"));
		assertEquals(Naming.Problem.TAKEN, naming.check("lib"));
		assertEquals(Naming.Problem.NONE, naming.check("common.glsl"));
	}

	@Test
	public void aNameCannotHoldASlashOrWhatFoldersRefuse() {
		assertEquals(Naming.Problem.INVALID_CHARACTER,
				naming.check("lib/common.glsl"));
		assertEquals(Naming.Problem.INVALID_CHARACTER, naming.check("a:b"));
		assertEquals(Naming.Problem.INVALID_CHARACTER,
				naming.check("a\u0007b"));
	}

	@Test
	public void aNameMustSaySomethingAndBeShown() {
		assertEquals(Naming.Problem.EMPTY, naming.check("  "));
		assertEquals(Naming.Problem.HIDDEN, naming.check(".hidden"));
	}

	@Test
	public void theSuggestedNameIsTheFirstNotTaken() {
		assertEquals("Untitled 2.glsl", naming.unused("Untitled", ".glsl"));
		assertEquals("Folder", naming.unused("Folder", ""));
	}

	@Test
	public void aCopyKeepsItsExtension() {
		assertEquals("main copy.frag",
				naming.copyOf("main.frag", false, "%s copy"));
		assertEquals("lib copy", naming.copyOf("lib", false, "%s copy"));
		assertEquals("main copy 2.frag", new Naming(List.of("main.frag",
				"main copy.frag")).copyOf("main.frag", false, "%s copy"));
		assertEquals("main Kopie.frag",
				naming.copyOf("main.frag", false, "%s Kopie"));
		assertEquals("lib.v2 Kopie",
				naming.copyOf("lib.v2", true, "%s Kopie"));
	}

	@Test
	public void aNumberIsTheFirstFreeOneWhateverItsCase() {
		assertEquals("Pond 1.state",
				new Naming(List.of()).numbered("Pond", ".state"));
		assertEquals("Pond 2.state", new Naming(List.of("pond 1.STATE",
				"Pond 3.state")).numbered("Pond", ".state"));
	}

	@Test
	public void makesAFileNameStemFromAnyTitle() {
		assertEquals("Plasma", Naming.stem("Plasma", "Untitled"));
		assertEquals("Plasma", Naming.stem("  Plasma \t", "Untitled"));
		assertEquals("a_b_c_d_e_f_g_h_i_j",
				Naming.stem("a/b\\c\"d:e*f?g<h>i|j", "Untitled"));
		assertEquals("two_lines", Naming.stem("two\nlines", "Untitled"));
		assertEquals("hidden", Naming.stem("...hidden", "Untitled"));
		assertEquals("2026-11-14 10_22_31",
				Naming.stem("2026-11-14 10:22:31", "Untitled"));
	}

	@Test
	public void aShaderEndingIsTakenOffAStem() {
		assertEquals("plasma", Naming.stem("plasma.glsl", "Untitled"));
		assertEquals("plasma", Naming.stem("plasma.FRAG", "Untitled"));
		assertEquals("plasma.txt", Naming.stem("plasma.txt", "Untitled"));
		assertEquals("v1.2", Naming.stem("v1.2", "Untitled"));
		// A name that starts with a dot has no ending to take off.
		assertEquals("frag", Naming.stem(".frag", "Untitled"));
	}

	@Test
	public void nothingLeftOfATitleIsTheFallback() {
		assertEquals("Untitled", Naming.stem(null, "Untitled"));
		assertEquals("Untitled", Naming.stem("", "Untitled"));
		assertEquals("Untitled", Naming.stem("  .. ", "Untitled"));
		assertEquals("Ohne Titel", Naming.stem(" ", "Ohne Titel"));
	}

	@Test
	public void aLongTitleIsCutWithoutSplittingACharacter() {
		String long1 = "x".repeat(250);
		assertEquals(100, Naming.stem(long1, "Untitled").length());
		String emoji = "y".repeat(99) + "\ud83d\ude00" + "z";
		assertEquals("y".repeat(99), Naming.stem(emoji, "Untitled"));
	}

	// A phone's storage takes names of 255 bytes, not characters.
	@Test
	public void aLongTitleInAnyScriptFitsAFileName() {
		for (String title : new String[]{"\u754c".repeat(100),
				"\ud83d\ude00".repeat(100), "\u00e4".repeat(100),
				"x".repeat(100)}) {
			String name = new Naming(List.of()).unused(
					Naming.stem(title, "Untitled"), " 999.frag");
			assertTrue(title, name.getBytes(
					java.nio.charset.StandardCharsets.UTF_8).length <= 255);
			// Cut between characters, never inside one.
			assertEquals(title, name, new String(name.getBytes(
					java.nio.charset.StandardCharsets.UTF_8),
					java.nio.charset.StandardCharsets.UTF_8));
			assertTrue(title, Naming.stem(title, "Untitled").length() > 40);
		}
		assertEquals(100, Naming.stem("x".repeat(250), "U").length());
	}

	@Test
	public void everyStemGivesANameThatIsValid() {
		for (String title : new String[]{"a/b", "  .x ", "con", "ä ö",
				"a\u0301", "x".repeat(300), "plasma.fs"}) {
			String name = new Naming(List.of()).unused(
					Naming.stem(title, "Untitled"), ".frag");
			assertEquals(title, Naming.Problem.NONE,
					new Naming(List.of()).check(name));
			assertEquals(title, name,
					ProjectPath.parse(name).value().toString());
		}
	}

	@Test
	public void aTakenNameIsNotGivenAgain() {
		Naming naming = new Naming(List.of("Plasma.frag"));
		String second = naming.unused("plasma", ".frag");
		assertEquals("plasma 2.frag", second);
		naming.take(second);
		assertEquals("Plasma 3.frag", naming.unused("Plasma", ".frag"));
	}

	// A .vert is the vertex stage of the pass of its name, never a pass
	// itself: Add pass takes it only beside that pass, any other name as
	// before.
	@Test
	public void aPassNamedAsAVertexShaderNeedsItsFragmentShader() {
		Naming naming = new Naming(List.of("main.frag", "Blur.FRAG"));
		assertEquals(Naming.Problem.NONE, naming.checkPass("main.vert"));
		// The vertex shader of a pass is found by its spelling.
		assertEquals(Naming.Problem.NO_PASS, naming.checkPass("Main.vert"));
		assertEquals(Naming.Problem.NO_PASS, naming.checkPass("Blur.vert"));
		assertEquals(Naming.Problem.NONE, naming.checkPass("main.VERT"));
		assertEquals(Naming.Problem.NO_PASS, naming.checkPass("other.vert"));
		assertEquals(Naming.Problem.NONE, naming.checkPass("other.frag"));
		assertEquals(Naming.Problem.TAKEN, naming.checkPass("main.frag"));
		// Anywhere else a .vert is a file like any other.
		assertEquals(Naming.Problem.NONE, naming.check("other.vert"));
	}

	@Test
	public void theRefusalNamesThePassThatIsThere() {
		Naming naming = new Naming(List.of("X.frag", "Blur.FRAG"));
		assertEquals("X.frag", naming.passNamed("x.vert"));
		assertEquals("Blur.FRAG", naming.passNamed("blur.vert"));
		assertEquals("other.frag", naming.passNamed("other.vert"));
	}

	@Test
	public void aRenamedShaderKeepsItsEndingUnlessOneIsWritten() {
		assertEquals("s04984z.frag",
				Naming.renamed("s04984.frag", "s04984z"));
		assertEquals("ink.frag", Naming.renamed("main.frag", "ink"));
		assertEquals("t.vert", Naming.renamed("s.vert", "t"));
		assertEquals("noise.glsl", Naming.renamed("lib.glsl", "noise"));
		assertEquals("b.FS", Naming.renamed("a.FS", "b"));
		assertEquals("v1.5.frag", Naming.renamed("a.frag", "v1.5"));
		assertEquals("Dr. No.frag", Naming.renamed("a.b.frag", "Dr. No"));
		assertEquals("a.glsl", Naming.renamed("a.frag", "a.glsl"));
		assertEquals("notes.txt", Naming.renamed("a.frag", "notes.txt"));
		assertEquals("", Naming.renamed("a.frag", ""));
		// Whichever ending is typed is taken.
		for (String typed : new String[]{"plasma.v2", "Dr.No", "water.old",
				"my.shader", "x.png", "data.csv", "README.md", "x.vert",
				"x.glsl", "se.JSON", "shader-project.json", "x.Ünï"}) {
			assertEquals(typed, Naming.renamed("a.frag", typed));
		}
		// No letter first, or more than letters and digits: no ending.
		for (String typed : new String[]{"v1.5", "Dr. No", "a.b-c",
				"a.2d", "a.x y"}) {
			assertEquals(typed + ".frag", Naming.renamed("a.frag", typed));
		}
		// A new shader takes only an ending the app knows.
		for (String typed : new String[]{"plasma.v2", "my.shader", "x.png"}) {
			assertEquals(typed + ".frag", Naming.shader(typed));
		}
		for (String typed : new String[]{"x.vert", "x.glsl", "se.JSON",
				"palette.txt"}) {
			assertEquals(typed, Naming.shader(typed));
		}
		assertEquals("x.png", Naming.renamed("a.frag", "x.png. ."));
		assertEquals("ink.frag", Naming.renamed("a.frag", "ink."));
		assertEquals("ink.frag", Naming.renamed("a.frag", "ink . ."));
		assertEquals("ink.frag", Naming.renamed("a.frag", "ink.frag."));
		assertEquals("", Naming.renamed("a.frag", "."));
		assertEquals("t.x", Naming.renamed("s.vert", "t.x"));
		// No shader: the name is as typed.
		assertEquals("noise", Naming.renamed("noise.png", "noise"));
		assertEquals("colors", Naming.renamed("palette.txt", "colors"));
		assertEquals("se.v2", Naming.renamed("se.json", "se.v2"));
		assertEquals("read", Naming.renamed("README.md", "read"));
		assertEquals("ink", Naming.renamed("Water", "ink"));
	}

	@Test
	public void aRenameSaysWhatIsNotPlainFromTheTypedName() {
		Naming alone = new Naming(List.of());
		for (String typed : new String[]{"s04984z", "v1.5", "Dr. No", "ink.",
				"ink . ."}) {
			assertEquals(typed, Naming.Note.ENDING_ADDED,
					alone.note("s04984.frag", typed));
		}
		assertEquals(Naming.Note.ENDING_ADDED,
				alone.note("lib.glsl", "noise"));
		for (String typed : new String[]{"x.png", "my.shader", "README.md",
				"a.glsl", "a.vert", "a.txt", "x.png."}) {
			assertEquals(typed, Naming.Note.NOT_LISTED,
					alone.note("a.frag", typed));
		}
		for (String typed : new String[]{"b.frag", "b.FS", "b.fsh", "A.frag",
				"b.frag.", "", "."}) {
			assertEquals(typed, Naming.Note.NONE,
					alone.note("a.frag", typed));
		}
		// What was no shader in the list cannot leave it, and the name of
		// any other file is as typed.
		assertEquals(Naming.Note.NONE, alone.note("lib.glsl", "lib.png"));
		assertEquals(Naming.Note.NONE, alone.note("s.vert", "t.x"));
		assertEquals(Naming.Note.NONE, alone.note("se.json", "se"));
		assertEquals(Naming.Note.NONE, alone.note("noise.png", "a.frag"));
	}

	@Test
	public void aRenameSaysThatTheVertexShaderStaysBehind() {
		Naming naming = new Naming(List.of("dots.vert", "lib.vert"));
		for (String typed : new String[]{"y.png", "y.v2", "y.fs", "y.vert",
				"y.FRAG", "y.png."}) {
			assertEquals(typed, Naming.Note.VERTEX_LEFT,
					naming.note("dots.frag", typed));
		}
		// The vertex shader goes along.
		for (String typed : new String[]{"y", "y.frag", "dots.frag", ""}) {
			assertEquals(typed, naming.note("dots.frag", typed),
					new Naming(List.of()).note("dots.frag", typed));
		}
		// Only X.frag has one.
		assertEquals(Naming.Note.NONE, naming.note("lib.glsl", "y.png"));
		assertEquals(Naming.Note.NOT_LISTED, naming.note("other.frag", "y.png"));
	}
}
