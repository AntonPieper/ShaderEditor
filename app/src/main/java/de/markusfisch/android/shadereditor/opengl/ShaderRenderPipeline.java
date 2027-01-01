package de.markusfisch.android.shadereditor.opengl;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.Said;

final class ShaderRenderPipeline {
	// Lossy: 300 pictures are a few megabytes. WEBP is lossy below 100
	// and is all there is before Android 11.
	@SuppressWarnings("deprecation")
	private static final Bitmap.CompressFormat WEBP =
			Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
					? Bitmap.CompressFormat.WEBP_LOSSY
					: Bitmap.CompressFormat.WEBP;
	private static final int WEBP_QUALITY = 80;
	// The small picture of an earlier one of what is kept, at most 256.
	private static final int SMALL_WIDTH = 204;
	private static final int SMALL_HEIGHT = 255;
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
	// Made with the first small picture.
	@Nullable
	private GlFramebuffer smallFramebuffer;
	@Nullable
	private GlTexture2D smallTexture;
	private final SurfacePrograms surfaces;
	// What the surface shows, for thumbnails.
	@Nullable
	private GlTexture2D presented;
	private float limit;
	// A fit for what present() draws, or null.
	@Nullable
	private Fit fit;
	// What is on the screen, for a picture of it: its texture, which is
	// filled by PlanRuntime.keepPicture() where the frame was drawn straight
	// there, and the fit it was drawn with; null while the screen is empty.
	@Nullable
	private GlTexture2D onScreen;
	@Nullable
	private Fit onScreenFit;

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
			errors.add(noThumbnail(GlDevice.said(message)));
		} else if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
			errors.add(noThumbnail(Said.of(Said.Kind.GL_INCOMPLETE,
					"0x" + Integer.toHexString(status))));
		}
		device.bindFramebuffer(null);
		return errors;
	}

	@NonNull
	private static ProjectDiagnostic noThumbnail(@NonNull Said why) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				Said.of(Said.Kind.THUMBNAIL_NOT_MADE, why), null, 0);
	}

	void discardContextResources() {
		surfaces.discard();
		presented = null;
		onScreen = null;
		thumbnailFramebuffer = null;
		thumbnailTexture = null;
		smallFramebuffer = null;
		smallTexture = null;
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
		onScreen = texture;
		onScreenFit = fit;
		if (texture == null) {
			device.bindFramebuffer(null);
			device.clear(GLES20.GL_COLOR_BUFFER_BIT);
			return;
		}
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
		onScreen = picture;
		onScreenFit = null;
	}

	// picture is what the running pass drew last, in another texture than it
	// was in.
	void goOnWith(@NonNull GlTexture2D picture) {
		if (presented != null && !presented.isValid()) {
			presented = picture;
		}
		if (onScreen != null && !onScreen.isValid()) {
			onScreen = picture;
		}
	}

	// The screen was cleared without present().
	void nothingShown() {
		onScreen = null;
	}

	// What is on the screen at width x height pixels, as readPixels() gives
	// it, without the limit behind the code; null while the screen is empty
	// or where there is no room for it.
	@Nullable
	int[] readScreen(int width, int height) {
		var source = onScreen;
		if (source == null || !source.isValid() || width <= 0 || height <= 0) {
			return null;
		}
		int[] rgba;
		try {
			rgba = new int[width * height];
		} catch (OutOfMemoryError e) {
			return null;
		}
		var texture = device.createTexture2D();
		var framebuffer = device.createFramebuffer();
		try {
			device.applySampling(texture, Sampling.IMAGE);
			if (device.allocateTexture2D(texture, width, height,
					GLES20.GL_RGBA, GLES20.GL_RGBA,
					GLES20.GL_UNSIGNED_BYTE) != null ||
					device.attachColor(framebuffer, texture) != null ||
					device.checkFramebufferStatus(framebuffer) !=
							GLES20.GL_FRAMEBUFFER_COMPLETE) {
				return null;
			}
			drawSurface(source, width, height, framebuffer, 0f, WHOLE,
					onScreenFit);
			device.readPixels(0, 0, width, height, IntBuffer.wrap(rgba));
			return rgba;
		} finally {
			device.bindFramebuffer(null);
			device.deleteFramebuffer(framebuffer);
			device.deleteTexture(texture);
		}
	}

	// Any thread. What readScreen() read, as an opaque PNG.
	@Nullable
	static byte[] encodeScreen(@NonNull int[] rgba, int width, int height) {
		return encode(rgba, width, height, Bitmap.CompressFormat.PNG, 100);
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
		drawSurface(texture, framebuffer.getWidth(), framebuffer.getHeight(),
				framebuffer, 0f, WHOLE, null);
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

	// GL thread, GLES3. The middle of the screen, small, for an earlier
	// picture of what is kept: to be read behind the frame.
	@Nullable
	GlTexture2D shootScreen(int width, int height) {
		if (width <= 0 || height <= 0) {
			return null;
		}
		makeSmall();
		var cut = ThumbnailCut.of(width, height);
		device.blitScreen(Objects.requireNonNull(smallFramebuffer),
				Math.round(cut[0] * width), Math.round(cut[1] * height),
				Math.round(cut[2] * width), Math.round(cut[3] * height));
		device.bindFramebuffer(null);
		return smallTexture;
	}

	// GL thread. The same of picture, once the screen may be gone.
	@Nullable
	GlTexture2D shoot(@Nullable GlTexture2D picture) {
		if (picture == null || !picture.isValid()) {
			return null;
		}
		makeSmall();
		drawSurface(picture, SMALL_WIDTH, SMALL_HEIGHT, smallFramebuffer, 0f,
				ThumbnailCut.of(picture.getWidth(), picture.getHeight()),
				null);
		device.bindFramebuffer(null);
		return smallTexture;
	}

	private void makeSmall() {
		if (smallFramebuffer == null) {
			smallTexture = device.createTexture2D();
			device.applySampling(smallTexture, Sampling.IMAGE);
			device.allocateTexture2D(smallTexture, SMALL_WIDTH, SMALL_HEIGHT);
			smallFramebuffer = device.createFramebuffer();
			device.attachColor(smallFramebuffer, smallTexture);
			device.bindFramebuffer(null);
		}
	}

	// Any thread. What was read of a small picture, four bytes a pixel.
	@Nullable
	static byte[] encodeSmall(@NonNull byte[] texels) {
		var rgba = new int[SMALL_WIDTH * SMALL_HEIGHT];
		ByteBuffer.wrap(texels).order(ByteOrder.nativeOrder()).asIntBuffer()
				.get(rgba);
		return encode(rgba, SMALL_WIDTH, SMALL_HEIGHT, WEBP, WEBP_QUALITY);
	}

	// Any thread.
	@Nullable
	byte[] encodeThumbnail(@NonNull int[] rgba) {
		return encode(rgba, thumbnailWidth, thumbnailHeight, WEBP,
				WEBP_QUALITY);
	}

	// rgba from the bottom row up, as readPixels() gives it.
	@Nullable
	private static byte[] encode(@NonNull int[] rgba, int width, int height,
			@NonNull Bitmap.CompressFormat format, int quality) {
		Bitmap bitmap = null;
		try (var out = new ByteArrayOutputStream()) {
			int[] argb = new int[rgba.length];
			for (int y = 0; y < height; ++y) {
				for (int x = 0; x < width; ++x) {
					int srcIdx = y * width + x;
					int destIdx = (height - y - 1) * width + x;
					int pixel = rgba[srcIdx];
					argb[destIdx] = 0xff000000
							| ((pixel << 16) & 0x00ff0000)
							| (pixel & 0x0000ff00)
							| ((pixel >> 16) & 0x000000ff);
				}
			}
			bitmap = Bitmap.createBitmap(
					argb,
					width,
					height,
					Bitmap.Config.ARGB_8888);
			bitmap.compress(format, quality, out);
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
		var surface = sourceTexture != null
				? surfaces.of(sourceTexture.isWhole()) : null;
		if (surface == null) {
			return;
		}

		device.bindFramebuffer(targetFramebuffer);
		device.setViewport(0, 0, drawWidth, drawHeight);
		drawResolution[0] = drawWidth;
		drawResolution[1] = drawHeight;
		device.useProgram(surface.program());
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
