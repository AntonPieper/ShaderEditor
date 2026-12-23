package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What somebody chose for the controls of a shader, as its own numbers in
 * the text of what leaves (SPEC 3.3): a copy, what is shared and what the
 * wallpaper shows. Only the characters of the author's value change, so
 * line endings, tabs and comments stay. The speed of the clock is no
 * number of the text.
 */
public final class OwnNumbers {
	/** Asked on the queue the projects work on. */
	public interface Source {
		/** What a copy of the shader entry writes, read from files. */
		OwnNumbers of(ProjectFiles files, ProjectPath entry);
	}

	/** Every file as it is. */
	public static final OwnNumbers NONE = new OwnNumbers(List.of(), Map.of());

	private final List<Control> controls;
	private final Map<Control.Key, double[]> values;

	private OwnNumbers(List<Control> controls,
			Map<Control.Key, double[]> values) {
		this.controls = controls;
		this.values = values;
	}

	/**
	 * The values kept in store for entry, as a build of files would start
	 * with them; nothing kept is changed. Where nothing is kept for entry,
	 * no file is read.
	 */
	static OwnNumbers of(PictureStore store, ProjectFiles files,
			ProjectPath entry, boolean writable, Set<ProjectPath> unsaved,
			Builtins builtins) {
		if (!ChosenValues.any(store, entry)) {
			return NONE;
		}
		List<Control> controls = PassGraph.discover(new CapturedFiles(files,
				ProjectLimits.DEFAULT), entry, ProjectLimits.DEFAULT,
				builtins).controls;
		return new OwnNumbers(controls, ChosenValues.take(store, entry,
				controls, writable, unsaved, false));
	}

	/** As fast as the clock goes: 1 where nothing was chosen. */
	float speed() {
		for (Map.Entry<Control.Key, double[]> value : values.entrySet()) {
			if (value.getKey().constant().equals(Control.TIME)) {
				return (float) value.getValue()[0];
			}
		}
		return 1f;
	}

	/** Whether {@link #into} may change the file at path. */
	boolean touches(ProjectPath path) {
		for (Control.Key key : values.keySet()) {
			if (key.file().equals(path)) {
				return true;
			}
		}
		return false;
	}

	/** Return bytes, the file at path, with the numbers in it. */
	byte[] into(ProjectPath path, byte[] bytes) {
		if (!touches(path)) {
			return bytes;
		}
		String text = new String(bytes, StandardCharsets.UTF_8);
		for (Control control : controls) {
			double[] value = values.get(control.key());
			if (value == null || control.value() == null ||
					!control.file().equals(path) ||
					Arrays.equals(control.safe(value), control.safe(null))) {
				continue;
			}
			int line = lineStart(text, control.line());
			text = text.substring(0, line + control.value().start()) +
					control.literal(control.safe(value)) +
					text.substring(line + control.value().end());
		}
		return text.getBytes(StandardCharsets.UTF_8);
	}

	// Lines end as SourceText.decode reads them: "\r\n", "\r" or "\n".
	private static int lineStart(String text, int line) {
		int at = 0;
		for (int n = 1; n < line; ++at) {
			char c = text.charAt(at);
			if (c == '\n' || c == '\r' && !text.startsWith("\n", at + 1)) {
				++n;
			}
		}
		return at;
	}
}
