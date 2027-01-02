package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ListWords;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// The lists of the touches and the sensors that a program declares, and the
// counts of what is new in samples and camera pictures, as entries of its
// table, each with where this file is (SPEC 3.2.1).
final class AskedUniforms {
	private AskedUniforms() {
	}

	// UniformTable's builtins, and these. A list is what a uniform vec4
	// NAME[n] of a listed name says, or a line; asks is where the text has
	// them, which says n where a driver cut the array.
	@NonNull
	static List<UniformDef> table(@NonNull List<HostDirective.Ask> asks,
			@NonNull List<RenderPlan.Input> inputs,
			@NonNull Map<String, GlUniform> reflected) {
		var table = new ArrayList<>(UniformTable.BUILTINS);
		addCounts(table, inputs, reflected);
		var all = new ArrayList<>(asks);
		for (var word : ListWords.LISTS) {
			all.add(new HostDirective.Ask(null, 0, word, 0, 1, word, -1));
		}
		var done = new ArrayList<String>();
		for (var ask : all) {
			String name = ask.uniform();
			var slot = reflected.get(name);
			boolean list = slot != null && slot.name().endsWith("[0]") &&
					GlslType.VEC4.accepts(slot.type());
			if (slot != null && !list && ListWords.LISTS.contains(name) &&
					!isInput(inputs, name) && !has(table, name)) {
				table.add(UniformDef.unmet(name, GlslType.VEC4, 32));
			}
			if (done.contains(name) ||
					!list && !reflected.containsKey(ask.count())) {
				continue;
			}
			done.add(name);
			// A driver may cut the array to the rows the text names.
			int most = ask.rows() > 0 ? ask.rows()
					: list ? slot.size() : Readings.MOST;
			add(table, ask, most, list);
		}
		for (var word : ListWords.SAMPLES) {
			var slot = reflected.get(word);
			if (slot != null && !isInput(inputs, word) &&
					!(GlslType.SAMPLER_2D.accepts(slot.type()) &&
							slot.size() == 1)) {
				table.add(UniformDef.unmet(word, GlslType.SAMPLER_2D, 0));
			}
		}
		// Where nothing is added, the builtins themselves: by that a sound
		// knows it may be made ahead.
		return table.equals(UniformTable.BUILTINS)
				? UniformTable.BUILTINS : table;
	}

	private static boolean isInput(@NonNull List<RenderPlan.Input> inputs,
			@NonNull String name) {
		for (var input : inputs) {
			if (input.uniform().equals(name)) {
				return true;
			}
		}
		return false;
	}

	private static void addCounts(@NonNull List<UniformDef> table,
			@NonNull List<RenderPlan.Input> inputs,
			@NonNull Map<String, GlUniform> reflected) {
		for (int i = 0; i < table.size(); ++i) {
			String name = table.get(i).getName();
			if ((name.equals(UniformTable.CAMERA_BACK_FRAME_COUNT) ||
					name.equals(UniformTable.CAMERA_FRONT_FRAME_COUNT)) &&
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
			String name = ListWords.countOf(input.uniform());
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

	// The row after the last one: the list ends there.
	private static final float[] END = {0, 0, 0, -1};

	// The array and the count, which are worked out once per write.
	private static void add(@NonNull List<UniformDef> table,
			@NonNull HostDirective.Ask ask, int size, boolean list) {
		var listed = new Listed(ask, size);
		var key = ask.isTouches() ? null : ListSource.key(ask.what());
		var change = ask.isTouches() ? Change.TOUCH
				// As its count of pictures.
				: ListWords.CAMERAS.contains(ask.what()) ? Change.ALWAYS
				: SensorList.change(ask.what());
		if (list) {
			table.add(UniformDef.<ListSource>asked(ask.uniform(),
					GlslType.VEC4, size, key, (source, in, out) -> {
						var reader = listed.read(source, in, out);
						int count = Math.max(0, reader.count);
						if (count == 0) {
							out.setVec4Array(END, 1);
							return;
						}
						// One row more says the end, where there is room.
						if (count < size) {
							System.arraycopy(END, 0, reader.rows, count * 4, 4);
							++count;
						}
						out.setVec4Array(reader.rows, count);
					}, change));
		}
		table.add(UniformDef.<ListSource>asked(ask.count(), GlslType.INT, 0,
				key, (source, in, out) -> out.setInt(
						listed.read(source, in, out).count), change));
	}

	// One list of one program, and how far its file is.
	private static final class Listed {
		private final HostDirective.Ask ask;
		private final int size;
		private final Readings.Reader reader = new Readings.Reader();
		// What a frame would draw, apart from what the last one drew: a
		// paused frame drawn again has those rows.
		private final Readings.Reader looked = new Readings.Reader();
		private Readings.Reader told = reader;
		// The rows of the first run of the frame.
		private int given;
		private long done;

		private Listed(@NonNull HostDirective.Ask ask, int size) {
			this.ask = ask;
			this.size = size;
		}

		@NonNull
		private Readings.Reader read(@Nullable ListSource source,
				@NonNull FrameInputs in, @NonNull UniformOutput out) {
			if (done == in.write) {
				return told;
			}
			done = in.write;
			var mode = out.lists();
			told = reader;
			boolean again = in.again && !in.begins;
			if (mode == UniformOutput.Lists.LAST) {
				return reader;
			} else if (!in.first) {
				// The first run of a frame has the rows, also once more.
				boolean missing = source != null &&
						source.readings().isMissing();
				reader.count = missing ? -1 : 0;
				return reader;
			} else if (again) {
				boolean missing = source != null &&
						source.readings().isMissing();
				reader.count = missing ? -1 : given;
				return reader;
			}
			Readings readings;
			Readings.Snapshot upTo;
			float sx = 1;
			float sy = 1;
			int a = 0;
			int b = 1;
			if (source != null) {
				readings = source.readings();
				upTo = source.snapshot();
			} else {
				readings = in.places;
				upTo = in.placed;
				a = ask.a();
				b = ask.b();
				sx = scale(a, in);
				sy = scale(b, in);
			}
			boolean looks = mode == UniformOutput.Lists.LOOK;
			if (looks) {
				looked.follow(reader);
				told = looked;
			}
			readings.read(told, upTo, size, a, b, sx, sy,
					in.begins || in.frame == 0, !looks);
			slow(told, in.pace);
			in.listed |= told.count > 0;
			if (!looks) {
				given = reader.count;
			}
			if (in.begins) {
				reader.forget();
			}
			return told;
		}

		// In a film that goes on slower than the hand, what the hand did took
		// less time, and it turned faster: a stroke keeps its speed there.
		private void slow(@NonNull Readings.Reader reader, float pace) {
			if (pace == 1 || ListWords.BATTERY.equals(ask.what())) {
				return;
			}
			boolean turns = ask.what().startsWith("gyroscope");
			for (int i = 0; i < reader.count * 4; ++i) {
				if (i % 4 == 3) {
					reader.rows[i] *= pace;
				} else if (turns && pace > 0) {
					reader.rows[i] /= pace;
				}
			}
		}

		// Only x and y are shares of the picture.
		private static float scale(int axis, @NonNull FrameInputs in) {
			return axis == 0 ? in.width : axis == 1 ? in.height : 1;
		}
	}
}
