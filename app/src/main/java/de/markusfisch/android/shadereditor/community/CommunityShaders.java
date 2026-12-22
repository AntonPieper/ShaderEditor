package de.markusfisch.android.shadereditor.community;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ChosenValues;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.project.Projects.Shown;
import de.markusfisch.android.shadereditor.project.SafProjects;
import de.markusfisch.android.shadereditor.project.ZipProjectFiles;

/**
 * The shaders of Community that were opened, each a read-only project
 * over its kept ZIP, with a session as every project has. A session is
 * found by the ZIP's checksum and the file that runs: a newer version of
 * a shader is another project, so unsaved text stays with the text it was
 * typed into, and one whose author was renamed is the same. Use it on
 * the queue the projects work on, so that what is let go is decided
 * after every text typed before was written.
 */
public final class CommunityShaders {
	private static final String ENDING = ".frag";
	private static final String MAIN = "/main.frag";
	private static final int SUM = 64;

	private final ProjectSessions sessions;
	private final Shelf shelf;

	public CommunityShaders(ProjectSessions sessions, Shelf shelf) {
		this.sessions = sessions;
		this.shelf = shelf;
	}

	/**
	 * The session of a shader that was fetched, which shows and runs its
	 * own file, and lets go of what is beyond the last
	 * {@link Shelf#SHADERS}.
	 *
	 * @param open the sessions open now, which are not let go
	 */
	public Shown open(Site.Fetched fetched, Set<String> open)
			throws Site.Failure {
		Index.Shader shader = fetched.shader();
		String sum = shader.zip().sha256();
		ProjectPath entry;
		try {
			entry = entry(ZipProjectFiles.of(fetched.zip()), shader.id());
		} catch (ZipProjectFiles.Unusable e) {
			throw new Site.Failure(Site.Failure.Why.UNUSABLE, e.getMessage(),
					e);
		}
		if (entry == null) {
			throw new Site.Failure(Site.Failure.Why.UNUSABLE,
					"it has no file for " + shader.id(), null);
		}
		if (!shelf.hasShader(sum)) {
			// Let go by an opening between its fetching and now.
			try {
				shelf.putShader(sum, fetched.zip());
			} catch (IOException e) {
				throw full(e);
			}
		}
		String id = sessions.open(new Locator(Kind.COMMUNITY,
				sum + "/" + entry));
		if (id != null && sessions.recent(id) == null) {
			// Not shown before: what was chosen for the version opened last.
			for (ProjectSessions.Recent other : sessions.recent()) {
				if (other.locator().kind() == Kind.COMMUNITY &&
						other.location().equals(shader.id())) {
					ChosenValues.carry(sessions, other.id(),
							file(other.locator()), id, entry);
					break;
				}
			}
		}
		if (id == null || !sessions.remember(id, shader.name(), shader.id(),
				shelf.now()) || !sessions.setRunning(id, entry) ||
				!sessions.setShown(id, entry)) {
			throw full(null);
		}
		Set<String> inUse = new HashSet<>(open);
		inUse.add(id);
		letGo(inUse);
		return new Shown(id, entry, false);
	}

	/** The files of a session of it, from what is kept, without a request. */
	public SafProjects.Opened files(Locator locator) {
		byte[] zip = shelf.shader(sum(locator));
		if (zip == null) {
			return new SafProjects.Opened(null, null,
					"this shader is no longer on the phone");
		}
		try {
			return new SafProjects.Opened(ZipProjectFiles.of(zip), null, null);
		} catch (ZipProjectFiles.Unusable e) {
			return new SafProjects.Opened(null, null, e.getMessage());
		}
	}

	// A session goes with its ZIP, also one a process that died left without.
	private void letGo(Set<String> open) {
		Map<String, String> sums = new HashMap<>();
		Set<String> keep = new HashSet<>();
		String last = sessions.last();
		for (String id : sessions.ids(Kind.COMMUNITY)) {
			String sum = sum(sessions.locator(id));
			sums.put(id, sum);
			if (open.contains(id) || id.equals(last) ||
					sessions.holdsText(id)) {
				keep.add(sum);
			}
		}
		shelf.letShadersGo(keep);
		for (Map.Entry<String, String> session : sums.entrySet()) {
			if (!keep.contains(session.getValue()) &&
					!shelf.hasShader(session.getValue())) {
				sessions.remove(session.getKey());
			}
		}
	}

	private static String sum(Locator locator) {
		String value = locator.value();
		return value.substring(0, Math.min(SUM, value.length()));
	}

	private static ProjectPath file(Locator locator) {
		return ProjectPath.parse(locator.value().substring(SUM + 1))
				.value();
	}

	// An id is the author and the path of the file that runs, without its
	// ending or, for a folder, without /main.frag, and without the folders
	// of its author's README that it lies in: Wallpapers/Ink/main.frag is
	// shadereditor/Ink (the site's FORMAT.md). So the file is the one whose
	// path ends with that, at a folder's edge. Where there are several, the
	// one with the fewest folders above it, and at the same depth the file
	// itself before a folder's main.frag.
	private static ProjectPath entry(ZipProjectFiles files, String id) {
		ProjectParseResult<ProjectPath> parsed = ProjectPath.parse(
				id.substring(id.indexOf('/') + 1) + ENDING);
		if (!parsed.isSuccess()) {
			return null;
		}
		String file = parsed.value().toString();
		String stem = file.substring(0, file.length() - ENDING.length());
		ProjectPath best = null;
		int bestCost = Integer.MAX_VALUE;
		for (ProjectPath path : files.paths()) {
			String name = path.toString();
			int cost = -1;
			// The site takes the ending in any case.
			int above = nameAt(name, stem.length() + ENDING.length());
			if (above >= 0 && name.startsWith(stem, above) &&
					name.regionMatches(true, above + stem.length(), ENDING,
							0, ENDING.length())) {
				cost = folders(name, above) * 2;
			} else if ((above = nameAt(name, stem.length() + MAIN.length()))
					>= 0 && name.startsWith(stem + MAIN, above)) {
				cost = folders(name, above) * 2 + 1;
			}
			if (cost >= 0 && cost < bestCost) {
				best = path;
				bestCost = cost;
			}
		}
		return best;
	}

	// How many folders name lies in above where its id's part begins.
	private static int folders(String name, int above) {
		int folders = 0;
		for (int i = 0; i < above; ++i) {
			if (name.charAt(i) == '/') {
				++folders;
			}
		}
		return folders;
	}

	// Where the last length characters of name begin, when that is the
	// start of a name or follows a /; else -1.
	private static int nameAt(String name, int length) {
		int from = name.length() - length;
		return from == 0 || from > 0 && name.charAt(from - 1) == '/'
				? from
				: -1;
	}

	private static Site.Failure full(Throwable cause) {
		return new Site.Failure(Site.Failure.Why.STORAGE, "storage is full",
				cause);
	}
}
