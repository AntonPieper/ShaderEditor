package de.markusfisch.android.shadereditor.community;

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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Every shader of the site, in one list.
 *
 * What is stored stands at once. The site is asked when somebody goes in
 * and the list was never stored or is older than {@link #DAY_MS}, never
 * by looking at the first level. Going into Community also asks whether
 * the site can be reached, however new the list is. What comes in is listed apart from what stands until
 * somebody looks anew, the first list too, and an answer that is no list
 * of the site costs nothing that stands. That the site could not be
 * reached is remembered until it is asked again.
 *
 * Call it on the main thread, where it answers too. Lists are read and
 * sorted on the executor.
 */
public final class Catalog {
	/** How old the list may be that is not asked for again. */
	public static final long DAY_MS = 24 * 60 * 60 * 1000L;

	public enum Order {
		LIKES, NEWEST, NAME
	}

	/** What it works with, opened on the executor when first needed. */
	public record Opened(Site site, Shelf shelf) {
	}

	public interface Opening {
		Opened open();
	}

	private interface Loaded {
		void loaded(All all, Site.Failure failure);
	}

	// The list as it was read once; byWas: each old id, what it leads to.
	private record All(Site site, long at,
			Map<Order, List<Index.Shader>> ordered,
			Map<String, Index.Shader> byId, Map<String, Index.Shader> byWas,
			Set<String> kept, String report) {
		Index.Shader find(String id) {
			Index.Shader shader = byId.get(id);
			return shader != null ? shader : byWas.get(id);
		}
	}

	private final Opening opening;
	private final Executor threads;
	private final Executor main;
	// The checksums of the shaders found or brought to the phone.
	private final Set<String> kept = new HashSet<>();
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
	private boolean reading;
	private boolean asking;
	// Somebody went in, so whether the site can be reached is to be asked;
	// and it is being asked.
	private boolean reach;
	private boolean probing;
	private Site.Failure failure;
	// Whether the site could not be reached when somebody looked, or when
	// it was asked: not when something else failed since.
	private boolean gone;
	// What waits for what is stored to be read.
	private final List<Runnable> waiting = new ArrayList<>();

	public Catalog(Opening opening, Executor threads, Executor main) {
		this.opening = opening;
		this.threads = threads;
		this.main = main;
	}

	/** Who is told that something below is different; one at a time. */
	public void setListener(Runnable changed) {
		this.changed = changed;
	}

	/**
	 * Somebody looks anew: all that is known stands, in order.
	 *
	 * @param entered whether they went in, so that the site may be asked
	 *                for what was never stored, and whether it can be
	 *                reached again
	 */
	public void look(boolean entered) {
		stands = all;
		gone = isOffline();
		if (!entered) {
			if (!isOffline()) {
				failure = null;
			}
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
	 * Somebody goes into Community: {@link #look} and, however new the
	 * list is, whether the site can be reached is asked.
	 */
	public void enter() {
		reach = true;
		look(true);
	}

	// Shaders come to the phone and are let go without the list being read.
	private void recount() {
		All list = all;
		if (list == null) {
			return;
		}
		Set<String> had = new HashSet<>(kept);
		threads.execute(() -> {
			Set<String> there = kept(opened.shelf(), list.byId().values());
			Set<String> gone = new HashSet<>(had);
			gone.removeAll(there);
			if (!gone.isEmpty() || !had.containsAll(there)) {
				main.execute(() -> {
					kept.removeAll(gone);
					kept.addAll(there);
					changed();
				});
			}
		});
	}

	private static Set<String> kept(Shelf shelf,
			Iterable<Index.Shader> shaders) {
		Set<String> kept = new HashSet<>();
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

	/** Whether there is any shader of the site to show. */
	public boolean isKnown() {
		return all != null && !all.byId().isEmpty();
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

	/** Whether what is stored is being read. */
	public boolean isReading() {
		return reading;
	}

	public boolean isAsking() {
		return asking;
	}

	boolean isProbing() {
		return probing;
	}

	/** Why the site gave nothing newer when it was asked last, or null. */
	public Site.Failure failure() {
		return failure;
	}

	/** Whether the site could not be reached when it was asked last. */
	public boolean isOffline() {
		return failure != null && failure.why() == Site.Failure.Why.OFFLINE;
	}

	/**
	 * Whether only what is on the phone is to be listed: the site could
	 * not be reached when somebody looked or asked, or there is no list.
	 * What stands when it is lost later stays.
	 */
	public boolean isStranded() {
		return isOffline() && (gone || !isKnown());
	}

	/** Whether anybody liked any of what stands: else likes order nothing. */
	public boolean isLiked() {
		return stands != null && !stands.byId().isEmpty() &&
				stands.ordered().get(Order.LIKES).get(0).likes() > 0;
	}

	/** Takes why the site did not give something else, or null: it did. */
	public void setFailure(Site.Failure failure) {
		this.failure = failure;
		changed();
	}

	/** Whether shader is on the phone. */
	public boolean isKept(Index.Shader shader) {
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
		}
	}

	// Only when somebody went in: for the list once it is old, and for
	// the drawer, else only whether the site can be reached.
	private void ask() {
		boolean wanted = entered;
		boolean there = reach;
		entered = false;
		reach = false;
		if (asking || !wanted) {
			return;
		} else if (isOld(all != null ? all.at() : 0)) {
			send();
		} else if (there && !probing) {
			probe();
		}
	}

	// One short answer. Until it comes, what is known stays, a failure too.
	private void probe() {
		probing = true;
		opened.site().reach((front, problem) -> {
			Site.Failure down = front != null
					? front.got().offline()
					: problem;
			main.execute(() -> {
				probing = false;
				answered(down);
			});
		});
	}

	private void answered(Site.Failure why) {
		gone = why != null && why.why() == Site.Failure.Why.OFFLINE;
		setFailure(why);
	}

	/**
	 * Asks the site for the list now, whatever the age of what stands:
	 * a link names a shader the list of this morning may not have yet.
	 * (A file the site gave in the last {@link Shelf#FRESH_MS} is
	 * current for it, as for any asking.) Nothing happens while it is
	 * being asked, or before it was read.
	 */
	public void askNow() {
		if (opened != null && !asking) {
			send();
		}
	}

	private void send() {
		asking = true;
		load(opened, opened.site(), (now, why) -> {
			asking = false;
			know(why == null ? now : null);
			if (seen == null) {
				// The first visit, which finds nothing new in all of it.
				see(all);
			}
			answered(why);
		});
	}

	// The list from site, and why it is not newer or there is none.
	private void load(Opened with, Site site, Loaded done) {
		site.front((front, problem) -> {
			Site.Failure down = front != null
					? front.got().offline()
					: problem;
			if (site == with.site()) {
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
							? read(with.site().at(from.root()), with.shelf(), got,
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

	// Every id the shader the site knows by id has or had, id itself too.
	private Set<String> ids(String id) {
		Set<String> ids = new HashSet<>();
		ids.add(id);
		for (All list : new All[]{stands, all}) {
			Index.Shader shader = list != null ? list.find(id) : null;
			if (shader != null) {
				ids.add(shader.id());
				ids.addAll(shader.was());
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

	// Also after a clock was set back, or the list would never be.
	private boolean isOld(long at) {
		long age = opened.shelf().now() - at;
		return age < 0 || age >= DAY_MS;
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
	private static All read(Site site, Shelf shelf, Site.Got got,
			String report) throws Index.Unreadable {
		if (got.offline() != null && !Index.saysEntry(got.bytes())) {
			return null;
		}
		Map<String, Index.Shader> byId = new HashMap<>();
		Map<String, Index.Shader> byWas = new HashMap<>();
		List<Index.Shader> newest = new ArrayList<>();
		for (Index.Shader shader : Index.all(new String(got.bytes(),
				StandardCharsets.UTF_8), site.root())) {
			if (byId.put(shader.id(), shader) == null) {
				newest.add(shader);
				for (String was : shader.was()) {
					if (!byWas.containsKey(was)) {
						byWas.put(was, shader);
					}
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
		return new All(site, got.at(), ordered, byId, byWas,
				kept(shelf, newest), report);
	}
}
