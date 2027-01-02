package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.ListWords;
import de.markusfisch.android.shadereditor.project.Said;

// The builtins the programs of a build read, with the sources they need
// running once for all of them.
final class ActiveBuiltins {
	interface Output extends UniformOutput {
		void begin();

		void setLocation(int location);
	}

	private static class GlOutput implements Output {
		private final float[] vec2 = new float[2];
		private final float[] vec3 = new float[3];
		private final float[] vec4 = new float[4];
		@NonNull
		private final GlDevice device;
		@NonNull
		private final GlProgram program;
		private int location;

		private GlOutput(@NonNull GlDevice device, @NonNull GlProgram program) {
			this.device = device;
			this.program = program;
		}

		@Override
		public void begin() {
			device.useProgram(program);
		}

		@Override
		public void setLocation(int location) {
			this.location = location;
		}

		@Override
		public void setInt(int value) {
			device.uniform1i(location, value);
		}

		@Override
		public void setIvec2(int x, int y) {
			device.uniform2i(location, x, y);
		}

		@Override
		public void setFloat(float value) {
			device.uniform1f(location, value);
		}

		@Override
		public void setVec2(float x, float y) {
			vec2[0] = x;
			vec2[1] = y;
			device.uniform2fv(location, 1, vec2);
		}

		@Override
		public void setVec3(float x, float y, float z) {
			vec3[0] = x;
			vec3[1] = y;
			vec3[2] = z;
			device.uniform3fv(location, 1, vec3);
		}

		@Override
		public void setVec4(float x, float y, float z, float w) {
			vec4[0] = x;
			vec4[1] = y;
			vec4[2] = z;
			vec4[3] = w;
			device.uniform4fv(location, 1, vec4);
		}

		@Override
		public void setVec3Array(@NonNull float[] values, int count) {
			device.uniform3fv(location, count, values);
		}

		@Override
		public void setVec4Array(@NonNull float[] values, int count) {
			device.uniform4fv(location, count, values);
		}

		@Override
		public void setMat2(@NonNull float[] values) {
			device.uniformMatrix2fv(location, values);
		}

		@Override
		public void setMat3(@NonNull float[] values) {
			device.uniformMatrix3fv(location, values);
		}
	}

	private record Slot(
			@NonNull UniformDef uniform,
			int location,
			@Nullable UniformSource source) {
	}

	private static final AtomicLong WRITES = new AtomicLong();
	@NonNull
	private final UniformSources sources;
	@NonNull
	private final List<Output> outputs;
	// Per program.
	@NonNull
	private final Slot[][] slots;
	// What a play writes down of the frame, or what this one draws again.
	@Nullable
	LivePicture live;
	@Nullable
	LivePicture.Again again;
	// By program and name, what the sources gave last in one that stayed.
	private final Map<List<Object>, int[]> said = new HashMap<>();

	// Of the passes that build draws: one that is never drawn starts no
	// source.
	ActiveBuiltins(
			@NonNull GlDevice device,
			@NonNull PlanRuntime build,
			@NonNull UniformSources sources) {
		this(tables(build), uniforms(build), sources,
				outputs(device, build.passes()), inputSources(build));
		sayLacking(build);
	}

	ActiveBuiltins(
			@NonNull List<UniformDef> table,
			@NonNull Map<String, GlUniform> reflected,
			@NonNull UniformSources sources,
			@NonNull Output output) {
		this(List.of(table), List.of(reflected), sources, List.of(output),
				List.of());
	}

	ActiveBuiltins(
			@NonNull List<UniformDef> table,
			@NonNull List<Map<String, GlUniform>> reflected,
			@NonNull UniformSources sources,
			@NonNull List<Output> outputs) {
		this(Collections.nCopies(reflected.size(), table), reflected, sources,
				outputs, List.of());
	}

