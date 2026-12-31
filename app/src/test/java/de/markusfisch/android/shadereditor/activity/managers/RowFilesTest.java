package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Looper;

import androidx.annotation.NonNull;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// Every file of a project is in the row over its code.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, application = Application.class)
public class RowFilesTest {
	private static final String TEXT = "void main() {}\n";
	private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r',
			'\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final List<String> did = new ArrayList<>();
	private final RowFiles files = new RowFiles(new RowFiles.Host() {
		@Override
		public void showImage(@NonNull ProjectPath path) {
			did.add("image " + path);
		}

		@Override
		public void add(@NonNull String path) {
			did.add("add " + path);
		}
	});
	private ProjectOnDisk disk;
	private int changes;

	private void disk(String... files) throws IOException {
		disk = new ProjectOnDisk(temp.getRoot(), files);
		this.files.setOpener(path -> did.add("open " + path));
	}

	private void run(String path) {
		disk.build(ProjectPath.of(path));
		show(path);
	}

	private void show(String path) {
		ProjectPath shown = ProjectPath.of(path);
		disk.project.load(shown, -1, problem -> {
		});
		disk.settle();
		disk.project.show(shown);
		disk.project.look(shown);
	}

	// The names at once, before the folder was read.
	private List<String> now(String path) {
		List<String> names = new ArrayList<>();
		for (FileRow.Entry entry : files.entries(disk.project,
				ProjectPath.of(path), () -> ++changes)) {
			names.add(entry.selected() ? "*" + entry.name() : entry.name());
		}
		return names;
	}

	private List<String> names(String path) {
		now(path);
		settle();
		return now(path);
	}

