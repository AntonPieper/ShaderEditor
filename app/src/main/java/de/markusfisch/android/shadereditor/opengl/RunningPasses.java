package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.PassOutputs;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.RenderPlan.Source;

/**
 * The passes of the build that draws, as a host shows them: rows in
 * drawing order, each pass after the passes whose current frame it
 * reads, and every first-frame shader in a row of its own directly
 * above the first pass it seeds. A pass is named by its file, which
 * stays its name from one build to the next.
 */
public record RunningPasses(@NonNull List<Row> rows) {
	public static final RunningPasses NONE = new RunningPasses(List.of());

	public enum Kind {
		/** Drawn every frame. */
		PASS,
		/** Drawn once, at the first frame and on Restart, for others. */
		FIRST_FRAME
	}

	public enum ReadKind {
		/** The frame the other pass drew just before, in this frame. */
		THIS_FRAME,
		/** The frame before; from its own row, a pass reads itself. */
		LAST_FRAME,
		/** What a first-frame shader drew for this pass to start as. */
		FIRST_FRAME
	}

	/** A read of the row at index row, by the row that lists it. */
	public record Read(int row, @NonNull ReadKind kind) {
	}

	/**
	 * Where a pass's size is written: its {@code #pragma se target} line,
	 * or, when it has none, the line where a new one goes in its file:
	 * right after {@code #version}, else the first line. line is 1-based;
	 * when exists is false, a new one is inserted as line, before what is
	 * there now. scale is the pass's share of the render size, 1 for none;
	 * width and height are its fixed size, 0 for none.
	 */
	public record SizeLine(@NonNull ProjectPath file, int line,
			boolean exists, double scale, int width, int height) {
		public boolean fixed() {
			return width > 0;
		}

		/** Whether it is not the render size. */
		public boolean sized() {
			return fixed() || scale != 1;
		}
	}

	/**
	 * One pass.
	 *
	 * @param output     whether it is what the screen shows
	 * @param drawn      false for a first frame that nothing reads
	 * @param reads      in the order of its inputs, then what it starts as
	 * @param words      what its inputs read of the engine: HostDirective's
	 *                   MICROPHONE and SOUND
	 * @param startsFrom the picture its first frame is, or null
	 * @param problems   the build's warnings in its file
	 * @param fps        the most often it is drawn a second, as its file
	 *                   says, 0 for every frame
	 * @param steps      how many times it runs when it is drawn
	 * @param outputs    the out variables of a pass that has several and
	 *                   that are read, by location; none for one with a
	 *                   single picture
	 * @param draw       what its vertex shader draws, null for none
	 * @param pointSize  the widest point of the device, in pixels
	 */
	public record Row(
			@NonNull ProjectPath file,
			@NonNull Kind kind,
			boolean output,
			boolean drawn,
			@NonNull List<Read> reads,
			@NonNull List<ProjectPath> pictures,
			@NonNull List<String> words,
			@Nullable ProjectPath startsFrom,
			@NonNull List<ProjectDiagnostic> problems,
			@NonNull SizeLine sizeLine,
			int fps,
			int steps,
			@NonNull List<PassOutputs.Output> outputs,
			@Nullable HostDirective.Draw draw,
			int pointSize) {
		public Row {
			reads = List.copyOf(reads);
			pictures = List.copyOf(pictures);
			words = List.copyOf(words);
			problems = List.copyOf(problems);
			outputs = List.copyOf(outputs);
		}

		public Row(@NonNull ProjectPath file, @NonNull Kind kind,
				boolean output, boolean drawn, @NonNull List<Read> reads,
				@NonNull List<ProjectPath> pictures,
				@NonNull List<String> words,
				@Nullable ProjectPath startsFrom,
				@NonNull List<ProjectDiagnostic> problems,
				@NonNull SizeLine sizeLine, int fps, int steps,
				@NonNull List<PassOutputs.Output> outputs) {
			this(file, kind, output, drawn, reads, pictures, words,
					startsFrom, problems, sizeLine, fps, steps, outputs, null,
					1);
		}

		public Row(@NonNull ProjectPath file, @NonNull Kind kind,
				boolean output, boolean drawn, @NonNull List<Read> reads,
				@NonNull List<ProjectPath> pictures,
				@Nullable ProjectPath startsFrom,
				@NonNull List<ProjectDiagnostic> problems,
				@NonNull SizeLine sizeLine, int fps, int steps) {
			this(file, kind, output, drawn, reads, pictures, List.of(),
					startsFrom, problems, sizeLine, fps, steps, List.of());
		}
	}

	public RunningPasses {
		rows = List.copyOf(rows);
	}

	/** The output's row, null when nothing draws. */
	@Nullable
	public Row output() {
		for (var row : rows) {
			if (row.output) {
				return row;
			}
		}
		return null;
	}

	/** The most frames a second the running file asks for, 0 for any. */
	public int fps() {
		var output = output();
		return output != null ? output.fps : 0;
	}

	public int indexOf(@NonNull ProjectPath file) {
		for (int i = 0; i < rows.size(); ++i) {
			if (rows.get(i).file.equals(file)) {
				return i;
			}
		}
		return -1;
	}

	// Rows built for other still fit: only warnings and what the target
	// lines say differ.
	public boolean sameGraph(@NonNull RunningPasses other) {
		return graph().equals(other.graph());
	}

