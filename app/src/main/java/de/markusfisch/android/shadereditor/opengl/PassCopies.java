package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.Said;

// What a sound reads of the picture. The two are drawn on threads of
// their own, in contexts that share nothing, and neither waits for the
// other. After a frame the picture asks the GPU for the texels of the
// passes the sound names, all of one frame together; in a later frame,
// once they are there, it lays them down as bytes. Before a block the sound
// takes the newest bytes into textures of its own.
//
// Bytes and not shared textures: contexts that share also share locks of the
// driver and the order of the GPU's work, and a slow picture then held up
// the sound (ENGINE.md).
//
// The lock is held for who has which bytes and never over a GL call or a
// copy.
final class PassCopies {
	// Of all a sound reads in one frame. More is no list of numbers but a
	// picture, and would cost each frame milliseconds.
	static final int MOST = 1 << 20;
	// Frames the GPU may be behind; one more is not asked for.
	private static final int UNDER_WAY = 3;

	private record Level(int read, int level, int width, int height,
			int offset, int size) {
	}

	private record Asked(int buffer, long fence, @NonNull List<Level> levels,
			int size) {
	}

	private record Texels(@NonNull ByteBuffer bytes,
			@NonNull List<Level> levels) {
	}

	// What the picture drew into an output of a pass last, or null.
	interface Drawn {
		@Nullable
		GlTexture2D of(int pass, int output);
	}

	@NonNull
	private final GlDevice device;
	@NonNull
	private final RenderPlan plan;
	@NonNull
	private final List<RenderPlan.Drawn> reads;
	@NonNull
	private final TargetFormats formats;
	private volatile boolean wanted;
	// Why the sound reads black.
	@Nullable
	private volatile Said.Kind refusal;
	@Nullable
	private volatile Runnable onWanted;
	// The picture's: what the GPU was asked for, the oldest first, and which
	// textures were asked for last, with the picture each held.
	private final ArrayDeque<Asked> asked = new ArrayDeque<>();
	@NonNull
	private final GlTexture2D[] sources;
	@NonNull
	private final int[] sent;
	// Under the lock: the newest the sound has not taken, bytes to write
	// into again, and whether what the sound has is of a picture that began
	// anew.
	@Nullable
	private Texels newest;
	@Nullable
	private ByteBuffer spare;
	private boolean blank;
	// The sound's, and whether they hold a picture.
	@NonNull
	private final GlTexture2D[] textures;
	private List<Level> made = List.of();
	private boolean holds;

	PassCopies(@NonNull GlDevice device, @NonNull RenderPlan plan,
			@NonNull List<RenderPlan.Drawn> reads,
			@NonNull TargetFormats formats) {
		this.device = device;
		this.plan = plan;
		this.reads = reads;
		this.formats = formats;
		sources = new GlTexture2D[reads.size()];
		sent = new int[2 * reads.size()];
		textures = new GlTexture2D[reads.size()];
	}

	// Before the sound knows it: run on the sound's thread when it begins
	// to want copies, as the picture may rest.
	void setOnWanted(@NonNull Runnable onWanted) {
		this.onWanted = onWanted;
	}

	// The sound's thread. While it is neither heard nor read there are
	// none, and the picture does nothing for it.
	void want(boolean wanted) {
		boolean begins = wanted && !this.wanted;
		this.wanted = wanted;
		var onWanted = this.onWanted;
		if (begins && onWanted != null) {
			onWanted.run();
		}
	}

	// Why there are none, or null.
	@Nullable
	Said.Kind refusal() {
		return refusal;
	}

