package de.markusfisch.android.shadereditor.navigation;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;

/**
 * How a folder's README.md orders its listing, any folder at any
 * depth: each line starting with "## " begins a section named by the
 * rest of the line, and each list item that begins with a link to an
 * entry directly in the folder puts that entry into the section, in
 * that order, with the text after the link as its row's line; where
 * nothing follows the link, the next line that is not empty gives the
 * line when it is text: no heading, no list item, no link.
 * Everything else is ignored: links to the web, to deeper paths or to
 * files that are not there, images, text, other headings. Nothing in
 * a README is ever an error, and it never changes what a tap does. An
 * entry linked twice counts once, where it is first linked. A fenced
 * code block is text, up to a fence of its character at least as long
 * as the one that opened it, and a heading's closing hashes are not
 * its name.
 *
 * A README.ru.md beside it says the same in another language, and names
 * the folders it links by the text of their links; see {@link #page} and
 * {@link #called}.
 */
public final class Readme {
	/** An entry the README links, and the line it gives it, or null. */
	public record Linked(String name, String line) {
	}

	/** A section of the README: its heading and the entries under it. */
	public record Section(String heading, List<Linked> entries) {
	}

	/**
	 * What a folder's README is to its reader: the file in their language,
	 * its first paragraph, or null, and its sections.
	 */
	public record Page(String name, String intro, List<Section> sections) {
	}

	/** Reads the first bytes of the file named name, or null. */
	public interface Files {
		byte[] head(String name);
	}

	/** How much of a README is read, in bytes. */
	public static final int HEAD = 64 * 1024;
	/** The name a README has, in any case. */
	public static final String NAME = "readme.md";

	// A list item that starts with a link: "- ", "* ", "+ " or "1. ".
	private static final Pattern ITEM = Pattern.compile(
			"^\\s*(?:[-*+]|\\d+[.)])\\s+\\[([^\\]]*)]\\(\\s*(<[^>]*>|[^)\\s]*)" +
					"(?:\\s+\"[^\"]*\")?\\s*\\)(.*)$");

	// Any list item, with a link or not.
	private static final Pattern ANY_ITEM = Pattern.compile(
			"^\\s*(?:[-*+]|\\d+[.)])(?:\\s.*)?$");

	// Closing hashes of a heading, after a blank.
	private static final Pattern CLOSING = Pattern.compile("\\s+#+\\s*$");

	// A picture, in a line of badges or alone.
	private static final Pattern PICTURE = Pattern.compile(
			"!\\[[^\\]\n]*]\\([^()\n]*(?:\\([^()\n]*\\)[^()\n]*)?\\)");

	// A heading underlined with "=" or "-", which the page shows as text.
	private static final Pattern UNDERLINED = Pattern.compile(
			"(?m)^(?! *[#`~]) *\\S.*\\r?\\n {0,3}(=+|-+)[ \\t]*$");

	// The most of a paragraph that can show in three lines.
	private static final int INTRO = 500;

	// A README in a language: "README.ru.md", "README.zh-TW.md",
	// "README.sr-Latn.md".
	private static final Pattern TRANSLATED = Pattern.compile(
			"(?i)readme\\.([a-z]{2})(?:[-_]([a-z]{4}))?" +
					"(?:[-_]([a-z]{2}|\\d{3}))?\\.md");

	private static final Set<String> LANGUAGES = new HashSet<>(
			Arrays.asList(Locale.getISOLanguages()));

	private Readme() {
	}

	/** Return whether name is a README's, in whatever language. */
	public static boolean is(String name) {
		return isPlain(name) || language(name) != null;
	}

	/** Return whether name is that of the README without a language. */
	public static boolean isPlain(String name) {
		return name != null && name.toLowerCase(Locale.ROOT).equals(NAME);
	}

	// The language in name, or null: README.old.md is any other file.
	private static Locale language(String name) {
		Matcher part = TRANSLATED.matcher(name != null ? name : "");
		return part.matches() && LANGUAGES.contains(
				part.group(1).toLowerCase(Locale.ROOT))
				? new Locale.Builder().setLanguage(part.group(1))
						.setScript(part.group(2)).setRegion(part.group(3))
						.build()
				: null;
	}

	/**
	 * Those of files, the names in a folder, that are its README for
	 * reader: the one in their language, that of their region first, then
	 * the one without a language, which says what the first does not.
	 */
	public static List<String> of(Collection<String> files, Locale reader) {
		String own = null;
		String plain = null;
		int best = 0;
		// Of two that fit alike the first by name.
		for (String file : new TreeSet<>(files)) {
			int fits = isPlain(file) ? 0 : fits(language(file), reader);
			if (fits > best) {
				own = file;
				best = fits;
			} else if (plain == null && isPlain(file)) {
				plain = file;
			}
		}
		List<String> read = new ArrayList<>();
		for (String file : new String[]{own, plain}) {
			if (file != null) {
				read.add(file);
			}
		}
		return read;
	}

