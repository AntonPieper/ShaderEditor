package de.markusfisch.android.shadereditor.community;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.ChosenValues;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Recent;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Projects.Shown;
import de.markusfisch.android.shadereditor.project.SafProjects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ZipProjectFiles;

/**
 * The shaders of Community that were opened, each a read-only project
 * over its kept ZIP, with a session as every project has. A session is
 * found by the ZIP's checksum and the shader's id, also an id it had
 * before, which its was says: a newer version of a shader is another
 * project, so unsaved text stays with the text it was typed into, one
 * renamed is the same, and the same ZIP of somebody else is another. Use
 * it on the queue the projects work on, so that what is let go is
 * decided after every text typed before was written; {@link #names} only
 * reads and may be asked from any thread but main.
 */
public final class CommunityShaders {
	private static final int SUM = 64;
	private static final String UNNAMED = "none the list knows by name";
	// What about() writes, and the name of the file with it in a copy.
	private static final Pattern ABOUT = Pattern.compile(
			"(.+)\\r?\\nby (.+)\\r?\\n" +
					"(?:Licence: (.+), as the list says\\r?\\n)?" +
					"From \\S+ as ([^/\\s][^/\\r\\n]*/[^/\\r\\n]+)");
	private static final Pattern NOTE = Pattern.compile(
			"(?i)about(?: (\\d{1,4}))?\\.txt");

	private final ProjectSessions sessions;
	private final Shelf shelf;

	public CommunityShaders(ProjectSessions sessions, Shelf shelf) {
		this.sessions = sessions;
		this.shelf = shelf;
	}

	/**
	 * The session of a shader that was fetched, which shows and runs its
	 * own file, and lets go of what is beyond the last
	 * {@link Shelf#SHADERS}. One that is there already is left as it is
	 * unless show.
	 *
	 * @param open the sessions open now, which are not let go
	 */
	public Shown open(Site.Fetched fetched, Set<String> open, boolean show)
			throws Site.Failure {
		Index.Shader shader = fetched.shader();
		String sum = shader.zip().sha256();
		ZipProjectFiles files;
		ProjectPath entry;
		try {
			files = files(fetched);
			entry = entry(files, shader);
		} catch (Site.Failure e) {
			// Its ZIP was kept when it was fetched, and counts.
			letGo(open);
			throw e;
		}
		if (!shelf.hasShader(sum)) {
			// Let go by an opening between its fetching and now.
			try {
				shelf.putShader(sum, fetched.zip());
			} catch (IOException e) {
				throw full(e);
			}
		}
		Locator at = new Locator(Kind.COMMUNITY, sum + "/" + shader.id());
		String id = sessions.find(at);
		boolean there = id != null;
		// Under an id it had.
		for (String was : shader.was()) {
			String before = id == null ? sessions.find(new Locator(
					Kind.COMMUNITY, sum + "/" + was)) : null;
			if (before != null && sessions.recent(before) != null &&
					sessions.relocate(before, at)) {
				id = before;
				there = true;
			}
		}
		if (id == null) {
			id = sessions.open(at);
		}
		if (id != null && sessions.recent(id) == null) {
			carry(shader, files, id, entry);
		}
		if (id == null || !sessions.remember(id, shader.name(), shader.id(),
				shelf.now()) || (show || !there) &&
				(!sessions.setRunning(id, entry) ||
						!sessions.setShown(id, entry))) {
			throw full(null);
		}
		Set<String> inUse = new HashSet<>(open);
		inUse.add(id);
		// And the version before it, which is offered with it.
		for (Recent version : sessions.recent()) {
			if (isOf(version, shader) &&
					!sum(version.locator()).equals(sum)) {
				inUse.add(version.id());
				break;
			}
		}
		letGo(inUse);
		return new Shown(id, entry, false);
	}

	/**
	 * What the phone holds of a shader. waits: the version opened last is
	 * an older one than its entry's, so there is an update. older is the
	 * session of the version to offer for the entry's: that one if waits,
	 * else one with unsaved text before the one opened last; null where
	 * there is none, and olderChanged whether it holds unsaved text or
	 * values chosen for it. held: anything of it is there, bytes is what
	 * only its ZIPs take, and changed whether any version holds something
	 * of one's own. opened: when each version's session was opened last.
	 */
	public record Versions(Index.Shader shader, boolean waits, String older,
			boolean olderChanged, boolean held, long bytes, boolean changed,
			Map<String, Long> opened) {
	}

	public Versions versions(Index.Shader shader) {
		return versions(shader, sessions.recent());
	}

	/** Those of shaders of which something is on the phone. */
	public List<Versions> held(List<Index.Shader> shaders) {
		List<Recent> recent = sessions.recent();
		List<Versions> held = new ArrayList<>();
		for (Index.Shader shader : shaders) {
			Versions versions = versions(shader, recent);
			if (versions.held()) {
				held.add(versions);
			}
		}
		return held;
	}

