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
	// Lossy: 300 pictures are a few megabytes. WEBP is lossy below 100
	// and is all there is before Android 11.
	@SuppressWarnings("deprecation")
	private static final Bitmap.CompressFormat WEBP =
			Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
					? Bitmap.CompressFormat.WEBP_LOSSY
					: Bitmap.CompressFormat.WEBP;
	private static final int WEBP_QUALITY = 80;
	static final float[] WHOLE = {0f, 0f, 1f, 1f};
	// The one shader that presents, stretches, cuts a thumbnail and draws
	// a cell of the inspector's atlas, but for whole numbers
	// (SurfacePrograms). Samplers are lowp unless told
	// otherwise, which would lose what an rgba16f target holds.
	static final String SURFACE_FRAGMENT_SHADER = """
			#ifdef GL_FRAGMENT_PRECISION_HIGH
			precision highp float;
			precision highp sampler2D;
			#else
			precision mediump float;
			precision mediump sampler2D;
			#endif
			
			// Where the picture starts, in pixels.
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

	private final float[] drawOrigin = new float[2];
	private final float[] drawResolution = new float[2];
	@NonNull
	private final GlDevice device;
	private final FullScreenQuad quad = new FullScreenQuad();
	@Nullable
	private GlFramebuffer thumbnailFramebuffer;
	@Nullable
	private GlTexture2D thumbnailTexture;
	private final SurfacePrograms surfaces;
	// What the surface shows, for thumbnails.
	@Nullable
	private GlTexture2D presented;
	private float limit;
	// A fit for what present() draws, or null.
	@Nullable
	private Fit fit;
	// The part of the surface present() draws in, or null for all of it.
	@Nullable
	private float[] place;

	private final int thumbnailWidth;
	private final int thumbnailHeight;

	ShaderRenderPipeline(@NonNull GlDevice device, int thumbnailWidth) {
		this.device = device;
		this.thumbnailWidth = thumbnailWidth;
		thumbnailHeight = ThumbnailCut.height(thumbnailWidth);
		surfaces = new SurfacePrograms(device);
	}

	@NonNull
	List<ProjectDiagnostic> createContextResources() {
		ArrayList<ProjectDiagnostic> errors = new ArrayList<>();
		surfaces.of(false, errors);
		thumbnailTexture = device.createTexture2D();
		device.applySampling(thumbnailTexture, Sampling.IMAGE);
		device.allocateTexture2D(
				thumbnailTexture,
				thumbnailWidth,
				thumbnailHeight);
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
		surfaces.discard();
		presented = null;
		thumbnailFramebuffer = null;
		thumbnailTexture = null;
	}

	boolean hasSurfaceProgram() {
		return surfaces.of(false) != null;
	}

	// The strength of PictureLimit for what present() draws from now on.
	void setLimit(float strength) {
		limit = strength;
	}

	// Sampled as texture is set up, limited by setLimit(), mapped by
	// setFit(). picture is what a thumbnail is of: the running pass, never
	// fitted, also while another one is shown. Without texture the surface
	// is empty, as where nothing runs.
	void present(
			@Nullable GlTexture2D texture,
			@Nullable GlTexture2D picture,
			int surfaceWidth,
			int surfaceHeight) {
		presented = picture;
		if (texture == null) {
			device.bindFramebuffer(null);
			device.clear(GLES20.GL_COLOR_BUFFER_BIT);
			return;
		}
		if (place != null) {
			int width = Math.round(place[2] * surfaceWidth);
			int height = Math.round(place[3] * surfaceHeight);
			drawSurface(texture, Math.round(place[0] * surfaceWidth),
					Math.round(place[1] * surfaceHeight), width, height, null,
					limit, ThumbnailCut.of(texture.getWidth(),
							texture.getHeight(), width, height), fit);
			return;
		}
		drawSurface(texture, 0, 0, surfaceWidth, surfaceHeight, null, limit,
				WHOLE, fit);
	}

	// The part of the surface, {left, bottom, width, height} of 1, where
	// present() draws the cut of a thumbnail from now on, with black round
	// it; null for the whole picture on all of it.
	void setPlace(@Nullable float[] place) {
		this.place = place;
	}

	// The fit for what present() draws from now on, or none.
	void setFit(@Nullable Fit fit) {
		this.fit = fit;
	}

	// Whether present() would show the running pass as it was drawn: no
	// limit, no fit and no place of its own.
	boolean showsAsDrawn() {
		return limit <= 0f && fit == null && place == null;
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
		if (texture.isWhole()) {
			device.stretchWhole(texture, framebuffer);
			return;
		}
		drawSurface(texture, 0, 0, framebuffer.getWidth(),
				framebuffer.getHeight(), framebuffer, 0f, WHOLE, null);
	}

	// The pixels of texture, else of the frame presented last, without the
	// limit, as encodeThumbnail() takes them; null when there is none.
	@Nullable
	int[] readThumbnail(@Nullable GlTexture2D texture) {
		var source = texture != null ? texture : presented;
		if (thumbnailFramebuffer == null || source == null ||
				!source.isValid()) {
			return null;
		}

		drawSurface(
				source,
				0,
				0,
				thumbnailWidth,
				thumbnailHeight,
				thumbnailFramebuffer,
				0f,
				ThumbnailCut.of(source.getWidth(), source.getHeight()),
				null);

		final int[] rgba = new int[thumbnailWidth * thumbnailHeight];
		device.readPixels(
				0,
				0,
				thumbnailWidth,
				thumbnailHeight,
				IntBuffer.wrap(rgba));
		device.bindFramebuffer(null);
		return rgba;
	}

	// Any thread.
	@Nullable
	byte[] encodeThumbnail(@NonNull int[] rgba) {
		Bitmap bitmap = null;
		try (var out = new ByteArrayOutputStream()) {
			int[] argb = new int[rgba.length];
			for (int y = 0; y < thumbnailHeight; ++y) {
				for (int x = 0; x < thumbnailWidth; ++x) {
					int srcIdx = y * thumbnailWidth + x;
					int destIdx = (thumbnailHeight - y - 1) * thumbnailWidth + x;
					int pixel = rgba[srcIdx];
					argb[destIdx] = 0xff000000
							| ((pixel << 16) & 0x00ff0000)
							| (pixel & 0x0000ff00)
							| ((pixel >> 16) & 0x000000ff);
				}
			}
			bitmap = Bitmap.createBitmap(
					argb,
					thumbnailWidth,
					thumbnailHeight,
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
			int left,
			int bottom,
			int drawWidth,
			int drawHeight,
			@Nullable GlFramebuffer targetFramebuffer,
			float limit,
			@NonNull float[] cut,
			@Nullable Fit fit) {
		var surface = sourceTexture != null
				? surfaces.of(sourceTexture.isWhole()) : null;
		if (surface == null) {
			return;
		}

		device.bindFramebuffer(targetFramebuffer);
		device.setViewport(left, bottom, drawWidth, drawHeight);
		device.useProgram(surface.program());
		drawOrigin[0] = left;
		drawOrigin[1] = bottom;
		device.uniform2fv(surface.origin(), 1, drawOrigin);
		drawResolution[0] = drawWidth;
		drawResolution[1] = drawHeight;
		device.uniform2fv(surface.resolution(), 1, drawResolution);
		device.uniform1f(surface.limit(), limit);
		device.uniform4fv(surface.cut(), 1, cut);
		device.uniform1f(surface.scale(), fit != null ? fit.scale() : 0f);
		device.uniform1f(surface.offset(), fit != null ? fit.offset() : 0f);
		device.bindTexture(surface.frameUnit(), sourceTexture);
		device.clear(GLES20.GL_COLOR_BUFFER_BIT);
		device.draw(quad);
	}
}