	private static void settle() {
		Screens.finish(ReflectionHelpers.<ExecutorService>getStaticField(
				FolderSource.class, "LOOKS"));
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	// What the list does not say went only where the list has no hole and
	// is not being read anew.
	@Test
	public void aFolderThatDoesNotAnswerKeepsItsTab() throws IOException {
		disk("Pond/main.frag", TEXT, "Pond/lib/glow/glow.glsl", "float g;\n");
		run("Pond/main.frag");
		show("Pond/lib/glow/glow.glsl");
		names("Pond/lib/glow/glow.glsl");
		show("Pond/main.frag");
		File lib = new File(temp.getRoot(), "project/Pond/lib/glow");
		assertTrue(lib.setReadable(false));
		try {
			files.reread();
			assertEquals(List.of("*main.frag", "glow.glsl"),
					names("Pond/main.frag"));
		} finally {
			lib.setReadable(true);
		}
	}

	@Test
	public void aFileJustMadeKeepsItsTabWhileTheFolderIsRead()
			throws IOException {
		disk("Pond/main.frag", TEXT, "Pond/a.frag", TEXT);
		run("Pond/main.frag");
		names("Pond/main.frag");
		disk.write("Pond/new.frag", TEXT);
		show("Pond/new.frag");
		now("Pond/new.frag");
		show("Pond/main.frag");
		assertEquals(List.of("*main.frag", "a.frag", "new.frag"),
				now("Pond/main.frag"));
	}

	@Test
	public void aRenamedFileHasItsTabWhileTheFolderIsRead()
			throws IOException {
		disk("Pond/main.frag", TEXT, "Pond/a.frag", TEXT);
		run("Pond/main.frag");
		show("Pond/a.frag");
		names("Pond/a.frag");
		show("Pond/main.frag");
		names("Pond/main.frag");
		disk.project.rename(ProjectPath.of("Pond/a.frag"),
				ProjectPath.of("Pond/b.frag"), done -> {
				});
		disk.settle();
		assertTrue(now("Pond/main.frag").contains("b.frag"));
		assertEquals(List.of("*main.frag", "b.frag"),
				names("Pond/main.frag"));
	}

	@Test
	public void allFilesOfTheProjectAndNoOther() throws IOException {
		disk("Pond/main.frag", TEXT, "Pond/blur.frag", TEXT,
				"Pond/README.md", "# Pond\n", "Pond/leaf.png", "",
				"Pond/lib/glow/glow.glsl", "float g;\n",
				"Pond/Halo.state", "x", "Pond/deep/er/b.glsl", "",
				"Loose.frag", TEXT, "Other/main.frag", TEXT);
		Files.write(new File(temp.getRoot(), "project/Pond/leaf.png")
				.toPath(), PNG);
		run("Pond/main.frag");
		// Nothing waits for the folder: what is open is there.
		assertEquals(List.of("*main.frag"), now("Pond/main.frag"));
		assertFalse(files.adds());
		assertEquals(List.of("*main.frag", "blur.frag", "b.glsl",
				"glow.glsl", "Halo.state", "README.md", "leaf.png"),
				names("Pond/main.frag"));
		assertEquals(1, changes);
		assertTrue(files.adds());
		files.add();
		// Another of them is marked, and what runs stays.
		show("Pond/lib/glow/glow.glsl");
		assertEquals("*glow.glsl", now("Pond/lib/glow/glow.glsl").get(3));
		settle();
		assertEquals(1, changes);
		// One from elsewhere joins at the end.
		show("Loose.frag");
		assertEquals("*Loose.frag", names("Loose.frag").get(7));
		for (String file : new String[]{"Pond/README.md", "Pond/leaf.png",
				"Pond/Halo.state"}) {
			files.open(ProjectPath.of(file));
			settle();
		}
		assertEquals(List.of("add Pond", "open Pond/README.md",
				"image Pond/leaf.png", "open Pond/Halo.state"), did);
	}

	// The listing says whether the entry is there: storage may be slow.
	@Test
	public void theEntryIsNotLookedForAgain() throws IOException {
		disk("Pond/wide.frag", TEXT, "Pond/a.frag", TEXT,
				"Pond/shader-project.json", "{\"entry\": \"wide.frag\"}",
				"Glow/wide.frag", TEXT, "Glow/a.frag", TEXT,
				"Glow/shader-project.json", "{\"entry\": \"gone.frag\"}");
		run("Pond/wide.frag");
		disk.asked.clear();
		assertEquals("*wide.frag", names("Pond/wide.frag").get(0));
		int reads = disk.asked.getOrDefault("read", 0);
		int exists = disk.asked.getOrDefault("exists", 0);
		run("Glow/wide.frag");
		disk.asked.clear();
		assertEquals("a.frag", names("Glow/wide.frag").get(0));
		assertEquals(reads, (int) disk.asked.getOrDefault("read", 0));
		assertEquals(exists, (int) disk.asked.getOrDefault("exists", 0));
	}

	// A shader alone in a folder of many keeps the row it had.
	@Test
	public void aShaderOfNoProjectHasTheFilesOpenedInIt()
			throws IOException {
		disk("Loose.frag", TEXT, "Other.frag", TEXT, "lib.glsl", "");
		run("Loose.frag");
		assertEquals(List.of("*Loose.frag"), names("Loose.frag"));
		assertFalse(files.adds());
		show("lib.glsl");
		assertEquals(List.of("Loose.frag", "*lib.glsl"), names("lib.glsl"));
		files.add();
		assertEquals(List.of(), did);
	}

	@Test
	public void theManifestSaysWhichIsFirst() throws IOException {
		disk("P/shader-project.json", "{\"entry\": \"wide.frag\"}",
				"P/a.frag", TEXT, "P/wide.frag", TEXT);
		run("P/wide.frag");
		assertEquals(List.of("*wide.frag", "a.frag", "shader-project.json"),
				names("P/wide.frag"));
	}

	// Its manifest marks the folder: its files are together all the same.
	@Test
	public void aProjectWithoutItsMainShaderHasItsFiles()
			throws IOException {
		disk("P/shader-project.json", "{\"entry\": \"gone.frag\"}",
				"P/a.frag", TEXT, "Q/shader-project.json", "{ not",
				"Q/b.frag", TEXT);
		run("P/a.frag");
		assertEquals(List.of("*a.frag", "shader-project.json"),
				names("P/a.frag"));
		run("Q/b.frag");
		assertEquals(List.of("*b.frag", "shader-project.json"),
				names("Q/b.frag"));
	}

	@Test
	public void whatComesAndGoesIsSeen() throws IOException {
		disk("P/main.frag", TEXT, "P/a.frag", TEXT);
		run("P/main.frag");
		assertEquals(2, names("P/main.frag").size());
		disk.write("P/new.glsl", "");
		assertEquals(2, names("P/main.frag").size());
		files.reread();
		assertEquals(List.of("*main.frag", "a.frag", "new.glsl"),
				names("P/main.frag"));
		disk.project.rename(ProjectPath.of("P/a.frag"),
				ProjectPath.of("P/z.frag"), done -> {
				});
		disk.settle();
		assertEquals(List.of("*main.frag", "z.frag", "new.glsl"),
				names("P/main.frag"));
	}

	// The folder is gone: what is open stays within reach.
	@Test
	public void aFolderThatCannotBeReadKeepsWhatIsOpen()
			throws IOException {
		disk("P/main.frag", TEXT, "P/a.frag", TEXT);
		run("P/main.frag");
		show("P/a.frag");
		File folder = new File(temp.getRoot(), "project/P");
		assertTrue(folder.renameTo(new File(temp.getRoot(), "away")));
		assertEquals(List.of("main.frag", "*a.frag"), names("P/a.frag"));
	}

	@Test
	public void fiveThousandFilesAreAllThere() throws IOException {
		disk("P/main.frag", TEXT);
		File folder = new File(temp.getRoot(), "project/P");
		for (int i = 0; i < 5000; ++i) {
			assertTrue(new File(folder, "s" + i + ".frag").createNewFile());
		}
		run("P/main.frag");
		List<String> names = names("P/main.frag");
		assertEquals(5001, names.size());
		assertEquals(List.of("s2.frag", "s10.frag"), List.of(names.get(3),
				names.get(11)));
	}

	// Through a provider each read asks it for every folder. A new file
	// that nobody told the app of shows whether it was read.
	@Test
	public void filesShownInTurnReadTheFolderOnce() throws IOException {
		disk("P/main.frag", TEXT, "P/a.frag", TEXT, "P/lib/b.glsl", "",
				"Else.glsl", "");
		run("P/main.frag");
		assertEquals(3, names("P/main.frag").size());
		disk.write("P/new.glsl", "");
		for (String path : new String[]{"P/a.frag", "P/lib/b.glsl",
				"P/main.frag"}) {
			show(path);
			assertEquals(path, 3, names(path).size());
		}
		show("Else.glsl");
		assertEquals(4, names("Else.glsl").size());
		// One shown that was not there, as after New.
		show("P/new.glsl");
		assertEquals(List.of("main.frag", "a.frag", "b.glsl", "*new.glsl",
				"Else.glsl"), names("P/new.glsl"));
	}

	// A save told the screen before a turn, whose row then took a text of
	// an update out of the project, unknown to the row of the screen made
	// since: that kept its dead tab.
	@Test
	public void theRowOfAScreenThatEndedTakesNothingFromTheProject()
			throws IOException {
		disk("P/main.frag", TEXT, "P/lib/noise/noise.glsl", "");
		run("P/main.frag");
		names("P/main.frag");
		files.destroy();
		ProjectPath over = ProjectPath.of(
				"P/lib/noise/.shadereditor-update/noise.glsl");
		disk.project.look(over);
		names(over.toString());
		disk.settle();
		assertTrue(disk.project.row().contains(over));
	}

	// Whoever taps faster than the folder is read has the row all the same.
	@Test
	public void aTapWhileItIsReadDoesNotEndTheRead() throws Exception {
		disk("P/main.frag", TEXT, "P/a.frag", TEXT, "P/b.frag", TEXT);
		for (boolean runs : new boolean[]{false, true}) {
			if (runs) {
				run("P/main.frag");
				files.entries(null, null, () -> {
				});
			}
			show("P/main.frag");
			ExecutorService looks = ReflectionHelpers.getStaticField(
					FolderSource.class, "LOOKS");
			now("P/main.frag");
			Screens.finish(looks);
			CountDownLatch slow = new CountDownLatch(1);
			looks.execute(() -> {
				try {
					slow.await();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			});
			show("P/a.frag");
			now("P/a.frag");
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			List<String> names = now("P/a.frag");
			slow.countDown();
			settle();
			assertEquals(3, names.size());
		}
	}

	// A shader of another project runs while the first is read.
	@Test
	public void theRowIsOfTheProjectThatRunsLast() throws IOException {
		disk("P/main.frag", TEXT, "P/a.frag", TEXT, "Q/main.frag", TEXT,
				"Q/b.frag", TEXT);
		run("P/main.frag");
		now("P/main.frag");
		run("Q/main.frag");
		// The read of P ends and says to ask again.
		names("Q/main.frag");
		assertEquals(1, changes);
		assertEquals(List.of("*main.frag", "b.frag"),
				names("Q/main.frag"));
	}

	// "+" would make a file in P while Q runs.
	@Test
	public void noFilesOfTheProjectBeforeWhileItIsReadAgain()
			throws IOException {
		disk("P/main.frag", TEXT, "P/a.frag", TEXT, "Q/main.frag", TEXT,
				"Q/b.frag", TEXT);
		run("P/main.frag");
		assertEquals(2, names("P/main.frag").size());
		files.reread();
		now("P/main.frag");
		run("Q/main.frag");
		assertEquals(List.of("*main.frag"), now("Q/main.frag"));
		assertFalse(files.adds());
		files.add();
		assertEquals(List.of(), did);
		names("Q/main.frag");
		assertEquals(List.of("*main.frag", "b.frag"), names("Q/main.frag"));
	}
}