	private Versions versions(Index.Shader shader, List<Recent> recent) {
		boolean waits = false;
		boolean first = true;
		boolean changed = false;
		Recent older = null;
		Set<String> sums = new HashSet<>();
		sums.add(shader.zip().sha256());
		Set<String> others = new HashSet<>();
		Map<String, Long> opened = new HashMap<>();
		for (Recent version : recent) {
			if (version.locator().kind() != Kind.COMMUNITY) {
				continue;
			} else if (!isOf(version, shader)) {
				others.add(sum(version.locator()));
				continue;
			}
			String sum = sum(version.locator());
			sums.add(sum);
			opened.put(version.id(), version.opened());
			changed |= holdsOwn(version);
			if (!version.unsaved() && !shelf.hasShader(sum)) {
				continue;
			}
			boolean entry = sum.equals(shader.zip().sha256());
			if (first) {
				first = false;
				waits = !entry;
			}
			if (!entry && (older == null ||
					!waits && version.unsaved() && !older.unsaved())) {
				older = version;
			}
		}
		boolean held = changed;
		long bytes = 0;
		for (String sum : sums) {
			long size = shelf.size(sum);
			held |= size > 0;
			// One another shader has stays.
			bytes += others.contains(sum) ? 0 : size;
		}
		return new Versions(shader, waits, older != null ? older.id() : null,
				older != null && holdsOwn(older), held, bytes, changed,
				opened);
	}

	private boolean holdsOwn(Recent version) {
		return version.unsaved() || sessions.holdsChoices(version.id());
	}

	/**
	 * The session of an older version, shown again and so the one opened
	 * last; null when it is gone.
	 */
	public Shown reopen(String id) {
		ProjectPath runs = sessions.running(id);
		return runs != null && sessions.touch(id, shelf.now())
				? new Shown(id, runs, false)
				: null;
	}

	/**
	 * Every version of the shaders in going goes, what was typed and
	 * chosen too; a ZIP another shader has stays. One of which a version
	 * is among open, or was opened since going was asked for, is wanted
	 * again and left as it is. That is told by its time of opening being
	 * another one, not a later one: the phone's clock may be set.
	 *
	 * @return those that went
	 */
	public List<Index.Shader> remove(List<Versions> going, Set<String> open) {
		List<Recent> recent = sessions.recent();
		List<Index.Shader> removed = new ArrayList<>();
		Set<String> sums = new HashSet<>();
		next:
		for (Versions seen : going) {
			List<Recent> versions = new ArrayList<>();
			for (Recent version : recent) {
				if (!isOf(version, seen.shader())) {
					continue;
				} else if (!Long.valueOf(version.opened()).equals(
						seen.opened().get(version.id())) ||
						open.contains(version.id())) {
					continue next;
				}
				versions.add(version);
			}
			removed.add(seen.shader());
			sums.add(seen.shader().zip().sha256());
			for (Recent version : versions) {
				sums.add(sum(version.locator()));
				sessions.forget(version.id());
			}
		}
		for (Recent other : sessions.recent()) {
			if (other.locator().kind() == Kind.COMMUNITY) {
				sums.remove(sum(other.locator()));
			}
		}
		for (String sum : sums) {
			shelf.drop(sum);
		}
		return removed;
	}

	/**
	 * The shaders of which some version is on the phone: each id with the
	 * name of the one opened last.
	 */
	public static Map<String, String> names(ProjectSessions sessions,
			Shelf shelf) {
		Map<String, String> names = new HashMap<>();
		for (Recent version : sessions.recent()) {
			if (version.locator().kind() == Kind.COMMUNITY &&
					!names.containsKey(version.location()) &&
					(version.unsaved() ||
							shelf.hasShader(sum(version.locator())))) {
				names.put(version.location(), version.name());
			}
		}
		return names;
	}

	private static boolean isOf(Recent session, Index.Shader shader) {
		return session.locator().kind() == Kind.COMMUNITY &&
				shader.ids().contains(session.location());
	}

	// A version not shown before starts with what was chosen for the one
	// opened last: what its running file had goes to the file that runs now,
	// where this version has the old one no more.
	private void carry(Index.Shader shader, ZipProjectFiles files, String id,
			ProjectPath entry) {
		for (Recent other : sessions.recent()) {
			if (isOf(other, shader)) {
				ProjectPath was = sessions.running(other.id());
				ChosenValues.carry(sessions, other.id(), was == null ||
						files.paths().contains(was) ? entry : was, id, entry);
				return;
			}
		}
	}

