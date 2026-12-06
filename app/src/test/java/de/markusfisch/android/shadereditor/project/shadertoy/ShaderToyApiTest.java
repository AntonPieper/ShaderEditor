package de.markusfisch.android.shadereditor.project.shadertoy;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyApi.Answer;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyApi.Failure;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyApi.Opened;

public class ShaderToyApiTest {
	private static final String BASE = "http://api.test";
	private static final String SHADER = BASE +
			"/api/v1/shaders/fixtr4?key=k%2By";

	// Answers with what was recorded for an address, and none for any
	// other; keeps what was asked.
	private static final class Recorded implements ShaderToyApi.Http {
		final Map<String, Answer> answers = new HashMap<>();
		final List<String> asked = new ArrayList<>();

		Recorded answer(String url, int status, String body) {
			answers.put(url, new Answer(status,
					body.getBytes(StandardCharsets.UTF_8)));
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

	// A picture that is not there reads black, as without the fetch;
	// a connection that breaks off is no shader.
	@Test
	public void aMissingPictureIsLeftOutALostConnectionIsNoShader() {
		Recorded http = new Recorded()
				.answer(SHADER, 200, Fixtures.text("media.json"))
				.answer(BASE + "/media/a/stone.jpg", 404, "")
				.answer(BASE + "/media/a/wood.jpg", 200, "wood");
		assertEquals(List.of("/media/a/wood.jpg"),
				new ArrayList<>(open(http).media().keySet()));
		http.answers.remove(BASE + "/media/a/wood.jpg");
		assertEquals(Failure.NO_CONNECTION, open(http).failure());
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

	// Without a key nothing is asked.
	@Test
	public void withoutAKeyNothingIsAsked() {
		Recorded http = new Recorded();
		ShaderToyApi api = new ShaderToyApi(http, BASE);
		assertEquals(Failure.NO_KEY, api.open("fixtr4", null).failure());
		assertEquals(Failure.NO_KEY, api.open("fixtr4", " ").failure());
		assertEquals(List.of(), http.asked);
	}
}
