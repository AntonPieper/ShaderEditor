package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.FileRole;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** The sections a level of a folder lists, from what is known of it. */
public class FolderListingTest {
	private static final Level ROOT = Level.root("abcd1234");

	// Without a README: one list, which needs no heading.
	@Test
	public void aFolderAsItIs() {
		List<Listing.Section> sections = list(entries("b.frag", "a.frag"),
				"", List.of());
		assertEquals(1, sections.size());
		assertNull(sections.get(0).heading());
		assertFalse(sections.get(0).ordered());
		assertEquals(List.of("a.frag", "b.frag"), names(sections.get(0)));
	}

	// What the examples' README links stands first, in its order and with
	// its lines; the rest follows, in pages of its own.
	@Test
	public void whatTheReadmeLinksIsFirst() {
		List<String> names = new ArrayList<>(List.of("README.md"));
		for (int i = 0; i < 450; ++i) {
			names.add(String.format("f%03d.frag", i));
		}
		List<Listing.Section> sections = list(entries(names.toArray(
				new String[0])), """
				- [Last](f449.frag) The last
				- [Other](f003.frag)
				""", List.of());
		assertEquals(java.util.Arrays.asList(null, "Other files"),
				headings(sections));
		assertEquals(List.of("f449.frag", "f003.frag"),
				names(sections.get(0)));
		assertEquals("The last", sections.get(0).rows().get(0).detail());
		List<Row> rest = sections.get(1).rows();
		assertEquals(Reading.PAGE + 1, rest.size());
		assertEquals("200 of 449", rest.get(Reading.PAGE).detail());
	}

	// A link to a file that is not there, and a second link to one that
	// is, change nothing.
	@Test
	public void missingAndDuplicateLinksChangeNothing() {
		List<Listing.Section> sections = list(entries("a.frag", "b.frag"),
				"""
				- [X](gone.frag)
				- [A](a.frag) first
				- [A again](a.frag) second
				""", List.of());
		assertEquals(2, sections.size());
		assertEquals(List.of("a.frag"), names(sections.get(0)));
		assertEquals("first", sections.get(0).rows().get(0).detail());
		assertEquals(List.of("b.frag"), names(sections.get(1)));
		assertTrue(list(entries("a.frag"), "- [X](x.frag)\n",
				List.of()).size() == 1);
	}

	// A folder that is one shader has it first; a manifest that cannot be
	// read says why.
	@Test
	public void theMainShaderIsFirst() {
		List<Listing.Section> sections = sections(ROOT, entries("blur.frag",
				"main.frag", "shader-project.json"), "main.frag",
				"Not valid: entry is missing");
		assertEquals(1, sections.size());
		assertNull(sections.get(0).heading());
		assertEquals(List.of("main.frag", "blur.frag",
				"shader-project.json"), names(sections.get(0)));
		assertEquals("Main shader", sections.get(0).rows().get(0).detail());
		assertEquals("Not valid: entry is missing",
				sections.get(0).rows().get(2).detail());
	}

	// Without a main shader it is a folder as any other.
	@Test
	public void aProjectWithoutMainListsItsFiles() {
		assertEquals(List.of("blur.frag", "shader-project.json"),
				names(sections(ROOT, entries("blur.frag",
						"shader-project.json"), null, null).get(0)));
	}

	// Russian after Latin, a number by its value, big letters as small.
	@Test
	public void namesGoFromAToZ() {
		assertEquals(List.of("aurora 2.frag", "Aurora 10.frag", "Zebra.frag",
				"\u0410\u0432\u0440\u043e\u0440\u0430.frag",
				"\u0412\u043e\u043b\u043d\u0430 2.frag",
				"\u0412\u043e\u043b\u043d\u0430 10.frag"),
				names(sections(ROOT, entries(
						"\u0412\u043e\u043b\u043d\u0430 10.frag",
						"Zebra.frag", "Aurora 10.frag",
						"\u0410\u0432\u0440\u043e\u0440\u0430.frag",
						"\u0412\u043e\u043b\u043d\u0430 2.frag",
						"aurora 2.frag"), null, null).get(0)));
	}

