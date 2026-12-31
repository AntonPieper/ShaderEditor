package de.markusfisch.android.shadereditor.project;

import java.util.List;
import java.util.Locale;

import de.markusfisch.android.shadereditor.syntax.ShaderStage;

/**
 * What a file is to the running shader, as its last build found: the
 * file that runs, a pass, the first frame of a pass, its sound, the vertex
 * shader of a pass, an include, or a texture, and which files it is that
 * to, in the order they were read: the pass whose first frame or vertex
 * shader it is, the files that include it, the passes that read it.
 */
public record FileRole(Kind kind, List<ProjectPath> of) {
	/** What a file is, the first that applies when it is two things. */
	public enum Kind {
		RUNS,
		FIRST_FRAME,
		PASS,
		SOUND,
		// Its sound, a file no shader makes.
		SONG,
		VERTEX,
		INCLUDE,
		TEXTURE,
		TEXT
	}

	public FileRole {
		of = List.copyOf(of);
	}

	/**
	 * The stage file is written for, by its role, null when it has none
	 * in the last build: a vertex shader, a pass or what runs; an include
	 * either; a file of no role by its name, as a pass would read it, and
	 * so a X.vert that runs without a X.frag.
	 */
	public static ShaderStage stage(FileRole role, ProjectPath file) {
		String name = file.toString().toLowerCase(Locale.ROOT);
		boolean vertex = name.endsWith(ShaderLanguage.VERTEX);
		// X.vert with no X.frag beside it runs by itself; it is still
		// written as a vertex shader.
		if (role != null && role.kind != Kind.TEXTURE && role.kind != Kind.TEXT &&
				role.kind != Kind.SONG &&
				!(vertex && role.kind == Kind.RUNS)) {
			return switch (role.kind) {
				case VERTEX -> ShaderStage.VERTEX;
				case INCLUDE -> ShaderStage.BOTH;
				default -> ShaderStage.FRAGMENT;
			};
		}
		return vertex ? ShaderStage.VERTEX
				: name.endsWith(ShaderLanguage.INCLUDE) ? ShaderStage.BOTH
				: ShaderStage.FRAGMENT;
	}
}
