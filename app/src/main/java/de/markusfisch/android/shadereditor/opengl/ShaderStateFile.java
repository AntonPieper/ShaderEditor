package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UTFDataFormatException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipException;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

/**
 * A shader's state as a file: MAGIC, the version, then as one zlib
 * stream, whose checksum tells a damaged file, the clocks, the passes with
 * a past and, in their order, the texels ShaderState.read() gives, low
 * byte first as on every Android device. Everything else is big-endian.
 * What such a file says is trusted in nothing: whether it fits is decided
 * by the targets of the build that draws (PlanRuntime.refuses).
 */
public final class ShaderStateFile {
	private static final long MAGIC = 0x5345207374617465L; // "SE state"
	private static final int VERSION = 1;
	// More than any plan or device has.
	private static final int MOST_PASSES = 4096;
	private static final int LARGEST_SIZE = 1 << 16;

	private ShaderStateFile() {
	}

	// Any thread but one that draws. Leaves out open. It may be done again
	// when out fails, as for want of space.
	public static void write(@NonNull ShaderState state,
			@NonNull OutputStream out) throws IOException {
		var pasts = state.pasts();
		if (pasts == null) {
			throw new IOException("the state is gone");
		}
		var head = new DataOutputStream(out);
		head.writeLong(MAGIC);
		head.writeInt(VERSION);
		var deflater = new Deflater(Deflater.BEST_SPEED);
		try {
			var packed = new DeflaterOutputStream(out, deflater, 1 << 14);
			var data = new DataOutputStream(packed);
			var clock = state.clock;
			data.writeFloat(clock.time());
			data.writeInt(clock.frame());
			data.writeInt(clock.lastFrame());
			data.writeFloat(clock.delta());
			data.writeFloat(clock.speed());
			data.writeFloat(clock.runtime());
			data.writeFloat(clock.startRandom());
			data.writeLong(clock.runtimeNanos());
			data.writeInt(state.sample);
			data.writeInt(state.clocks.size());
			for (var entry : state.clocks.entrySet()) {
				data.writeUTF(entry.getKey().toString());
				entry.getValue().save(data);
			}
			data.writeInt(pasts.size());
			for (var past : pasts) {
				data.writeUTF(past.file().toString());
				data.writeInt(past.size().width());
				data.writeInt(past.size().height());
				data.writeInt(past.locations());
				for (var format : past.formats()) {
					data.writeUTF(format.name());
				}
				data.writeInt(past.completed().length /
						past.formats().size());
				data.writeBoolean(past.older() != null);
			}
			for (var past : pasts) {
				for (var texels : past.completed()) {
					data.write(texels);
				}
				for (int i = 0; past.older() != null &&
						i < past.older().length; ++i) {
					data.write(past.older()[i]);
				}
			}
			packed.finish();
		} finally {
			deflater.end();
		}
	}

	// Any thread but one that draws. An IOException is the storage's.
	@NonNull
	public static ShaderState read(@NonNull InputStream in)
			throws IOException, StateRefused {
		return read(in, Runtime.getRuntime().maxMemory() / 2);
	}

	// most is how many bytes of texels are taken into memory.
	@VisibleForTesting
	@NonNull
	static ShaderState read(@NonNull InputStream in, long most)
			throws IOException, StateRefused {
		var inflater = new Inflater();
		try {
			var head = new DataInputStream(in);
			long magic;
			try {
				magic = head.readLong();
			} catch (EOFException e) {
				throw StateRefused.noState();
			}
			if (magic != MAGIC) {
				throw StateRefused.noState();
			}
			int version = head.readInt();
			if (version > VERSION) {
				throw StateRefused.newer();
			}
			check(version == VERSION);
			return unpack(new DataInputStream(new InflaterInputStream(in,
					inflater, 1 << 14)), most);
		} catch (EOFException | ZipException | UTFDataFormatException e) {
			throw StateRefused.damaged();
		} catch (OutOfMemoryError e) {
			throw StateRefused.tooLarge();
		} finally {
			inflater.end();
		}
	}

