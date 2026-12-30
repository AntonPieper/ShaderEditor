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

	/** On a phone with as much room as free says, in bytes. */
	public static KeptStore kept(File folder, long[] free) {
		PictureStore store = Previews.store(folder);
		return new KeptStore(store.folder(), store,
				(place, bytes) -> free[0] < bytes);
	}

	/** Nothing can be written of what shaders keep, until unblock(). */
	public static void block(File folder) throws IOException {
		File kept = new File(Previews.store(folder).folder(),
				KeptStore.FOLDER);
		if (!kept.getParentFile().isDirectory() &&
				!kept.getParentFile().mkdirs() || !kept.createNewFile()) {
			throw new IOException("something is kept already");
		}
	}

	public static void unblock(File folder) {
		new File(Previews.store(folder).folder(), KeptStore.FOLDER).delete();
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
