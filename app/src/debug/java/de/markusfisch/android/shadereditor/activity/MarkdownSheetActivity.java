package de.markusfisch.android.shadereditor.activity;

import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import de.markusfisch.android.shadereditor.project.ProjectPath;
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
 * The debug assets are the root: a link out of them is text.
 * <p>
 * repeat shows the file that many times over, to pass 64 KB. A file link
 * and Open as text say what they would open; the drawer opens it.
 */
public class MarkdownSheetActivity extends AppCompatActivity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		String extra = getIntent().getStringExtra("path");
		ProjectPath file = ProjectPath.parse(extra != null
				? extra
				: "markdown-check/README.md").value();
		int repeat = Math.max(1, getIntent().getIntExtra("repeat", 1));
		new ReadmeSheet(this, file, new MarkdownView.Files() {
			@Override
			public byte[] read(@NonNull String path, int limit)
					throws IOException {
				ByteArrayOutputStream out = new ByteArrayOutputStream();
				for (int i = path.equals(file.toString()) ? repeat : 1;
						i > 0 && out.size() < limit; --i) {
					try (InputStream in = getAssets().open(path)) {
						byte[] buffer = new byte[8192];
						for (int n; (n = in.read(buffer)) > -1 &&
								out.size() < limit; ) {
							out.write(buffer, 0, n);
						}
					}
				}
				byte[] bytes = out.toByteArray();
				return bytes.length > limit
						? Arrays.copyOf(bytes, limit)
						: bytes;
			}

			@Override
			public void open(@NonNull String path) {
				say("Opens " + path);
			}
		}, () -> say("Opens as text " + file)).show();
	}

	private void say(String what) {
		Toast.makeText(this, what, Toast.LENGTH_LONG).show();
	}
}
