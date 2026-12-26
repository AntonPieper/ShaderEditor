package de.markusfisch.android.shadereditor.project;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * A compiled GLSL ES 3 shader with one line more, that writes down the value
 * of a name: behind the statement it stands in (before one that leaves, or
 * whose head holds it). The compiler picks the overload of se_probe by the
 * type of the name, so nothing is typed here; what has no overload does not
 * compile. se_bits gets the bits of the value and se_kind what they are,
 * 0 where the line was never reached.
 */
public final class ValueProbe {
	/** The high nibble of se_kind; the low one counts the components. */
	public static final int FLOAT = 0, INT = 1, UINT = 2, BOOL = 3;

	/** text is the shader to build; expression is what it writes down. */
	public record Probe(@NonNull String text, @NonNull String expression) {
	}

	private static final Pattern WORD = Pattern.compile("[A-Za-z_]\\w*");
	// Words that are no value of their own.
	private static final Set<String> NO_VALUE = Set.of("if", "else", "for",
			"while", "do", "switch", "case", "default", "return", "break",
			"continue", "discard", "const", "uniform", "in", "out", "inout",
			"layout", "precision", "highp", "mediump", "lowp", "flat",
			"smooth", "centroid", "struct", "void", "float", "int", "uint",
			"bool", "vec2", "vec3", "vec4", "ivec2", "ivec3", "ivec4",
			"uvec2", "uvec3", "uvec4", "bvec2", "bvec3", "bvec4", "mat2",
			"mat3", "mat4", "true", "false");
	private static final Pattern LEAVES =
			Pattern.compile("(return|break|continue|discard)\\b");
	private static final Pattern DECLARES = Pattern.compile(
			"(?:(?:const|lowp|mediump|highp)\\s+)*[A-Za-z_]\\w*" +
					"(?:\\s*\\[[^\\]]*\\])?\\s+[A-Za-z_]");
	private static final Pattern OUT = Pattern.compile(
			"(?:\\blayout\\s*\\([^)]*\\)\\s*)?\\bout\\b");
	private static final Pattern FRAG_COORD =
			Pattern.compile("\\bgl_FragCoord\\b");

	private ValueProbe() {
	}

	/**
	 * The probe of the name at offset of text, or null where none can be
	 * asked: no name of a value there, a place that is not compiled, or a
	 * shader before GLSL ES 3.
	 */
	@Nullable
	public static Probe of(@NonNull String text, int offset, boolean vertex) {
		var lines = SourceText.lines(text);
		var scan = PreprocessorScan.scan(lines, null);
		if (CompiledSource.version(scan) < 300) {
			return null;
		}
		String code = blank(text, scan.code());
		var name = nameAt(code, offset);
		if (name == null) {
			return null;
		}
		var main = bodyOf(code, "main");
		if (main == null) {
			return null;
		}
		var inserts = new ArrayList<Insert>();
		String probe = "se_probe(" + name.expression + ");";
		if (!place(code, name, probe, main, inserts)) {
			return null;
		}
		inserts.add(new Insert(main[0] + 1,
				" se_bits = uvec4(0u); se_kind = 0u;"));
		inserts.add(new Insert(afterDirectives(text, code),
				declarations(vertex)));
		var edits = new StringBuilder(text);
		if (!vertex) {
			demoteOuts(code, edits);
			var coord = FRAG_COORD.matcher(code);
			while (coord.find()) {
				inserts.add(new Insert(coord.start(), "("));
				inserts.add(new Insert(coord.end(), " + se_pixel)"));
			}
		}
		// From the end, so the places before stay what they were.
		Collections.sort(inserts, (a, b) -> Integer.compare(b.at, a.at));
		for (var insert : inserts) {
			edits.insert(insert.at, insert.text);
		}
		return new Probe(edits.toString(), name.expression);
	}

	private record Insert(int at, String text) {
	}

	private record Name(int start, int end, String word, String expression) {
	}

	// text with its comments, directives and lines no compiler sees as
	// spaces, at the same places.
	private static String blank(String text, List<String> scanned) {
		BitSet off = ShaderTree.read(text).offLines();
		var code = new StringBuilder(text.length());
		var lines = text.split("\n", -1);
		boolean directive = false;
		for (int i = 0; i < lines.length; ++i) {
			String line = i < scanned.size() ? scanned.get(i) : "";
			directive = directive || line.trim().startsWith("#");
			int length = lines[i].length();
			if (directive || off.get(i)) {
				line = "";
			}
			for (int k = 0; k < length; ++k) {
				code.append(k < line.length() ? line.charAt(k) : ' ');
			}
			directive = directive && lines[i].endsWith("\\");
			if (i + 1 < lines.length) {
				code.append('\n');
			}
		}
		return code.toString();
	}

	@Nullable
	private static Name nameAt(String code, int offset) {
		var word = WORD.matcher(code);
		while (word.find() && word.start() <= offset) {
			if (offset <= word.end()) {
				if (NO_VALUE.contains(word.group()) ||
						next(code, word.end()) == '(') {
					return null;
				}
				int start = chainStart(code, word.start());
				if (start < 0) {
					return null;
				}
				return new Name(word.start(), word.end(), word.group(),
						code.substring(start, word.end()).replaceAll("\\s", ""));
			}
		}
		return null;
	}

