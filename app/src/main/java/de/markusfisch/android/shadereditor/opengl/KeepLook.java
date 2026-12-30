package de.markusfisch.android.shadereditor.opengl;

import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// Reads what a shader keeps back from the GPU, for Keep. No frame waits for
// it: the GPU copies it behind a frame, and once a fence says that it did, the
// frames after take it out a slice each. GL thread only.
final class KeepLook {
	// One output of a pass at one level. name is what is kept of it.
	record Part(@NonNull String name, @Nullable ProjectPath file,
			int location, @NonNull Format format,
			@NonNull GlTexture2D texture, int level, int width, int height) {
		// As it is read back.
		private long size() {
			return (long) width * height * 4 * ShaderState.step(format);
		}

		// As it is kept.
		private int length() {
			return width * height * format.channels *
					ShaderState.channelBytes(format);
		}
	}

	// What is kept of a world, under name.
	record World(@NonNull String name, @NonNull WorldWindow window,
			@NonNull WorldWindow.Pictures pictures) {
	}

	// Pixels one frame takes out: under a millisecond on a slow phone.
	private static final int SLICE = 1 << 16;
	// Most bytes the GPU holds for a look, as it gives four numbers a pixel
	// of every format: what needs more is read by now() only.
	private static final int MOST = 1 << 26;

	// What the small picture of the screen is found under: no name of the store.
	private static final String SHOT = "";

	@NonNull
	private final GlDevice device;
	private List<Part> parts;
	private Keep keep;
	private int number;
	private int era;
	// Whether the look is also to be written.
	private boolean write;
	// 0 for none.
	private int buffer;
	private int size;
	private long fence;
	// Not null while the frames take it out: part at, from pixel on.
	private ByteBuffer mapped;
	private int at;
	private int pixel;
	private ByteBuffer texels;
	private Map<String, byte[]> found;
	// Not null while it is on its way into its pages.
	private World world;

	KeepLook(@NonNull GlDevice device) {
		this.device = device;
	}

	boolean isBusy() {
		return buffer != 0 || world != null;
	}

	// False where it cannot.
	// turn: of what the textures hold (Keep.turn()). write: see Keep.take().
	// shot: the screen, small, or null.
	boolean begin(@NonNull List<Part> parts, @NonNull Keep keep, int turn,
			boolean write, @Nullable GlTexture2D shot,
			@Nullable World world) {
		if (parts.isEmpty() && world == null) {
			return true;
		}
		if (world != null) {
			world.window.beginsLook();
		}
		parts = with(parts, shot);
		long all = 0;
		for (var part : parts) {
			all += part.size();
		}
		if (all > MOST || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
			// See GlDevice.copiesTexels().
			return false;
		}
		size = (int) all;
		this.parts = parts;
		this.keep = keep;
		this.write = write;
		number = keep.nextLook(turn);
		era = keep.era();
		found = new LinkedHashMap<>();
		this.world = world;
		if (world != null) {
			world.window.look(world.pictures);
			if (size == 0) {
				return true;
			}
		}
		buffer = device.createReadBuffer(size);
		int offset = 0;
		for (var part : parts) {
			device.copyTexels(part.texture, part.level, 0, 0, part.width,
					part.height, ShaderState.layout(part.format),
					ShaderState.type(part.format), buffer, offset);
			offset += (int) part.size();
		}
		fence = device.createFence();
		return true;
	}

