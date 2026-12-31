package de.markusfisch.android.shadereditor.service;

import android.app.WallpaperColors;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import de.markusfisch.android.shadereditor.opengl.ShaderEngine;

// The colours of the shader a wallpaper shows, taken once from its picture
// for each shader set: a palette that changed restyles the whole phone.
@RequiresApi(Build.VERSION_CODES.O_MR1)
final class ShaderColors {
	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	@NonNull
	private final Runnable changed;
	// Main thread: the newest take, and what was taken last.
	private int asked;
	@Nullable
	private WallpaperColors colors;

	ShaderColors(@NonNull Runnable changed) {
		this.changed = changed;
	}

	@Nullable
	WallpaperColors get() {
		return colors;
	}

	// Main thread, right after a shader was set. Without a picture of it,
	// the colours stay.
	void take(@NonNull ShaderEngine engine) {
		int ask = ++asked;
		engine.requestStandingThumbnail(png -> {
			// Beside the main thread, unless there is none to decode.
			WallpaperColors taken = of(png);
			if (taken == null) {
				return;
			}
			mainHandler.post(() -> {
				if (ask == asked) {
					colors = taken;
					changed.run();
				}
			});
		});
	}

	// Main thread. What was asked for reaches nobody.
	void end() {
		++asked;
	}

	@Nullable
	private static WallpaperColors of(@Nullable byte[] png) {
		Bitmap bitmap = png != null
				? BitmapFactory.decodeByteArray(png, 0, png.length)
				: null;
		if (bitmap == null) {
			return null;
		}
		WallpaperColors colors = WallpaperColors.fromBitmap(bitmap);
		bitmap.recycle();
		return colors;
	}
}
