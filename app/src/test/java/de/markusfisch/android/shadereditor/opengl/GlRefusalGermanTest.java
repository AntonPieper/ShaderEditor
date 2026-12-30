package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.graphics.Bitmap;
import android.opengl.GLES20;

import androidx.annotation.NonNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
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
	public void whatIsNotCreatedIsSaidInGerman() {
		for (var expected : new String[][]{
				{"fragment", "Der Shader kann nicht erstellt werden; " +
						"starte die App neu"},
				{"program", "Das Programm kann nicht erstellt werden; " +
						"starte die App neu"},
		}) {
			assertEquals(expected[1], words(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.ERROR,
					expected[0].equals("program")
							? "Cannot create program; restart the app"
							: "Cannot create shader; restart the app",
					null, 0)));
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
	public void tilesThatAreNotKeptAreSaidInGerman() {
		var device = new FakeGlDevice();
		// The presentation, main.frag, mask.frag, then what copies tiles.
		device.fail("createProgram", 4);
		var engine = new FakeEngine(device, prepare("main.frag", lines(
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
						MAIN)), TargetFormats.of(3, ""));
		assertEquals("Die Kacheln können nicht behalten werden: link " +
				"failed; starte die App neu",
				words(engine.diagnostics.get(0)));
	}

	@Test
	public void anImageThatIsNotUploadedIsSaidInGerman() {
		var device = new FakeGlDevice();
		device.fail("uploadTexture2D", 1);
		var png = new ByteArrayOutputStream();
		Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
				.compress(Bitmap.CompressFormat.PNG, 100, png);
		var files = Map.of(
				path("main.frag"), new ProjectFiles.Content(lines(
						"#pragma se input \"a.png\"",
						"uniform sampler2D a;",
						MAIN).getBytes(StandardCharsets.UTF_8), "1"),
				path("a.png"), new ProjectFiles.Content(png.toByteArray(),
						"2"));
		var engine = new FakeEngine(device, Preparation.prepare(files::get,
				path("main.frag"), ProjectLimits.DEFAULT, BuiltinNames.ALL),
				TargetFormats.of(3, ""));
		assertEquals("a.png: upload failed",
				words(engine.diagnostics.get(0)));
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