	// Once a frame while it is busy. False when it came to nothing.
	boolean step() {
		if (buffer == 0) {
			return takeWithWorld();
		}
		if (fence != 0) {
			if (!device.hasPassed(fence)) {
				return true;
			}
			device.deleteFence(fence);
			fence = 0;
			mapped = device.mapBuffer(buffer, size);
			if (mapped == null) {
				drop();
				return false;
			}
			mapped.order(ByteOrder.nativeOrder());
		}
		for (int left = SLICE; left > 0 && at < parts.size(); ) {
			var part = parts.get(at);
			if (texels == null) {
				byte[] all;
				try {
					all = new byte[part.length()];
				} catch (OutOfMemoryError e) {
					// The next look may have the room.
					drop();
					return false;
				}
				found.put(part.name, all);
				texels = ByteBuffer.wrap(all).order(ByteOrder.nativeOrder());
			}
			int count = Math.min(left, part.width * part.height - pixel);
			ShaderState.pack(mapped, count, part.format, texels);
			left -= count;
			pixel += count;
			if (pixel == part.width * part.height) {
				++at;
				pixel = 0;
				texels = null;
			}
		}
		if (at < parts.size()) {
			return true;
		}
		mapped = null;
		boolean whole = device.unmapBuffer(buffer);
		if (whole && world != null) {
			device.deleteReadBuffer(buffer);
			buffer = 0;
			return true;
		}
		if (whole) {
			keep.take(number, era, found, false, write, shotOf(found));
		}
		drop();
		return whole;
	}

	// Once all else was taken out.
	private boolean takeWithWorld() {
		if (world.window.isLooking()) {
			return true;
		}
		var save = world.window.takeSave();
		if (save != null) {
			keep.take(number, era, found, false, write, shotOf(found),
					world.name, save);
		}
		drop();
		return save != null;
	}

	// The same at once, waiting for the GPU but for what pasts, read of the
	// same frame, have. All of it or nothing: what is kept is of one frame.
	// False for nothing.
	boolean now(@NonNull List<Part> parts, @NonNull Keep keep, int turn,
			@Nullable List<ShaderState.Past> pasts, boolean needed,
			@Nullable GlTexture2D shot, @Nullable World world) {
		if (world != null) {
			world.window.beginsLook();
		}
		int era = keep.era();
		int number = keep.nextLook(turn);
		var found = new LinkedHashMap<String, byte[]>();
		try {
			for (var part : parts.isEmpty() && world == null ? parts
					: with(parts, shot)) {
				var texels = past(part, pasts);
				if (texels == null) {
					texels = ShaderState.read(device, part.texture,
							part.level, part.format);
				}
				if (texels == null) {
					return false;
				}
				found.put(part.name, texels);
			}
		} catch (OutOfMemoryError e) {
			return false;
		}
		var save = world != null ? world.window.lookNow(world.pictures) : null;
		if (world != null && save == null) {
			return false;
		}
		if (!found.isEmpty() || world != null) {
			keep.take(number, era, found, needed, true, shotOf(found),
					world != null ? world.name : null, save);
		}
		return true;
	}

	@NonNull
	private static List<Part> with(@NonNull List<Part> parts,
			@Nullable GlTexture2D shot) {
		if (shot == null) {
			return parts;
		}
		var all = new ArrayList<>(parts);
		all.add(new Part(SHOT, null, 0, Format.RGBA8, shot, 0,
				shot.getWidth(), shot.getHeight()));
		return all;
	}

	@Nullable
	private static Keep.Shot shotOf(@NonNull Map<String, byte[]> found) {
		var texels = found.remove(SHOT);
		return texels == null ? null
				: () -> ShaderRenderPipeline.encodeSmall(texels);
	}

	@Nullable
	private static byte[] past(@NonNull Part part,
			@Nullable List<ShaderState.Past> pasts) {
		for (int i = 0; pasts != null && i < pasts.size(); ++i) {
			var past = pasts.get(i);
			if (past.file().equals(part.file) &&
					(past.locations() & 1 << part.location) != 0) {
				int slot = Integer.bitCount(past.locations() &
						(1 << part.location) - 1);
				return past.completed()[slot * past.levels() + part.level];
			}
		}
		return null;
	}

	void drop() {
		if (buffer != 0) {
			// Which unmaps it.
			device.deleteReadBuffer(buffer);
		}
		if (fence != 0) {
			device.deleteFence(fence);
		}
		discard();
	}

	// After the context was lost with what it had.
	void discard() {
		buffer = 0;
		fence = 0;
		mapped = null;
		at = 0;
		pixel = 0;
		texels = null;
		found = null;
		parts = null;
		keep = null;
		world = null;
	}
}
