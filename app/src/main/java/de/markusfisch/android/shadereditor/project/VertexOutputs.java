package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * What a vertex shader hands on, as its compiled text declares it: the
 * variables transform feedback can name. A line in a branch that is off is
 * not read.
 */
public final class VertexOutputs {
	/** size in numbers of 32 bits. */
	public record Out(String name, String type, int size) {
		public boolean isWhole() {
			return type.startsWith("i") || type.startsWith("u");
		}
	}

	/**
	 * hidden names what is declared and not read: a struct, and an array,
	 * which some drivers refuse to capture by its name (ANGLE).
	 */
	public record Listed(List<Out> outs, List<String> hidden) {
	}

	private static final Pattern VECTOR = Pattern.compile("[iu]?vec([234])");
	private static final Pattern MATRIX =
			Pattern.compile("mat([234])(?:x([234]))?");

	private VertexOutputs() {
	}

	public static Listed of(String text) {
		List<String> code = PreprocessorScan.scan(SourceText.lines(text), null)
				.code();
		BitSet off = ShaderTree.read(text).offLines();
		StringBuilder on = new StringBuilder();
		for (int i = 0; i < code.size(); ++i) {
			String line = code.get(i);
			on.append(off.get(i) || line.trim().startsWith("#") ? "" : line)
					.append('\n');
		}
		List<Out> outs = new ArrayList<>();
		List<String> hidden = new ArrayList<>();
		// The two GL has; gl_PointSize only where the text writes it.
		outs.add(new Out("gl_Position", "vec4", 4));
		if (Word.find(on.toString(), "gl_PointSize", 0) >= 0) {
			outs.add(new Out("gl_PointSize", "float", 1));
		}
		Matcher match = PassOutputs.DECLARATION.matcher(on);
		while (match.find()) {
			String type = match.group(2);
			int size = size(type);
			for (String declarator : match.group(4).split(",")) {
				String name = declarator.trim().split("[^\\w]", 2)[0];
				if (name.isEmpty()) {
					continue;
				}
				if (size == 0 || match.group(3) != null ||
						declarator.contains("[")) {
					hidden.add(name);
				} else {
					outs.add(new Out(name, type, size));
				}
			}
		}
		return new Listed(outs, hidden);
	}

	// 0 for what is no number, vector or matrix.
	private static int size(String type) {
		if (type.equals("float") || type.equals("int") || type.equals("uint")) {
			return 1;
		}
		Matcher vector = VECTOR.matcher(type);
		if (vector.matches()) {
			return Integer.parseInt(vector.group(1));
		}
		Matcher matrix = MATRIX.matcher(type);
		if (!matrix.matches()) {
			return 0;
		}
		int columns = Integer.parseInt(matrix.group(1));
		return columns * (matrix.group(2) != null
				? Integer.parseInt(matrix.group(2)) : columns);
	}
}