	// tables: of each program, what the engine fills.
	private ActiveBuiltins(
			@NonNull List<List<UniformDef>> tables,
			@NonNull List<Map<String, GlUniform>> reflected,
			@NonNull UniformSources sources,
			@NonNull List<Output> outputs,
			@NonNull List<UniformSource.Key<?>> inputs) {
		this.sources = sources;
		this.outputs = outputs;
		var keys = new LinkedHashSet<UniformSource.Key<?>>();
		var active = new ArrayList<List<Slot>>();
		for (int p = 0; p < reflected.size(); ++p) {
			var uniforms = reflected.get(p);
			var program = new ArrayList<Slot>();
			active.add(program);
			for (var uniform : tables.get(p)) {
				GlUniform uniformSlot = uniforms.get(uniform.getName());
				UniformDef fitting = uniformSlot != null &&
						uniformSlot.location() >= 0
						? uniform.fitting(uniformSlot)
						: null;
				if (fitting == null) {
					continue;
				}
				if (fitting.getSource() != null) {
					keys.add(fitting.getSource());
				}
				if (!fitting.isDeclarationOnly()) {
					program.add(new Slot(fitting, uniformSlot.location(), null));
				}
			}
		}
		// Read by an input, not by a uniform of the table. Last, so that a
		// shader that also reads micAmplitude asks for the microphone as
		// one that uses it, before it asks for what the phone plays.
		keys.addAll(inputs);
		// Runs what these shaders read and stops what they do not.
		sources.run(keys);
		slots = new Slot[active.size()][];
		for (int p = 0; p < slots.length; ++p) {
			var program = active.get(p);
			slots[p] = new Slot[program.size()];
			for (int i = 0; i < slots[p].length; ++i) {
				var slot = program.get(i);
				var key = slot.uniform().getSource();
				slots[p][i] = new Slot(slot.uniform(), slot.location(),
						key != null ? sources.start(key) : null);
			}
		}
	}

	// A sensor the device lacks is a hint at its line: its count is -1.
	// Said anew for each build, as its lines may have moved.
	private void sayLacking(@NonNull PlanRuntime build) {
		sources.lacking = false;
		sources.takeBack(Said.Kind.NO_SENSOR);
		var passes = build.passes();
		var weather = sources.get(WeatherSource.KEY);
		for (int i = 0; i < passes.size(); ++i) {
			var line = passes.get(i).weatherLine;
			if (weather != null && line != null && build.draws(i)) {
				weather.sayAt(line);
				weather = null;
			}
			for (var ask : passes.get(i).asks) {
				// Of a camera its own source says what is wrong.
				var sensor = ask.isTouches() || !build.draws(i) ||
						ListWords.CAMERAS.contains(ask.what()) ? null
						: sources.get(ListSource.key(ask.what()));
				if (ListWords.NOTIFICATIONS.equals(ask.what())) {
					if (sensor != null && sensor.readings().isMissing()) {
						sources.point(Said.Kind.NOTIFICATIONS_OFF, ask.file(),
								ask.line());
					}
				} else if (sensor != null && sensor.readings().isMissing()) {
					sources.warn(Said.of(Said.Kind.NO_SENSOR, ask.what(),
							ask.count()), ask.file(), ask.line());
				}
			}
		}
	}

	// GL thread. Of a source that learned it only after it started.
	void sayLate(@NonNull PlanRuntime build) {
		if (sources.lacking) {
			sayLacking(build);
		}
	}

	// Whether Tried can stand in for its source.
	private static boolean isTriable(@NonNull UniformDef uniform) {
		var source = uniform.getSource();
		return source == WeatherSource.KEY ||
				source == SystemSources.Clock.KEY ||
				source == SystemSources.LockScreen.KEY;
	}

	// The uniforms with something to try that the passes of build read, by
	// their names, and those its sound declares, which is linked on another
	// thread.
	@NonNull
	Set<String> triable(@NonNull PlanRuntime build) {
		var names = new HashSet<String>();
		for (var program : slots) {
			for (var slot : program) {
				if (isTriable(slot.uniform())) {
					names.add(slot.uniform().getName());
				}
			}
		}
		String heard = build.soundText();
		for (var uniform : UniformTable.BUILTINS) {
			if (isTriable(uniform) &&
					Pattern.compile("\\buniform\\b[^;]*\\b" +
							uniform.getName() + "\\b").matcher(heard).find()) {
				names.add(uniform.getName());
			}
		}
		return names;
	}

