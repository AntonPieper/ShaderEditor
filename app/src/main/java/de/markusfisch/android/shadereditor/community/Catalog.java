package de.markusfisch.android.shadereditor.community;

import androidx.core.util.Supplier;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Every shader of the site, in one list.
 *
 * What is stored stands at once. The site is asked when somebody goes in,
 * once per opening of the drawer (again after no answer), never by looking
 * at the first level. What comes in is listed apart from what stands until
 * somebody looks anew, the first list too, and an answer that is no list
 * of the site costs nothing that stands.
 *
 * Whether there is a connection is not learned from the site: it is read
 * from {@link Connection} when somebody looks, and holds until they look
 * again.
 *
 * Call it on the main thread, where it answers too. Lists are read and
 * sorted on the executor.
 */
public final class Catalog {
	public enum Order {
		LIKES, NEWEST, NAME
	}

	/**
	 * What it works with, opened on the executor when first needed. own:
	 * the shaders of which some version is on the phone, each id with its
	 * name, asked off the main thread.
	 */
	public record Opened(Site site, Shelf shelf,
			Supplier<Map<String, String>> own) {
	}

	/** What a reload brought. */
	public interface Reloaded {
		/**
		 * The shaders that are new and how many on the phone have an
		 * update; null and 0 where the site gave no answer or nothing
		 * stood before.
		 */
		void reloaded(List<Index.Shader> fresh, int updates);
	}

	public interface Opening {
		Opened open();
	}

	/** Whether there is a connection now, which is the system's to say. */
	public interface Connection {
		boolean isThere();
	}

	private interface Loaded {
		void loaded(All all, Site.Failure failure);
	}

	// The list as it was read once; byWas: each old id, what it leads to.
	// reused: the was of the shaders that had an id another shader has now.
	private record All(Site site,
			Map<Order, List<Index.Shader>> ordered,
			Map<String, Index.Shader> byId, Map<String, Index.Shader> byWas,
			Map<String, List<String>> reused, Set<String> kept,
			Map<String, String> own, String report,
			List<Index.ListedLibrary> libraries) {
		Index.Shader find(String id) {
			Index.Shader shader = byId.get(id);
			return shader != null ? shader : byWas.get(id);
		}
	}

	private final Opening opening;
	private final Executor threads;
	private final Executor main;
	private final Connection connection;
	// What is on the phone: the checksums of the listed versions found or
	// brought there, and the ids of those there is any version of.
	private final Set<String> kept = new HashSet<>();
	// The ids of the shaders about to be removed: listed as gone already.
	private final Set<String> leaving = new HashSet<>();
	// Counts what was removed: what was counted before is out of date.
	private int removals;
	// What those of kept that are ids are called.
	private final Map<String, String> names = new HashMap<>();
	private Runnable changed;
	private Opened opened;
	private All all;
	// What was known when somebody looked last.
	private All stands;
	// The ids shown so far, and when the drawer opened; null before there
	// were any. What of stands is not in before is new.
	private Set<String> seen;
	private Set<String> before;
	private List<Index.Shader> news = List.of();
	private boolean entered;
	// Whether the site answered since the drawer was opened.
	private boolean answered;
	private boolean reading;
	// Who waits for the answer to a reload.
	private Reloaded reloading;
	private boolean asking;
	private Site.Failure failure;
	// Counts the looks and the answers that came: what was asked before
	// the last of them and fails after it greys nothing.
	private int since;
	private boolean overtaken;
	// Whether there was no connection when somebody looked last.
	private boolean offline;
	// What waits for what is stored to be read.
	private final List<Runnable> waiting = new ArrayList<>();

	public Catalog(Opening opening, Connection connection, Executor threads,
			Executor main) {
		this.opening = opening;
		this.connection = connection;
		this.threads = threads;
		this.main = main;
	}

	/** Who is told that something below is different; one at a time. */
	public void setListener(Runnable changed) {
		this.changed = changed;
	}

