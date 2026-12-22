package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

final class GlProgramBuildResult {
	@Nullable
	private final GlProgram program;
	@NonNull
	private final List<ProjectDiagnostic> infoLog;
	// Whether the vertex shader did not compile.
	private final boolean vertex;

	private GlProgramBuildResult(
			@Nullable GlProgram program,
			@NonNull List<ProjectDiagnostic> infoLog,
			boolean vertex) {
		this.program = program;
		this.infoLog = infoLog;
		this.vertex = vertex;
	}

	static GlProgramBuildResult success(@NonNull GlProgram program) {
		return new GlProgramBuildResult(program, Collections.emptyList(),
				false);
	}

	static GlProgramBuildResult failure(@NonNull List<ProjectDiagnostic> infoLog) {
		return new GlProgramBuildResult(null, infoLog, false);
	}

	static GlProgramBuildResult vertexFailure(
			@NonNull List<ProjectDiagnostic> infoLog) {
		return new GlProgramBuildResult(null, infoLog, true);
	}

	boolean failedInVertexShader() {
		return vertex;
	}

	boolean succeeded() {
		return program != null;
	}

	@Nullable
	GlProgram getProgram() {
		return program;
	}

	@NonNull
	List<ProjectDiagnostic> getInfoLog() {
		return infoLog;
	}
}
