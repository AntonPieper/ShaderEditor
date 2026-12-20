package de.markusfisch.android.shadereditor.community;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Community's one door to the network: the only class that opens a
 * connection, and only when somebody asks for a file. Everything is
 * https and stays inside the site; a file is asked again by its ETag
 * once the stored one is older than {@link Shelf#FRESH_MS}; when the
 * site cannot be reached the stored file is given, marked. Work runs on
 * the executor given, never on the caller's thread, and answers there.
 *
 * Two requests for one file make one connection. A request that is
 * cancelled sets a flag that the work looks at before each connection
 * and after each read; nobody is told of the result. The connection is
 * not closed from the caller's thread (on older Androids that is network
 * access, which the main thread must not do), so a hanging answer holds
 * its executor thread until the timeouts end it: the executor needs a
 * few threads.
 */
public final class Site {
	/** What a file is: how large it may be, and whether it grows old. */
	public enum Kind {
		/** index.json, a list page, moved-ids.json */
		DATA(1 << 20, true),
		/** search.json */
		SEARCH(8 << 20, true),
		/** A picture, which has its checksum in its name. */
		PICTURE(512 << 10, false);

		private final int limit;
		private final boolean grows;

		Kind(int limit, boolean grows) {
			this.limit = limit;
			this.grows = grows;
		}
	}

	/** How a connection is opened; a test hands in its own. */
	public interface Opener {
		HttpURLConnection open(URL url) throws IOException;
	}

	/**
	 * A file. offline is null when the site has just said it is current;
	 * otherwise it is why the site could not be asked, and bytes is what
	 * was stored, as it was at the time at (ms of the shelf's clock).
	 */
	public record Got(byte[] bytes, long at, Failure offline) {
	}

	/** Community as the site's index describes it, and the site to use for the rest. */
	public record Front(Site site, Index.Home home, Got got) {
	}

	/** Why a file is not there. */
	public static final class Failure extends IOException {
		public enum Why {
			/** No connection, no answer, a refused or timed out one. */
			OFFLINE,
			/** The site answered something else than the file; see status. */
			STATUS,
			/** More than the limit of its kind. */
			TOO_LARGE,
			/** The answer ended before it was whole. */
			CUT_OFF,
			/** An address that is not https or not in the site. */
			REFUSED,
			/** Size or checksum of a ZIP differ from the index. */
			DAMAGED,
			/** The file arrived but could not be stored. */
			STORAGE,
			/** The file was not readable as Community; see needsNewerApp. */
			UNREADABLE
		}

		private final Why why;
		private final int status;
		private final boolean newer;

		private Failure(Why why, int status, String message, Throwable cause,
				boolean newer) {
			super(message, cause);
			this.why = why;
			this.status = status;
			this.newer = newer;
		}

		private Failure(Why why, String message, Throwable cause) {
			this(why, 0, message, cause, false);
		}

		/** A file that arrived and is not one of Community's. */
		static Failure unreadable(Index.Unreadable e) {
			return new Failure(Why.UNREADABLE, 0, e.getMessage(), e,
					e.needsNewerApp());
		}

		public Why why() {
			return why;
		}

		/** The HTTP status for {@link Why#STATUS}, else 0. */
		public int status() {
			return status;
		}

		/** For {@link Why#UNREADABLE}: only a newer app reads this. */
		public boolean needsNewerApp() {
			return newer;
		}
	}

	public interface Done {
		/** Exactly one of the two is null. */
		void done(Got got, Failure failure);
	}

	public interface FrontDone {
		/** Exactly one of the two is null. */
		void done(Front front, Failure failure);
	}

	/** A request on its way. */
	public final class Request {
		private final Flight flight;
		private final Callback callback;
		private boolean cancelled;

		private Request(Flight flight, Callback callback) {
			this.flight = flight;
			this.callback = callback;
		}

