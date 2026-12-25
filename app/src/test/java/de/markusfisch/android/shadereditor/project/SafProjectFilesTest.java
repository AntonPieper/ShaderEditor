package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.project.ProjectFiles.Content;
import de.markusfisch.android.shadereditor.project.ProjectFiles.Failed;
import de.markusfisch.android.shadereditor.project.ProjectStore.Entries;
import de.markusfisch.android.shadereditor.project.ProjectStore.Entry;
import de.markusfisch.android.shadereditor.project.ProjectStore.Unlisted;

public class SafProjectFilesTest {
	// An e with acute accent, composed and decomposed.
	private static final String COMPOSED = "caf\u00e9.glsl";
	private static final String DECOMPOSED = "cafe\u0301.glsl";

	private final FakeDocuments documents = new FakeDocuments();
	private final SafProjectFiles files = new SafProjectFiles(documents,
			documents.root.id);

	@Test
	public void readsContentAbsentAndFailed() {
		documents.put("main.frag", "void main() {}");
		documents.folder("folder");
		Content content = (Content) files.read(path("main.frag"));
		assertEquals("void main() {}", text(content.bytes()));
		assertTrue(content.revision().startsWith("sha256:"));
		assertNull(files.read(path("missing.glsl")));
		assertNull(files.read(path("missing/main.frag")));
		assertNull(files.read(path("main.frag/main.frag")));
		assertEquals(new Failed(Said.of(Said.Kind.IS_A_FOLDER)), files.read(path("folder")));
	}

	@Test
	public void refusesAFileOverTheLimitAsked() {
		documents.put("main.frag", "void main() {}");

		assertEquals(new Failed(ProjectFiles.TOO_LARGE),
				files.read(path("main.frag"), 13));
		assertEquals("void main() {}", text(((Content) files.read(
				path("main.frag"), 14)).bytes()));
	}

	@Test
	public void doesNotOverwriteAFileTooLargeToHaveBeenRead() {
		documents.put("big.glsl", new String(new char[(int) de.markusfisch
				.android.shadereditor.editor.Document.MAX_BYTES + 1]));
		SafProjectFiles writable = new SafProjectFiles(documents,
				documents.root.id, true);

		ProjectStore.Change change = writable.write(path("big.glsl"),
				new byte[]{'x'}, "sha256:any");

		assertEquals(ProjectStore.Refusal.CONFLICT,
				((ProjectStore.Refused) change).refusal());
	}

	@Test
	public void openingReadsNothingAndAPathReadsOnlyItsWay() {
		for (int i = 0; i < 100; ++i) {
			documents.put("big/file" + i + ".glsl", "");
		}
		FakeDocuments.Node main = documents.put("a/b/main.frag", "main");
		String a = documents.folder("a").id;
		String b = documents.folder("a/b").id;
		documents.calls.clear();
		SafProjectFiles opened = new SafProjectFiles(documents,
				documents.root.id);
		assertEquals(List.of(), documents.calls);
		assertEquals("main", read(opened, "a/b/main.frag"));
		assertEquals(List.of("children " + documents.root.id,
				"children " + a, "children " + b, "read " + main.id),
				documents.calls);
	}

	@Test
	public void openingAListedFileIsOneCall() {
		FakeDocuments.Node main = documents.put("a/b/main.frag", "main");
		FakeDocuments.Node c = documents.folder("a/b/c");
		files.list(null);
		files.list(path("a"));
		files.list(path("a/b"));
		documents.calls.clear();

		assertEquals("main", read(files, "a/b/main.frag"));
		files.list(path("a/b/c"));

		assertEquals(List.of("read " + main.id, "children " + c.id),
				documents.calls);
	}

	@Test
	public void findsAFileReplacedSinceTheListing() {
		FakeDocuments.Node old = documents.put("lib/common.glsl", "old");
		files.list(path("lib"));
		documents.nodes.remove(old.id);
		documents.put("lib/common.glsl", "new");
		documents.put("lib/added.glsl", "added");

		assertEquals("new", read(files, "lib/common.glsl"));
		assertEquals("added", read(files, "lib/added.glsl"));
	}

	@Test
	public void forgettingListingsFindsRenamesMadeElsewhere() {
		FakeDocuments.Node main = documents.put("main.frag", "main");
		files.list(null);
		main.name = "renamed.glsl";

		files.forgetListings();

		assertNull(files.read(path("main.frag")));
		assertEquals("main", read(files, "renamed.glsl"));
	}

	@Test
	public void listingAFolderAgainForgetsFoldersReplacedInIt() {
		FakeDocuments.Node old = documents.put("lib/sub/a.glsl", "old");
		files.list(path("lib/sub"));
		old.parent.parent.name = "moved";
		documents.put("lib/sub/a.glsl", "new");
		documents.put("kept/b.glsl", "kept");
		files.list(path("kept"));

		files.list(null);

		assertEquals("new", read(files, "lib/sub/a.glsl"));
		documents.calls.clear();
		assertEquals("kept", read(files, "kept/b.glsl"));
		assertEquals(1, documents.calls.size());
	}

