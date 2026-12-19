package de.markusfisch.android.shadereditor.project.shadertoy;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyApi.Answer;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyApi.Failure;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyApi.Opened;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyApi.Step;

public class ShaderToyApiTest {
	private static final String BASE = "http://api.test";
	// Only the API gets the user's key.
	private static final String SHADER = BASE +
			"/api/v1/shaders/fixtr4?key=fixture";

	// Answers with what was recorded for an address, and none for any
	// other; keeps what was asked.
	private static final class Recorded implements ShaderToyApi.Http {
		final Map<String, Answer> answers = new HashMap<>();
		final List<String> asked = new ArrayList<>();

		Recorded answer(String url, int status, String body) {
			return answer(url, status, body.getBytes(StandardCharsets.UTF_8));
		}

		Recorded answer(String url, int status, byte[] body) {
			answers.put(url, new Answer(status, body));
			return this;
		}

		@Override
		public Answer get(String url) throws IOException {
			asked.add(url);
			Answer answer = answers.get(url);
			if (answer == null) {
				throw new IOException("no connection");
			}
			return answer;
		}
	}

	private static Opened open(Recorded http) {
		return new ShaderToyApi(http, BASE).open("fixtr4", " k+y ");
	}

	@Test
	public void aShaderComesWithThePresetPicturesItsPassesRead() {
		String json = Fixtures.text("media.json");
		Recorded http = new Recorded()
				.answer(SHADER, 200, json)
				.answer(BASE + "/media/a/stone.jpg", 200, "stone")
				.answer(BASE + "/media/a/wood.jpg", 200, "wood");
		Opened opened = open(http);
		assertNull(opened.failure());
		assertEquals(json, opened.json());
		assertEquals(List.of("/media/a/stone.jpg", "/media/a/wood.jpg"),
				new ArrayList<>(opened.media().keySet()));
		assertArrayEquals("wood".getBytes(StandardCharsets.UTF_8),
				opened.media().get("/media/a/wood.jpg"));
		// One request for the shader, one per picture, nothing else.
		assertEquals(List.of(SHADER, BASE + "/media/a/stone.jpg",
				BASE + "/media/a/wood.jpg"), http.asked);
	}

	// Only the textures of drawn passes, each once, and only a plain
	// name of the documented path: not cubemaps, volumes, sounds,
	// videos, buffers, or a name that would leave the folder.
	@Test
	public void theMediaAreThePresetTexturesOfDrawnPasses() {
		assertEquals(List.of("/media/a/stone.jpg", "/media/a/wood.jpg"),
				ShaderToyApi.media(ShaderToyJson.read(
						Fixtures.text("media.json")).shader()));
		assertEquals(List.of(), ShaderToyApi.media(ShaderToyJson.read(
				Fixtures.text("ripples.json")).shader()));
		String twice = "{\"Shader\": {\"renderpass\": [" +
				"{\"type\": \"image\", \"code\": \"\", \"inputs\": [" +
				input(0, "/media/a/a.png") + "," +
				input(1, "/media/a/a.png") + "," +
				input(2, "/media/a/../../b.png") + "," +
				input(3, "https://example.com/media/a/c.png") + "]}," +
				"{\"type\": \"sound\", \"code\": \"\", \"inputs\": [" +
				input(0, "/media/a/d.png") + "]}]}}";
		assertEquals(List.of("/media/a/a.png"), ShaderToyApi.media(
				ShaderToyJson.read(twice).shader()));
	}

	private static String input(int channel, String source) {
		return "{\"channel\": " + channel + ", \"ctype\": \"texture\", " +
				"\"src\": \"" + source + "\"}";
	}

	// The user's key goes to the API and nowhere else: a debug build
	// may be told another address by any app.
	@Test
	public void onlyTheApiGetsTheKey() {
		String api = ShaderToyApi.BASE + "/api/v1/shaders/fixtr4?key=k%2By";
		Recorded http = new Recorded().answer(api, 200,
				Fixtures.text("rings.json"));
		assertNull(new ShaderToyApi(http, ShaderToyApi.BASE)
				.open("fixtr4", " k+y ").failure());
		assertEquals(List.of(api), http.asked);
	}

	// A picture that is not there, breaks off, or is too long reads
	// black, as without the fetch; the shader still opens.
	@Test
	public void aPictureThatCannotBeHadIsLeftOut() {
		Recorded http = new Recorded()
				.answer(SHADER, 200, Fixtures.text("media.json"))
				.answer(BASE + "/media/a/stone.jpg", 404, "")
				.answer(BASE + "/media/a/wood.jpg", 200, "wood");
		assertEquals(List.of("/media/a/wood.jpg"),
				new ArrayList<>(open(http).media().keySet()));
		http.answers.remove(BASE + "/media/a/wood.jpg");
		Opened opened = open(http);
		assertNull(opened.failure());
		assertEquals(Map.of(), opened.media());
	}

