package de.markusfisch.android.shadereditor.activity;

import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.widget.MarkdownView;
import de.markusfisch.android.shadereditor.widget.ReadmeSheet;

/**
 * Development harness: shows a Markdown file of the debug assets in the
 * README sheet, until the drawer opens it.
 * <p>
 * adb shell am start -n de.markusfisch.android.shadereditor.debug/\
 * de.markusfisch.android.shadereditor.activity.MarkdownSheetActivity \
 * --es path examples/README.md [--ei repeat 40]
 * <p>
 * repeat shows the file that many times over, to pass 64 KB. A file link
 * and Open as text say what they would open; the drawer opens it.
 */
public class MarkdownSheetActivity extends AppCompatActivity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		String extra = getIntent().getStringExtra("path");
		String path = extra != null ? extra : "markdown-check/README.md";
		int cut = path.lastIndexOf('/');
		String folder = path.substring(0, cut + 1);
		String name = path.substring(cut + 1);
		int repeat = Math.max(1, getIntent().getIntExtra("repeat", 1));
		new ReadmeSheet(this, name, new MarkdownView.Files() {
			@Override
			public byte[] read(@NonNull String file, int limit)
					throws IOException {
				MarkdownRender.Target target = MarkdownRender.target(
						folder + file);
				if (target == null || target.web()) {
					throw new IOException("not a file: " + file);
				}
				ByteArrayOutputStream out = new ByteArrayOutputStream();
				for (int i = file.equals(name) ? repeat : 1; i > 0 &&
						out.size() < limit; --i) {
					try (InputStream in = getAssets().open(target.path())) {
						byte[] buffer = new byte[8192];
						for (int n; (n = in.read(buffer)) > -1 &&
								out.size() < limit; ) {
							out.write(buffer, 0, n);
						}
					}
				}
				byte[] bytes = out.toByteArray();
				return bytes.length > limit
						? java.util.Arrays.copyOf(bytes, limit)
						: bytes;
			}

			@Override
			public void open(@NonNull String file) {
				MarkdownRender.Target target = MarkdownRender.target(folder + file);
				say("Opens " + (target != null ? target.path() : file));
			}
		}, () -> say("Opens as text " + path)).show();
	}

	private void say(String what) {
		Toast.makeText(this, what, Toast.LENGTH_LONG).show();
	}
}
