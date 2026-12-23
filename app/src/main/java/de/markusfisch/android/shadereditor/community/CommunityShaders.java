package de.markusfisch.android.shadereditor.community;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ChosenValues;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Recent;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Projects.Shown;
import de.markusfisch.android.shadereditor.project.SafProjects;
import de.markusfisch.android.shadereditor.project.ZipProjectFiles;

/**
 * The shaders of Community that were opened, each a read-only project
 * over its kept ZIP, with a session as every project has. A session is
 * found by the ZIP's checksum and the shader's id, also an id it had
 * before, which its was says: a newer version of a shader is another
 * project, so unsaved text stays with the text it was typed into, one
 * renamed is the same, and the same ZIP of somebody else is another. Use
 * it on the queue the projects work on, so that what is let go is
 * decided after every text typed before was written; {@link #ids} only
 * reads and may be asked from any thread but main.
 */
public final class CommunityShaders {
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
		// Under an id it had, or as builds before kept it: under the
		// checksum and the file that runs, which the same ZIP of somebody
		// else has too, so whose it was decides.
		List<String> earlier = new ArrayList<>(shader.was());
		earlier.add(entry.toString());
		for (String key : earlier) {
			String before = id == null ? sessions.find(new Locator(
					Kind.COMMUNITY, sum + "/" + key)) : null;
			Recent recent = before != null ? sessions.recent(before) : null;
			if (recent != null && (recent.location().equals(shader.id()) ||
					shader.was().contains(recent.location())) &&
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
		letGo(inUse);
		return new Shown(id, entry, false);
	}

	/**
	 * What the phone holds of a shader beside the version its entry names.
	 * waits: the version opened last is an older one, so there is an update.
	 * older is the session of the version to offer for the entry's: that
	 * one if waits, else one with unsaved text before the one opened last;
	 * null where there is none. changed: it holds unsaved text or values
	 * chosen for it.
	 */
	public record Versions(boolean waits, String older, boolean changed) {
	}

	public Versions versions(Index.Shader shader) {
		boolean waits = false;
		boolean first = true;
		Recent older = null;
		for (Recent version : sessions.recent()) {
			if (!isOf(version, shader) || !version.unsaved() &&
					!shelf.hasShader(sum(version.locator()))) {
				continue;
			}
			boolean entry = sum(version.locator())
					.equals(shader.zip().sha256());
			if (first) {
				first = false;
				waits = !entry;
			}
			if (!entry && (older == null ||
					!waits && version.unsaved() && !older.unsaved())) {
				older = version;
			}
		}
		return new Versions(waits, older != null ? older.id() : null,
				older != null && (older.unsaved() ||
						sessions.holdsChoices(older.id())));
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
	 * What is on the phone of a shader: the bytes of the ZIPs of its
	 * versions, and whether one holds unsaved text or chosen values.
	 */
	public record Held(Index.Shader shader, long bytes, boolean changed) {
	}

	/** Those of shaders of which something is on the phone. */
	public List<Held> held(List<Index.Shader> shaders) {
		List<Recent> recent = sessions.recent();
		List<Held> held = new ArrayList<>();
		for (Index.Shader shader : shaders) {
			Set<String> sums = new HashSet<>();
			sums.add(shader.zip().sha256());
			boolean changed = false;
			for (Recent version : recent) {
				if (isOf(version, shader)) {
					sums.add(sum(version.locator()));
					changed |= version.unsaved() ||
							sessions.holdsChoices(version.id());
				}
			}
			long bytes = 0;
			for (String sum : sums) {
				bytes += shelf.size(sum);
			}
			if (bytes > 0 || changed) {
				held.add(new Held(shader, bytes, changed));
			}
		}
		return held;
	}

	/**
	 * Every version of shaders goes, what was typed and chosen too; a ZIP
	 * another shader has stays.
	 */
	public void remove(List<Index.Shader> shaders) {
		Set<String> sums = new HashSet<>();
		for (Index.Shader shader : shaders) {
			sums.add(shader.zip().sha256());
			for (Recent version : sessions.recent()) {
				if (isOf(version, shader)) {
					sums.add(sum(version.locator()));
					sessions.forget(version.id());
				}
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
	}

	/** The ids of the shaders of which some version is on the phone. */
	public static Set<String> ids(ProjectSessions sessions, Shelf shelf) {
		Set<String> ids = new HashSet<>();
		for (Recent version : sessions.recent()) {
			if (version.locator().kind() == Kind.COMMUNITY &&
					(version.unsaved() ||
							shelf.hasShader(sum(version.locator())))) {
				ids.add(version.location());
			}
		}
		return ids;
	}

	private static boolean isOf(Recent session, Index.Shader shader) {
		return session.locator().kind() == Kind.COMMUNITY &&
				(session.location().equals(shader.id()) ||
						shader.was().contains(session.location()));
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
					? "none the list knows by name"
					: licence).append(", as the list says\n");
		}
		return text.append("From ").append(site).append(" as ").append(id)
				.append('\n').toString();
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
			throw new Site.Failure(Site.Failure.Why.UNUSABLE, e.getMessage(),
					e);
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
