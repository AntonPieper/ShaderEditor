package de.markusfisch.android.shadereditor.editor;

import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

/**
 * What a file starts as that is made as the vertex shader of a pass, X.vert
 * beside X.frag, however it is made: the smallest that runs, which shows
 * that each vertex is told its number. It declares no uniform: one of
 * another precision than the pass has it with would not link. Every way
 * the app makes a file asks here, the one place its starting text is
 * chosen by its name.
 */
public final class NewVertex {
	static final String TEXT = """
			#version 300 es
			#pragma se draw points vertices=12 blend=add
			void main() { // gl_VertexID is which point this is: 0 to 11
				float x = (float(gl_VertexID) + 0.5) / 6.0 - 1.0;
				gl_Position = vec4(x, 0.4 * sin(3.1416 * x), 0.0, 1.0);
				gl_PointSize = 32.0;
			}
			""";

	private NewVertex() {
	}

	/**
	 * The text path starts as, made in files: a vertex shader where its name
	 * makes it one, else otherwise, what the way it is made writes.
	 */
	public static String or(ProjectPath path, ProjectFiles files,
			String otherwise) {
		String pass = ShaderLanguage.passOf(path.toString());
		ProjectParseResult<ProjectPath> parsed = pass != null
				? ProjectPath.parse(pass) : null;
		return parsed != null && parsed.isSuccess() &&
				files.exists(parsed.value()) ? TEXT : otherwise;
	}
}
