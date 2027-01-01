package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SharedState;

// Keep's way to the KeptStore of one shader. Used on Keep's thread, but for
// what a world asks.
public final class KeptStorage implements Keep.Storage {
	/** The shader, found when it is first needed. */
	public interface Shader {
		@NonNull
		KeptStore store() throws IOException;

		@NonNull
		ProjectPath path();

		// Any thread. Of a copy, asked anew each time.
		default boolean writes() {
			return true;
		}
	}

	@NonNull
	private final Shader source;
	private boolean readOnly;
	private boolean copy;
	// It goes with the file by itself, also while the engine still draws a
	// deleted one.
	private KeptStore.Open shader;

	public KeptStorage(@NonNull Shader source) {
		this.source = source;
	}

	// Over the same store, and nothing is written.
	public static KeptStorage readOnly(@NonNull Shader source) {
		var storage = new KeptStorage(source);
		storage.readOnly = true;
		return storage;
	}

	/** Of a copy beside the library; see Keep.Storage.isCopy(). */
	public static KeptStorage ofCopy(@NonNull Shader source) {
		var storage = new KeptStorage(source);
		storage.copy = true;
		return storage;
	}

	@Override
	public boolean isReadOnly() {
		return readOnly || !source.writes();
	}

	@Override
	public boolean isCopy() {
		return copy;
	}

	@NonNull
	@Override
	public Keep.Storage onlyRead() {
		var storage = readOnly(source);
		storage.copy = copy;
		return storage;
	}

	// Any thread.
	@Override
	public boolean hasRoom() {
		try {
			return store().hasRoom();
		} catch (IOException e) {
			return false;
		}
	}

	// Also the pages of a world are read, on their own thread.
	@NonNull
	private synchronized KeptStore store() throws IOException {
		var store = source.store();
		if (shader == null) {
			shader = store.open(source.path());
		}
		return store;
	}

	@NonNull
	@Override
	public KeptStore.Kept read() throws IOException {
		return store().read(shader);
	}

	@Override
	public byte[] bytes(@NonNull KeptStore.Value value) throws IOException {
		return store().bytes(shader, value);
	}

	@Override
	public Map<String, KeptStore.Value> write(
			@NonNull Map<String, KeptStore.Value> values,
			@NonNull KeptStore.Bytes bytes,
			@NonNull KeptStore.Since since) throws IOException {
		// Nobody goes back in a copy.
		return store().write(shader, values, bytes, copy ? null : since);
	}

	@Override
	public void leave(boolean again) throws IOException {
		store().leave(shader, again);
	}

	@Override
	public boolean lacks(long bytes) throws IOException {
		return store().lacks(bytes);
	}

	@Override
	public void undo() throws IOException {
		store().undo(shader);
	}

	@Override
	public List<byte[]> seconds() throws IOException {
		return store().seconds(shader);
	}

	@Override
	public void saveSeconds(@NonNull List<Integer> ids,
			@NonNull Map<Integer, byte[]> fresh) throws IOException {
		store().saveSeconds(shader, ids, fresh);
	}

	@Override
	public void setThumb(@NonNull byte[] picture) throws IOException {
		store().setThumb(shader, picture);
	}

	@Override
	public boolean hasThumb() throws IOException {
		return store().hasThumb(shader);
	}

	@Override
	public byte[] thumb(@NonNull Map<String, KeptStore.Value> values)
			throws IOException {
		return store().thumb(shader, values);
	}

	@Override
	public List<KeptStore.Picture> earlier() throws IOException {
		return store().earlier(shader);
	}

	@Override
	public void goBack(int id) throws IOException {
		store().goBack(shader, id);
	}

	@Override
	public void goBack(@NonNull Map<String, KeptStore.Value> values,
			@NonNull KeptStore.Bytes bytes, long when) throws IOException {
		store().goBack(shader, values, bytes, when);
	}

	@Override
	public List<KeptStore.State> states() throws IOException {
		return store().states(shader);
	}

	@Override
	public int running() throws IOException {
		return store().running(shader);
	}

	@Override
	public int next() throws IOException {
		return store().next(shader);
	}

	@Override
	public void run(int number) throws IOException {
		store().run(shader, number);
	}

	@Override
	public Map<String, KeptStore.Value> write(int number,
			@NonNull Map<String, KeptStore.Value> values,
			@NonNull KeptStore.Bytes bytes) throws IOException {
		return store().write(shader, number, values, bytes);
	}

	@Override
	public int copy(int number) throws IOException {
		return store().copy(shader, number);
	}

	@Override
	public void delete(int number) throws IOException {
		store().delete(shader, number);
	}

	@Override
	public void remove(int number) throws IOException {
		store().remove(shader, number);
	}

	@Override
	public SharedState.Outgoing pin(int number, @NonNull Set<String> names,
			@NonNull String called) throws IOException {
		return store().pin(shader, number, names, called);
	}

	@Override
	public boolean isNew() throws IOException {
		return store().isNew(shader);
	}

	@Override
	public void setNew(boolean untouched) throws IOException {
		store().setNew(shader, untouched);
	}

	@Override
	public void restore(int number) throws IOException {
		store().restore(shader, number);
	}
}
