package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.LabeledIntent;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.service.chooser.ChooserAction;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.LoadSampleActivity;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.PreferencesActivity;
import de.markusfisch.android.shadereditor.activity.PreviewActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.Message;

public class NavigationManager {
	/** What the button in Android's sheet starts the main screen with. */
	static final String SHARE_MORE = MainActivity.class.getName() +
			".SHARE_MORE";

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
				null);
	}

	/** As above; page is the extra that says where to open, or null. */
	public void goToAddUniform(@NonNull ActivityResultLauncher<Intent> launcher,
			@Nullable String key, @Nullable ProjectPath file,
			@Nullable String sampler, @Nullable String samplerType,
			boolean copies, @Nullable String page) {
		Intent intent = new Intent(activity, AddUniformActivity.class);
		if (key != null && file != null) {
			intent.putExtra(AddUniformActivity.PROJECT, key);
			intent.putExtra(AddUniformActivity.FILE, file.toString());
			intent.putExtra(AddUniformActivity.COPIES, copies);
			if (page != null) {
				intent.putExtra(page, true);
			}
			if (sampler != null) {
				intent.putExtra(AddUniformActivity.INPUT_FOR, sampler);
				intent.putExtra(AddUniformActivity.INPUT_TYPE, samplerType);
			}
		}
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

	public void shareShader(String shader, @Nullable Bundle more) {
		share(new Intent(Intent.ACTION_SEND)
				.setType("text/plain")
				.putExtra(Intent.EXTRA_TEXT, withTabs(shader)), null, more,
				null);
	}

	/**
	 * Let the app chosen, and no other, read the archive at uri. says: what
	 * goes along, where that is more than the shader, or null.
	 */
	public void shareArchive(@NonNull Uri uri, @Nullable String says,
			@Nullable Bundle more) {
		shareFile(uri, "application/zip", says, more, null);
	}

	/** The same of a picture, which Android's sheet also offers to save. */
	public void sharePicture(@NonNull Uri uri, @NonNull File file) {
		shareFile(uri, "image/png", null, null, file);
	}

	/** The same of exact numbers, which are for no app of photos. */
	public void shareValues(@NonNull Uri uri) {
		shareFile(uri, "application/octet-stream", null, null, null);
	}

	/** The same of a film, as a picture. */
	public void shareFilm(@NonNull Uri uri, @NonNull File file) {
		shareFile(uri, "video/mp4", null, null, file);
	}

	private void shareFile(@NonNull Uri uri, @NonNull String type,
			@Nullable String says, @Nullable Bundle more,
			@Nullable File keep) {
		Intent intent = new Intent(Intent.ACTION_SEND)
				.setType(type)
				.putExtra(Intent.EXTRA_STREAM, uri)
				.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
		// The grant goes by this, also through the chooser.
		intent.setClipData(ClipData.newRawUri(null, uri));
		share(intent, says, more, keep);
	}

	// more: what the button to choose more files, which Android has from 14
	// on, starts the main screen with, or null for no button. keep: the
	// picture or film to offer to save, or null.
	private void share(@NonNull Intent intent, @Nullable String says,
			@Nullable Bundle more, @Nullable File keep) {
		Intent chooser = Intent.createChooser(intent, says != null ? says
				: activity.getString(R.string.share_shader));
		// Android shows no title of a chooser from 10 on, but this from 15.
		if (says != null && Build.VERSION.SDK_INT >=
				Build.VERSION_CODES.VANILLA_ICE_CREAM) {
			chooser.putExtra(Intent.EXTRA_METADATA_TEXT, says);
		}
		if (more != null && Build.VERSION.SDK_INT >=
				Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
			chooser.putExtra(Intent.EXTRA_CHOOSER_CUSTOM_ACTIONS,
					new ChooserAction[]{new ChooserAction.Builder(
							Icon.createWithResource(activity, R.drawable.ic_add),
							activity.getString(R.string.share_more_files),
							PendingIntent.getActivity(activity, 0,
									new Intent(activity, MainActivity.class)
											.setAction(SHARE_MORE)
											.putExtras(more),
									PendingIntent.FLAG_UPDATE_CURRENT |
											PendingIntent.FLAG_IMMUTABLE))
							.build()});
		}
		if (keep != null) {
			offerToKeep(chooser, Keeping.intent(activity, keep));
		}
		activity.startActivity(chooser);
	}

	// From 14 on a button of the sheet, before it the first app there.
	private void offerToKeep(@NonNull Intent chooser, @NonNull Intent keep) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
			chooser.putExtra(Intent.EXTRA_CHOOSER_CUSTOM_ACTIONS,
					new ChooserAction[]{new ChooserAction.Builder(
							Icon.createWithResource(activity, R.drawable.ic_save),
							activity.getString(R.string.share_keep),
							PendingIntent.getActivity(activity, 0, keep,
									PendingIntent.FLAG_UPDATE_CURRENT |
											PendingIntent.FLAG_IMMUTABLE))
							.build()});
		} else {
			chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{
					new LabeledIntent(keep, activity.getPackageName(),
							R.string.share_keep, R.drawable.ic_keep_app)});
		}
	}

	private void tryStartActivity(Intent intent) {
		try {
			activity.startActivity(intent);
		} catch (ActivityNotFoundException e) {
			Message.show(activity, R.string.cannot_open_content);
		}
	}
}