	/** The drawer is opened: going in asks the site once more. */
	public void reopen() {
		answered = false;
	}

	/**
	 * Somebody looks anew: all that is known stands, in order.
	 *
	 * @param entered whether they went in, so that the site may be asked
	 */
	public void look(boolean entered) {
		stands = all;
		offline = !connection.isThere();
		failure = null;
		++since;
		if (!entered) {
			before = seen;
		}
		findNews();
		this.entered |= entered;
		if (opened != null) {
			recount();
			ask();
		} else if (!reading) {
			reading = true;
			threads.execute(() -> {
				Opened with = opening.open();
				Shelf.Stored shown = with.shelf().read(Shelf.SEEN);
				load(with, with.site().stored(), (found, why) -> {
					reading = false;
					opened = with;
					know(found);
					stands = found;
					seen = before = shown != null
							? new HashSet<>(Arrays.asList(new String(
									shown.bytes(), StandardCharsets.UTF_8)
									.split("\n")))
							: null;
					findNews();
					ask();
					changed();
					List<Runnable> then = new ArrayList<>(waiting);
					waiting.clear();
					for (Runnable run : then) {
						run.run();
					}
				});
			});
		}
	}

	/**
	 * Somebody searches: with a connection the site is asked for the list
	 * as when they go into Community, so only where there is none or it is
	 * old, and once for an opening of the drawer. Nothing that stands
	 * changes.
	 */
	public void search() {
		read(() -> {
			if (connection.isThere()) {
				entered = true;
				ask();
			}
		});
	}

	/** Another one whenever the list was read anew; null before. */
	public Object list() {
		return all;
	}

	/**
	 * Somebody asks for it anew: the site is asked at once, and what it
	 * answers stands, new ones and updates with it.
	 */
	public void reload(Reloaded done) {
		read(() -> {
			offline = !connection.isThere();
			failure = null;
			++since;
			recount();
			reloading = done;
			if (!asking) {
				send(opened.site().asking());
			}
			changed();
		});
	}

	private void reloaded(Site.Failure why) {
		Reloaded done = reloading;
		if (done == null) {
			return;
		}
		reloading = null;
		List<Index.Shader> fresh = null;
		int updates = 0;
		if (why == null) {
			if (stands != null) {
				fresh = new ArrayList<>();
				for (Index.Shader shader : all.byId().values()) {
					// The one that stood, under the id it has or had.
					Index.Shader had = null;
					for (String id : shader.ids()) {
						had = had != null ? had : stands.byId().get(id);
					}
					if (isHidden(shader)) {
						continue;
					} else if (had == null) {
						fresh.add(shader);
					} else if (!had.zip().sha256()
							.equals(shader.zip().sha256()) && isKept(shader)) {
						++updates;
					}
				}
			}
			stands = all;
			findNews();
		}
		changed();
		done.reloaded(fresh, updates);
	}

	// Shaders come to the phone and are let go without the list being read.
	private void recount() {
		All list = all;
		if (list == null) {
			return;
		}
		Set<String> had = new HashSet<>(kept);
		int asked = removals;
		threads.execute(() -> {
			Map<String, String> own = opened.own().get();
			Set<String> there = kept(opened.shelf(), own,
					list.byId().values());
			Set<String> gone = new HashSet<>(had);
			gone.removeAll(there);
			if (!gone.isEmpty() || !had.containsAll(there)) {
				main.execute(() -> {
					if (asked != removals) {
						recount();
						return;
					}
					kept.removeAll(gone);
					kept.addAll(there);
					names.putAll(own);
					changed();
				});
			}
		});
	}

	private static Set<String> kept(Shelf shelf, Map<String, String> own,
			Iterable<Index.Shader> shaders) {
		Set<String> kept = new HashSet<>(own.keySet());
		for (Index.Shader shader : shaders) {
			if (shelf.hasShader(shader.zip().sha256())) {
				kept.add(shader.zip().sha256());
			}
		}
		return kept;
	}

