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
 * where a folder in {@code lib/} came from, which no build asks.
 */
public record ProjectManifest(int projectVersion, ProjectPath entry,
		Map<String, String> libraries) {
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
			1, MAIN, Map.of());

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
			return ProjectParseResult.error(e.getMessage(), FILE, e.line);
		}

		ProjectPath entry = DEFAULT.entry;
		Map<String, String> libraries = new LinkedHashMap<>();
		for (Map.Entry<String, Member> field : fields.entrySet()) {
			Value value = field.getValue().value;
			switch (field.getKey()) {
				case VERSION_KEY:
					if (value.type != Type.NUMBER || !"1".equals(value.text)) {
						return ProjectParseResult.error(
								"Unsupported projectVersion " + value.display() +
										", this app reads version 1",
								FILE, value.line);
					}
					break;
				case ENTRY_KEY:
					if (value.type != Type.STRING) {
						return ProjectParseResult.error(
								"\"entry\" must be a string, found " +
										value.display(),
								FILE, value.line);
					}
					ProjectParseResult<ProjectPath> path =
							ProjectPath.parse(value.text);
					if (!path.isSuccess()) {
						return ProjectParseResult.error(
								"Invalid entry: " + path.diagnostic().message(),
								FILE, value.line);
					}
					entry = path.value();
					break;
				case LIBRARIES_KEY:
					if (value.type != Type.OBJECT) {
						return ProjectParseResult.error(
								"\"libraries\" must be an object, found " +
										value.display(),
								FILE, value.line);
					}
					Set<String> folded = new HashSet<>();
					for (Map.Entry<String, Member> library :
							value.members.entrySet()) {
						String key = library.getKey();
						String folder = folderName(key);
						if (folder == null) {
							return ProjectParseResult.error("\"" + key +
									"\" is not the name of a folder in lib/",
									FILE, library.getValue().keyLine);
						}
						if (!folded.add(folder.toLowerCase(Locale.ROOT))) {
							return ProjectParseResult.error(
									"Duplicate library \"" + key + "\"",
									FILE, library.getValue().keyLine);
						}
						Value source = library.getValue().value;
						if (source.type != Type.STRING ||
								!SOURCE.matcher(source.text).matches()) {
							return ProjectParseResult.error("Library \"" +
									key + "\": name it author/name@version " +
									"or by a path that begins with ../",
									FILE, source.line);
						}
						libraries.put(folder, source.text);
					}
					break;
				default:
					return ProjectParseResult.error(
							"Unknown key \"" + field.getKey() + "\"",
							FILE, value.line);
			}
		}
		return ProjectParseResult.success(new ProjectManifest(1, entry,
				Collections.unmodifiableMap(libraries)));
	}

	/** What goes in place of the characters from start to end. */
	public record Edit(int start, int end, String text) {
	}

	/**
	 * The one change to the manifest text, null where there is no file, that
	 * gives the library key the name newKey and the source value, or keeps
	 * the source for a null value; it adds a library that is not there and
	 * drops one for a null newKey. All else stays as it is. Null where there
	 * is nothing to do, or text or what would come of it is no manifest.
	 */
	public static Edit edit(String text, String key, String newKey,
			String value) {
		if (newKey != null && !plain(newKey) ||
				value != null && !plain(value)) {
			return null;
		}
		String old = text != null ? text : "{}";
		Value root;
		try {
			root = new Reader(old).readManifest();
		} catch (SyntaxException e) {
			return null;
		}
		Member libraries = root.members.get(LIBRARIES_KEY);
		if (libraries != null && libraries.value.type != Type.OBJECT) {
			return null;
		}
		List<Member> members = new ArrayList<>();
		int found = -1;
		if (libraries != null) {
			for (Map.Entry<String, Member> member :
					libraries.value.members.entrySet()) {
				if (nfc(member.getKey()).equals(nfc(key))) {
					found = members.size();
				}
				members.add(member.getValue());
			}
		}
		Edit edit;
		if (found > -1) {
			Member member = members.get(found);
			if (newKey != null) {
				edit = new Edit(member.keyStart, member.value.end,
						(newKey.equals(key)
								? old.substring(member.keyStart, member.keyEnd)
								: quote(newKey)) +
								old.substring(member.keyEnd,
										member.value.start) +
								(value != null ? quote(value)
										: old.substring(member.value.start,
										member.value.end)));
			} else if (members.size() == 1) {
				edit = new Edit(libraries.value.start + 1,
						libraries.value.end - 1, "");
			} else if (found > 0) {
				edit = new Edit(members.get(found - 1).value.end,
						member.value.end, "");
			} else {
				edit = new Edit(member.keyStart, members.get(1).keyStart, "");
			}
		} else if (newKey == null || value == null) {
			return null;
		} else if (text == null) {
			edit = new Edit(0, 0, "{\n\t\"libraries\": {\n\t\t" + quote(newKey) +
					": " + quote(value) + "\n\t}\n}\n");
		} else {
			Value object = libraries != null ? libraries.value : root;
			String entry = quote(newKey) + ": " + quote(value);
			if (libraries == null) {
				entry = quote(LIBRARIES_KEY) + ": {" + entry + "}";
			}
			Member last = null;
			for (Member member : object.members.values()) {
				last = member;
			}
			if (last == null) {
				edit = new Edit(object.start + 1, object.end - 1, entry);
			} else {
				// Behind the last one, as that one stands.
				int space = last.keyStart;
				while (" \t\n\r".indexOf(old.charAt(space - 1)) > -1) {
					--space;
				}
				if (libraries != null) {
					entry = quote(newKey) +
							old.substring(last.keyEnd, last.value.start) +
							quote(value);
				}
				edit = new Edit(last.value.end, last.value.end, "," +
						(space < last.keyStart
								? old.substring(space, last.keyStart)
								: " ") + entry);
			}
		}
		String result = text == null ? edit.text : old.substring(0,
				edit.start) + edit.text + old.substring(edit.end);
		return parse(result).isSuccess() ? edit : null;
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

	// Needs no escape in JSON.
	private static boolean plain(String text) {
		return text.indexOf('"') < 0 && text.indexOf('\\') < 0;
	}

	private static String quote(String text) {
		return "\"" + text + "\"";
	}

	private static String nfc(String text) {
		return Normalizer.normalize(text, Normalizer.Form.NFC);
	}

	// The folder of lib/ that key names, or null.
	private static String folderName(String key) {
		ProjectParseResult<ProjectPath> path = ProjectPath.parse(key);
		String name = nfc(key);
		return path.isSuccess() && path.value().toString().equals(name) &&
				name.indexOf('/') < 0 && name.indexOf('>') < 0 &&
				!ProjectPath.isHidden(name) ? name : null;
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

	// Whether a file is at path, as the one who searches knows it.
	interface There {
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
		private final int line;

		private SyntaxException(String message, int line) {
			super(message);
			this.line = line;
		}
	}

	/**
	 * Strict reader for a JSON object whose values are strings, numbers or
	 * literals, and libraries an object of such. Anything else is rejected.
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
				throw error("Unexpected text after the JSON object");
			}
			return object;
		}

		private Value readObject(boolean root) throws SyntaxException {
			Map<String, Member> fields = new LinkedHashMap<>();
			skipWhitespace();
			int start = pos;
			int line = line();
			expect('{', "The manifest must be a JSON object");
			if (!consume('}')) {
				do {
					skipWhitespace();
					int keyStart = pos;
					int keyLine = line();
					String key = readString();
					int keyEnd = pos;
					if (fields.containsKey(key)) {
						throw new SyntaxException(
								"Duplicate key \"" + key + "\"", keyLine);
					}
					expect(':', "Expected ':' after key");
					skipWhitespace();
					Value value = root && LIBRARIES_KEY.equals(key) &&
							peek() == '{' ? readObject(false) : readValue();
					fields.put(key,
							new Member(keyStart, keyEnd, keyLine, value));
				} while (consume(','));
				expect('}', "Expected ',' or '}'");
			}
			return new Value(Type.OBJECT, "{", line, start, pos, fields);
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
			throw error("Values must be strings or numbers");
		}

		private String readString() throws SyntaxException {
			expect('"', "Expected a string in double quotes");
			StringBuilder sb = new StringBuilder();
			while (true) {
				if (pos >= text.length()) {
					throw error("Unterminated string");
				}
				char c = text.charAt(pos++);
				if (c == '"') {
					return sb.toString();
				} else if (c < 0x20) {
					--pos;
					throw error("Control character in string");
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
					throw error("Invalid escape sequence in string");
				}
			}
		}

		private void expect(char c, String message) throws SyntaxException {
			if (!consume(c)) {
				throw error(message);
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

		private int line() {
			int line = 1;
			for (int i = 0; i < pos; ++i) {
				char c = text.charAt(i);
				if (c == '\n' || (c == '\r' && (i + 1 >= text.length() ||
						text.charAt(i + 1) != '\n'))) {
					++line;
				}
			}
			return line;
		}

		private SyntaxException error(String message) {
			return new SyntaxException(message, line());
		}
	}
}
