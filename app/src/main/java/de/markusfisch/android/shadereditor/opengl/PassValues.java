package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;

/**
 * The passes that hold more than a picture of 256 steps from 0 to 1 can,
 * as they are shown, and the numbers of one of them, null where there are
 * several to choose from. problem: why there are none, else null.
 */
public record PassValues(@NonNull List<Pass> passes, @Nullable Pass of,
		@Nullable Format format, @Nullable byte[] texels,
		@Nullable Said problem) {
	/** output: the name of the out variable, null for a pass with one. */
	public record Pass(@NonNull ProjectPath file, int location,
			@Nullable String output, int width, int height) {
	}

	@NonNull
	public static PassValues notRead(@NonNull Said.Kind why) {
		return new PassValues(List.of(), null, null, null, Said.of(why));
	}

	/** Write the numbers as an OpenEXR file; only where there are some. */
	public void write(@NonNull OutputStream out) throws IOException {
		Exr.write(out, texels, of.width, of.height, format);
	}
}
