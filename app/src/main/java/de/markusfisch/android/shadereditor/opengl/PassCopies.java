package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;

// What a sound reads of the picture. The two are drawn on threads of
// their own, in contexts that share textures, and neither waits for the
// other: after a frame the picture copies the passes the sound names, all
// of one frame together, into a set the sound does not hold, with a fence
// behind; before a block the sound takes the newest set whose fence has
// passed, and holds it until a newer one has. A frame that finds no set
// free writes over the copy made last and not the one before, which would
// never pass where every frame did so.
//
// The lock is held for who has which set and never over a GL call. A set
// given up while the sound has it is deleted by the sound.
final class PassCopies {
	// One the sound holds, one on its way, one to draw into.
	private static final int COUNT = 3;

	private enum Whose {PICTURE, NOBODY, SOUND}

	private static final class Copy {
		private final GlTexture2D[] textures;
		// By output read, then by level; of the picture's context alone.
		private final GlFramebuffer[][] framebuffers;
		// NOBODY's is made, and the sound has not looked at it.
		private Whose whose = Whose.PICTURE;
		private long fence;
		private long number;
		private boolean gone;
		// It is of a picture that began anew: not to be read any more.
		private boolean stale;

		private Copy(int count) {
			textures = new GlTexture2D[count];
			framebuffers = new GlFramebuffer[count][];
		}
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
	// Why there are none on this device.
	private volatile boolean refused;
	@Nullable
	private volatile Runnable onWanted;
	// The picture's: the sets, null before the first, and which textures
	// were copied last, with the picture each held.
	@Nullable
	private Copy[] copies;
	@Nullable
	private GlFramebuffer reader;
	@NonNull
	private final GlTexture2D[] sources;
	@NonNull
	private final int[] sent;
	private long number;
	// The sound's.
	@Nullable
	private Copy held;

