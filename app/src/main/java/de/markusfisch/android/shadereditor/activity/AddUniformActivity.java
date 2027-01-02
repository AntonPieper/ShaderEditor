package de.markusfisch.android.shadereditor.activity;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.LabeledIntent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.view.MenuInflater;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.MenuProvider;
import androidx.fragment.app.Fragment;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.ChoosingSong;
import de.markusfisch.android.shadereditor.fragment.PhotoSheet;
import de.markusfisch.android.shadereditor.fragment.TextureViewFragment;
import de.markusfisch.android.shadereditor.fragment.UniformPagesFragment;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.SearchMenu;

public class AddUniformActivity extends AbstractContentActivity {
	public static final String STATEMENT = "statement";
	// The sampler STATEMENT declares, where the caret goes to it.
	public static final String SAMPLER = "sampler";
	// The file the statement is for, and the folder opened before that
	// holds it; none for a shader of the database.
	public static final String PROJECT = "project";
	public static final String FILE = "file";
	// The sampler of FILE that the answer is the input of.
	public static final String INPUT_FOR = "input_for";
	// Whether the folder takes a copy of a texture of the app, and the
	// type of the sampler INPUT_FOR names.
	public static final String COPIES = "copies";
	public static final String INPUT_TYPE = "input_type";
	// Whether INPUT_FOR is a channel that can hear: then there is a page for it.
	public static final String HEARS = "hears";
	// Whether to open on the page Shaders.
	public static final String SHADERS = "shaders";
	// Whether to open on the page Libraries.
	public static final String LIBRARIES = "libraries";
	// The answer that is a library to add instead of a statement.
	public static final String LIBRARY = "library";
	// The answer that asks for a sound for the shader that runs.
	public static final String SOUND = "sound";
	// The answer that is a song beside the shader SONG_OF, "" where its folder
	// cannot be written.
	public static final String SONG = "song";
	public static final String SONG_OF = "song_of";

	// The path from the root of the photo STATEMENT reads, which was just
	// written there.
	public static final String PHOTO = "photo";

	private static final String SEARCH_QUERY = "search_query";
	private static final String AROUND = "around";

	private SearchMenu.OnSearchListener onSearchListener;

	@Nullable
	private String currentSearchQuery = null;

	@Nullable
	public String getCurrentSearchQuery() {
		return currentSearchQuery;
	}

	// Whether the photo being picked is to be a cubemap.
	private boolean around;
	private ActivityResultLauncher<Intent> pickPhotoLauncher;
	private ActivityResultLauncher<Intent> pickImageLauncher;
	private ActivityResultLauncher<Intent> cropImageLauncher;
	private ActivityResultLauncher<Intent> pickTextureLauncher;
	private ChoosingSong choosingSong;

	public static void setAddUniformResult(@NonNull Activity activity, String name) {
		Bundle bundle = new Bundle();
		bundle.putString(STATEMENT, name);

		Intent data = new Intent();
		data.putExtras(bundle);

		if (activity instanceof AddUniformActivity page) {
			page.answer(data);
		} else {
			activity.setResult(RESULT_OK, data);
		}
	}

	// The answer names the file it is for: it survives a rotation.
	public void answer(@NonNull Intent data) {
		String file = getIntent().getStringExtra(FILE);
		if (file != null) {
			data.putExtra(PROJECT, getIntent().getStringExtra(PROJECT));
			data.putExtra(FILE, file);
			data.putExtra(INPUT_FOR, getIntent().getStringExtra(INPUT_FOR));
		}
		setResult(RESULT_OK, data);
	}

