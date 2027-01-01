package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Shot;

public class FolderPicturesTest {
	private static final Shot PNG = Shot.of(new byte[]{1, 2, 3});

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private static final FolderSource.Looks LOOKS = new FolderSource.Looks() {
		@Override
		public Shot picture(@NonNull ProjectPath path) {
			return path.toString().equals("Waves/main.frag") ? PNG : null;
		}

		@Override
		public de.markusfisch.android.shadereditor.navigation.Shown wallpaper() {
			return null;
		}
	};

	@Test
	public void theFirstListingKnowsTheDefaultShaderFromAFolderBelowHasAPicture() {
		List<OpenProject.Item> items = List.of(
				new OpenProject.Item(path("Waves"), true, 0, 0));
		Map<String, Shot> read = FolderSource.pictures(LOOKS, items,
				path("Waves/main.frag"), Map.of());
		assertEquals(PNG, read.get("Waves/main.frag"));
		assertEquals(PNG, read.get("Waves"));
	}

	@Test
	public void aFileWithoutAPictureAndAFileOfTheLevelAddNothing() {
		List<OpenProject.Item> items = List.of(
				new OpenProject.Item(path("Waves"), true, 0, 0));
		assertNull(FolderSource.pictures(LOOKS, items, path("Other/x.frag"),
				Map.of())
				.get("Other/x.frag"));
		assertFalse(FolderSource.pictures(LOOKS, items, path("a.frag"),
				Map.of())
				.containsKey("a.frag"));
		assertFalse(FolderSource.pictures(LOOKS, items, null, Map.of())
				.containsKey("Waves/main.frag"));
	}
}
