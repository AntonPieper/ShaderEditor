package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// #include <...>: SPEC 8, from lib/ of the project folder.
public class LibIncludeTest {
	private static final String MAIN = "void main() {}\n";
	private static final String USES = "#include <n/x.glsl>\n" + MAIN;

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void angleLooksInLibOfTheProjectFolderFromEveryFile() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("Rain/main.frag", "#include <noise/simplex.glsl>\n" +
						MAIN)
				.put("Rain/passes/blur.frag",
						"#include <noise/simplex.glsl>\n" + MAIN)
				.put("Rain/passes/blur.vert",
						"#include <noise/simplex.glsl>\n" + MAIN)
				.put("Rain/lib/noise/simplex.glsl", "float simplex;\n");
		for (String entry : new String[]{"Rain/main.frag",
				"Rain/passes/blur.frag", "Rain/passes/blur.vert"}) {
			SourceAssembly assembly = assemble(files, entry);
			assertEquals(List.of(), assembly.diagnostics());
			assertEquals("float simplex;", assembly.lines().get(0));
			assertEquals(path("Rain/lib/noise/simplex.glsl"),
					assembly.sourceMap().locate(1).file());
		}
	}

	// As "n//x.glsl" is n/x.glsl (SPEC 2).
	@Test
	public void aDoubledSlashIsNoCommentBetweenTheAngles() {
		assertEquals(List.of(), assemble(new MemoryProjectFiles()
				.put("main.frag", "#include <n//x.glsl> // c\n" + MAIN)
				.put("lib/n/x.glsl", "float x;\n"), "main.frag")
				.diagnostics());
	}

	// A passes/main.frag makes passes the project, and the message says why.
	@Test
	public void theNearestMarkerIsTheProjectFolder() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("Rain/main.frag", MAIN)
				.put("Rain/passes/main.frag", MAIN)
				.put("Rain/passes/blur.frag", "#include <noise/x.glsl>\n" + MAIN)
				.put("Rain/lib/noise/x.glsl", "float x;\n");
		ProjectDiagnostic error = single(assemble(files,
				"Rain/passes/blur.frag"));
		assertContains(error, "Rain/passes/lib/noise/x.glsl",
				"project folder Rain/passes", "Rain/passes/main.frag");
	}

	@Test
	public void aManifestMarksTheFolderWhateverItSays() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("Rain/shader-project.json", "not json")
				.put("Rain/passes/blur.frag", "#include <n/x.glsl>\n" + MAIN)
				.put("Rain/lib/n/x.glsl", "float x;\n");
		assertEquals(List.of(), assemble(files, "Rain/passes/blur.frag")
				.diagnostics());
	}

	@Test
	public void quotedStaysBesideAndAngleNeverLooksBeside() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#include <beside.glsl>\n" +
						"#include \"noise/x.glsl\"\n" + MAIN)
				.put("beside.glsl", "float b;\n")
				.put("lib/noise/x.glsl", "float x;\n");
		List<ProjectDiagnostic> errors = assemble(files, "main.frag")
				.diagnostics();
		assertEquals(2, errors.size());
		assertContains(errors.get(0), "lib/beside.glsl");
		assertContains(errors.get(1), "File not found: noise/x.glsl");
	}

	// lib/noise/lib/ is never looked at: one lib/ per program.
	@Test
	public void aLibraryUsesTheProjectsLib() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#include <sdf/sdf.glsl>\n" + MAIN)
				.put("lib/sdf/sdf.glsl", "#include <noise/hash.glsl>\n" +
						"#include \"b.glsl\"\n")
				.put("lib/sdf/b.glsl", "float b;\n")
				.put("lib/sdf/main.frag", MAIN)
				.put("lib/sdf/lib/noise/hash.glsl", "float wrong;\n")
				.put("lib/noise/hash.glsl", "float right;\n");
		SourceAssembly assembly = assemble(files, "main.frag");
		assertEquals(List.of(), assembly.diagnostics());
		assertEquals("float right;", assembly.lines().get(0));
		assertFalse(files.readPaths.contains(
				path("lib/sdf/lib/noise/hash.glsl")));
	}

	// Nothing is included once: what the GPU refuses there, it refuses here.
	@Test
	public void angleExpandsEachTimeAsQuotedDoes() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", "#define A\n#include <a/a.glsl>\n" +
						"#include <a/a.glsl>\n" + MAIN)
				.put("lib/a/a.glsl", "float a;\n"), "main.frag");
		assertEquals(List.of(), assembly.diagnostics());
		assertEquals(List.of("#define A", "float a;", "float a;",
				"void main() {}"), assembly.lines().subList(0, 4));
	}

	@Test
	public void refusals() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", "#include <../a.glsl>\n" +
						"#include <n/../../a.glsl>\n" +
						"#include <a.glsl\n" +
						"#include <a.glsl> more\n" +
						"#include <>\n" +
						"#if 0\n#include <no/x.glsl>\n#endif\n" + MAIN)
				.put("a.glsl", "");
		List<ProjectDiagnostic> errors = assemble(files, "main.frag")
				.diagnostics();
		assertEquals(6, errors.size());
		assertContains(errors.get(0), "leaves lib/");
		assertContains(errors.get(1), "leaves lib/");
		assertContains(errors.get(2), "no closing >");
		assertContains(errors.get(3), "more");
		assertContains(errors.get(4), "empty");
		assertContains(errors.get(5), "lib/no/x.glsl");
		assertEquals(7, errors.get(5).line());
	}

	@Test
	public void aFileOfNoProjectHasNoLibraries() throws IOException {
		File own = tree("Sunset.frag", "#include <n/x.glsl>\n" + MAIN,
				"main.frag", MAIN, "lib/n/x.glsl", "float x;\n");
		ProjectDiagnostic error = single(assemble(
				DirectoryProjectFiles.own(own), "Sunset.frag"));
		assertContains(error, "no folder of its own", "Add library");
		// The same tree opened as a folder is a project.
		assertEquals(List.of(), assemble(new DirectoryProjectFiles(own),
				"Sunset.frag").diagnostics());
		// Below the top of the app's storage projects are as anywhere.
		tree(own, "Rain/main.frag", "#include <n/x.glsl>\n" + MAIN,
				"Rain/lib/n/x.glsl", "float x;\n");
		assertEquals(List.of(), assemble(DirectoryProjectFiles.own(own),
				"Rain/main.frag").diagnostics());
		assertContains(single(assemble(new MemoryProjectFiles()
				.put("a/b.frag", "#include <n/x.glsl>\n" + MAIN), "a/b.frag")),
				"no folder of its own");
	}

	// What is prepared from the library of the app, as for its thumbnails.
	@Test
	public void theLibraryOfTheAppIsNoProject() throws IOException {
		File own = tree("Sunset.frag", "#include <n/x.glsl>\n" + MAIN,
				"main.frag", MAIN, "lib/n/x.glsl", "float x;\n");
		Preparation preparation = new Library(own, temp.newFolder())
				.prepareSaved(path("Sunset.frag"), BuiltinNames.ALL);
		assertNull(preparation.plan());
		assertContains(preparation.diagnostics().get(0),
				"no folder of its own");
	}

	@Test
	public void aDocumentOpenedAloneOffersItsFolder() {
		FakeDocuments documents = new FakeDocuments();
		FakeDocuments.Node shader = documents.put("main.frag",
				"#include <n/x.glsl>\n" + MAIN);
		DocumentProjectFiles alone = new DocumentProjectFiles(documents,
				shader.id, shader.name, false);
		assertContains(single(assemble(alone, "main.frag")),
				DocumentProjectFiles.OPEN_FOLDER);
	}

	// A marker that appears nearer, or goes, is told from the build.
	@Test
	public void theMarkerAndThePlacesBeforeItAreUsed() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", MAIN)
				.put("passes/blur.frag", "#include <n/x.glsl>\n" + MAIN)
				.put("lib/n/x.glsl", "float x;\n");
		Preparation preparation = prepare(files, "passes/blur.frag");
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
		assertEquals(Set.of("passes/blur.frag",
				"main.frag", "lib/n/x.glsl"),
				new HashSet<>(used(preparation)));
		// Only existence counts: the marker is not read.
		assertFalse(preparation.files().containsKey(path("main.frag")));
		// The root's manifest is read before the files that are used.
		files.put("shader-project.json", "{\"entry\": \"passes/blur.frag\"}");
		assertTrue(used(prepare(files, "passes/blur.frag"))
				.contains("shader-project.json"));
	}

	@Test
	public void aProjectWithoutAngleReadsWhatItReadBefore() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("passes/blur.frag", "#include \"a.glsl\"\n" + MAIN)
				.put("passes/a.glsl", "")
				.put("main.frag", MAIN);
		assertEquals(List.of("passes/blur.frag", "passes/a.glsl"),
				used(prepare(files, "passes/blur.frag")));
		assertEquals(List.of(path(ProjectManifest.FILE.toString()),
				path("passes/blur.frag"), path("passes/a.glsl")),
				files.readPaths);
	}

	@Test
	public void eachPassUsesTheLibOfItsOwnProject() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("A/main.frag", "#include <n/x.glsl>\n" +
						"#pragma se input \"../B/main.frag\"\n" +
						"uniform sampler2D b;\n" + MAIN)
				.put("A/lib/n/x.glsl", "float inA;\n")
				.put("B/main.frag", "#include <n/x.glsl>\n" + MAIN)
				.put("B/lib/n/x.glsl", "float inB;\n");
		Preparation preparation = prepare(files, "A/main.frag");
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
		assertTrue(preparation.files().containsKey(path("A/lib/n/x.glsl")));
		assertTrue(preparation.files().containsKey(path("B/lib/n/x.glsl")));
	}

	@Test
	public void theSnapshotBuildsFromItsFolderAlone() throws IOException {
		for (String manifest : new String[]{null, "{}",
				"{\"entry\": \"main.frag\"}"}) {
			MemoryProjectFiles files = new MemoryProjectFiles()
					.put("Rain/main.frag", MAIN)
					.put("Rain/passes/blur.frag",
							"#include <n/x.glsl>\n" + MAIN)
					.put("Rain/lib/n/x.glsl", "float x;\n");
			if (manifest != null) {
				files.put("Rain/shader-project.json", manifest);
			}
			snapshotBuilds(files, "Rain/passes/blur.frag");
			// At the root, where the manifest's entry is checked.
			MemoryProjectFiles atRoot = new MemoryProjectFiles()
					.put("main.frag", MAIN)
					.put("passes/blur.frag", "#include <n/x.glsl>\n" + MAIN)
					.put("lib/n/x.glsl", "float x;\n");
			if (manifest != null) {
				atRoot.put("shader-project.json", manifest);
			}
			snapshotBuilds(atRoot, "passes/blur.frag");
			snapshotBuilds(atRoot.put("main.frag",
					"#include <n/x.glsl>\n" + MAIN), "main.frag");
		}
	}

	// A place looked at in vain is not missing from what is shared.
	@Test
	public void sharingListsNoPlaceLookedAtAsMissing() throws Exception {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("passes/blur.frag", "#include <n/x.glsl>\n" + MAIN)
				.put("shader-project.json", "{}")
				.put("lib/n/x.glsl", "float x;\n");
		Sharing sharing = Sharing.of(files, path("passes/blur.frag"),
				path("passes/blur.frag"), BuiltinNames.ALL);
		assertEquals(List.of(), sharing.missing());
		// The marker goes along.
		assertEquals(List.of("lib/n/x.glsl", "passes/blur.frag",
				"shader-project.json"),
				new ArrayList<>(sharing.files().keySet()));
	}

	// A manifest below the root that is there and cannot be read marks the
	// folder; the installed wallpaper must build as what was installed did.
	@Test
	public void snapshotWithAnUnreadableMarkerBuilds() throws IOException {
		MemoryProjectFiles files = rain();
		ProjectPath bad = path("Rain/shader-project.json");
		snapshotBuilds(new ProjectFiles() {
			@Override
			public Read read(ProjectPath path) {
				return path.equals(bad) ? new Failed("permission lost")
						: files.read(path);
			}
		}, "Rain/passes/blur.frag");
	}

	// The root's manifest names a file below that marks its folder, so it is
	// looked at and then read.
	@Test
	public void snapshotWhereTheMarkerIsTheRootsEntry() throws IOException {
		snapshotBuilds(rain().put("shader-project.json",
				"{\"entry\": \"Rain/main.frag\"}"), "Rain/passes/blur.frag");
	}

	@Test
	public void snapshotOfSeveralProjects() throws IOException {
		snapshotBuilds(rain()
				.put("shader-project.json", "{\"entry\": \"a.frag\"}")
				.put("a.frag", "#pragma se input \"Rain/passes/blur.frag\"\n" +
						"uniform sampler2D b;\n#include <n/x.glsl>\n" + MAIN)
				.put("lib/n/x.glsl", "float top;\n"), "a.frag");
	}

	@Test
	public void snapshotWithoutAngleHoldsWhatItHeldBefore()
			throws IOException {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("shader-project.json", "{\"entry\": \"main.frag\"}")
				.put("main.frag", MAIN).put("b.frag", MAIN);
		WallpaperSnapshots.Snapshot snapshot = install(files, "b.frag");
		assertNull(snapshot.files().read(path("shader-project.json")));
		assertNull(snapshot.files().read(path("main.frag")));
	}

	@Test
	public void cycleOfQuotedAndAngle() {
		SourceAssembly assembly = assemble(new MemoryProjectFiles()
				.put("main.frag", "#include <n/a.glsl>\n" + MAIN)
				.put("lib/n/a.glsl", "#include \"b.glsl\"\n")
				.put("lib/n/b.glsl", "#include <n/a.glsl>\n"), "main.frag");
		assertEquals(1, assembly.diagnostics().size());
		assertTrue(assembly.diagnostics().get(0).message()
				.contains("Include cycle"));
	}

	// Look-alikes of the markers and of lib/ mark and find nothing.
	@Test
	public void caseAndLookAlikes() {
		assertEquals(1, assemble(new MemoryProjectFiles()
				.put("R/Main.frag", MAIN).put("R/main.frag.txt", "")
				.put("R/p/b.frag", USES).put("R/lib/n/x.glsl", ""),
				"R/p/b.frag").diagnostics().size());
		assertEquals(1, assemble(new MemoryProjectFiles()
				.put("main.frag", USES).put("Lib/n/x.glsl", "")
				.put("lib/N/x.glsl", ""), "main.frag").diagnostics().size());
	}

	// SPEC 11: the limit counts what is read.
	@Test
	public void markerDoesNotCrossTheLimitOfReads() {
		StringBuilder main = new StringBuilder("#include <n/x.glsl>\n");
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", MAIN).put("lib/n/x.glsl", "");
		// The manifest looked for, entry, x.glsl and 61 more are 64.
		for (int i = 0; i < 61; ++i) {
			main.append("#include \"i").append(i).append(".glsl\"\n");
			files.put("p/i" + i + ".glsl", "");
		}
		files.put("p/b.frag", main + MAIN);
		Preparation at = prepare(files, "p/b.frag");
		assertNotNull(at.diagnostics().toString(), at.plan());
	}

	// What is shown is not what runs reads: a file only looked at.
	@Test
	public void sharingTheMarkerSharesItself() throws IOException {
		MemoryProjectFiles files = rain();
		Sharing sharing = Sharing.of(files, path("Rain/passes/blur.frag"),
				path("Rain/main.frag"), BuiltinNames.ALL);
		assertEquals(path("Rain/main.frag"), sharing.entry());
	}

	// The same for the manifest: before, it was shared alone as text.
	@Test
	public void sharingTheManifestSharesItself() throws IOException {
		MemoryProjectFiles files = rain().put("Rain/shader-project.json",
				"{}");
		assertEquals(path("Rain/shader-project.json"), Sharing.of(files,
				path("Rain/passes/blur.frag"),
				path("Rain/shader-project.json"), BuiltinNames.ALL).entry());
	}

	// What is shared of a pass whose project main.frag marks must build at
	// the receiver, or say that it does not.
	@Test
	public void sharedWithAnUnreadMainBuildsOrSaysSo() throws IOException {
		Sharing sharing = Sharing.of(rain(), path("Rain/passes/blur.frag"),
				path("Rain/passes/blur.frag"), BuiltinNames.ALL);
		MemoryProjectFiles received = new MemoryProjectFiles();
		sharing.files().forEach(received::put);
		assertTrue(prepare(received, "Rain/passes/blur.frag").plan() != null
				|| !sharing.missing().isEmpty());
	}

	// The root's manifest names main.frag, which the pass does not read: at
	// the receiver the entry has to be there.
	@Test
	public void sharedWithAManifestBuilds() throws IOException {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("shader-project.json", "{}").put("main.frag", MAIN)
				.put("passes/blur.frag", USES)
				.put("lib/n/x.glsl", "float x;\n");
		Sharing sharing = Sharing.of(files, path("passes/blur.frag"),
				path("passes/blur.frag"), BuiltinNames.ALL);
		MemoryProjectFiles received = new MemoryProjectFiles();
		sharing.files().forEach(received::put);
		Preparation at = prepare(received, "passes/blur.frag");
		assertNotNull(at.diagnostics().toString(), at.plan());
	}

	// The marker appears nearer, goes and is renamed between two builds.
	@Test
	public void everyBuildLooksAgain() {
		MemoryProjectFiles files = rain();
		files.writable = true;
		assertNotNull(prepare(files, "Rain/passes/blur.frag").plan());
		files.put("Rain/passes/main.frag", MAIN);
		assertNull(prepare(files, "Rain/passes/blur.frag").plan());
		files.rename(path("Rain/passes/main.frag"),
				path("Rain/passes/other.frag"));
		assertNotNull(prepare(files, "Rain/passes/blur.frag").plan());
		files.delete(path("Rain/main.frag"));
		assertNull(prepare(files, "Rain/passes/blur.frag").plan());
	}

	@Test
	public void theBuildNeverAsksWhatTheManifestSaysOfALibrary() {
		MemoryProjectFiles files = rain().put("Rain/shader-project.json",
				"{\"libraries\": {\"gone\": \"anna/gone@1\", " +
						"\"n\": \"../nowhere\"}}");
		assertNotNull(prepare(files, "Rain/passes/blur.frag").plan());
	}

	@Test
	public void aValueOfALaterVersionIsAWarningAndTheShaderRuns() {
		Preparation built = prepare(new MemoryProjectFiles()
				.put("blur.frag", MAIN).put("shader-project.json",
						"{\"entry\": \"blur.frag\", \"libraries\": " +
								"{\"noise\": {\"id\": \"a\"}}}"), "blur.frag");
		assertNotNull(built.diagnostics().toString(), built.plan());
		assertEquals(1, built.diagnostics().size());
	}

	private MemoryProjectFiles rain() {
		return new MemoryProjectFiles().put("Rain/main.frag", MAIN)
				.put("Rain/passes/blur.frag", USES)
				.put("Rain/lib/n/x.glsl", "float x;\n");
	}

	private void snapshotBuilds(ProjectFiles files, String entry)
			throws IOException {
		Preparation again = prepare(install(files, entry).files(), entry);
		assertNotNull(again.diagnostics().toString(), again.plan());
	}

	private WallpaperSnapshots.Snapshot install(ProjectFiles files,
			String entry) throws IOException {
		Preparation preparation = prepare(files, entry);
		// Refusing to install is an answer too.
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
		WallpaperSnapshots snapshots = new WallpaperSnapshots(
				temp.newFolder());
		assertNull(snapshots.install(preparation, path(entry), 1f, 0, null,
				null, OwnNumbers.NONE));
		return snapshots.current();
	}

	private File tree(String... namesAndTexts) throws IOException {
		File folder = temp.newFolder();
		tree(folder, namesAndTexts);
		return folder;
	}

	private static void tree(File folder, String... namesAndTexts)
			throws IOException {
		for (int i = 0; i < namesAndTexts.length; i += 2) {
			File file = new File(folder, namesAndTexts[i]);
			file.getParentFile().mkdirs();
			Files.write(file.toPath(),
					namesAndTexts[i + 1].getBytes(StandardCharsets.UTF_8));
		}
	}

	private static List<String> used(Preparation preparation) {
		List<String> used = new ArrayList<>();
		for (SourceAssembly.Dependency dependency : preparation.uses()) {
			used.add(dependency.path().toString());
		}
		return used;
	}

	private static Preparation prepare(ProjectFiles files, String entry) {
		return Preparation.prepare(files, path(entry), ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
	}

	private static SourceAssembly assemble(ProjectFiles files,
			String entry) {
		return SourceAssembly.assemble(files, path(entry),
				ProjectLimits.DEFAULT);
	}

	private static ProjectDiagnostic single(SourceAssembly assembly) {
		assertEquals(assembly.diagnostics().toString(), 1,
				assembly.diagnostics().size());
		return assembly.diagnostics().get(0);
	}

	private static void assertContains(ProjectDiagnostic diagnostic,
			String... parts) {
		for (String part : parts) {
			assertTrue(diagnostic.message() + " lacks " + part,
					diagnostic.message().contains(part));
		}
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
