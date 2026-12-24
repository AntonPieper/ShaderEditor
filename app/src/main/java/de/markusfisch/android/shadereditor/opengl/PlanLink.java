package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// The programs of one build being made. It begins and ends on the thread
// that draws, which alone counts who owns a program; run() may be on
// another, in a context that shares its objects.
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
	private boolean linked = true;
	private boolean stopped;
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

	// Any thread with the context, once. The driver takes its time for each
	// program, so between two it is asked whether to go on. Where
	// the picture does not wait, warm also draws each new program once.
	void run(boolean warm) {
		if (plan != null) {
			var kept = new ArrayList<GlProgram>();
			for (var pass : before) {
				kept.add(pass.program);
			}
			stopped = stops();
			for (int i = 0; i < plan.passes().size() && !stopped; ++i) {
				var pass = link(i);
				passes.add(pass);
				linked &= pass != null;
				stopped = stops();
			}
			if (warm && linked && !stopped) {
				warmUp(kept);
			}
			if (warm) {
				// Only then the other context may count on them.
				device.finish();
			}
		}
		done = true;
	}

	// Instead of run(), when it cannot be.
	void refuse(@NonNull String message) {
		reasons.add(ProjectDiagnostic.error(message));
		linked = false;
		done = true;
	}

	@Nullable
	private PlanPass link(int index) {
		PlanPass pass = null;
		try {
			pass = PlanPass.link(device, plan, index, formats.glesVersion(),
					shader.textureFix(), shader.tunings(), before, reasons);
		} catch (OutOfMemoryError e) {
			reasons.add(ProjectDiagnostic.error(
					"too large to run on this device"));
		}
		var wrong = pass != null ? pass.wrongBackbuffer(
				plan.format(index, 0).whole) : null;
		if (wrong != null) {
			reasons.add(wrong);
			linked = false;
		}
		return pass;
	}

	private void warmUp(@NonNull List<GlProgram> kept) {
		var plan = linkedPlan();
		var schedule = PassSchedule.of(plan);
		var quad = new FullScreenQuad();
		for (int i = 0; i < passes.size() && !stopped; ++i) {
			var pass = passes.get(i);
			int read = schedule.locations(i);
			if (read != 0 && !kept.contains(pass.program)) {
				pass.warmUp(read, plan.formats(i, read), formats, quad);
				stopped = stops();
			}
		}
	}

	@NonNull
	private RenderPlan linkedPlan() {
		var backbuffer = new boolean[passes.size()];
		for (int i = 0; i < backbuffer.length; ++i) {
			backbuffer[i] = passes.get(i).bindings.readsBackbuffer();
		}
		return plan.linked(backbuffer);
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
		if (plan != null && linked && !stopped) {
			return new PlanRuntime(device, shader, linkedPlan(), passes,
					formats);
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
