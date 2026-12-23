package de.markusfisch.android.shadereditor.opengl;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;

final class ShaderRenderPipeline {
	record SurfaceProgram(
			@NonNull GlProgram program,
			int resolutionLocation,
			int limitLocation,
			int cutLocation,
			int scaleLocation,
			int offsetLocation,
			int frameUnit) {
		@NonNull
		static SurfaceProgram of(@NonNull GlDevice device, @NonNull GlProgram program) {
			return new SurfaceProgram(
					program,
					device.getUniformLocation(program, SURFACE_RESOLUTION),
					device.getUniformLocation(program, SURFACE_LIMIT),
					device.getUniformLocation(program, SURFACE_CUT),
					device.getUniformLocation(program, "scale"),
					device.getUniformLocation(program, "offset"),
					program.getTextureUnit(SURFACE_FRAME));
		}
	}

	private static final int THUMBNAIL_WIDTH = ThumbnailCut.WIDTH;
	private static final int THUMBNAIL_HEIGHT = ThumbnailCut.HEIGHT;
	// Lossy: 300 pictures are a few megabytes. WEBP is lossy below 100
	// and is all there is before Android 11.
	@SuppressWarnings("deprecation")
	private static final Bitmap.CompressFormat WEBP =
			Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
					? Bitmap.CompressFormat.WEBP_LOSSY
					: Bitmap.CompressFormat.WEBP;
	private static final int WEBP_QUALITY = 80;
	static final float[] WHOLE = {0f, 0f, 1f, 1f};
	private static final String SURFACE_RESOLUTION = "resolution";
	private static final String SURFACE_LIMIT = "limit";
	private static final String SURFACE_CUT = "cut";
	private static final String SURFACE_FRAME = "frame";
	// The one shader that presents, stretches, cuts a thumbnail and draws
	// a cell of the inspector's atlas. Samplers are lowp unless told
	// otherwise, which would lose what an rgba16f target holds.
	static final String SURFACE_FRAGMENT_SHADER = """
			#ifdef GL_FRAGMENT_PRECISION_HIGH
			precision highp float;
			precision highp sampler2D;
			#else
			precision mediump float;
			precision mediump sampler2D;
			#endif
			
			// Where the picture starts, in pixels; the pipeline leaves it 0.
			uniform vec2 origin;
			uniform vec2 resolution;
			uniform float limit;
			// The part of frame drawn: left, bottom, width, height.
			uniform vec4 cut;
			// A fit: value times scale plus offset, alpha 1; scale 0 for
			// none.
			uniform float scale;
			uniform float offset;
			uniform sampler2D frame;
			void main(void) {
				vec4 c = texture2D(frame, cut.xy +
						(gl_FragCoord.xy - origin) / resolution * cut.zw);
				if (scale != 0.0) {
					c = vec4(clamp(c.rgb * scale + offset, 0.0, 1.0), 1.0);
				}
				// PictureLimit.apply; only presenting has a limit, a
				// stretch into a history keeps values above 1.
				if (limit > 0.0) {
					c = clamp(c, 0.0, 1.0);
					c.rgb /= 1.0 + limit * max(c.r, max(c.g, c.b));
				}
				gl_FragColor = c;
			}
			""";

	private final float[] drawResolution = new float[2];
	@NonNull
	private final GlDevice device;
	private final FullScreenQuad quad = new FullScreenQuad();
	@Nullable
	private GlFramebuffer thumbnailFramebuffer;
	@Nullable
	private GlTexture2D thumbnailTexture;
	@Nullable
	private SurfaceProgram surfaceProgram;
	// What the surface shows, for thumbnails.
	@Nullable
	private GlTexture2D presented;
	private float limit;
	// A fit for what present() draws, or null.
	@Nullable
	private Fit fit;

	ShaderRenderPipeline(@NonNull GlDevice device) {
		this.device = device;
	}