	/**
	 * A shader that was fetched, as one answer of its own, with no session:
	 * its copy is named as its folder in the app is.
	 */
	public static Projects.Whole whole(Site.Fetched fetched, String site)
			throws Site.Failure {
		Index.Shader shader = fetched.shader();
		ZipProjectFiles files = files(fetched);
		return new Projects.Whole(shader.zip().sha256() + "/" + shader.id(),
				files, entry(files, shader),
				shader.folder().isEmpty() ? shader.name() : shader.folder(),
				about(shader.name(), shader.id(), shader.licence(), site));
	}

	/**
	 * What a copy says of a shader called name the site knows by id: who
	 * made it, licence where the list says one ("" where it is not known)
	 * and where it is from, in the words of its entry only.
	 */
	public static String about(String name, String id, String licence,
			String site) {
		StringBuilder text = new StringBuilder(name).append("\nby ")
				.append(id, 0, Math.max(0, id.indexOf('/'))).append('\n');
		if (!licence.isEmpty()) {
			text.append("Licence: ").append(licence.equals("other")
					? UNNAMED
					: licence).append(", as the list says\n");
		}
		return text.append("From ").append(site).append(" as ").append(id)
				.append('\n').toString();
	}

	/** What {@link #about} says; licence is "" where it is not known. */
	public record Origin(String name, String author, String licence,
			String id) {
	}

	/** What text, the start of an ABOUT.txt, says so, or null. */
	static Origin origin(String text) {
		Matcher said = ABOUT.matcher(text);
		if (!said.lookingAt()) {
			return null;
		}
		String name = Index.clean(said.group(1), Index.NAME);
		String author = Index.clean(said.group(2), Index.NAME);
		String licence = Index.clean(said.group(3), Index.NAME);
		return name.isEmpty() || author.isEmpty() ? null : new Origin(name,
				author, licence.equals(UNNAMED) ? "other" : licence,
				said.group(4));
	}

	/**
	 * Whose shader the files in folder, which has names, are a copy of, by
	 * the name of the file that says so; of a copy of a copy the last first.
	 */
	public static Map<String, Origin> origins(ProjectStore files,
			String folder, List<String> names) {
		Map<Integer, String> notes = new TreeMap<>(Collections.reverseOrder());
		for (String name : names) {
			Matcher note = NOTE.matcher(name);
			if (note.matches()) {
				notes.put(note.group(1) == null ? 1
						: Integer.parseInt(note.group(1)), name);
			}
		}
		Map<String, Origin> origins = new LinkedHashMap<>();
		for (String name : notes.values()) {
			byte[] head = files.head(ProjectPath.of(folder.isEmpty() ? name
					: folder + "/" + name), 4096);
			Origin origin = head == null ? null
					: origin(new String(head, StandardCharsets.UTF_8));
			if (origin != null) {
				origins.put(name, origin);
			}
		}
		return origins;
	}

	/** The checksum of the ZIP a session of it is over. */
	public static String sum(Locator locator) {
		String value = locator.value();
		return value.substring(0, Math.min(SUM, value.length()));
	}

	/**
	 * Lets go of what is beyond the last {@link Shelf#SHADERS}, as an
	 * opening does, once a ZIP came with no session.
	 *
	 * @param open the sessions open now, which are not let go
	 */
	public void trim(Set<String> open) {
		letGo(open);
	}

	/** The files of a session of it, from what is kept, without a request. */
	public SafProjects.Opened files(Locator locator) {
		byte[] zip = shelf.shader(sum(locator));
		if (zip == null) {
			return new SafProjects.Opened(null, null,
					Said.of(Said.Kind.SHADER_GONE));
		}
		try {
			return new SafProjects.Opened(ZipProjectFiles.of(zip), null, null);
		} catch (ZipProjectFiles.Unusable e) {
			return new SafProjects.Opened(null, null, e.said());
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
			// What was chosen for its controls is theirs, as text is.
			if (open.contains(id) || id.equals(last) ||
					sessions.holdsText(id) || sessions.holdsChoices(id)) {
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

	private static ZipProjectFiles files(Site.Fetched fetched)
			throws Site.Failure {
		try {
			return ZipProjectFiles.of(fetched.zip());
		} catch (ZipProjectFiles.Unusable e) {
			throw new Site.Failure(Site.Failure.Why.UNUSABLE, e.said(), e);
		}
	}

	// The file of the ZIP that runs is the one the site names; every
	// action takes it from here, and nothing is guessed.
	private static ProjectPath entry(ZipProjectFiles files,
			Index.Shader shader) throws Site.Failure {
		ProjectParseResult<ProjectPath> parsed = ProjectPath.parse(
				shader.entry());
		if (!parsed.isSuccess() || !files.paths().contains(parsed.value())) {
			throw new Site.Failure(Site.Failure.Why.UNUSABLE,
					"it has no file for " + shader.id(), null);
		}
		return parsed.value();
	}

	private static Site.Failure full(Throwable cause) {
		return new Site.Failure(Site.Failure.Why.STORAGE, "storage is full",
				cause);
	}
}
