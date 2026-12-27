package de.markusfisch.android.shadereditor.community;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.Json;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * Reads the files of a Community site (FORMAT.md of the site's
 * repository, version 1) into records. A file that is not version 1 or
 * not JSON is refused as a whole; inside a readable file a field this
 * reader does not know is ignored and an entry that cannot be used is
 * left out, so one bad entry does not take the others with it.
 *
 * Everything that will be shown has lost its control and direction
 * characters. Addresses are made absolute against the site's address;
 * those of the site's own files that lead out of it are refused.
 */
public final class Index {
	// What the format promises; a site that sends more is cut short.
	private static final int NAME = 48;
	private static final int LINE = 140;
	/** The most characters an id has. */
	static final int ID = 200;
	// The most tags of a shader, and the most characters of one, as the site
	// writes them.
	private static final int TAGS = 32;
	private static final int TAG = 40;
	// The path in its ZIP of the file that runs.
	private static final int ENTRY = 1024;
	// As a manifest says a published library, without its version.
	private static final Pattern LIBRARY = Pattern.compile(
			"[^/@\\s]+/[^/@\\s]+");
	private static final Pattern NEEDED = Pattern.compile(
			"(" + LIBRARY + ")@[1-9][0-9]{0,8}");

	/** A file that is not usable, and whether only a newer app reads it. */
	public static final class Unreadable extends Exception {
		private final boolean newer;

		private Unreadable(String message, boolean newer) {
			super(message);
			this.newer = newer;
		}

		/** The file is of a version this app does not know yet. */
		public boolean needsNewerApp() {
			return newer;
		}
	}

	public record Zip(String url, long bytes, String sha256) {
	}

	/**
	 * One shader. Pictures, licence text and talk are null when the
	 * site gave none that can be used; was holds the old ids that lead
	 * to it, entry the path in its ZIP of the file that runs ("" where
	 * the site does not say), tags the words a search finds it by.
	 */
	public record Shader(String id, String name, String line, String author,
			String licence, String licenceText, List<String> groups,
			String picture, String square, Zip zip, int likes, int comments,
			String talk, String changed, String subject, String folder,
			String since, List<String> was, String entry, List<String> tags) {
		/** One no list has, as the phone knows it. */
		static Shader unlisted(String id, String name) {
			return new Shader(id, name, "", id.substring(0,
					Math.max(0, id.indexOf('/'))), "", null, List.of(), null,
					null, new Zip("", 0, ""), 0, 0, null, "", "", "", "",
					List.of(), "", List.of());
		}

		/** The one it has and those it had. */
		public List<String> ids() {
			List<String> ids = new ArrayList<>(was);
			ids.add(id);
			return ids;
		}

		Shader withWas(List<String> other) {
			return new Shader(id, name, line, author, licence, licenceText,
					groups, picture, square, zip, likes, comments, talk,
					changed, subject, folder, since, other, entry, tags);
		}
	}

	/**
	 * library/&lt;author&gt;/&lt;name&gt;.json; needs: the id of each library it
	 * needs, by the folder it has in lib/; demo: whether its main.frag
	 * passed the site's checks, and picture is the square one of it, or null.
	 * versions: the ZIPs of older versions the site still has, by number;
	 * was: the ids it had before.
	 */
	public record Library(String id, String name, String author,
			String licence, int version, Zip zip, Map<String, String> needs,
			boolean demo, String picture, Map<Integer, Zip> versions,
			List<String> was) {
		/** The same as it was in version, of which zip is the ZIP. */
		Library at(int version, Zip zip) {
			return new Library(id, name, author, licence, version, zip, needs,
					demo, picture, versions, was);
		}

		/** Whether its folder was name before it was renamed. */
		boolean hadName(String name) {
			for (String id : was) {
				if (id.endsWith("/" + name)) {
					return true;
				}
			}
			return false;
		}

		/** What a manifest says of it. */
		public String value() {
			return id + "@" + version;
		}
	}

	/**
	 * A library in all.json; was holds the old ids that lead to it, square
	 * the address of its picture, or null.
	 */
	public record ListedLibrary(String id, String line, String author,
			List<String> was, String square) {
		public String name() {
			return id.substring(id.indexOf('/') + 1);
		}
	}

	public record Pick(String heading, List<Shader> shaders) {
	}

	/**
	 * index.json; moved is an https address or null, and so is report,
	 * where a shader is reported, with {id} in place of its id.
	 */
	public record Home(int shaders, int authors, int page,
			Map<String, Integer> groups, String moved, List<Pick> picks,
			String report) {
	}

	/** lists/&lt;key&gt;-&lt;n&gt;.json */
	public record Page(String list, int page, int pages, int total,
			List<Shader> shaders) {
	}

