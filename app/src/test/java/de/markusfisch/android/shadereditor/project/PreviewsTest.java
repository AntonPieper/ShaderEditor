package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

public class PreviewsTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void keepsAPictureWithTheRevisionItShows() {
		Previews previews = previews();
		assertNull(previews.get(path("Plasma.frag")));
		assertTrue(previews.put(path("Plasma.frag"), "sha256:a",
				Pictures.png(1)));
		Previews.Picture picture = previews().get(path("Plasma.frag"));
		assertArrayEquals(Pictures.png(1), picture.png());
		assertEquals("sha256:a", picture.revision());
		// A newer picture takes its place.
		assertTrue(previews.put(path("Plasma.frag"), "sha256:b",
				Pictures.png(2)));
		picture = previews().get(path("Plasma.frag"));
		assertArrayEquals(Pictures.png(2), picture.png());
		assertEquals("sha256:b", picture.revision());
	}

	@Test
	public void aPictureShowsTheTextStoredWhenItsRevisionIsThatOne() {
		byte[] png = Pictures.png(1);
		assertTrue(new Previews.Picture(png, "sha256:a").shows("sha256:a"));
		assertFalse(new Previews.Picture(png, "sha256:a").shows("sha256:b"));
		// Taken before revisions were kept: of what it was.
		assertFalse(new Previews.Picture(png, "").shows("sha256:b"));
		// Of no stored text asked for, any capture does; one that came
		// with the app never does.
		assertTrue(new Previews.Picture(png, "sha256:a").shows(null));
		assertFalse(new Previews.Picture(png, Previews.NOT_CAPTURED).shows(null));
		assertFalse(new Previews.Picture(png, Previews.NOT_CAPTURED)
				.shows("sha256:a"));
	}

	@Test
	public void aPictureIsOfItsWholePathOnly() {
		Previews previews = previews();
		previews.put(path("a/Plasma.frag"), "r", Pictures.png(1));
		assertNull(previews.get(path("Plasma.frag")));
		assertNull(previews.get(path("a/plasma.frag")));
		assertNull(previews.get(path("a")));
		// No path is a file name here, whatever it holds.
		assertTrue(previews.put(path("a b/ä: ö.frag"), "r", Pictures.png(3)));
		assertArrayEquals(Pictures.png(3),
				previews.get(path("a b/ä: ö.frag")).png());
		for (File file : new File(temp.getRoot(), "previews").listFiles()) {
			assertTrue(file.getName(),
					file.getName().matches("[0-9a-f]{64}\\.preview"));
		}
	}

	// Looking for many asks storage for those there are only.
	@Test
	public void listedPicturesAreThoseThereWereThen() {
		Previews previews = previews();
		assertNull(previews.listed().get(path("a.frag")));
		previews.put(path("a.frag"), "r", Pictures.png(1));
		Previews listed = previews.listed();
		previews.put(path("b.frag"), "r", Pictures.png(2));
		assertArrayEquals(Pictures.png(1), listed.get(path("a.frag")).png());
		assertNull(listed.get(path("b.frag")));
	}

	@Test
	public void followsARenamedFileAndForgetsADeletedOne() {
		Previews previews = previews();
		previews.put(path("Old.frag"), "r", Pictures.png(1));
		assertTrue(previews.follow(new Journal.Move(path("Old.frag"), path("New.frag"))));
		assertNull(previews.get(path("Old.frag")));
		assertArrayEquals(Pictures.png(1),
				previews.get(path("New.frag")).png());
		// Nothing to follow is no failure.
		assertTrue(previews.follow(new Journal.Move(path("None.frag"),
				path("X.frag"))));
		assertTrue(previews.follow(new Journal.Move(path("New.frag"), null)));
		assertNull(previews.get(path("New.frag")));
		assertTrue(previews.follow(new Journal.Move(path("New.frag"), null)));
	}

	// A hash of a path alone could not find the files of a folder.
	// A list of thousands asks which there are, and reads none.
	@Test
	public void aShotIsKnownWithoutItsPictureBeingRead() throws IOException {
		previews().put(path("a.frag"), "r", Pictures.png(1));
		File kept = new File(temp.getRoot(), "previews").listFiles()[0];
		byte[] whole = Files.readAllBytes(kept.toPath());
		Files.write(kept.toPath(), new byte[]{1});
		Shot shot = previews().listed().shot(path("a.frag"));
		assertNotNull(shot);
		assertNull(shot.read());
		Files.write(kept.toPath(), whole);
		assertArrayEquals(Pictures.png(1), shot.read());
		assertNull(previews().listed().shot(path("b.frag")));
		assertNull(previews().shot(path("b.frag")));
	}

	@Test
	public void aShotIsAnotherOnceAnotherPictureIsKept() {
		previews().put(path("a.frag"), "r", Pictures.png(1));
		previews().put(path("b.frag"), "r", Pictures.png(1));
		Shot before = previews().shot(path("a.frag"));
		Shot other = previews().shot(path("b.frag"));
		assertEquals(before, previews().listed().shot(path("a.frag")));
		assertNotEquals(before, other);
		previews().put(path("a.frag"), "r", Pictures.png(2));
		assertNotEquals(before, previews().shot(path("a.frag")));
		assertEquals(other, previews().shot(path("b.frag")));
	}

	// Else a list decodes it anew, and its tile is empty meanwhile.
	@Test
	public void aRenamedFilesPictureIsTheSameOneBeforeAndOnceItFollowed() {
		File folder = new File(temp.getRoot(), "previews");
		previews().put(path("a.frag"), "r", Pictures.png(1));
		Shot before = previews().shot(path("a.frag"));
		Journal.Move move = new Journal.Move(path("a.frag"), path("b.frag"));
		Shot pending = new Previews(folder,
				new Following(null, List.of(move))).shot(path("b.frag"));
		assertEquals(before, pending);
		// A list that looked before it followed, and asks after.
		Previews listed = new Previews(folder,
				new Following(null, List.of(move))).listed();
		assertTrue(previews().follow(move));
		assertEquals(before, listed.shot(path("b.frag")));
		assertEquals(before, previews().shot(path("b.frag")));
		// One who still holds it from before reads it where it went.
		assertArrayEquals(Pictures.png(1), before.read());
		// Another kept under the old name is another.
		previews().put(path("a.frag"), "r", Pictures.png(2));
		assertNotEquals(before, previews().shot(path("a.frag")));
	}

	// A list that reads nothing for one does not ask for it again.
	@Test
	public void aPictureReadWhileItsRenameIsFollowedIsThere() {
		File root = temp.getRoot();
		Shot[] held = new Shot[1];
		List<byte[]> read = new ArrayList<>();
		PictureStore.Follower reader = move -> read.add(held[0].read());
		PictureStore store = new PictureStore(root, null, List.of(reader,
				Previews.follower(root), reader));
		Previews.of(store).put(path("a.frag"), "r", Pictures.png(1));
		held[0] = Previews.of(store).shot(path("a.frag"));
		store.follow(new Journal.Move(path("a.frag"), path("b.frag")));
		assertEquals(2, read.size());
		for (byte[] png : read) {
			assertArrayEquals(Pictures.png(1), png);
		}
	}

	// b.frag was deleted and a.frag renamed to it, and the pictures could
	// not follow yet.
	@Test
	public void aFileRenamedOverADeletedOneShowsItsOwnPicture() {
		File folder = new File(temp.getRoot(), "previews");
		previews().put(path("a.frag"), "r", Pictures.png(1));
		previews().put(path("b.frag"), "r", Pictures.png(2));
		// Kept before this start of the app.
		ReflectionHelpers.<Map<?, ?>>getStaticField(Previews.class,
				"TAKEN").clear();
		Shot before = previews().shot(path("b.frag"));
		Shot now = new Previews(folder, new Following(null, List.of(
				new Journal.Move(path("b.frag"), null),
				new Journal.Move(path("a.frag"), path("b.frag")))))
				.shot(path("b.frag"));
		assertArrayEquals(Pictures.png(1), now.read());
		assertNotEquals(before, now);
	}

	// A picture that says nothing goes once, not at each list.
	@Test
	public void blankPicturesGoOnce() {
		previews().put(path("blank.frag"), "r", Pictures.png(1));
		previews().put(path("real.frag"), "r", Pictures.png(2));
		int[] asked = {0};
		Previews.Blank blank = png -> {
			++asked[0];
			return Arrays.equals(png, Pictures.png(1));
		};
		previews().settle(blank);
		assertNull(previews().shot(path("blank.frag")));
		assertNotNull(previews().shot(path("real.frag")));
		assertEquals(2, asked[0]);
		previews().settle(blank);
		assertEquals(2, asked[0]);
	}

	@Test
	public void aLargePictureIsNotReadToTellABlankOne() {
		previews().put(path("a.frag"), "r", new byte[9000]);
		previews().settle(png -> {
			throw new AssertionError("read");
		});
		assertNotNull(previews().shot(path("a.frag")));
	}

	@Test
	public void aRenamedFolderTakesThePicturesOfItsFilesAlong() {
		Previews previews = previews();
		previews.put(path("a/one.frag"), "r1", Pictures.png(1));
		previews.put(path("a/deep/two.frag"), "r2", Pictures.png(2));
		previews.put(path("ab/three.frag"), "r3", Pictures.png(3));
		assertTrue(previews.follow(new Journal.Move(path("a"), path("b"))));

		// The old path can be another file now, and shows nothing.
		assertNull(previews.get(path("a/one.frag")));
		assertNull(previews.get(path("a/deep/two.frag")));
		assertArrayEquals(Pictures.png(1),
				previews.get(path("b/one.frag")).png());
		assertEquals("r2", previews.get(path("b/deep/two.frag")).revision());
		// A name that only starts alike is another folder.
		assertArrayEquals(Pictures.png(3),
				previews.get(path("ab/three.frag")).png());
		assertEquals(3, new File(temp.getRoot(), "previews").list().length);
	}

	@Test
	public void aDeletedFolderTakesThePicturesOfItsFilesWithIt() {
		Previews previews = previews();
		previews.put(path("a/one.frag"), "r1", Pictures.png(1));
		previews.put(path("a/deep/two.frag"), "r2", Pictures.png(2));
		previews.put(path("keep.frag"), "r3", Pictures.png(3));
		assertTrue(previews.follow(new Journal.Move(path("a"), null)));
		assertNull(previews.get(path("a/one.frag")));
		assertNull(previews.get(path("a/deep/two.frag")));
		assertArrayEquals(Pictures.png(3),
				previews.get(path("keep.frag")).png());
		assertEquals(1, new File(temp.getRoot(), "previews").list().length);
	}

	@Test
	public void aFileNothingWroteIsNoPicture() throws IOException {
		Previews previews = previews();
		previews.put(path("Plasma.frag"), "r", Pictures.png(1));
		File file = new File(temp.getRoot(), "previews").listFiles()[0];
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(new byte[]{1, 2, 3});
		}
		assertNull(previews.get(path("Plasma.frag")));
	}

	// The store keeps bytes: a picture of before (PNG) and one of now
	// (WebP) lie side by side, each as it was put, and a run replaces one
	// by the other.
	@Test
	public void keepsPicturesOfBothFormatsAsTheyWere() {
		byte[] old = Pictures.png(1, 2, 3);
		byte[] now = {'R', 'I', 'F', 'F', 9, 0, 0, 0, 'W', 'E', 'B', 'P'};
		Previews previews = previews();
		previews.put(path("Old.frag"), Previews.NOT_CAPTURED, old);
		previews.put(path("New.frag"), "sha256:a", now);
		assertArrayEquals(old, previews().get(path("Old.frag")).png());
		assertArrayEquals(now, previews().get(path("New.frag")).png());
		previews.put(path("Old.frag"), "sha256:b", now);
		assertArrayEquals(now, previews().get(path("Old.frag")).png());
		assertArrayEquals(now, previews().get(path("New.frag")).png());
	}

	private Previews previews() {
		return new Previews(new File(temp.getRoot(), "previews"));
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
