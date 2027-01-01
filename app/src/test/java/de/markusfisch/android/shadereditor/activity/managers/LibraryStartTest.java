package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.ProjectFiles;

public class LibraryStartTest {
	// Where nothing is moved, every shader of the database is a row,
	// in the database's order, with its title, and none says why it
	// was not moved; nothing is converted.
	@Test
	public void everyShaderOfTheDatabaseIsARowInItsOrder() {
		List<LibraryMove.Shader> shaders = List.of(
				new LibraryMove.Shader(3, "Waves", 1f, 0, 10),
				new LibraryMove.Shader(7, null, .5f, 0, 0),
				new LibraryMove.Shader(12, "", 1f, 0, -1));
		List<Long> converted = new ArrayList<>();
		List<LibraryMove.Failed> rows = LibraryStart.rows(
				new LibraryMove.Source() {
					@Override
					public long id() {
						return 0;
					}

					@Override
					public List<LibraryMove.Shader> shaders() {
						return shaders;
					}

					@Override
					public LibraryMove.Converted convert(long id) {
						converted.add(id);
						return null;
					}

					@Override
					public List<LibraryMove.Texture> textures() {
						throw new AssertionError();
					}

					@Override
					public ProjectFiles.Read read(
							LibraryMove.Texture texture) {
						throw new AssertionError();
					}
				});
		assertEquals(List.of(
				new LibraryMove.Failed(3, "Waves", null),
				new LibraryMove.Failed(7, null, null),
				new LibraryMove.Failed(12, "", null)), rows);
		assertTrue(converted.isEmpty());
	}

	// A database that cannot be read lists no row; the start goes on to
	// show the files.
	@Test
	public void anUnreadableDatabaseListsNone() {
		assertTrue(LibraryStart.rows(new LibraryMove.Source() {
			@Override
			public long id() {
				return 0;
			}

			@Override
			public List<LibraryMove.Shader> shaders() {
				throw new IllegalStateException("disk I/O error");
			}

			@Override
			public LibraryMove.Converted convert(long id) {
				return null;
			}

			@Override
			public List<LibraryMove.Texture> textures() {
				throw new AssertionError();
			}

			@Override
			public ProjectFiles.Read read(LibraryMove.Texture texture) {
				throw new AssertionError();
			}
		}).isEmpty());
	}
}
