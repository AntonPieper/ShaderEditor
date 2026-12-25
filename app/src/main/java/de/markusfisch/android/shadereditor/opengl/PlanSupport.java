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
import de.markusfisch.android.shadereditor.project.PassOutputs;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.RenderPlan.Source;

// This runtime draws every pass of a plan into a target of any size in
// the formats the context can draw into. A plan that asks for a format,
// or a linear filter of one, that the context lacks is refused as a
// whole, with one diagnostic per directive that asks for it.
final class PlanSupport {
	private static final String LINEAR = ", which needs " +
			"OES_texture_half_float_linear; this device does not have it, ";
	private static final String FLOAT = ", which a 32-bit float target " +
			"does not allow, ";
	private static final String WHOLE = ", which whole numbers do not " +
			"allow, ";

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
			for (var output : program.isRule() ? List.<PassOutputs.Output>of()
					: program.outputs()) {
				var at = program.sourceMap().locate(output.line());
				if (output.location() >= maxOutputs && at != null &&
						!at.isGenerated()) {
					errors.add(error(output.name() + " is at location " +
							output.location() + ", and this device writes " +
							"at most " + maxOutputs + " outputs a pass " +
							"(locations 0 to " + (maxOutputs - 1) + ")",
							at.file(), at.line()));
				}
				var own = formats.refusal(plan.format(i,
						Math.max(0, output.location())));
				if (own != null && at != null) {
					errors.add(error(own, at.file(), at.line()));
				}
			}
			if (program.isRule() && formats.glesVersion() < 3) {
				errors.add(error("A rule file needs OpenGL ES 3.0, and this " +
						"device only has OpenGL ES 2.0", program.file(), 0));
				continue;
			}
			var refusal = program.outputs().isEmpty()
					? formats.refusal(target.format()) : null;
			if (refusal != null) {
				errors.add(error(refusal, program.file(),
						target.formatLine()));
			}
			if (target.levels() > 1 && formats.glesVersion() < 3) {
				errors.add(error("levels= needs OpenGL ES 3.0, and this " +
						"device only has OpenGL ES 2.0, which draws into " +
						"no level of a texture but the first", target.file(),
						target.line()));
			}
			for (var input : pass.inputs()) {
				var source = input.source();
				if (HostDirective.TILES.equals(input.uniform()) &&
						formats.glesVersion() < 3) {
					errors.add(error("where= needs OpenGL ES 3.0, and this " +
							"device only has OpenGL ES 2.0", input.file(),
							input.line()));
				}
				var sound = source.kind() == Source.Kind.WORD
						? formats.soundRefusal(source.word(), input.sampling())
						: null;
				if (sound != null) {
					errors.add(error(input.uniform() + " " + sound,
							input.file(), input.line()));
				}
				if (source.kind() == Source.Kind.PASS &&
						(isLinear(input.sampling()) ||
								source.pass() != i &&
										blendsLevels(plan, input)) &&
						!filters(plan, source, formats)) {
					errors.add(error(input.uniform() + " reads " +
							describe(plan, source) + ", with a linear " +
							"filter" + linear(plan, source) +
							"read it with filter=nearest",
							input.file(), input.line()));
				}
			}
			for (var start : pass.starts()) {
				var problem = startsAs(plan, plan.format(i,
						start.location()).whole, start.source(), formats);
				if (problem != null) {
					errors.add(error(problem, start.file(), start.line()));
				}
			}
			var self = Source.pass(i);
			if (i == plan.output() && target.present() == Filter.LINEAR &&
					!filters(plan, self, formats)) {
				errors.add(error("present=linear scales " + describe(plan, self) +
						linear(plan, self) + "use present=nearest", target.file(),
						target.line()));
			}
		}
		return errors;
	}

	// Why an output, of whole numbers or not, cannot start as source.
	@Nullable
	private static String startsAs(@NonNull RenderPlan plan, boolean whole,
			@NonNull Source source, @NonNull TargetFormats formats) {
		boolean pass = source.kind() == Source.Kind.PASS;
		if (whole) {
			return pass && plan.format(source.pass(), source.output()).whole
					? null : "An output of whole numbers starts as one of " +
					"whole numbers too: initial= names a pass that draws them";
		} else if (!pass || filters(plan, source, formats)) {
			return null;
		}
		return "initial= stretches " + describe(plan, source) +
				", linearly" + linear(plan, source) +
				"start from a pass " + (plan.format(source.pass(),
				source.output()).whole ? "that writes a vec4"
				: "in format=rgba8");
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
	private static String linear(@NonNull RenderPlan plan,
			@NonNull Source source) {
		var format = plan.format(source.pass(), source.output());
		return format.whole ? WHOLE : format.bits == 32 ? FLOAT : LINEAR;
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
	private static String describe(@NonNull RenderPlan plan,
			@NonNull Source source) {
		ProjectPath file = plan.programs().get(
				plan.passes().get(source.pass()).program()).file();
		var format = plan.format(source.pass(), source.output());
		return file + (format.whole ? ", which draws whole numbers"
				: ", a target in format=" + TargetFormats.name(format));
	}

	@NonNull
	private static ProjectDiagnostic error(
			@NonNull String message,
			ProjectPath file,
			int line) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, file, line);
	}
}
