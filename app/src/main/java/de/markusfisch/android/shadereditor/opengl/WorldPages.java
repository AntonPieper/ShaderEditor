package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import de.markusfisch.android.shadereditor.opengl.WorldWindow.Part;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.KeptStore.Value;
import de.markusfisch.android.shadereditor.project.KeptWorld;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// What left the window of a world and is kept (keep=): square pages of all
// kept outputs together, those left longest ago packed, and beyond a limit
// only on the storage, or where there is none (keep) forgotten. Places are
// steps of the world. All work is done by one thread in the order it was
// given, so what was put in is found, and what save() takes is of one frame.
final class WorldPages {
	// One kept output; unit is how many of its pixels a step is.
	record Layer(int pass, int location, @NonNull Format format,
			@NonNull RenderPlan.Size unit) {
		Layer(int pass, int location, @NonNull Format format, int unit) {
			this(pass, location, format, new RenderPlan.Size(unit, unit));
		}

		// Bytes of a pixel as GL gives it and as it is kept.
		int raw() {
			return 4 * ShaderState.step(format);
		}

		private int kept() {
			return format.channels * ShaderState.channelBytes(format);
		}
	}

	// A part all of which is known, by layer as writeTexels() takes it.
	record Piece(@NonNull Part at, @NonNull List<ByteBuffer> texels) {
	}

	// What there is of the parts asked for; read once it is done.
	static final class Found {
		final List<Piece> pieces = new ArrayList<>();
		boolean whole = true;
		// Whether the window may not go there now, and whether that is as it
		// is new land and the phone is nearly full.
		boolean refused;
		boolean noRoom;
		// Whether a page is there that cannot be read now.
		boolean unread;
		private volatile boolean done;

		boolean isDone() {
			return done;
		}
	}

	// All that is known, as it was when it was asked for, on its way to the
	// storage: Keep has it written, and then says so.
	static final class Save {
		// What the storage may not have, and what a build starts with.
		final Map<Value, byte[]> pieces = new HashMap<>();
		private final CountDownLatch done = new CountDownLatch(1);
		private final TreeMap<Long, Value> pages = new TreeMap<>();
		private final ArrayDeque<Long> left = new ArrayDeque<>();
		private WorldPages of;
		// Without its pages, null once it fails.
		@Nullable
		private KeptWorld window;
		private byte[] index;

		// Null where it cannot be saved. Waits for the pages, not for the
		// storage.
		@Nullable
		byte[] await() throws InterruptedException {
			done.await();
			return index;
		}

		// Any thread, once the storage has it.
		void stored() {
			worker.execute(() -> of.stored(this));
		}
	}

	private static final class Page {
		// Null while only the storage has them.
		private byte[] texels;
		private boolean packed;
		// The steps that were in the window once, null while it is packed.
		private BitSet known;
		// What it is packed, null once it changed, and what the storage has.
		private Value value;
		private Value stored;
		// Whether the save under way still needs it as it is.
		private boolean saving;

		private boolean isStored() {
			return value != null && value.equals(stored);
		}
	}

	// A page is on the storage, which does not give it now.
	private static final class Unread extends RuntimeException {
	}

	static final int MEGABYTE = 1 << 20;
	// Pixels a side of a page, of the pass with the most.
	static final int SIDE = 256;

	// One for all: it has nothing to do most of the time.
	@NonNull
	static Executor worker = Executors.newSingleThreadExecutor(run -> {
		var thread = new Thread(run, "WorldPages");
		thread.setDaemon(true);
		return thread;
	});

	@NonNull
	private final List<Layer> layers;
	private final int side;
	// Bytes at most, packed; a quarter of it more is not.
	private final long limit;
	// The one used last at the end.
	private final LinkedHashMap<Long, Page> pages =
			new LinkedHashMap<>(16, .75f, true);
	private volatile long bytes;
	private volatile long unsaved;
	private volatile boolean full;
	// Null where nothing outlives the shader.
	@Nullable
	private final Keep keep;
	@Nullable
	private Save saving;
	// The newest one, until the storage has it.
	@Nullable
	private Save newest;
	// Whether what is put in for the next save is not all there.
	private boolean broken;
	// Whether it asked to be written since it was.
	private volatile boolean asked;