	// A link with nothing after it takes the next line that is text as
	// its line: indented or not, after blank lines; never a heading, a
	// list item or a link, and never a line of the next entry.
	@Test
	public void aLineBelowTheLinkIsItsLine() {
		List<Listing.Section> sections = list(entries("a.frag", "b.frag",
				"c.frag", "d.frag", "e.frag"), """
				- [A](a.frag)
				  Below its link
				- [B](b.frag)

				After a blank line
				- [C](c.frag)
				- [D](d.frag) On its own line
				  Not D's, it has one
				- [E](e.frag)
				## Heading, not E's
				""", List.of());
		List<Row> rows = sections.get(0).rows();
		assertEquals(List.of("a.frag", "b.frag", "c.frag", "d.frag",
				"e.frag"), names(sections.get(0)));
		assertEquals("Below its link", rows.get(0).detail());
		assertEquals("After a blank line", rows.get(1).detail());
		// C is followed by a list item: no line from it.
		assertEquals("date", rows.get(2).detail());
		assertEquals("On its own line", rows.get(3).detail());
		assertEquals("date", rows.get(4).detail());
	}

	// A link on the next line is no line, nor is a fenced block.
	@Test
	public void aLinkOrCodeBelowIsNoLine() {
		List<Listing.Section> sections = list(entries("a.frag", "b.frag"),
				"""
				- [A](a.frag)
				[see the website](https://example.com)
				- [B](b.frag)
				```
				code
				```
				""", List.of());
		List<Row> rows = sections.get(0).rows();
		assertEquals("date", rows.get(0).detail());
		assertEquals("date", rows.get(1).detail());
	}

	// A pass never shows a picture of its own: it shows code in its
	// folder, as an include does, and says it is a pass; a shader that
	// only never ran keeps its empty frame. The folder lists only its
	// own files.
	@Test
	public void aPassShowsCodeNotAnEmptyFrame() {
		List<OpenProject.Used> used = List.of(
				new OpenProject.Used(path("main.frag"), false,
						new FileRole(FileRole.Kind.RUNS, List.of())),
				new OpenProject.Used(path("ink.frag"), false,
						new FileRole(FileRole.Kind.PASS,
								List.of(path("main.frag")))),
				new OpenProject.Used(path("seed.frag"), false,
						new FileRole(FileRole.Kind.FIRST_FRAME,
								List.of(path("ink.frag")))));
		List<Listing.Section> sections = list(entries("main.frag",
				"ink.frag", "seed.frag", "other.frag"), "", used);
		for (Listing.Section section : sections) {
			for (Row row : section.rows()) {
				boolean pass = row.key().equals("ink.frag") ||
						row.key().equals("seed.frag");
				assertEquals(row.key(), pass, row.picture().spoken() ==
						Row.Picture.Spoken.PASS);
				if (pass) {
					assertEquals(Row.Picture.Icon.CODE, row.picture().icon());
				}
			}
		}
		assertEquals(1, sections.size());
		Row other = sections.get(0).rows().get(2);
		assertEquals("other.frag", other.name());
		assertEquals(Row.Picture.Spoken.SHADER_NOT_RUN,
				other.picture().spoken());
	}

	// The examples: the root lists the six subjects; a subject lists its examples first, in its README's order and
	// with its lines, and the README under them.
	@Test
	public void theExamplesListBySubject() throws IOException {
		File root = ExamplesTest.folder();
		List<Listing.Section> top = list(entriesOf(root), text(
				new File(root, "README.md")), List.of());
		assertEquals(java.util.Arrays.asList(null, "Other files"),
				headings(top));
		assertEquals(List.of("Wallpapers", "Touch & tilt", "First steps",
				"Patterns", "3D", "Simulations"), names(top.get(0)));
		assertEquals("Shaders to leave on the home screen",
				top.get(0).rows().get(0).detail());
		assertEquals(List.of("README.md"), names(top.get(1)));
		for (Row subject : top.get(0).rows()) {
			File dir = new File(root, subject.name());
			List<Listing.Section> sections = list(entriesOf(dir),
					text(new File(dir, "README.md")), List.of());
			assertEquals(subject.name(), java.util.Arrays.asList(null, "Other files"),
					headings(sections));
			assertEquals(List.of("README.md"), names(sections.get(1)));
			List<String> examples = new ArrayList<>();
			for (File example : dir.listFiles(File::isDirectory)) {
				examples.add(example.getName());
			}
			assertEquals(new HashSet<>(examples),
					new HashSet<>(names(sections.get(0))));
			for (Row row : sections.get(0).rows()) {
				assertEquals(Row.Kind.FOLDER, row.kind());
				assertTrue(row.name(), row.detail() != null &&
						!row.detail().startsWith("changed"));
			}
		}
		// In the README's order, not by name.
		File wallpapers = new File(root, "Wallpapers");
		assertEquals(List.of("Horizon", "Ink", "Rain", "Night city",
						"Contours", "Silk"),
				names(list(entriesOf(wallpapers), text(new File(wallpapers,
						"README.md")), List.of()).get(0)));
	}

