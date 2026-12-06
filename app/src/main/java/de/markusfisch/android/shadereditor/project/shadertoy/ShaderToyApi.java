package de.markusfisch.android.shadereditor.project.shadertoy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyShader.Input;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyShader.Kind;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyShader.Pass;

/**
 * Gets a shader through the Shadertoy.com API with the user's own key:
 * one request for the shader, then one for each preset picture it
 * reads. The API serves only shaders whose authors chose "Public +
 * API". Call it off the main thread; nothing else asks the API.
 */
public final class ShaderToyApi {
	/**
	 * Whether the preset pictures a shader reads are fetched into its
	 * folder. Their licence is not stated anywhere; off, they read
	 * black, as after an import of the shader's JSON.
	 */
	public static final boolean FETCHES_MEDIA = true;
	/** Where the API is. */
	public static final String BASE = "https://www.shadertoy.com";
	/** The key sent to any other address than {@link #BASE}. */
	static final String FIXTURE_KEY = "fixture";

	/** What comes before a request for a shader. */
	public enum Step {
		/** Ask for a key: there is none. */
		KEY,
		/** Ask whether to spend a request on a link another app gave. */
		CONFIRM,
		FETCH
	}

	/** Why there is no shader. */
	public enum Failure {
		/** Its author did not offer it to apps, or there is none. */
		NOT_SERVED,
		/** The API did not take the key. */
		WRONG_KEY,
		/** The API said why; the detail is its words. */
		ERROR,
		/** The answer is not one of the API; the detail says how. */
		ANSWER,
		/** The API was not reached, or the answer broke off. */
		NO_CONNECTION
	}

	/**
	 * The shader's JSON and the pictures fetched by their sources; or
	 * why there is none, with a detail where the failure has one.
	 */
	public record Opened(String json, Map<String, byte[]> media,
			Failure failure, String detail) {
	}

	/** Gets an address; a test answers with what was recorded. */
	public interface Http {
		/** The answer; throws when there is none. */
		Answer get(String url) throws IOException;
	}

	public record Answer(int status, byte[] body) {
	}

	// A preset picture: the API names them so, and only a plain name
	// becomes the name of a file.
	private static final Pattern MEDIUM = Pattern.compile(
			"/media/a/[A-Za-z0-9_-]+\\.(?:png|jpe?g)");
	// The most bytes of all pictures of one shader: past it the rest
	// are left out.
	static final int ALL_MEDIA = 32 << 20;

	private final Http http;
	private final String base;

	/** @param base where the API is, {@link #BASE} but for tests */
	public ShaderToyApi(Http http, String base) {
		this.http = http;
		this.base = base;
	}

	/**
	 * What comes before opening a shader with key, null for none:
	 * typed tells whether the user typed its link into the app.
	 */
	public static Step step(String key, boolean typed) {
		return key == null || key.trim().isEmpty()
				? Step.KEY
				: typed ? Step.FETCH : Step.CONFIRM;
	}

	/**
	 * Return extra as the address to ask instead of {@link #BASE}, or
	 * null when it is none: only http(s) is asked.
	 */
	public static String base(String extra) {
		return extra != null && extra.matches("https?://[^\\s]+")
				? extra
				: null;
	}