	WorldPages(@NonNull List<Layer> layers, int step, long limit,
			@Nullable Keep keep) {
		this.layers = layers;
		this.limit = limit;
		this.keep = keep;
		side = Math.max(1, SIDE / step);
	}

	// Before anything else: all of world, which stays on the storage until
	// it is needed. False where that is none of this size.
	// texels: some of its pages, packed, by their content.
	boolean open(@NonNull KeptWorld world, int width, int height,
			@NonNull Map<String, byte[]> texels) {
		if (world.side() != side) {
			return false;
		}
		for (var one : world.pages().entrySet()) {
			int x = one.getKey().intValue();
			int y = (int) (one.getKey() >> 32);
			if (x % side != 0 || y % side != 0 || x >= width || y >= height) {
				return false;
			}
		}
		for (var one : world.pages().entrySet()) {
			var page = new Page();
			page.value = page.stored = one.getValue();
			page.texels = texels.get(page.value.content());
			page.packed = page.texels != null;
			pages.put(one.getKey(), page);
		}
		return true;
	}

	// Whether so much waits for the storage that the window has to stand:
	// what is to be kept is not forgotten.
	boolean isBehind() {
		return keep != null && unsaved > limit;
	}

	// Whether it is to be written before its time. again: also where it
	// asked for that and the storage has not said yet that it has it.
	boolean isUrgent(boolean again) {
		return keep != null && !keep.isReadOnly() && (again || !asked) &&
				unsaved > limit / 2;
	}

	// A look begins, whatever comes of it.
	void ask() {
		asked = true;
	}

	// All as it is after what was put in so far, with the window at x and y.
	// Between two pages others get their turn.
	@NonNull
	Save save(int x, int y, int width, int height) {
		var save = new Save();
		save.of = this;
		ask();
		worker.execute(() -> {
			while (saving != null) {
				saveOne();
			}
			saving = newest = save;
			var window = new KeptWorld(x, y, width, height, side, Map.of());
			for (var one : pages.entrySet()) {
				var page = one.getValue();
				if (page.isStored() && !window.shows(one.getKey())) {
					save.pages.put(one.getKey(), page.value);
				} else {
					page.saving = true;
					save.left.add(one.getKey());
				}
			}
			save.window = broken ? null : window;
			broken = false;
			goOnSaving();
		});
		return save;
	}

	private void goOnSaving() {
		if (saving != null) {
			saveOne();
			worker.execute(this::goOnSaving);
		}
	}

	private void saveOne() {
		var save = Objects.requireNonNull(saving);
		var key = save.left.poll();
		if (key != null) {
			var page = pages.get(key);
			if (page != null && page.saving) {
				save(key, page);
			}
			return;
		}
		saving = null;
		try {
			if (save.window != null) {
				save.index = new KeptWorld(save.window.x(), save.window.y(),
						save.window.width(), save.window.height(), side,
						save.pages).bytes();
			}
		} catch (OutOfMemoryError e) {
			// As below.
		} finally {
			save.done.countDown();
		}
	}

	// Before page changes, or in its turn.
	private void save(long key, @NonNull Page page) {
		var save = Objects.requireNonNull(saving);
		page.saving = false;
		try {
			if (page.texels != null) {
				var piece = page.packed ? page.texels : pack(page);
				page.value = Value.of(piece);
				save.pieces.put(page.value, piece);
			}
			save.pages.put(key, page.value);
		} catch (OutOfMemoryError e) {
			// All of it or nothing.
			save.window = null;
			save.pieces.clear();
			forget(bytes / 2);
		}
	}

