package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// #pragma se output format= above an out variable: its texture has that
// format, the others the target's.
public class OutputFormatTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;";
	private static final String IDS = lines(HEAD,
			"#pragma se target format=rgba16f",
			"layout(location = 0) out vec4 flow;",
			"#pragma se output format=r32ui",
			"layout(location = 1) out uvec4 id;",
			"void main() { flow = vec4(1.0); id = uvec4(7u); }");
	private static final String MAIN = main(
			"#pragma se input \"a.frag\"", "uniform sampler2D flow;",
			"#pragma se input \"a.frag\" output=id",
			"uniform highp usampler2D id;");

	@Test
	public void eachTextureHasItsOwnFormat() {
		var engine = engine(MAIN, IDS);
		engine.draw(0);
		assertEquals(List.of(), engine.diagnostics);
		var device = engine.device;
		var draw = engine.draws("main.frag").get(0);
		int flow = draw.units().get(engine.unit("main.frag", "flow"));
		int id = draw.units().get(engine.unit("main.frag", "id"));
		assertEquals(GLES30.GL_HALF_FLOAT, (int) device.types.get(flow));
		assertEquals(GLES20.GL_UNSIGNED_INT, (int) device.types.get(id));
		assertEquals(GLES30.GL_RED_INTEGER, (int) device.layouts.get(id));
		// Beside whole numbers each is cleared by its own call.
		assertTrue(device.calls.containsAll(List.of(
				"clearColor " + flow + " 0 1.0", "clearWhole " + flow + " 1")));
		assertFalse(device.calls.contains("clear " + flow));
	}

	@Test
	public void theSheetNamesTheFormatOfEach() {
		var engine = engine(IDS, "");
		engine.draw(0);
		var sources = new PassInspector.Sources();
		engine.runtime.lastFrames(sources);
		assertEquals(2, sources.size());
		assertEquals(Format.RGBA16F, sources.get(0).format);
		assertEquals(Format.R32UI, sources.get(1).format);
	}

	// Without whole numbers one clear is enough.
	@Test
	public void coloursOfTwoFormatsAreClearedTogether() {
		var engine = engine(main("#pragma se input \"a.frag\" output=b",
				"uniform sampler2D b;", "#pragma se input \"a.frag\"",
				"uniform sampler2D a;"), lines(HEAD,
				"layout(location = 0) out vec4 a;",
				"// Any comment may stand between.",
				"#pragma se output format=r8", "",
				"layout(location = 1) out vec4 b;",
				"void main() { a = b = vec4(1.0); }"));
		engine.draw(0);
		assertEquals(List.of(), engine.diagnostics);
		int target = engine.draws("a.frag").get(0).target();
		assertTrue(engine.device.calls.contains("clear " + target));
		assertTrue(engine.device.layouts.containsValue(GLES30.GL_RED));
	}

	@Test
	public void aSingleOutVariableTakesItToo() {
		assertEquals(List.of(), problems(lines(HEAD,
				"#pragma se output format=rgba32ui",
				"uniform highp usampler2D backbuffer; out uvec4 color;",
				"void main() { color = texelFetch(backbuffer, ivec2(0), 0); }"),
				""));
	}

	@Test
	public void readersAreHeldToTheFormatOfWhatTheyRead() {
		assertEquals(List.of("main.frag:3: a.frag draws whole numbers, which " +
						"are read as uniform highp usampler2D id, not sampler2D"),
				problems(main("#pragma se input \"a.frag\" output=id",
						"uniform sampler2D id;"), IDS));
		assertEquals(List.of("main.frag:3: b reads a.frag, a target in " +
						"format=r32f, with a linear filter, which a 32-bit " +
						"float target does not allow, read it with " +
						"filter=nearest"),
				problems(main("#pragma se input \"a.frag\" output=b " +
								"filter=linear", "uniform sampler2D b;",
						"#pragma se input \"a.frag\" filter=linear",
						"uniform sampler2D a;"), lines(HEAD,
						"layout(location = 0) out vec4 a;",
						"#pragma se output format=r32f",
						"layout(location = 1) out vec4 b;",
						"void main() { a = b = vec4(1.0); }")));
	}

	@Test
	public void itsLineIsCheckedLikeTheOthers() {
		String out = "layout(location = 0) out vec4 a;";
		String end = "void main() { }";
		assertEquals(List.of("main.frag:3: #pragma se output needs an out " +
						"variable on the next line, layout(location = 1) " +
						"out vec4 name;"),
				problems(lines(HEAD, "#pragma se output format=r8",
						"uniform float time;", out, end), ""));
		assertEquals(List.of("main.frag:3: #pragma se output needs a format, " +
						"for example #pragma se output format=rgba16f"),
				problems(lines(HEAD, "#pragma se output", out, end), ""));
		assertEquals(List.of("main.frag:3: Only one #pragma se output may " +
						"annotate a declaration, remove one of them"),
				problems(lines(HEAD, "#pragma se output format=r8",
						"#pragma se output format=r8", out, end), ""));
		assertEquals(List.of("main.frag:4: a is a vec4, but format=r32ui " +
						"holds whole numbers without a sign, write out " +
						"uvec4 a;"),
				problems(lines(HEAD, "#pragma se output format=r32ui", out,
						end), ""));
	}

	@Test
	public void aFormatTheDeviceLacksIsRefusedAtTheVariable() {
		var engine = new FakeEngine(new FakeGlDevice(), prepare("main.frag",
				lines(HEAD, "#pragma se output format=r32f",
						"out vec4 a;", "void main() { a = vec4(1.0); }")),
				TargetFormats.of(3, ""));
		assertEquals(1, engine.diagnostics.size());
		assertEquals(4, engine.diagnostics.get(0).line());
		assertTrue(engine.diagnostics.get(0).message().startsWith(
				"format=r32f needs a device"));
	}

	@Test
	public void oneOutputThatCannotBlendRefusesTheDraw() {
		var preparation = prepare("main.frag", lines(HEAD,
						"layout(location = 0) out vec4 a;",
						"#pragma se output format=r32f",
						"layout(location = 1) out vec4 b;",
						"void main() { a = b = vec4(1.0); }"),
				"main.vert", lines(HEAD,
						"#pragma se draw points vertices=9 blend=add",
						"void main() { gl_Position = vec4(0.0); }"));
		assertEquals(List.of("main.vert:3: blend=add into a 32-bit float " +
						"target is not possible; write format=r16f in " +
						"main.frag"),
				texts(preparation.diagnostics()));
	}

	@NonNull
	private static String main(String... inputs) {
		return lines(HEAD, String.join("\n", inputs), "out vec4 color;",
				"void main() { color = vec4(0.0); }");
	}

	@NonNull
	private static FakeEngine engine(@NonNull String main, @NonNull String a) {
		var engine = new FakeEngine(prepare("main.frag", main, "a.frag", a),
				3);
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		return engine;
	}

	@NonNull
	private static List<String> problems(@NonNull String main,
			@NonNull String a) {
		var preparation = prepare("main.frag", main, "a.frag", a);
		var all = new ArrayList<ProjectDiagnostic>(preparation.diagnostics());
		if (preparation.plan() != null) {
			all.addAll(new FakeEngine(preparation, 3).diagnostics);
		}
		return texts(all);
	}

	@NonNull
	private static List<String> texts(@NonNull List<ProjectDiagnostic> all) {
		return all.stream().map(d -> d.file() + ":" + d.line() + ": " +
				d.message()).toList();
	}
}