	// How well reader reads text in language: 3 it is of their region, 2
	// of none, 1 of another, 0 not at all.
	private static int fits(Locale language, Locale reader) {
		if (language == null ||
				!code(language).equals(code(reader)) ||
				!script(language, reader).equals(script(reader, language))) {
			return 0;
		}
		return language.getCountry().equals(reader.getCountry())
				? 3
				: language.getCountry().isEmpty() ? 2 : 1;
	}

	// "no" is an older code of what phones call "nb".
	private static String code(Locale language) {
		return language.getLanguage().equals("no")
				? "nb"
				: language.getLanguage();
	}

	// Chinese is written in two scripts, which its regions tell; of any
	// other language it is that of the other where it is not said.
	private static String script(Locale of, Locale other) {
		return !of.getScript().isEmpty()
				? of.getScript()
				: !of.getLanguage().equals("zh")
				? other.getScript()
				: Set.of("TW", "HK", "MO").contains(of.getCountry())
				? "Hant"
				: "Hans";
	}

	/**
	 * What files, as {@link #of} gives them, say of the entries named
	 * names. The first says it, in its order; what it leaves out is said
	 * as the README without a language says it, and comes after.
	 *
	 * @return null where none can be read
	 */
	public static Page page(List<String> files, Set<String> names,
			Files in) {
		Page page = null;
		for (String file : files) {
			byte[] bytes = in.head(file);
			if (bytes == null) {
				continue;
			}
			String text = new String(bytes, StandardCharsets.UTF_8);
			String intro = intro(text);
			List<Section> sections = sections(text, names);
			page = page == null
					? new Page(file, intro, sections)
					: new Page(page.name(), page.intro() != null
							? page.intro()
							: intro, translated(page.sections(), sections));
		}
		return page;
	}

	// The sections of a translation, a line it lacks as plain, those of the
	// README without a language, says it, where it can under a heading or
	// before the first as well; after them what only plain links.
	static List<Section> translated(List<Section> own,
			List<Section> plain) {
		Map<String, String> lines = new HashMap<>();
		for (Section section : plain) {
			for (Linked entry : section.entries()) {
				lines.put(key(section, entry), entry.line());
				if (lines.get(entry.name()) == null) {
					lines.put(entry.name(), entry.line());
				}
			}
		}
		Map<String, List<Linked>> made = new LinkedHashMap<>();
		Set<String> linked = new HashSet<>();
		for (List<Section> sections : List.of(own, plain)) {
			for (Section section : sections) {
				for (Linked entry : section.entries()) {
					if (sections == own) {
						linked.add(entry.name());
					} else if (linked.contains(entry.name())) {
						continue;
					}
					List<Linked> entries = made.get(section.heading());
					if (entries == null) {
						entries = new ArrayList<>();
						made.put(section.heading(), entries);
					}
					String line = entry.line() != null
							? entry.line()
							: lines.get(key(section, entry));
					entries.add(new Linked(entry.name(), line != null
							? line
							: lines.get(entry.name())));
				}
			}
		}
		return listed(made);
	}

	// An entry can stand before the first heading and under one, with a
	// line at each. No name of a file has a slash.
	private static String key(Section section, Linked entry) {
		return (section.heading() != null ? "/" : "//") + entry.name();
	}

	private static List<Section> listed(Map<String, List<Linked>> sections) {
		List<Section> list = new ArrayList<>();
		for (Map.Entry<String, List<Linked>> section : sections.entrySet()) {
			list.add(new Section(section.getKey(), section.getValue()));
		}
		return list;
	}

	/**
	 * What text, a README in a language, calls the entries of its folder
	 * named names: the text of the link to each, by its name.
	 */
	public static Map<String, String> called(byte[] text, Set<String> names) {
		Map<String, String> called = new HashMap<>();
		sections(new String(text, StandardCharsets.UTF_8), names, called);
		return called;
	}

	/**
	 * The sections of text, a folder's README, for the entries of the
	 * folder named names; only sections that link an entry. A README
	 * that links nothing gives none.
	 */
	public static List<Section> sections(String text, Set<String> names) {
		return sections(text, names, new HashMap<>());
	}

