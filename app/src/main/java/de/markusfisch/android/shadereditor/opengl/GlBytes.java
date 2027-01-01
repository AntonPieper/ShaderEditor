package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;

// Measuring only, not to land: the bytes each engine gave its textures and
// buffers, by kind, for dumpsys.
public final class GlBytes {
	interface Owner {
		@NonNull
		String name();
	}

	private static final Map<GlBytes, Boolean> ALL = new WeakHashMap<>();

	private record Entry(@NonNull String kind, long bytes) {
	}

	private final Map<String, Entry> entries = new HashMap<>();
	private Owner owner = () -> "no engine";
	// Of an engine without a context since.
	private boolean ended = true;
	private long most;

	GlBytes() {
		synchronized (ALL) {
			ALL.put(this, true);
		}
	}

	synchronized void owner(@NonNull Owner owner) {
		this.owner = owner;
	}

	synchronized void clear(boolean ended) {
		this.ended = ended;
		entries.clear();
		most = 0;
	}

	synchronized void put(@NonNull String id, @Nullable String kind,
			long bytes) {
		var was = entries.get(id);
		entries.put(id, new Entry(kind != null ? kind
				: was != null ? was.kind : caller(), bytes));
		most = Math.max(most, sum());
	}

	synchronized void kind(@NonNull String id, @NonNull String kind) {
		var was = entries.get(id);
		if (was != null) {
			entries.put(id, new Entry(kind, was.bytes));
		}
	}

	// With the mip levels: a third more.
	synchronized void mipmaps(@NonNull String id) {
		var was = entries.get(id);
		if (was != null && !was.kind.endsWith("+mip")) {
			entries.put(id, new Entry(was.kind + "+mip", was.bytes * 4 / 3));
		}
	}

	synchronized void remove(@NonNull String id) {
		entries.remove(id);
	}

	private long sum() {
		long sum = 0;
		for (var entry : entries.values()) {
			sum += entry.bytes;
		}
		return sum;
	}

	@NonNull
	private static String caller() {
		for (var frame : new Throwable().getStackTrace()) {
			var name = frame.getClassName();
			name = name.substring(name.lastIndexOf('.') + 1);
			if (!name.startsWith("GlBytes") && !name.startsWith("GlDevice")) {
				return name;
			}
		}
		return "?";
	}

	private synchronized void print(@NonNull PrintWriter out) {
		var kinds = new TreeMap<String, long[]>();
		for (var entry : entries.values()) {
			var of = kinds.get(entry.kind);
			if (of == null) {
				kinds.put(entry.kind, of = new long[2]);
			}
			++of[0];
			of[1] += entry.bytes;
		}
		out.printf("GLBYTES %s%s: %.1f MB, most %.1f%n", owner.name(),
				ended ? " (no context)" : "", sum() / 1e6, most / 1e6);
		for (var kind : kinds.entrySet()) {
			out.printf("GLBYTES    %-24s %3d  %8.2f MB%n", kind.getKey(),
					kind.getValue()[0], kind.getValue()[1] / 1e6);
		}
	}

	public static void dump(@NonNull PrintWriter out) {
		List<GlBytes> all;
		synchronized (ALL) {
			all = new ArrayList<>(ALL.keySet());
		}
		for (var each : all) {
			each.print(out);
		}
	}
}