	// The picture's thread, after a frame drew. False when the sound does not
	// have that frame yet, and it is to be offered again.
	boolean offer(@NonNull Drawn drawn) {
		if (!wanted || refusal != null) {
			forgetAsked(true);
			forget();
			return true;
		}
		collect();
		boolean known = true;
		for (int i = 0; i < sources.length; ++i) {
			var read = reads.get(i);
			var source = drawn.of(read.pass(), read.output());
			if (source == null || !source.isValid()) {
				return true;
			}
			sources[i] = source;
			known &= sent[2 * i] == source.getId() &&
					sent[2 * i + 1] == source.picture();
		}
		if (known) {
			return asked.isEmpty() || refusal != null;
		}
		if (asked.size() < UNDER_WAY) {
			ask();
		}
		return refusal != null;
	}

	private void ask() {
		if (!device.copiesTexels()) {
			// None is made there (PlanRuntime).
			return;
		}
		var levels = new ArrayList<Level>();
		long size = 0;
		for (int i = 0; i < sources.length; ++i) {
			int width = sources[i].getWidth();
			int height = sources[i].getHeight();
			int count = target(i).levels(new RenderPlan.Size(width, height));
			for (int level = 0; level < count; ++level) {
				int w = Math.max(1, width >> level);
				int h = Math.max(1, height >> level);
				long bytes = 4L * ShaderState.step(format(i)) * w * h;
				if (size + bytes > MOST) {
					refusal = Said.Kind.SOUND_READS_LARGE;
					return;
				}
				levels.add(new Level(i, level, w, h, (int) size, (int) bytes));
				size += bytes;
			}
		}
		// A new one each time: see GlDevice.mapBuffer().
		int buffer = device.createReadBuffer((int) size);
		for (var level : levels) {
			var format = format(level.read);
			device.copyTexels(sources[level.read], level.level, level.width,
					level.height, ShaderState.layout(format),
					ShaderState.type(format), buffer, level.offset);
		}
		for (int i = 0; i < sources.length; ++i) {
			sent[2 * i] = sources[i].getId();
			sent[2 * i + 1] = sources[i].picture();
		}
		asked.add(new Asked(buffer, device.createFence(), levels, (int) size));
	}

	// Lays down the newest that is there.
	private void collect() {
		Asked there = null;
		while (!asked.isEmpty() && device.hasPassed(asked.peek().fence)) {
			if (there != null) {
				device.deleteReadBuffer(there.buffer);
			}
			there = asked.remove();
			device.deleteFence(there.fence);
		}
		if (there == null) {
			return;
		}
		ByteBuffer bytes;
		synchronized (this) {
			bytes = spare;
			spare = null;
		}
		try {
			if (bytes == null || bytes.capacity() < there.size) {
				bytes = ByteBuffer.allocateDirect(there.size)
						.order(ByteOrder.nativeOrder());
			}
		} catch (OutOfMemoryError e) {
			device.deleteReadBuffer(there.buffer);
			refusal = Said.Kind.SOUND_READS_BLACK;
			return;
		}
		var mapped = device.mapBuffer(there.buffer, there.size);
		boolean whole = mapped != null;
		if (whole) {
			bytes.clear();
			bytes.put(mapped);
			whole = device.unmapBuffer(there.buffer);
		}
		device.deleteReadBuffer(there.buffer);
		synchronized (this) {
			if (!whole) {
				spare = bytes;
				return;
			}
			if (newest != null) {
				spare = newest.bytes;
			}
			newest = new Texels(bytes, there.levels);
		}
	}

	// The picture's thread: its textures are others now, so the next frame
	// is asked for whatever it holds.
	void forget() {
		Arrays.fill(sent, 0);
	}

	// The picture begins anew: until its first frame the sound reads black.
	void restart() {
		forgetAsked(true);
		forget();
		blank();
	}

	// The sound keeps what it has.
	void release() {
		forgetAsked(true);
	}

	// After the picture's context was lost with its objects.
	void discard() {
		forgetAsked(false);
		blank();
	}

	private synchronized void blank() {
		newest = null;
		blank = true;
	}

	private void forgetAsked(boolean delete) {
		for (var each : asked) {
			if (delete) {
				device.deleteFence(each.fence);
				device.deleteReadBuffer(each.buffer);
			}
		}
		asked.clear();
	}