	private static List<Reading.Entry> entriesOf(File dir) {
		List<Reading.Entry> entries = new ArrayList<>();
		for (File file : dir.listFiles()) {
			entries.add(new Reading.Entry(file.getName(),
					file.isDirectory(), 0));
		}
		return entries;
	}

	private static List<String> headings(List<Listing.Section> sections) {
		List<String> headings = new ArrayList<>();
		for (Listing.Section section : sections) {
			headings.add(section.heading());
		}
		return headings;
	}

	private static List<String> names(Listing.Section section) {
		List<String> names = new ArrayList<>();
		for (Row row : section.rows()) {
			names.add(row.name());
		}
		return names;
	}

	private static String text(File file) throws IOException {
		return new String(java.nio.file.Files.readAllBytes(file.toPath()),
				java.nio.charset.StandardCharsets.UTF_8);
	}

	private static List<Listing.Section> list(List<Reading.Entry> entries,
			String readme, List<OpenProject.Used> used) {
		Set<String> names = new HashSet<>();
		for (Reading.Entry entry : entries) {
			names.add(entry.name());
		}
		return FolderListing.sections(new FolderListing.Facts(ROOT, Reading.started().listed(sorted(entries)), Map.of(),
				null, null, null, Readme.linked(readme, names), used, null, (key, name) -> true, true, Set.of(""), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), List.of(), List.of(), null), Wording.AT_ZERO);
	}

	// The row of README.md stands for its translations; alone they are
	// files, and one with unsaved text says so.
	@Test
	public void translationsStandBehindTheReadme() {
		String text = "- [B](b.frag) Tilt it";
		assertEquals(List.of("b.frag", "README.md"), listed(list(entries(
				"b.frag", "README.md", "README.ru.md", "README.zh-TW.md"),
				text, List.of())));
		assertEquals(List.of("b.frag", "README.old.md", "README.ru.md"),
				listed(list(entries("b.frag", "README.ru.md",
						"README.old.md"), text, List.of())));
		List<Listing.Section> sections = FolderListing.sections(facts(
				ROOT.enter("a"), Reading.started().listed(entries(
						"README.md", "README.de.md", "README.ru.md")),
				Set.of("a/README.ru.md"), Set.of(), Set.of()),
				Wording.AT_ZERO);
		assertEquals(List.of("README.md", "README.ru.md"), listed(sections));
	}

	// What a README says of a shader stands under it, as under a folder.
	@Test
	public void aSentenceStandsUnderAShaderToo() {
		Row row = list(entries("b.frag", "README.md"),
				"- [B](b.frag) Tilt it", List.of()).get(0).rows().get(0);
		assertEquals("b.frag", row.name());
		assertEquals("Tilt it", row.picture().under());
		assertTrue(row.picture().said());
	}

	private static List<String> listed(List<Listing.Section> sections) {
		List<String> names = new ArrayList<>();
		for (Listing.Section section : sections) {
			names.addAll(names(section));
		}
		return names;
	}

	// Unsaved text whose file is gone, also with its folder, is listed
	// at the root, marked, whatever the root's listing holds; a folder
	// holding a file in conflict is marked.
	@Test
	public void unsavedTextWhoseFileIsGoneIsListedAtTheRoot() {
		Set<String> unsaved = Set.of("gone.glsl", "notes/scratch.glsl",
				"lib/noise.glsl", "main.frag");
		Set<String> outside = Set.of("gone.glsl", "lib/noise.glsl");
		Set<String> gone = Set.of("gone.glsl", "notes/scratch.glsl");
		List<Reading.Entry> listed = List.of(
				new Reading.Entry("lib", true, 1),
				new Reading.Entry("main.frag", false, 1));

		List<Listing.Section> sections = FolderListing.sections(
				facts(ROOT, Reading.started().listed(listed), unsaved,
						outside, gone), Wording.AT_ZERO);

		assertEquals("Not in this folder", sections.get(0).heading());
		List<Row> rows = sections.get(0).rows();
		assertEquals(List.of("gone.glsl", "notes/scratch.glsl"),
				List.of(rows.get(0).name(), rows.get(1).name()));
		assertEquals(Set.of(Row.Mark.UNSAVED, Row.Mark.CHANGED_OUTSIDE),
				rows.get(0).marks());
		assertEquals(Set.of(Row.Mark.UNSAVED), rows.get(1).marks());
		assertEquals("All files", sections.get(1).heading());
		assertEquals(List.of("lib", "main.frag"), names(sections.get(1)));
		assertEquals(Set.of(Row.Mark.UNSAVED, Row.Mark.CHANGED_OUTSIDE),
				sections.get(1).rows().get(0).marks());
		// Also where the root cannot be listed.
		assertEquals("Not in this folder", FolderListing.sections(
				facts(ROOT, Reading.started().failed("gone"), unsaved,
						outside, gone), Wording.AT_ZERO).get(0).heading());
	}

	// Unsaved files whose paths are shorter than the folder shown do not
	// break its listing (from a review's probe).
	@Test
	public void aFolderListsBesideShorterUnsavedPaths() {
		Level folder = ROOT.enter("long-folder");
		List<Listing.Section> sections = FolderListing.sections(
				facts(folder, Reading.started().listed(List.of(
								new Reading.Entry("x.glsl", false, 1))),
						Set.of("a.glsl"), Set.of("a.glsl"), Set.of("a.glsl")),
				Wording.AT_ZERO);
		assertEquals(1, sections.size());
		assertEquals("x.glsl", sections.get(0).rows().get(0).name());
	}

	private static FolderListing.Facts facts(Level level, Reading reading,
			Set<String> unsaved, Set<String> outside, Set<String> gone) {
		return facts(level, reading, unsaved, outside, gone, null);
	}

	private static FolderListing.Facts facts(Level level, Reading reading,
			Set<String> unsaved, Set<String> outside, Set<String> gone,
			String main) {
		return new FolderListing.Facts(level, reading,
				Map.of(), null, null, main, List.of(), List.of(), null,
				(key, name) -> true, true, Set.of(""), Set.of(), unsaved, outside, gone, Set.of(), List.of(), List.of(), null);
	}

	private static List<Reading.Entry> entries(String... names) {
		List<Reading.Entry> entries = new ArrayList<>();
		for (String name : names) {
			entries.add(new Reading.Entry(name, false, 1));
		}
		return entries;
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	// A manifest's entry in a folder below is the main shader too, named by
	// its path from the folder shown.
	@Test
	public void aNestedEntryIsAlsoTheMainShader() {
		for (Level level : List.of(ROOT, ROOT.enter("fx"))) {
			String at = level == ROOT ? "" : "fx/";
			List<Row> rows = sections(level, List.of(
					new Reading.Entry("passes", true)),
					at + "passes/main.frag", null).get(0).rows();
			assertEquals(at + "passes/main.frag", rows.get(0).key());
			assertEquals("passes/main.frag", rows.get(0).name());
			assertEquals("Main shader", rows.get(0).detail());
			assertEquals("passes", rows.get(1).name());
		}
	}

	// Its row above the folder it lies in says what its row in there says.
	@Test
	public void aNestedEntryHasItsMarks() {
		Level level = ROOT.enter("fx");
		List<Row> rows = FolderListing.sections(facts(level,
				Reading.started().listed(entries()),
				Set.of("fx/passes/main.frag"), Set.of(), Set.of(),
				"fx/passes/main.frag"), Wording.AT_ZERO).get(0).rows();
		assertEquals(Set.of(Row.Mark.UNSAVED), rows.get(0).marks());
	}

	private static List<Listing.Section> sections(Level level,
			List<Reading.Entry> entries, String main, String manifest) {
		return FolderListing.sections(new FolderListing.Facts(level, Reading.started().listed(sorted(entries)),
				Map.of(), null, manifest, main, List.of(), List.of(), null,
				(key, name) -> true, true, Set.of(""), Set.of(), Set.of(),
				Set.of(), Set.of(), Set.of(), List.of(), List.of(), null),
				Wording.AT_ZERO);
	}

	// As a folder's entries are taken.
	private static List<Reading.Entry> sorted(List<Reading.Entry> entries) {
		return NameOrder.sort(entries, Reading.Entry::name);
	}
}
