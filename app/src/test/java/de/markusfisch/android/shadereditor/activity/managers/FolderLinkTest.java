package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;

public class FolderLinkTest {
	// Folders: Bloom, x.frag, a/b, Game of Life; files: Bloom.md, sub.
	private static final Set<String> FOLDERS = Set.of("Bloom", "x.frag",
			"a", "a/b", "Game of Life", "sub.md");

	private final ProjectStore store = new ProjectStore() {
		@Override
		public Read read(ProjectPath path) {
			return null;
		}

		@Override
		public Listing list(ProjectPath folder) {
			return folder == null || FOLDERS.contains(folder.toString())
					? new Entries(List.of())
					: folder.toString().equals("Bloom.md")
					? new Unlisted("it is a file")
					: null;
		}
	};

	private static ProjectPath at(String path) {
		return ProjectPath.parse(path).value();
	}

	// What a README at "README.md" links to, as a tap would ask it.
	private boolean goesInto(String link) {
		MarkdownRender.Target target = MarkdownRender.target(link,
				at("README.md"));
		return target != null && !target.web() &&
				FolderLink.isFolder(store, at(target.path()));
	}

	@Test
	public void aFolderIsEnteredWithOrWithoutItsSlash() {
		assertTrue(goesInto("Bloom/"));
		assertTrue(goesInto("Bloom"));
		assertTrue(goesInto("a/b/"));
	}

	@Test
	public void aNameWithSpacesIsEntered() {
		assertTrue(goesInto("Game%20of%20Life/"));
		assertTrue(goesInto("Game of Life/"));
	}

	@Test
	public void aFolderNamedLikeAFileIsEntered() {
		assertTrue(goesInto("x.frag/"));
		assertTrue(goesInto("sub.md"));
	}

	@Test
	public void aFileOrAMissingPlaceIsNotEntered() {
		assertFalse(goesInto("Bloom.md"));
		assertFalse(goesInto("gone/"));
	}

	@Test
	public void theWebAndALeavingPathAreNotEntered() {
		assertFalse(goesInto("https://example.org/Bloom/"));
		assertFalse(goesInto("../Bloom/"));
	}
}