		/**
		 * Nobody is told of the result from now on, unless it was
		 * already being handed over. May be called from any thread.
		 */
		public void cancel() {
			synchronized (lock) {
				if (cancelled) {
					return;
				}
				cancelled = true;
				flight.waiters.remove(this);
				if (flight.waiters.isEmpty()) {
					// A new request for the file starts its own work.
					if (flights.get(flight.key) == flight) {
						flights.remove(flight.key);
					}
					flight.aborted = true;
				}
			}
		}
	}

	private interface Callback {
		void call(Object result, Failure failure);
	}

	private interface Work {
		Object run(Flight flight) throws Failure;
	}

	private static final class Flight {
		final String key;
		final List<Request> waiters = new ArrayList<>();
		volatile boolean aborted;

		Flight(String key) {
			this.key = key;
		}
	}

	private record Download(int status, byte[] bytes, String etag) {
	}

	// Each connection has the system's own timeouts for nothing; ours.
	static final int TIMEOUT_MS = 10_000;
	// A redirect inside the site, such as a folder gaining its slash.
	private static final int REDIRECTS = 5;
	// What the app's import takes for one shader.
	private static final long ZIP_LIMIT = 16L << 20;
	// Android's default would name the phone's model; nothing else is sent.
	static final String USER_AGENT = "ShaderEditor";

	private final URI root;
	private final Shelf shelf;
	private final Executor executor;
	private final Opener opener;
	private final Object lock = new Object();
	private final Map<String, Flight> flights = new HashMap<>();

	/** A site at the address {@link Address#root} made. Connects to nothing yet. */
	public Site(URI root, Shelf shelf, Executor executor) {
		this(root, shelf, executor, url -> (HttpURLConnection) url.openConnection());
	}

	Site(URI root, Shelf shelf, Executor executor, Opener opener) {
		this.root = root;
		this.shelf = shelf;
		this.executor = executor;
		this.opener = opener;
	}

	public URI root() {
		return root;
	}

	/** The address of a file of the site by its relative name, or null. */
	public URI file(String relative) {
		return Address.inside(root, relative);
	}

	/**
	 * A file of the site as it is stored, however old, or null: asks
	 * nobody. Reads the disk on the caller's thread.
	 */
	public Got stored(URI url) {
		Shelf.Stored stored = url != null && Address.isInside(root, url)
				? shelf.read(url.toString())
				: null;
		return stored != null
				? new Got(stored.bytes(), stored.at(), null)
				: null;
	}

	/**
	 * Community as it is stored, after its move if it moved, or null when
	 * that cannot be said without asking. Reads the disk on the caller's
	 * thread.
	 */
	public Front storedFront() {
		try {
			return storedFront(this, true);
		} catch (Failure e) {
			return null;
		}
	}

	private Front storedFront(Site site, boolean mayMove) throws Failure {
		Got got = site.stored(site.file("index.json"));
		if (got == null) {
			return null;
		}
		Index.Home home = home(site, got);
		Site next = mayMove ? movedTo(site, home) : null;
		return next != null
				? storedFront(next, false)
				: new Front(site, home, got);
	}

	/**
	 * A file of the site; what the index gave is already an absolute
	 * address inside it.
	 */
	public Request get(URI url, Kind kind, Done done) {
		return share(url.toString(), f -> fetch(url, kind, f),
				(got, failure) -> done.done((Got) got, failure));
	}

	/**
	 * The ZIP of a shader: the kept one if there is, else fetched, checked
	 * against the size and sha256 the index gave, and kept. Nothing of a
	 * ZIP that differs is kept. Shaders in keep are not let go to make room.
	 */
	public Request shader(Index.Zip zip, Set<String> keep, Done done) {
		Set<String> protectedNow = Set.copyOf(keep);
		return share(zip.url(), f -> zipWork(zip, protectedNow, f),
				(got, failure) -> done.done((Got) got, failure));
	}

