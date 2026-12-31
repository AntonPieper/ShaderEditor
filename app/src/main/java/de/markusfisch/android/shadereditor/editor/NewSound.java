package de.markusfisch.android.shadereditor.editor;

import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceText;

/** What New sound and Song ask of the shader that runs, and what they name. */
public final class NewSound {
	private NewSound() {
	}

	/**
	 * The se sound line of text, the file at running, also one whose path is
	 * broken and which so names none; null where there is no such line.
	 */
	public static HostDirective in(String text, ProjectPath running) {
		PreprocessorScan.Directive pragma = find(PreprocessorScan.scan(
				SourceText.lines(text), running));
		return pragma != null ? parse(pragma, running) : null;
	}

	// Also with a quote that is not closed, of which no command is read.
	private static final Pattern LINE = Pattern.compile(
			"\\s*se\\s+sound(?=[\\s\"]|$)");

	static PreprocessorScan.Directive find(PreprocessorScan scan) {
		for (PreprocessorScan.Directive pragma : scan.directives()) {
			if (pragma.kind() == PreprocessorScan.Kind.PRAGMA &&
					LINE.matcher(pragma.argument()).lookingAt()) {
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
			"\\buniform\\s+(?:\\w+\\s+)?int\\s+soundPosition\\b");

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

	/** Replace start to end by text. */
	public record Edit(int start, int end, String text) {
	}

	private static final Pattern QUOTED = Pattern.compile("\"[^\"\n]*\"");

	/** Whether line, of se sound, names a sound file: by its name alone. */
	public static boolean isSong(HostDirective line) {
		return line != null && !line.paths().isEmpty() &&
				ShaderLanguage.listed(line.paths().get(0).getFileName()) ==
						null;
	}

	/**
	 * A name for the song called title that a line can hold, which may be
	 * taken; ending, with its dot, is for a title that has no sound's.
	 */
	public static String songName(String title, String ending) {
		String name = title != null
				? title.replaceAll("\\p{Z}|\\s", " ").trim() : "";
		int dot = name.lastIndexOf('.');
		if (ShaderLanguage.isSoundName(name)) {
			ending = name.substring(dot);
			name = name.substring(0, dot);
		} else if (!ending.isEmpty() &&
				name.toLowerCase(Locale.ROOT).endsWith(ending)) {
			name = name.substring(0, dot);
		}
		name = Naming.stem(name, "song") + ending;
		// Whatever it is: a store numbers a taken name before its ending.
		return name.indexOf('.') > 0 ? name : name + ".audio";
	}

	/** The song in the file name, as a sentence calls it. */
	public static String title(String name) {
		int dot = name.lastIndexOf('.');
		return dot > 0 ? name.substring(0, dot) : name;
	}

	/** What names the sound file name in text, the shader at running. */
	public static Edit name(String text, ProjectPath running, String name) {
		int[] at = lineIn(text, running);
		if (at == null) {
			AddUniform.Change change = AddUniform.change(text, line(name));
			return new Edit(change.insertAt(), change.insertAt(),
					change.inserted());
		}
		Matcher path = QUOTED.matcher(text).region(at[0], at[1]);
		HostDirective was = in(text, running);
		return !was.paths().isEmpty() && path.find()
				? new Edit(path.start(), path.end(), "\"" + name + "\"")
				: new Edit(at[0], at[1], line(name));
	}

	/** What takes the se sound line out of text; null where it has none. */
	public static Edit remove(String text, ProjectPath running) {
		int[] at = lineIn(text, running);
		return at != null
				? new Edit(at[0], Math.min(at[1] + 1, text.length()), "")
				: null;
	}

	// Where the se sound line of text starts and ends, or null.
	private static int[] lineIn(String text, ProjectPath running) {
		PreprocessorScan.Directive pragma = find(PreprocessorScan.scan(
				Arrays.asList(text.split("\n", -1)), running));
		if (pragma == null) {
			return null;
		}
		int start = 0;
		for (int i = 1; i < pragma.line(); ++i) {
			start = text.indexOf('\n', start) + 1;
		}
		int end = text.indexOf('\n', start);
		return new int[]{start, end < 0 ? text.length() : end};
	}

	private static final Pattern MICROPHONE = Pattern.compile(
			"\\bmicAmplitude\\b");

	/**
	 * Whether what plan draws hears the microphone and nothing that has a
	 * sound of its own in it: what the phone plays has.
	 */
	public static boolean hearsOnlyTheMicrophone(RenderPlan plan) {
		boolean hears = false;
		for (RenderPlan.Pass pass : plan.passes()) {
			for (RenderPlan.Input input : pass.inputs()) {
				String word = input.source().word();
				if (HostDirective.SOUND.equals(word) ||
						HostDirective.PLAYBACK.equals(word)) {
					return false;
				}
				hears |= HostDirective.MICROPHONE.equals(word) ||
						HostDirective.UNPROCESSED.equals(word);
			}
		}
		for (RenderPlan.Program program : plan.programs()) {
			hears = hears || MICROPHONE.matcher(PreprocessorScan.code(
					String.join("\n", program.lines()))).find();
		}
		return hears;
	}
}
