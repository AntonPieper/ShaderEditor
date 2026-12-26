package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// Who reads a file of a folder of 65,000 names, held in memory: what the
// reading opens.
public class ReadingBoundTest {
	private static final int NAMES = 65_000;

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final Steps steps = new Steps();
	private int reads;
	private int heads;
	private byte[] picture;
	private int folders = 1;
	private int names = NAMES;
	private int listed;

	@Test
	public void eachFileIsOpenedOnce() throws IOException {
		OpenProject.Readers[] told = {null};
		int[] beyond = {0};
		open().readers(ProjectPath.of("a/f1.glsl"), () -> true,
				() -> ++beyond[0], read -> told[0] = read);
		steps.settle();

		assertEquals(NAMES, reads);
		assertEquals(0, heads);
		assertEquals(1, beyond[0]);
		assertFalse(told[0].givenUp());
	}

	@Test
	public void whoStopsAtTheBoundOpensNoFileMore() throws IOException {
		boolean[] wanted = {true};
		List<OpenProject.Readers> told = new ArrayList<>();
		open().readers(ProjectPath.of("a/f1.glsl"), () -> wanted[0],
				() -> wanted[0] = false, told::add);
		steps.settle();

		// The names say it, before a file is opened.
		assertEquals(0, reads);
		assertEquals(0, heads);
		assertEquals(List.of(), told);
	}

	@Test
	public void whoStopsAtTheBoundHasNoFolderListedMore()
			throws IOException {
		folders = 100;
		names = 100;
		boolean[] wanted = {true};
		open().readers(ProjectPath.of("a0/f1.glsl"), () -> wanted[0],
				() -> wanted[0] = false, told -> {
				});
		listed = 0;
		steps.settle();

		// The root and the folders that hold the first 5,001 names.
		assertEquals(52, listed);
	}

	// 1 MiB each, under endings no language has.
	@Test
	public void picturesAreNeitherReadNorCounted() throws IOException {
		picture = new byte[1 << 20];
		byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
		System.arraycopy(png, 0, picture, 0, png.length);
		int[] beyond = {0};
		OpenProject project = open();
		project.readers(ProjectPath.of("a/f1.glsl"), () -> true,
				() -> ++beyond[0], read -> {
				});
		steps.settle();

		assertEquals(0, reads);
		assertEquals(0, beyond[0]);

		project.folderTexts(() -> true, read -> {
		});
		steps.settle();

		assertEquals(0, reads);
	}

	// Main runs at once, so that beyond is heard while the worker reads.
	private OpenProject open() throws IOException {
		File sessionsFolder = temp.newFolder();
		ProjectSessions sessions = new ProjectSessions(sessionsFolder);
		OpenProject project = OpenProject.open(sessions.open(
						new ProjectSessions.Locator(
								ProjectSessions.Kind.DIRECTORY, "/many")),
				new Many(), null, null, sessions, steps.worker, Runnable::run,
				steps.timers, OpenProject.MAX_BUDGET, null);
		steps.settle();
		reads = 0;
		heads = 0;
		return project;
	}

	private final class Many implements ProjectStore {
		private final byte[] text = "void main() {}\n".getBytes(
				StandardCharsets.UTF_8);

		@Override
		public Listing list(ProjectPath folder) {
			List<Entry> entries = new ArrayList<>();
			++listed;
			if (folder == null) {
				for (int i = 0; i < folders; ++i) {
					entries.add(new Entry(folders == 1 ? "a" : "a" + i, true));
				}
			} else {
				for (int i = 0; i < names; ++i) {
					entries.add(new Entry(picture == null
							? "f" + i + ".glsl" : "p" + i + ".png", false,
							text.length, UNKNOWN));
				}
			}
			return new Entries(entries);
		}

		@Override
		public Read read(ProjectPath path) {
			if (path.toString().endsWith(".png")) {
				++reads;
				return new ProjectFiles.Content(picture, "r");
			}
			++reads;
			return new ProjectFiles.Content(text, ProjectFiles.revision(text));
		}

		@Override
		public boolean exists(ProjectPath path) {
			return false;
		}

		@Override
		public byte[] head(ProjectPath path, int count) {
			++heads;
			byte[] of = path.toString().endsWith(".png") ? picture : text;
			return Arrays.copyOf(of, Math.min(count, of.length));
		}

		@Override
		public Change write(ProjectPath path, byte[] bytes,
				String expectedRevision) {
			throw new UnsupportedOperationException();
		}

		@Override
		public Change createFolder(ProjectPath folder) {
			throw new UnsupportedOperationException();
		}

		@Override
		public Change rename(ProjectPath from, ProjectPath to) {
			throw new UnsupportedOperationException();
		}

		@Override
		public Change delete(ProjectPath path) {
			throw new UnsupportedOperationException();
		}
	}
}
