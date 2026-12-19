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
import android.text.InputType;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.PreferencesActivity;
import de.markusfisch.android.shadereditor.activity.managers.LibraryStart;
import de.markusfisch.android.shadereditor.activity.managers.ShaderToyOpen;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.io.DatabaseExporter;
import de.markusfisch.android.shadereditor.io.DatabaseImporter;
import de.markusfisch.android.shadereditor.io.ImportExportAsFiles;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.preference.ShaderListPreference;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.receiver.BatteryLevelReceiver;
import de.markusfisch.android.shadereditor.widget.Message;

public class PreferencesFragment
		extends PreferenceFragmentCompat
		implements SharedPreferences.OnSharedPreferenceChangeListener {
	// Keep imports serialized across fragment recreation: they share import.db.
	private static final ExecutorService databaseExecutor = Executors.newSingleThreadExecutor();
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
		if (!requireContext().getPackageManager().hasSystemFeature(
				PackageManager.FEATURE_LIVE_WALLPAPER)) {
			PreferenceCategory wallpaper = findPreference("wallpaper");
			if (wallpaper != null) {
				getPreferenceScreen().removePreference(wallpaper);
			}
		}
		// Where the shaders are files, the new editor is always used,
		// and the database may be moved; that is a development choice.
		Preference newEditor = findPreference(Preferences.NEW_EDITOR);
		if (newEditor != null &&
				getResources().getBoolean(R.bool.project_mode)) {
			newEditor.setVisible(false);
		}
		Preference moveDatabase = findPreference(Preferences.MOVE_DATABASE);
		if (moveDatabase != null &&
				!getResources().getBoolean(R.bool.project_mode)) {
			moveDatabase.setVisible(false);
		}
		wireShaderToyKey();
		String setting = requireActivity().getIntent().getStringExtra(
				PreferencesActivity.SETTING);
		if (state == null && setting != null) {
			scrollToPreference(setting);
		}
		wireFontLicences();
		wireImportExport();
		setDatabaseOperationInProgress(databaseOperationInProgress);
	}

	// The key is kept apart from the other settings, so that it is not
	// backed up: see backup_rules.xml. It is offered where the shaders
	// are files, which opening a shader by its link makes.
	private void wireShaderToyKey() {
		EditTextPreference key = findPreference("shadertoy_api_key");
		if (key == null) {
			return;
		} else if (!getResources().getBoolean(R.bool.project_mode)) {
			key.setVisible(false);
			return;
		}
		SharedPreferences store = ShaderToyOpen.store(requireContext());
		key.setText(store.getString(ShaderToyOpen.KEY, ""));
		key.setOnBindEditTextListener(field -> field.setInputType(
				InputType.TYPE_CLASS_TEXT |
						InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD));
		key.setOnPreferenceChangeListener((preference, value) -> {
			store.edit().putString(ShaderToyOpen.KEY,
					String.valueOf(value).trim()).apply();
			return true;
		});
	}

	@Override
	public void onResume() {
		super.onResume();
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
		} else if (preference instanceof ShaderListPreference) {
			long id = Preferences.WALLPAPER_SHADER.equals(preference.getKey())
					? ShaderEditorApp.preferences.getWallpaperShader()
					: ShaderEditorApp.preferences.getDefaultNewShader();
			databaseExecutor.execute(() -> {
				String title = getShaderTitle(id);
				handler.post(() -> {
					if (isAdded()) {
						preference.setSummary(title != null
								? title
								: getString(R.string.no_shader_selected));
					}
				});
			});
		} else if (preference instanceof ListPreference) {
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
				message = context.getString(failureMessageId, e.getMessage());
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
			handler.post(() -> LibraryStart.moveLibrary(projects, database,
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
					}));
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