	// The sound's thread, before a block: takes the newest that is there.
	void take(@NonNull GlDevice device) {
		Texels texels;
		synchronized (this) {
			holds &= !blank;
			blank = false;
			texels = newest;
			newest = null;
		}
		if (texels == null) {
			return;
		}
		if (texels.levels.equals(made) || make(device, texels.levels)) {
			upload(device, texels);
			holds = true;
		}
		synchronized (this) {
			spare = texels.bytes;
		}
	}

	private void upload(@NonNull GlDevice device, @NonNull Texels texels) {
		for (var level : texels.levels) {
			var format = format(level.read);
			var bytes = texels.bytes.duplicate();
			bytes.limit(level.offset + level.size).position(level.offset);
			device.writeTexels(textures[level.read], level.level, 0,
					level.width, level.height, ShaderState.layout(format),
					ShaderState.type(format),
					bytes.slice().order(ByteOrder.nativeOrder()));
		}
		for (int i = 0; i < textures.length; ++i) {
			if (generates(i)) {
				device.updateMipmap(textures[i]);
			}
		}
	}

	// The sound's thread. Whether there is a picture to read, or never
	// will be.
	boolean hasArrived(@NonNull GlDevice device) {
		take(device);
		return holds || refusal != null;
	}

	// The sound's thread. Null, which reads black, before the first.
	@Nullable
	GlTexture2D get(int pass, int output) {
		for (int i = 0; holds && i < reads.size(); ++i) {
			var read = reads.get(i);
			if (read.pass() == pass && read.output() == output) {
				return textures[i];
			}
		}
		return null;
	}

	// The sound's thread, which reads them no more.
	void leave(@NonNull GlDevice device) {
		wanted = false;
		drop(device);
	}

	private void drop(@NonNull GlDevice device) {
		for (int i = 0; i < textures.length; ++i) {
			device.deleteTexture(textures[i]);
			textures[i] = null;
		}
		made = List.of();
		holds = false;
	}

	// The sound's textures, as large as the passes. False, and the sound
	// reads black, when the device cannot.
	private boolean make(@NonNull GlDevice device,
			@NonNull List<Level> levels) {
		drop(device);
		String problem = null;
		for (var level : levels) {
			if (level.level > 0) {
				continue;
			}
			int i = level.read;
			var format = format(i);
			var texture = textures[i] = device.createTexture2D();
			int count = target(i).levels(
					new RenderPlan.Size(level.width, level.height));
			var refused = count > 1
					? device.allocateLevels(texture, level.width, level.height,
							count, formats.internalFormat(format))
					: device.allocateTexture2D(texture, level.width,
							level.height, formats.internalFormat(format),
							formats.layout(format), formats.type(format));
			problem = problem != null ? problem : refused;
			texture.setWhole(format.whole);
			texture.setMipmaps(count > 1 || generates(i));
			device.applySampling(texture, Sampling.PASS);
		}
		if (problem != null) {
			drop(device);
			refusal = Said.Kind.SOUND_READS_BLACK;
			return false;
		}
		made = levels;
		return true;
	}

	@NonNull
	private RenderPlan.Target target(int i) {
		return plan.passes().get(reads.get(i).pass()).target();
	}

	private boolean generates(int i) {
		return reads.get(i).mipmaps() && target(i).levels() == 1 &&
				formats.noMipmaps(format(i), 1, 1) == null;
	}

	// Of four channels, as texels are read back: what a shader reads of
	// those a pass has not is in them.
	@NonNull
	private HostDirective.Format format(int i) {
		var format = plan.format(reads.get(i).pass(), reads.get(i).output());
		for (var four : HostDirective.Format.values()) {
			if (four.channels == 4 && four.bits == format.bits &&
					four.whole == format.whole) {
				return four;
			}
		}
		throw new IllegalStateException(format.name());
	}
}
