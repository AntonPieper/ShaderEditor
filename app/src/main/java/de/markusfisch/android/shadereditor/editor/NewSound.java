package de.markusfisch.android.shadereditor.editor;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceText;

/** What New sound asks of the shader that runs, and what it names. */
public final class NewSound {
	private NewSound() {
	}

	/**
	 * The file the se sound line of text, the file at running, names, or
	 * null where it has no such line.
	 */
	public static ProjectPath in(String text, ProjectPath running) {
		for (PreprocessorScan.Directive pragma : PreprocessorScan.scan(
				SourceText.lines(text), running).directives()) {
			if (pragma.kind() == PreprocessorScan.Kind.PRAGMA &&
					HostDirective.isHostPragma(pragma.argument())) {
				HostDirective line = HostDirective.parse(pragma.argument(),
						new SourceLocation(running, pragma.line(), null));
				if (line.command() == HostDirective.Command.SOUND &&
						!line.paths().isEmpty()) {
					return line.paths().get(0);
				}
			}
		}
		return null;
	}

	/** A free name for the sound of the shader called called. */
	public static String name(Naming folder, String called) {
		String stem = called.replaceFirst("\\.(frag|glsl)$", "");
		return folder.unused(Naming.stem(stem, "shader").replace('"', '_') +
				" sound", ".frag");
	}

	/** The line that names the sound beside the shader. */
	public static String line(String name) {
		return "#pragma se sound \"" + name + "\"";
	}
}