	/** all.json: its shaders, newest first, and its libraries, by name. */
	public record Listed(List<Shader> shaders,
			List<ListedLibrary> libraries) {
	}

	/**
	 * all.json: the shaders are rows whose columns its "fields" name; the
	 * three of a ZIP stand in the row itself. One of before there were
	 * libraries has none.
	 */
	public static Listed all(String text, URI site)
			throws Unreadable {
		Map<?, ?> root = versioned(text);
		List<?> fields = list(root.get("fields"));
		if (!fields.contains("id")) {
			throw new Unreadable("all.json has no id", false);
		}
		List<Object> entries = new ArrayList<>();
		for (Object o : list(root.get("shaders"))) {
			List<?> row = list(o);
			Map<Object, Object> entry = new HashMap<>();
			for (int i = 0; i < Math.min(fields.size(), row.size()); ++i) {
				entry.put(fields.get(i), row.get(i));
			}
			entry.put("url", entry.get("zip"));
			entry.put("zip", entry);
			entries.add(entry);
		}
		return new Listed(shaders(entries, site),
				libraries(root.get("libraries"), site));
	}

	private static List<ListedLibrary> libraries(Object given,
			URI site) {
		List<ListedLibrary> libraries = new ArrayList<>();
		for (Object o : list(given)) {
			String id = o instanceof Map<?, ?> entry
					? libraryId(text(entry.get("id"))) : null;
			if (id != null) {
				Map<?, ?> entry = (Map<?, ?>) o;
				libraries.add(new ListedLibrary(id,
						clean(text(entry.get("line")), LINE),
						clean(text(entry.get("author")), NAME),
						was(entry),
						inside(site, address(entry.get("square")))));
			}
		}
		return libraries;
	}

	/** The library of its own file. */
	static Library library(String text, URI site) throws Unreadable {
		Object o = versioned(text).get("library");
		Map<?, ?> entry = o instanceof Map<?, ?> given ? given : Map.of();
		String id = libraryId(text(entry.get("id")));
		Zip zip = zip(entry, site);
		int version = count(entry.get("version"));
		if (id == null || zip == null || version < 1) {
			throw new Unreadable("the file says no library", false);
		}
		Map<String, String> needs = new LinkedHashMap<>();
		if (entry.get("libraries") instanceof Map<?, ?> given) {
			for (Map.Entry<?, ?> need : given.entrySet()) {
				Matcher from = NEEDED.matcher(
						String.valueOf(text(need.getValue())));
				String key = (String) need.getKey();
				// Left out, it would be missing in the shader.
				if (!from.matches() || libraryId(from.group(1)) == null ||
						!isName(key)) {
					throw new Unreadable("the library needs \"" +
							clean(key, NAME) + "\" from nowhere", false);
				}
				needs.put(key, from.group(1));
			}
		}
		Map<Integer, Zip> versions = new LinkedHashMap<>();
		if (entry.get("versions") instanceof Map<?, ?> given) {
			for (Map.Entry<?, ?> older : given.entrySet()) {
				// One that cannot be read is one the site does not have.
				String number = String.valueOf(older.getKey());
				Zip had = older.getValue() instanceof Map<?, ?> one
						? zip(Map.of("zip", one), site) : null;
				if (had != null && number.matches("[1-9][0-9]{0,8}")) {
					versions.put(Integer.parseInt(number), had);
				}
			}
		}
		String name = id.substring(id.indexOf('/') + 1);
		return new Library(id, name,
				clean(text(entry.get("author")), NAME),
				clean(text(entry.get("licence")), NAME), version, zip, needs,
				(name + "/main.frag").equals(text(entry.get("demo"))),
				inside(site, address(entry.get("square"))), versions,
				was(entry));
	}

	// An id whose two parts can be names of folders, or null.
	private static String libraryId(String id) {
		return id != null && id.length() <= ID &&
				LIBRARY.matcher(id).matches() && clean(id, ID).equals(id) &&
				isName(id.substring(0, id.indexOf('/'))) &&
				isName(id.substring(id.indexOf('/') + 1)) ? id : null;
	}

	private static boolean isName(String name) {
		var path = ProjectPath.parse(name);
		return path.isSuccess() && path.value().toString().equals(name) &&
				name.indexOf('/') < 0 && !ProjectPath.isHidden(name);
	}

	/** A row of search.json; what the file leaves out is "" or null. */
	public record Found(String id, String name, String line, String author,
			String square) {
	}

	private Index() {
	}

	/**
	 * Whether bytes can be one of the site's files at all, of any version,
	 * or where table is set, one of rows.
	 */
	static boolean isFile(byte[] bytes, boolean table) {
		try {
			return Json.parse(new String(bytes, StandardCharsets.UTF_8))
					instanceof Map<?, ?> file &&
					(!table || file.containsKey("fields"));
		} catch (Json.Malformed e) {
			return false;
		}
	}

