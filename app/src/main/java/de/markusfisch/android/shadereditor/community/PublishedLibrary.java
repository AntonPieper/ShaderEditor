package de.markusfisch.android.shadereditor.community;

import de.markusfisch.android.shadereditor.project.LibraryAdding;

/**
 * A library as the site has it now. source is what is added of it: its
 * files, with those of every library it needs in its lib/, as a library of
 * one's own has them; null where only a newer version was asked for and
 * there is none of the same name. picture is that of its demo, or null.
 */
public record PublishedLibrary(Index.Library library,
		LibraryAdding.Source source, byte[] picture,
		LibraryAdding.Source base) {
	public PublishedLibrary(Index.Library library,
			LibraryAdding.Source source) {
		this(library, source, null, null);
	}
}
