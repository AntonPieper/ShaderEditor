package de.markusfisch.android.shadereditor.editor;

import java.util.List;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.project.SourceText;

/**
 * What a file starts as that joins another by its name, however it is
 * made. X.vert, the vertex shader of X.frag whether that is there yet or
 * not, starts as the smallest one that runs, which shows that each vertex
 * is told its number; it declares no uniform: one of another precision
 * than the pass has it with would not link. X.frag beside X.vert starts in its version, as GL links only
 * shaders of one. Every way the app makes a file asks here, the one place
 * its starting text is chosen by its name.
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

	// The picture of a new shader, for a pass that has a vertex shader.
	private static final String PICTURE = """
			#version 300 es
			precision highp float;

			uniform vec2 resolution;
			out vec4 fragColor;

			void main(void) {
				vec2 uv = gl_FragCoord.xy / resolution.xy;

				fragColor = vec4(uv, 1.0, 1.0);
			}
			""";

	private NewVertex() {
	}

	/**
	 * The text path starts as, made in files: a vertex shader where its name
	 * makes it one, a pass in the version of the vertex shader beside it
	 * where otherwise, what the way it is made writes, is older than a
	 * vertex shader needs; else otherwise. An empty file stays empty.
	 */
	public static String or(ProjectPath path, ProjectFiles files,
			String otherwise) {
		if (ShaderLanguage.passOf(path.toString()) != null) {
			ProjectPath pass = there(ShaderLanguage.passOf(path.toString()),
					files);
			return pass != null ? in(TEXT, files.read(pass)) : TEXT;
		}
		ProjectPath vertex = there(ShaderLanguage.vertexOf(path.toString()),
				files);
		return vertex != null && !otherwise.isEmpty() &&
				version(SourceText.lines(otherwise)) < 300
				? in(PICTURE, files.read(vertex)) : otherwise;
	}

	/**
	 * The version a pass made as path has to say for the vertex shader
	 * beside it, or 0 where none stands there.
	 */
	public static int versionBeside(ProjectPath path, ProjectFiles files) {
		ProjectPath vertex = there(ShaderLanguage.vertexOf(path.toString()),
				files);
		if (vertex == null) {
			return 0;
		}
		return files.read(vertex) instanceof ProjectFiles.Content content
				? Math.max(300, version(SourceText.lines(
						SourceText.decode(content.bytes())))) : 300;
	}

	/**
	 * The pass beside the vertex shader path whose version is older than GL
	 * links with one, or null.
	 */
	public static ProjectPath olderPass(ProjectPath path, ProjectFiles files) {
		ProjectPath pass = there(ShaderLanguage.passOf(path.toString()),
				files);
		return pass != null &&
				files.read(pass) instanceof ProjectFiles.Content content &&
				version(SourceText.lines(SourceText.decode(
						content.bytes()))) < 300 ? pass : null;
	}

	private static ProjectPath there(String name, ProjectFiles files) {
		ProjectParseResult<ProjectPath> parsed = name != null
				? ProjectPath.parse(name) : null;
		return parsed != null && parsed.isSuccess() &&
				files.exists(parsed.value()) ? parsed.value() : null;
	}

	// In the version of the other shader where that is newer than 3.00.
	private static String in(String text, ProjectFiles.Read other) {
		if (!(other instanceof ProjectFiles.Content content)) {
			return text;
		}
		int version = version(SourceText.lines(
				SourceText.decode(content.bytes())));
		return version > 300
				? text.replace("#version 300 es", "#version " + version + " es")
				: text;
	}

	private static int version(List<String> lines) {
		return CompiledSource.version(PreprocessorScan.scan(lines, null));
	}
}
