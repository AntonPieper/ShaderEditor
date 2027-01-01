package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.HostDirective.Filter;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.HostDirective.Mipmap;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.RenderPlan.Source;
import de.markusfisch.android.shadereditor.project.Said;

// This runtime draws every pass of a plan into a target of any size in
// the formats the context can draw into. A plan that asks for a format,
// or a linear filter of one, that the context lacks is refused as a
// whole, with one diagnostic per directive that asks for it.
final class PlanSupport {
	private PlanSupport() {
	}

	@NonNull
	static List<ProjectDiagnostic> refusals(
			@NonNull RenderPlan plan,
			@NonNull TargetFormats formats) {
		return refusals(plan, formats, Integer.MAX_VALUE);
	}

	// maxOutputs: how many out variables a pass may write on the device.
	@NonNull
	static List<ProjectDiagnostic> refusals(
			@NonNull RenderPlan plan,
			@NonNull TargetFormats formats,
			int maxOutputs) {
		var errors = new ArrayList<ProjectDiagnostic>();
		var passes = plan.passes();
		for (int i = 0; i < passes.size(); ++i) {
			var pass = passes.get(i);
			var target = pass.target();
			var program = plan.programs().get(pass.program());
			for (var output : program.outputs()) {
				var at = program.sourceMap().locate(output.line());
				if (output.location() >= maxOutputs && at != null &&
						!at.isGenerated()) {
					errors.add(error(Said.of(Said.Kind.OUTPUT_LOCATION,
							output.name(), output.location(), maxOutputs,
							maxOutputs - 1), at.file(), at.line()));
				}
				var own = formats.refusal(plan.format(i,
						Math.max(0, output.location())));
				if (own != null && at != null) {
					errors.add(error(own, at.file(), at.line()));
				}
			}
			var refusal = program.outputs().isEmpty()
					? formats.refusal(target.format()) : null;
			if (refusal != null) {
				errors.add(error(refusal, program.file(),
						target.formatLine()));
			}
			if (target.levels() > 1 && formats.glesVersion() < 3) {
				errors.add(error(Said.of(Said.Kind.LEVELS_ES3),
						target.file(), target.line()));
			}
			for (var input : pass.inputs()) {
				var source = input.source();
				if (HostDirective.TILES.equals(input.uniform()) &&
						formats.glesVersion() < 3) {
					errors.add(error(Said.of(Said.Kind.WHERE_ES3),
							input.file(), input.line()));
				}
				if (source.format() != null && formats.glesVersion() < 3) {
					errors.add(error(Said.of(Said.Kind.EXR_ES3,
							source.image().toString()), input.file(),
							input.line()));
				}
				var sound = source.kind() == Source.Kind.WORD
						? formats.soundRefusal(source.word(), input.sampling())
						: null;
				if (sound != null) {
					errors.add(error(Said.of(Said.Kind.SOUND_OF,
							input.uniform(), sound), input.file(),
							input.line()));
				}
				if (source.kind() == Source.Kind.PASS &&
						(isLinear(input.sampling()) ||
								source.pass() != i &&
										blendsLevels(plan, input)) &&
						!filters(plan, source, formats)) {
					errors.add(error(Said.of(Said.Kind.LINEAR_INPUT,
							input.uniform(), describe(plan, source),
							linear(plan, source)), input.file(),
							input.line()));
				}
			}
			for (var start : pass.starts()) {
				// In a world both have one size, and nothing is stretched.
				boolean stretched = plan.world() == null ||
						!plan.world().has(i);
				var problem = startsAs(plan, plan.format(i,
						start.location()).whole, start.source(), stretched,
						formats);
				if (problem != null) {
					errors.add(error(problem, start.file(), start.line()));
				}
			}
			var self = Source.pass(i);
			if (i == plan.output() && target.present() == Filter.LINEAR &&
					!filters(plan, self, formats)) {
				errors.add(error(Said.of(Said.Kind.PRESENT_LINEAR,
						describe(plan, self), linear(plan, self)),
						target.file(), target.line()));
			}
		}
		return errors;
	}

