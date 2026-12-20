package de.markusfisch.android.shadereditor.community;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * The one list of Community that is shown: its pages as far as they were
 * loaded, or how many shaders there are of each kind, and what became of
 * asking for them.
 *
 * What is stored is shown at once, and only {@link #enter}, {@link #more}
 * and {@link #again} ask the site. {@link #restore} shows what is stored
 * and sends nothing. What the site then says replaces what is shown only
 * while nobody scrolled or touched it; it is stored all the same, for the
 * next visit. Leaving the list cancels what it asked for.
 *
 * Call it on the main thread, where it answers too. Files are read and
 * opened on disk, lists are parsed there or on the site's own threads.
 */
public final class Catalog {
	/** Every shader, the one added last first. */
	public static final String NEW = "new";
	/** Those most liked first. */
	public static final String POPULAR = "popular";

	/**
	 * What it works with, opened off the main thread when it is needed
	 * first.
	 */
	public record Opened(Site site, Shelf shelf, BuiltIn builtIn) {
	}

	public interface Opening {
		Opened open();
	}

	/** A shader, and its path in the examples' folder or null. */
	public record Entry(Index.Shader shader, String builtIn) {
	}

	/** The shaders loaded of a list, of total, and whether there are more. */
	public record Shaders(List<Entry> entries, int total, boolean more) {
	}

	/** How many shaders each kind has, and whether any shader is liked. */
	public record Kinds(Map<String, Integer> counts, boolean liked) {
	}

	private sealed interface Found {
		long at();
	}

	// at: when the site said so last.
	private record FoundPage(Index.Page page, List<Entry> entries, long at)
			implements Found {
	}

	private record FoundKinds(Kinds kinds, long at) implements Found {
	}

	private final Opening opening;
	private final Executor disk;
	private final Executor main;
	// Made on disk, once.
	private Opened made;

	private Runnable listener = () -> {
	};
	private Opened opened;
	// The site to ask for lists and pictures, which may be one that the
	// first has moved to.
	private Site site;
	// The key of the list that is shown, "" for the kinds, or null.
	private String shown;
	// Changes with every list shown: an answer to an earlier one is late.
	private int visit;
	private boolean asks;
	private boolean reading;
	private boolean asking;
	private boolean askingMore;
	private boolean touched;
	private int pages;
	private Shaders shaders;
	private Kinds kinds;
	private long at;
	private Site.Failure failure;
	private Site.Failure moreFailure;
	private Site.Request request;

	public Catalog(Opening opening, Executor disk, Executor main) {
		this.opening = opening;
		this.disk = disk;
		this.main = main;
	}

	/** Who is told that something below changed; one at a time. */
	public void setListener(Runnable listener) {
		this.listener = listener;
	}

	/** Shows the list with key, or the kinds for null, and asks for it. */
	public void enter(String key) {
		show(key, 1, true);
	}

	/**
	 * Shows the first pages of the list with key, or the kinds for null,
	 * as they are stored, unless it is shown already.
	 */
	public void restore(String key, int pages) {
		if (!name(key).equals(shown)) {
			show(key, Math.max(1, pages), false);
		}
	}

	/** Nothing is shown anymore. */
	public void leave() {
		++visit;
		cancel();
		shown = null;
		asks = reading = asking = askingMore = touched = false;
		pages = 0;
		shaders = null;
		kinds = null;
		at = 0;
		failure = moreFailure = null;
	}

	/** Asks for what is shown once more. */
	public void again() {
		if (shown != null && !reading && !asking) {
			asks = true;
			ask(visit);
			listener.run();
		}
	}

	/** Loads the next page of the list shown. */
	public void more() {
		if (shaders == null || !shaders.more() || askingMore || site == null) {
			return;
		}
		asks = true;
		askingMore = true;
		// What is shown is being read: nothing takes its place.
		touched = true;
		moreFailure = null;
		int asked = visit;
		int next = pages + 1;
		Site from = site;
		// Beside a first page still asked for, which then changes nothing.
		cancel();
		asking = false;
		request = from.get(from.file(file(shown, next)), Site.Kind.DATA,
				(got, problem) -> {
			Result<FoundPage> result = page(from, got, problem);
			main.execute(() -> {
				if (asked != visit) {
					return;
				}
				askingMore = false;
				if (result.found() != null) {
					pages = next;
					shaders = joined(shaders, result.found());
				} else {
					moreFailure = result.failure();
				}
				listener.run();
			});
		});
		listener.run();
	}

	/** What is shown was scrolled or touched: it stays as it is. */
	public void touched() {
		touched = true;
	}

	/** The shaders of the list shown, or null while there are none. */
	public Shaders shaders() {
		return shaders;
	}

	/** The kinds, where they are shown, or null while there are none. */
	public Kinds kinds() {
		return kinds;
	}

	/** How many pages of the list are shown. */
	public int pages() {
		return pages;
	}

	/** Whether the store is read for what is shown. */
	public boolean isReading() {
		return reading;
	}

	/** Whether the site is asked for what is shown. */
	public boolean isAsking() {
		return asking;
	}

	public boolean isAskingMore() {
		return askingMore;
	}

	/** Why the site could not be asked for what is shown, or null. */
	public Site.Failure failure() {
		return failure;
	}

	/** Why there is no further page, or null. */
	public Site.Failure moreFailure() {
		return moreFailure;
	}

	/** When the site said so last what is shown, in ms. */
	public long at() {
		return at;
	}

	/** Whether somebody entered what is shown, so that it may be asked for. */
	public boolean asks() {
		return asks;
	}

	/** The site what is shown comes from, or null before it was opened. */
	public Site site() {
		return site;
	}

	/** Where the site's files are stored, or null before it was opened. */
	public Shelf shelf() {
		return opened != null ? opened.shelf() : null;
	}

	private void show(String key, int wanted, boolean ask) {
		leave();
		shown = name(key);
		asks = ask;
		reading = true;
		int asked = visit;
		disk.execute(() -> {
			if (made == null) {
				made = opening.open();
			}
			Opened with = made;
			Site.Front front = with.site().storedFront();
			Site from = front != null ? front.site() : with.site();
			Kinds storedKinds = null;
			long storedAt = 0;
			Shaders stored = null;
			int read = 0;
			if (key == null) {
				if (front != null) {
					storedKinds = new Kinds(front.home().groups(), liked(
							from.stored(from.file(file(POPULAR, 1))), from));
					storedAt = front.got().at();
				}
			} else {
				for (FoundPage page; read < wanted && (page = page(with, from,
						from.stored(from.file(file(key, read + 1)))).found())
						!= null; ++read) {
					stored = joined(stored, page);
					storedAt = read == 0 ? page.at() : storedAt;
				}
			}
			Kinds foundKinds = storedKinds;
			Shaders found = stored;
			long foundAt = storedAt;
			int foundPages = read;
			main.execute(() -> {
				opened = with;
				if (site == null || asked == visit) {
					site = from;
				}
				if (asked != visit) {
					return;
				}
				reading = false;
				kinds = foundKinds;
				shaders = found;
				at = foundAt;
				pages = foundPages;
				if (asks) {
					ask(asked);
				}
				listener.run();
			});
		});
	}

	private void ask(int asked) {
		asking = true;
		moreFailure = null;
		cancel();
		String key = shown;
		request = opened.site().front((front, problem) -> main.execute(() -> {
			if (asked != visit || !asking) {
				return;
			}
			Site.Failure offline = front != null
					? front.got().offline()
					: problem;
			if (offline != null) {
				// The lists would wait as long for the same.
				answered(null, offline);
				return;
			}
			Site from = front.site();
			site = from;
			boolean ofKinds = key.isEmpty();
			request = from.get(from.file(file(ofKinds ? POPULAR : key, 1)),
					Site.Kind.DATA, (got, failed) -> {
				// Without that list it is only not known what is liked.
				Result<? extends Found> result = ofKinds
						? new Result<>(new FoundKinds(new Kinds(
								front.home().groups(), liked(got, from)),
								front.got().at()), null)
						: page(from, got, failed);
				main.execute(() -> {
					if (asked == visit && asking) {
						answered(result.found(), result.failure());
					}
				});
			});
		}));
	}

	private void answered(Found found, Site.Failure problem) {
		asking = false;
		failure = problem;
		if (problem != null && problem.needsNewerApp()) {
			// What is stored is not what is there now.
			shaders = null;
			kinds = null;
		} else if (found instanceof FoundKinds answer &&
				(kinds == null || !touched)) {
			kinds = answer.kinds();
		} else if (found instanceof FoundPage answer &&
				(shaders == null || !touched)) {
			shaders = joined(null, answer);
			pages = 1;
		}
		if (found != null) {
			at = found.at();
		}
		listener.run();
	}

	private void cancel() {
		if (request != null) {
			request.cancel();
			request = null;
		}
	}

	// found, or stored with why it is not newer, or why there is none.
	private record Result<T>(T found, Site.Failure failure) {
	}

	private Result<FoundPage> page(Site from, Site.Got got,
			Site.Failure problem) {
		return got != null
				? page(opened, from, got)
				: new Result<>(null, problem);
	}

	private static Result<FoundPage> page(Opened with, Site from,
			Site.Got got) {
		if (got == null) {
			return new Result<>(null, null);
		}
		try {
			Index.Page page = read(got, from);
			List<Entry> entries = new ArrayList<>();
			for (Index.Shader shader : page.shaders()) {
				if (!with.shelf().isHidden(shader.author())) {
					entries.add(new Entry(shader,
							with.builtIn().path(shader.id())));
				}
			}
			return new Result<>(new FoundPage(page, entries, got.at()),
					got.offline());
		} catch (Index.Unreadable e) {
			return new Result<>(null, Site.Failure.unreadable(e));
		}
	}

	private static boolean liked(Site.Got got, Site from) {
		try {
			List<Index.Shader> first = got != null
					? read(got, from).shaders()
					: List.of();
			return !first.isEmpty() && first.get(0).likes() > 0;
		} catch (Index.Unreadable e) {
			return false;
		}
	}

	private static Index.Page read(Site.Got got, Site from)
			throws Index.Unreadable {
		return Index.page(new String(got.bytes(), StandardCharsets.UTF_8),
				from.root());
	}

	// A list that changed between two pages has some shaders on both.
	private static Shaders joined(Shaders before, FoundPage next) {
		List<Entry> entries = new ArrayList<>(before != null
				? before.entries()
				: List.of());
		Set<String> ids = new HashSet<>();
		for (Entry entry : entries) {
			ids.add(entry.shader().id());
		}
		for (Entry entry : next.entries()) {
			if (ids.add(entry.shader().id())) {
				entries.add(entry);
			}
		}
		return new Shaders(List.copyOf(entries), next.page().total(),
				next.page().page() < next.page().pages());
	}

	private static String name(String key) {
		return key != null ? key : "";
	}

	private static String file(String key, int page) {
		return "lists/" + key + "-" + page + ".json";
	}
}