	/**
	 * Get the shader with id and its preset pictures, with key, which
	 * only {@link #BASE} is sent: any other address gets
	 * {@link #FIXTURE_KEY}.
	 */
	public Opened open(String id, String key) {
		String sent = BASE.equals(base) ? key.trim() : FIXTURE_KEY;
		String json;
		try {
			Answer answer = http.get(base + "/api/v1/shaders/" + id +
					"?key=" + URLEncoder.encode(sent, "UTF-8"));
			if (answer.status() != HttpURLConnection.HTTP_OK) {
				return failed(Failure.ANSWER, "HTTP " + answer.status());
			}
			json = new String(answer.body(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			return failed(Failure.NO_CONNECTION, null);
		}
		Object root;
		try {
			root = Json.parse(json);
		} catch (Json.Malformed e) {
			return failed(Failure.ANSWER, "no JSON");
		}
		if (root instanceof Map<?, ?> map &&
				map.get("Error") instanceof String error) {
			return failed(failure(error), error);
		}
		Map<String, byte[]> media = new LinkedHashMap<>();
		ShaderToyShader shader = ShaderToyJson.read(json).shader();
		// What is not a shader, the import says why of.
		// One that cannot be had reads black, as it would without the
		// fetch, and the import says so.
		int all = 0;
		for (String source : shader != null ? media(shader) : List.<String>of()) {
			Answer answer;
			try {
				answer = http.get(base + source);
			} catch (IOException e) {
				continue;
			}
			if (answer.status() != HttpURLConnection.HTTP_OK) {
				continue;
			}
			all += answer.body().length;
			if (all > ALL_MEDIA) {
				break;
			}
			media.put(source, answer.body());
		}
		return new Opened(json, media, null, null);
	}

	/**
	 * The sources of the preset pictures the drawn passes of shader
	 * read, each once, in their order; none where
	 * {@link #FETCHES_MEDIA} is off.
	 */
	static List<String> media(ShaderToyShader shader) {
		List<String> sources = new ArrayList<>();
		if (!FETCHES_MEDIA) {
			return sources;
		}
		for (Pass pass : shader.passes()) {
			if (pass.kind() != Kind.IMAGE && pass.kind() != Kind.BUFFER) {
				continue;
			}
			for (Input input : pass.inputs()) {
				if (input.kind().equals("texture") &&
						MEDIUM.matcher(input.source()).matches() &&
						!sources.contains(input.source())) {
					sources.add(input.source());
				}
			}
		}
		return sources;
	}

	// The API says so in its error; its words are not documented.
	static Failure failure(String error) {
		String lower = error.toLowerCase(Locale.ROOT);
		return lower.contains("key")
				? Failure.WRONG_KEY
				: lower.contains("not found")
				? Failure.NOT_SERVED
				: Failure.ERROR;
	}

	private static Opened failed(Failure failure, String detail) {
		return new Opened(null, Map.of(), failure, detail);
	}

	/**
	 * {@link Http} over HttpURLConnection. {@link #stop} drops what is
	 * asked and every later request, from any thread. It sets no
	 * timeout: the user stops a request that hangs.
	 */
	public static final class Connection implements Http {
		// The most bytes of an answer: more is none.
		private static final int LONGEST = 16 << 20;

		private volatile HttpURLConnection current;
		private volatile boolean stopped;

		@Override
		public Answer get(String url) throws IOException {
			if (!(new URL(url).openConnection() instanceof
					HttpURLConnection connection)) {
				throw new IOException("not HTTP");
			}
			// A redirect is an answer the API does not give.
			connection.setInstanceFollowRedirects(false);
			current = connection;
			try {
				if (stopped) {
					throw new IOException("stopped");
				}
				int status = connection.getResponseCode();
				InputStream in = status < 400
						? connection.getInputStream()
						: connection.getErrorStream();
				return new Answer(status, in != null
						? read(in)
						: new byte[0]);
			} finally {
				connection.disconnect();
			}
		}

		public void stop() {
			stopped = true;
			HttpURLConnection connection = current;
			if (connection != null) {
				connection.disconnect();
			}
		}

		private static byte[] read(InputStream in) throws IOException {
			try (in) {
				ByteArrayOutputStream out = new ByteArrayOutputStream();
				byte[] buffer = new byte[8192];
				for (int n; (n = in.read(buffer)) > -1; ) {
					out.write(buffer, 0, n);
					if (out.size() > LONGEST) {
						throw new IOException("answer too long");
					}
				}
				return out.toByteArray();
			}
		}
	}
}