	/** What stands of subject, or of all for null. */
	public List<Index.Shader> standing(Order order, String subject) {
		return of(stands, order, subject, Set.of());
	}

	/** What came in since somebody looked. */
	public List<Index.Shader> later(Order order, String subject) {
		return all == stands
				? List.of()
				: of(all, order, subject, stands != null
						? stands.byId().keySet()
						: Set.of());
	}

	/**
	 * What stands that nobody was shown before the drawer was opened,
	 * newest first: the same until it is opened again.
	 */
	public List<Index.Shader> news() {
		return news;
	}

	public interface Wanted {
		boolean is(Index.Shader shader);
	}

	/**
	 * The newest of what stands and of what came in since, at most this
	 * many that wanted takes: for a few, not all of them are looked at.
	 */
	public List<Index.Shader> newest(int most, Wanted wanted) {
		List<Index.Shader> newest = new ArrayList<>();
		for (All list : new All[]{stands, all == stands ? null : all}) {
			if (list == null) {
				continue;
			}
			for (Index.Shader shader : list.ordered().get(Order.NEWEST)) {
				if (newest.size() == most) {
					return newest;
				} else if ((list == stands || stands == null ||
						!stands.byId().containsKey(shader.id())) &&
						wanted.is(shader) && !isHidden(shader)) {
					newest.add(shader);
				}
			}
		}
		return newest;
	}

	/** The libraries of the newest list, without what is hidden. */
	public List<Index.ListedLibrary> libraries() {
		List<Index.ListedLibrary> libraries = new ArrayList<>();
		if (all != null) {
			for (Index.ListedLibrary library : all.libraries()) {
				Set<String> hidden = new HashSet<>(library.was());
				hidden.add(library.id());
				for (String id : new ArrayList<>(hidden)) {
					hidden.add(id.substring(0, id.indexOf('/')));
				}
				if (!isAnyHidden(hidden)) {
					libraries.add(library);
				}
			}
		}
		return libraries;
	}

	/** What stands is shown now: the next time it is not new. */
	public void see() {
		see(stands);
	}

	private void see(All shown) {
		if (shown != null && (seen == null ||
				!seen.containsAll(shown.byId().keySet()))) {
			seen = shown.byId().keySet();
			byte[] ids = String.join("\n", seen)
					.getBytes(StandardCharsets.UTF_8);
			threads.execute(() -> {
				try {
					opened.shelf().write(Shelf.SEEN, ids, null);
				} catch (IOException e) {
					// Then they are new once more.
				}
			});
		}
	}

	private void findNews() {
		news = before != null
				? of(stands, Order.NEWEST, null, before)
				: List.of();
	}

	/**
	 * Whether somebody looked already, also while what is stored is still
	 * being read.
	 */
	public boolean isLooked() {
		return reading || opened != null;
	}

	/** Whether there is any shader of the site to show. */
	public boolean isKnown() {
		return all != null && !all.byId().isEmpty();
	}