	/**
	 * Community's index.json, read; when it says the site moved, that
	 * site's, once: what that one says of moving is not followed, so a
	 * circle ends after one step. The front's site is the one to ask for
	 * the rest.
	 */
	public Request front(FrontDone done) {
		return share("front " + root, f -> frontOf(this, f, true),
				(front, failure) -> done.done((Front) front, failure));
	}

	private Front frontOf(Site site, Flight flight, boolean mayMove)
			throws Failure {
		Got got = site.fetch(site.file("index.json"), Kind.DATA, flight);
		Index.Home home = home(site, got);
		Site next = mayMove ? movedTo(site, home) : null;
		return next != null
				? frontOf(next, flight, false)
				: new Front(site, home, got);
	}

	private static Index.Home home(Site site, Got got) throws Failure {
		try {
			return Index.home(new String(got.bytes(),
					StandardCharsets.UTF_8), site.root);
		} catch (Index.Unreadable e) {
			throw Failure.unreadable(e);
		}
	}

	// The site that takes over from site, or null.
	private Site movedTo(Site site, Index.Home home) {
		URI moved = home.moved() == null ? null : Address.root(home.moved());
		return moved != null && !moved.equals(site.root)
				? new Site(moved, shelf, executor, opener)
				: null;
	}

	private Request share(String key, Work work, Callback callback) {
		Flight flight;
		Request request;
		boolean start;
		synchronized (lock) {
			flight = flights.get(key);
			start = flight == null;
			if (start) {
				flight = new Flight(key);
				flights.put(key, flight);
			}
			request = new Request(flight, callback);
			flight.waiters.add(request);
		}
		if (start) {
			Flight started = flight;
			executor.execute(() -> {
				Object result = null;
				Failure failure = null;
				try {
					result = work.run(started);
				} catch (Failure e) {
					failure = e;
				}
				List<Request> waiting;
				synchronized (lock) {
					if (flights.get(key) == started) {
						flights.remove(key);
					}
					waiting = new ArrayList<>(started.waiters);
					started.waiters.clear();
				}
				for (Request r : waiting) {
					r.callback.call(result, failure);
				}
			});
		}
		return request;
	}

	private Got fetch(URI url, Kind kind, Flight abort) throws Failure {
		if (url == null || !Address.isInside(root, url)) {
			throw new Failure(Failure.Why.REFUSED, "outside the site", null);
		}
		String key = url.toString();
		Shelf.Stored stored = shelf.read(key);
		if (stored != null && (!kind.grows || shelf.isFresh(stored))) {
			return new Got(stored.bytes(), stored.at(), null);
		}
		try {
			Download d = download(url, kind.limit,
					stored == null ? null : stored.etag(), abort);
			if (d.status == 304 && stored != null) {
				shelf.touch(key);
				return new Got(stored.bytes(), shelf.now(), null);
			} else if (d.status != 200) {
				throw new Failure(Failure.Why.STATUS, d.status,
						"the site answered " + d.status, null, false);
			}
			try {
				shelf.write(key, d.bytes, d.etag);
			} catch (IOException e) {
				// A file that is not stored is still the answer.
			}
			return new Got(d.bytes, shelf.now(), null);
		} catch (Failure f) {
			if (stored == null || abort.aborted ||
					f.why == Failure.Why.REFUSED) {
				throw f;
			}
			return new Got(stored.bytes(), stored.at(), f);
		}
	}

	private Got zipWork(Index.Zip zip, Set<String> keep, Flight abort)
			throws Failure {
		byte[] kept = shelf.shader(zip.sha256());
		if (kept != null) {
			return new Got(kept, shelf.now(), null);
		} else if (zip.bytes() > ZIP_LIMIT) {
			throw new Failure(Failure.Why.TOO_LARGE, "the ZIP is too large",
					null);
		}
		Download d;
		try {
			d = download(URI.create(zip.url()), (int) zip.bytes(), null, abort);
		} catch (Failure f) {
			// More than the index promised is a ZIP that is not the one.
			throw f.why == Failure.Why.TOO_LARGE
					? new Failure(Failure.Why.DAMAGED, "the ZIP is damaged", f)
					: f;
		}
		if (d.status != 200) {
			throw new Failure(Failure.Why.STATUS, d.status,
					"the site answered " + d.status, null, false);
		} else if (d.bytes.length != zip.bytes() ||
				!zip.sha256().equals(sha256(d.bytes))) {
			throw new Failure(Failure.Why.DAMAGED, "the ZIP is damaged", null);
		}
		try {
			shelf.putShader(zip.sha256(), d.bytes, keep);
		} catch (IOException e) {
			throw new Failure(Failure.Why.STORAGE, "storage is full", e);
		}
		return new Got(d.bytes, shelf.now(), null);
	}

