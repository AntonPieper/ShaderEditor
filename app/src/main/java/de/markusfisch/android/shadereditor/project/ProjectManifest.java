package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The optional {@code shader-project.json} in a project root. libraries says
 * where a folder in {@code lib/} came from, which no build asks; problem is
 * the first of them this version does not understand, or null.
 */
public record ProjectManifest(int projectVersion, ProjectPath entry,
		Map<String, String> libraries, ProjectDiagnostic problem) {
	public static final ProjectPath FILE = ProjectPath.parse(
			"shader-project.json").value();
	/** The file that runs when nothing else was chosen. */
	public static final ProjectPath MAIN = ProjectPath.parse("main.frag")
			.value();
	/** Why a file has no project folder. */
	static final String NONE = "This file is in no project: a " + MAIN +
			" or " + FILE + " in a folder makes it one";
	/** What a missing manifest means, permanently. */
	public static final ProjectManifest DEFAULT = new ProjectManifest(
			1, MAIN, Map.of(), null);

	static final String VERSION_KEY = "projectVersion";
	static final String ENTRY_KEY = "entry";
	static final String LIBRARIES_KEY = "libraries";
	// A published library's id and version, or the folder of one's own.
	private static final Pattern SOURCE = Pattern.compile(
			"[^/@\\s]+/[^/@\\s]+@[1-9][0-9]*|\\.\\./[^\\\\\\p{Cntrl}\"]+");

	public static ProjectParseResult<ProjectManifest> parse(String text) {
		Map<String, Member> fields;
		try {
			fields = new Reader(text).readManifest().members;
		} catch (SyntaxException e) {
			return ProjectParseResult.error(e.said, FILE, e.line);
		}

		ProjectPath entry = DEFAULT.entry;
		Map<String, String> libraries = new LinkedHashMap<>();
		ProjectDiagnostic problem = null;
		for (Map.Entry<String, Member> field : fields.entrySet()) {
			Value value = field.getValue().value;
			switch (field.getKey()) {
				case VERSION_KEY:
					if (value.type != Type.NUMBER || !"1".equals(value.text)) {
						return ProjectParseResult.error(Said.of(
								Said.Kind.MANIFEST_VERSION, value.display()),
								FILE, value.line);
					}
					break;
				case ENTRY_KEY:
					if (value.type != Type.STRING) {
						return ProjectParseResult.error(Said.of(
								Said.Kind.MANIFEST_ENTRY, value.display()),
								FILE, value.line);
					}
					ProjectParseResult<ProjectPath> path =
							ProjectPath.parse(value.text);
					if (!path.isSuccess()) {
						return ProjectParseResult.error(Said.of(
								Said.Kind.MANIFEST_ENTRY_PATH,
								path.diagnostic().said()), FILE, value.line);
					}
					entry = path.value();
					break;
				case LIBRARIES_KEY:
					if (value.type != Type.OBJECT) {
						return ProjectParseResult.error(Said.of(
								Said.Kind.MANIFEST_LIBRARIES, value.display()),
								FILE, value.line);
					}
					Set<String> folded = new HashSet<>();
					for (Map.Entry<String, Member> library :
							value.members.entrySet()) {
						String key = library.getKey();
						String folder = folderName(key);
						Value source = library.getValue().value;
						int line = library.getValue().keyLine;
						Said why = null;
						if (folder == null) {
							why = Said.of(Said.Kind.MANIFEST_FOLDER, key);
						} else if (!folded.add(
								folder.toLowerCase(Locale.ROOT))) {
							why = Said.of(Said.Kind.MANIFEST_LIBRARY_TWICE, key);
						} else if (source.type != Type.STRING ||
								!SOURCE.matcher(source.text).matches()) {
							why = Said.of(Said.Kind.MANIFEST_LIBRARY, key);
							line = source.line;
						} else {
							libraries.put(folder, source.text);
						}
						if (why != null && problem == null) {
							problem = new ProjectDiagnostic(ProjectDiagnostic
									.Severity.WARNING, why, FILE, line);
						}
					}
					break;
				default:
					return ProjectParseResult.error(Said.of(
							Said.Kind.MANIFEST_KEY, field.getKey()),
							FILE, value.line);
			}
		}
		return ProjectParseResult.success(new ProjectManifest(1, entry,
				Collections.unmodifiableMap(libraries), problem));
	}

	/**
	 * What the text says of each folder in lib/, also what is no source: that
	 * as it stands there.
	 */
	static Map<String, String> entries(String text) {
		Map<String, String> entries = new LinkedHashMap<>();
		try {
			Member libraries = new Reader(text).readManifest().members.get(
					LIBRARIES_KEY);
			for (Map.Entry<String, Member> one : (libraries != null &&
					libraries.value.type == Type.OBJECT
					? libraries.value.members
					: Map.<String, Member>of()).entrySet()) {
				Value value = one.getValue().value;
				// As written: two forms of a letter are two lines, as two
				// cases are, and both are seen.
				entries.put(one.getKey(), value.type == Type.STRING
						? value.text
						: text.substring(value.start, value.end));
			}
		} catch (SyntaxException e) {
			// It says nothing.
		}
		return entries;
	}

	/** Whether value is the id and the version of a published library. */
	static boolean isPublished(String value) {
		return SOURCE.matcher(value).matches() && !value.startsWith("../");
	}

	/** Whether both are one name to a storage that keeps no case. */
	static boolean isSame(String name, String other) {
		return nfc(name).toLowerCase(Locale.ROOT).equals(
				nfc(other).toLowerCase(Locale.ROOT));
	}

	/** Whether text has key more than once, but for its case or its form. */
	static boolean isTwice(String text, String key) {
		int found = 0;
		try {
			Member libraries = new Reader(text).readManifest().members.get(
					LIBRARIES_KEY);
			for (String one : libraries != null &&
					libraries.value.type == Type.OBJECT
					? libraries.value.members.keySet() : Set.<String>of()) {
				found += isSame(one, key) ? 1 : 0;
			}
		} catch (SyntaxException e) {
			// It says nothing.
		}
		return found > 1;
	}

	/** What goes in place of the characters from start to end. */
	public record Edit(int start, int end, String text) {
	}

	/**
	 * The change to the manifest text that gives the library key the name
	 * newKey and leaves all else as it is; null where there is none, or
	 * newKey is no name.
	 */
	public static Edit rename(String text, String key, String newKey) {
		Value root;
		try {
			root = new Reader(text).readManifest();
		} catch (SyntaxException e) {
			return null;
		}
		Member libraries = root.members.get(LIBRARIES_KEY);
		if (libraries == null || libraries.value.type != Type.OBJECT ||
				folderName(newKey) == null) {
			return null;
		}
		Edit edit = null;
		for (Map.Entry<String, Member> member :
				libraries.value.members.entrySet()) {
			String name = nfc(member.getKey());
			if (name.equals(nfc(key))) {
				edit = new Edit(member.getValue().keyStart,
						member.getValue().keyEnd, "\"" + newKey + "\"");
			} else if (isSame(name, newKey)) {
				return null;
			}
		}
		return edit;
	}

	/**
	 * The manifest text with the library key, from source, and all else as
	 * it is; an entry of that name, of whatever case, is replaced. A text
	 * that is no JSON object stays.
	 */
	static String add(String text, String key, String source) {
		Value root;
		try {
			root = new Reader(text).readManifest();
		} catch (SyntaxException e) {
			return text;
		}
		Member libraries = root.members.get(LIBRARIES_KEY);
		Value into = libraries != null ? libraries.value : root;
		String member = quoted(key) + ": " + quoted(source);
		if (libraries == null) {
			member = "\"" + LIBRARIES_KEY + "\": {" + member + "}";
		} else if (into.type != Type.OBJECT) {
			return text;
		}
		if (libraries != null) {
			for (Map.Entry<String, Member> one : into.members.entrySet()) {
				if (isSame(one.getKey(), key)) {
					return text.substring(0, one.getValue().keyStart) +
							member +
							text.substring(one.getValue().value.end);
				}
			}
		}
		if (into.members.isEmpty()) {
			return text.substring(0, into.start + 1) + member +
					text.substring(into.start + 1);
		}
		// After the last, spaced as that one is.
		Member last = null;
		for (Member one : into.members.values()) {
			last = one;
		}
		int space = last.keyStart;
		while (" \t\n\r".indexOf(text.charAt(space - 1)) > -1) {
			--space;
		}
		return text.substring(0, last.value.end) + "," +
				(space < last.keyStart
						? text.substring(space, last.keyStart) : " ") +
				member + text.substring(last.value.end);
	}

	static String quoted(String text) {
		return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}

	/**
	 * The manifest text of a copy: without the paths to libraries of one's
	 * own, all else as it is. A text that is no JSON object stays.
	 */
	static String sent(String text) {
		return without(text, null);
	}

	/** text without the line of library name; null: see {@link #sent}. */
	static String without(String text, String name) {
		Value root;
		try {
			root = new Reader(text).readManifest();
		} catch (SyntaxException e) {
			return text;
		}
		Member libraries = root.members.get(LIBRARIES_KEY);
		if (libraries == null || libraries.value.type != Type.OBJECT) {
			return text;
		}
		List<Member> members = new ArrayList<>(
				libraries.value.members.values());
		List<String> names = new ArrayList<>(
				libraries.value.members.keySet());
		StringBuilder copy = new StringBuilder(text);
		// From the last on, so that what stands before is where it was.
		boolean kept = false;
		for (int i = members.size(); i-- > 0; ) {
			Value value = members.get(i).value;
			if (name != null ? !isSame(names.get(i), name)
					: value.type != Type.STRING ||
							!value.text.startsWith("../")) {
				kept = true;
				continue;
			}
			// With the comma to its neighbour that stays.
			copy.delete(kept ? members.get(i).keyStart : i > 0
							? members.get(i - 1).value.end
							: libraries.value.start + 1,
					kept ? members.get(i + 1).keyStart : value.end);
		}
		return copy.toString();
	}

	/**
	 * The change that makes a manifest whose entry is from name to; both are
	 * names in its folder. Null where it is not such a one.
	 */
	public static Edit retarget(String text, String from, String to) {
		ProjectParseResult<ProjectManifest> read = parse(text);
		if (!read.isSuccess() ||
				!read.value().entry.toString().equals(nfc(from))) {
			return null;
		}
		Value root;
		try {
			root = new Reader(text).readManifest();
		} catch (SyntaxException e) {
			return null;
		}
		Member entry = root.members.get(ENTRY_KEY);
		if (entry != null) {
			return new Edit(entry.value.start, entry.value.end,
					"\"" + to + "\"");
		}
		if (root.members.isEmpty()) {
			return new Edit(root.start + 1, root.start + 1,
					"\"" + ENTRY_KEY + "\": \"" + to + "\"");
		}
		// Before the first, as that one stands.
		int first = root.members.values().iterator().next().keyStart;
		int space = first;
		while (" \t\n\r".indexOf(text.charAt(space - 1)) > -1) {
			--space;
		}
		return new Edit(first, first,
				"\"" + ENTRY_KEY + "\": \"" + to + "\"," +
						(space < first
								? text.substring(space, first)
								: " "));
	}

	/**
	 * The manifest that may name from as its entry, when it becomes to, or
	 * null: the one beside it.
	 */
	public static ProjectPath ofEntry(ProjectPath from, ProjectPath to) {
		ProjectPath manifest = beside(from);
		return from.getFolder().equals(to.getFolder()) &&
				!from.equals(manifest) ? manifest : null;
	}

	/**
	 * The manifest that has a key for the folder from, when it becomes to,
	 * or null: that of the project whose lib/ holds both.
	 */
	public static ProjectPath ofLibrary(ProjectPath from, ProjectPath to) {
		String lib = from.getFolder();
		return lib.equals(to.getFolder()) &&
				(lib.equals("lib") || lib.endsWith("/lib"))
				? beside(ProjectPath.of(lib))
				: null;
	}

	private static String nfc(String text) {
		return Normalizer.normalize(text, Normalizer.Form.NFC);
	}

	// The folder of lib/ that key names, or null.
	static String folderName(String key) {
		ProjectParseResult<ProjectPath> path = ProjectPath.parse(key);
		String name = nfc(key);
		return path.isSuccess() && path.value().toString().equals(name) &&
				name.indexOf('/') < 0 && name.indexOf('>') < 0 &&
				!ProjectPath.isHidden(name) ? name : null;
	}

	/**
	 * The main shader of folder, "" for the root, by the rule of SPEC 1:
	 * entry, which a valid manifest in it names, else its main.frag, of
	 * those that are there; or null.
	 */
	public static ProjectPath mainShader(String folder, ProjectPath entry,
			There there) {
		ProjectPath main = folder.isEmpty() ? MAIN
				: ProjectPath.of(folder + "/" + MAIN);
		return entry != null && !entry.equals(main) && there.at(entry) ? entry
				: there.at(main) ? main : null;
	}

	/** The manifest of the folder that marker marks. */
	static ProjectPath beside(ProjectPath marker) {
		String folder = marker.getFolder();
		return folder.isEmpty() ? FILE : ProjectPath.of(folder + "/" + FILE);
	}

	/**
	 * What stands at manifest in a copy of what entry reads, so that its
	 * folder is a project there too: the marker may be or name a file that
	 * is not in the copy.
	 */
	static byte[] standIn(ProjectPath manifest, ProjectPath entry) {
		// Only the root's entry is checked; a path holds no quote.
		return (manifest.equals(FILE) ? "{\"entry\": \"" + entry + "\"}\n"
				: "{}\n").getBytes(StandardCharsets.UTF_8);
	}

	/** Whether a file is at path, as the one who searches knows it. */
	public interface There {
		boolean at(ProjectPath path);
	}

	/**
	 * The file that marks the project folder of file (SPEC 1): the nearest
	 * one upwards that is there, or null. noProject: why the root is none,
	 * or null.
	 */
	static ProjectPath marker(ProjectPath file, String noProject,
			There there) {
		ProjectPath at = file;
		while (!at.getFolder().isEmpty() || noProject == null) {
			ProjectPath manifest = beside(at);
			if (there.at(manifest)) {
				return manifest;
			}
			ProjectPath main = ProjectPath.resolve(manifest,
					MAIN.toString()).value();
			if (there.at(main)) {
				return main;
			}
			if (at.getFolder().isEmpty()) {
				break;
			}
			at = ProjectPath.of(at.getFolder());
		}
		return null;
	}

	/** Where #include &lt;path&gt; looks in the folder marker marks. */
	static ProjectPath library(ProjectPath marker, ProjectPath path) {
		String folder = marker.getFolder();
		return ProjectPath.of((folder.isEmpty() ? "" : folder + "/") +
				"lib/" + path);
	}

	private enum Type {
		STRING,
		NUMBER,
		LITERAL,
		OBJECT
	}

	/**
	 * {@code text} is the decoded string, or the raw token otherwise; start
	 * and end say where it stands, members what an object holds.
	 */
	private record Value(Type type, String text, int line, int start, int end,
			Map<String, Member> members) {
		private String display() {
			return type == Type.STRING ? "\"" + text + "\"" : text;
		}
	}

	private record Member(int keyStart, int keyEnd, int keyLine, Value value) {
	}

	private static final class SyntaxException extends Exception {
		private final transient Said said;
		private final int line;

		private SyntaxException(Said said, int line) {
			super(said.english());
			this.said = said;
			this.line = line;
		}
	}

	/**
	 * Strict reader for a JSON object whose values are strings, numbers or
	 * literals, and libraries an object of any values. Anything else is
	 * rejected.
	 */
	private static final class Reader {
		private final String text;
		private int pos;

		private Reader(String text) {
			this.text = text;
			pos = !text.isEmpty() && text.charAt(0) == 0xFEFF ? 1 : 0;
		}

		private Value readManifest() throws SyntaxException {
			Value object = readObject(true);
			skipWhitespace();
			if (pos < text.length()) {
				throw error(Said.Kind.MANIFEST_AFTER);
			}
			return object;
		}

		private Value readObject(boolean root) throws SyntaxException {
			Map<String, Member> fields = new LinkedHashMap<>();
			skipWhitespace();
			int start = pos;
			int line = line();
			expect('{', Said.Kind.MANIFEST_NOT_OBJECT);
			if (!consume('}')) {
				do {
					skipWhitespace();
					int keyStart = pos;
					int keyLine = line();
					String key = readString();
					int keyEnd = pos;
					if (fields.containsKey(key)) {
						throw new SyntaxException(Said.of(
								Said.Kind.MANIFEST_KEY_TWICE, key), keyLine);
					}
					expect(':', Said.Kind.MANIFEST_COLON);
					skipWhitespace();
					Value value = !root || LIBRARIES_KEY.equals(key)
							? readAny() : readValue();
					fields.put(key,
							new Member(keyStart, keyEnd, keyLine, value));
				} while (consume(','));
				expect('}', Said.Kind.MANIFEST_COMMA);
			}
			return new Value(Type.OBJECT, "{", line, start, pos, fields);
		}

		// Objects and lists within one another; guards the stack.
		private int depth;

		private Value readAny() throws SyntaxException {
			skipWhitespace();
			if (peek() != '{' && peek() != '[') {
				return readValue();
			}
			if (++depth > 32) {
				throw error(Said.Kind.MANIFEST_NESTED);
			}
			Value value;
			if (peek() == '{') {
				value = readObject(false);
			} else {
				int line = line();
				int start = pos++;
				if (!consume(']')) {
					do {
						readAny();
					} while (consume(','));
					expect(']', Said.Kind.MANIFEST_LIST_COMMA);
				}
				// Nothing this app reads is a list.
				value = new Value(Type.LITERAL, "[…]", line, start, pos,
						null);
			}
			--depth;
			return value;
		}

		private Value readValue() throws SyntaxException {
			skipWhitespace();
			int line = line();
			int start = pos;
			if (peek() == '"') {
				String string = readString();
				return new Value(Type.STRING, string, line, start, pos, null);
			}
			while (pos < text.length() && "+-.0123456789Eabcdeflnrstu"
					.indexOf(text.charAt(pos)) > -1) {
				++pos;
			}
			String token = text.substring(start, pos);
			if (token.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")) {
				return new Value(Type.NUMBER, token, line, start, pos, null);
			} else if (token.matches("true|false|null")) {
				return new Value(Type.LITERAL, token, line, start, pos, null);
			}
			throw errorHere(Said.Kind.MANIFEST_VALUE);
		}

		private String readString() throws SyntaxException {
			expect('"', Said.Kind.MANIFEST_QUOTED);
			StringBuilder sb = new StringBuilder();
			while (true) {
				if (pos >= text.length()) {
					throw error(Said.Kind.MANIFEST_OPEN_STRING);
				}
				char c = text.charAt(pos++);
				if (c == '"') {
					return sb.toString();
				} else if (c < 0x20) {
					--pos;
					throw error(Said.Kind.MANIFEST_CONTROL);
				} else if (c != '\\') {
					sb.append(c);
					continue;
				}
				char escape = pos < text.length() ? text.charAt(pos++) : 0;
				int simple = "\"\\/bfnrt".indexOf(escape);
				if (simple > -1) {
					sb.append("\"\\/\b\f\n\r\t".charAt(simple));
				} else if (escape == 'u' && pos + 4 <= text.length() &&
						text.substring(pos, pos + 4).matches("[0-9a-fA-F]{4}")) {
					sb.append((char) Integer.parseInt(
							text.substring(pos, pos + 4), 16));
					pos += 4;
				} else {
					throw error(Said.Kind.MANIFEST_ESCAPE);
				}
			}
		}

		private void expect(char c, Said.Kind missing)
				throws SyntaxException {
			if (!consume(c)) {
				throw errorHere(missing);
			}
		}

		private boolean consume(char c) {
			skipWhitespace();
			if (peek() == c) {
				++pos;
				return true;
			}
			return false;
		}

		private char peek() {
			return pos < text.length() ? text.charAt(pos) : 0;
		}

		private void skipWhitespace() {
			while (pos < text.length() && " \t\n\r".indexOf(text.charAt(pos)) > -1) {
				++pos;
			}
		}

		// Counted on from the last place asked for, which pos never goes
		// back behind.
		private int counted;
		private int lines = 1;

		private int line() {
			for (; counted < pos; ++counted) {
				char c = text.charAt(counted);
				if (c == '\n' || (c == '\r' && (counted + 1 >= text.length() ||
						text.charAt(counted + 1) != '\n'))) {
					++lines;
				}
			}
			return lines;
		}

		// Of what should stand at pos: at the end of a text that began,
		// nothing does.
		private SyntaxException errorHere(Said.Kind kind) {
			return error(pos >= text.length() &&
					kind != Said.Kind.MANIFEST_NOT_OBJECT
					? Said.Kind.MANIFEST_END : kind);
		}

		private SyntaxException error(Said.Kind kind) {
			return new SyntaxException(Said.of(kind), line());
		}
	}
}
