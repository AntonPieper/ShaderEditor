package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputLayout;

import de.markusfisch.android.shadereditor.BuildConfig;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.PreferencesActivity;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyApi;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyLink;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * Opens a shader of ShaderToy by its link through the Shadertoy.com API
 * with the user's own key, as a folder of the library: a link shared
 * or opened with the app, or typed into the field of Open from
 * Shadertoy. While it is fetched, a line says so with Stop, on this
 * screen and on the one made after it, and Open from Shadertoy offers
 * Stop too. Call it on the main thread.
 */
public final class ShaderToyOpen {
	/** The preferences the key is in, which are not backed up. */
	public static final String STORE = "shadertoy";
	public static final String KEY = "key";
	// A debug build asks this address instead of the API's, set by an
	// intent extra of the same name: see tools/shadertoy-fixtures.
	private static final String BASE = "shadertoy_api_base";

	// What is being fetched, across screens, which Stop drops; null
	// when nothing is.
	@Nullable
	private static ShaderToyApi.Connection job;
	@Nullable
	private static ShaderToyOpen current;
	// What came while there was no screen.
	@Nullable
	private static ShaderToyApi.Opened late;

	private final Activity activity;
	private final LibraryAdd libraryAdd;
	@Nullable
	private Snackbar progress;

	public ShaderToyOpen(@NonNull Activity activity,
			@NonNull LibraryAdd libraryAdd) {
		this.activity = activity;
		this.libraryAdd = libraryAdd;
		current = this;
	}

	@NonNull
	public static SharedPreferences store(@NonNull Context context) {
		return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
	}

	/**
	 * Open the shader intent links to, a page of ShaderToy shared or
	 * opened with the app, once the user says so, and mark intent as
	 * handled. Return whether it is such a link.
	 */
	public boolean handle(@Nullable Intent intent) {
		if (intent == null) {
			return false;
		}
		String base = ShaderToyApi.base(intent.getStringExtra(BASE));
		if (BuildConfig.DEBUG && base != null) {
			store(activity).edit().putString(BASE, base).apply();
		}
		String id = null;
		if (Intent.ACTION_VIEW.equals(intent.getAction()) &&
				intent.getData() != null) {
			id = ShaderToyLink.id(intent.getData().toString());
		} else if (Intent.ACTION_SEND.equals(intent.getAction()) &&
				intent.getData() == null) {
			CharSequence text = intent.getCharSequenceExtra(
					Intent.EXTRA_TEXT);
			id = text != null ? ShaderToyLink.shared(text.toString()) : null;
		}
		if (id == null) {
			return false;
		}
		intent.setAction(null);
		open(id, false);
		return true;
	}