	@NonNull
	private static ShaderState unpack(@NonNull DataInputStream data,
			long most) throws IOException, StateRefused {
		var clock = new EngineInputs.Clock(number(data), count(data),
				count(data), number(data), number(data), number(data),
				number(data), data.readLong());
		int sample = count(data);
		var clocks = new HashMap<ProjectPath, PassClock>();
		for (int i = passes(data); i > 0; --i) {
			clocks.put(ProjectPath.of(data.readUTF()), PassClock.load(data));
		}
		var pasts = new ArrayList<ShaderState.Past>();
		var files = new HashSet<ProjectPath>();
		long bytes = 0;
		for (int i = passes(data); i > 0; --i) {
			var file = ProjectPath.of(data.readUTF());
			check(files.add(file));
			var size = new RenderPlan.Size(data.readInt(), data.readInt());
			check(size.width() > 0 && size.width() <= LARGEST_SIZE &&
					size.height() > 0 && size.height() <= LARGEST_SIZE);
			int locations = data.readInt();
			check(locations != 0);
			var formats = new ArrayList<Format>();
			for (int l = Integer.bitCount(locations); l > 0; --l) {
				formats.add(format(data.readUTF()));
			}
			int levels = data.readInt();
			check(levels > 0 && levels <= size.levels());
			var completed = new byte[formats.size() * levels][];
			var older = data.readBoolean() ? new byte[completed.length][]
					: null;
			var past = new ShaderState.Past(file, size, formats, locations,
					completed, older);
			for (int slot = 0; slot < completed.length; ++slot) {
				bytes += length(past, slot) * (older != null ? 2 : 1);
			}
			// Before the first of them is made.
			if (bytes > most) {
				throw StateRefused.tooLarge();
			}
			pasts.add(past);
		}
		for (var past : pasts) {
			fill(data, past, past.completed());
			if (past.older() != null) {
				fill(data, past, past.older());
			}
		}
		// Reads on to the checksum.
		check(data.read() == -1 && !pasts.isEmpty());
		return new ShaderState(null, null, pasts, clocks, clock, sample);
	}

	private static void fill(@NonNull DataInputStream data,
			@NonNull ShaderState.Past past, @NonNull byte[][] texels)
			throws IOException, StateRefused {
		for (int slot = 0; slot < texels.length; ++slot) {
			long length = length(past, slot);
			if (length > Integer.MAX_VALUE) {
				throw StateRefused.tooLarge();
			}
			texels[slot] = new byte[(int) length];
			data.readFully(texels[slot]);
		}
	}

	// Of the texels at slot, an out variable read and a level of it.
	private static long length(@NonNull ShaderState.Past past, int slot) {
		int levels = past.completed().length / past.formats().size();
		var size = past.size().level(slot % levels);
		var format = past.formats().get(slot / levels);
		return (long) size.width() * size.height() * format.channels *
				ShaderState.channelBytes(format);
	}

	@NonNull
	private static Format format(@NonNull String name) throws StateRefused {
		for (var format : Format.values()) {
			if (format.name().equals(name)) {
				return format;
			}
		}
		throw StateRefused.damaged();
	}

	private static int passes(@NonNull DataInputStream data)
			throws IOException, StateRefused {
		int count = count(data);
		check(count <= MOST_PASSES);
		return count;
	}

	static int count(@NonNull DataInputStream data)
			throws IOException, StateRefused {
		int count = data.readInt();
		check(count >= 0);
		return count;
	}

	static float number(@NonNull DataInputStream data)
			throws IOException, StateRefused {
		float number = data.readFloat();
		check(number >= 0 && number <= Float.MAX_VALUE);
		return number;
	}

	private static void check(boolean holds) throws StateRefused {
		if (!holds) {
			throw StateRefused.damaged();
		}
	}
}
