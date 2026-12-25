package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.SourceMap;

// Says which programs were compiled, and which are there, by their names.
final class ProgramCounter extends FakeGlDevice {
	// The fragment shaders compiled, in order, those refused too.
	final List<String> compiled = new ArrayList<>();
	final Map<Integer, String> there = new HashMap<>();
	// Run once a program is compiled, before the engine goes on.
	@NonNull
	Runnable meanwhile = () -> {
	};

	// Run before a texture to draw into gets its memory.
	@NonNull
	Runnable allocating = () -> {
	};

	@Nullable
	@Override
	String allocateTexture2D(@NonNull GlTexture2D texture, int width,
			int height, int internalFormat, int layout, int type) {
		allocating.run();
		return super.allocateTexture2D(texture, width, height,
				internalFormat, layout, type);
	}

	@NonNull
	@Override
	GlProgramBuildResult createProgram(
			@NonNull String vertexSource,
			@Nullable SourceMap vertexSourceMap,
			@NonNull String fragmentSource,
			@Nullable SourceMap fragmentSourceMap,
			@NonNull List<String> caught) {
		// As a compiler refuses it.
		var result = fragmentSource.contains("not_compiled")
				? GlProgramBuildResult.failure(List.of(
						ProjectDiagnostic.error("not_compiled")))
				: super.createProgram(vertexSource, vertexSourceMap,
						fragmentSource, fragmentSourceMap, caught);
		compiled.add(fragmentSource);
		if (result.getProgram() != null) {
			there.put(result.getProgram().getId(), fragmentSource);
		}
		meanwhile.run();
		return result;
	}

	@Override
	void deleteProgram(@Nullable GlProgram program) {
		if (program != null) {
			there.remove(program.getId());
		}
		super.deleteProgram(program);
	}
}
