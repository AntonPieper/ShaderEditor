package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.Said;

/**
 * The numbers of an OpenEXR file, as they are (SPEC 4): one part in scan
 * lines, as {@link Exr} writes and other programs save it. A file comes
 * from anywhere, so each size and place it says is checked before memory
 * is taken for it. What is not read is a {@link Refused}.
 */
public final class ExrFile {
	/** Why a file is not read. */
	public static final class Refused extends Exception {
		private final Said.Kind kind;
		private final String[] values;

		private Refused(@NonNull Said.Kind kind, @NonNull String... values) {
			super(kind.name());
			this.kind = kind;
			this.values = values;
		}

		/** For the user, of the file called name. */
		@NonNull
		public Said said(@NonNull String name) {
			var all = new Object[values.length + 1];
			all[0] = name;
			System.arraycopy(values, 0, all, 1, values.length);
			return Said.of(kind, all);
		}
	}

	// As their numbers in a file.
	private static final String[] COMPRESSIONS = {"", "RLE", "ZIPS", "ZIP",
			"PIZ", "PXR24", "B44", "B44A", "DWAA", "DWAB", "HTJ2K256",
			"HTJ2K32"};
	private static final int RLE = 1;
	private static final int ZIP = 3;
	private static final int LARGEST_SIDE = 1 << 24;
	// Deflate makes no byte into more, and the other none into as many.
	private static final long MOST_PACKED = 1032;

	public final int width;
	public final int height;
	/** What holds it, four numbers a pixel where the file has three. */
	@NonNull
	public final Format format;

	private final ByteBuffer in;
	private final int compression;
	private final int top;
	// Which of red, green, blue and alpha each channel stored is.
	private final int[] places;
	private final int bytes;
	private final int row;
	// The most rows packed together.
	private final int rows;
	// Where the places of the blocks are.
	private final int table;

	/** Reads what file says of itself: its first bytes may be enough. */
	@NonNull
	public static ExrFile of(@NonNull byte[] file) throws Refused {
		try {
			return new ExrFile(ByteBuffer.wrap(file)
					.order(ByteOrder.LITTLE_ENDIAN));
		} catch (RuntimeException e) {
			// It ends, or a number in it is none that can be there.
			throw broken();
		}
	}

	/** Whether the file that starts so is one of whole numbers. */
	public static boolean isWhole(@NonNull byte[] head) {
		try {
			return FileKind.EXR.equals(FileKind.picture(head)) &&
					of(head).format.whole;
		} catch (Refused e) {
			return false;
		}
	}

	/** Whether the file that starts so may become a texture. */
	public static boolean isTaken(@NonNull byte[] head) {
		try {
			of(head).checkSize();
			return true;
		} catch (Refused e) {
			return false;
		}
	}

	private ExrFile(@NonNull ByteBuffer in) throws Refused {
		this.in = in;
		int version = in.getInt(4);
		in.position(8);
		for (var kind : new Object[][]{{0x1000, "multi-part"},
				{0x800, "deep"}, {0x200, "tiled"}}) {
			if ((version & (int) kind[0]) != 0) {
				throw new Refused(Said.Kind.EXR_KIND, (String) kind[1]);
			}
		}
		check((version & 0xff) == 2);
		int packing = -1;
		int[] window = null;
		var names = new ArrayList<String>();
		var types = new ArrayList<Integer>();
		boolean sampled = false;
		for (String name; !(name = text()).isEmpty(); ) {
			String type = text();
			int size = in.getInt();
			check(size >= 0 && size <= in.remaining());
			int end = in.position() + size;
			if (name.equals("compression")) {
				packing = in.get() & 0xff;
			} else if (name.equals("dataWindow")) {
				window = new int[]{in.getInt(), in.getInt(), in.getInt(),
						in.getInt()};
			} else if (name.equals("channels") && type.equals("chlist")) {
				for (String channel; !(channel = text()).isEmpty(); ) {
					names.add(channel);
					types.add(in.getInt());
					in.getInt();
					sampled |= in.getInt() != 1 | in.getInt() != 1;
				}
			}
			in.position(end);
		}
		table = in.position();
		check(window != null && packing >= 0 && !names.isEmpty());
		if (packing > ZIP) {
			throw new Refused(Said.Kind.EXR_KIND, packing <
					COMPRESSIONS.length ? COMPRESSIONS[packing]
					: "compression " + packing);
		}
		compression = packing;
		rows = packing == ZIP ? 16 : 1;
		places = places(names);
		int type = types.get(0);
		for (int other : types) {
			check(other >= 0 && other <= 2);
			if (other != type || sampled || places == null) {
				throw new Refused(Said.Kind.EXR_CHANNELS,
						list(names, types, sampled));
			}
		}
		long wide = (long) window[2] - window[0] + 1;
		long high = (long) window[3] - window[1] + 1;
		check(wide > 0 && wide <= LARGEST_SIDE &&
				high > 0 && high <= LARGEST_SIDE);
		width = (int) wide;
		height = (int) high;
		top = window[1];
		bytes = type == 1 ? 2 : 4;
		Format found = null;
		for (var one : Format.values()) {
			if (one.whole == (type == 0) && one.bits == bytes * 8 &&
					one.channels == (names.size() == 3 ? 4 : names.size())) {
				found = one;
			}
		}
		format = found;
		row = width * names.size() * bytes;
	}