	// Where the chain of members ending at the word at start begins, or -1
	// behind a call or an index.
	private static int chainStart(String code, int start) {
		while (true) {
			int dot = previous(code, start);
			if (dot < 0 || code.charAt(dot) != '.') {
				return start;
			}
			int end = previous(code, dot) + 1;
			int at = end;
			while (at > 0 && isWord(code.charAt(at - 1))) {
				--at;
			}
			if (at == end || Character.isDigit(code.charAt(at))) {
				return -1;
			}
			start = at;
		}
	}

	private static boolean isWord(char c) {
		return c == '_' || Character.isLetterOrDigit(c);
	}

	private static int previous(String code, int at) {
		int i = at - 1;
		while (i >= 0 && Character.isWhitespace(code.charAt(i))) {
			--i;
		}
		return i;
	}

	private static char next(String code, int at) {
		at = skip(code, at);
		return at < code.length() ? code.charAt(at) : 0;
	}

	private static int skip(String code, int at) {
		while (at < code.length() && Character.isWhitespace(code.charAt(at))) {
			++at;
		}
		return at;
	}

	// Behind the bracket that closes the one at at, or -1.
	private static int close(String code, int at) {
		int depth = 0;
		for (int i = at; i < code.length(); ++i) {
			char c = code.charAt(i);
			if (c == '(' || c == '{' || c == '[') {
				++depth;
			} else if ((c == ')' || c == '}' || c == ']') && --depth == 0) {
				return i + 1;
			}
		}
		return -1;
	}

	private record Function(int head, int body, int end) {
	}

	private static List<Function> functions(String code) {
		var found = new ArrayList<Function>();
		int head = 0;
		for (int i = 0; i < code.length(); ++i) {
			char c = code.charAt(i);
			if (c == ';' || c == '}') {
				head = i + 1;
			} else if (c == '(') {
				int after = close(code, i);
				if (after < 0) {
					break;
				}
				i = after - 1;
			} else if (c == '{') {
				int end = close(code, i);
				if (end < 0) {
					break;
				}
				int before = previous(code, i);
				if (before >= 0 && code.charAt(before) == ')') {
					found.add(new Function(head, i, end));
					head = end;
				}
				i = end - 1;
			}
		}
		return found;
	}

	// The brace of the body of the function and behind its closing one.
	@Nullable
	private static int[] bodyOf(String code, String name) {
		var head = Pattern.compile("\\bvoid\\s+" + name + "\\s*\\(");
		for (var function : functions(code)) {
			if (head.matcher(code.substring(function.head, function.body))
					.find()) {
				return new int[]{function.body, function.end};
			}
		}
		return null;
	}

	private static boolean place(String code, Name name, String probe,
			int[] main, List<Insert> inserts) {
		for (var function : functions(code)) {
			if (name.start >= function.head && name.start < function.body) {
				// A parameter: it has its value where the body begins.
				inserts.add(new Insert(function.body + 1, " " + probe));
				return true;
			}
			if (name.start > function.body && name.start < function.end) {
				return inBlock(code, function.body, name, probe, inserts);
			}
		}
		// Of the whole shader: as it stands at the end.
		inserts.add(new Insert(main[1] - 1, probe + " "));
		return true;
	}

	// The block whose brace is at open holds the name.
	private static boolean inBlock(String code, int open, Name name,
			String probe, List<Insert> inserts) {
		int at = skip(code, open + 1);
		while (at < code.length() && code.charAt(at) != '}') {
			int end = statement(code, at);
			if (end < 0) {
				return false;
			}
			if (name.start < end) {
				return inStatement(code, at, end, name, probe, inserts);
			}
			at = skip(code, end);
		}
		return false;
	}

	private static String wordAt(String code, int at) {
		var word = WORD.matcher(code);
		return word.find(at) && word.start() == at ? word.group() : "";
	}

	// Behind the statement that starts at at, or -1.
	private static int statement(String code, int at) {
		at = skip(code, at);
		if (at >= code.length()) {
			return -1;
		}
		if (code.charAt(at) == '{') {
			return close(code, at);
		}
		String word = wordAt(code, at);
		if (word.equals("if") || word.equals("for") || word.equals("while") ||
				word.equals("switch")) {
			int head = code.indexOf('(', at);
			int after = head < 0 ? -1 : close(code, head);
			int end = after < 0 ? -1 : statement(code, after);
			if (end >= 0 && word.equals("if")) {
				int other = skip(code, end);
				if (wordAt(code, other).equals("else")) {
					return statement(code, other + 4);
				}
			}
			return end;
		}
		if (word.equals("do")) {
			int end = statement(code, at + 2);
			int semicolon = end < 0 ? -1 : code.indexOf(';', end);
			return semicolon < 0 ? -1 : semicolon + 1;
		}
		boolean label = word.equals("case") || word.equals("default");
		for (int i = at; i < code.length(); ++i) {
			char c = code.charAt(i);
			if (c == '(' || c == '{' || c == '[') {
				int after = close(code, i);
				if (after < 0) {
					return -1;
				}
				i = after - 1;
			} else if (c == (label ? ':' : ';')) {
				return i + 1;
			} else if (c == '}') {
				return -1;
			}
		}
		return -1;
	}

