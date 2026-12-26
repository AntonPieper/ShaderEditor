package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// The uniforms of a program that a line asks for, the touches or a sensor,
// and the counts of what is new in samples and camera pictures, as entries
// of its table, each with where this file is (SPEC 3.2.1).
final class AskedUniforms {
	private AskedUniforms() {
	}

	// UniformTable's builtins, and these with the names the lines of this
	// program give them.
	@NonNull
	static List<UniformDef> table(@NonNull List<HostDirective.Ask> asks,
			@NonNull List<RenderPlan.Input> inputs,
			@NonNull Map<String, GlUniform> reflected) {
		var table = new ArrayList<>(UniformTable.BUILTINS);
		addCounts(table, inputs, reflected);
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

	private static void addCounts(@NonNull List<UniformDef> table,
			@NonNull List<RenderPlan.Input> inputs,
			@NonNull Map<String, GlUniform> reflected) {
		for (int i = 0; i < table.size(); ++i) {
			String name = table.get(i).getName();
			if ((name.equals(UniformTable.CAMERA_BACK_COUNT) ||
					name.equals(UniformTable.CAMERA_FRONT_COUNT)) &&
					reflected.containsKey(name)) {
				table.set(i, counted(name, CameraSource.KEY, 1));
			}
		}
		for (var input : inputs) {
			if (input.source().kind() != RenderPlan.Source.Kind.WORD) {
				continue;
			}
			String word = input.source().word();
			boolean playback = HostDirective.PLAYBACK.equals(word);
			String name = input.uniform() + "Count";
			// A builtin of that name stays what it is.
			if ((playback || HostDirective.MICROPHONE.equals(word)) &&
					reflected.containsKey(name) && !has(table, name)) {
				table.add(counted(name, playback
						? SystemSources.Microphone.PLAYBACK
						: SystemSources.Microphone.KEY, SoundTexture.SIZE));
			}
		}
	}

	private static boolean has(@NonNull List<UniformDef> table,
			@NonNull String name) {
		for (var uniform : table) {
			if (uniform.getName().equals(name)) {
				return true;
			}
		}
		return false;
	}

	// most is what a file that begins is told of at most.
	@NonNull
	private static <S extends Counted> UniformDef counted(@NonNull String name,
			@NonNull UniformSource.Key<S> key, int most) {
		var count = new Count(name, most);
		return UniformDef.<S>asked(name, GlslType.INT, 0, key,
				(source, in, out) -> out.setInt(count.read(source, in, out)),
				Change.ALWAYS);
	}

	// How many are new to one file, by the rules of a list.
	private static final class Count {
		private final String name;
		private final int most;
		private long seen;
		private boolean knows;
		private int count;
		// The count of the first run of the frame.
		private int given;
		private long done;

		private Count(@NonNull String name, int most) {
			this.name = name;
			this.most = most;
		}

		private int read(@NonNull Counted source, @NonNull FrameInputs in,
				@NonNull UniformOutput out) {
			if (done == in.write) {
				return count;
			}
			done = in.write;
			var mode = out.lists();
			if (mode == UniformOutput.Lists.LAST) {
				return count;
			}
			boolean lacks = source.lacks(name);
			// The first run of a frame has them, also once more.
			if (in.again && !in.begins || !in.first) {
				return count = lacks ? -1 : in.first ? given : 0;
			}
			long total = source.total();
			boolean goesOn = knows && !in.begins && in.frame != 0 &&
					total >= seen;
			long fresh = goesOn ? total - seen : Math.min(total, most);
			count = lacks ? -1 : (int) Math.min(fresh, Integer.MAX_VALUE);
			given = count;
			if (mode == UniformOutput.Lists.TAKE) {
				seen = total;
				knows = !in.begins;
			}
			return count;
		}
	}

	// The array and the count, which are worked out once per write.
	private static void add(@NonNull List<UniformDef> table,
			@NonNull HostDirective.Ask ask, int size) {
		var listed = new Listed(ask, size);
		var key = ask.isTouches() ? null : new SensorList.Key(ask.what());
		var change = ask.isTouches() ? Change.TOUCH : Change.TOLD;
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
