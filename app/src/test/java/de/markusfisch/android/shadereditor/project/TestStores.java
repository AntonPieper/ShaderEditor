package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;

/** The real store of what shaders keep, for tests of other packages. */
public final class TestStores {
	private TestStores() {
	}

	public static KeptStore kept(File folder) {
		PictureStore store = Previews.store(folder);
		return new KeptStore(store.folder(), store);
	}

	/** As on a phone that never kept anything of shader. */
	public static void clear(File folder, ProjectPath shader) {
		Library.remove(new File(Previews.store(folder).folder(),
				KeptStore.FOLDER));
	}

	public static byte[] picture(SharedState.Outgoing state,
			KeptStore.Value value) throws IOException {
		return state.picture(value);
	}
}
