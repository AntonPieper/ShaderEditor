package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.opengl.GLES20;
import android.opengl.GLES30;

import org.junit.Test;

import java.util.EnumSet;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;

// The formats, GL's own names, are one table: what a format is
// (channels and bits) says what a context does with it.
public class FormatsTest {
	private static final String ALL = "GL_EXT_color_buffer_float " +
			"GL_EXT_color_buffer_half_float";
	private static final String MAIN = lines(
			"#ifdef GL_FRAGMENT_PRECISION_HIGH",
			"precision highp float;",
			"#else",
			"precision mediump float;",
			"#endif",
			"void main(void) { gl_FragColor = vec4(1.0); }");

	@Test
	public void theTableGivesGlsOwnFormatLayoutAndType() {
		var es3 = TargetFormats.of(3, ALL);
		assertEquals(GLES30.GL_R8, es3.internalFormat(Format.R8));
		assertEquals(GLES30.GL_RG8, es3.internalFormat(Format.RG8));
		// As it always was: the unsized one, so nothing changes for it.
		assertEquals(GLES20.GL_RGBA, es3.internalFormat(Format.RGBA8));
		assertEquals(GLES30.GL_R16F, es3.internalFormat(Format.R16F));
		assertEquals(GLES30.GL_RG16F, es3.internalFormat(Format.RG16F));
		assertEquals(GLES30.GL_RGBA16F, es3.internalFormat(Format.RGBA16F));
		assertEquals(GLES30.GL_R32F, es3.internalFormat(Format.R32F));
		assertEquals(GLES30.GL_RG32F, es3.internalFormat(Format.RG32F));
		assertEquals(GLES30.GL_RGBA32F, es3.internalFormat(Format.RGBA32F));
		assertEquals(GLES30.GL_R32UI, es3.internalFormat(Format.R32UI));
		assertEquals(GLES30.GL_RG32UI, es3.internalFormat(Format.RG32UI));
		assertEquals(GLES30.GL_RGBA32UI, es3.internalFormat(Format.RGBA32UI));
		for (var format : Format.values()) {
			if (format.whole) {
				assertEquals(format.channels == 1 ? GLES30.GL_RED_INTEGER
								: format.channels == 2 ? GLES30.GL_RG_INTEGER
								: GLES30.GL_RGBA_INTEGER,
						es3.layout(format));
				assertEquals(GLES20.GL_UNSIGNED_INT, es3.type(format));
				continue;
			}
			assertEquals(format.channels == 1 ? GLES30.GL_RED
							: format.channels == 2 ? GLES30.GL_RG
							: GLES20.GL_RGBA,
					es3.layout(format));
			assertEquals(format.bits == 8 ? GLES20.GL_UNSIGNED_BYTE
							: format.bits == 16 ? GLES30.GL_HALF_FLOAT
							: GLES20.GL_FLOAT,
					es3.type(format));
		}
	}

	@Test
	public void gles2HasRgba8AndRgba16fAndRefusesTheOthersByName() {
		var es2 = TargetFormats.of(2, "GL_OES_texture_half_float " +
				"GL_EXT_color_buffer_half_float");
		assertEquals(EnumSet.of(Format.RGBA8, Format.RGBA16F), es2.drawn());
		assertEquals("format=r8 needs OpenGL ES 3.0, which this device " +
				"does not have; use format=rgba8", es2.refusal(Format.R8)
						.english());
		// Never drawn as something wider: rg16f is not rgba16f here.
		assertEquals("format=rg16f needs OpenGL ES 3.0, which this device " +
				"does not have; use format=rgba16f",
				es2.refusal(Format.RG16F).english());
		assertTrue(es2.refusal(Format.R32F).english().startsWith(
				"format=r32f needs OpenGL ES 3.0 and a device that draws " +
						"into 32-bit float textures"));
		assertEquals(GLES20.GL_RGBA, es2.internalFormat(Format.RGBA16F));
		assertEquals(GLES20.GL_RGBA, es2.layout(Format.RGBA16F));
	}