	// Past the bytes all pictures may have, the rest are left out and
	// not asked for.
	@Test
	public void picturesPastTheLimitAreLeftOut() {
		String json = "{\"Shader\": {\"renderpass\": [" +
				"{\"type\": \"image\", \"code\": \"\", \"inputs\": [" +
				input(0, "/media/a/a.png") + "," +
				input(1, "/media/a/b.png") + "," +
				input(2, "/media/a/c.png") + "]}]}}";
		byte[] big = new byte[ShaderToyApi.ALL_MEDIA / 2 + 1];
		Recorded http = new Recorded().answer(SHADER, 200, json)
				.answer(BASE + "/media/a/a.png", 200, big)
				.answer(BASE + "/media/a/b.png", 200, big)
				.answer(BASE + "/media/a/c.png", 200, "c");
		assertEquals(List.of("/media/a/a.png"),
				new ArrayList<>(open(http).media().keySet()));
		assertEquals(List.of(SHADER, BASE + "/media/a/a.png",
				BASE + "/media/a/b.png"), http.asked);
	}

	@Test
	public void whatTheApiSaysIsWhatTheUserIsTold() {
		assertFailure(Failure.NOT_SERVED, "Shader not found",
				"{\"Error\": \"Shader not found\"}");
		assertFailure(Failure.WRONG_KEY, "Invalid key",
				"{\"Error\": \"Invalid key\"}");
		assertFailure(Failure.ERROR, "Too many requests",
				"{\"Error\": \"Too many requests\"}");
		assertFailure(Failure.ANSWER, "no JSON", "<html>Just a moment");
		Recorded http = new Recorded().answer(SHADER, 503, "{}");
		assertEquals(Failure.ANSWER, open(http).failure());
		assertEquals("HTTP 503", open(http).detail());
		assertEquals(Failure.NO_CONNECTION, open(new Recorded()).failure());
	}

	private static void assertFailure(Failure failure, String detail,
			String body) {
		Opened opened = open(new Recorded().answer(SHADER, 200, body));
		assertEquals(failure, opened.failure());
		assertEquals(detail, opened.detail());
		assertNull(opened.json());
	}

	// Without a key the user is asked for one; a link another app gave
	// spends a request only when the user says so.
	@Test
	public void beforeARequestComesAKeyAndForAnotherAppsLinkAYes() {
		assertEquals(Step.KEY, ShaderToyApi.step(null, true));
		assertEquals(Step.KEY, ShaderToyApi.step(" ", false));
		assertEquals(Step.CONFIRM, ShaderToyApi.step("k", false));
		assertEquals(Step.FETCH, ShaderToyApi.step("k", true));
	}

	// Only an http(s) address replaces the API's.
	@Test
	public void anotherAddressIsHttpOnly() {
		assertEquals("http://127.0.0.1:8765",
				ShaderToyApi.base("http://127.0.0.1:8765"));
		assertEquals("https://example.com",
				ShaderToyApi.base("https://example.com"));
		assertNull(ShaderToyApi.base(null));
		assertNull(ShaderToyApi.base("file:///tmp"));
		assertNull(ShaderToyApi.base("content://x/y"));
		assertNull(ShaderToyApi.base("http://"));
		assertNull(ShaderToyApi.base("http://a b"));
	}

	// What is no HTTP address is no connection, not a crash.
	@Test
	public void anAddressThatIsNoHttpIsNoConnection() {
		assertEquals(Failure.NO_CONNECTION, new ShaderToyApi(
				new ShaderToyApi.Connection(), "file:///tmp")
				.open("fixtr4", "k").failure());
	}

	// A redirect is an answer the API does not give: it is not
	// followed, to wherever it leads.
	@Test
	public void aRedirectIsNotFollowed() throws IOException {
		try (ServerSocket api = new ServerSocket(0, 1,
				InetAddress.getLoopbackAddress())) {
			Thread server = new Thread(() -> {
				try (Socket socket = api.accept()) {
					BufferedReader in = new BufferedReader(
							new InputStreamReader(socket.getInputStream(),
									StandardCharsets.ISO_8859_1));
					for (String line; (line = in.readLine()) != null &&
							!line.isEmpty(); ) {
						// The request, unread.
					}
					socket.getOutputStream().write(("HTTP/1.1 302 Found\r\n" +
							"Location: http://127.0.0.1:1/elsewhere\r\n" +
							"Content-Length: 0\r\nConnection: close\r\n\r\n")
							.getBytes(StandardCharsets.ISO_8859_1));
				} catch (IOException ignored) {
					// The test fails on its side.
				}
			});
			server.setDaemon(true);
			server.start();
			assertEquals(302, new ShaderToyApi.Connection().get(
					"http://127.0.0.1:" + api.getLocalPort() + "/").status());
		}
	}
}
