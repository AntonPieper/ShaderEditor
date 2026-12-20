package de.markusfisch.android.shadereditor.community;

import java.io.IOException;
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
 * and the list was never stored or is older than {@link #DAY_MS}; once
 * it is stored, also by itself, but no more than once a day, whether it
 * answers or not. The first list stands as soon as it is there; what
 * comes in over one that stands is listed apart from it until somebody
 * looks anew. An answer that is no list of the site costs nothing that
 * stands.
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

	// The list as it was read once.
	private record All(Site site, long at,
			Map<Order, List<Index.Shader>> ordered,
			Map<String, Index.Shader> byId, Set<String> kept) {
	}

	private final Opening opening;
	private final Executor threads;
	private final Executor main;
	// The checksums of the shaders found or brought to the phone.
	private final Set<String> kept = new HashSet<>();
	private Runnable changed;
	private Opened opened;
	private All all;
	// What was known when somebody looked last, or the first list.
	private All stands;
	// The ids shown so far, and when the drawer opened; null before there
	// were any. What of stands is not in before is new.
	private Set<String> seen;
	private Set<String> before;
	private List<Index.Shader> news = List.of();
	private long askedAt;
	private boolean entered;
	private boolean reading;
	private boolean asking;
	private Site.Failure failure;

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
	 *                reached again; else that is not known until something
	 *                is asked for
	 */
	public void look(boolean entered) {
		stands = all;
		if (!entered) {
			failure = null;
			before = seen;
		}
		findNews();
		this.entered |= entered;
		if (opened != null) {
			ask();
		} else if (!reading) {
			reading = true;
			threads.execute(() -> {
				Opened with = opening.open();
				Shelf.Stored asked = with.shelf().read(Shelf.ASKED);
				Shelf.Stored shown = with.shelf().read(Shelf.SEEN);
				load(with, with.site().stored(), (found, why) -> {
					reading = false;
					opened = with;
					askedAt = asked != null ? asked.at() : 0;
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
				});
			});
		}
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

	/** The shader the site knows by id, or null. */
	public Index.Shader find(String id) {
		Index.Shader shader = stands != null ? stands.byId().get(id) : null;
		return shader == null && all != null ? all.byId().get(id) : shader;
	}

	/** Whether what is stored is being read. */
	public boolean isReading() {
		return reading;
	}

	public boolean isAsking() {
		return asking;
	}

	/** Why the site gave nothing newer when it was asked last, or null. */
	public Site.Failure failure() {
		return failure;
	}

	/** Whether the site could not be reached when it was asked last. */
	public boolean isOffline() {
		return failure != null && failure.why() == Site.Failure.Why.OFFLINE;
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

	private void ask() {
		boolean wanted = entered;
		entered = false;
		boolean old = isOld(all != null ? all.at() : 0);
		if (asking || (wanted
				? !old && !isOffline()
				: !old || all == null || !isOld(askedAt))) {
			return;
		}
		send();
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
		askedAt = opened.shelf().now();
		load(opened, opened.site(), (now, why) -> {
			asking = false;
			know(why == null ? now : null);
			if (stands == null) {
				// Nothing is there that it could move.
				stands = all;
				findNews();
			}
			if (seen == null) {
				// The first visit, which finds nothing new in all of it.
				see(all);
			}
			setFailure(why);
		});
	}

	// The list from site, and why it is not newer or there is none.
	private void load(Opened with, Site site, Loaded done) {
		site.front((front, problem) -> {
			Site.Failure down = front != null
					? front.got().offline()
					: problem;
			if (site == with.site()) {
				try {
					with.shelf().write(Shelf.ASKED, new byte[0], null);
				} catch (IOException e) {
					// Then the next process asks once more.
				}
				if (down != null) {
					// The list would wait as long for the same.
					main.execute(() -> done.loaded(null, down));
					return;
				}
			}
			Site from = front != null ? front.site() : site;
			from.get(from.file("all.json"), Site.Kind.SEARCH,
					(got, failed) -> {
				All all = null;
				Site.Failure why = got != null ? got.offline() : failed;
				try {
					all = got != null
							? read(with.site().at(from.root()), with.shelf(), got)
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

	// Also after a clock was set back, or the list would never be.
	private boolean isOld(long at) {
		long age = opened.shelf().now() - at;
		return age < 0 || age >= DAY_MS;
	}

	private static List<Index.Shader> of(All all, Order order,
			String subject, Set<String> but) {
		List<Index.Shader> shaders = new ArrayList<>();
		if (all != null) {
			for (Index.Shader shader : all.ordered().get(order)) {
				if ((subject == null || subject.equals(shader.subject())) &&
						!but.contains(shader.id())) {
					shaders.add(shader);
				}
			}
		}
		return shaders;
	}

	private static All read(Site site, Shelf shelf, Site.Got got)
			throws Index.Unreadable {
		Map<String, Index.Shader> byId = new HashMap<>();
		Set<String> kept = new HashSet<>();
		List<Index.Shader> newest = new ArrayList<>();
		for (Index.Shader shader : Index.all(new String(got.bytes(),
				StandardCharsets.UTF_8), site.root())) {
			if (!shelf.isHidden(shader.author()) &&
					byId.put(shader.id(), shader) == null) {
				newest.add(shader);
				if (shelf.hasShader(shader.zip().sha256())) {
					kept.add(shader.zip().sha256());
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
		return new All(site, got.at(), ordered, byId, kept);
	}
}
