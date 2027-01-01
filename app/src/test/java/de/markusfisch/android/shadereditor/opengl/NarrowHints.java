package de.markusfisch.android.shadereditor.opengl;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.AddPrecision;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.NarrowTrees;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;

/** What is told of whole numbers without highp in the shaders of a folder. */
final class NarrowHints {
	private NarrowHints() {
	}

	/** Each hint of every shader below root, and of what its fix leaves. */
	static List<String> of(File root, ProjectFiles files) throws IOException {
		var hints = new ArrayList<String>();
		for (var shader : shaders(root, "", new ArrayList<>())) {
			for (var hint : of(files, shader)) {
				hints.add(hint + (isCured(files, shader, hint) ? ""
						: " (not cured)"));
			}
		}
		return hints;
	}

	// Whether hint is gone once its file has the line: another pass that
	// includes the same file may still say it, of a file of its own.
	static boolean isCured(ProjectFiles files, ProjectPath shader,
			ProjectDiagnostic hint) {
		String file = hint.said().highpFile();
		if (file == null) {
			return false;
		}
		for (var left : of(cured(files, ProjectPath.of(file)), shader)) {
			if (left.equals(hint) && left.said().equals(hint.said())) {
				return false;
			}
		}
		return true;
	}

	static ProjectFiles cured(ProjectFiles files, ProjectPath path) {
		return at -> {
			if (!at.equals(path) || !(files.read(at) instanceof
					ProjectFiles.Content content)) {
				return files.read(at);
			}
			var document = new Document(Text.of(new String(content.bytes(),
					StandardCharsets.UTF_8)));
			AddPrecision.applyInt(document);
			return new ProjectFiles.Content(document.text().toString()
					.getBytes(StandardCharsets.UTF_8), "cured");
		};
	}

	static List<ProjectDiagnostic> of(ProjectFiles files,
			ProjectPath shader) {
		var prepared = Preparation.prepare(files, shader,
				ProjectLimits.DEFAULT, UniformTable.builtins());
		var hints = new ArrayList<ProjectDiagnostic>();
		if (prepared.plan() == null) {
			throw new AssertionError(prepared.diagnostics().toString());
		}
		// Linked, and nothing more: no source of a uniform starts.
		var all = new ArrayList<ProjectDiagnostic>();
		var build = PlanRuntime.link(new FakeGlDevice(),
				new PlanShader(prepared, 1f, "fix", List.of(), null), null,
				TargetFormats.of(3, "GL_EXT_color_buffer_float " +
						"GL_EXT_color_buffer_half_float"), () -> false, all);
		if (build == null) {
			throw new AssertionError(all.toString());
		}
		build.loadTextures(null);
		FakeEngine.awaitDecoders();
		build.upload(all);
		all.addAll(NarrowTrees.warnings(prepared.plan()));
		for (var told : all) {
			if (told.said() != null && (told.said().highpFile() != null ||
					told.said().kind() == Said.Kind.LONG_HIGHP ||
					told.said().kind() == Said.Kind.NARROW_HIGHP)) {
				hints.add(told);
			}
		}
		return ProjectDiagnostic.distinct(hints);
	}

	static List<ProjectPath> shaders(File folder, String prefix,
			List<ProjectPath> found) throws IOException {
		File[] files = folder.listFiles();
		for (File file : files != null ? files : new File[0]) {
			String path = prefix + file.getName();
			if (file.isDirectory() && !file.getName().startsWith(".")) {
				shaders(file, path + "/", found);
			} else if (path.matches(".*\\.(frag|glsl)") && PreprocessorScan
					.code(new String(Files.readAllBytes(file.toPath()),
							StandardCharsets.UTF_8)).contains("void main(")) {
				found.add(ProjectPath.of(path));
			}
		}
		return found;
	}
}
