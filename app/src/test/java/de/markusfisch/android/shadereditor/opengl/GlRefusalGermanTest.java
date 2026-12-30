package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.widget.SaidWords;

// What a driver that fails is told in the reader's language: each from the
// failure itself.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "de")
public class GlRefusalGermanTest {
	private static final String MAIN = "void main() {}\n";

	// A driver that makes nothing and reports an error.
	@Implements(GLES20.class)
	public static class Broken {
		static int error;

		@Implementation
		protected static int glGetError() {
			int told = error;
			error = GLES20.GL_NO_ERROR;
			return told;
		}
	}

	@Test
	@Config(shadows = Broken.class)
	public void aGlErrorIsSaidInGerman() {
		Broken.error = GLES20.GL_OUT_OF_MEMORY;
		assertEquals("glGenSamplers ist mit GL-Fehler 0x505 gescheitert",
				SaidWords.of(RuntimeEnvironment.getApplication(),
						GlDevice.said(new GlDevice().takeError(
								"glGenSamplers"))));
	}

	@Test
	@Config(sdk = 23, shadows = GlDeviceProgramsTest.Driver.class)
	public void whatIsNotCreatedIsSaidInGerman() {
		for (var expected : new String[][]{
				{"fragment name", "Der Shader kann nicht erstellt werden; " +
						"starte die App neu"},
				{"program name", "Das Programm kann nicht erstellt werden; " +
						"starte die App neu"},
		}) {
			GlDeviceProgramsTest.Driver.extensions = "";
			GlDeviceProgramsTest.Driver.fails = expected[0];
			GlDeviceProgramsTest.Driver.made = Boolean.TRUE;
			var device = new GlDevice();
			device.createContextResources(2);
			assertEquals(expected[1], words(device.createProgram("vertex",
					null, "fragment", null).getInfoLog().get(0)));
		}
	}

	@Test
	public void aThumbnailThatIsNotMadeIsSaidInGerman() {
		var device = new FakeGlDevice();
		var pipeline = new ShaderRenderPipeline(device, ThumbnailCut.WIDTH);
		device.fail("attachColor", 1);
		assertEquals("Das Vorschaubild kann nicht erstellt werden: " +
						"attach failed; starte die App neu",
				words(pipeline.createContextResources().get(0)));
		pipeline = new ShaderRenderPipeline(device, ThumbnailCut.WIDTH);
		device.fail("checkFramebufferStatus", 1);
		assertEquals("Das Vorschaubild kann nicht erstellt werden: " +
						"Framebuffer unvollständig: 0x8cd6; starte die App neu",
				words(pipeline.createContextResources().get(0)));
	}

	@Test
	public void aTargetThatIsNotDrawnIntoIsSaidInGerman() {
		var device = new FakeGlDevice();
		var engine = new FakeEngine(device, prepare("main.frag", lines(
				"uniform sampler2D backbuffer;",
				"void main() {gl_FragColor = texture2D(backbuffer, " +
						"vec2(0));}")), TargetFormats.of(3, ""));
		device.fail("checkFramebufferStatus", 1);
		engine.resize(8, 4);
		assertEquals("In ein Ziel von 8x4 in format=rgba8 kann nicht " +
						"gezeichnet werden, Framebuffer unvollständig: 0x8cd6",
				words(engine.diagnostics.get(0)));
	}

	@Test
	public void samplersThatAreNotMadeAreSaidInGerman() {
		var device = new FakeGlDevice();
		device.fail("createSampler", 1);
		var engine = new FakeEngine(device, prepare("main.frag", lines(
						"#pragma se input \"a.frag\"",
						"uniform sampler2D a;",
						MAIN),
				"a.frag", MAIN), TargetFormats.of(3, ""));
		assertEquals("Die Sampler der Eingänge können nicht erstellt " +
						"werden: GL hat einem Sampler keinen Namen gegeben; " +
						"starte die App neu",
				words(engine.diagnostics.get(0)));
	}

	@Test
	public void tilesTheDriverRefusesAreSaidInGerman() {
		var device = new FakeGlDevice();
		// The presentation, main.frag, mask.frag, then what copies tiles.
		device.fail("createProgram", 4);
		// The same text is refused after a restart too.
		assertEquals("Die Kacheln können nicht behalten werden: link failed",
				words(tiles(device)));
	}

	@Test
	public void tilesWithoutAProgramSayRestartOnce() {
		var device = new FakeGlDevice() {
			private int programs;

			@NonNull
			@Override
			GlProgramBuildResult createProgram(@NonNull String vertex,
					@Nullable SourceMap vertexMap, @NonNull String fragment,
					@Nullable SourceMap fragmentMap) {
				// What GlDevice returns when glCreateProgram() gives 0.
				return ++programs == 4
						? GlProgramBuildResult.failure(List.of(
								ProjectDiagnostic.error("Cannot create " +
										"program; restart the app")))
						: super.createProgram(vertex, vertexMap, fragment,
								fragmentMap);
			}
		};
		assertEquals("Die Kacheln können nicht behalten werden: Das " +
						"Programm kann nicht erstellt werden; starte die App " +
						"neu",
				words(tiles(device)));
	}

	@NonNull
	private static ProjectDiagnostic tiles(@NonNull FakeGlDevice device) {
		return new FakeEngine(device, prepare("main.frag", lines(
						"#version 300 es",
						"#pragma se pass steps=1 where=\"mask.frag\"",
						"#pragma se input self frame=previous",
						"uniform sampler2D self;",
						"out vec4 o;",
						MAIN),
				"mask.frag", lines(
						"#version 300 es",
						"#pragma se pass size=1x1",
						"out vec4 o;",
						MAIN)), TargetFormats.of(3, "")).diagnostics.get(0);
	}

	@Test
	public void aCameraWithoutATextureIsSaidInGerman() {
		var device = new FakeGlDevice();
		device.fail("createExternalTexture", 1);
		var engine = new FakeEngine(device, prepare("main.frag", lines(
				"#extension GL_OES_EGL_image_external : require",
				"uniform samplerExternalOES cameraBack;",
				MAIN)), TargetFormats.of(3, ""));
		var said = new ArrayList<String>();
		for (var diagnostic : engine.diagnostics) {
			said.add(words(diagnostic));
		}
		assertEquals(List.of("Die Textur von cameraBack kann nicht erstellt " +
				"werden: GL hat dem Objekt keinen Namen gegeben; starte die " +
				"App neu"), said);
	}

	private static String words(@NonNull ProjectDiagnostic diagnostic) {
		return SaidWords.of(RuntimeEnvironment.getApplication(), diagnostic);
	}
}
