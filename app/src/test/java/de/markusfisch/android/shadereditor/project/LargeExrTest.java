package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.opengl.PassValues;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;

// The exact values of a whole phone screen, 41 MB as the app writes them,
// in a folder that is open: what a build holds of them, and what leaves.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class LargeExrTest {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");
	private static final ProjectPath LUT = ProjectPath.of("lut.exr");

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private File root;
	private byte[] file;
	private ProjectStore files;

	@Before
	public void setUp() throws Exception {
		root = temp.newFolder();
		file = screen(7);
		Files.write(new File(root, "lut.exr").toPath(), file);
		Files.writeString(new File(root, "main.frag").toPath(),
				"#version 300 es\nprecision highp float;\n" +
						"#pragma se input \"lut.exr\"\n" +
						"uniform highp sampler2D lut;\nout vec4 c;\n" +
						"void main() { c = texelFetch(lut, ivec2(0), 0); }\n");
		ProjectSessions sessions = new ProjectSessions(temp.newFolder());
		files = (ProjectStore) OpenProject.open(sessions.open(
				new ProjectSessions.Locator(ProjectSessions.Kind.DIRECTORY,
						root.getPath())), new DirectoryProjectFiles(root),
				null, null, sessions, Runnable::run, Runnable::run,
				(r, m) -> {}, OpenProject.MAX_BUDGET, null).edited();
	}

	private static byte[] screen(int seed) throws Exception {
		byte[] texels = new byte[1080 * 2400 * 16];
		new Random(seed).nextBytes(texels);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		new PassValues(List.of(), new PassValues.Pass(MAIN, 0, null, 1080,
				2400), Format.RGBA32F, texels, null).write(out);
		return out.toByteArray();
	}

	private static Preparation prepare(ProjectFiles files) {
		return Preparation.prepare(files, MAIN, ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
	}

	@Test
	public void aBuildHoldsItsHeadAndSeesAnyChange() throws Exception {
		assertTrue(file.length > Document.MAX_BYTES);
		Preparation prepared = prepare(files);
		assertEquals(List.of(), prepared.diagnostics());
		ProjectFiles.Content read = prepared.files().get(LUT);
		assertEquals(FileKind.EXR_HEAD, read.bytes().length);
		assertArrayEquals(file, ((ProjectFiles.Content) read.all()).bytes());
		assertTrue(Preparation.sameFiles(prepared.files(),
				prepare(files).files()));

		// Of the same size, only its last number is another.
		++file[file.length - 1];
		Files.write(new File(root, "lut.exr").toPath(), file);
		assertFalse(Preparation.sameFiles(prepared.files(),
				prepare(files).files()));
	}

	@Test
	public void anyOtherFileKeepsItsLimit() throws Exception {
		byte[] other = file.clone();
		other[0] = 'x';
		Files.write(new File(root, "lut.exr").toPath(), other);
		ProjectDiagnostic problem = prepare(files).diagnostics().get(0);
		assertEquals(3, problem.line());
		assertEquals(CapturedFiles.said(LUT, new ProjectFiles.Failed(
				ProjectFiles.TOO_LARGE)), problem.said());
	}

	@Test
	public void itIsSharedAndComesBackWhole() throws Exception {
		Sharing sharing = Sharing.of(files, MAIN, MAIN, BuiltinNames.ALL);
		assertEquals(List.of(), sharing.missing());
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(out)) {
			zip.putNextEntry(new ZipEntry("lut.exr"));
			zip.write(sharing.files().get("lut.exr"));
		}
		LibraryImport.Archive archive = LibraryImport.read(
				new ByteArrayInputStream(out.toByteArray()),
				temp.newFolder());
		assertArrayEquals(file, Files.readAllBytes(
				archive.files().get(0).file().toPath()));
	}

	@Test
	public void aWallpaperHoldsItWholeAndItsBuildOnlyTheHead()
			throws Exception {
		WallpaperSnapshots snapshots = WallpaperSnapshots.of(
				temp.newFolder());
		assertNull(snapshots.install(prepare(files), MAIN, 1f, 0, MAIN,
				null, OwnNumbers.NONE));
		WallpaperSnapshots.Snapshot snapshot = snapshots.current();
		assertArrayEquals(file, Files.readAllBytes(snapshot.folder().toPath()
				.resolve("lut.exr")));
		ProjectFiles.Content read = prepare(snapshot.files()).files()
				.get(LUT);
		assertEquals(FileKind.EXR_HEAD, read.bytes().length);
		assertArrayEquals(file, ((ProjectFiles.Content) read.all()).bytes());
	}
}