	@Test
	public void revisionChangesWithTheBytes() {
		documents.put("a.glsl", "same");
		documents.put("b.glsl", "same");
		FakeDocuments.Node c = documents.put("c.glsl", "other");
		String revision = revision("a.glsl");
		assertEquals(revision, revision("b.glsl"));
		assertNotEquals(revision, revision("c.glsl"));
		c.bytes = "same".getBytes(StandardCharsets.UTF_8);
		assertEquals(revision, revision("c.glsl"));
	}

	@Test
	public void listsEntriesWithVersionControlFolders() {
		documents.put("main.frag", "");
		documents.put("assets/noise.png", "");
		documents.put(".git/config", "");
		documents.put(DECOMPOSED, "");
		assertEquals(Set.of("main.frag", "assets/", ".git/", COMPOSED),
				names(null));
		assertEquals(Set.of("noise.png"), names("assets"));
		assertNull(files.list(path("missing")));
		assertEquals(new Unlisted(Said.of(Said.Kind.NOT_A_FOLDER)),
				files.list(path("main.frag")));
		assertFalse(ProjectPath.parse(".git/config").isSuccess());
	}

	@Test
	public void listsSizeAndTimeOfLastChangeWithoutReading() {
		documents.put("main.frag", "void main() {}").modified = 1234;
		documents.put("lib/common.glsl", "");
		documents.calls.clear();

		Entries entries = (Entries) files.list(null);

		assertEquals(Set.of(new Entry("main.frag", false, 14, 1234),
						new Entry("lib", true)),
				Set.copyOf(entries.entries()));
		assertEquals(List.of("children " + documents.root.id),
				documents.calls);
	}

	@Test
	public void namesDifferingInCaseAreDifferentPaths() {
		documents.put("Main.frag", "upper");
		assertNull(files.read(path("main.frag")));
		documents.put("main.frag", "lower");
		assertEquals("upper", read(files, "Main.frag"));
		assertEquals("lower", read(files, "main.frag"));
	}

	@Test
	public void decomposedNamesMatchComposedPaths() {
		documents.put("lib/" + DECOMPOSED, "text");
		assertEquals("text", read(files, "lib/" + COMPOSED));
	}

	@Test
	public void namesThatNormalizeAlikeFailToRead() {
		documents.put(DECOMPOSED, "decomposed");
		documents.put(COMPOSED, "composed");
		documents.put("lib/" + DECOMPOSED + "/a.glsl", "");
		documents.put("lib/" + COMPOSED + "/a.glsl", "");
		assertEquals(new Failed(
				Said.of(Said.Kind.TWO_NAMED, COMPOSED)),
				files.read(path(COMPOSED)));
		assertEquals(new Failed(
				Said.of(Said.Kind.TWO_NAMED, COMPOSED)),
				files.read(path("lib/" + COMPOSED + "/a.glsl")));
		assertEquals(3, ((Entries) files.list(null)).entries().size());
	}

	@Test
	public void lostPermissionFails() {
		documents.put("main.frag", "");
		documents.failure = new SecurityException("revoked");
		Failed lost = new Failed(Said.of(Said.Kind.LOST_FOLDER));
		assertEquals(lost, files.read(path("main.frag")));
		assertEquals(new Unlisted(Said.of(Said.Kind.LOST_FOLDER)),
				files.list(null));
		assertEquals(SafProjectFiles.LOST_FOLDER, files.check().english());
	}

	@Test
	public void vanishedDocumentsFail() {
		FakeDocuments.Node main = documents.put("main.frag", "");
		documents.nodes.remove(main.id);
		assertNull(files.read(path("main.frag")));
		documents.nodes.remove(documents.root.id);
		Failed gone = new Failed(Said.of(Said.Kind.NO_LONGER_THERE));
		assertEquals(gone, files.read(path("main.frag")));
		assertEquals(new Unlisted(Said.of(Said.Kind.NO_LONGER_THERE)),
				files.list(null));
		assertEquals("it is no longer available",
				files.check().english());
		documents.failure = new FileNotFoundException("doc1");
		assertEquals(gone, files.read(path("main.frag")));
	}

	@Test
	public void providerExceptionsFail() {
		documents.failure = new IOException("disk");
		assertEquals(new Unlisted(Said.of(Said.Kind.IO_ERROR_SAYS, "disk")),
				files.list(null));
		documents.failure = new IllegalStateException("crashed");
		assertEquals(new Failed(
				Said.of(Said.Kind.STORAGE_FAILED_SAYS, "crashed")),
				files.read(path("main.frag")));
		documents.failure = new UnsupportedOperationException();
		assertEquals(new Unlisted(Said.of(Said.Kind.STORAGE_FAILED)), files.list(null));
	}

	@Test
	public void checksTheRoot() {
		assertNull(files.check());
		FakeDocuments.Node file = documents.put("main.frag", "");
		assertEquals("it is not a folder", new SafProjectFiles(documents,
				file.id).check().english());
	}

	private String revision(String path) {
		return ((Content) files.read(path(path))).revision();
	}

	private Set<String> names(String folder) {
		Set<String> names = new TreeSet<>();
		for (Entry entry : ((Entries) files.list(folder != null
				? path(folder)
				: null)).entries()) {
			names.add(entry.name() + (entry.folder() ? "/" : ""));
		}
		return names;
	}

	private static String read(ProjectFiles files, String path) {
		return text(((Content) files.read(path(path))).bytes());
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private static String text(byte[] bytes) {
		return new String(bytes, StandardCharsets.UTF_8);
	}
}