	@NonNull
	private List<List<Object>> graph() {
		var graph = new ArrayList<List<Object>>();
		for (var r : rows) {
			graph.add(Arrays.asList(r.file, r.kind, r.output, r.drawn, r.reads,
					r.pictures, r.words, r.startsFrom, r.outputs));
		}
		return graph;
	}

	// The rows of a linked plan: schedule says what draws, backbuffer
	// which passes read their own last frame without an input.
	@NonNull
	static RunningPasses of(
			@NonNull RenderPlan plan,
			@NonNull PassSchedule schedule,
			@NonNull boolean[] backbuffer,
			@NonNull List<ProjectDiagnostic> warnings,
			int pointSize) {
		var passes = plan.passes();
		int count = passes.size();
		var order = order(plan, schedule);
		var rowOf = new int[count];
		for (int r = 0; r < order.size(); ++r) {
			rowOf[order.get(r)] = r;
		}
		var drawnOnce = new boolean[count];
		for (int i = 0; i < schedule.reset.length; ++i) {
			if (schedule.drawsInitial(i)) {
				var initial = passes.get(schedule.reset[i]).initial();
				drawnOnce[initial.pass()] = true;
			}
		}
		var rows = new ArrayList<Row>();
		for (int index : order) {
			var pass = passes.get(index);
			var file = plan.programs().get(pass.program()).file();
			var reads = new ArrayList<Read>();
			var pictures = new ArrayList<ProjectPath>();
			var words = new ArrayList<String>();
			for (var input : pass.inputs()) {
				var source = input.source();
				if (source.kind() == Source.Kind.WORD &&
						!words.contains(source.word())) {
					words.add(source.word());
				}
				// What a pass draws from its own runs is within its row.
				if (source.kind() == Source.Kind.PASS &&
						(source.pass() != index ||
								input.frame() == Frame.PREVIOUS)) {
					reads.add(new Read(rowOf[source.pass()],
							input.frame() == Frame.PREVIOUS
									? ReadKind.LAST_FRAME
									: ReadKind.THIS_FRAME));
				} else if (source.kind() == Source.Kind.IMAGE &&
						!pictures.contains(source.image())) {
					pictures.add(source.image());
				}
			}
			if (backbuffer[index]) {
				reads.add(new Read(rowOf[index], ReadKind.LAST_FRAME));
			}
			var initial = pass.initial();
			ProjectPath startsFrom = null;
			if (initial != null && schedule.isInitialized(index)) {
				if (initial.kind() == Source.Kind.PASS) {
					reads.add(new Read(rowOf[initial.pass()],
							ReadKind.FIRST_FRAME));
				} else if (initial.kind() == Source.Kind.IMAGE) {
					startsFrom = initial.image();
				}
			}
			var problems = new ArrayList<ProjectDiagnostic>();
			for (var warning : warnings) {
				if (file.equals(warning.file())) {
					problems.add(warning);
				}
			}
			rows.add(new Row(file,
					pass.perFrame() ? Kind.PASS : Kind.FIRST_FRAME,
					index == plan.output(),
					pass.perFrame() || drawnOnce[index],
					reads, pictures, words, startsFrom, problems,
					sizeLine(plan.programs().get(pass.program()), pass),
					pass.target().fps(), pass.target().steps(),
					written(plan.programs().get(pass.program()),
							schedule.locations(index)),
					pass.draw(), pointSize));
		}
		return new RunningPasses(rows);
	}

	// The out variables of a program with several that are read.
	@NonNull
	private static List<PassOutputs.Output> written(
			@NonNull RenderPlan.Program program, int read) {
		var written = new ArrayList<PassOutputs.Output>();
		for (var output : program.outputs()) {
			if (program.outputs().size() > 1 && output.location() >= 0 &&
					(read & 1 << output.location()) != 0) {
				written.add(output);
			}
		}
		java.util.Collections.sort(written, (a, b) ->
				Integer.compare(a.location(), b.location()));
		return written;
	}

	// The target line of pass, or where one goes: after the #version of
	// its file, the line head ends with, else at the top.
	@NonNull
	static SizeLine sizeLine(@NonNull RenderPlan.Program program,
			@NonNull RenderPlan.Pass pass) {
		var target = pass.target();
		if (target.line() > 0) {
			return new SizeLine(target.file(), target.line(), true,
					target.scale(), target.width(), target.height());
		}
		int head = program.head();
		var version = head > 0 ? program.sourceMap().locate(head) : null;
		return new SizeLine(program.file(),
				version != null && program.file().equals(version.file())
						? version.line() + 1
						: 1,
				false, target.scale(), target.width(), target.height());
	}

	// The plan's index of every row, in order.
	@NonNull
	static List<Integer> order(@NonNull RenderPlan plan,
			@NonNull PassSchedule schedule) {
		var passes = plan.passes();
		int count = passes.size();
		var order = new ArrayList<Integer>();
		var placed = new boolean[count];
		for (int pass : schedule.frame) {
			// A first-frame shader goes above the first pass it seeds.
			var initial = passes.get(pass).initial();
			if (initial != null && initial.kind() == Source.Kind.PASS) {
				int seed = initial.pass();
				if (!passes.get(seed).perFrame() && !placed[seed]) {
					placed[seed] = true;
					order.add(seed);
				}
			}
			placed[pass] = true;
			order.add(pass);
		}
		// Whatever else the plan holds: a first frame of a pass that is
		// not drawn.
		for (int i = 0; i < count; ++i) {
			if (!placed[i]) {
				order.add(i);
			}
		}
		return order;
	}
}
