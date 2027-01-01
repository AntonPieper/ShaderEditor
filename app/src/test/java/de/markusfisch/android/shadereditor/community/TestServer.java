package de.markusfisch.android.shadereditor.community;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * A server inside the test, which speaks http. (The JDK's own HttpServer
 * is not on the classpath of Android unit tests.) The code under test
 * sees https://host/path; {@link #opener} sends such an address to
 * /host/path here, so that the https rule stays the code's own and every
 * host of a test is a folder of this server. An answer is given when the
 * test says so: a handler waits on a latch the test counts down.
 */
public final class TestServer implements AutoCloseable {
	/** Header names compare without case, as they do on the wire. */
	public static final class Headers extends TreeMap<String, List<String>> {
		Headers() {
			super(String.CASE_INSENSITIVE_ORDER);
		}

		void add(String name, String value) {
			computeIfAbsent(name, k -> new ArrayList<>()).add(value);
		}

		public String getFirst(String name) {
			List<String> values = get(name);
			return values == null ? null : values.get(0);
		}
	}

	/** One request and the answer to it, as much of both as the tests use. */
	public static final class Exchange {
		private final Socket socket;
		private final String path;
		private final Headers request;
		private final Headers response = new Headers();
		private OutputStream out;

		private Exchange(Socket socket, String path, Headers request) {
			this.socket = socket;
			this.path = path;
			this.request = request;
		}

		String path() {
			return path;
		}

		Headers getRequestHeaders() {
			return request;
		}

		Headers getResponseHeaders() {
			return response;
		}

		/** length: -1 no body, 0 as long as the body is written, else its size. */
		void sendResponseHeaders(int status, long length) throws IOException {
			StringBuilder head = new StringBuilder("HTTP/1.1 " + status + " X\r\n");
			for (Map.Entry<String, List<String>> e : response.entrySet()) {
				for (String value : e.getValue()) {
					head.append(e.getKey()).append(": ").append(value)
							.append("\r\n");
				}
			}
			head.append("Connection: close\r\n");
			if (length != 0) {
				head.append("Content-Length: ").append(Math.max(length, 0))
						.append("\r\n");
			}
			String text = head.append("\r\n").toString();
			out = socket.getOutputStream();
			out.write(text.getBytes(StandardCharsets.ISO_8859_1));
			out.flush();
		}

		OutputStream getResponseBody() {
			return out;
		}

		void close() throws IOException {
			socket.close();
		}
	}

	public interface Answer {
		void answer(Exchange exchange) throws IOException;
	}

	/** What the server was asked: the path and the headers as sent. */
	public record Seen(String path, Headers headers) {
	}

	private final ServerSocket socket;
	private final Thread acceptor;
	private final ExecutorService pool = Executors.newCachedThreadPool();
	private final Map<String, Answer> answers = new HashMap<>();
	private final List<Seen> seen = Collections.synchronizedList(new ArrayList<>());
	private final List<HttpURLConnection> connections =
			Collections.synchronizedList(new ArrayList<>());
	private final List<String> opened = Collections.synchronizedList(new ArrayList<>());

	public TestServer() throws IOException {
		socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
		acceptor = new Thread(() -> {
			while (!socket.isClosed()) {
				try {
					Socket client = socket.accept();
					pool.execute(() -> serve(client));
				} catch (IOException e) {
					return;
				}
			}
		});
		acceptor.start();
	}

	private void serve(Socket client) {
		try {
			BufferedReader in = new BufferedReader(new InputStreamReader(
					client.getInputStream(), StandardCharsets.ISO_8859_1));
			String[] line = in.readLine().split(" ");
			Headers headers = new Headers();
			for (String h; (h = in.readLine()) != null && !h.isEmpty();) {
				int colon = h.indexOf(':');
				headers.add(h.substring(0, colon), h.substring(colon + 1).trim());
			}
			String path = line[1];
			seen.add(new Seen(path, headers));
			Answer answer;
			synchronized (answers) {
				answer = answers.get(path);
			}
			Exchange exchange = new Exchange(client, path, headers);
			if (answer == null) {
				reply(exchange, 404, new byte[0]);
			} else {
				answer.answer(exchange);
			}
		} catch (IOException e) {
			// The client went away; the test says what it expects of that.
		} finally {
			try {
				client.close();
			} catch (IOException e) {
				// Nothing more to do.
			}
		}
	}

	/** Answer path ("/host/file") with a handler. */
	public void on(String path, Answer answer) {
		synchronized (answers) {
			answers.put(path, answer);
		}
	}

	public void on(String path, String body) {
		on(path, e -> reply(e, 200, body.getBytes(StandardCharsets.UTF_8)));
	}

	void on(String path, byte[] body, String etag) {
		on(path, e -> {
			if (etag.equals(e.getRequestHeaders().getFirst("If-None-Match"))) {
				reply(e, 304, new byte[0]);
			} else {
				e.getResponseHeaders().add("ETag", etag);
				reply(e, 200, body);
			}
		});
	}

	/** A handler that tells it arrived, waits for the latch, then runs answer. */
	public static Answer after(CountDownLatch release, CountDownLatch arrived,
			Answer answer) {
		return e -> {
			arrived.countDown();
			try {
				if (!release.await(30, TimeUnit.SECONDS)) {
					throw new IOException("the test never let the server go");
				}
			} catch (InterruptedException ex) {
				throw new IOException(ex);
			}
			answer.answer(e);
		};
	}

	public static void reply(Exchange e, int status, byte[] body) throws IOException {
		e.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
		if (body.length > 0) {
			e.getResponseBody().write(body);
			e.getResponseBody().flush();
		}
		e.close();
	}

	public static void redirect(Exchange e, String to) throws IOException {
		e.getResponseHeaders().add("Location", to);
		reply(e, 302, new byte[0]);
	}

	/** The first half of body, which was to be whole. */
	public static void cut(Exchange e, byte[] body) throws IOException {
		e.sendResponseHeaders(200, body.length);
		e.getResponseBody().write(body, 0, body.length / 2);
		e.getResponseBody().flush();
		e.close();
	}

	public List<Seen> seen() {
		synchronized (seen) {
			return new ArrayList<>(seen);
		}
	}

	/** The addresses the code asked to open, https as it saw them. */
	List<String> opened() {
		synchronized (opened) {
			return new ArrayList<>(opened);
		}
	}

	List<HttpURLConnection> connections() {
		synchronized (connections) {
			return new ArrayList<>(connections);
		}
	}

	/** A site that asks nobody but this server. */
	public Site site(URI root) {
		return new Site(root, null, null, opener());
	}

	Site.Opener opener() {
		return url -> {
			opened.add(url.toString());
			if (!url.getProtocol().equals("https")) {
				throw new AssertionError("opened " + url);
			}
			URL local = new URL("http://127.0.0.1:" + socket.getLocalPort() +
					"/" + url.getHost() + url.getFile());
			HttpURLConnection c = (HttpURLConnection) local.openConnection();
			connections.add(c);
			return c;
		};
	}

	// Returns once the port refuses. Closing alone does not: while a thread
	// still sits in accept(), Linux may hand it one more connection, which
	// nobody then serves or closes, so whoever made it waits out its limit.
	@Override
	public void close() {
		try {
			socket.close();
		} catch (IOException e) {
			// Closing is all there is to do.
		}
		try {
			acceptor.join();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		pool.shutdownNow();
	}
}