	private static boolean inStatement(String code, int at, int end,
			Name name, String probe, List<Insert> inserts) {
		if (code.charAt(at) == '{') {
			return inBlock(code, at, name, probe, inserts);
		}
		String word = wordAt(code, at);
		if (word.equals("case") || word.equals("default")) {
			return false;
		}
		if (word.equals("do")) {
			int body = skip(code, at + 2);
			int after = statement(code, body);
			return name.start < after
					? inStatement(code, body, after, name, probe, inserts)
					: wrap(inserts, at, end, probe + " ", "");
		}
		if (word.equals("if") || word.equals("for") || word.equals("while") ||
				word.equals("switch")) {
			int head = code.indexOf('(', at);
			int body = skip(code, close(code, head));
			if (name.start < body) {
				// A name the head of a for declares is there in its body.
				boolean declared = word.equals("for") && Pattern.compile(
						"\\(\\s*(?:(?:const|highp|mediump|lowp)\\s+)*" +
								"[A-Za-z_]\\w*\\s+" + name.word + "\\b")
						.matcher(code.substring(head, body)).find();
				return declared
						? wrap(inserts, body, statement(code, body),
								probe + " ", "")
						: wrap(inserts, at, end, probe + " ", "");
			}
			int first = statement(code, body);
			if (name.start < first) {
				return inStatement(code, body, first, name, probe, inserts);
			}
			int other = skip(code, skip(code, first) + 4);
			return inStatement(code, other, end, name, probe, inserts);
		}
		if (LEAVES.matcher(word).matches()) {
			return wrap(inserts, at, end, probe + " ", "");
		}
		if (DECLARES.matcher(code.substring(at, end)).lookingAt()) {
			inserts.add(new Insert(end, " " + probe));
			return true;
		}
		return wrap(inserts, at, end, "", " " + probe);
	}

	// Braces round the statement, so that the line stays where it was.
	private static boolean wrap(List<Insert> inserts, int at, int end,
			String before, String behind) {
		if (end < 0) {
			return false;
		}
		inserts.add(new Insert(at, "{ " + before));
		inserts.add(new Insert(end, behind + " }"));
		return true;
	}

	// Behind #version and the #extension lines, which come first.
	private static int afterDirectives(String text, String code) {
		int at = 0;
		for (int start = 0; start < text.length(); ) {
			int end = text.indexOf('\n', start);
			end = end < 0 ? text.length() : end + 1;
			String line = text.substring(start, end).trim();
			if (line.startsWith("#version") || line.startsWith("#extension")) {
				at = end;
			}
			start = end;
		}
		return at;
	}

	// The fragment shader has se_bits alone to write: its own out
	// variables become plain ones.
	private static void demoteOuts(String code, StringBuilder edits) {
		Matcher out = OUT.matcher(code);
		while (out.find()) {
			int before = previous(code, out.start());
			if ((before < 0 || code.charAt(before) == ';' ||
					code.charAt(before) == '}') && depth(code, out.start()) == 0) {
				for (int i = out.start(); i < out.end(); ++i) {
					if (edits.charAt(i) != '\n') {
						edits.setCharAt(i, ' ');
					}
				}
			}
		}
	}

	private static int depth(String code, int at) {
		int depth = 0;
		for (int i = 0; i < at; ++i) {
			char c = code.charAt(i);
			if (c == '(' || c == '{') {
				++depth;
			} else if (c == ')' || c == '}') {
				--depth;
			}
		}
		return depth;
	}

	private static String declarations(boolean vertex) {
		var made = new StringBuilder();
		made.append(vertex
				? "flat out highp uvec4 se_bits; flat out highp uint se_kind;"
				: "layout(location = 0) out highp uvec4 se_bits; " +
						"layout(location = 1) out highp uint se_kind; " +
						"uniform highp vec4 se_pixel;");
		String[][] types = {
				{"float", "vec2", "vec3", "vec4"},
				{"int", "ivec2", "ivec3", "ivec4"},
				{"uint", "uvec2", "uvec3", "uvec4"},
				{"bool", "bvec2", "bvec3", "bvec4"}};
		for (int kind = 0; kind < types.length; ++kind) {
			for (int size = 1; size <= 4; ++size) {
				String value = kind == FLOAT ? "floatBitsToUint(v)"
						: size == 1 ? "uint(v)" : "uvec" + size + "(v)";
				String bits = size == 4 ? value : "uvec4(" + value +
						", 0u, 0u, 0u".substring(0, (4 - size) * 4) + ")";
				// A bool has no precision.
				made.append(kind == BOOL ? " void se_probe("
								: " void se_probe(highp ")
						.append(types[kind][size - 1])
						.append(" v) { se_bits = ").append(bits)
						.append("; se_kind = ").append(kind * 16 + size)
						.append("u; }");
			}
		}
		// One line: the lines of the text keep their numbers but one.
		return made.append('\n').toString();
	}
}
