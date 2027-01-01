package de.markusfisch.android.shadereditor.community;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;

import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ZipProjectFiles;

/**
 * The door to the network of Community, the weather and the pictures of a
 * Markdown page: the only class that opens a connection for them. Community
 * does when somebody asks for a file; the weather by itself, through {@link
 * #answer}, while a shader shows it and a place is set; a picture at a tap,
 * through {@link #fromAnywhere}. For Community everything is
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
		/** search.json, all.json */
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

	/** Runs run once, after ms, unless what it returns is run before. */
	interface Alarm {
		Runnable set(long ms, Runnable run);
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
			/** An answer whose certificate or TLS cannot be trusted. */
			UNTRUSTED,
			/** The site answered something else than the file; see status. */
			STATUS,
			/** More than the limit of its kind; a ZIP also by what it holds. */
			TOO_LARGE,
			/** The answer ended before it was whole. */
			CUT_OFF,
			/** An address that is not https or not in the site. */
			REFUSED,
			/** Size or checksum of a ZIP differ from the index. */
			DAMAGED,
			/** The file arrived but could not be stored. */
			STORAGE,
			/** The site has no shader of that id anymore. */
			GONE,
			/** The ZIP is the one of the index, but holds no shader to run. */
			UNUSABLE,
			/** The file was not readable as Community; see needsNewerApp. */
			UNREADABLE
		}

		private final Why why;
		private final int status;
		// What a person is told; null where no screen shows it.
		private Said said;
		private final boolean newer;

		private Failure(Why why, int status, String message, Throwable cause,
				boolean newer) {
			super(message, cause);
			this.why = why;
			this.status = status;
			this.newer = newer;
		}

		public Failure(Why why, String message, Throwable cause) {
			this(why, 0, message, cause, false);
		}

		/** With a reason a screen words. */
		public Failure(Why why, Said said, Throwable cause) {
			this(why, 0, said.english(), cause, false);
			this.said = said;
		}

		/** A file that arrived and is not one of Community's. */
		static Failure unreadable(Index.Unreadable e) {
			return new Failure(Why.UNREADABLE, 0, e.getMessage(), e,
					e.needsNewerApp());
		}

		/** Why, for a screen to word. */
		public Said said() {
			return said != null ? said : Said.reason(getMessage());
		}

		public Why why() {
			return why;
		}

		// The site answered that there is no such file.
		private boolean isMissing() {
			return status == 404 || status == 410;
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

	/**
	 * A shader with its ZIP, which was read once to its end. shader is the
	 * entry the site has now, another than the one asked for when that was
	 * renamed or has a newer version.
	 */
	public record Fetched(Index.Shader shader, byte[] zip) {
	}

	public interface ShaderDone {
		/** Exactly one of the two is null. */
		void done(Fetched fetched, Failure failure);
	}

	public interface LibraryDone {
		/** Exactly one of the two is null. */
		void done(PublishedLibrary library, Failure failure);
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
		volatile HttpURLConnection connection;

		Flight(String key) {
			this.key = key;
		}

		// Ends it also where it waits for an answer.
		void end() {
			aborted = true;
			HttpURLConnection c = connection;
			if (c != null) {
				c.disconnect();
			}
		}
	}

	private record Download(int status, byte[] bytes, String etag) {
	}

	// Each connection has the system's own timeouts for nothing; ours.
	static final int TIMEOUT_MS = 10_000;
	// A picture's server may be slow, and so may the net: each step has
	// longer, and the whole as long as 8 MB take at 14 KB a second.
	static final int SLOW_MS = 30_000;
	static final int WHOLE_MS = 600_000;
	private static final ScheduledThreadPoolExecutor ALARMS = alarms();
	// A redirect inside the site, such as a folder gaining its slash.
	private static final int REDIRECTS = 5;
	// What the app's import takes for one shader, and for a library with all
	// it needs.
	private static final long ZIP_LIMIT = 16L << 20;
	// Android's default would name the phone's model; nothing else is sent.
	static final String USER_AGENT = "ShaderEditor";
	// What every browser begins with.
	private static final String ANYBODY = "Mozilla/5.0";
	// A library with all it needs: far more than any does.
	private static final int LIBRARIES = 50;

	private final URI root;
	private final Shelf shelf;
	private final Executor executor;
	private final Opener opener;
	private final Alarm alarm;
	// Whether no stored file answers for the site, see asking().
	boolean asking;
	private final Object lock = new Object();
	private final Map<String, Flight> flights = new HashMap<>();

	/** A site at the address {@link Address#root} made. Connects to nothing yet. */
	public Site(URI root, Shelf shelf, Executor executor, SiteTrust trust) {
		this(root, shelf, executor, url -> {
			URLConnection c = url.openConnection();
			if (c instanceof HttpsURLConnection https) {
				https.setSSLSocketFactory(trust.factory());
			}
			return (HttpURLConnection) c;
		});
	}

	Site(URI root, Shelf shelf, Executor executor, Opener opener) {
		this(root, shelf, executor, opener, Site::later);
	}

	Site(URI root, Shelf shelf, Executor executor, Opener opener,
			Alarm alarm) {
		this.alarm = alarm;
		this.root = root;
		this.shelf = shelf;
		this.executor = executor;
		this.opener = opener;
	}

	public URI root() {
		return root;
	}

	/** The same site, asked on other threads. */
	public Site on(Executor threads) {
		return new Site(root, shelf, threads, opener, alarm);
	}

	/** The site at root, loaded as this one is. */
	Site at(URI root) {
		Site at = new Site(root, shelf, executor, opener, alarm);
		at.asking = asking;
		return at;
	}

	/**
	 * The same site, asked for every file however new the stored one is:
	 * what is stored comes back only as what it is, with why the site gave
	 * nothing.
	 */
	Site asking() {
		Site site = at(root);
		site.asking = true;
		return site;
	}

	/** The same site as it is stored, however old: it asks nobody. */
	public Site stored() {
		return new Site(root, shelf, executor, url -> {
			throw new IOException("only what is stored");
		}, alarm);
	}

	/** The address of a file of the site by its relative name, or null. */
	public URI file(String relative) {
		return Address.inside(root, relative);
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
	 * What an address below the root answers now, at most limit bytes, on
	 * the caller's thread. Nothing is kept, and the app is not named.
	 */
	public byte[] answer(URI url, int limit) throws Failure {
		return answer(url, limit, false, new Flight(""));
	}

	/**
	 * As {@link #answer}, from any host and with redirects to any other, but
	 * each of them https: the root, which may be null, does not count. One
	 * that took too long has a SocketTimeoutException as its cause, whatever
	 * the connection made of being cut off; an HttpURLConnection that is
	 * taking in the answer may then throw a NullPointerException.
	 */
	public byte[] fromAnywhere(URI url, int limit) throws Failure {
		Flight flight = new Flight("");
		Runnable cancel = alarm.set(WHOLE_MS, flight::end);
		try {
			return answer(url, limit, true, flight);
		} catch (Failure | RuntimeException e) {
			if (!flight.aborted) {
				throw e;
			}
			throw new Failure(Failure.Why.OFFLINE, "not whole in time",
					new SocketTimeoutException());
		} finally {
			cancel.run();
		}
	}

	private byte[] answer(URI url, int limit, boolean anywhere,
			Flight flight) throws Failure {
		Download d = download(url, limit, null, flight, ANYBODY, anywhere);
		if (d.status != 200) {
			Failure failure = new Failure(Failure.Why.STATUS, d.status,
					"the server answered " + d.status, null, false);
			throw anywhere && failure.isMissing()
					? new Failure(Failure.Why.GONE, failure.getMessage(), null)
					: failure;
		}
		return d.bytes;
	}

	/**
	 * A shader's ZIP: the kept one if there is, else fetched, checked
	 * against the size and sha256 the index gave, read, and kept. Nothing
	 * of a ZIP that differs or cannot be opened is kept. When the ZIP is not
	 * there anymore, the entry may be an old one: the site is asked once
	 * what the shader is now. {@link CommunityShaders} lets the oldest go.
	 */
	public Request shader(Index.Shader shader, ShaderDone done) {
		return share(shader.id() + " " + shader.zip().url(),
				f -> shaderOf(shader, f),
				(got, failure) -> done.done((Fetched) got, failure));
	}

	/**
	 * The shader the site has under id now, also when it was renamed, and
	 * its ZIP, as {@link #shader(Index.Shader, ShaderDone)}: for an id no
	 * list kept here has.
	 */
	public Request shader(String id, ShaderDone done) {
		return share("id " + id, f -> {
			Index.Shader now = current(id, f);
			if (now == null) {
				throw new Failure(Failure.Why.GONE, "the site has no " + id,
						null);
			}
			return new Fetched(now, zipWork(now.zip(), f));
		}, (got, failure) -> done.done((Fetched) got, failure));
	}

	/**
	 * The library the site has under id now, also when it was renamed, with
	 * all it needs: its own small file, its ZIP, and the same of each of
	 * those; all of them or a failure. Only the first file where it is not
	 * newer than above or has another name now, see {@link PublishedLibrary};
	 * 0 for any.
	 */
	public Request library(String id, int above, LibraryDone done) {
		return library(id, above, 0, done);
	}

	/**
	 * As above, for an update: with base, the ZIP of the version base where
	 * the site still has it, see {@link PublishedLibrary#base}.
	 */
	public Request library(String id, int above, int base,
			LibraryDone done) {
		return share("library " + above + " " + base + " " + id, f -> {
			try {
				return libraryOf(id, above, base, false, f);
			} catch (Failure e) {
				// The stored file names a ZIP that a newer one replaced.
				if (e.isMissing()) {
					return libraryOf(id, above, base, true, f);
				}
				throw e;
			}
		}, (got, failure) -> done.done((PublishedLibrary) got, failure));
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
		Index.Home home;
		try {
			home = Index.home(new String(got.bytes(),
					StandardCharsets.UTF_8), site.root);
		} catch (Index.Unreadable e) {
			throw Failure.unreadable(e);
		}
		URI moved = home.moved() == null ? null : Address.root(home.moved());
		if (mayMove && moved != null && !moved.equals(site.root)) {
			return frontOf(site.at(moved), flight,
					false);
		}
		return new Front(site, home, got);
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

	private Fetched shaderOf(Index.Shader shader, Flight abort)
			throws Failure {
		try {
			return new Fetched(shader, zipWork(shader.zip(), abort));
		} catch (Failure f) {
			if (!f.isMissing()) {
				throw f;
			}
		}
		Index.Shader now = current(shader.id(), abort);
		if (now != null && !now.zip().equals(shader.zip())) {
			// The site's was is not filtered as the list's is read: the
			// one of the entry asked for is, with that entry's own id.
			List<String> was = new ArrayList<>(shader.was());
			if (!now.id().equals(shader.id())) {
				was.add(shader.id());
			}
			try {
				return new Fetched(now.withWas(was),
						zipWork(now.zip(), abort));
			} catch (Failure f) {
				if (!f.isMissing()) {
					throw f;
				}
			}
		}
		throw new Failure(Failure.Why.GONE, "the site has no " + shader.id() +
				" anymore", null);
	}

	private PublishedLibrary libraryOf(String id, int above, int from,
			boolean ask, Flight abort) throws Failure {
		Index.Library library = published(id, ask, abort);
		if (library == null) {
			throw new Failure(Failure.Why.GONE, "the site has no " + id, null);
		}
		String name = library.name();
		if (above > 0 && (library.version() <= above ||
				!name.equals(id.substring(id.indexOf('/') + 1)))) {
			return new PublishedLibrary(library, null);
		}
		Map<String, Index.Library> all = new LinkedHashMap<>();
		Map<String, ZipProjectFiles> parts = new HashMap<>();
		// The folders in lib/, of which two that differ in case are one.
		Map<String, String> ids = new HashMap<>();
		List<Map.Entry<String, Index.Library>> todo = new ArrayList<>();
		todo.add(Map.entry(name, library));
		ids.put(name.toLowerCase(Locale.ROOT), library.id());
		long left = ZIP_LIMIT;
		for (int i = 0; i < todo.size(); ++i) {
			String folder = todo.get(i).getKey();
			Index.Library one = todo.get(i).getValue();
			if (one.needs().size() >= LIBRARIES) {
				throw tooMany();
			}
			ZipProjectFiles part = libraryZip(one, left, abort);
			left -= part.bytes();
			parts.put(folder, part);
			if (i > 0) {
				all.put(folder, one);
			}
			for (Map.Entry<String, String> need : one.needs().entrySet()) {
				String key = need.getKey().toLowerCase(Locale.ROOT);
				String has = ids.get(key);
				if (need.getValue().equals(has)) {
					continue;
				} else if (has == null && todo.size() == LIBRARIES) {
					throw tooMany();
				}
				Index.Library needed = published(need.getValue(), ask, abort);
				if (needed == null) {
					throw new Failure(Failure.Why.UNUSABLE, Said.of(
							Said.Kind.NEEDS_UNKNOWN, need.getValue()), null);
				} else if (has == null) {
					ids.put(key, needed.id());
					todo.add(Map.entry(need.getKey(), needed));
				} else if (!has.equals(needed.id())) {
					throw new Failure(Failure.Why.UNUSABLE, Said.of(
							Said.Kind.NEEDS_TWO, has, needed.id(),
							need.getKey()), null);
				}
			}
		}
		Map<String, String> named = new LinkedHashMap<>();
		for (Map.Entry<String, Index.Library> one : all.entrySet()) {
			named.put(one.getKey(), one.getValue().value());
		}
		byte[] picture = null;
		if (library.picture() != null) {
			try {
				picture = fetch(URI.create(library.picture()), Kind.PICTURE,
						abort).bytes();
			} catch (Failure e) {
				// The library is as good without it.
			}
		}
		LibraryAdding.Source source = new LibraryAdding.Source(
				ZipProjectFiles.library(name, named, parts),
				ProjectPath.of(name), name, library.value(), false, Set.of());
		return new PublishedLibrary(library, source, picture,
				baseOf(library, source, from, ask, abort));
	}

	// The library as it was in version, in a folder of its name; null where
	// the site has none to read. One ZIP at a time.
	private LibraryAdding.Source baseOf(Index.Library library,
			LibraryAdding.Source source, int version, boolean ask,
			Flight abort) throws Failure {
		if (version == library.version()) {
			return source;
		}
		Index.Zip zip = library.versions().get(version);
		if (zip == null) {
			return null;
		}
		ZipProjectFiles files;
		try {
			files = zipOf(zip, ZIP_LIMIT, abort);
		} catch (Failure e) {
			// Gone from the site, though its own file still names it, or one
			// that never can be read.
			if (ask && e.isMissing() || e.why == Failure.Why.UNUSABLE) {
				return null;
			}
			throw e;
		}
		String folder = files.folder();
		// A renamed one has the folder of then; any other is not of it.
		if (folder == null || !folder.equals(library.name()) &&
				!library.hadName(folder)) {
			return null;
		}
		String name = library.name();
		return new LibraryAdding.Source(ZipProjectFiles.library(name,
				Map.of(), Map.of(name, files)), ProjectPath.of(name), name,
				library.id() + "@" + version, false, Set.of());
	}

	private static Failure tooMany() {
		return new Failure(Failure.Why.TOO_LARGE,
				Said.of(Said.Kind.NEEDS_MANY, LIBRARIES - 1), null);
	}

	// The library as its own file says it, under its new id when it was
	// renamed; null when there is none.
	private Index.Library published(String id, boolean ask, Flight abort)
			throws Failure {
		try {
			String now = id;
			String text = asked(libraryFile(id), ask, abort);
			if (text == null) {
				String moves = asked("moved-ids.json", true, abort);
				String to = moves == null ? null
						: Index.movedIds(moves).get(id);
				text = to == null || to.indexOf('/') < 0 ? null
						: asked(libraryFile(to), ask, abort);
				now = to;
			}
			if (text == null) {
				return null;
			}
			Index.Library library = Index.library(text, root);
			if (!library.id().equals(now)) {
				throw new Failure(Failure.Why.UNREADABLE, "the file of " + now +
						" says " + library.id(), null);
			}
			return library;
		} catch (Index.Unreadable e) {
			throw Failure.unreadable(e);
		}
	}

	private static String libraryFile(String id) {
		try {
			int slash = id.indexOf('/');
			return "library/" + encoded(id.substring(0, slash)) + "/" +
					encoded(id.substring(slash + 1)) + ".json";
		} catch (UnsupportedEncodingException e) {
			throw new AssertionError(e);
		}
	}

	private static String encoded(String name)
			throws UnsupportedEncodingException {
		return URLEncoder.encode(name, "UTF-8").replace("+", "%20");
	}

	// Kept with the files of the site, not with the shaders that were
	// opened: once added, the library is in the shader. Its files have no
	// more than left bytes, or it is refused while it is unpacked.
	private ZipProjectFiles libraryZip(Index.Library library, long left,
			Flight abort) throws Failure {
		ZipProjectFiles files = zipOf(library.zip(), left, abort);
		if (!files.isFolder(library.name())) {
			throw new Failure(Failure.Why.UNUSABLE, Said.of(
					Said.Kind.ZIP_NOT_FOLDER, library.name()), null);
		}
		return files;
	}

	private ZipProjectFiles zipOf(Index.Zip zip, long left, Flight abort)
			throws Failure {
		Shelf.Stored stored = shelf.read(zip.url());
		byte[] bytes = stored != null ? stored.bytes() : null;
		if (bytes == null || !zip.sha256().equals(sha256(bytes))) {
			bytes = checked(zip, abort);
			try {
				shelf.write(zip.url(), bytes, null);
			} catch (IOException e) {
				// It is fetched again the next time.
			}
		}
		return opened(bytes, left);
	}

	// The entry of a shader as the site has it now, under its new id when it
	// was renamed; null when there is none.
	private Index.Shader current(String id, Flight abort) throws Failure {
		try {
			String moves = asked("moved-ids.json", abort);
			String to = moves == null ? null : Index.movedIds(moves).get(id);
			String now = to == null ? id : to;
			int slash = now.indexOf('/');
			if (slash < 0) {
				return null;
			}
			String list = "lists/by-" + now.substring(0, slash) + "-";
			for (int n = 1, pages = 1; n <= pages; ++n) {
				String text = asked(list + n + ".json", abort);
				if (text == null) {
					return null;
				}
				Index.Page page = Index.page(text, root);
				for (Index.Shader shader : page.shaders()) {
					if (shader.id().equals(now)) {
						return shader;
					}
				}
				// An empty page ends a list, whatever it says of its length.
				pages = page.shaders().isEmpty() ? 0 : page.pages();
			}
			return null;
		} catch (Index.Unreadable e) {
			throw new Failure(Failure.Why.UNREADABLE, 0, e.getMessage(), e,
					e.needsNewerApp());
		}
	}

	// A file as the site has it now, however new the stored one is; null
	// when it has none.
	private String asked(String relative, Flight abort) throws Failure {
		return asked(relative, true, abort);
	}

	// ask: also when what is stored is new enough.
	private String asked(String relative, boolean ask, Flight abort)
			throws Failure {
		Failure failure;
		try {
			Got got = fetch(file(relative), Kind.DATA, ask, abort);
			if (got.offline() == null) {
				return new String(got.bytes(), StandardCharsets.UTF_8);
			}
			failure = got.offline();
		} catch (Failure f) {
			failure = f;
		}
		if (failure.isMissing()) {
			return null;
		}
		throw failure;
	}

	private Got fetch(URI url, Kind kind, Flight abort) throws Failure {
		return fetch(url, kind, false, abort);
	}

	// ask: also when what is stored is current.
	private Got fetch(URI url, Kind kind, boolean ask, Flight abort)
			throws Failure {
		if (url == null || !Address.isInside(root, url)) {
			throw new Failure(Failure.Why.REFUSED, "outside the site", null);
		}
		String key = url.toString();
		Shelf.Stored stored = shelf.read(key);
		if (stored != null && !ask && !asking &&
				(!kind.grows || shelf.isFresh(stored))) {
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
			} else if (stored != null && kind.grows &&
					!Index.isFile(d.bytes, kind == Kind.SEARCH)) {
				// What is stored is not given up for an answer that is none.
				throw new Failure(Failure.Why.UNREADABLE,
						"the answer is no file of a site", null);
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

	private byte[] zipWork(Index.Zip zip, Flight abort) throws Failure {
		byte[] kept = shelf.shader(zip.sha256());
		if (kept != null && reads(kept)) {
			return kept;
		}
		byte[] bytes = checked(zip, abort);
		opened(bytes, ZIP_LIMIT);
		try {
			shelf.putShader(zip.sha256(), bytes);
		} catch (IOException e) {
			throw new Failure(Failure.Why.STORAGE, "storage is full", e);
		}
		return bytes;
	}

	// The ZIP from the site, if it is the one the site's data says.
	private byte[] checked(Index.Zip zip, Flight abort) throws Failure {
		if (zip.bytes() > ZIP_LIMIT) {
			throw new Failure(Failure.Why.TOO_LARGE,
					Said.of(Said.Kind.ZIP_TOO_LARGE), null);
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
		return d.bytes;
	}

	private static ZipProjectFiles opened(byte[] zip, long most)
			throws Failure {
		try {
			return ZipProjectFiles.of(zip, most);
		} catch (ZipProjectFiles.Unusable e) {
			throw new Failure(e.tooLarge() ? Failure.Why.TOO_LARGE
					: Failure.Why.UNUSABLE, e.said(), e);
		}
	}

	// What the storage spoiled since is fetched again.
	private static boolean reads(byte[] zip) {
		try {
			ZipProjectFiles.of(zip);
			return true;
		} catch (ZipProjectFiles.Unusable e) {
			return false;
		}
	}

	// One file: follows redirects that stay https and inside the site,
	// reads at most limit bytes. 304 and 200 come back; other answers
	// are failures here.
	private Download download(URI url, int limit, String etag, Flight abort)
			throws Failure {
		return download(url, limit, etag, abort, USER_AGENT, false);
	}

	private Download download(URI url, int limit, String etag, Flight abort,
			String agent, boolean anywhere) throws Failure {
		URI current = url;
		int timeout = anywhere ? SLOW_MS : TIMEOUT_MS;
		for (int hops = 0; hops <= REDIRECTS; ++hops) {
			if (abort.aborted) {
				throw new Failure(Failure.Why.OFFLINE, "cancelled", null);
			}
			if (anywhere ? Address.outside(current.toString()) == null
					: !Address.isInside(root, current)) {
				throw new Failure(Failure.Why.REFUSED,
						"not https or not inside the site", null);
			}
			boolean answered = false;
			HttpURLConnection c = null;
			try {
				c = opener.open(current.toURL());
				abort.connection = c;
				c.setInstanceFollowRedirects(false);
				c.setConnectTimeout(timeout);
				c.setReadTimeout(timeout);
				c.setRequestProperty("User-Agent", agent);
				if (etag != null && !etag.isEmpty()) {
					c.setRequestProperty("If-None-Match", etag);
				}
				connect(c, timeout);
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
			} catch (SSLException e) {
				// The network is there: the site cannot be verified.
				throw new Failure(answered ? Failure.Why.CUT_OFF
						: Failure.Why.UNTRUSTED, e.getMessage(), e);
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

	// The connect timeout is for each address of a host in turn, and the
	// site has eight: from Android 8 on, this is one limit for all of them
	// together. Before, disconnect() does not end a connect(), so each
	// address still gets its own (for 7 as far as the source tells).
	// Whichever comes first, the limit or the connection, decides; a
	// connection the limit beat is none, whatever connect() made of being
	// cut off.
	private void connect(HttpURLConnection c, int timeout) throws IOException {
		AtomicBoolean decided = new AtomicBoolean();
		Runnable cancel = alarm.set(timeout, () -> {
			if (decided.compareAndSet(false, true)) {
				c.disconnect();
			}
		});
		try {
			c.connect();
		} catch (IOException | RuntimeException e) {
			if (decided.compareAndSet(false, true)) {
				throw e;
			}
		} finally {
			cancel.run();
		}
		// Also where connect() failed because the limit had cut it off.
		if (!decided.compareAndSet(false, true)) {
			throw new SocketTimeoutException("no connection in time");
		}
	}

	private static Runnable later(long ms, Runnable run) {
		ScheduledFuture<?> set = ALARMS.schedule(run, ms,
				TimeUnit.MILLISECONDS);
		return () -> set.cancel(false);
	}

	private static ScheduledThreadPoolExecutor alarms() {
		ScheduledThreadPoolExecutor alarms = new ScheduledThreadPoolExecutor(
				1, run -> {
			Thread thread = new Thread(run, "community-limit");
			thread.setDaemon(true);
			return thread;
		});
		// Nearly every one is cancelled long before its time.
		alarms.setRemoveOnCancelPolicy(true);
		return alarms;
	}

	private static byte[] body(HttpURLConnection c, int limit, Flight abort)
			throws IOException, Failure {
		int declared = c.getContentLength();
		if (declared > limit) {
			throw new Failure(Failure.Why.TOO_LARGE,
					Said.of(Said.Kind.FILE_TOO_LARGE), null);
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
							Said.of(Said.Kind.FILE_TOO_LARGE), null);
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
