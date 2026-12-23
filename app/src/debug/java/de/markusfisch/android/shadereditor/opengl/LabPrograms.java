package de.markusfisch.android.shadereditor.opengl;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

/** Spike only: the texts the engine would hand the driver for a project. */
public final class LabPrograms {
	public record Program(String name, String vertex, String fragment,
			String format, int outputs) {
	}

	public static List<Program> of(File root, String entry) {
		Preparation preparation = Preparation.prepare(
				new DirectoryProjectFiles(root),
				ProjectPath.parse(entry).value(), ProjectLimits.DEFAULT,
				UniformTable.builtins());
		if (preparation.plan() == null) {
			throw new IllegalStateException(entry + ": " +
					preparation.diagnostics());
		}
		RenderPlan plan = preparation.plan();
		List<Program> programs = new ArrayList<>();
		for (RenderPlan.Pass pass : plan.passes()) {
			RenderPlan.Program program = plan.programs().get(pass.program());
			List<ProjectDiagnostic> errors = new ArrayList<>();
			PlanSource source = PlanSource.of(program, 3, errors);
			if (source == null) {
				throw new IllegalStateException(entry + ": " + errors);
			}
			programs.add(new Program(program.file().toString(),
					source.vertex(), source.fragment(),
					String.valueOf(pass.target().format()),
					Math.max(1, program.outputs().size())));
		}
		return programs;
	}
}
