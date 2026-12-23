package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.LoadSampleActivity;
import de.markusfisch.android.shadereditor.activity.PreferencesActivity;
import de.markusfisch.android.shadereditor.activity.PreviewActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.Message;

public class NavigationManager {
	@NonNull
	private final Activity activity;

	public NavigationManager(@NonNull Activity activity) {
		this.activity = activity;
	}

	/**
	 * @param key  the folder opened before that holds the file the
	 *             uniform is for, or null for a shader of the database
	 * @param file that file, or null
	 */
	public void goToAddUniform(@NonNull ActivityResultLauncher<Intent> launcher,
			@Nullable String key, @Nullable ProjectPath file) {
		goToAddUniform(launcher, key, file, null, null, false);
	}

	/**
	 * As above; sampler is a sampler of file that has no input, of the
	 * type samplerType. copies is whether the folder takes a copy of a
	 * texture of the app.
	 */
	public void goToAddUniform(@NonNull ActivityResultLauncher<Intent> launcher,
			@Nullable String key, @Nullable ProjectPath file,
			@Nullable String sampler, @Nullable String samplerType,
			boolean copies) {
		goToAddUniform(launcher, key, file, sampler, samplerType, copies,
				false);
	}

	/** As above; shaders is whether to open on the page Shaders. */
	public void goToAddUniform(@NonNull ActivityResultLauncher<Intent> launcher,
			@Nullable String key, @Nullable ProjectPath file,
			@Nullable String sampler, @Nullable String samplerType,
			boolean copies, boolean shaders) {
		Intent intent = new Intent(activity, AddUniformActivity.class);
		if (key != null && file != null) {
			intent.putExtra(AddUniformActivity.PROJECT, key);
			intent.putExtra(AddUniformActivity.FILE, file.toString());
			intent.putExtra(AddUniformActivity.COPIES, copies);
			intent.putExtra(AddUniformActivity.SHADERS, shaders);
			if (sampler != null) {
				intent.putExtra(AddUniformActivity.INPUT_FOR, sampler);
				intent.putExtra(AddUniformActivity.INPUT_TYPE, samplerType);
			}
		}
		launcher.launch(intent);
	}

	/** The page Libraries of Add to shader, for file of key. */
	public void goToAddLibrary(@NonNull ActivityResultLauncher<Intent> launcher,
			@NonNull String key, @NonNull ProjectPath file) {
		Intent intent = new Intent(activity, AddUniformActivity.class);
		intent.putExtra(AddUniformActivity.PROJECT, key);
		intent.putExtra(AddUniformActivity.FILE, file.toString());
		intent.putExtra(AddUniformActivity.COPIES, true);
		intent.putExtra(AddUniformActivity.LIBRARIES, true);
		launcher.launch(intent);
	}

	public void goToLoadSample(@NonNull ActivityResultLauncher<Intent> launcher) {
		launcher.launch(new Intent(activity, LoadSampleActivity.class));
	}

	public void goToPreferences() {
		activity.startActivity(new Intent(activity, PreferencesActivity.class));
	}

	public void goToFaq() {
		tryStartActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
				"https://github.com/markusfisch/ShaderEditor/blob/master/FAQ.md")));
	}

	public void showPreview(@NonNull String fragmentShader, float quality,
			ActivityResultLauncher<Intent> launcher) {
		Intent intent = new Intent(activity, PreviewActivity.class);
		intent.putExtra(PreviewActivity.QUALITY, quality);
		intent.putExtra(PreviewActivity.FRAGMENT_SHADER, fragmentShader);

		if (ShaderEditorApp.preferences.doesRunInNewTask() &&
				Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
			intent.setFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT |
					Intent.FLAG_ACTIVITY_NEW_TASK);
			activity.startActivity(intent);
		} else {
			launcher.launch(intent);
		}
	}

	// Tabs as the user wants them shared.
	@NonNull
	static String withTabs(@NonNull String shader) {
		final var prefs = ShaderEditorApp.preferences;
		if (!prefs.exportTabs() && shader.contains("\t")) {
			String spaces = " ".repeat(prefs.getTabWidth());
			return shader.replace("\t", spaces);
		}
		return shader;
	}

	public void shareShader(String shader) {
		share(new Intent(Intent.ACTION_SEND)
				.setType("text/plain")
				.putExtra(Intent.EXTRA_TEXT, withTabs(shader)));
	}

	/** Let the app chosen, and no other, read the archive at uri. */
	public void shareArchive(@NonNull Uri uri) {
		Intent intent = new Intent(Intent.ACTION_SEND)
				.setType("application/zip")
				.putExtra(Intent.EXTRA_STREAM, uri)
				.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
		// The grant goes by this, also through the chooser.
		intent.setClipData(ClipData.newRawUri(null, uri));
		share(intent);
	}

	private void share(@NonNull Intent intent) {
		activity.startActivity(Intent.createChooser(intent,
				activity.getString(R.string.share_shader)));
	}

	private void tryStartActivity(Intent intent) {
		try {
			activity.startActivity(intent);
		} catch (ActivityNotFoundException e) {
			Message.show(activity, R.string.cannot_open_content);
		}
	}
}