	/**
	 * Whether the list has a shader from the repository at address, or from
	 * a folder of it.
	 */
	public boolean lists(String address) {
		if (all != null) {
			String wanted = address.toLowerCase(Locale.ROOT) + "/";
			for (Index.Shader shader : all.byId().values()) {
				if (shader.talk() == null) {
					continue;
				}
				// As the author wrote it, which git clone takes too.
				String listed = shader.talk().toLowerCase(Locale.ROOT)
						.replaceFirst("[?#].*", "")
						.replaceFirst("\\.git(?=/|$)", "");
				if ((listed + "/").startsWith(wanted)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * The shader the site knows by id, also by an id it had before, which
	 * its was says; null when no list has it. One that stands is what it
	 * was when somebody looked, unless it has another id since.
	 */
	public Index.Shader find(String id) {
		Index.Shader shader = stands != null ? stands.byId().get(id) : null;
		if (all != null && (shader == null || !all.byId().containsKey(id))) {
			Index.Shader now = all.find(id);
			shader = now != null ? now : shader;
		}
		return shader == null && stands != null ? stands.find(id) : shader;
	}

	/**
	 * The newest entry known for id, also one that came in since somebody
	 * looked: what a tap takes.
	 */
	public Index.Shader latest(String id) {
		Index.Shader now = all != null ? all.find(id) : null;
		return now != null ? now : find(id);
	}

	/** Whether what is stored is being read. */
	public boolean isReading() {
		return reading;
	}

	public boolean isAsking() {
		return asking;
	}

	/** Whether the site answered since the drawer was opened. */
	public boolean isAnswered() {
		return answered;
	}

	/** Why the site gave nothing newer when it was asked last, or null. */
	public Site.Failure failure() {
		return failure;
	}

	/**
	 * Whether there was no connection when somebody looked last: then only
	 * what is on the phone is listed.
	 */
	public boolean isOffline() {
		return offline;
	}

	/** Whether the site gave no answer when it was last asked for one. */
	public boolean isUnreached() {
		return !overtaken && failure != null &&
				failure.why() == Site.Failure.Why.OFFLINE;
	}

	/** Whether anybody liked any of what stands: else likes order nothing. */
	public boolean isLiked() {
		return stands != null && !stands.byId().isEmpty() &&
				stands.ordered().get(Order.LIKES).get(0).likes() > 0;
	}

	/** Takes why the site did not give something else, or null: it did. */
	public void setFailure(Site.Failure failure) {
		setFailure(failure, false);
	}

	private void setFailure(Site.Failure failure, boolean late) {
		if (failure == null) {
			++since;
		}
		overtaken = late;
		this.failure = failure;
		changed();
	}

	/** Whether some version of shader is on the phone. */
	public boolean isKept(Index.Shader shader) {
		return !isLeaving(shader) && (isHere(shader) ||
				!Collections.disjoint(kept, shader.ids()));
	}

	/** Whether there is something of it to remove, and it is not leaving. */
	public boolean isRemovable(CommunityShaders.Versions versions) {
		return versions.held() && !isLeaving(versions.shader());
	}

	/** Whether shader is about to be removed. */
	public boolean isLeaving(Index.Shader shader) {
		return !Collections.disjoint(leaving, shader.ids());
	}

	/** Shader is about to be removed; nothing of it is touched yet. */
	public void leave(Index.Shader shader) {
		leaving.add(shader.id());
	}

	/** Shader stays after all. */
	public void stay(Index.Shader shader) {
		leaving.removeAll(shader.ids());
	}

	/** What was about to be removed stays. */
	public void stayAll() {
		leaving.clear();
	}

	/** The shaders in removed were removed from the phone. */
	public void left(List<Index.Shader> removed) {
		++removals;
		for (Index.Shader shader : removed) {
			stay(shader);
			kept.removeAll(shader.ids());
			kept.remove(shader.zip().sha256());
		}
		// A ZIP another shader has is still there.
		recount();
	}

	/** Whether the version this entry names is on the phone. */
	public boolean isHere(Index.Shader shader) {
		return kept.contains(shader.zip().sha256());
	}

	/** Takes that shader is on the phone now. */
	public void keep(Index.Shader shader) {
		kept.add(shader.zip().sha256());
	}

	/** The site the list is from. */
	public Site site() {
		return all != null ? all.site() : opened.site();
	}

	private void changed() {
		if (changed != null) {
			changed.run();
		}
	}

	private void know(All now) {
		if (now != null) {
			all = now;
			kept.addAll(now.kept());
			names.putAll(now.own());
		}
	}

	// Only when somebody went in.
	private void ask() {
		boolean wanted = entered;
		entered = false;
		if (asking || !wanted || answered) {
			return;
		}
		send(opened.site());
	}

	/**
	 * Asks the site for the list now, whatever the age of what stands:
	 * a link names a shader the list of this morning may not have yet.
	 * No stored file answers for the site, however new: else a shader
	 * would be said to be gone where nothing was asked. Nothing happens
	 * while it is being asked, or before it was read.
	 */
	public void askNow() {
		if (opened != null && !asking) {
			send(opened.site().asking());
		}
	}

	private void send(Site site) {
		asking = true;
		int asked = since;
		int removed = removals;
		load(opened, site, (now, why) -> {
			asking = false;
			answered |= why == null;
			know(why == null ? now : null);
			if (removed != removals) {
				recount();
			}
			if (seen == null) {
				// The first visit, which finds nothing new in all of it.
				see(all);
			}
			setFailure(why, asked != since);
			reloaded(why);
		});
	}

	// The list from site, and why it is not newer or there is none.
	private void load(Opened with, Site site, Loaded done) {
		site.front((front, problem) -> {
			Site.Failure down = front != null
					? front.got().offline()
					: problem;
			if (site == with.site() || site.asking) {
				if (down != null) {
					// The list would wait as long for the same.
					main.execute(() -> done.loaded(null, down));
					return;
				}
			}
			Site from = front != null ? front.site() : site;
			String report = front != null ? front.home().report() : null;
			from.get(from.file("all.json"), Site.Kind.SEARCH,
					(got, failed) -> {
				All all = null;
				Site.Failure why = got != null ? got.offline() : failed;
				try {
					all = got != null
							? read(with.site().at(from.root()), with, got,
									report)
							: null;
				} catch (Index.Unreadable e) {
					why = Site.Failure.unreadable(e);
				}
				All found = all;
				Site.Failure failure = why;
				main.execute(() -> done.loaded(found, failure));
			});
		});
	}

	/** Whether something of the list is hidden. */
	public boolean hidesAny() {
		if (all != null) {
			for (Index.Shader shader : all.byId().values()) {
				if (isHidden(shader)) {
					return true;
				}
			}
		}
		return false;
	}

	/** See {@link #isHidden(String)}. */
	public boolean isHidden(Index.Shader shader) {
		return isHidden(shader.id());
	}

	/**
	 * Whether the shader the site knows by id was hidden, or everything by
	 * its author, under any id it has or had: each list's entry of it and
	 * its was say which, whichever came first.
	 */
	public boolean isHidden(String id) {
		if (opened == null) {
			return false;
		}
		Shelf shelf = opened.shelf();
		for (String one : ids(id)) {
			if (shelf.isHidden(one) ||
					shelf.isHidden(one.substring(0, Math.max(0,
							one.indexOf('/'))))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * What is on the phone and in no list, as when its author took it off
	 * the site: by the name it was opened under.
	 */
	public List<Index.Shader> unlisted() {
		List<Index.Shader> unlisted = new ArrayList<>();
		for (Map.Entry<String, String> own : names.entrySet()) {
			Index.Shader shader = Index.Shader.unlisted(own.getKey(),
					own.getValue());
			if (find(shader.id()) == null && isKept(shader) &&
					!isHidden(shader)) {
				unlisted.add(shader);
			}
		}
		Collections.sort(unlisted, (a, b) ->
				a.name().compareToIgnoreCase(b.name()));
		return unlisted;
	}

	// Every id the shader the site knows by id has or had, id itself too.
	private Set<String> ids(String id) {
		Set<String> ids = new HashSet<>();
		ids.add(id);
		for (All list : new All[]{stands, all}) {
			Index.Shader shader = list != null ? list.find(id) : null;
			if (shader != null) {
				ids.add(shader.id());
				ids.addAll(shader.was());
				List<String> reused = list.reused().get(shader.id());
				if (reused != null) {
					ids.addAll(reused);
				}
			}
		}
		return ids;
	}

	public interface Hidden {
		/**
		 * Whether the disk took it, else nothing changed, and whether it
		 * changed anything: it may have been so before.
		 */
		void hidden(boolean taken, boolean changed);
	}

	/**
	 * Hides what, an author or the id of a shader, in every list from
	 * now on, or shows it again, once what is stored was read. A shader
	 * hidden under an id it had is not hidden once more.
	 */
	public void hide(String what, boolean hide, Hidden done) {
		read(() -> {
			Set<String> ids = ids(what);
			threads.execute(() -> {
				boolean taken;
				boolean changed;
				try {
					changed = hide
							? !isAnyHidden(ids) && opened.shelf().hide(what)
							: opened.shelf().unhide(what);
					taken = true;
				} catch (IOException e) {
					taken = false;
					changed = false;
				}
				boolean answer = taken;
				boolean different = changed;
				main.execute(() -> {
					findNews();
					changed();
					done.hidden(answer, different);
				});
			});
		});
	}

	private boolean isAnyHidden(Set<String> ids) {
		for (String id : ids) {
			if (opened.shelf().isHidden(id)) {
				return true;
			}
		}
		return false;
	}

	/** Runs then once what is stored was read, reading it if not yet. */
	public void read(Runnable then) {
		if (opened != null) {
			then.run();
			return;
		}
		waiting.add(then);
		look(false);
	}

	/** Where the shader the site knows by id is reported, or null. */
	public String report(String id) {
		String report = all != null ? all.report() : null;
		try {
			return report == null ? null : report.replace("{id}",
					URLEncoder.encode(id, "UTF-8").replace("+", "%20"));
		} catch (UnsupportedEncodingException e) {
			return null;
		}
	}

	private List<Index.Shader> of(All all, Order order,
			String subject, Set<String> but) {
		List<Index.Shader> shaders = new ArrayList<>();
		if (all != null) {
			for (Index.Shader shader : all.ordered().get(order)) {
				if ((subject == null || subject.equals(shader.subject())) &&
						!but.contains(shader.id()) && !isHidden(shader)) {
					shaders.add(shader);
				}
			}
		}
		return shaders;
	}

	// null for a stored list of before the site said which file of a
	// shader runs: none of it opens, so it is asked for again first.
	private static All read(Site site, Opened with, Site.Got got,
			String report) throws Index.Unreadable {
		if (got.offline() != null && !Index.saysEntry(got.bytes())) {
			return null;
		}
		String text = new String(got.bytes(), StandardCharsets.UTF_8);
		Index.Listed all = Index.all(text, site.root());
		List<Index.Shader> listed = all.shaders();
		Set<String> ids = new HashSet<>();
		for (Index.Shader shader : listed) {
			ids.add(shader.id());
		}
		Map<String, Index.Shader> byId = new HashMap<>();
		Map<String, Index.Shader> byWas = new HashMap<>();
		Map<String, List<String>> reused = new HashMap<>();
		List<Index.Shader> newest = new ArrayList<>();
		for (Index.Shader shader : listed) {
			if (byId.containsKey(shader.id())) {
				continue;
			}
			// An id that is a shader of its own now is no earlier one of
			// another: what is on the phone under it is that shader's.
			List<String> was = new ArrayList<>(shader.was());
			if (was.removeAll(ids)) {
				reused.put(shader.id(), shader.was());
				shader = shader.withWas(was);
			}
			byId.put(shader.id(), shader);
			newest.add(shader);
			for (String old : was) {
				if (!byWas.containsKey(old)) {
					byWas.put(old, shader);
				}
			}
		}
		// Equals stay as they are: newest first.
		List<Index.Shader> likes = new ArrayList<>(newest);
		Collections.sort(likes, (a, b) ->
				Integer.compare(b.likes(), a.likes()));
		List<Index.Shader> name = new ArrayList<>(newest);
		Collections.sort(name, (a, b) ->
				a.name().compareToIgnoreCase(b.name()));
		Map<Order, List<Index.Shader>> ordered = new EnumMap<>(Order.class);
		ordered.put(Order.LIKES, likes);
		ordered.put(Order.NEWEST, newest);
		ordered.put(Order.NAME, name);
		Map<String, String> own = with.own().get();
		return new All(site, ordered, byId, byWas, reused,
				kept(with.shelf(), own, newest), own, report,
				all.libraries());
	}
}