	private void stored(@NonNull Save save) {
		for (var one : pages.entrySet()) {
			var value = save.pages.get(one.getKey());
			if (value != null) {
				one.getValue().stored = value;
			}
		}
		asked = false;
		newest = newest == save ? null : newest;
		try {
			trim();
		} catch (OutOfMemoryError e) {
			forget(bytes / 2);
		}
	}

	// Whether something was forgotten.
	boolean isFull() {
		return full;
	}

	int megabytes() {
		return (int) (limit / MEGABYTE);
	}

	long bytes() {
		return bytes;
	}

	// raw has part of each layer as GL gives it, one after the other; with
	// null it is lost, and its pages are as they were saved last, or else
	// new land. Runs stored after it.
	void put(@NonNull Part part, @Nullable byte[] raw,
			@NonNull Runnable stored) {
		put(part, raw, false, stored);
	}

	// seen: the window still shows it, so what fails is only not saved.
	void put(@NonNull Part part, @Nullable byte[] raw, boolean seen,
			@NonNull Runnable stored) {
		worker.execute(() -> {
			boolean lost = raw == null;
			try {
				if (raw != null) {
					store(part, raw, seen);
				}
			} catch (OutOfMemoryError e) {
				lost = true;
				forget(bytes / 2);
			} finally {
				if (lost && seen) {
					broken = true;
				} else if (lost) {
					each(part, (key, in, x, y) -> lose(key));
					if (keep != null) {
						keep.missed();
					} else {
						full = true;
					}
				}
				stored.run();
			}
		});
	}

	// What changed in the page since it was saved last is not whole.
	private void lose(long key) {
		var page = pages.get(key);
		if (page != null && page.saving) {
			save(key, page);
		}
		if (page == null || page.value != null) {
			return;
		}
		var was = newest != null ? newest.pages.get(key) : null;
		page.texels = was != null ? newest.pieces.get(was) : null;
		page.packed = page.texels != null;
		page.known = null;
		page.value = page.packed ? was : page.stored;
		if (page.value == null) {
			pages.remove(key);
		}
	}

	@NonNull
	Found find(@NonNull List<Part> parts) {
		var found = new Found();
		if (layers.isEmpty()) {
			found.whole = false;
			found.done = true;
			return found;
		}
		worker.execute(() -> {
			try {
				for (var part : parts) {
					find(part, found);
				}
				// A wallpaper, and who only reads, has a copy of one window,
				// though its pages may show more.
				if (found.unread || keep != null && !keep.looks()) {
					found.refused = true;
				} else if (!found.whole && keep != null) {
					found.refused = found.noRoom = !keep.hasRoom();
				}
				trim();
			} catch (OutOfMemoryError e) {
				// It starts as new land, but not where something is kept:
				// that may be there, and is not read.
				found.pieces.clear();
				found.whole = false;
				found.refused = found.unread = keep != null;
				forget(bytes / 2);
			} finally {
				found.done = true;
			}
		});
		return found;
	}

	// At once, right after open().
	@NonNull
	Found findNow(@NonNull Part part) {
		var found = new Found();
		try {
			find(part, found);
		} catch (OutOfMemoryError e) {
			// Not new land: what is there would be written over.
			found.pieces.clear();
			found.whole = false;
			found.unread = true;
		}
		found.done = true;
		return found;
	}

	// The same after all that was put in, for which it waits, but for no
	// write.
	@NonNull
	Found findLast(@NonNull Part part) throws InterruptedException {
		var found = find(List.of(part));
		var done = new CountDownLatch(1);
		worker.execute(done::countDown);
		done.await();
		return found;
	}

	private interface Inside {
		void of(long key, @NonNull Part inside, int pageX, int pageY);
	}

	// Each page that part has something of, and what.
	private void each(@NonNull Part part, @NonNull Inside run) {
		for (int y = part.y() / side * side; y < part.y() + part.height();
				y += side) {
			for (int x = part.x() / side * side; x < part.x() + part.width();
					x += side) {
				int left = Math.max(x, part.x());
				int bottom = Math.max(y, part.y());
				run.of((long) y << 32 | x, new Part(left, bottom,
						Math.min(x + side, part.x() + part.width()) - left,
						Math.min(y + side, part.y() + part.height()) - bottom),
						x, y);
			}
		}
	}