	PassCopies(@NonNull GlDevice device, @NonNull RenderPlan plan,
			@NonNull List<RenderPlan.Drawn> reads,
			@NonNull TargetFormats formats) {
		this.device = device;
		this.plan = plan;
		this.reads = reads;
		this.formats = formats;
		sources = new GlTexture2D[reads.size()];
		sent = new int[2 * reads.size()];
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

	// Whether the device had no room for them.
	boolean isRefused() {
		return refused;
	}

	// The picture's thread, after a frame drew. False when what it drew
	// could not be copied just now, and is to be offered again.
	boolean offer(@NonNull Drawn drawn) {
		if (!wanted || refused) {
			if (copies != null) {
				giveUp(true);
			}
			return true;
		}
		boolean sized = copies != null;
		boolean known = sized;
		for (int i = 0; i < sources.length; ++i) {
			var read = reads.get(i);
			var source = drawn.of(read.pass(), read.output());
			if (source == null || !source.isValid()) {
				return true;
			}
			sources[i] = source;
			known &= sent[2 * i] == source.getId() &&
					sent[2 * i + 1] == source.picture();
			sized &= copies != null &&
					copies[0].textures[i].getWidth() == source.getWidth() &&
					copies[0].textures[i].getHeight() == source.getHeight();
		}
		if (known && sized) {
			return true;
		}
		if (!sized) {
			giveUp(false);
			if (!make()) {
				refused = true;
				giveUp(true);
				return true;
			}
		}
		var copy = toDraw();
		if (copy == null) {
			return false;
		}
		if (copy.fence != 0) {
			device.deleteFence(copy.fence);
			copy.fence = 0;
		}
		for (int i = 0; i < sources.length; ++i) {
			for (int level = 0; level < copy.framebuffers[i].length; ++level) {
				device.copyLevel(sources[i], level, reader,
						copy.framebuffers[i][level]);
			}
			if (generates(i)) {
				device.updateMipmap(copy.textures[i]);
			}
			sent[2 * i] = sources[i].getId();
			sent[2 * i + 1] = sources[i].picture();
		}
		device.bindFramebuffer(null);
		// The swap that ends the frame sends it to the GPU.
		copy.fence = device.createFence();
		synchronized (this) {
			copy.number = ++number;
			copy.whose = Whose.NOBODY;
		}
		return true;
	}

	// The next frame is copied whatever it holds, as the textures are
	// others. With blank it is of a picture that began anew, so until then
	// the sound reads black; else it keeps what it has.
	void giveUp(boolean blank) {
		giveUp(blank, true);
	}

	// After the context was lost with its objects.
	void discard() {
		giveUp(true, false);
	}

	private void giveUp(boolean blank, boolean delete) {
		var copies = this.copies;
		var left = new ArrayList<Copy>();
		synchronized (this) {
			if (blank && held != null) {
				held.stale = true;
			}
			for (var copy : copies != null ? copies : new Copy[0]) {
				copy.gone = true;
				copy.stale |= blank;
				if (copy.whose != Whose.SOUND) {
					left.add(copy);
				}
			}
			this.copies = null;
		}
		if (copies == null || !delete) {
			return;
		}
		for (var copy : copies) {
			for (var framebuffers : copy.framebuffers) {
				for (var framebuffer : framebuffers != null ? framebuffers
						: new GlFramebuffer[0]) {
					device.deleteFramebuffer(framebuffer);
				}
			}
		}
		device.deleteFramebuffer(reader);
		reader = null;
		for (var copy : left) {
			delete(copy, device);
		}
	}

	// The sound's thread, before a block: takes the newest that is there.
	void take(@NonNull GlDevice device) {
		var waiting = new ArrayList<Copy>();
		Copy before = held;
		synchronized (this) {
			if (before != null && before.stale) {
				held = null;
			} else {
				before = null;
			}
			for (var copy : copies != null ? copies : new Copy[0]) {
				if (copy.whose == Whose.NOBODY) {
					copy.whose = Whose.SOUND;
					waiting.add(copy);
				}
			}
		}
		release(before, Whose.PICTURE, device);
		waiting.sort((a, b) -> Long.compare(b.number, a.number));
		boolean found = false;
		for (var copy : waiting) {
			if (found) {
				release(copy, Whose.PICTURE, device);
			} else if (device.hasPassed(copy.fence)) {
				found = true;
				before = held;
				synchronized (this) {
					held = copy;
				}
				release(before, Whose.PICTURE, device);
			} else {
				release(copy, Whose.NOBODY, device);
			}
		}
	}

	// The sound's thread. Whether there is a picture to read, or never
	// will be.
	boolean hasArrived(@NonNull GlDevice device) {
		take(device);
		return held != null || refused;
	}

	// The sound's thread. Null, which reads black, before the first.
	@Nullable
	GlTexture2D get(int pass, int output) {
		for (int i = 0; held != null && i < reads.size(); ++i) {
			var read = reads.get(i);
			if (read.pass() == pass && read.output() == output) {
				return held.textures[i];
			}
		}
		return null;
	}

	// The sound's thread, which reads them no more.
	void leave(@NonNull GlDevice device) {
		wanted = false;
		Copy before = held;
		synchronized (this) {
			held = null;
		}
		release(before, Whose.PICTURE, device);
	}

	private void release(@Nullable Copy copy, @NonNull Whose to,
			@NonNull GlDevice device) {
		if (copy == null) {
			return;
		}
		boolean gone;
		synchronized (this) {
			gone = copy.gone;
			if (!gone) {
				copy.whose = to;
			}
		}
		if (gone) {
			delete(copy, device);
		}
	}

	private static void delete(@NonNull Copy copy, @NonNull GlDevice device) {
		for (var texture : copy.textures) {
			device.deleteTexture(texture);
		}
		if (copy.fence != 0) {
			device.deleteFence(copy.fence);
			copy.fence = 0;
		}
	}

	@Nullable
	private synchronized Copy toDraw() {
		Copy newest = null;
		for (var copy : copies != null ? copies : new Copy[0]) {
			if (copy.whose == Whose.PICTURE) {
				return copy;
			} else if (copy.whose == Whose.NOBODY &&
					(newest == null || copy.number > newest.number)) {
				newest = copy;
			}
		}
		if (newest != null) {
			newest.whose = Whose.PICTURE;
		}
		return newest;
	}

	@NonNull
	private RenderPlan.Target target(int i) {
		return plan.passes().get(reads.get(i).pass()).target();
	}

	private boolean generates(int i) {
		return reads.get(i).mipmaps() && target(i).levels() == 1 &&
				formats.noMipmaps(format(i), 1, 1) == null;
	}

	@NonNull
	private HostDirective.Format format(int i) {
		return plan.format(reads.get(i).pass(), reads.get(i).output());
	}

	// As large as the sources. False when the device cannot.
	private boolean make() {
		reader = device.createFramebuffer();
		var made = new Copy[COUNT];
		for (int c = 0; c < COUNT; ++c) {
			made[c] = new Copy(sources.length);
		}
		synchronized (this) {
			copies = made;
		}
		Arrays.fill(sent, 0);
		boolean whole = true;
		for (var copy : made) {
			for (int i = 0; i < sources.length; ++i) {
				copy.textures[i] = device.createTexture2D();
				whole = whole && make(copy, i);
			}
		}
		device.bindFramebuffer(null);
		return whole;
	}

	private boolean make(@NonNull Copy copy, int i) {
		var format = format(i);
		var texture = copy.textures[i];
		int width = sources[i].getWidth();
		int height = sources[i].getHeight();
		int levels = target(i).levels(new RenderPlan.Size(width, height));
		var problem = levels > 1
				? device.allocateLevels(texture, width, height, levels,
						formats.internalFormat(format))
				: device.allocateTexture2D(texture, width, height,
						formats.internalFormat(format), formats.layout(format),
						formats.type(format));
		texture.setWhole(format.whole);
		texture.setMipmaps(levels > 1 || generates(i));
		device.applySampling(texture, Sampling.PASS);
		copy.framebuffers[i] = new GlFramebuffer[levels];
		for (int level = 0; problem == null && level < levels; ++level) {
			var framebuffer = copy.framebuffers[i][level] =
					device.createFramebuffer();
			problem = device.attachColor(framebuffer, texture, 0, level);
			if (problem == null && device.checkFramebufferStatus(framebuffer) !=
					GLES20.GL_FRAMEBUFFER_COMPLETE) {
				return false;
			}
		}
		return problem == null;
	}
}
