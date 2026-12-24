package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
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

	// Without a README: one list without a heading.
	@Test
	public void aFolderAsItIs() {
		List<Listing.Section> sections = list(entries("b.frag", "x.md",
				"a.frag"), "", List.of());
		assertEquals(1, sections.size());
		assertNull(sections.get(0).heading());
		assertEquals(List.of("a.frag", "b.frag", "x.md"),
				names(sections.get(0)));
	}

	// Place for place the same, whatever it says without a heading; its
	// words stand at what it links, a file that is gone nowhere.
	@Test
	public void aReadmeWithoutAHeadingMovesNothing() {
		List<Reading.Entry> entries = entries("a.frag", "b.frag", "c.frag",
				"d.frag", "e.frag", "f.frag", "g.frag", "h.frag", "i.frag",
				"README.md");
		List<String> plain = names(list(entries, "", List.of()).get(0));
		for (String readme : new String[]{"# Title\n", "\n\n",
				"# Title\n\nWords.\n\n- [H](h.frag) Adds the glow\n" +
						"- [Gone](gone.frag) Not there any more\n"}) {
			List<Listing.Section> sections = list(entries, readme,
					List.of());
			assertEquals(1, sections.size());
			assertEquals(plain, names(sections.get(0)));
			Row h = sections.get(0).rows().get(7);
			String line = readme.contains("glow") ? "Adds the glow" : "date";
			assertEquals(line, h.detail());
			assertEquals(line, h.picture().under());
		}
	}

	// What it holds is in its line in any order, after the day where that
	// orders the list; its tile has room for the day alone.
	@Test
	public void aFolderSaysWhatItsOrderDoesNot() {
		Holdings holdings = new Holdings();
		holdings.put(Map.of("F", Holdings.hold(new Contents("", List.of(
				new OpenProject.Item(path("F"), true, 0, 1),
				new OpenProject.Item(path("F/a.frag"), false, 9, 5)))
				.of("F"), at -> null)));
		for (Order order : Order.values()) {
			Row row = FolderListing.sections(new FolderListing.Facts(ROOT,
					order, Reading.started().listed(List.of(
							new Reading.Entry("F", true, 1))), Map.of(),
					null, null, null, Readme.Links.NONE, List.of(), null,
					(key, name) -> null, true, Set.of(""), Set.of(),
					Set.of(), Set.of(), Set.of(), Set.of(), List.of(),
					List.of(), holdings), Wording.AT_ZERO).get(0).rows()
					.get(0);
			assertEquals(order == Order.CHANGED ? "date" : "1 shaders",
					row.picture().under());
			assertEquals(order == Order.CHANGED
					? "date \u00b7 1 shaders \u00b7 a.frag"
					: "1 shaders \u00b7 a.frag", row.detail());
			assertEquals(1, row.changed());
		}
	}

	@Test
	public void theReadmeGivesHeadingsOrderAndLines() {
		List<Listing.Section> sections = list(entries("a.frag", "b.frag",
				"c.frag", "README.md"), """
				## Start
				- [B](b.frag) The second
				- [A](a.frag)
				""", List.of());
		assertEquals("Start", sections.get(0).heading());
		assertEquals(List.of("b.frag", "a.frag"), names(sections.get(0)));
		assertEquals("The second", sections.get(0).rows().get(0).detail());
		assertEquals("The second",
				sections.get(0).rows().get(0).picture().under());
		// What it does not name is under a line, in its order.
		assertEquals(2, sections.size());
		assertEquals(Listing.Section.LINE, sections.get(1).heading());
		assertEquals(List.of("c.frag", "README.md"), names(sections.get(1)));
	}

	// A README that links itself appears once, where it links itself.
	@Test
	public void aReadmeThatLinksItselfAppearsOnce() {
		List<Listing.Section> sections = list(entries("a.frag",
				"README.md"), """
				## Notes
				- [About](README.md)
				- [A](a.frag)
				""", List.of());
		assertEquals(1, sections.size());
		assertEquals(List.of("README.md", "a.frag"), names(sections.get(0)));
	}

	// Links before the first heading stay in the list.
	@Test
	public void linksBeforeTheFirstHeadingStayWhereTheyAre() {
		List<Listing.Section> sections = list(entries("a.frag", "b.frag",
				"c.frag"), """
				- [C](c.frag) First of all
				## Then
				- [A](a.frag)
				""", List.of());
		assertEquals("Then", sections.get(0).heading());
		assertEquals(List.of("a.frag"), names(sections.get(0)));
		assertEquals(List.of("b.frag", "c.frag"), names(sections.get(1)));
		assertEquals("First of all", sections.get(1).rows().get(1).detail());
	}

	// In a folder of more than a page, a linked file past the first
	// page is in its section, and pages count only the rest.
	@Test
	public void linkedFilesStayInTheirSectionAcrossPages() {
		List<String> names = new ArrayList<>();
		for (int i = 0; i < 450; ++i) {
			names.add(String.format("f%03d.frag", i));
		}
		List<Listing.Section> sections = list(entries(names.toArray(
				new String[0])), """
				## Late
				- [Last](f449.frag)
				""", List.of());
		assertEquals(List.of("f449.frag"), names(sections.get(0)));
		List<Row> rest = sections.get(1).rows();
		assertEquals(Reading.PAGE + 1, rest.size());
		Row more = rest.get(rest.size() - 1);
		assertEquals(Row.Kind.MORE, more.kind());
		assertEquals("200 of 449", more.detail());
	}

	// A link to a file that is not there, and a second link to one that
	// is, change nothing.
	@Test
	public void missingAndDuplicateLinksChangeNothing() {
		List<Listing.Section> sections = list(entries("a.frag", "b.frag"),
				"""
				## Gone
				- [X](gone.frag)
				## Here
				- [A](a.frag) first
				- [A again](a.frag) second
				""", List.of());
		assertEquals(2, sections.size());
		assertEquals("Here", sections.get(0).heading());
		assertEquals(List.of("a.frag"), names(sections.get(0)));
		assertEquals("first", sections.get(0).rows().get(0).detail());
		assertEquals(List.of("b.frag"), names(sections.get(1)));
		assertTrue(list(entries("a.frag"), "## Only\n- [X](x.frag)\n",
				List.of()).size() == 1);
	}

	// What the manifest names is the main shader, main.frag then one of
	// the others; an invalid manifest says why.
	// The manifest names a file that is not there: main.frag does not run,
	// and is one like the others.
	@Test
	public void aMainFragThatDoesNotRunIsNoMainShader() {
		List<Row> rows = FolderListing.sections(new FolderListing.Facts(
				ROOT, Order.BY_NAME, Reading.started().listed(entries(
				"a.frag", "main.frag", "shader-project.json")), Map.of(),
				null, "Runs gone.frag", null, Readme.Links.NONE, List.of(),
				null, (key, name) -> null, true, Set.of(""), Set.of(),
				Set.of(), Set.of(), Set.of(), Set.of(), List.of(), List.of(),
				null), Wording.AT_ZERO).get(0).rows();
		assertEquals("a.frag", rows.get(0).name());
		assertEquals("date", rows.get(1).detail());
	}

	@Test
	public void theShaderOfTheManifestStandsFirst() {
		List<Listing.Section> sections = FolderListing.sections(
				new FolderListing.Facts(ROOT, Order.BY_NAME,
						Reading.started().listed(entries("blur.frag",
								"main.frag", "shader-project.json", "z.frag")),
						Map.of(), null, "Runs z.frag",
						"z.frag", Readme.Links.NONE, List.of(), "main.frag",
						(key, name) -> null, true, Set.of(""), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), List.of(), List.of(), null),
				Wording.AT_ZERO);
		assertEquals(1, sections.size());
		List<Row> rows = sections.get(0).rows();
		assertEquals(List.of("z.frag", "blur.frag", "main.frag",
				"shader-project.json"), names(sections.get(0)));
		assertEquals("Main shader", rows.get(0).detail());
		assertEquals("date", rows.get(2).detail());
		assertEquals("Runs z.frag", rows.get(3).detail());
	}

	// The main.frag of a folder inside is that folder's, listed once.
	@Test
	public void theMainShaderOfAFolderInside() {
		List<Listing.Section> sections = FolderListing.sections(
				facts(ROOT.enter("in"), Reading.started().listed(entries(
						"a.frag", "main.frag")), Set.of(), Set.of(),
						Set.of()), Wording.AT_ZERO);
		assertEquals(List.of("main.frag", "a.frag"), names(sections.get(0)));
		assertEquals("Main shader", sections.get(0).rows().get(0).detail());
	}

	// A link with nothing after it takes the next line that is text as
	// its line: indented or not, after blank lines; never a heading, a
	// list item or a link, and never a line of the next entry.
	@Test
	public void aLineBelowTheLinkIsItsLine() {
		List<Listing.Section> sections = list(entries("a.frag", "b.frag",
				"c.frag", "d.frag", "e.frag"), """
				## Start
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
		assertNull(sections.get(0).heading());
		Row other = sections.get(0).rows().get(2);
		assertEquals("other.frag", other.name());
		assertEquals(Row.Picture.Spoken.SHADER_NOT_RUN,
				other.picture().spoken());
	}

	// The examples: each subject and each example has its README's line.
	@Test
	public void theExamplesSayWhatTheyAre() throws IOException {
		File root = ExamplesTest.folder();
		List<Row> top = list(entriesOf(root), text(
				new File(root, "README.md")), List.of()).get(0).rows();
		assertEquals(Explore.SUBJECTS.size() + 1, top.size());
		for (Row subject : top) {
			if (subject.kind() != Row.Kind.FOLDER) {
				continue;
			}
			assertNotEquals("date", subject.detail());
			File dir = new File(root, subject.name());
			for (Row row : list(entriesOf(dir), text(new File(dir,
					"README.md")), List.of()).get(0).rows()) {
				if (row.kind() == Row.Kind.FOLDER) {
					assertNotEquals(row.name(), "date", row.detail());
				}
			}
		}
	}

	private static List<Reading.Entry> entriesOf(File dir) {
		List<Reading.Entry> entries = new ArrayList<>();
		for (File file : dir.listFiles()) {
			entries.add(new Reading.Entry(file.getName(),
					file.isDirectory(), 0));
		}
		return entries;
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
		return FolderListing.sections(new FolderListing.Facts(ROOT,
				Order.BY_NAME, Reading.started().listed(entries), Map.of(),
				null, null, TilesTest.main(ROOT, entries), Readme.links(readme, names), used, null, (key, name) -> null, true, Set.of(""), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), List.of(), List.of(), null), Wording.AT_ZERO);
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
				new Reading.Entry("main.frag", false, 1),
				new Reading.Entry("lib", true, 1));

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
		assertEquals(List.of("main.frag", "lib"), names(sections.get(1)));
		assertEquals(Set.of(Row.Mark.UNSAVED, Row.Mark.CHANGED_OUTSIDE),
				sections.get(1).rows().get(1).marks());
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
		return new FolderListing.Facts(level, Order.BY_NAME, reading,
				Map.of(), null, null, TilesTest.main(level, reading.entries()),
				Readme.Links.NONE, List.of(), null,
				(key, name) -> null, true, Set.of(""), Set.of(), unsaved, outside, gone, Set.of(), List.of(), List.of(), null);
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

	// A manifest's entry in a folder below is the main shader too, named
	// by its path from the root (from a review's probe).
	@Test
	public void aManifestsShaderInAFolderBelowStandsFirst() {
		List<Listing.Section> sections = FolderListing.sections(
				new FolderListing.Facts(ROOT, Order.BY_NAME,
						Reading.started().listed(List.of(
								new Reading.Entry("passes", true))),
						Map.of(), null, null, "passes/main.frag", Readme.Links.NONE,
						List.of(), null, (key, name) -> null, true,
						Set.of(""), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), List.of(), List.of(), null), Wording.AT_ZERO);
		assertEquals(1, sections.size());
		Row row = sections.get(0).rows().get(0);
		assertEquals("passes/main.frag", row.key());
		assertEquals("passes/main.frag", row.name());
		assertEquals("Main shader", row.detail());
		assertEquals("passes", sections.get(0).rows().get(1).name());
	}
}