	private void store(@NonNull Part part, @NonNull byte[] raw,
			boolean seen) {
		var from = ByteBuffer.wrap(raw).order(ByteOrder.nativeOrder());
		each(part, (key, in, x, y) -> {
			var page = pages.get(key);
			if (page != null && page.saving) {
				save(key, page);
			}
			try {
				if (page == null || !unpack(page)) {
					page = new Page();
					page.texels = new byte[size()];
					page.known = new BitSet(side * side);
					pages.put(key, page);
				}
			} catch (Unread e) {
				// It stays as it is there: a part of it is no page.
				broken |= seen;
				return;
			}
			page.value = null;
			var into = ByteBuffer.wrap(page.texels)
					.order(ByteOrder.nativeOrder());
			int start = 0;
			int offset = 0;
			for (var layer : layers) {
				int across = layer.unit.width();
				int up = layer.unit.height();
				int row = part.width() * across;
				for (int v = 0; v < in.height() * up; ++v) {
					from.position(start + (((in.y() - part.y()) * up + v) *
							row + (in.x() - part.x()) * across) * layer.raw());
					into.position(offset + at(layer, in.x() - x, in.y() - y, v));
					ShaderState.pack(from, in.width() * across, layer.format,
							into);
				}
				start += row * part.height() * up * layer.raw();
				offset += size(layer);
			}
			for (int v = 0; v < in.height(); ++v) {
				int at = (in.y() - y + v) * side + in.x() - x;
				page.known.set(at, at + in.width());
			}
		});
		trim();
	}

	private int size(@NonNull Layer layer) {
		return side * side * layer.unit.width() * layer.unit.height() *
				layer.kept();
	}

	private int size() {
		int size = 0;
		for (var layer : layers) {
			size += size(layer);
		}
		return size;
	}

	// Where in a layer of a page row v of the pixels from step x, y is.
	private int at(@NonNull Layer layer, int x, int y, int v) {
		return ((y * layer.unit.height() + v) * side + x) *
				layer.unit.width() * layer.kept();
	}

	private void find(@NonNull Part part, @NonNull Found found) {
		each(part, (key, in, x, y) -> {
			var page = pages.get(key);
			try {
				if (page == null || !unpack(page)) {
					pages.remove(key);
					found.whole = false;
					return;
				}
			} catch (Unread e) {
				found.unread = true;
				found.whole = false;
				return;
			}
			int missing = in.width() * in.height();
			for (var known : known(page, in, x, y)) {
				missing -= known.width() * known.height();
				found.pieces.add(new Piece(known, texels(page,
						known.x() - x, known.y() - y, known)));
			}
			found.whole &= missing == 0;
		});
	}

	// The parts of in that are known, as few as rows of one length make.
	@NonNull
	private List<Part> known(@NonNull Page page, @NonNull Part in, int x,
			int y) {
		var parts = new ArrayList<Part>();
		for (int v = in.y(); v < in.y() + in.height(); ++v) {
			int row = (v - y) * side - x;
			int end = in.x() + in.width();
			for (int u = in.x(); u < end; ) {
				int from = page.known.nextSetBit(row + u) - row;
				if (from < u || from >= end) {
					break;
				}
				u = Math.min(end, page.known.nextClearBit(row + from) - row);
				var last = parts.isEmpty() ? null : parts.get(parts.size() - 1);
				if (last != null && last.x() == from &&
						last.width() == u - from &&
						last.y() + last.height() == v) {
					parts.set(parts.size() - 1, new Part(from, last.y(),
							u - from, last.height() + 1));
				} else {
					parts.add(new Part(from, v, u - from, 1));
				}
			}
		}
		return parts;
	}

