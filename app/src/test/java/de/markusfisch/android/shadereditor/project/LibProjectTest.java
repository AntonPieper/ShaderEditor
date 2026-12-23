package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.List;

// What a rename writes beside a main.frag, what Delete, Move and the row
// menu know of <...> lines.
public class LibProjectTest {
	private static final String END = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();
	private final Steps steps = new Steps();

	private OpenProject open(ProjectStore store, String id)
			throws IOException {
		ProjectSessions sessions = new ProjectSessions(temp.newFolder());
		return OpenProject.open(sessions.open(new ProjectSessions.Locator(
						ProjectSessions.Kind.DIRECTORY, id)), store, null, null,
				sessions, steps.worker, steps.main, steps.timers,
				OpenProject.MAX_BUDGET, null);
	}

	private void rename(OpenProject project, String from, String to) {
		OpenProject.Moved[] told = {null};
		project.rename(path(from), path(to), moved -> told[0] = moved);
		steps.settle();
		assertTrue("" + told[0], told[0] instanceof OpenProject.Renamed);
	}

	private OpenProject.Readers readers(OpenProject project, String path) {
		OpenProject.Readers[] told = {null};
		project.readers(path(path), () -> true, read -> told[0] = read);
		steps.settle();
		return told[0];
	}

	private static void write(ProjectStore store, String... files) {
		for (int i = 0; i < files.length; i += 2) {
			assertFalse(store.write(path(files[i]), files[i + 1].getBytes(),
					null) instanceof ProjectStore.Refused);
		}
	}

	private static List<ProjectDiagnostic> errors(ProjectStore store,
			String entry) {
		return Preparation.prepare(store, path(entry), ProjectLimits.DEFAULT,
				BuiltinNames.ALL).diagnostics();
	}

	@Test
	public void aRenameAtTheAppsTopWritesNoManifest() throws IOException {
		File root = temp.newFolder();
		ProjectStore store = DirectoryProjectFiles.own(root);
		write(store, "main.frag", END, "lib/old.glsl", "float o;\n");
		rename(open(store, root.getPath()), "main.frag", "Sunset.frag");
		assertFalse(new File(root, "shader-project.json").exists());
	}

	// The text is the one Share puts into a ZIP (ProjectManifest.standIn).
	@Test
	public void aManifestTheRenameDidNotWriteOutlivesRenameAndUndo()
			throws IOException {
		File root = temp.newFolder();
		ProjectStore store = new DirectoryProjectFiles(root);
		write(store, "blur.frag", END, "shader-project.json",
				"{\"entry\": \"blur.frag\"}\n");
		OpenProject project = open(store, root.getPath());
		rename(project, "blur.frag", "main.frag");
		rename(project, "main.frag", "blur.frag");
		assertTrue(new File(root, "shader-project.json").exists());
	}

	@Test
	public void deletingTheMarkerNamesAShaderThatNeedsItThroughAnInclude()
			throws IOException {
		File root = temp.newFolder();
		ProjectStore store = new DirectoryProjectFiles(root);
		write(store, "main.frag", END, "lib/n/x.glsl", "float x;\n",
				"passes/blur.frag", "#include \"common.glsl\"\n" + END,
				"passes/common.glsl", "#include <n/x.glsl>\n");
		OpenProject.Readers told = readers(open(store, root.getPath()),
				"main.frag");
		assertTrue("users " + told.users(),
				told.users().contains(path("passes/blur.frag")));
	}

	@Test
	public void aMarkerMovedAwayIsToldToHaveOtherLibraries()
			throws IOException {
		File root = temp.newFolder();
		ProjectStore store = new DirectoryProjectFiles(root);
		write(store, "Rain/main.frag", "#include <n/x.glsl>\n" + END,
				"Rain/lib/n/x.glsl", "float x;\n");
		OpenProject project = open(store, root.getPath());
		rename(project, "Rain/main.frag", "main.frag");
		Boolean[] told = {null};
		project.otherLibraries(path("Rain/main.frag"), path("main.frag"),
				other -> told[0] = other);
		steps.settle();
		assertTrue(told[0]);
	}