	// Null unless a pass reads the microphone, or its amplitude.
	@Nullable
	SystemSources.Microphone microphone() {
		return sources.get(SystemSources.Microphone.KEY);
	}

	// Null unless a pass reads what the phone plays.
	@Nullable
	SystemSources.Microphone playback() {
		return sources.get(SystemSources.Microphone.PLAYBACK);
	}

	// Whether a pass reads the microphone or what other apps play, by what
	// GL says is used, also where the source gives nothing.
	boolean hearsRoom() {
		return heard() != 0;
	}

	int heard() {
		return (microphone() != null ? ShaderEngine.HEARS_MICROPHONE : 0) |
				(playback() != null ? ShaderEngine.HEARS_PLAYBACK : 0);
	}

	@NonNull
	private static List<UniformSource.Key<?>> inputSources(
			@NonNull PlanRuntime build) {
		var keys = new ArrayList<UniformSource.Key<?>>();
		if (reads(build, HostDirective.MICROPHONE)) {
			keys.add(SystemSources.Microphone.KEY);
		}
		if (reads(build, HostDirective.PLAYBACK)) {
			keys.add(SystemSources.Microphone.PLAYBACK);
		}
		return keys;
	}

	private static boolean reads(@NonNull PlanRuntime build,
			@NonNull String word) {
		var passes = build.passes();
		for (int i = 0; i < passes.size(); ++i) {
			if (build.draws(i) && passes.get(i).bindings.reads(word)) {
				return true;
			}
		}
		return false;
	}

	// Of the first program. The sources update once per frame before.
	void write(@NonNull FrameInputs inputs) {
		write(0, inputs);
	}

	void write(int program, @NonNull FrameInputs inputs) {
		write(program, inputs, outputs.get(program));
	}

	// What the program would be given, into output.
	void write(int program, @NonNull FrameInputs inputs,
			@NonNull Output output) {
		output.begin();
		inputs.write = WRITES.incrementAndGet();
		for (var slot : slots[program]) {
			output.setLocation(slot.location());
			if ((live == null && again == null) || inputs.begins ||
					output.lists() != UniformOutput.Lists.TAKE ||
					!(slot.source() != null || isList(slot.uniform()))) {
				slot.uniform().write(inputs, slot.source(), output);
			} else {
				slot.uniform().write(given(program, slot, inputs), output);
			}
		}
	}

	private static boolean isList(@NonNull UniformDef uniform) {
		return !UniformTable.BUILTINS.contains(uniform);
	}

	// Lists are for the first run alone; what sources say, for all.
	@NonNull
	private int[] given(int program, @NonNull Slot slot,
			@NonNull FrameInputs inputs) {
		var uniform = slot.uniform();
		boolean between = again != null && again.isBetween();
		var values = new Rest.Values(between ? UniformOutput.Lists.LOOK
				: UniformOutput.Lists.TAKE);
		uniform.write(inputs, slot.source(), values);
		var own = values.bits();
		if (live != null && inputs.first) {
			live.say(program, uniform, own);
		}
		var next = again == null ? null
				: again.next().value(program, uniform);
		if (next != null && isList(uniform) && next.length == 1 &&
				next[0] < 0) {
			// There was none to count, for all runs.
			return next;
		}
		if (again == null || isList(uniform) && !inputs.first) {
			return own;
		}
		if (isList(uniform)) {
			if (between && slot.source() instanceof ListSource &&
					!(slot.source() instanceof SensorList)) {
				// Nothing came: no rows but the one that says the end.
				return uniform.getType() == GlslType.INT
						? new int[]{Math.min(own[0], 0)}
						: new int[]{1, 0, 0, 0, Float.floatToIntBits(-1)};
			}
			// Each has rows of its own.
			return between || next == null ? own : next;
		}
		var key = List.<Object>of(program, uniform.getName());
		var before = said.get(key);
		if (next == null || next.length == 0) {
			// Live it was not drawn, as nothing it reads changed, or its
			// source said nothing and it kept what it had.
			return before != null ? before : next != null ? next : own;
		}
		if (!between) {
			said.put(key, next);
		}
		// Between two that say the same nothing happened.
		return !between || Arrays.equals(before, next) ? next
				: isPlayed(slot) ? own : before != null ? before : next;
	}

