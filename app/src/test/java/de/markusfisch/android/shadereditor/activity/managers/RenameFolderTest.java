package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.HostDirectives;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** A folder renamed, with the lines of what runs that name files in it. */
public class RenameFolderTest {
	private static final String END = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";
	private static final String MAIN = "#pragma se input \"bits/other.frag\" // o\n" +
			"uniform sampler2D other;\n" +
			"#include \"bits/inc.glsl\"\n" +
			"#include \"bits2/near.glsl\"\n" +
			"#include \"fx/bits/deep.glsl\"\n" + END;
	// Names a file beside it, one in its folder by a way out and in, and
	// one outside.
	private static final String OTHER = "#include \"more.glsl\"\n" +
			"#include \"../bits/inc2.glsl\"\n" +
			"#include \"../lib.glsl\"\n" +
			"uniform sampler2D other;\n" + END;

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private ProjectOnDisk disk;
	private OpenProject project;
	private RenameReferences.Rename rename;
	private int done;

	@Test
	public void theLinesThatNameAFileUnderItChangeAsOneStep()
			throws IOException {
		open();
		rename("bits", "pieces", true);

		assertEquals(MAIN.replace("\"bits/", "\"pieces/"), text("main.frag"));
		assertEquals(1, done);
		assertEquals(Set.of(path("main.frag"), path("pieces/other.frag")),
				project.unsaved());
	}

	@Test
	public void aNameThatOnlyStartsAlikeStays() throws IOException {
		open();
		rename("bits", "pieces", true);
		assertTrue(text("main.frag").contains("\"bits2/near.glsl\""));
		assertTrue(text("main.frag").contains("\"fx/bits/deep.glsl\""));
		assertNull(project.document(path("bits2/near.glsl")));
	}

	// The lines of a file under it that name files under it stay true; one
	// that leaves it and comes in again changes, with no box checked.
	@Test
	public void theFilesUnderItKeepWhatTheyName() throws IOException {
		open();
		rename("bits", "pieces", false);

		// What names it from outside is the user's to say.
		assertNull(project.document(path("main.frag")));
		assertEquals(OTHER.replace("../bits/inc2.glsl", "inc2.glsl"),
				text("pieces/other.frag"));
		assertEquals(Set.of(path("pieces/other.frag")), project.unsaved());
	}

	@Test
	public void theLinesAreOnlyThoseTheLastBuildRead() throws IOException {
		open();
		List<HostDirectives.Reference> named = project.references(
				path("bits"));
		assertEquals(2, named.size());
		for (HostDirectives.Reference reference : named) {
			assertEquals(path("main.frag"), reference.file());
		}
		assertTrue(project.reads(path("bits")));
		assertEquals(1, project.references(path("bits2")).size());
		assertTrue(project.references(path("bit")).isEmpty());
	}

	@Test
	public void aFolderInAFolderKeepsItsPlace() throws IOException {
		open();
		rename("fx/bits", "fx/pieces", true);
		assertEquals(MAIN.replace("fx/bits/", "fx/pieces/"),
				text("main.frag"));
	}

	@Test
	public void unsavedTextOfAFileUnderItGoesWithItsLines()
			throws IOException {
		open();
		project.load(path("bits/other.frag"), -1, problem -> {
		});
		disk.settle();
		project.document(path("bits/other.frag")).replace(0, 0,
				Text.of("// mine\n"));
		rename("bits", "pieces", true);
		assertEquals("// mine\n" + OTHER.replace("../bits/inc2.glsl",
				"inc2.glsl"), text("pieces/other.frag"));
	}

	@Test
	public void undoTakesBackThePlaceAndEveryLine() throws IOException {
		open();
		rename("bits", "pieces", true);

		assertNull(RenameReferences.changedSince(rename));
		takeBack();

		assertTrue(disk.has("bits/other.frag"));
		assertFalse(disk.has("pieces/other.frag"));
		assertEquals(MAIN, text("main.frag"));
		assertEquals(OTHER, text("bits/other.frag"));
		assertEquals(Set.of(), project.unsaved());
	}

