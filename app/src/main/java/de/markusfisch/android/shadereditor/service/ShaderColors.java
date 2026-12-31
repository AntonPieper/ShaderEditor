package de.markusfisch.android.shadereditor.service;

import android.app.WallpaperColors;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.StrictMode;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.opengl.ShaderEngine;

// The colours of the shader a wallpaper shows, taken once from its picture
// for each shader: a palette that changed restyles the whole phone. The
// picture is kept with what it is of, for the next engine or process.
@RequiresApi(Build.VERSION_CODES.O_MR1)
final class ShaderColors {
	private static final String TAG = "ShaderWallpaper";
	// One at a time, as they share the file.
	private static final Executor WRITER =
			Executors.newSingleThreadExecutor();

	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	@NonNull
	private final File file;
	@NonNull
	private final Runnable changed;
	// Main thread: the newest take, the colours, and what they are of.
	private int asked;
	@Nullable
	private WallpaperColors colors;
	@NonNull
	private String of = "";

	// Main thread. Android asks for the colours right after it has made
	// the engine, so the small file is read here and now.
	ShaderColors(@NonNull File file, @NonNull Runnable changed) {
		this.file = file;
		this.changed = changed;
		var policy = StrictMode.allowThreadDiskReads();
		try {
			read();
		} finally {
			StrictMode.setThreadPolicy(policy);
		}
	}

	@Nullable
	WallpaperColors get() {
		return colors;
	}

	// Main thread, right after a shader was set. Without a picture of it,
	// the colours stay.
	void take(@NonNull ShaderEngine engine, @NonNull String shader) {
		int ask = ++asked;
		if (shader.equals(of)) {
			return;
		}
		engine.requestStandingThumbnail(png -> {
			// Beside the main thread, unless there is none to decode.
			WallpaperColors taken = of(png);
			if (taken == null) {
				return;
			}
			mainHandler.post(() -> {
				if (ask == asked) {
					colors = taken;
					of = shader;
					changed.run();
					WRITER.execute(() -> write(shader, png));
				}
			});
		});
	}

	// Main thread. What was asked for reaches nobody.
	void end() {
		++asked;
	}

	private void read() {
		if (!file.isFile()) {
			return;
		}
		try (var in = new DataInputStream(new FileInputStream(file))) {
			String shader = in.readUTF();
			byte[] png = new byte[in.available()];
			in.readFully(png);
			colors = of(png);
			if (colors != null) {
				of = shader;
			}
		} catch (IOException e) {
			Log.w(TAG, "colours", e);
		}
	}

	// WRITER thread. Whole or not at all.
	private void write(@NonNull String shader, @NonNull byte[] png) {
		File next = new File(file.getPath() + ".new");
		try (var out = new DataOutputStream(new FileOutputStream(next))) {
			out.writeUTF(shader);
			out.write(png);
		} catch (IOException e) {
			Log.w(TAG, "colours", e);
			return;
		}
		if (!next.renameTo(file)) {
			Log.w(TAG, "colours not kept");
		}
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
