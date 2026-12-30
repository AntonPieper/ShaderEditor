package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import de.markusfisch.android.shadereditor.opengl.WorldWindow.Part;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// What left the window of a world and is kept (keep=), in memory: square
// pages of all kept outputs together, those left longest ago packed, and
// beyond a limit forgotten. Places are steps of the world. All work is done
// by one thread in the order it was given, so what was put in is found.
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
		private volatile boolean done;

		boolean isDone() {
			return done;
		}
	}

	private static final class Page {
		private byte[] texels;
		private boolean packed;
		// The steps that were in the window once.
		private final BitSet known = new BitSet();
	}

	static final int MEGABYTE = 1 << 20;
	// Pixels a side of a page, of the pass with the most.
	private static final int SIDE = 128;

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
	private volatile boolean full;

	WorldPages(@NonNull List<Layer> layers, int step, long limit) {
		this.layers = layers;
		this.limit = limit;
		side = Math.max(1, SIDE / step);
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
	// null it is lost, and what was there before too. Runs stored after it.
	void put(@NonNull Part part, @Nullable byte[] raw,
			@NonNull Runnable stored) {
		worker.execute(() -> {
			boolean lost = raw == null;
			try {
				if (raw != null) {
					store(part, raw);
				}
			} catch (OutOfMemoryError e) {
				lost = true;
				forget(bytes / 2);
			} finally {
				if (lost) {
					full = true;
					each(part, (key, in, x, y) -> pages.remove(key));
				}
				stored.run();
			}
		});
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
				trim();
			} catch (OutOfMemoryError e) {
				// It starts as new land.
				found.pieces.clear();
				found.whole = false;
				forget(bytes / 2);
			} finally {
				found.done = true;
			}
		});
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

	private void store(@NonNull Part part, @NonNull byte[] raw) {
		var from = ByteBuffer.wrap(raw).order(ByteOrder.nativeOrder());
		each(part, (key, in, x, y) -> {
			var page = pages.get(key);
			if (page == null) {
				page = new Page();
				page.texels = new byte[size()];
				pages.put(key, page);
			}
			unpack(page);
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
			if (page == null) {
				found.whole = false;
				return;
			}
			unpack(page);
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

	private void unpack(@NonNull Page page) {
		if (!page.packed) {
			return;
		}
		var texels = new byte[size()];
		var inflater = new Inflater();
		try {
			inflater.setInput(page.texels);
			inflater.inflate(texels);
		} catch (DataFormatException e) {
			// It was packed below.
			throw new AssertionError(e);
		} finally {
			inflater.end();
		}
		page.texels = texels;
		page.packed = false;
	}

	private static void pack(@NonNull Page page, @NonNull byte[] buffer) {
		var deflater = new Deflater(Deflater.BEST_SPEED);
		var out = new ByteArrayOutputStream();
		deflater.setInput(page.texels);
		deflater.finish();
		while (!deflater.finished()) {
			out.write(buffer, 0, deflater.deflate(buffer));
		}
		deflater.end();
		page.texels = out.toByteArray();
		page.packed = true;
	}

	// Packs the pages used longest ago, and then forgets some.
	private void trim() {
		long plain = 0;
		for (var page : pages.values()) {
			plain += page.packed ? 0 : page.texels.length;
		}
		var buffer = new byte[1 << 14];
		for (var page : pages.values()) {
			if (plain <= limit / 4) {
				break;
			} else if (!page.packed) {
				plain -= page.texels.length;
				pack(page, buffer);
			}
		}
		forget(limit + plain);
	}

	private void forget(long most) {
		long all = 0;
		for (var page : pages.values()) {
			all += page.texels.length;
		}
		for (var i = pages.values().iterator(); all > most && i.hasNext(); ) {
			all -= i.next().texels.length;
			i.remove();
			full = true;
		}
		bytes = all;
	}
}