	@NonNull
	private List<ByteBuffer> texels(@NonNull Page page, int x, int y,
			@NonNull Part part) {
		var texels = new ArrayList<ByteBuffer>();
		int offset = 0;
		for (var layer : layers) {
			int row = part.width() * layer.unit.width() * layer.kept();
			int rows = part.height() * layer.unit.height();
			var out = ByteBuffer.allocateDirect(row * rows)
					.order(ByteOrder.nativeOrder());
			for (int v = 0; v < rows; ++v) {
				out.put(page.texels, offset + at(layer, x, y, v), row);
			}
			out.flip();
			texels.add(out);
			offset += size(layer);
		}
		return texels;
	}

	// False where it is lost: the storage lost it, or it is none.
	private boolean unpack(@NonNull Page page) {
		var packed = page.texels;
		if (packed == null) {
			try {
				packed = keep != null ? keep.piece(page.value) : null;
			} catch (IOException e) {
				throw new Unread();
			}
			if (packed == null) {
				return false;
			}
		} else if (!page.packed) {
			return true;
		}
		var known = new byte[(side * side + 7) / 8];
		var texels = new byte[size()];
		var inflater = new Inflater();
		try {
			inflater.setInput(packed);
			if (!fill(inflater, known) || !fill(inflater, texels)) {
				throw new DataFormatException();
			}
		} catch (DataFormatException e) {
			// It came from elsewhere.
			if (keep != null) {
				keep.damaged();
			}
			return false;
		} finally {
			inflater.end();
		}
		page.known = BitSet.valueOf(known);
		page.texels = texels;
		page.packed = false;
		return true;
	}

	private static boolean fill(@NonNull Inflater inflater,
			@NonNull byte[] all) throws DataFormatException {
		int at = 0;
		for (int n; at < all.length && (n = inflater.inflate(all, at,
				all.length - at)) > 0; ) {
			at += n;
		}
		return at == all.length;
	}

	// What is known and its texels.
	@NonNull
	private byte[] pack(@NonNull Page page) {
		var deflater = new Deflater(Deflater.BEST_SPEED);
		var out = new ByteArrayOutputStream();
		var buffer = new byte[1 << 14];
		try {
			deflater.setInput(Arrays.copyOf(page.known.toByteArray(),
					(side * side + 7) / 8));
			while (!deflater.needsInput()) {
				out.write(buffer, 0, deflater.deflate(buffer));
			}
			deflater.setInput(page.texels);
			deflater.finish();
			while (!deflater.finished()) {
				out.write(buffer, 0, deflater.deflate(buffer));
			}
		} finally {
			deflater.end();
		}
		return out.toByteArray();
	}

	// Packs the pages used longest ago, and then lets some go.
	private void trim() {
		long plain = 0;
		for (var page : pages.values()) {
			plain += page.texels == null || page.packed ? 0
					: page.texels.length;
		}
		for (var page : pages.values()) {
			if (plain <= limit / 4) {
				break;
			} else if (page.texels != null && !page.packed) {
				plain -= page.texels.length;
				page.texels = pack(page);
				page.packed = true;
				page.known = null;
			}
		}
		forget(limit + plain);
	}

	// Of what is to be kept only what the storage has.
	private void forget(long most) {
		long all = 0;
		for (var page : pages.values()) {
			all += page.texels != null ? page.texels.length : 0;
		}
		for (var i = pages.values().iterator(); all > most && i.hasNext(); ) {
			var page = i.next();
			if (page.texels == null || keep != null && !page.isStored()) {
				continue;
			}
			all -= page.texels.length;
			if (keep != null) {
				page.texels = null;
				page.packed = false;
				page.known = null;
			} else {
				i.remove();
				full = true;
			}
		}
		bytes = all;
		long unsaved = 0;
		for (var page : pages.values()) {
			unsaved += page.isStored() ? 0 : page.texels.length;
		}
		this.unsaved = unsaved;
	}
}
