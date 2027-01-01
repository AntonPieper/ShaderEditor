package de.markusfisch.android.shadereditor.graphics;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.opengl.ExrFile;
import de.markusfisch.android.shadereditor.project.FileKind;

/** A picture of a project to look at, of every format a shader reads. */
public final class ProjectPicture {
	private ProjectPicture() {
	}

	/**
	 * As BitmapFactory.decodeByteArray(), of whose options an OpenEXR file
	 * knows inJustDecodeBounds and inSampleSize. Its first bytes may be
	 * enough for the bounds.
	 */
	@Nullable
	public static Bitmap decode(@NonNull byte[] bytes,
			@NonNull BitmapFactory.Options options) {
		if (!FileKind.EXR.equals(FileKind.picture(bytes))) {
			return BitmapFactory.decodeByteArray(bytes, 0, bytes.length,
					options);
		}
		try {
			ExrFile file = ExrFile.of(bytes);
			options.outWidth = file.width;
			options.outHeight = file.height;
			if (options.inJustDecodeBounds) {
				return null;
			}
			return of(file, Math.max(1, options.inSampleSize));
		} catch (ExrFile.Refused | OutOfMemoryError e) {
			options.outWidth = options.outHeight = -1;
			return null;
		}
	}

	/** Every step-th pixel of file, as {@link ExrFile#colors} has them. */
	@NonNull
	public static Bitmap of(@NonNull ExrFile file, int step)
			throws ExrFile.Refused {
		return Bitmap.createBitmap(file.colors(step),
				Math.max(1, file.width / step),
				Math.max(1, file.height / step), Bitmap.Config.ARGB_8888);
	}
}
