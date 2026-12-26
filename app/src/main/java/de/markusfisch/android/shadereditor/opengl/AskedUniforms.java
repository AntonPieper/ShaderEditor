package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.HostDirective;

// The uniforms of a program that a line asks for, the touches or a sensor,
// as entries of its table (SPEC 3.2.1).
final class AskedUniforms {
	private AskedUniforms() {
	}

	// UniformTable's builtins, and these with the names the lines of this
	// program give them.
	@NonNull
	static List<UniformDef> table(@NonNull List<HostDirective.Ask> asks,
			@NonNull Map<String, GlUniform> reflected) {
		if (asks.isEmpty()) {
			return UniformTable.BUILTINS;
		}
		var table = new ArrayList<>(UniformTable.BUILTINS);
		var done = new ArrayList<String>();
		for (var ask : asks) {
			var slot = reflected.get(ask.uniform());
			if (done.contains(ask.uniform()) ||
					slot == null && !reflected.containsKey(ask.count())) {
				continue;
			}
			done.add(ask.uniform());
			// A driver may cut the array to the rows the text names.
			int most = ask.rows() > 0 ? ask.rows()
					: slot != null ? slot.size() : Readings.MOST;
			add(table, ask, most);
		}
		return table;
	}

	// The array and the count, which are worked out once per write.
	private static void add(@NonNull List<UniformDef> table,
			@NonNull HostDirective.Ask ask, int size) {
		var listed = new Listed(ask, size);
		var key = ask.isTouches() ? null : new SensorList.Key(ask.what());
		var change = ask.isTouches() ? Change.TOUCH
				: SensorList.change(ask.what());
		table.add(UniformDef.<SensorList>asked(ask.uniform(), GlslType.VEC4,
				ask.isList() ? size : 0, key, (source, in, out) -> {
					var reader = listed.read(source, in, out);
					if (!ask.isList()) {
						var row = reader.rows;
						out.setVec4(row[0], row[1], row[2], row[3]);
					} else if (reader.count > 0) {
						out.setVec4Array(reader.rows, reader.count);
					}
				}, change));
		table.add(UniformDef.<SensorList>asked(ask.count(), GlslType.INT, 0,
				key, (source, in, out) -> out.setInt(
						listed.read(source, in, out).count), change));
	}

	// One ask of one program, and how far its file is.
	private static final class Listed {
		private final HostDirective.Ask ask;
		private final int size;
		private final Readings.Reader reader = new Readings.Reader();
		// The rows of the first run of the frame.
		private int given;
		private long done;

		private Listed(@NonNull HostDirective.Ask ask, int size) {
			this.ask = ask;
			this.size = size;
		}

		@NonNull
		private Readings.Reader read(@Nullable SensorList source,
				@NonNull FrameInputs in, @NonNull UniformOutput out) {
			if (done == in.write) {
				return reader;
			}
			done = in.write;
			var mode = out.lists();
			boolean again = in.again && !in.begins;
			if (mode == UniformOutput.Lists.LAST) {
				return reader;
			} else if (ask.isList() && (again || !in.first)) {
				// The first run of a frame has the rows, also once more.
				boolean missing = source != null &&
						source.readings.isMissing();
				reader.count = missing ? -1 : in.first ? given : 0;
				return reader;
			} else if (again) {
				return reader;
			}
			Readings readings;
			Readings.Snapshot upTo;
			float sx = 1;
			float sy = 1;
			int a = 0;
			int b = 1;
			if (source != null) {
				readings = source.readings;
				upTo = source.snapshot;
			} else {
				readings = in.places;
				upTo = in.placed;
				a = ask.a();
				b = ask.b();
				sx = scale(a, in);
				sy = scale(b, in);
			}
			if (!ask.isList()) {
				readings.newest(reader, upTo, a, b, sx, sy);
			} else {
				readings.read(reader, upTo, size, a, b, sx, sy,
						in.begins || in.frame == 0,
						mode == UniformOutput.Lists.TAKE);
				given = reader.count;
				if (in.begins) {
					reader.forget();
				}
			}
			return reader;
		}

		// Only x and y are shares of the picture.
		private static float scale(int axis, @NonNull FrameInputs in) {
			return axis == 0 ? in.width : axis == 1 ? in.height : 1;
		}
	}
}
