package de.markusfisch.android.shadereditor.spike;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/** SPIKE. Fills the library: loose shaders, and 300 more in "Many". */
public final class SeedReceiver extends BroadcastReceiver {
	@Override
	public void onReceive(Context context, Intent intent) {
		int loose = intent.getIntExtra("loose", 512);
		int inside = intent.getIntExtra("inside", 300);
		PendingResult result = goAsync();
		Projects projects = new Projects(context.getApplicationContext());
		projects.openLibrary(opened -> new Thread(() -> {
			try {
				seed(context, projects, opened.id(), loose, inside);
				Log.i("SEED", "done: " + loose + " + " + inside);
			} catch (IOException e) {
				Log.e("SEED", "failed", e);
			}
			result.finish();
		}).start());
	}

	public static void seed(Context context, Projects projects, String id,
			int loose, int inside) throws IOException {
		File root = UserFilesProvider.getUserFilesDir(context);
		File many = new File(root, "Many");
		many.mkdirs();
		byte[][] pictures = new byte[12][];
		for (int i = 0; i < pictures.length; ++i) {
			pictures[i] = picture(i);
		}
		for (int i = 0; i < loose + inside; ++i) {
			String name = i < loose
					? String.format("shader-%03d.frag", i)
					: String.format("Many/inner-%03d.frag", i - loose);
			try (var out = new FileOutputStream(new File(root, name))) {
				out.write(("void main() {\n\tgl_FragColor = vec4(" +
						i % 10 / 10f + ", .4, .6, 1.);\n}\n")
						.getBytes(StandardCharsets.UTF_8));
			}
			projects.setPreview(id, ProjectPath.parse(name).value(),
					Previews.NOT_CAPTURED, pictures[i % pictures.length],
					done -> {
			});
		}
	}

	// As large as the app keeps them.
	private static byte[] picture(int i) {
		Bitmap bitmap = Bitmap.createBitmap(576, 720,
				Bitmap.Config.ARGB_8888);
		Paint paint = new Paint();
		paint.setShader(new LinearGradient(0, 0, 576, 720,
				0xff202040 + i * 0x120b05, 0xffe0a060 - i * 0x0c0410,
				Shader.TileMode.CLAMP));
		new Canvas(bitmap).drawRect(0, 0, 576, 720, paint);
		var out = new ByteArrayOutputStream();
		bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		bitmap.recycle();
		return out.toByteArray();
	}
}