	// The row of a line that a rename did not change offers the new name.
	@Test
	public void theMissingRowUsesTheNewNameOfARenamedFile() {
		HostCompletion.Listing listing = folder -> folder == null
				? List.of(new HostCompletion.Entry("main.frag", false),
						new HostCompletion.Entry("lib", true))
				: List.of(new HostCompletion.Entry("whirl.glsl", false));
		HostCompletion.Missing missing = HostCompletion.missing(
				"#include <n/x.glsl>", path("main.frag"),
				CapturedFiles.NOT_FOUND + "lib/n/x.glsl (<...> looks in x",
				listing);
		assertNotNull(missing);
		// As FileFixes.missing asks.
		assertNotNull(HostCompletion.retarget("#include <n/x.glsl>",
				path("main.frag"), missing.path(), path("lib/n/whirl.glsl"),
				missing.path()));
	}

	@Test
	public void aNameWithAnAngleIsQuoted() {
		HostCompletion.Choice choice = HostCompletion.retarget(
				"#include <n/x.glsl>", path("main.frag"),
				path("lib/n/x.glsl"), path("lib/n/a>b.glsl"),
				path("lib/n/x.glsl"));
		assertEquals("\"lib/n/a>b.glsl\"", choice.text());
	}

	// Files without <...>: 60 folders with 5 files each, and the two rows
	// whose menu looks for who needs them.
	@Test
	public void theMenuOfARowListsNoMoreThanBefore() throws IOException {
		FakeDocuments documents = new FakeDocuments();
		for (int i = 0; i < 300; ++i) {
			documents.put("p" + i % 60 + "/f" + i + ".frag", END);
		}
		documents.put("main.frag", END);
		OpenProject project = open(new SafProjectFiles(documents,
				documents.root.id, true), "saf");
		steps.settle();
		for (String row : new String[]{"p1/f1.frag", "main.frag"}) {
			documents.calls.clear();
			readers(project, row);
			long listed = documents.calls.stream().filter(
					call -> call.startsWith("children")).count();
			assertTrue(row + " listings " + listed, listed <= 130);
		}
	}

	private static final String NEWER_VALUE = "{\"entry\": \"a.frag\",\n" +
			" \"libraries\": {\"noise\": {\"id\": 1}}}";

	// In the app's library, where a folder is a project of its own, and at
	// the top of a folder; no other folder's manifest says anything.
	@Test
	public void theWarningOfTheRunningProjectsManifestIsTold()
			throws IOException {
		for (String folder : new String[]{"Lib1/", ""}) {
			File root = temp.newFolder();
			ProjectStore store = folder.isEmpty()
					? new DirectoryProjectFiles(root)
					: DirectoryProjectFiles.own(root);
			write(store, folder + "a.frag", END,
					folder + "shader-project.json", NEWER_VALUE);
			if (!folder.isEmpty()) {
				write(store, "Other/a.frag", END,
						"Other/shader-project.json", NEWER_VALUE);
			}
			OpenProject project = open(store, root.getPath());
			ProjectPath entry = path(folder + "a.frag");
			ProjectPath manifest = path(folder + "shader-project.json");
			project.runThisFile(entry);
			OpenProject.Build[] built = {null};
			project.prepare(BuiltinNames.ALL, build -> built[0] = build);
			steps.settle();
			List<ProjectDiagnostic> told =
					built[0].preparation().diagnostics();
			assertEquals(told.toString(), 1, told.size());
			assertEquals(manifest, told.get(0).file());
			assertEquals(2, told.get(0).line());
			for (ProjectPath shown : new ProjectPath[]{entry, manifest}) {
				assertTrue(shown.toString(), told.get(0).isAbout(shown,
						project.running(), project::reads));
			}
			assertFalse(project.reads(path("Other/shader-project.json")));
		}
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
