package de.markusfisch.android.shadereditor.project;

import java.io.File;

/** The real store of what shaders keep, for tests of other packages. */
public final class TestStores {
	private TestStores() {
	}

	public static KeptStore kept(File folder) {
		PictureStore store = Previews.store(folder);
		return new KeptStore(store.folder(), store);
	}
}