	// Null where they are no colour and not alone.
	private static int[] places(@NonNull List<String> names) {
		var places = new int[names.size()];
		int seen = 0;
		for (int i = 0; i < places.length && places.length > 1; ++i) {
			places[i] = names.get(i).length() == 1
					? "RGBA".indexOf(names.get(i)) : -1;
			if (places[i] < 0) {
				return null;
			}
			seen |= 1 << places[i];
		}
		return places.length == 1 || seen == (1 << places.length) - 1 &&
				places.length < 5 ? places : null;
	}

	@NonNull
	private static String list(@NonNull List<String> names,
			@NonNull List<Integer> types, boolean sampled) {
		var list = new StringBuilder();
		for (int i = 0; i < names.size() && list.length() < 100; ++i) {
			list.append(i > 0 ? ", " : "").append(names.get(i)).append(' ')
					.append(new String[]{"uint", "half", "float"}[
							types.get(i) % 3]);
		}
		return list + (list.length() < 100 ? "" : " …") +
				(sampled ? " (subsampled)" : "");
	}

	@NonNull
	private String text() throws Refused {
		int from = in.position();
		while (in.get() != 0) {
			check(in.position() - from < 256);
		}
		return new String(in.array(), from, in.position() - from - 1,
				StandardCharsets.UTF_8);
	}

	/** The bytes its texture takes. */
	long size() {
		return (long) width * height * format.channels * bytes;
	}

	/**
	 * Its texels as GL takes them in {@link #format}, the lowest row first;
	 * alpha is 1 where the file has three channels.
	 */
	@NonNull
	ByteBuffer texels() throws Refused {
		checkBlocks();
		// On Android 6 they are on the heap too. With them goes what a block
		// takes: packed, mixed and a line.
		var out = Room.whole(size() + 3L * row * rowsOf(0),
				() -> ByteBuffer.allocateDirect((int) size()))
				.order(ByteOrder.LITTLE_ENDIAN);
		int texel = format.channels * bytes;
		var line = ByteBuffer.allocate(width * texel)
				.order(ByteOrder.LITTLE_ENDIAN);
		for (int x = 0; places.length == 3 && x < width; ++x) {
			int at = x * texel + 3 * bytes;
			if (format.whole) {
				line.putInt(at, 1);
			} else if (bytes == 2) {
				line.putShort(at, (short) 0x3c00);
			} else {
				line.putFloat(at, 1f);
			}
		}
		byte[] to = line.array();
		var inflater = new Inflater();
		try {
			for (int y = 0; y < height; y += rows) {
				byte[] block = block(y / rows, inflater);
				int from = 0;
				for (int i = y; i < Math.min(height, y + rows); ++i) {
					for (int place : places) {
						for (int at = place * bytes; at < to.length;
								at += texel, from += bytes) {
							to[at] = block[from];
							to[at + 1] = block[from + 1];
							if (bytes == 4) {
								to[at + 2] = block[from + 2];
								to[at + 3] = block[from + 3];
							}
						}
					}
					out.position((height - 1 - i) * to.length);
					out.put(to);
				}
			}
		} finally {
			inflater.end();
		}
		out.position(0);
		return out;
	}

	/**
	 * Every step-th pixel as an opaque colour of 8 bits a channel, the
	 * upper row first: from 0 to 1, and of whole numbers the lowest 8 bits,
	 * as the passes sheet shows a pass.
	 */
	@NonNull
	public int[] colors(int step) throws Refused {
		checkBlocks();
		int wide = Math.max(1, width / step);
		int high = Math.max(1, height / step);
		var colors = new int[wide * high];
		var inflater = new Inflater();
		try {
			ByteBuffer block = null;
			for (int i = 0, was = -1; i < high; ++i) {
				int y = i * step;
				if (y / rows != was) {
					was = y / rows;
					block = ByteBuffer.wrap(block(was, inflater))
							.order(ByteOrder.LITTLE_ENDIAN);
				}
				for (int x = 0; x < wide; ++x) {
					int color = 0xff000000;
					for (int c = 0; c < places.length; ++c) {
						int at = y % rows * row +
								(c * width + x * step) * bytes;
						color |= places[c] == 3 ? 0
								: color(block, at) << 16 - 8 * places[c];
					}
					colors[i * wide + x] = color;
				}
			}
		} finally {
			inflater.end();
		}
		return colors;
	}