	@Test
	public void undoIsRefusedOnceAFileOfItWasTypedIn() throws IOException {
		open();
		rename("bits", "pieces", true);
		project.document(path("pieces/other.frag")).replace(0, 0,
				Text.of("// mine\n"));
		assertEquals(path("pieces/other.frag"),
				RenameReferences.changedSince(rename));
	}

	// Neither a file that names nothing nor a text no build read is changed.
	@Test
	public void noBuildSeesTheFolderRenamedAndItsLinesNot()
			throws IOException {
		open();
		List<OpenProject.Build> builds = disk.buildOnChange();
		rename("bits", "pieces", true);

		assertFalse(builds.isEmpty());
		for (OpenProject.Build build : builds) {
			assertEquals(text("main.frag"),
					build.texts().get(path("main.frag")).toString());
			assertEquals(text("pieces/other.frag"),
					build.texts().get(path("pieces/other.frag")).toString());
		}
		assertNull(project.document(path("bits2/near.glsl")));
	}

	// What the dialog says: each file once, its lines ascending, three lines
	// in all.
	@Test
	public void theDialogNamesEachFileOnceWithItsLinesAscending() {
		assertEquals("[mine.frag=[7]]+0", said(r("mine.frag", 7)));
		assertEquals("[mine.frag=[6, 7]]+0",
				said(r("mine.frag", 7), r("mine.frag", 6)));
		assertEquals("[mine.frag=[6], other.frag=[2]]+0",
				said(r("mine.frag", 6), r("other.frag", 2)));
		// The files stay as the build read them, not in order of lines.
		assertEquals("[mine.frag=[6, 7], other.frag=[2]]+0",
				said(r("mine.frag", 7), r("other.frag", 2),
						r("mine.frag", 6)));
		assertEquals("[mine.frag=[6, 7, 9]]+4",
				said(r("mine.frag", 9), r("mine.frag", 7), r("mine.frag", 6),
						r("mine.frag", 10), r("mine.frag", 11),
						r("mine.frag", 12), r("mine.frag", 13)));
		assertEquals("[a.frag=[1, 2], b.frag=[5]]+2",
				said(r("a.frag", 2), r("b.frag", 5), r("a.frag", 1),
						r("b.frag", 6), r("c.frag", 1)));
	}

	private static String said(HostDirectives.Reference... references) {
		RenameReferences.Shown shown = RenameReferences.shown(
				List.of(references), 3);
		return shown.files().entrySet().stream().map(e ->
				e.getKey() + "=" + e.getValue()).toList() + "+" +
				shown.more();
	}

	private static HostDirectives.Reference r(String file, int line) {
		return new HostDirectives.Reference(path("bits/x.glsl"), path(file),
				line);
	}

	private void open() throws IOException {
		disk = new ProjectOnDisk(temp.getRoot(), "main.frag", MAIN,
				"bits/other.frag", OTHER, "bits/more.glsl", "float a;\n",
				"bits/inc.glsl", "float b;\n", "bits/inc2.glsl",
				"float c;\n", "bits2/near.glsl", "float d;\n",
				"fx/bits/deep.glsl", "float e;\n", "lib.glsl", "float f;\n");
		project = disk.project;
		disk.build(path("main.frag"));
	}

	// As the drawer does.
	private void rename(String at, String target, boolean follow) {
		ProjectPath from = path(at);
		ProjectPath to = path(target);
		List<HostDirectives.Reference> named = follow
				? project.references(from)
				: List.of();
		rename = new RenameReferences.Rename("key", project, from, to);
		RenameReferences.load(project, named, rename, () ->
				project.rename(from, to, moved ->
						RenameReferences.change(project, named, from, to,
								rename, () -> ++done)));
		disk.settle();
	}

	private void takeBack() {
		RenameReferences.takeBack(rename, moved -> {
		});
		disk.settle();
	}

	private String text(String path) {
		return project.document(path(path)).text().toString();
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