	/**
	 * Ask for a link or an id and open that shader; while one is
	 * fetched, offer to stop it, which the line may no longer show.
	 */
	public void ask() {
		if (job != null) {
			new MaterialAlertDialogBuilder(activity)
					.setMessage(R.string.shadertoy_opening)
					.setPositiveButton(R.string.shadertoy_stop,
							(d, w) -> stop())
					.setNegativeButton(android.R.string.cancel, null)
					.show();
			return;
		}
		View view = LayoutInflater.from(activity).inflate(
				R.layout.dialog_rename_shader, null);
		TextInputLayout layout = view.findViewById(R.id.name_layout);
		EditText field = view.findViewById(R.id.name);
		layout.setHint(R.string.shadertoy_link_or_id);
		new MaterialAlertDialogBuilder(activity)
				.setTitle(R.string.shadertoy_open)
				.setView(view)
				.setPositiveButton(R.string.shadertoy_open_button, (d, w) -> {
					String id = ShaderToyLink.id(field.getText().toString());
					if (id == null) {
						Message.show(activity, R.string.shadertoy_not_a_link);
					} else {
						open(id, true);
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
		field.requestFocus();
	}

	/**
	 * Show what came while there was no screen, or the line of what is
	 * being fetched.
	 */
	public void resume() {
		ShaderToyApi.Opened opened = late;
		late = null;
		if (opened != null) {
			opened(opened);
		} else if (job != null) {
			showProgress();
		}
	}

	public void destroy() {
		if (current == this) {
			current = null;
		}
	}

	// typed tells whether the user typed the link into the app: a link
	// another app gave spends a request only when the user says so.
	private void open(@NonNull String id, boolean typed) {
		String key = store(activity).getString(KEY, "");
		switch (ShaderToyApi.step(key, typed)) {
			case KEY -> askForKey(id);
			case CONFIRM -> new MaterialAlertDialogBuilder(activity)
					.setMessage(activity.getString(R.string.shadertoy_confirm,
							id))
					.setPositiveButton(R.string.shadertoy_open_button,
							(d, w) -> fetch(id, key))
					.setNegativeButton(android.R.string.cancel, null)
					.show();
			default -> fetch(id, key);
		}
	}

	private void fetch(@NonNull String id, @NonNull String key) {
		if (job != null) {
			job.stop();
		}
		ShaderToyApi.Connection started = new ShaderToyApi.Connection();
		job = started;
		String base = BuildConfig.DEBUG
				? store(activity).getString(BASE, ShaderToyApi.BASE)
				: ShaderToyApi.BASE;
		showProgress();
		new Thread(() -> {
			ShaderToyApi.Opened opened = new ShaderToyApi(started, base)
					.open(id, key);
			new Handler(Looper.getMainLooper()).post(() -> {
				// Stopped, or another was asked for since.
				if (job != started) {
					return;
				}
				job = null;
				if (current != null) {
					current.opened(opened);
				} else {
					late = opened;
				}
			});
		}, "ShaderToyOpen").start();
	}

	private void opened(@NonNull ShaderToyApi.Opened opened) {
		if (progress != null) {
			progress.dismiss();
			progress = null;
		}
		if (opened.failure() == null) {
			libraryAdd.importShaderToy(opened.json(), opened.media(), true);
			return;
		}
		switch (opened.failure()) {
			case NOT_SERVED ->
					Message.show(activity, R.string.shadertoy_not_served);
			case WRONG_KEY ->
					Message.show(activity, R.string.shadertoy_wrong_key);
			case NO_CONNECTION ->
					Message.show(activity, R.string.shadertoy_no_connection);
			case ERROR -> Message.show(activity, activity.getString(
					R.string.shadertoy_says, opened.detail()));
			default -> Message.show(activity, activity.getString(
					R.string.shadertoy_bad_answer, opened.detail()));
		}
	}

	// Another message replaces the line: Open from Shadertoy offers Stop
	// then.
	private void showProgress() {
		progress = Message.make(activity,
				activity.getText(R.string.shadertoy_opening),
				Snackbar.LENGTH_INDEFINITE);
		progress.setAction(R.string.shadertoy_stop, v -> stop());
		progress.show();
	}

	private void stop() {
		if (job != null) {
			job.stop();
			job = null;
		}
		if (progress != null) {
			progress.dismiss();
			progress = null;
		}
	}

	// Why a key is needed, the way to Settings, and the page.
	private void askForKey(@NonNull String id) {
		new MaterialAlertDialogBuilder(activity)
				.setTitle(R.string.shadertoy_key_needed)
				.setMessage(R.string.shadertoy_key_needed_message)
				.setPositiveButton(R.string.settings, (d, w) ->
						activity.startActivity(PreferencesActivity.at(activity,
								"shadertoy_api_key")))
				.setNeutralButton(R.string.shadertoy_open_in_browser,
						(d, w) -> browse(id))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	// The page in a browser: not in this app, which offers to open
	// such links too.
	private void browse(@NonNull String id) {
		Intent view = new Intent(Intent.ACTION_VIEW,
				Uri.parse(ShaderToyLink.page(id)));
		view.setSelector(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN,
				Intent.CATEGORY_APP_BROWSER));
		try {
			activity.startActivity(view);
		} catch (ActivityNotFoundException e) {
			Message.show(activity, R.string.shadertoy_no_browser);
		}
	}
}
