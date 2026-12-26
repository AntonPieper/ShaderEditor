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
			add(table, ask, slot != null ? slot.size() : 1);
		}
		return table;
	}

	// The array and the count, which are worked out once per write.
	private static void add(@NonNull List<UniformDef> table,
			@NonNull HostDirective.Ask ask, int size) {
		var listed = new Listed(ask, size);
		var key = ask.isTouches() ? null : new SensorList.Key(ask.what());
		var change = ask.isTouches() ? Change.TOUCH : Change.TOLD;
		table.add(UniformDef.<SensorList>asked(ask.uniform(), GlslType.VEC4,
				ask.list() ? size : 0, key, (source, in, out) -> {
					var reader = listed.read(source, in, out);
					if (!ask.list()) {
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
		private final Readings.Snapshot snapshot = new Readings.Snapshot();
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
			if (mode == UniformOutput.Lists.LAST ||
					in.again && mode == UniformOutput.Lists.TAKE) {
				return last();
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
			if (!ask.list()) {
				readings.newest(reader, upTo, a, b, sx, sy);
			} else {
				readings.read(reader, upTo, size, a, b, sx, sy, in.frame == 0,
						mode == UniformOutput.Lists.TAKE);
			}
			return reader;
		}

		// Before anything was drawn there is nothing.
		@NonNull
		private Readings.Reader last() {
			if (reader.rows.length == 0) {
				reader.rows = new float[(ask.list() ? size : 1) * 4];
				reader.count = 0;
			}
			return reader;
		}

		// Only x and y are shares of the picture.
		private static float scale(int axis, @NonNull FrameInputs in) {
			return axis == 0 ? in.width : axis == 1 ? in.height : 1;
		}
	}
}