	// Of a sound: what it reads of the passes of plan, the picture's, with a
	// linear filter their format has not.
	@NonNull
	static List<ProjectDiagnostic> refusalsOfSound(@NonNull RenderPlan plan,
			@NonNull TargetFormats formats) {
		var errors = new ArrayList<ProjectDiagnostic>();
		for (var input : plan.sound().plan().passes().get(0).inputs()) {
			var source = input.source();
			if (source.kind() == Source.Kind.DRAWN &&
					(isLinear(input.sampling()) || blendsLevels(plan, input)) &&
					!filters(plan, source, formats)) {
				errors.add(error(Said.of(Said.Kind.LINEAR_INPUT,
						input.uniform(), describe(plan, source),
						linear(plan, source)), input.file(), input.line()));
			}
		}
		return errors;
	}

	// Why an output, of whole numbers or not, cannot start as source.
	@Nullable
	private static Said startsAs(@NonNull RenderPlan plan, boolean whole,
			@NonNull Source source, boolean stretched,
			@NonNull TargetFormats formats) {
		boolean pass = source.kind() == Source.Kind.PASS;
		boolean exact = source.format() != null;
		if (exact && formats.glesVersion() < 3) {
			return Said.of(Said.Kind.EXR_ES3, source.image().toString());
		} else if (exact && source.format().whole) {
			return whole ? null : Said.of(Said.Kind.FLOATS_START,
					source.image().toString());
		} else if (whole) {
			return pass && plan.format(source.pass(), source.output()).whole
					? null : Said.of(Said.Kind.WHOLE_START);
		} else if (!pass || filters(plan, source, formats) || !stretched &&
				!plan.format(source.pass(), source.output()).whole) {
			return null;
		}
		return Said.of(plan.format(source.pass(), source.output()).whole
				? Said.Kind.STRETCH_VEC4 : Said.Kind.STRETCH_RGBA8,
				describe(plan, source), linear(plan, source));
	}

	// The formats the targets of a plan are in.
	@NonNull
	static Set<Format> formats(@NonNull RenderPlan plan) {
		var formats = EnumSet.noneOf(Format.class);
		for (var pass : plan.passes()) {
			formats.add(pass.target().format());
			for (var output : plan.programs().get(pass.program()).outputs()) {
				if (output.format() != null) {
					formats.add(output.format());
				}
			}
		}
		return formats;
	}

	// Why the target cannot be read with a linear filter.
	@NonNull
	private static Said linear(@NonNull RenderPlan plan,
			@NonNull Source source) {
		var format = plan.format(source.pass(), source.output());
		return Said.of(format.whole ? Said.Kind.WHY_WHOLE
				: format.bits == 32 ? Said.Kind.WHY_FLOAT
				: Said.Kind.WHY_NO_HALF_FILTER);
	}

	// Where GL makes the levels it reads the base filter instead, and of
	// itself a pass reads one level alone.
	private static boolean blendsLevels(@NonNull RenderPlan plan,
			@NonNull RenderPlan.Input input) {
		return input.sampling().mipmap() == Mipmap.LINEAR &&
				plan.passes().get(input.source().pass()).target()
						.levels() > 1;
	}

	private static boolean isLinear(@NonNull Sampling sampling) {
		return sampling.min() == Filter.LINEAR || sampling.mag() == Filter.LINEAR;
	}

	// Whether a pass in a format the context draws into can be filtered;
	// one it cannot draw into is refused already.
	private static boolean filters(
			@NonNull RenderPlan plan,
			@NonNull Source source,
			@NonNull TargetFormats formats) {
		var format = plan.format(source.pass(), source.output());
		return formats.refusal(format) != null || formats.filters(format);
	}

	@NonNull
	private static Said describe(@NonNull RenderPlan plan,
			@NonNull Source source) {
		ProjectPath file = plan.programs().get(
				plan.passes().get(source.pass()).program()).file();
		var format = plan.format(source.pass(), source.output());
		return format.whole
				? Said.of(Said.Kind.WHOLE_TARGET, file.toString())
				: Said.of(Said.Kind.FORMAT_TARGET, file.toString(),
				TargetFormats.name(format));
	}

	@NonNull
	private static ProjectDiagnostic error(
			@NonNull Said message,
			ProjectPath file,
			int line) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, file, line);
	}
}
