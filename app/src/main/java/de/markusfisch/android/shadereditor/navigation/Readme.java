package de.markusfisch.android.shadereditor.navigation;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;

/**
 * What a folder's README.md adds to its listing, any folder at any
 * depth: each line starting with "## " begins a section named by the
 * rest of the line, and each list item that begins with a link to an
 * entry directly in the folder puts that entry into the section, in
 * that order, with the text after the link as its row's line; where
 * nothing follows the link, the next line that is not empty gives the
 * line when it is text: no heading, no list item, no link. A link
 * before the first heading gives the line alone: only a heading gives a
 * place. Everything else is ignored: links to the web, to deeper paths
 * or to files that are not there, images, text, other headings. Nothing
 * in a README is ever an error, and it never changes what a tap does.
 * An entry linked under two headings counts once, under the first. A
 * fenced code block is text, up to a fence of its character at least as
 * long as the one that opened it, and a heading's closing hashes are
 * not its name.
 */
public final class Readme {
	/** An entry the README links, and the line it gives it, or null. */
	public record Linked(String name, String line) {
	}

	/** A section of the README: its heading and the entries under it. */
	public record Section(String heading, List<Linked> entries) {
	}

	/**
	 * What a README links: every entry, in its order, with the line it
	 * gives it, or null; and the sections, which give a place.
	 */
	public record Links(Map<String, String> lines, List<Section> sections) {
		public static final Links NONE = new Links(Map.of(), List.of());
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

	private Readme() {
	}

	/** Return whether name is a README's. */
	public static boolean is(String name) {
		return name != null && name.toLowerCase(Locale.ROOT).equals(NAME);
	}

	/**
	 * What text, a folder's README, links of the entries of the folder
	 * named names; only sections that link one. The line under a heading
	 * goes before that of a link before any.
	 */
	public static Links links(String text, Set<String> names) {
		Map<String, List<Linked>> sections = new LinkedHashMap<>();
		Set<String> linked = new HashSet<>();
		String heading = "";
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
				continue;
			}
			Matcher item = ITEM.matcher(line);
			if (!item.matches()) {
				continue;
			}
			String name = entry(item.group(2), names);
			// Linked in the text on top and then under a heading, it stands
			// there.
			if (name == null || !linked.add(heading.isEmpty()
					? "/" + name
					: name)) {
				continue;
			}
			List<Linked> entries = sections.get(heading);
			if (entries == null) {
				entries = new ArrayList<>();
				sections.put(heading, entries);
			}
			String said = rest(item.group(3));
			entries.add(new Linked(name, said));
			if (said == null) {
				waiting = entries;
			}
		}
		Map<String, String> lines = new LinkedHashMap<>();
		List<Section> list = new ArrayList<>();
		for (Map.Entry<String, List<Linked>> section : sections.entrySet()) {
			for (Linked entry : section.getValue()) {
				if (entry.line() != null || !lines.containsKey(entry.name())) {
					lines.put(entry.name(), entry.line());
				}
			}
			if (!section.getKey().isEmpty()) {
				list.add(new Section(section.getKey(), section.getValue()));
			}
		}
		return new Links(lines, list);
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
