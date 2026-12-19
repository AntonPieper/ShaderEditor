package de.markusfisch.android.shadereditor.probe;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What {@link DriverProbeActivity} reports, as JSON Lines: one object per
 * line, each with a "kind" of "device", "context", "probe" or "done".
 * A line is written as soon as it is known, so a driver that crashes
 * mid-run still leaves the lines before it in the file and in logcat.
 */
final class ProbeReport {
	static final int FORMAT = 1;

	private static final Pattern VERSION = Pattern.compile(
			"\\A\\s*#[ \\t]*version[ \\t]+(\\d+)");

	private ProbeReport() {
	}

	/**
	 * The major version of the OpenGL ES context a shader's #version line
	 * asks for: 3 for "300 es" and later, 2 for "100" or no #version line.
	 */
	static int contextVersion(String source) {
		Matcher m = VERSION.matcher(source);
		return m.find() && Integer.parseInt(m.group(1)) >= 300 ? 3 : 2;
	}

	/**
	 * One line: "kind", then the given key/value pairs. A value may be a
	 * String, a Number, a Boolean or null.
	 */
	static String line(String kind, Object... pairs) {
		if (pairs.length % 2 != 0) {
			throw new IllegalArgumentException("pairs must come in twos");
		}
		StringBuilder sb = new StringBuilder("{\"kind\":");
		quote(sb, kind);
		for (int i = 0; i < pairs.length; i += 2) {
			sb.append(',');
			quote(sb, (String) pairs[i]);
			sb.append(':');
			Object value = pairs[i + 1];
			if (value == null || value instanceof Number ||
					value instanceof Boolean) {
				sb.append(value);
			} else {
				quote(sb, value.toString());
			}
		}
		return sb.append('}').toString();
	}

	private static void quote(StringBuilder sb, String s) {
		sb.append('"');
		for (int i = 0, n = s.length(); i < n; ++i) {
			char c = s.charAt(i);
			switch (c) {
				case '"' -> sb.append("\\\"");
				case '\\' -> sb.append("\\\\");
				case '\n' -> sb.append("\\n");
				case '\r' -> sb.append("\\r");
				case '\t' -> sb.append("\\t");
				default -> {
					if (c < 0x20) {
						sb.append(String.format(Locale.ROOT, "\\u%04x",
								(int) c));
					} else {
						sb.append(c);
					}
				}
			}
		}
		sb.append('"');
	}
}