	@NonNull
	List<ProjectDiagnostic> createContextResources() {
		ArrayList<ProjectDiagnostic> errors = new ArrayList<>();
		var surfaceResult = device.createProgram(
				FullScreenQuad.VERTEX_SHADER,
				SURFACE_FRAGMENT_SHADER,
				null);
		if (surfaceResult.getProgram() != null) {
			surfaceProgram = SurfaceProgram.of(device, surfaceResult.getProgram());
		}
		errors.addAll(surfaceResult.getInfoLog());
		thumbnailTexture = device.createTexture2D();
		device.applySampling(thumbnailTexture, Sampling.IMAGE);
		device.allocateTexture2D(
				thumbnailTexture,
				THUMBNAIL_WIDTH,
				THUMBNAIL_HEIGHT);
		thumbnailFramebuffer = device.createFramebuffer();
		var message = device.attachColor(thumbnailFramebuffer,
				thumbnailTexture);
		int status = device.checkFramebufferStatus(thumbnailFramebuffer);
		if (message != null) {
			errors.add(ProjectDiagnostic.error("Thumbnail framebuffer: " +
					message));
		} else if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
			errors.add(ProjectDiagnostic.error(
					"Thumbnail framebuffer incomplete: 0x" +
							Integer.toHexString(status)));
		}
		device.bindFramebuffer(null);
		return errors;
	}

	void discardContextResources() {
		surfaceProgram = null;
		presented = null;
		thumbnailFramebuffer = null;
		thumbnailTexture = null;
	}

	boolean hasSurfaceProgram() {
		return surfaceProgram != null;
	}

	// The strength of PictureLimit for what present() draws from now on.
	void setLimit(float strength) {
		limit = strength;
	}

	// Sampled as texture is set up, limited by setLimit(), mapped by
	// setFit(). picture is what a thumbnail is of: the running pass, never
	// fitted, also while another one is shown.
	void present(
			@Nullable GlTexture2D texture,
			@Nullable GlTexture2D picture,
			int surfaceWidth,
			int surfaceHeight) {
		presented = picture;
		drawSurface(texture, surfaceWidth, surfaceHeight, null, limit, WHOLE,
				fit);
	}

	// The fit for what present() draws from now on, or none.
	void setFit(@Nullable Fit fit) {
		this.fit = fit;
	}

	// Whether present() would show the running pass as it was drawn: no
	// limit and no fit.
	boolean showsAsDrawn() {
		return limit <= 0f && fit == null;
	}

	// The running pass drew into the surface itself; picture is its
	// texture, for thumbnails once that holds the frame.
	void shown(@NonNull GlTexture2D picture) {
		presented = picture;
	}

	@Nullable
	GlTexture2D picture() {
		return presented;
	}

	// Sampled as texture is set up.
	void stretch(@NonNull GlTexture2D texture, @NonNull GlFramebuffer framebuffer) {
		drawSurface(texture, framebuffer.getWidth(), framebuffer.getHeight(),
				framebuffer, 0f, WHOLE, null);
	}

	// Of texture, else of the frame presented last, without the limit.
	@Nullable
	byte[] captureThumbnail(@Nullable GlTexture2D texture) {
		var source = texture != null ? texture : presented;
		if (thumbnailFramebuffer == null || source == null ||
				!source.isValid()) {
			return null;
		}

		drawSurface(
				source,
				THUMBNAIL_WIDTH,
				THUMBNAIL_HEIGHT,
				thumbnailFramebuffer,
				0f,
				ThumbnailCut.of(source.getWidth(), source.getHeight()),
				null);

		final int pixels = THUMBNAIL_WIDTH * THUMBNAIL_HEIGHT;
		final int[] rgba = new int[pixels];
		final IntBuffer buffer = IntBuffer.wrap(rgba);
		device.readPixels(
				0,
				0,
				THUMBNAIL_WIDTH,
				THUMBNAIL_HEIGHT,
				buffer);
		device.bindFramebuffer(null);

		int[] argb = new int[pixels];
		for (int y = 0; y < THUMBNAIL_HEIGHT; ++y) {
			for (int x = 0; x < THUMBNAIL_WIDTH; ++x) {
				int srcIdx = y * THUMBNAIL_WIDTH + x;
				int destIdx = (THUMBNAIL_HEIGHT - y - 1) * THUMBNAIL_WIDTH + x;
				int pixel = rgba[srcIdx];
				argb[destIdx] = 0xff000000
						| ((pixel << 16) & 0x00ff0000)
						| (pixel & 0x0000ff00)
						| ((pixel >> 16) & 0x000000ff);
			}
		}

		Bitmap bitmap = null;
		try (var out = new ByteArrayOutputStream()) {
			bitmap = Bitmap.createBitmap(
					argb,
					THUMBNAIL_WIDTH,
					THUMBNAIL_HEIGHT,
					Bitmap.Config.ARGB_8888);
			bitmap.compress(WEBP, WEBP_QUALITY, out);
			return out.toByteArray();
		} catch (OutOfMemoryError | IllegalArgumentException | IOException e) {
			return null;
		} finally {
			if (bitmap != null) {
				bitmap.recycle();
			}
		}
	}

	private void drawSurface(
			@Nullable GlTexture2D sourceTexture,
			int drawWidth,
			int drawHeight,
			@Nullable GlFramebuffer targetFramebuffer,
			float limit,
			@NonNull float[] cut,
			@Nullable Fit fit) {
		if (sourceTexture == null || surfaceProgram == null) {
			return;
		}

		device.bindFramebuffer(targetFramebuffer);
		device.setViewport(0, 0, drawWidth, drawHeight);
		drawResolution[0] = drawWidth;
		drawResolution[1] = drawHeight;
		GlProgram program = surfaceProgram.program();
		device.useProgram(program);
		device.uniform2fv(surfaceProgram.resolutionLocation(), 1, drawResolution);
		device.uniform1f(surfaceProgram.limitLocation(), limit);
		device.uniform4fv(surfaceProgram.cutLocation(), 1, cut);
		device.uniform1f(surfaceProgram.scaleLocation(),
				fit != null ? fit.scale() : 0f);
		device.uniform1f(surfaceProgram.offsetLocation(),
				fit != null ? fit.offset() : 0f);
		device.bindTexture(surfaceProgram.frameUnit(), sourceTexture);
		device.clear(GLES20.GL_COLOR_BUFFER_BIT);
		device.draw(quad);
	}
}