	@Override
	protected void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putString(SEARCH_QUERY, currentSearchQuery);
		outState.putBoolean(AROUND, around);
	}

	public void setSearchListener(SearchMenu.OnSearchListener onSearchListener) {
		this.onSearchListener = onSearchListener;
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		// A turn keeps the search: the menu opens the field on it and
		// every page filters by it as it resumes.
		if (savedInstanceState != null) {
			currentSearchQuery = savedInstanceState.getString(SEARCH_QUERY);
			around = savedInstanceState.getBoolean(AROUND);
		}

		addMenuProvider(new MenuProvider() {
			@Override
			public void onCreateMenu(@NonNull android.view.Menu menu,
					@NonNull MenuInflater menuInflater) {
				if (!isSearchable()) {
					return;
				}
				SearchMenu.addSearchMenu(menu, menuInflater,
						currentSearchQuery,
						(value) -> {
							// Making the menu again closes the field.
							if (!isSearchable()) {
								return;
							}
							currentSearchQuery = value;
							onSearchListener.filter(value);
						});
			}

			@Override
			public boolean onMenuItemSelected(@NonNull android.view.MenuItem menuItem) {
				return false;
			}
		});
		getSupportFragmentManager().addOnBackStackChangedListener(
				this::invalidateMenu);

		// Register the ActivityResultLaunchers
		pickPhotoLauncher = registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				result -> {
					Uri uri = result.getData() != null
							? result.getData().getData()
							: null;
					if (result.getResultCode() == RESULT_OK && uri != null) {
						PhotoSheet.of(uri, around).show(
								getSupportFragmentManager(), PhotoSheet.TAG);
					}
				});

		pickImageLauncher = registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				result -> {
					if (result.getResultCode() == RESULT_OK && result.getData() != null) {
						Uri imageUri = result.getData().getData();
						if (imageUri != null) {
							Intent cropIntent = CropImageActivity.getIntentForImage(
									this, imageUri);
							cropImageLauncher.launch(cropIntent);
						}
					}
				});

		cropImageLauncher = registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				result -> {
					if (result.getResultCode() == RESULT_OK && result.getData() != null) {
						answer(result.getData());
						finish();
					}
				});

		pickTextureLauncher = registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				result -> {
					if (result.getResultCode() == RESULT_OK && result.getData() != null) {
						answer(result.getData());
						finish();
					}
				});

		choosingSong = new ChoosingSong(this, (shader, name) -> {
			answer(new Intent().putExtra(SONG, name)
					.putExtra(SONG_OF, shader.toString()));
			finish();
		});

		// Handle any intents passed to this activity
		startActivityForIntent(getIntent());
	}

	@Override
	protected Fragment defaultFragment() {
		return new UniformPagesFragment();
	}

	// The pages have something to search, what they open has not.
	private boolean isSearchable() {
		return getSupportFragmentManager().getBackStackEntryCount() == 0;
	}

	private void startActivityForIntent(Intent intent) {
		if (intent == null) {
			return;
		}

		String type;
		if (!Intent.ACTION_SEND.equals(intent.getAction()) ||
				(type = intent.getType()) == null ||
				!type.startsWith("image/")) {
			return;
		}

		Uri imageUri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
		if (imageUri == null) {
			return;
		}

		Intent cropIntent = CropImageActivity.getIntentForImage(this, imageUri);
		cropImageLauncher.launch(cropIntent);
	}

	/** For the file of a folder; around to make it a cubemap. */
	public void startPickPhoto(boolean around) {
		this.around = around;
		// Android knows no type of an OpenEXR file, so it cannot be chosen
		// among the pictures: an entry of its own chooses among all files,
		// with the icon of what opens. Such a file is no cubemap.
		Intent all = new Intent(Intent.ACTION_OPEN_DOCUMENT)
				.addCategory(Intent.CATEGORY_OPENABLE)
				.setType("*/*");
		// The chooser of Android 6 finds no app for a LabeledIntent that
		// names none: what it asks the system is garbled by the label.
		all.setComponent(all.resolveActivity(getPackageManager()));
		pickImage(pickPhotoLauncher, around ? null : new LabeledIntent(all,
				getPackageName(), R.string.photo_exact, 0));
	}

	public void startPickImage() {
		pickImage(pickImageLauncher, null);
	}

	private void pickImage(ActivityResultLauncher<Intent> launcher,
			@Nullable Intent more) {
		Intent pickImageIntent = new Intent(Intent.ACTION_GET_CONTENT);
		pickImageIntent.setType("image/*");
		Intent chooser = Intent.createChooser(pickImageIntent,
				getString(R.string.choose_image));
		if (more != null) {
			chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS,
					new Parcelable[]{more});
		}
		launcher.launch(chooser);
	}

	/** For shader, in the folder this page was opened from. */
	public void startPickSong(@NonNull ProjectPath shader) {
		if (getIntent().getBooleanExtra(COPIES, false)) {
			choosingSong.choose(getIntent().getStringExtra(PROJECT), shader);
		} else {
			answer(new Intent().putExtra(SONG, "")
					.putExtra(SONG_OF, shader.toString()));
			finish();
		}
	}

	public void startPickTexture(long id, @NonNull String samplerType) {
		Intent pickTextureIntent = new Intent(this, TextureViewActivity.class);
		pickTextureIntent.putExtra(TextureViewFragment.TEXTURE_ID, id);
		pickTextureIntent.putExtra(TextureViewFragment.SAMPLER_TYPE, samplerType);
		pickTextureLauncher.launch(pickTextureIntent);
	}
}
