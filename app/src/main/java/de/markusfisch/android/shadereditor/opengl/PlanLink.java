package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// The programs of one build being made. It begins and ends on the thread
// that draws, which alone counts who owns a program; run() may be on
// another, in a context that shares its objects. In one that shares nothing
// it is rehearse(): the driver keeps what it compiled, and the thread that
// draws makes the same programs from that, one a frame, with next(). That
// also makes them where there is no other thread: a driver that says when a
// program is made is given all of them at once, any other one a frame.
final class PlanLink {
	// Whether a newer request replaced the build being made. Not
	// BooleanSupplier, which Android 6 does not have.
	interface Replaced {
		boolean now();
	}

	@NonNull
	private final GlDevice device;
	@NonNull
	private final PlanShader shader;
	@NonNull
	private final TargetFormats formats;
	@NonNull
	private final Replaced replaced;
	// Null when there is nothing to compile.
	@Nullable
	private final RenderPlan plan;
	// What draws, held until end() so that none is deleted meanwhile. A
	// pass that takes the program of one removes that, and the hold is its.
	private final List<PlanPass> before = new ArrayList<>();
	private final List<ProjectDiagnostic> reasons = new ArrayList<>();
	// By the index of the pass in the plan; null for one that failed.
	private final List<PlanPass> passes = new ArrayList<>();
	// The same, those in passes and some more; null where memory ran out.
	private final List<PlanPass.Making> started = new ArrayList<>();
	private boolean linked = true;
	private boolean stopped;
	// From rehearse(), to warm up with: null where a program failed.
	@Nullable
	private Warmth warmth;
	// Written last by rehearse(), read first by next().
	private volatile boolean rehearsed;
	private volatile boolean dropped;
	// Written last by run(), read first by end().
	private volatile boolean done;

	// GL thread. before draws in this context until this one does: the
	// programs an edit left as they were are taken over.
	PlanLink(@NonNull GlDevice device, @NonNull PlanShader shader,
			@Nullable PlanRuntime before, @NonNull TargetFormats formats,
			@NonNull Replaced replaced) {
		this.device = device;
		this.shader = shader;
		this.formats = formats;
		this.replaced = replaced;
		device.beginBuild();
		var preparation = shader.preparation();
		var plan = preparation.plan();
		reasons.addAll(preparation.diagnostics());
		var refusals = plan != null
				? PlanSupport.refusals(plan, formats, device.getMaxOutputs())
				: List.<ProjectDiagnostic>of();
		reasons.addAll(refusals);
		this.plan = refusals.isEmpty() ? plan : null;
		if (this.plan != null && before != null) {
			for (var pass : before.passes()) {
				if (!pass.tuned) {
					pass.program.share();
					this.before.add(pass);
				}
			}
		}
	}

	// of again, with nothing done, for rehearse(). Stops when of does.
	private PlanLink(@NonNull PlanLink of, @NonNull GlDevice device) {
		this.device = device;
		shader = of.shader;
		formats = of.formats;
		replaced = of::stops;
		plan = of.plan;
		before.addAll(of.before);
	}

	// Else run() needs no context and is over at once.
	boolean compiles() {
		return plan != null;
	}

	// Any thread with the context, once. The driver takes its time for each
	// program, so between two it is asked whether to go on. Where
	// the picture does not wait, warm also draws each new program once.
	void run(boolean warm) {
		if (plan != null) {
			var kept = programs(before);
			stopped = stops();
			for (int i = 0; i < plan.passes().size() && !stopped; ++i) {
				start(i);
				finish(i);
				stopped = stops();
			}
			if (warm && linked && !stopped) {
				var warmth = new Warmth(plan, passes, formats);
				for (int i = 0; i < passes.size() && !stopped; ++i) {
					if (!kept.contains(passes.get(i).program)) {
						warmth.give(passes.get(i), i);
						stopped = stops();
					}
				}
			}
			if (warm) {
				// Only then the other context may count on them.
				device.finish();
			}
		}
		done = true;
	}

	// Any thread with a context that shares nothing with the one that draws,
	// and the device of that context, once, instead of run(). Makes and
	// draws each new program and leaves none: next() has to follow.
	void rehearse(@NonNull GlDevice apart) {
		if (plan != null) {
			var rehearsal = new PlanLink(this, apart);
			var kept = programs(before);
			rehearsal.run(true);
			if (rehearsal.linked && !rehearsal.stopped) {
				warmth = new Warmth(plan, rehearsal.passes, formats);
			}
			for (var pass : rehearsal.passes) {
				if (pass != null && !kept.contains(pass.program)) {
					apart.deleteProgram(pass.program);
				}
			}
		}
		rehearsed = true;
	}

