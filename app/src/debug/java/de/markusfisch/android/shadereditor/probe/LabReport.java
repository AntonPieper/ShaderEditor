package de.markusfisch.android.shadereditor.probe;

import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * The lab's JSON lines, appended and flushed one by one to a file that both
 * processes of the lab write, so a crash leaves the lines before it.
 */
final class LabReport {
	static final String TAG = "PhoneLab";
	static final String FILE = "phone-lab.jsonl";

	private final File file;

	LabReport(File filesDir) {
		file = new File(filesDir, FILE);
	}

	File file() {
		return file;
	}

	/** A line of "kind" and key/value pairs. */
	void line(String kind, Object... pairs) {
		JSONObject o = new JSONObject();
		try {
			o.put("kind", kind);
			for (int i = 0; i < pairs.length; i += 2) {
				o.put((String) pairs[i], pairs[i + 1]);
			}
		} catch (JSONException e) {
			Log.e(TAG, "not a line", e);
		}
		line(o);
	}

	void line(JSONObject o) {
		String text = o.toString();
		Log.i(TAG, text);
		try (FileOutputStream out = new FileOutputStream(file, true)) {
			out.write((text + "\n").getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			Log.e(TAG, "not written", e);
		}
	}
}
