package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class FolderPicturesTest {
	private static final byte[] PNG = {1, 2, 3};

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private static final FolderSource.Looks LOOKS = new FolderSource.Looks() {
		@Override
		public byte[] picture(@NonNull ProjectPath path) {
			return path.toString().equals("Waves/main.frag") ? PNG : null;
		}

		@Override
		public ProjectPath wallpaper() {
			return null;
		}
	};

	@Test
	public void theFirstListingKnowsTheDefaultShaderFromAFolderBelowHasAPicture() {
		List<OpenProject.Item> items = List.of(
				new OpenProject.Item(path("Waves"), true, 0, 0));
		Map<String, byte[]> read = FolderSource.pictures(LOOKS, items,
				path("Waves/main.frag"));
		assertArrayEquals(PNG, read.get("Waves/main.frag"));
		assertArrayEquals(PNG, read.get("Waves"));
	}

	@Test
	public void aFileWithoutAPictureAndAFileOfTheLevelAddNothing() {
		List<OpenProject.Item> items = List.of(
				new OpenProject.Item(path("Waves"), true, 0, 0));
		assertNull(FolderSource.pictures(LOOKS, items, path("Other/x.frag"))
				.get("Other/x.frag"));
		assertFalse(FolderSource.pictures(LOOKS, items, path("a.frag"))
				.containsKey("a.frag"));
		assertFalse(FolderSource.pictures(LOOKS, items, null)
				.containsKey("Waves/main.frag"));
	}

	@Test
	public void aPictureReadAgainIsTheOneItWas() {
		byte[] old = {1, 2};
		byte[] other = {3};
		Map<String, byte[]> read = new HashMap<>();
		read.put("same.frag", new byte[]{1, 2});
		read.put("ranAgain.frag", other);
		read.put("new.frag", other);
		FolderSource.keep(read, Map.of("same.frag", old,
				"ranAgain.frag", old, "gone.frag", old));
		assertSame(old, read.get("same.frag"));
		assertSame(other, read.get("ranAgain.frag"));
		assertSame(other, read.get("new.frag"));
		assertEquals(3, read.size());
	}
}
