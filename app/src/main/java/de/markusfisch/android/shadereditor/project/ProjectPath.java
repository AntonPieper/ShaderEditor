package de.markusfisch.android.shadereditor.project;

import java.io.Serializable;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A normalized, case-sensitive path inside a project root, its segments
 * in Unicode NFC. It says where a file is, not what it is.
 */
public final class ProjectPath implements Serializable {
	private static final Pattern DRIVE = Pattern.compile("[A-Za-z]:");
	private static final Pattern SCHEME = Pattern.compile(
			"[A-Za-z][A-Za-z0-9+.-]*:");
	private static final Set<String> VERSION_CONTROL = Set.of(
			".git", ".hg", ".svn");

	private final String path;

	private ProjectPath(String path) {
		this.path = path;
	}

	// What a path said as text (toString), which needs no look any more.
	public static ProjectPath of(String path) {
		return new ProjectPath(path);
	}

	// Relative to the project root.
	public static ProjectParseResult<ProjectPath> parse(String path) {
		return resolve(new ArrayList<>(), path, null);
	}

	// Relative to the folder of file, which holds the reference.
	public static ProjectParseResult<ProjectPath> resolve(
			ProjectPath containingFile,
			String reference) {
		List<String> segments = new ArrayList<>(
				List.of(containingFile.path.split("/")));
		segments.remove(segments.size() - 1);
		return resolve(segments, reference, containingFile);
	}

	// A name that starts with a dot, as the app's own temporary files do:
	// nothing lists or offers such a file, and it is read only where a
	// file includes it.
	public static boolean isHidden(String name) {
		return name.startsWith(".");
	}

	public String getFileName() {
		return path.substring(path.lastIndexOf('/') + 1);
	}

	// "" for the root.
	public String getFolder() {
		return path.substring(0, Math.max(0, path.lastIndexOf('/')));
	}

	// How a line of the file at this path names other.
	public String relative(ProjectPath other) {
		String[] in = path.split("/");
		List<String> to = List.of(other.path.split("/"));
		int same = 0;
		while (same < in.length - 1 && same < to.size() - 1 &&
				in[same].equals(to.get(same))) {
			++same;
		}
		return "../".repeat(in.length - 1 - same) +
				String.join("/", to.subList(same, to.size()));
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof ProjectPath &&
				path.equals(((ProjectPath) other).path);
	}

	@Override
	public int hashCode() {
		return path.hashCode();
	}

	@Override
	public String toString() {
		return path;
	}

	private static ProjectParseResult<ProjectPath> resolve(
			List<String> segments,
			String reference,
			ProjectPath file) {
		String problem = findProblem(reference);
		if (problem != null) {
			return ProjectParseResult.error(problem, file, 0);
		}
		String normalized = Normalizer.normalize(reference, Normalizer.Form.NFC);
		for (String segment : normalized.split("/", -1)) {
			if (segment.isEmpty() || ".".equals(segment)) {
				continue;
			}
			if ("..".equals(segment)) {
				if (segments.isEmpty()) {
					return ProjectParseResult.error(
							"Path leaves the project folder: " + reference,
							file, 0);
				}
				segments.remove(segments.size() - 1);
				continue;
			}
			segments.add(segment);
		}
		if (segments.isEmpty()) {
			return ProjectParseResult.error(
					"Path names the project folder, not a file: " + reference,
					file, 0);
		}
		for (String segment : segments) {
			if (VERSION_CONTROL.contains(segment.toLowerCase(Locale.ROOT))) {
				return ProjectParseResult.error("Path is inside a " +
						"version-control folder: " + reference, file, 0);
			}
		}
		return ProjectParseResult.success(
				new ProjectPath(String.join("/", segments)));
	}

	private static String findProblem(String reference) {
		if (reference == null || reference.isEmpty()) {
			return "Path is empty";
		}
		for (int i = 0, length = reference.length(); i < length; ++i) {
			char c = reference.charAt(i);
			if (c == '"') {
				return "Path contains a double quote: " + reference;
			} else if (c == '\\') {
				return "Path contains a backslash, use / instead: " +
						reference;
			} else if (Character.isISOControl(c)) {
				return "Path contains a control character: " +
						reference.replaceAll("[\\x00-\\x1F\\x7F-\\x9F]", "?");
			}
		}
		if (reference.startsWith("/")) {
			return "Path is absolute: " + reference;
		} else if (DRIVE.matcher(reference).lookingAt()) {
			return "Path has a drive letter: " + reference;
		} else if (SCHEME.matcher(reference).lookingAt()) {
			return "Path is a URI, not a project path: " + reference;
		}
		return null;
	}
}