	// One that is not drawn again: the next goes on from what it was given.
	void skip(@NonNull LivePicture picture) {
		for (var value : picture.values.entrySet()) {
			if (value.getValue().length > 0) {
				said.put(value.getKey(), value.getValue());
			}
		}
	}

	// Else the source says what the phone does now.
	private static boolean isPlayed(@NonNull Slot slot) {
		return !slot.uniform().isTold() &&
				!(slot.source() instanceof SystemSources.MediaVolume) &&
				!(slot.source() instanceof SystemSources.Notifications);
	}

	// Into a program of no pass, whose uniforms these are. It may read what
	// the driver dropped from the pass; a source nobody else started is not
	// started for it, and a list no pass reads has no rows: false then, as
	// what reads them is not what the pass would have.
	boolean write(@NonNull FrameInputs inputs, @NonNull GlDevice device,
			@NonNull PlanPass other) {
		var output = new GlOutput(device, other.program) {
			// What the pass drew with.
			@Override
			public Lists lists() {
				return Lists.LAST;
			}
		};
		output.begin();
		inputs.write = WRITES.incrementAndGet();
		boolean whole = hasLists(other);
		for (var builtin : other.table) {
			var uniform = other.uniforms.get(builtin.getName());
			var fitting = uniform != null ? builtin.fitting(uniform) : null;
			if (fitting == null || fitting.isDeclarationOnly()) {
				// A camera's count the pass itself does not read.
				whole &= fitting == null || uniform.isSampler();
				continue;
			}
			var key = fitting.getSource();
			var source = key != null ? sources.get(key) : null;
			if (key == null || source != null) {
				output.setLocation(uniform.location());
				fitting.write(inputs, source, output);
			} else {
				whole = false;
			}
		}
		return whole;
	}

	// Whether the lists and counts that other reads are in its table.
	private static boolean hasLists(@NonNull PlanPass other) {
		var names = new ArrayList<String>();
		for (var uniform : other.table) {
			names.add(uniform.getName());
		}
		for (var ask : other.asks) {
			if (!names.contains(ask.uniform()) &&
					(other.uniforms.containsKey(ask.uniform()) ||
							other.uniforms.containsKey(ask.count()))) {
				return false;
			}
		}
		for (var input : other.pass.inputs()) {
			String count = ListWords.countOf(input.uniform());
			if (input.source().kind() == RenderPlan.Source.Kind.WORD &&
					!names.contains(count) &&
					other.uniforms.containsKey(count)) {
				return false;
			}
		}
		return true;
	}

	@NonNull
	private static List<List<UniformDef>> tables(@NonNull PlanRuntime build) {
		var tables = new ArrayList<List<UniformDef>>();
		for (var pass : build.passes()) {
			tables.add(pass.table);
		}
		return tables;
	}

	@NonNull
	private static List<Map<String, GlUniform>> uniforms(
			@NonNull PlanRuntime build) {
		var passes = build.passes();
		var uniforms = new ArrayList<Map<String, GlUniform>>();
		for (int i = 0; i < passes.size(); ++i) {
			uniforms.add(build.draws(i)
					? passes.get(i).uniforms
					: Map.of());
		}
		return uniforms;
	}

	@NonNull
	private static List<Output> outputs(
			@NonNull GlDevice device,
			@NonNull List<PlanPass> passes) {
		var outputs = new ArrayList<Output>();
		for (var pass : passes) {
			outputs.add(new GlOutput(device, pass.program));
		}
		return outputs;
	}
}
