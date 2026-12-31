package de.markusfisch.android.shadereditor.editor;

import java.util.regex.Pattern;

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
	 * The se sound line of text, the file at running, also one whose path is
	 * broken and which so names none; null where there is no such line.
	 */
	public static HostDirective in(String text, ProjectPath running) {
		PreprocessorScan.Directive pragma = find(PreprocessorScan.scan(
				SourceText.lines(text), running), running);
		return pragma != null ? parse(pragma, running) : null;
	}

	static PreprocessorScan.Directive find(PreprocessorScan scan,
			ProjectPath file) {
		for (PreprocessorScan.Directive pragma : scan.directives()) {
			if (pragma.kind() == PreprocessorScan.Kind.PRAGMA &&
					HostDirective.isHostPragma(pragma.argument()) &&
					parse(pragma, file).command() ==
							HostDirective.Command.SOUND) {
				return pragma;
			}
		}
		return null;
	}

	private static HostDirective parse(PreprocessorScan.Directive pragma,
			ProjectPath file) {
		return HostDirective.parse(pragma.argument(),
				new SourceLocation(file, pragma.line(), null));
	}

	// Only a sound, or a pass of a shader that has one, asks which sample
	// it is at without naming a sound.
	private static final Pattern SAMPLE = Pattern.compile(
			"\\buniform\\s+(?:\\w+\\s+)?int\\s+soundSample\\b");

	/** Whether text, which has no se sound line, is itself a sound. */
	public static boolean isSound(String text) {
		return SAMPLE.matcher(PreprocessorScan.code(text)).find();
	}

	/** A free name for the sound of the shader called called. */
	public static String name(Naming folder, String called) {
		return folder.unused(Naming.stem(called, "shader") + " sound", ".frag");
	}

	/** The line that names the sound beside the shader. */
	public static String line(String name) {
		return "#pragma se sound \"" + name + "\"";
	}
}