	// GL thread, before each frame. Once it was rehearsed: goes on until
	// it would have to wait, or up to the first new program, and draws once
	// with that. Whether another frame has to come for the next.
	boolean next() {
		if (done || !rehearsed) {
			return false;
		}
		stopped = stops();
		done = plan == null || stopped || !waits(plan.passes().size());
		return !done;
	}

	private boolean waits(int count) {
		// Rehearsed, the driver has them, and gives them back at once.
		boolean ahead = warmth == null && device.tellsWhenMade();
		while (passes.size() < count) {
			int index = passes.size();
			while (started.size() < (ahead ? count : index + 1)) {
				start(started.size());
			}
			var making = started.get(index);
			if (making != null && !making.isMade()) {
				return true;
			}
			finish(index);
			if (making == null || making.replaces() == null) {
				var pass = passes.get(index);
				if (pass != null && warmth != null) {
					warmth.give(pass, index);
				}
				if (!ahead && passes.size() < count) {
					return true;
				}
			}
		}
		return false;
	}

	// Instead of run() and rehearse(), when there is no other context or it
	// cannot be entered: next() makes the programs.
	void runWhereItIsDrawn() {
		rehearsed = true;
	}

	private void start(int index) {
		PlanPass.Making making = null;
		try {
			making = PlanPass.start(device, plan, index, formats.glesVersion(),
					shader.tunings(), before);
		} catch (OutOfMemoryError e) {
			// finish() says so.
		}
		started.add(making);
		if (making != null && making.replaces() != null) {
			// Once there is who releases it.
			before.remove(making.replaces());
		}
	}

	private void finish(int index) {
		PlanPass pass = null;
		var making = started.get(index);
		try {
			if (making != null) {
				pass = PlanPass.finish(making, shader.textureFix(),
						shader.tunings(), reasons);
			}
		} catch (OutOfMemoryError e) {
			making.drop();
			making = null;
		}
		if (making == null) {
			reasons.add(ProjectDiagnostic.error(Preparation.NO_MEMORY));
		}
		var wrong = pass != null ? pass.wrongBackbuffer(
				plan.format(index, 0).whole) : null;
		if (wrong != null) {
			reasons.add(wrong);
			linked = false;
		}
		linked &= pass != null;
		passes.add(pass);
	}

	@NonNull
	private static List<GlProgram> programs(@NonNull List<PlanPass> passes) {
		var programs = new ArrayList<GlProgram>();
		for (var pass : passes) {
			programs.add(pass.program);
		}
		return programs;
	}

	@NonNull
	private static RenderPlan linked(@NonNull RenderPlan plan,
			@NonNull List<PlanPass> passes) {
		var backbuffer = new boolean[passes.size()];
		for (int i = 0; i < backbuffer.length; ++i) {
			backbuffer[i] = passes.get(i).bindings.readsBackbuffer();
		}
		return plan.linked(backbuffer);
	}

	// What each pass, all of them linked, draws into.
	private static final class Warmth {
		private final FullScreenQuad quad = new FullScreenQuad();
		@NonNull
		private final TargetFormats formats;
		@NonNull
		private final RenderPlan plan;
		@NonNull
		private final PassSchedule schedule;

		private Warmth(@NonNull RenderPlan plan,
				@NonNull List<PlanPass> passes,
				@NonNull TargetFormats formats) {
			this.plan = linked(plan, passes);
			this.formats = formats;
			schedule = PassSchedule.of(this.plan);
		}

		// Draws once with the program of pass, the one at index.
		private void give(@NonNull PlanPass pass, int index) {
			int read = schedule.locations(index);
			if (read != 0) {
				pass.warmUp(read, plan.formats(index, read), formats, quad);
			}
		}
	}

	private boolean stops() {
		return dropped || replaced.now();
	}

	// Any thread.
	boolean isDone() {
		return done;
	}

	// When the context that draws is gone: end() is not to be called, as
	// all it holds went with it or goes with the context run() is in.
	void drop() {
		dropped = true;
	}

	// GL thread, once it is done. Returns null and adds why, with the
	// preparation's diagnostics, when it cannot draw; null alone when it
	// was replaced. Either leaves nothing.
	@Nullable
	PlanRuntime end(@NonNull List<ProjectDiagnostic> errors) {
		for (var pass : before) {
			if (pass.program.release()) {
				device.deleteProgram(pass.program);
			}
		}
		for (var making : started.subList(passes.size(), started.size())) {
			if (making != null) {
				making.drop();
			}
		}
		if (plan != null && linked && !stopped) {
			return new PlanRuntime(device, shader, linked(plan, passes),
					passes, formats);
		}
		for (var pass : passes) {
			if (pass != null) {
				pass.release();
			}
		}
		if (!stopped) {
			errors.addAll(reasons);
		}
		return null;
	}
}
