package de.markusfisch.android.shadereditor.fragment;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.IOException;
import java.text.NumberFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.git.GitFeature;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.ScreensaverSettingsActivity;
import de.markusfisch.android.shadereditor.activity.managers.CommunityHold;
import de.markusfisch.android.shadereditor.activity.managers.LibraryStart;
import de.markusfisch.android.shadereditor.app.AppIcons;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.community.Shelf;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.community.SiteTrust;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.io.DatabaseExporter;
import de.markusfisch.android.shadereditor.io.DatabaseImporter;
import de.markusfisch.android.shadereditor.io.ImportExportAsFiles;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.preference.ShaderListPreference;
import de.markusfisch.android.shadereditor.project.FirstSteps;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.receiver.BatteryLevelReceiver;
import de.markusfisch.android.shadereditor.service.ShaderDreamService;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.widget.SaidWords;

public class PreferencesFragment
		extends PreferenceFragmentCompat
		implements SharedPreferences.OnSharedPreferenceChangeListener {
	// Not a stored setting: the choice is which launcher entry is enabled.
	private static final String APP_ICON = "app_icon";
	private static final String HIDDEN = "hidden_in_explore";
	private static final String FIRST_STEPS = "first_steps";
	// Keep imports serialized across fragment recreation: they share import.db.
	private static final ExecutorService databaseExecutor = Executors.newSingleThreadExecutor();
	// What the list of Community is read and asked for on.
	private static final ExecutorService communityExecutor = Executors.newCachedThreadPool();
	private final Handler handler = new Handler(Looper.getMainLooper());
	private boolean databaseOperationInProgress;
	private ActivityResultLauncher<Intent> pickFileLauncher;
	private ActivityResultLauncher<String> requestReadPermissionLauncher;
	private ActivityResultLauncher<String> requestWritePermissionLauncher;
	private ActivityResultLauncher<String> requestDatabaseWritePermissionLauncher;
	private DataSource dataSource;
	// Where the shaders are files: the library is what is exported.
	@Nullable
	private LibraryBackup libraryBackup;

	@Override
	public void onCreate(@Nullable Bundle state) {
		dataSource = Database.getInstance(requireContext()).getDataSource();
		// Before the rows are made, which is in super.onCreate().
		if (getResources().getBoolean(R.bool.project_mode)) {
			libraryBackup = new LibraryBackup(this, dataSource,
					new LibraryBackup.Host() {
						@Override
						public void importDatabase(@NonNull Uri uri) {
							Context app = requireContext()
									.getApplicationContext();
							runDatabaseOperation(() ->
											DatabaseImporter.importDatabase(
													app, uri),
									R.string.import_failed, true);
						}

						@Override
						public void onRunning() {
							setDatabaseOperationInProgress(
									databaseOperationInProgress);
						}
					});
		}
		super.onCreate(state);

		// Register ActivityResultLaunchers
		pickFileLauncher = registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				result -> {
					if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
						Context context = getContext();
						if (context != null) {
							Context appContext = context.getApplicationContext();
							var uri = result.getData().getData();
							runDatabaseOperation(() -> DatabaseImporter.importDatabase(
									appContext, uri), R.string.import_failed, true);
						}
					}
				});

		requestReadPermissionLauncher = registerForActivityResult(
				new ActivityResultContracts.RequestPermission(),
				isGranted -> {
					if (isGranted) {
						ImportExportAsFiles.importFromDirectory(requireActivity());
						moveImported(null);
					} else {
						Message.show(requireActivity(),
								R.string.read_access_required);
					}
				});

		requestWritePermissionLauncher = registerForActivityResult(
				new ActivityResultContracts.RequestPermission(),
				isGranted -> {
					if (isGranted) {
						ImportExportAsFiles.exportToDirectory(requireActivity());
					} else {
						Message.show(requireActivity(),
								R.string.write_access_required);
					}
				});

		requestDatabaseWritePermissionLauncher = registerForActivityResult(
				new ActivityResultContracts.RequestPermission(),
				isGranted -> {
					if (isGranted) {
						exportDatabase();
					} else {
						Message.show(requireActivity(),
								R.string.write_access_required);
					}
				});
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		if (libraryBackup != null) {
			libraryBackup.destroy();
		}
	}

	@Override
	public void onCreatePreferences(Bundle state, String rootKey) {
		setPreferencesFromResource(R.xml.preferences, rootKey);
		TextSizeSetting.listen(this, Objects.requireNonNull(
				findPreference(Preferences.TEXT_SIZE)));
		if (!requireContext().getPackageManager().hasSystemFeature(
				PackageManager.FEATURE_LIVE_WALLPAPER)) {
			PreferenceCategory wallpaper = findPreference("wallpaper");
			if (wallpaper != null) {
				getPreferenceScreen().removePreference(wallpaper);
			}
		}
		// There every list goes from A to Z.
		Preference sort = findPreference(
				Preferences.SORT_BY_LAST_MODIFICATION);
		if (sort != null &&
				getResources().getBoolean(R.bool.project_mode)) {
			sort.setVisible(false);
		}
		if (getResources().getBoolean(R.bool.project_mode)) {
			listRun(Objects.requireNonNull(findPreference(Preferences.RUN)));
			for (String key : new String[]{
					Preferences.RUN_MODE,
					Preferences.UPDATE_DELAY,
					Preferences.AUTO_SAVE,
					Preferences.SAVE_ON_RUN,
					Preferences.EXPORT_TABS,
					Preferences.USE_TAB_FOR_INDENT,
					// The row at the keyboard comes and goes with it.
					Preferences.AUTO_HIDE_EXTRA_KEYS}) {
				Objects.requireNonNull((Preference) findPreference(key))
						.setVisible(false);
			}
		}
		Preference moveDatabase = findPreference(Preferences.MOVE_DATABASE);
		if (moveDatabase != null &&
				!getResources().getBoolean(R.bool.project_mode)) {
			moveDatabase.setVisible(false);
		}
		wireFontLicences();
		wireAppIcon();
		wireHidden();
		wireImportExport();
		wireFirstSteps();
		ScreensaverRows.wire(this);
		LibraryChoice.wire(this);
		WeatherRows.wire(this);
		if (state == null &&
				getActivity() instanceof ScreensaverSettingsActivity) {
			scrollToPreference("screensaver");
		}
		if (getResources().getBoolean(R.bool.project_mode)) {
			GitFeature.addSettings(getPreferenceScreen());
		}
		setDatabaseOperationInProgress(databaseOperationInProgress);
	}

	// The delays of the release's update delay, and only with Run.
	private void listRun(@NonNull ListPreference run) {
		String[] delays = getResources().getStringArray(
				R.array.update_delay_values);
		String[] names = new String[delays.length + 1];
		String[] values = Arrays.copyOf(delays, names.length);
		NumberFormat number = NumberFormat.getInstance();
		for (int i = 0; i < delays.length; ++i) {
			names[i] = getString(R.string.run_after,
					number.format(Integer.parseInt(delays[i]) / 1000.0));
		}
		names[delays.length] = getString(R.string.run_only_with_run);
		values[delays.length] = Preferences.ONLY_WITH_RUN;
		run.setEntries(names);
		run.setEntryValues(values);
	}

	@Override
	public void onResume() {
		super.onResume();
		LiveWallpaper.picked();
		SharedPreferences preferences = getPreferenceScreen().getSharedPreferences();
		if (preferences != null) {
			preferences.registerOnSharedPreferenceChangeListener(this);
		}

		setSummaries(getPreferenceScreen());
	}

	@Override
	public void onPause() {
		super.onPause();

		SharedPreferences preferences = getPreferenceScreen().getSharedPreferences();
		if (preferences != null) {
			preferences.unregisterOnSharedPreferenceChangeListener(this);
		}
	}

	@Override
	public void onSharedPreferenceChanged(
			SharedPreferences sharedPreferences,
			String key) {
		Preference preference = findPreference(key);
		if (preference == null) {
			return;
		}

		ShaderEditorApp.preferences.update(getContext());
		setSummary(preference);

		if (Preferences.USE_DEVICE_COLOURS.equals(key)) {
			requireActivity().recreate();
		}

		// These rows name the wallpaper's shader.
		if (Preferences.WALLPAPER_SHADER.equals(key)) {
			setSummary(Objects.requireNonNull(
					findPreference(Preferences.SCREENSAVER_SHADER)));
			setSummary(Objects.requireNonNull(
					findPreference(Preferences.LOCK_SCREEN_SHADER)));
		}

		if (Preferences.SAVE_BATTERY.equals(key)) {
			BatteryLevelReceiver.updateRenderMode();
		}
	}

	@Override
	public void onDisplayPreferenceDialog(@NonNull Preference preference) {
		if (preference instanceof ShaderListPreference &&
				getResources().getBoolean(R.bool.project_mode)) {
			LibraryChoice.show(this, preference.getKey(),
					() -> setSummary(preference));
			return;
		}
		if (preference instanceof ShaderListPreference listPreference) {
			String key = listPreference.getKey();
			DialogFragment f = ShaderListPreferenceDialogFragment.newInstance(key);
			// FIXME: Periodically check whether androidx.preference still uses TargetFragment
			// noinspection deprecation
			f.setTargetFragment(this, 0);

			f.show(getParentFragmentManager(), "ShaderListPreferenceDialogFragment");

			return;
		}
		if (preference instanceof ListPreference) {
			DialogFragment f = ListPreferenceDialogFragment.newInstance(
					preference.getKey());
			// noinspection deprecation
			f.setTargetFragment(this, 0);
			f.show(getParentFragmentManager(), "ListPreferenceDialogFragment");
			return;
		}

		super.onDisplayPreferenceDialog(preference);
	}

	private void setSummaries(@NonNull PreferenceGroup screen) {
		for (int i = screen.getPreferenceCount(); i-- > 0; ) {
			setSummary(screen.getPreference(i));
		}
	}

	private void setSummary(Preference preference) {
		if (preference instanceof ShaderListPreference &&
				getResources().getBoolean(R.bool.project_mode)) {
			LibraryChoice.summarize(this, preference);
		} else if (ScreensaverRows.TURN_ON.equals(preference.getKey())) {
			preference.setSummary(ScreensaverRows.state(requireContext()));
		} else if (preference instanceof ShaderListPreference) {
			boolean wallpaper = Preferences.WALLPAPER_SHADER.equals(
					preference.getKey());
			boolean screensaver = Preferences.SCREENSAVER_SHADER.equals(
					preference.getKey());
			long own = screensaver
					? ShaderEditorApp.preferences.getScreensaverShader() : 0;
			long shown = ShaderEditorApp.preferences.getWallpaperShader();
			long template = ShaderEditorApp.preferences.getDefaultNewShader();
			Context app = requireContext().getApplicationContext();
			databaseExecutor.execute(() -> {
				long id = wallpaper ? shown
						: !screensaver ? template
						: own > 0 ? own
						: ShaderDreamService.wallpaperIsSet(app) ? shown : 0;
				String title = getShaderTitle(id);
				// The screensaver shows the first steps where there is none.
				String name = title != null || !screensaver ? title
						: FirstSteps.title(app) + ".frag";
				handler.post(() -> {
					if (!isAdded()) {
						return;
					}
					preference.setSummary(screensaver && own <= 0
							? getString(R.string.same_as_wallpaper_named, name)
							: name != null ? name
							: getString(R.string.no_shader_selected));
				});
			});
		} else if (APP_ICON.equals(preference.getKey())) {
			preference.setSummary(AppIcons.chosenName(requireContext()));
		} else if (preference instanceof ListPreference) {
			if (Preferences.TEXT_SIZE.equals(preference.getKey())) {
				TextSizeSetting.list(requireContext(),
						(ListPreference) preference);
			}
			preference.setSummary(((ListPreference) preference).getEntry());
		} else if (preference instanceof PreferenceGroup) {
			setSummaries((PreferenceGroup) preference);
		}
	}

	@Nullable
	private String getShaderTitle(long id) {
		if (id <= 0) {
			return null;
		}
		DataRecords.Shader shader = dataSource.shader.getShader(id);
		return shader != null ? shader.getTitle() : null;
	}

	private boolean checkExternalStoragePermission(@NonNull String permission) {
		FragmentActivity activity = getActivity();
		if (activity != null &&
				ContextCompat.checkSelfPermission(activity, permission)
						!= PackageManager.PERMISSION_GRANTED) {

			if (permission.equals(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
				requestWritePermissionLauncher.launch(permission);
			} else if (permission.equals(Manifest.permission.READ_EXTERNAL_STORAGE)) {
				requestReadPermissionLauncher.launch(permission);
			}
			return false;
		}

		return true;
	}

	private void wireFontLicences() {
		Preference licences = findPreference(Preferences.FONT_LICENCES);
		if (licences == null) {
			return;
		}
		licences.setOnPreferenceClickListener(preference -> {
			new FontLicencesSheet().show(getParentFragmentManager(),
					FontLicencesSheet.TAG);
			return true;
		});
	}

	// What was hidden of Explore comes back here; only where Explore lists
	// the shaders of other people.
	private void wireHidden() {
		Preference hidden = findPreference(HIDDEN);
		if (hidden == null) {
			return;
		}
		hidden.setVisible(getResources().getBoolean(R.bool.project_mode) &&
				ContextCompat.checkSelfPermission(requireContext(),
						Manifest.permission.INTERNET) ==
						PackageManager.PERMISSION_GRANTED);
		hidden.setOnPreferenceClickListener(preference -> {
			Context app = requireContext().getApplicationContext();
			databaseExecutor.execute(() -> {
				Shelf shelf = new Projects(app).shelf();
				List<String> all = shelf.hidden();
				handler.post(() -> {
					// The list kept on the phone says what each is called.
					Catalog catalog = new Catalog(() -> new Catalog.Opened(
							new Site(CommunityHold.HOME, shelf,
									communityExecutor,
									new SiteTrust(app.getResources())), shelf,
									Collections::emptyMap),
							// Only what is stored is read.
							() -> true, communityExecutor, handler::post);
					catalog.read(() -> showHidden(shelf, all, catalog));
				});
			});
			return true;
		});
	}

	private void showHidden(@NonNull Shelf shelf, @NonNull List<String> all,
			@NonNull Catalog catalog) {
		if (!isAdded()) {
			return;
		}
		MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(
				requireContext()).setTitle(R.string.pref_hidden);
		if (all.isEmpty()) {
			dialog.setMessage(R.string.pref_hidden_none)
					.setPositiveButton(android.R.string.ok, null).show();
			return;
		}
		// An author by name, a shader by what the site calls it and who
		// made it; one no list has by the last part of its id.
		String[] names = new String[all.size()];
		for (int i = 0; i < names.length; ++i) {
			String what = all.get(i);
			int slash = what.indexOf('/');
			Index.Shader shader = slash > 0 ? catalog.find(what) : null;
			names[i] = slash < 0
					? getString(R.string.pref_hidden_author, what)
					: (shader != null
							? shader.name()
							: what.substring(what.lastIndexOf('/') + 1)) +
							"\n" + getString(R.string.nav_by, shader != null
							? shader.author()
							: what.substring(0, slash));
		}
		boolean[] back = new boolean[names.length];
		// A list of ticks has no room for a sentence: its title asks.
		dialog.setTitle(R.string.pref_hidden_pick)
				.setMultiChoiceItems(names, back,
						(d, which, checked) -> back[which] = checked)
				.setPositiveButton(R.string.pref_show_again, (d, w) ->
						databaseExecutor.execute(() -> {
							for (int i = 0; i < back.length; ++i) {
								try {
									if (back[i]) {
										shelf.unhide(all.get(i));
									}
								} catch (IOException e) {
									// It stays hidden, as listed.
								}
							}
						}))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void wireAppIcon() {
		Preference icon = findPreference(APP_ICON);
		if (icon == null) {
			return;
		}
		icon.setOnPreferenceClickListener(preference -> {
			new AppIconSheet().show(getParentFragmentManager(),
					AppIconSheet.TAG);
			return true;
		});
		getParentFragmentManager().setFragmentResultListener(
				AppIconSheet.TAG, this,
				(key, result) -> setSummary(icon));
	}

	// Where shaders are files.
	private void wireFirstSteps() {
		Preference row = findPreference(FIRST_STEPS);
		if (row == null) {
			return;
		} else if (!getResources().getBoolean(R.bool.project_mode)) {
			row.setVisible(false);
			return;
		}
		row.setOnPreferenceClickListener(preference -> {
			startActivity(new Intent(requireContext(), MainActivity.class)
					.setAction(FirstSteps.ACTION)
					.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
			requireActivity().finish();
			return true;
		});
	}

	private void wireImportExport() {
		Preference importFromDirectory = findPreference(
				Preferences.IMPORT_FROM_DIRECTORY);
		Preference exportToDirectory = findPreference(
				Preferences.EXPORT_TO_DIRECTORY);
		if (importFromDirectory != null && exportToDirectory != null) {
			if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
				importFromDirectory.setOnPreferenceClickListener(preference -> {
					if (checkExternalStoragePermission(
							Manifest.permission.READ_EXTERNAL_STORAGE)) {
						ImportExportAsFiles.importFromDirectory(requireActivity());
					}
					return true;
				});
				exportToDirectory.setOnPreferenceClickListener(preference -> {
					if (checkExternalStoragePermission(
							Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
						ImportExportAsFiles.exportToDirectory(requireActivity());
					}
					return true;
				});
			} else {
				PreferenceCategory cat = findPreference("import_export");
				if (cat != null) {
					cat.removePreference(importFromDirectory);
					cat.removePreference(exportToDirectory);
				}
			}
		}
		Preference importDatabase = findPreference(Preferences.IMPORT_DATABASE);
		Preference exportDatabase = findPreference(Preferences.EXPORT_DATABASE);
		if (importDatabase != null && exportDatabase != null &&
				libraryBackup != null) {
			// The database's shaders are not what the user has now.
			PreferenceCategory category = findPreference("import_export");
			if (category != null && exportToDirectory != null) {
				category.removePreference(exportToDirectory);
			}
			libraryBackup.wire(importDatabase, exportDatabase);
		} else if (importDatabase != null && exportDatabase != null) {
			importDatabase.setOnPreferenceClickListener(preference -> {
				Intent chooseFile = new Intent(Intent.ACTION_GET_CONTENT);
				// In theory, it should be "application/x-sqlite3"
				// or the newer "application/vnd.sqlite3" but
				// only "application/octet-stream" works.
				chooseFile.setType("application/octet-stream");
				// Some devices don't allow selecting sqlite files with just
				// "application/octet-stream". Therefore, we also allow
				// "application/x-sqlite3" and "application/vnd.sqlite3".
				chooseFile.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
						"application/x-sqlite3",
						"application/vnd.sqlite3",
						"application/octet-stream"
				});
				pickFileLauncher.launch(
						Intent.createChooser(
								chooseFile,
								getString(R.string.import_database)));
				return true;
			});
			exportDatabase.setOnPreferenceClickListener(preference -> {
				if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
						ContextCompat.checkSelfPermission(requireContext(),
								Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
								PackageManager.PERMISSION_GRANTED) {
					requestDatabaseWritePermissionLauncher.launch(
							Manifest.permission.WRITE_EXTERNAL_STORAGE);
				} else {
					exportDatabase();
				}
				return true;
			});
		}
	}

	private void exportDatabase() {
		Context context = getContext();
		if (context != null) {
			Context appContext = context.getApplicationContext();
			runDatabaseOperation(() -> appContext.getString(
					DatabaseExporter.exportDatabase(appContext)),
					R.string.n_shaders_export_failed);
		}
	}

	private void runDatabaseOperation(Callable<String> operation, int failureMessageId) {
		runDatabaseOperation(operation, failureMessageId, false);
	}

	/** @param imports whether it puts shaders into the database */
	private void runDatabaseOperation(Callable<String> operation,
			int failureMessageId, boolean imports) {
		if (databaseOperationInProgress) {
			return;
		}
		Context context = requireContext().getApplicationContext();
		setDatabaseOperationInProgress(true);
		databaseExecutor.execute(() -> {
			String message;
			try {
				message = operation.call();
			} catch (Exception e) {
				message = context.getString(failureMessageId,
						SaidWords.of(context, Said.caught(e)));
			}
			String result = message;
			handler.post(() -> {
				databaseOperationInProgress = false;
				if (!isAdded()) {
					return;
				}
				setDatabaseOperationInProgress(false);
				setSummaries(getPreferenceScreen());
				if (imports) {
					moveImported(result);
				} else {
					Message.show(requireActivity(), result);
				}
			});
		});
	}

	/**
	 * Where the shaders are files and the database is moved, what an
	 * import put into the database becomes files at once, and the move
	 * says so, as at a start. Else, or when the move moved nothing,
	 * imported is told.
	 */
	private void moveImported(@Nullable String imported) {
		if (!getResources().getBoolean(R.bool.project_mode) ||
				!ShaderEditorApp.preferences.movesDatabase()) {
			if (imported != null) {
				Message.show(requireActivity(), imported);
			}
			return;
		}
		Context app = requireContext().getApplicationContext();
		DataSource database = dataSource;
		databaseExecutor.execute(() -> {
			// Made here: making it reads the disk.
			Projects projects = new Projects(app);
			handler.post(() -> {
				// Imported before the app was ever opened.
				FirstSteps.install(app, projects, database);
				LibraryStart.moveLibrary(projects, database,
						UniformTable.builtins().names(),
						app.getString(R.string.nav_untitled),
						new LibraryMove.Chosen(
								ShaderEditorApp.preferences.getDefaultNewShader(),
								ShaderEditorApp.preferences.getLastOpenedShader()),
						null, result -> {
							String told = LibraryStart.describe(app,
									result.problem(), result.moved());
							String shown = told != null ? told : imported;
							if (shown != null && isAdded()) {
								Message.show(requireActivity(), shown);
							}
						});
			});
		});
	}

	private void setDatabaseOperationInProgress(boolean inProgress) {
		databaseOperationInProgress = inProgress;
		for (String key : new String[]{Preferences.IMPORT_DATABASE, Preferences.EXPORT_DATABASE}) {
			Preference preference = findPreference(key);
			if (preference != null) {
				preference.setEnabled(!inProgress &&
						!LibraryBackup.running());
			}
		}
	}
}
