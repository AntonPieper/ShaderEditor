package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class OpenedFilesTest {
	private static final ProjectPath MAIN = path("main.frag");

	private final OpenedFiles files = new OpenedFiles();

	@Test
	public void theShaderIsFirstAndTheOthersFollowInTheOrderOpened() {
		assertEquals(paths("main.frag"), files.row(MAIN));
		look("main.frag", "lib/b.glsl", "a.glsl", "lib/b.glsl", "main.frag");
		assertEquals(paths("main.frag", "lib/b.glsl", "a.glsl"),
				files.row(MAIN));
		// Each shader has its own.
		assertEquals(paths("other.frag"), files.row(path("other.frag")));
	}

	@Test
	public void theFileBeforeIsTheOneLookedAtLastOfTheRow() {
		assertNull(files.before(MAIN, MAIN));
		look("main.frag");
		assertNull(files.before(MAIN, MAIN));
		look("a.glsl", "b.glsl");
		assertEquals(path("a.glsl"), files.before(MAIN, path("b.glsl")));
		look("a.glsl");
		assertEquals(path("b.glsl"), files.before(MAIN, path("a.glsl")));
		// A file of another shader is not of this row.
		files.look(path("other.frag"), path("c.glsl"));
		assertEquals(path("a.glsl"), files.before(MAIN, MAIN));
	}

	@Test
	public void beyondEightTheOneNotLookedAtLongestLeaves() {
		look("main.frag");
		for (int i = 1; i < OpenedFiles.MOST; ++i) {
			look(i + ".glsl");
		}
		look("1.glsl", "new.glsl");
		assertEquals(paths("main.frag", "1.glsl", "3.glsl", "4.glsl",
				"5.glsl", "6.glsl", "7.glsl", "new.glsl"), files.row(MAIN));
	}

	@Test
	public void twoHundredFilesLeaveTheShaderAndTheLastSeven() {
		for (int i = 0; i < 200; ++i) {
			look(i + ".glsl");
		}
		assertEquals(paths("main.frag", "193.glsl", "194.glsl", "195.glsl",
				"196.glsl", "197.glsl", "198.glsl", "199.glsl"),
				files.row(MAIN));
	}

	@Test
	public void namesFollowRenamesAndDeletedOnesGo() {
		look("lib/x/a.glsl", "lib/b.glsl", "c.glsl");
		files.follow(new Journal.Move(path("lib"), path("include")));
		assertEquals(paths("main.frag", "include/x/a.glsl",
				"include/b.glsl", "c.glsl"), files.row(MAIN));
		assertEquals(path("include/b.glsl"),
				files.before(MAIN, path("c.glsl")));

		// The shader too, with its row.
		files.follow(new Journal.Move(MAIN, path("image.frag")));
		assertEquals(paths("image.frag", "include/x/a.glsl",
				"include/b.glsl", "c.glsl"), files.row(path("image.frag")));

		files.follow(new Journal.Move(path("include"), null));
		assertEquals(paths("image.frag", "c.glsl"),
				files.row(path("image.frag")));
		files.forget(path("c.glsl"));
		assertEquals(paths("image.frag"), files.row(path("image.frag")));
	}

	@Test
	public void aFileThatBecomesTheShaderIsNotListedTwice() {
		look("a.glsl");
		files.follow(new Journal.Move(path("a.glsl"), MAIN));
		assertEquals(paths("main.frag"), files.row(MAIN));
	}

	@Test
	public void aPlaceIsReadAgainWithWhatIsFoldedThere() {
		int[] place = {3, 400, 85, 1, 5, -7, 7, 11, 1 << 30};
		look("main.frag", "a.glsl");
		files.keep(path("a.glsl"), place);
		OpenedFiles read = OpenedFiles.read(files.encode());
		assertArrayEquals(place, read.scroll(path("a.glsl")));
		assertNull(read.scroll(MAIN));
		assertEquals(files.row(MAIN), read.row(MAIN));
	}

	@Test
	public void aPlaceOfNoPossibleSizeIsDamage() {
		files.keep(MAIN, new int[]{3, 400, 85});
		for (int size : new int[]{-1, Integer.MIN_VALUE, 1, 2, 4,
				Integer.MAX_VALUE}) {
			byte[] bytes = files.encode();
			// Behind two numbers and the name with its length.
			ByteBuffer.wrap(bytes).putInt(10 + "main.frag".length(), size);
			assertNull("" + size, OpenedFiles.read(bytes).scroll(MAIN));
		}
	}

	private void look(String... names) {
		for (String name : names) {
			files.look(MAIN, path(name));
		}
	}

	private static List<ProjectPath> paths(String... names) {
		List<ProjectPath> paths = new ArrayList<>();
		for (String name : Arrays.asList(names)) {
			paths.add(path(name));
		}
		return paths;
	}

	private static ProjectPath path(String name) {
		return ProjectPath.parse(name).value();
	}
}