	// One file: follows redirects that stay https and inside the site,
	// reads at most limit bytes. 304 and 200 come back; other answers
	// are failures here.
	private Download download(URI url, int limit, String etag, Flight abort)
			throws Failure {
		URI current = url;
		for (int hops = 0; hops <= REDIRECTS; ++hops) {
			if (abort.aborted) {
				throw new Failure(Failure.Why.OFFLINE, "cancelled", null);
			}
			if (!Address.isInside(root, current)) {
				throw new Failure(Failure.Why.REFUSED,
						"not https or not inside the site", null);
			}
			boolean answered = false;
			HttpURLConnection c = null;
			try {
				c = opener.open(current.toURL());
				c.setInstanceFollowRedirects(false);
				c.setConnectTimeout(TIMEOUT_MS);
				c.setReadTimeout(TIMEOUT_MS);
				c.setRequestProperty("User-Agent", USER_AGENT);
				if (etag != null && !etag.isEmpty()) {
					c.setRequestProperty("If-None-Match", etag);
				}
				int status = c.getResponseCode();
				answered = true;
				if (status >= 300 && status < 400 && status != 304) {
					String location = c.getHeaderField("Location");
					if (location == null) {
						throw new Failure(Failure.Why.STATUS, status,
								"a redirect without a place", null, false);
					}
					try {
						current = current.resolve(location);
					} catch (IllegalArgumentException e) {
						throw new Failure(Failure.Why.REFUSED,
								"a redirect to a bad address", e);
					}
					continue;
				} else if (status != 200) {
					return new Download(status, null, null);
				}
				return new Download(200, body(c, limit, abort), c.getHeaderField("ETag"));
			} catch (Failure f) {
				throw f;
			} catch (IOException e) {
				throw new Failure(answered ? Failure.Why.CUT_OFF
						: Failure.Why.OFFLINE, e.getMessage(), e);
			} finally {
				if (c != null) {
					c.disconnect();
				}
			}
		}
		throw new Failure(Failure.Why.REFUSED, "too many redirects", null);
	}

	private static byte[] body(HttpURLConnection c, int limit, Flight abort)
			throws IOException, Failure {
		int declared = c.getContentLength();
		if (declared > limit) {
			throw new Failure(Failure.Why.TOO_LARGE, "the file is too large",
					null);
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (InputStream in = c.getInputStream()) {
			byte[] buffer = new byte[8192];
			for (int n; (n = in.read(buffer)) > -1;) {
				out.write(buffer, 0, n);
				if (abort.aborted) {
					throw new Failure(Failure.Why.OFFLINE, "cancelled", null);
				}
				if (out.size() > limit) {
					throw new Failure(Failure.Why.TOO_LARGE,
							"the file is too large", null);
				}
			}
		}
		// A body that ends short of what the answer promised, unless it
		// was compressed on the way (the promise is of the compressed size).
		if (declared >= 0 && c.getContentEncoding() == null &&
				out.size() != declared) {
			throw new Failure(Failure.Why.CUT_OFF, "the answer ended early",
					null);
		}
		return out.toByteArray();
	}

	private static String sha256(byte[] bytes) {
		try {
			StringBuilder hex = new StringBuilder();
			for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
				hex.append(String.format("%02x", b));
			}
			return hex.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new AssertionError(e);
		}
	}
}