	@Test
	public void gles3DrawsEightBitByItselfAndHalfFloatsWithRgba16fsExtension() {
		var bare = TargetFormats.of(3, "");
		assertEquals(EnumSet.of(Format.R8, Format.RG8, Format.RGBA8),
				bare.drawn());
		assertEquals(EnumSet.of(Format.R8, Format.RG8, Format.RGBA8,
						Format.R16F, Format.RG16F, Format.RGBA16F),
				TargetFormats.of(3, "GL_EXT_color_buffer_half_float").drawn());
		// The 32-bit ones need EXT_color_buffer_float only, not half floats.
		assertEquals(EnumSet.range(Format.R8, Format.RGBA32F),
				TargetFormats.of(3, "GL_EXT_color_buffer_float").drawn());
	}

	@Test
	public void aRefusalNamesTheNearestFormatTheDeviceDraws() {
		var halves = TargetFormats.of(3, "GL_EXT_color_buffer_half_float");
		assertTrue(halves.refusal(Format.R32F).english()
				.endsWith("; use format=r16f"));
		assertTrue(halves.refusal(Format.RGBA32F).english()
				.endsWith("; use format=rgba16f"));
		var bare = TargetFormats.of(3, "");
		assertTrue(bare.refusal(Format.RG16F).english()
				.endsWith("; use format=rg8"));
		assertTrue(bare.refusal(Format.R32F).english()
				.endsWith("; use format=r8"));
	}

	@Test
	public void filteringAndMipmapsAskTheTableToo() {
		var formats = TargetFormats.of(3, ALL);
		for (var format : Format.values()) {
			assertEquals(format.bits < 32, formats.filters(format));
			var why = formats.noMipmaps(format, 8, 4);
			assertEquals(format.bits == 32
							? "format=" + format.name().toLowerCase() +
							" is read with filter=nearest only" : null,
					why == null ? null : why.english());
		}
		assertFalse(TargetFormats.of(2, "").filters(Format.R32F));
	}

	// Only what a build uses is asked, once, and only what GL does not
	// promise: no eight-bit format is tried.
	@Test
	public void aContextIsAskedOnceForEachFormatABuildUses() {
		var device = new FakeGlDevice();
		device.extensions = ALL;
		var formats = device.targetFormats(3);
		assertFalse(device.calls.contains("createFramebuffer"));
		formats = device.tried(formats,
				List.of(Format.R8, Format.RG16F, Format.R32F));
		assertEquals(2, device.calls.stream()
				.filter("createFramebuffer"::equals).count());
		device.tried(formats, List.of(Format.R8, Format.RG16F, Format.R32F));
		assertEquals(2, device.calls.stream()
				.filter("createFramebuffer"::equals).count());
		assertEquals(Boolean.TRUE, formats.tried().get(Format.RG16F));
		assertFalse(formats.tried().containsKey(Format.RGBA16F));
	}

	@Test
	public void aFormatTheDeviceFailsIsRefusedAloneAndNamesAnother() {
		var device = new FakeGlDevice();
		device.extensions = ALL;
		device.drawsFloat = false;
		var formats = device.tried(device.targetFormats(3),
				List.of(Format.RG16F, Format.RG32F));
		assertNull(formats.refusal(Format.RG16F));
		assertEquals("format=rg32f needs a device that draws into 32-bit " +
						"float textures, which this device cannot do: it " +
						"names EXT_color_buffer_float, but drawing into a " +
						"32-bit float texture failed; use format=rg16f",
				formats.refusal(Format.RG32F).english());
	}

	@Test
	public void aPassOfOneChannelAllocatesATextureOfOneChannel() {
		var engine = new FakeEngine(prepare("main.frag", lines(
				"#pragma se output format=rg16f", MAIN)), 3);
		assertNotNull(engine.runtime);
		engine.resize(8, 4);
		engine.draw(0);
		assertEquals(List.of(), engine.diagnostics);
		assertEquals(List.of(GLES30.GL_RG), List.copyOf(
				new java.util.HashSet<>(engine.device.layouts.values())));
	}
}