	/**
	 * Whether a table says which file of each shader runs: one of before
	 * the site said it is one to ask for again.
	 */
	static boolean saysEntry(byte[] bytes) {
		try {
			return Json.parse(new String(bytes, StandardCharsets.UTF_8))
					instanceof Map<?, ?> file &&
					list(file.get("fields")).contains("entry");
		} catch (Json.Malformed e) {
			return false;
		}
	}

	public static Home home(String text, URI site) throws Unreadable {
		Map<?, ?> root = versioned(text);
		String moved = address(root.get("moved"));
		URI address = Address.outside(moved);
		List<Pick> picks = new ArrayList<>();
		for (Object o : list(root.get("picks"))) {
			if (!(o instanceof Map<?, ?> pick)) {
				continue;
			}
			String heading = clean(text(pick.get("heading")), NAME);
			List<Shader> shaders = shaders(pick.get("shaders"), site);
			if (!heading.isEmpty() && !shaders.isEmpty()) {
				picks.add(new Pick(heading, shaders));
			}
		}
		Map<String, Integer> groups = new LinkedHashMap<>();
		if (root.get("groups") instanceof Map<?, ?> given) {
			for (Map.Entry<?, ?> e : given.entrySet()) {
				String key = clean((String) e.getKey(), NAME);
				if (!key.isEmpty()) {
					groups.put(key, count(e.getValue()));
				}
			}
		}
		// {id} is no part of an address until it is put in.
		String report = address(root.get("report"));
		if (report != null &&
				Address.outside(report.replace("{id}", "id")) == null) {
			report = null;
		}
		return new Home(count(root.get("shaders")), count(root.get("authors")),
				count(root.get("page")), groups,
				address == null ? null : address.toString(), picks, report);
	}

	public static Page page(String text, URI site) throws Unreadable {
		Map<?, ?> root = versioned(text, false);
		return new Page(clean(text(root.get("list")), NAME),
				count(root.get("page")), count(root.get("pages")),
				count(root.get("total")), shaders(root.get("shaders"), site));
	}

	/** The rows of search.json, found by the names in its "fields". */
	public static List<Found> search(String text, URI site)
			throws Unreadable {
		Map<?, ?> root = versioned(text);
		List<?> fields = list(root.get("fields"));
		int id = fields.indexOf("id");
		int name = fields.indexOf("name");
		if (id < 0 || name < 0) {
			throw new Unreadable("search.json has no id or name", false);
		}
		int line = fields.indexOf("line");
		int author = fields.indexOf("author");
		int square = fields.indexOf("square");
		List<Found> found = new ArrayList<>();
		for (Object o : list(root.get("shaders"))) {
			if (!(o instanceof List<?> row)) {
				continue;
			}
			String rowId = clean(at(row, id), ID);
			String rowName = clean(at(row, name), NAME);
			if (!rowId.isEmpty() && !rowName.isEmpty()) {
				found.add(new Found(rowId, rowName, clean(at(row, line), LINE),
						clean(at(row, author), NAME),
						inside(site, at(row, square))));
			}
		}
		return found;
	}

	/** moved-ids.json: old id to new id. */
	public static Map<String, String> movedIds(String text)
			throws Unreadable {
		Map<String, String> moved = new LinkedHashMap<>();
		if (versioned(text).get("moved") instanceof Map<?, ?> given) {
			for (Map.Entry<?, ?> e : given.entrySet()) {
				String from = clean((String) e.getKey(), ID);
				String to = clean(text(e.getValue()), ID);
				if (!from.isEmpty() && !to.isEmpty()) {
					moved.put(from, to);
				}
			}
		}
		return moved;
	}

	/**
	 * Text for showing: without control characters, line and paragraph
	 * separators, and the characters that turn text around, which could
	 * make a name read as another or hide what follows it. Cut to at
	 * most max characters, never in the middle of one.
	 */
	public static String clean(String text, int max) {
		if (text == null) {
			return "";
		}
		StringBuilder sb = new StringBuilder(Math.min(text.length(), max));
		int count = 0;
		for (int i = 0; i < text.length() && count < max;) {
			int c = text.codePointAt(i);
			i += Character.charCount(c);
			if (!hidden(c)) {
				sb.appendCodePoint(c);
				++count;
			}
		}
		return sb.toString().trim();
	}

	private static boolean hidden(int c) {
		int type = Character.getType(c);
		return type == Character.CONTROL || type == Character.LINE_SEPARATOR ||
				type == Character.PARAGRAPH_SEPARATOR || c == 0x061C ||
				c == 0x200E || c == 0x200F || (c >= 0x202A && c <= 0x202E) ||
				(c >= 0x2066 && c <= 0x2069);
	}