	private int color(@NonNull ByteBuffer block, int at) {
		if (format.whole) {
			return block.getInt(at) & 0xff;
		}
		float value;
		if (bytes == 4) {
			value = block.getFloat(at);
		} else {
			int half = block.getShort(at);
			// What is no number, or below 0, is 0; above 1 all are 1.
			value = half < 0 || half > 0x7c00 ? 0 : half >= 0x3c00 ? 1
					: half < 0x400 ? half * 0x1p-24f
					: Float.intBitsToFloat((half << 13) + (112 << 23));
		}
		return value > 0 ? (int) (Math.min(1, value) * 255 + .5f) : 0;
	}

	private int rowsOf(int block) {
		return Math.min(rows, height - block * rows);
	}

	/** That its texture may be made, which its first bytes tell. */
	void checkSize() throws Refused {
		// What the largest PNG takes.
		long most = 4L * ProjectLimits.DEFAULT.imagePixels();
		if (size() > most) {
			throw new Refused(Said.Kind.EXR_TOO_LARGE,
					String.valueOf((size() - 1 >> 20) + 1),
					String.valueOf(most >> 20));
		}
	}

	// That each block is there, is the one of its rows, and is large enough
	// to hold them: a small file cannot ask for much memory.
	private void checkBlocks() throws Refused {
		checkSize();
		int count = (height + rows - 1) / rows;
		long first = table + 8L * count;
		check(first <= in.limit());
		for (int i = 0; i < count; ++i) {
			long at = in.getLong(table + 8 * i);
			check(at >= first && at <= in.limit() - 8);
			int packed = in.getInt((int) at + 4);
			long size = (long) row * rowsOf(i);
			check(in.getInt((int) at) == top + i * rows &&
					packed > 0 && packed <= in.limit() - at - 8 &&
					(compression == 0 ? packed == size : packed <= size &&
							packed * MOST_PACKED >= size));
		}
	}

	// The numbers of a block, channel by channel in each row.
	@NonNull
	private byte[] block(int i, @NonNull Inflater inflater) throws Refused {
		int at = (int) in.getLong(table + 8 * i);
		int packed = in.getInt(at + 4);
		at += 8;
		var block = new byte[row * rowsOf(i)];
		// What packing made no smaller is stored as it was.
		if (packed == block.length) {
			System.arraycopy(in.array(), at, block, 0, packed);
			return block;
		}
		var mixed = new byte[block.length];
		if (compression == RLE) {
			unrun(at, at + packed, mixed);
		} else {
			inflate(at, packed, inflater, mixed);
		}
		// Each byte was stored as its difference to the one before, the even
		// ones in front of the odd ones.
		for (int b = 1; b < mixed.length; ++b) {
			mixed[b] += (byte) (mixed[b - 1] - 128);
		}
		int half = (mixed.length + 1) / 2;
		for (int b = 0; b < mixed.length; ++b) {
			block[b] = mixed[(b & 1) * half + b / 2];
		}
		return block;
	}

	private void inflate(int at, int packed, @NonNull Inflater inflater,
			@NonNull byte[] into) throws Refused {
		inflater.reset();
		inflater.setInput(in.array(), at, packed);
		try {
			for (int to = 0, got; to < into.length; to += got) {
				got = inflater.inflate(into, to, into.length - to);
				check(got > 0);
			}
			// Its checksum is read behind the last byte.
			check(inflater.inflate(new byte[1]) == 0 && inflater.finished());
		} catch (DataFormatException e) {
			throw broken();
		}
	}

	private void unrun(int at, int end, @NonNull byte[] into) throws Refused {
		byte[] from = in.array();
		int to = 0;
		while (at < end) {
			int count = from[at++];
			int length = count < 0 ? -count : count + 1;
			check(length <= into.length - to &&
					(count < 0 ? length : 1) <= end - at);
			for (int i = 0; i < length; ++i) {
				into[to++] = from[count < 0 ? at + i : at];
			}
			at += count < 0 ? length : 1;
		}
		check(to == into.length);
	}

	private static void check(boolean whole) throws Refused {
		if (!whole) {
			throw broken();
		}
	}

	@NonNull
	private static Refused broken() {
		return new Refused(Said.Kind.EXR_BROKEN);
	}
}
