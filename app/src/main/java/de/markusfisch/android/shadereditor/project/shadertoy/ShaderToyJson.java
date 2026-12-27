package de.markusfisch.android.shadereditor.project.shadertoy;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.Json;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyShader.Input;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyShader.Kind;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyShader.Pass;

/**
 * Reads a shader from ShaderToy's JSON, in the two shapes it has: the
 * answer of its API, {@code {"Shader": {...}}} with inputs that have
 * "ctype" and "src", and the site's own, a list of one shader with
 * inputs that have "type" and "filepath". The shader alone, without
 * either wrapping, is read too, and either spelling in either shape.
 */
public final class ShaderToyJson {
	/**
	 * What reading found: the shader with what to tell about the
	 * reading, or why there is none.
	 */
	public record Read(ShaderToyShader shader, List<Said> notes,
			Said refusal) {
	}

	// An answer of the API that is an error and nothing else.
	private static final Pattern ERROR = Pattern.compile(
			"\\{\\s*\"Error\"\\s*:");

	private ShaderToyJson() {
	}

	/**
	 * Whether text is ShaderToy's JSON by its content, so that
	 * {@link #read} speaks for it: after any comments it begins as JSON
	 * does, and has the list of passes, or is an error the API answered.
	 * Any other text is not ShaderToy's, whatever its file was called.
	 */
	public static boolean recognizes(String text) {
		int start = start(text);
		if (start == text.length() || "{[".indexOf(text.charAt(start)) < 0) {
			return false;
		}
		return text.contains("\"renderpass\"") || ERROR.matcher(text)
				.region(start, text.length()).lookingAt();
	}

	/**
	 * Where text begins: past a byte order mark, blank space and GLSL's
	 * comments, which may stand above pasted JSON. The length of text if
	 * nothing else is in it.
	 */
	public static int start(String text) {
		int length = text.length();
		int at = !text.isEmpty() && text.charAt(0) == 0xFEFF ? 1 : 0;
		while (at < length) {
			if (Character.isWhitespace(text.charAt(at))) {
				++at;
			} else if (text.startsWith("//", at)) {
				while (at < length && "\r\n".indexOf(text.charAt(at)) < 0) {
					++at;
				}
			} else if (text.startsWith("/*", at)) {
				int end = text.indexOf("*/", at + 2);
				at = end < 0 ? length : end + 2;
			} else {
				break;
			}
		}
		return at;
	}

	/** Read the shader of text that {@link #recognizes} took. */
	public static Read read(String text) {
		Object root;
		try {
			root = Json.parse(text, start(text));
		} catch (Json.Malformed e) {
			return refuse(Said.of(Said.Kind.TOY_BROKEN, e.line));
		} catch (OutOfMemoryError | StackOverflowError e) {
			return refuse(Said.of(Said.Kind.TOY_TOO_LARGE));
		}
		List<Said> notes = new ArrayList<>();
		if (root instanceof List<?> list) {
			if (list.isEmpty()) {
				return refuse(Said.of(Said.Kind.TOY_NOT_A_SHADER));
			} else if (list.size() > 1) {
				notes.add(Said.of(Said.Kind.TOY_SEVERAL, list.size()));
			}
			root = list.get(0);
		}
		if (root instanceof Map<?, ?> wrapped &&
				wrapped.get("Shader") instanceof Map<?, ?> shader) {
			root = shader;
		}
		if (!(root instanceof Map<?, ?> shader)) {
			return refuse(Said.of(Said.Kind.TOY_NOT_A_SHADER));
		} else if (!(shader.get("renderpass") instanceof List<?> list)) {
			return refuse(shader.get("Error") instanceof String error
					? Said.of(Said.Kind.TOY_ERROR, error)
					: Said.of(Said.Kind.TOY_NO_PASSES));
		} else if (list.isEmpty()) {
			return refuse(Said.of(Said.Kind.TOY_NO_PASSES));
		} else {
			List<Pass> passes = new ArrayList<>();
			for (int i = 0; i < list.size(); ++i) {
				Said refusal = pass(list.get(i), i + 1, passes, notes);
				if (refusal != null) {
					return refuse(refusal);
				}
			}
			Map<?, ?> info = shader.get("info") instanceof Map<?, ?> map
					? map
					: Map.of();
			return new Read(new ShaderToyShader(string(info, "name"),
					string(info, "username"), string(info, "id"), true,
					passes), notes, null);
		}
	}

	private static Read refuse(Said refusal) {
		return new Read(null, List.of(), refusal);
	}

	// Add the pass that value is, the number-th. Return why it is none,
	// or null.
	private static Said pass(Object value, int number, List<Pass> passes,
			List<Said> notes) {
		if (!(value instanceof Map<?, ?> pass)) {
			return Said.of(Said.Kind.TOY_NOT_A_SHADER);
		}
		String type = string(pass, "type");
		String name = string(pass, "name");
		Kind kind = kind(type);
		if (name == null || name.trim().isEmpty()) {
			name = type != null ? type : "pass " + number;
		}
		if (!(pass.get("code") instanceof String code)) {
			return Said.of(Said.Kind.TOY_NO_CODE, name, number);
		}
		Object listed = pass.get("inputs");
		List<Input> inputs = new ArrayList<>();
		if (listed instanceof List<?> list) {
			for (Object item : list) {
				if (!(item instanceof Map<?, ?> input)) {
					return Said.of(Said.Kind.TOY_NOT_A_SHADER);
				}
				Input read = input(input);
				if (read == null) {
					notes.add(Said.of(Said.Kind.TOY_NO_CHANNEL, name));
				} else {
					inputs.add(read);
				}
			}
		} else if (listed != null && listed != Json.NULL) {
			return Said.of(Said.Kind.TOY_NOT_A_SHADER);
		}
		String output = pass.get("outputs") instanceof List<?> outputs &&
				!outputs.isEmpty() &&
				outputs.get(0) instanceof Map<?, ?> first
				? id(first.get("id"))
				: "";
		passes.add(new Pass(kind, name.trim(), code, inputs, output));
		return null;
	}

	private static Kind kind(String type) {
		if (type != null) {
			for (Kind kind : Kind.values()) {
				if (kind.name().toLowerCase(Locale.ROOT).equals(type)) {
					return kind;
				}
			}
		}
		return Kind.OTHER;
	}

	// Null when it names no channel.
	private static Input input(Map<?, ?> input) {
		if (!(input.get("channel") instanceof Double number) ||
				number < 0 || number > 3 || number != Math.rint(number)) {
			return null;
		}
		Map<?, ?> sampler = input.get("sampler") instanceof Map<?, ?> map
				? map
				: Map.of();
		String kind = string(input, "ctype");
		String source = string(input, "src");
		return new Input(number.intValue(),
				kind != null ? kind : or(string(input, "type"), "unknown"),
				id(input.get("id")),
				source != null ? source : or(string(input, "filepath"), ""),
				or(string(sampler, "filter"), "linear"),
				or(string(sampler, "wrap"), "clamp"),
				!"false".equals(String.valueOf(sampler.get("vflip"))));
	}

	// The API has numbers, the site strings.
	private static String id(Object id) {
		return id instanceof Double number && number == Math.rint(number)
				? String.valueOf(number.longValue())
				: id instanceof String string ? string : "";
	}

	private static String string(Map<?, ?> object, String key) {
		return object.get(key) instanceof String string ? string : null;
	}

	private static String or(String value, String fallback) {
		return value != null ? value : fallback;
	}
}