	private static Map<?, ?> versioned(String text) throws Unreadable {
		return versioned(text, true);
	}

	// The list files of the live site carry no version; one that does
	// must say 1, as every other file must.
	private static Map<?, ?> versioned(String text, boolean required)
			throws Unreadable {
		Object root;
		try {
			root = Json.parse(text);
		} catch (Json.Malformed e) {
			throw new Unreadable(e.getMessage(), false);
		}
		if (!(root instanceof Map<?, ?> map)) {
			throw new Unreadable("the file is not an object", false);
		}
		Object version = map.get("version");
		if (version instanceof Double one && one == 1.0) {
			return map;
		} else if (version == null && !required) {
			return map;
		}
		throw new Unreadable("version is not 1",
				version instanceof Double more && more > 1.0);
	}

	private static List<Shader> shaders(Object given, URI site) {
		List<Shader> shaders = new ArrayList<>();
		for (Object o : list(given)) {
			if (o instanceof Map<?, ?> entry) {
				Shader shader = shader(entry, site);
				if (shader != null) {
					shaders.add(shader);
				}
			}
		}
		return shaders;
	}

	private static Shader shader(Map<?, ?> e, URI site) {
		String id = clean(text(e.get("id")), ID);
		String name = clean(text(e.get("name")), NAME);
		String author = clean(text(e.get("author")), NAME);
		Zip zip = zip(e, site);
		if (id.isEmpty() || name.isEmpty() || author.isEmpty() ||
				zip == null) {
			return null;
		}
		List<String> groups = new ArrayList<>();
		for (Object g : list(e.get("groups"))) {
			String group = clean(text(g), NAME);
			if (!group.isEmpty()) {
				groups.add(group);
			}
		}
		URI talk = Address.outside(address(e.get("talk")));
		return new Shader(id, name, clean(text(e.get("line")), LINE),
				author, clean(text(e.get("licence")), NAME),
				inside(site, address(e.get("licenceText"))),
				List.copyOf(groups), inside(site, address(e.get("picture"))),
				inside(site, address(e.get("square"))),
				zip,
				count(e.get("likes")), count(e.get("comments")),
				talk == null ? null : talk.toString(),
				clean(text(e.get("changed")), NAME),
				clean(text(e.get("subject")), NAME),
				clean(text(e.get("folder")), NAME),
				clean(text(e.get("since")), NAME), was(e),
				clean(text(e.get("entry")), ENTRY), tags(e));
	}

	// Each a word, which starts with a letter or digit; a list of before
	// the site had them has none.
	private static List<String> tags(Map<?, ?> e) {
		Set<String> tags = new LinkedHashSet<>();
		for (Object t : list(e.get("tags"))) {
			String tag = clean(text(t), TAG);
			if (!tag.isEmpty() && Character.isLetterOrDigit(tag.codePointAt(0))) {
				tags.add(tag);
				if (tags.size() == TAGS) {
					break;
				}
			}
		}
		return List.copyOf(tags);
	}

	private static Zip zip(Map<?, ?> e, URI site) {
		if (!(e.get("zip") instanceof Map<?, ?> z)) {
			return null;
		}
		URI url = Address.inside(site, address(z.get("url")));
		Object bytes = z.get("bytes");
		String sha = address(z.get("sha256"));
		return url == null || !(bytes instanceof Double b) || b < 1 ||
				b > 1L << 40 || b != Math.rint(b) ||
				sha == null || !sha.matches("[0-9a-f]{64}") ? null
				: new Zip(url.toString(), b.longValue(), sha);
	}

	private static List<String> was(Map<?, ?> e) {
		List<String> was = new ArrayList<>();
		for (Object w : list(e.get("was"))) {
			String old = clean(text(w), ID);
			if (old.indexOf('/') > 0) {
				was.add(old);
			}
		}
		return List.copyOf(was);
	}

	private static String inside(URI site, String relative) {
		URI uri = Address.inside(site, relative);
		return uri == null ? null : uri.toString();
	}

	private static String at(List<?> row, int index) {
		return index >= 0 && index < row.size() ? text(row.get(index)) : null;
	}

	private static String text(Object o) {
		return o instanceof String s ? s : null;
	}

	// An address or a checksum: a string, and not a long one.
	private static String address(Object o) {
		return o instanceof String s && s.length() <= 2048 ? s : null;
	}

	private static List<?> list(Object o) {
		return o instanceof List<?> l ? l : List.of();
	}

	private static int count(Object o) {
		return o instanceof Double d && d >= 0 && d <= Integer.MAX_VALUE &&
				d == Math.rint(d) ? d.intValue() : 0;
	}
}