	// Puts the text of the link to an entry into called.
	private static List<Section> sections(String text, Set<String> names,
			Map<String, String> called) {
		Map<String, List<Linked>> sections = new LinkedHashMap<>();
		Set<String> linked = new HashSet<>();
		String heading = null;
		String fence = null;
		// The entries of the last item, when it gave no line yet.
		List<Linked> waiting = null;
		for (String line : text.split("\r?\n")) {
			// A fenced code block is text, whatever it shows.
			String trimmed = line.trim();
			if (waiting != null && !trimmed.isEmpty()) {
				// "- [Ink](Ink/)" with its line below it.
				if (!trimmed.startsWith("#") && !trimmed.startsWith("[") &&
						!trimmed.startsWith("![") &&
						!trimmed.startsWith("```") &&
						!trimmed.startsWith("~~~") &&
						!ANY_ITEM.matcher(line).matches()) {
					int last = waiting.size() - 1;
					String said = rest(trimmed);
					waiting.set(last, new Linked(waiting.get(last).name(),
							said));
					waiting = null;
					continue;
				}
				waiting = null;
			}
			if (fence != null) {
				// Only a fence of the same character, at least as long
				// and with nothing after it, closes the block.
				if (fence(trimmed).length() >= fence.length() &&
						fence(trimmed).charAt(0) == fence.charAt(0) &&
						trimmed.substring(fence(trimmed).length()).trim()
								.isEmpty()) {
					fence = null;
				}
				continue;
			} else if (!fence(trimmed).isEmpty()) {
				fence = fence(trimmed);
				continue;
			}
			if (line.startsWith("## ")) {
				// "## Start here ##": closing hashes are no part of it.
				heading = CLOSING.matcher(line.substring(3)).replaceFirst("")
						.trim();
				heading = heading.isEmpty() ? null : heading;
				continue;
			}
			Matcher item = ITEM.matcher(line);
			if (!item.matches()) {
				continue;
			}
			String name = entry(item.group(2), names);
			if (name == null || !linked.add(name)) {
				continue;
			}
			List<Linked> entries = sections.get(heading);
			if (entries == null) {
				entries = new ArrayList<>();
				sections.put(heading, entries);
			}
			String said = rest(item.group(3));
			entries.add(new Linked(name, said));
			String link = words(MarkdownRender.inline(item.group(1), null));
			if (!link.isEmpty()) {
				called.put(name, link);
			}
			if (said == null) {
				waiting = entries;
			}
		}
		return listed(sections);
	}

	/**
	 * The first paragraph of text, a folder's README, before its first
	 * list or heading below the title, as plain text without its
	 * pictures; null when there is none. Code, quotes, HTML and tables
	 * are no paragraph.
	 */
	public static String intro(String text) {
		// A byte order mark is not text, nor is half a character at the
		// end of what was read.
		Matcher heading = UNDERLINED.matcher(PICTURE.matcher(
				text.replaceAll("[\uFEFF\uFFFD]", "")).replaceAll(""));
		StringBuffer sb = new StringBuffer();
		while (heading.find()) {
			heading.appendReplacement(sb, heading.group(1).startsWith("=")
					? "# "
					: "## ");
		}
		heading.appendTail(sb);
		for (MarkdownRender.Block block :
				MarkdownRender.blocks(sb.toString(), null)) {
			if (block.kind() == MarkdownRender.Kind.ITEM ||
					block.kind() == MarkdownRender.Kind.HEADING &&
							block.level() > 1) {
				return null;
			}
			String words = block.kind() == MarkdownRender.Kind.PARAGRAPH
					? words(block.text())
					: "";
			if (!words.isEmpty() && "<|".indexOf(words.charAt(0)) < 0) {
				return words.substring(0, Math.min(INTRO, words.length()));
			}
		}
		return null;
	}

	// The text on one line, without the sites named after web links.
	private static String words(MarkdownRender.Text text) {
		StringBuilder sb = new StringBuilder(text.text());
		for (int i = text.marks().size(); i-- > 0; ) {
			MarkdownRender.Mark mark = text.marks().get(i);
			if (mark.style() == MarkdownRender.Style.SITE) {
				// " (site)"
				sb.delete(mark.start() - 2, mark.end() + 1);
			}
		}
		return sb.toString().replaceAll("\\s+", " ").trim();
	}

	// The fence a line starts with, three or more backticks or tildes,
	// or "".
	private static String fence(String line) {
		if (line.isEmpty() || (line.charAt(0) != '`' &&
				line.charAt(0) != '~')) {
			return "";
		}
		int end = 0;
		while (end < line.length() && line.charAt(end) == line.charAt(0)) {
			++end;
		}
		return end >= 3 ? line.substring(0, end) : "";
	}

	// The name of the entry target links to when it is directly in the
	// folder, else null.
	private static String entry(String target, Set<String> names) {
		if (target.startsWith("<") && target.endsWith(">")) {
			target = target.substring(1, target.length() - 1);
		} else {
			try {
				target = URLDecoder.decode(target.replace("+", "%2B"),
						"UTF-8");
			} catch (UnsupportedEncodingException |
					IllegalArgumentException e) {
				return null;
			}
		}
		if (target.startsWith("./")) {
			target = target.substring(2);
		}
		if (target.endsWith("/")) {
			target = target.substring(0, target.length() - 1);
		}
		return !target.isEmpty() && !target.contains("/") &&
				!target.contains(":") && !target.contains("#") &&
				names.contains(target)
				? target
				: null;
	}

	// The text after the link, without a leading dash or colon.
	private static String rest(String after) {
		String line = after.trim();
		while (!line.isEmpty() && "-–—:".indexOf(line.charAt(0)) > -1) {
			line = line.substring(1).trim();
		}
		return line.isEmpty() ? null : line;
	}
}
