package de.markusfisch.android.shadereditor.activity.managers;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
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
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.MutableLiveData;
import androidx.core.content.ContextCompat;
import androidx.core.content.IntentCompat;
import androidx.core.util.Consumer;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.snackbar.Snackbar;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.AttachInput;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.LoadSampleActivity;
import de.markusfisch.android.shadereditor.activity.PreviewActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.io.ShaderSourceReader;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.widget.Message;

// A database shader open in the editor, or text that becomes one when
// it is saved.
public class ShaderManager implements OpenItem {
	public final ActivityResultLauncher<Intent> addUniformLauncher;
	// Adds what the page wrote for the file it was opened for, if any.
	private Placing placing = (file, add) -> add.run();
	private Runnable sounding = () -> {
	};
	private Bringing bringing = (key, file, statement, done) ->
			done.accept(statement);
	private Consumer<String> onPhoto = key -> {
	};
	private MutableLiveData<Intent> unplaced = new MutableLiveData<>();
	public final ActivityResultLauncher<Intent> loadSampleLauncher;
	public final ActivityResultLauncher<Intent> previewShaderLauncher;

	private static final String SELECTED_SHADER_ID = "selected_shader_id";
	private static final String SELECTED_SHADER_TITLE = "selected_shader_title";
	private static final String DEFAULT_TITLE = "main.glsl";
	private static final String QUALITY = "quality";
	private static final String MODIFIED = "modified";
	private static final String PENDING_SHADER_URI = "pending_shader_uri";
	private static final String ASKED_URI = "asked_shader_uri";
	private static final long NO_SHADER = 0;

	private final AppCompatActivity activity;
	private final EditorFragment editorFragment;
	private final ShaderViewManager shaderViewManager;
	private final ShaderList shaderListManager;
	private final NavigationManager navigationManager;
	private final DataSource dataSource;
	// Whether the shaders are files, where no shader makes a row of the
	// database: a new shader is a file of the library, and a row made
	// behind it would turn up as a file nobody made at the next start.
	private final boolean files;
	private final ExecutorService executor = Executors.newSingleThreadExecutor();
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final ShaderViewManager.Listener viewListener;
	private final Runnable titleListener;
	private final Runnable savedListener;

	private long selectedShaderId = NO_SHADER;
	// Counts the shaders asked for: only the last is shown.
	private int asked;
	// Whether the last is still to be shown.
	private boolean awaited;
	// The source of the selected shader in the database, as the editor
	// shows it: without trailing white space, ShaderToy code converted.
	@Nullable
	private String savedSource;
	private boolean resumed;
	@NonNull
	private String title = "";
	private float quality = 1f;
	private boolean isModified = false;
	private long importRequest;
	@Nullable
	private Uri pendingShaderUri;
	@Nullable
	private Runnable pendingImportResult;
	// A file of another app, read once the person let us read storage.
	@Nullable
	private Uri askedUri;
	private final ActivityResultLauncher<String> askToRead;
	// Told after why nothing came of what another app opened.
	@Nullable
	private Runnable nothingSharedListener;
	private final SharedListener openInEditor = this::openShared;
	@NonNull
	private SharedListener sharedListener = openInEditor;
	@Nullable
	private Runnable shownListener;
	@Nullable
	private Runnable goneListener;

	public interface Placing {
		void place(@Nullable String file, @NonNull Runnable add);
	}

	public interface Libraries {
		/** sampler is the one of file that gets what is added, or null. */
		void add(@Nullable String file, @NonNull String name,
				@Nullable String sampler);
	}

	public interface Songs {
		void add(@Nullable String shader, @NonNull String name);
	}

	/** Takes the library chosen for a file. */
	private Libraries libraries = (file, name, sampler) -> {
	};

	public void setLibraries(@NonNull Libraries libraries) {
		this.libraries = libraries;
	}

	/** Takes a song beside a shader, or "" where none can be. */
	private Songs songs = (shader, name) -> {
	};

	public void setSongs(@NonNull Songs songs) {
		this.songs = songs;
	}

	/** What New sound does, once its file is shown. */
	public void setSounding(@NonNull Runnable sounding) {
		this.sounding = sounding;
	}

	public void setPlacing(@NonNull Placing placing) {
		this.placing = placing;
	}

	/** Makes the text of a statement that reads textures of the app. */
	public interface Bringing {
		/**
		 * Call done with the text to place for statement, made for file
		 * of the folder key; not at all where that failed and said so.
		 */
		void bring(@NonNull String key, @NonNull String file,
				@NonNull String statement,
				@NonNull Consumer<String> done);
	}

	public void setBringing(@NonNull Bringing bringing) {
		this.bringing = bringing;
	}

	/** Is told the folder a photo was written into. */
	public void setOnPhoto(@NonNull Consumer<String> onPhoto) {
		this.onPhoto = onPhoto;
	}

	/** Where a screen made again finds what this one could not place. */
	public void setUnplaced(@NonNull MutableLiveData<Intent> unplaced) {
		this.unplaced = unplaced;
		unplaced.observe(activity, data -> {
			if (data != null) {
				unplaced.setValue(null);
				take(data);
			}
		});
	}

	public ShaderManager(@NonNull AppCompatActivity activity,
			EditorFragment editorFragment,
			ShaderViewManager shaderViewManager,
			ShaderList shaderListManager,
			NavigationManager navigationManager,
			DataSource dataSource,
			boolean files,
			ShaderViewManager.Listener shaderViewManagerListener,
			@NonNull Runnable titleListener,
			@NonNull Runnable savedListener) {
		this.activity = activity;
		this.editorFragment = editorFragment;
		this.shaderViewManager = shaderViewManager;
		this.shaderListManager = shaderListManager;
		this.navigationManager = navigationManager;
		this.dataSource = dataSource;
		this.files = files;
		this.titleListener = titleListener;
		viewListener = shaderViewManagerListener;
		this.savedListener = savedListener;
		activity.getLifecycle().addObserver(new DefaultLifecycleObserver() {
			@Override
			public void onResume(@NonNull LifecycleOwner owner) {
				Runnable result = pendingImportResult;
				pendingImportResult = null;
				if (result != null) {
					result.run();
				}
			}
		});

		askToRead = activity.registerForActivityResult(
				new ActivityResultContracts.RequestPermission(), granted -> {
					Uri uri = askedUri;
					askedUri = null;
					if (uri != null && granted) {
						handleSendText(new Intent(Intent.ACTION_VIEW, uri));
					} else if (uri != null) {
						sayNothingShared(R.string.read_access_required);
					}
				});

		addUniformLauncher = activity.registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(), result -> {
					if (result.getResultCode() == Activity.RESULT_OK &&
							result.getData() != null) {
						take(result.getData());
					}
				});

		loadSampleLauncher = activity.registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(), result -> {
					if (result.getResultCode() == Activity.RESULT_OK &&
							result.getData() != null) {
						if (isModified() && !saveShader()) {
							return;
						}
						createShaderFromResource(
								Objects.requireNonNull(result.getData().getStringExtra(
										LoadSampleActivity.NAME)),
								result.getData().getIntExtra(LoadSampleActivity.RESOURCE_ID,
										R.raw.new_shader),
								result.getData().getIntExtra(LoadSampleActivity.THUMBNAIL_ID,
										R.drawable.thumbnail_new_shader),
								result.getData().getFloatExtra(LoadSampleActivity.QUALITY, 1f));
					}
				});

		previewShaderLauncher =
				activity.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
					if (result.getResultCode() != Activity.RESULT_OK) {
						return;
					}
					PreviewActivity.RenderStatus status =
							PreviewActivity.renderStatus;
					if (status.getFps() > 0) {
						shaderViewManagerListener.onFramesPerSecond(
								status.getFps());
					}
					if (status.getInfoLog() != null) {
						shaderViewManagerListener.onInfoLog(status.getInfoLog());
					}
					long shaderId = getSelectedShaderId();
					if (shaderId > 0 &&
							ShaderEditorApp.preferences.doesSaveOnRun()) {
						// The preview takes its thumbnail as it is left,
						// possibly after this result came.
						status.whenThumbnailTaken(png ->
								activity.runOnUiThread(() -> {
									// Also when the text is saved already,
									// for the thumbnail; the user did not
									// ask to save.
									if (png != null &&
											shaderId == getSelectedShaderId()) {
										saveShader(true, false);
									}
								}));
					}
				});
	}

	/** Call listener before a shader or a new text is put in the editor. */
	public void setOnShownListener(@Nullable Runnable listener) {
		shownListener = listener;
	}

	/**
	 * Give text another app shares or opens to listener instead of
	 * opening it in the editor as a new shader.
	 */
	public void setOnSharedListener(@NonNull SharedListener listener) {
		sharedListener = listener;
	}

	/**
	 * Call listener when a text another app opened or shared did not come,
	 * after the screen said why.
	 */
	public void setOnNothingSharedListener(@Nullable Runnable listener) {
		nothingSharedListener = listener;
	}

	/**
	 * Call listener when the shader in the editor is gone and no other
	 * shader of the database comes in its place: where the shaders are
	 * files, after it was deleted, or when one asked for is not there.
	 */
	public void setOnGoneListener(@Nullable Runnable listener) {
		goneListener = listener;
	}

	/** Another item is in the editor now: no shader is selected. */
	public void deselect() {
		cancelAsked();
		selectedShaderId = NO_SHADER;
		title = "";
		isModified = false;
		shaderListManager.setSelectedShaderId(NO_SHADER);
		updatePendingCrashShaderId();
	}

	/** A shader asked for that is not shown yet no longer comes. */
	public void cancelAsked() {
		++asked;
		arrived();
	}

	// What was asked for last is there, or does not come.
	private void arrived() {
		if (awaited) {
			awaited = false;
			editorFragment.setAwaiting(null);
		}
	}

	public long getSelectedShaderId() {
		return selectedShaderId;
	}

	public void destroy() {
		cancelShaderImport();
		executor.shutdownNow();
		handler.removeCallbacksAndMessages(null);
	}

	public void createShaderFromResource(@Nullable String name,
			int sourceId, int thumbId, float quality) {
		if (files) {
			return;
		}
		cancelImportIntoEditor();
		long request = importRequest;
		executor.execute(() -> {
			long newId = dataSource.shader.insertShaderFromResource(
					activity.getApplicationContext(), name, sourceId, thumbId, quality);
			handler.post(() -> {
				if (activity.isFinishing() || activity.isDestroyed()) {
					return;
				}
				if (request == importRequest) {
					selectShader(newId);
				}
				shaderListManager.loadShadersAsync();
			});
		});
	}

	@NonNull
	@Override
	public String getTitle() {
		return title;
	}

	@Nullable
	@Override
	public String getSubtitle() {
		return null;
	}

	@Override
	public float getQuality() {
		return quality;
	}

	@Override
	public void setQuality(float quality) {
		this.quality = quality;
		setModified(true);
	}

	// What the page of Add uniform/texture answered.
	private void take(@NonNull Intent data) {
		String asked = data.getStringExtra(
				AddUniformActivity.STATEMENT);
		String key = data.getStringExtra(
				AddUniformActivity.PROJECT);
		String at = data.getStringExtra(
				AddUniformActivity.FILE);
		String sampler = data.getStringExtra(
				AddUniformActivity.SAMPLER);
		String input = data.getStringExtra(
				AddUniformActivity.INPUT_FOR);
		String library = data.getStringExtra(
				AddUniformActivity.LIBRARY);
		String song = data.getStringExtra(AddUniformActivity.SONG);
		if (song != null) {
			songs.add(data.getStringExtra(AddUniformActivity.SONG_OF), song);
			return;
		}
		String photo = data.getStringExtra(
				AddUniformActivity.PHOTO);
		if (photo != null) {
			onPhoto.accept(key);
		}
		if (data.getBooleanExtra(AddUniformActivity.SOUND, false)) {
			placing.place(at, sounding);
			return;
		}
		if (library != null) {
			placing.place(at, () -> libraries.add(at, library, input));
			return;
		}
		Consumer<String> place = statement -> {
			Runnable add = () -> {
				if (statement != null && input != null) {
					int declared = editorFragment.attachInput(statement,
							input, photo != null);
					// Its name may have followed the picture's.
					AttachInput.At read = photo == null ? null
							: AttachInput.above(String.valueOf(
									editorFragment.getText()), declared - 1);
					if (read != null) {
						sayPhoto(read.line() + 1, statement, read.sampler());
					}
				} else if (statement != null && key != null &&
						statement.startsWith("#pragma se input")) {
					String text = String.valueOf(
							editorFragment.getText());
					var edited = at != null
							? ProjectPath.parse(at)
							: null;
					int line = edited != null &&
							edited.isSuccess()
							? InsertTexture.readAlready(
							statement, text,
							HalfUpdate.place(edited.value()))
							: 0;
					// Read once is enough: it says where.
					if (line > 0) {
						Message.show(activity,
								activity.getString(
										R.string.nav_input_reads_already,
										line));
						return;
					}
					// Named as the text is when it goes in.
					InsertTexture.Lines lines = photo != null &&
							InsertTexture.isFree(text, sampler)
							? new InsertTexture.Lines(statement, sampler)
							: InsertTexture.named(statement, text);
					editorFragment.insertTexture(lines.statement(),
							lines.name());
					if (photo != null) {
						sayPhoto(InsertTexture.readAlready(statement,
								String.valueOf(editorFragment.getText()),
								HalfUpdate.place(edited.value())), statement,
								lines.name());
					}
				} else if (statement != null && sampler != null) {
					editorFragment.insertTexture(statement, sampler);
				} else {
					editorFragment.addUniform(statement);
				}
			};
			placing.place(at, add);
		};
		// A picture of the folder says its sampler, and the
		// text of a statement of the app is made first.
		if (key != null && at != null && asked != null &&
				sampler == null && asked.contains("sampler")) {
			bringing.bring(key, at, asked, text -> {
				if (activity.isDestroyed()) {
					unplaced.setValue(data);
				} else {
					place.accept(text);
				}
			});
		} else {
			place.accept(asked);
		}
	}

	private void sayPhoto(int line, String statement, String sampler) {
		Message.show(activity, activity.getString(R.string.photo_added,
				line, statement.contains("uniform samplerCube ")
						? "samplerCube" : "sampler2D", sampler));
	}

	@Override
	public boolean isModified() {
		return isModified;
	}

	@Override
	public void onTextModified() {
		setModified(true);
	}

	// The title shows whether there are unsaved changes.
	public void setModified(boolean modified) {
		if (isModified != modified) {
			isModified = modified;
			titleListener.run();
		}
		// The EditorFragment's modified state is managed internally by its
		// undo history. It cannot and should not be set from the outside.
		// When a shader is loaded via `selectShader`,
		// `editorFragment.setText()` is called, which clears the history
		// and resets the modified state.
	}

	public void saveState(@NonNull Bundle outState) {
		outState.putLong(SELECTED_SHADER_ID, selectedShaderId);
		outState.putString(SELECTED_SHADER_TITLE, title);
		outState.putFloat(QUALITY, quality);
		outState.putBoolean(MODIFIED, isModified);
		savePendingImport(outState);
	}

	// A file that is still being read is read again after a recreate.
	public void savePendingImport(@NonNull Bundle outState) {
		outState.putParcelable(PENDING_SHADER_URI, pendingShaderUri);
		outState.putParcelable(ASKED_URI, askedUri);
	}

	// The editor restores its text itself, keeping the undo history.
	public void restoreState(@NonNull Bundle savedInstanceState) {
		long id = savedInstanceState.getLong(SELECTED_SHADER_ID, NO_SHADER);
		if (!editorFragment.isTextRestored()) {
			// The text is lost, so is any change.
			selectShader(id);
			restorePendingImport(savedInstanceState);
			return;
		}
		restore(id,
				savedInstanceState.getString(SELECTED_SHADER_TITLE, ""),
				savedInstanceState.getFloat(QUALITY, 1f),
				savedInstanceState.getBoolean(MODIFIED));
		restorePendingImport(savedInstanceState);
	}

	@SuppressWarnings("deprecation")
	public void restorePendingImport(@NonNull Bundle state) {
		Uri uri = state.getParcelable(PENDING_SHADER_URI);
		if (uri != null) {
			handleSendText(new Intent(Intent.ACTION_VIEW, uri));
		}
		// Asked already: only the answer is waited for.
		askedUri = state.getParcelable(ASKED_URI);
	}

	/**
	 * Take the shader with id as the one in the editor again, whose
	 * text the editor restored itself, after the screen was made
	 * again.
	 */
	public void restore(long id, @NonNull String title, float quality,
			boolean modified) {
		selectedShaderId = id;
		this.title = title;
		this.quality = quality;
		String text = editorFragment.getText();
		savedSource = modified ? loadSavedSource(id) : text;
		shaderListManager.setSelectedShaderId(selectedShaderId);
		shaderViewManager.setShader(text, quality);
		setModified(modified);
	}

	public void selectShader(long id) {
		if (isModified() && !saveShader()) {
			return;
		}
		cancelImportIntoEditor();

		PreviewActivity.renderStatus.reset();
		var shader = dataSource.shader.getShader(id);
		if (shader == null && files) {
			// No text without a row stands in for it: it could only
			// be saved as a new row.
			gone();
			return;
		} else if (shader == null) {
			applyShader(
					NO_SHADER,
					activity.getString(R.string.new_shader_template),
					1f,
					activity.getString(R.string.add_shader),
					false);
			return;
		}

		ShaderEditorApp.preferences.setLastOpenedShader(id);
		applyShader(id,
				shader.fragmentShader(),
				shader.quality(),
				getTitle(shader),
				false);
	}

	@Override
	public boolean can(@NonNull Action action) {
		return can(action, selectedShaderId);
	}

	// What is open is what runs.
	@Override
	public boolean offers(@NonNull Action action) {
		return action != Action.RUN_THIS_FILE;
	}

	@Override
	public void save(boolean explicit) {
		saveShader(explicit);
	}

	public boolean saveShader() {
		return saveShader(false);
	}

	public boolean saveShader(boolean force) {
		return saveShader(force, force);
	}

	private boolean saveShader(boolean force, boolean explicit) {
		if (!force && !isModified()) {
			return true;
		}

		String src = editorFragment.getText();
		if (selectedShaderId <= 0 && (src.trim().isEmpty() || files)) {
			return true;
		}

		boolean runInBackground =
				ShaderEditorApp.preferences.doesRunInBackground();
		byte[] thumbnail = runInBackground
				? null
				: PreviewActivity.renderStatus.getThumbnail();
		if (selectedShaderId > 0) {
			dataSource.shader.updateShader(
					selectedShaderId, src, thumbnail, quality);
		} else {
			long newId = dataSource.shader.insertShader(
					src, null, thumbnail, quality);
			if (newId <= 0) {
				Message.show(activity, R.string.storage_not_writeable);
				return false;
			}
			selectedShaderId = newId;
			shaderListManager.setSelectedShaderId(selectedShaderId);
		}

		if (runInBackground) {
			saveThumbnailLater(selectedShaderId);
		}

		savedSource = src;
		updatePendingCrashShaderId();
		setModified(false);
		shaderListManager.loadShadersAsync();
		if (explicit) {
			savedListener.run();
		}
		return true;
	}

	// The preview answers after its next complete frame, possibly when
	// another shader is selected already.
	private void saveThumbnailLater(long shaderId) {
		shaderViewManager.requestThumbnail(png -> {
			if (png == null) {
				return;
			}
			activity.runOnUiThread(() -> {
				dataSource.shader.updateThumbnail(shaderId, png);
				shaderListManager.loadShadersAsync();
			});
		});
	}

	/**
	 * Take the text another app shared or opened with intent, a file
	 * read off the UI thread, to the shared listener once the activity
	 * is resumed, and mark the intent as handled. Return whether such
	 * text comes.
	 */
	public boolean handleSendText(@Nullable Intent intent) {
		if (intent == null || intent.getAction() == null) {
			return false;
		}
		if (!Intent.ACTION_SEND.equals(intent.getAction()) &&
				!Intent.ACTION_VIEW.equals(intent.getAction())) {
			return false;
		}

		Uri uri = intent.getData();
		if (uri == null && Intent.ACTION_SEND.equals(intent.getAction())) {
			uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri.class);
		}

		cancelShaderImport();
		// Up to Android 9 a file:// link is read only with a permission.
		if (uri != null && "file".equals(uri.getScheme()) &&
				Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
				ContextCompat.checkSelfPermission(activity,
						Manifest.permission.READ_EXTERNAL_STORAGE) !=
						PackageManager.PERMISSION_GRANTED) {
			askedUri = uri;
			intent.setAction(null);
			askToRead.launch(Manifest.permission.READ_EXTERNAL_STORAGE);
			return true;
		}
		if (uri != null) {
			pendingShaderUri = uri;
			long request = importRequest;
			Uri sourceUri = uri;
			intent.setAction(null);
			executor.execute(() -> {
				try {
					String source = readShaderSource(sourceUri);
					// A content address often ends in a number only.
					String told = Projects.displayName(
							activity.getContentResolver(), sourceUri);
					String name = told != null
							? told
							: getDisplayName(sourceUri);
					handler.post(() -> deliverImportResult(request, () -> {
						pendingShaderUri = null;
						if (source != null) {
							sharedListener.onShared(new Shared(source, name));
						} else {
							showImportError();
						}
					}));
				} catch (IOException | SecurityException e) {
					handler.post(() -> deliverImportResult(request, () -> {
						pendingShaderUri = null;
						showImportError();
					}));
				}
			});
			return true;
		} else if (Intent.ACTION_SEND.equals(intent.getAction())) {
			// Text shared from another app comes as an extra.
			CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
			if (text != null) {
				if (text.length() > ShaderSourceReader.MAX_SOURCE_LENGTH) {
					showImportError();
					return false;
				}
				intent.setAction(null);
				// Text without a file has no name.
				sharedListener.onShared(new Shared(text.toString(), null));
				return true;
			}
		}
		return false;
	}

	/** Text another app shared or opened, and its name, or null. */
	public record Shared(@NonNull String text, @Nullable String name) {
		// No file holds a byte order mark, so one at the start is dropped.
		public Shared {
			if (!text.isEmpty() && text.charAt(0) == 0xFEFF) {
				text = text.substring(1);
			}
		}
	}

	/** Takes text another app shared or opened. */
	public interface SharedListener {
		void onShared(@NonNull Shared shared);
	}

	private void cancelShaderImport() {
		++importRequest;
		pendingShaderUri = null;
		pendingImportResult = null;
	}

	// A shader chosen for the editor replaces the text read for it.
	private void cancelImportIntoEditor() {
		if (sharedListener == openInEditor) {
			cancelShaderImport();
		}
	}

	public void onAllShadersDeleted() {
		// Empty-list refreshes must not cancel an incoming shader.
		if (pendingShaderUri == null) {
			selectShader(NO_SHADER);
		}
	}

	private void deliverImportResult(long request, @NonNull Runnable result) {
		if (!isCurrentImport(request)) {
			return;
		}
		if (activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
			result.run();
		} else {
			pendingImportResult = () -> deliverImportResult(request, result);
		}
	}

	private boolean isCurrentImport(long request) {
		return request == importRequest &&
				!activity.isFinishing() && !activity.isDestroyed();
	}

	private void openShared(@NonNull Shared shared) {
		if (isModified() && !saveShader()) {
			return;
		}
		PreviewActivity.renderStatus.reset();
		applyShader(NO_SHADER, shared.text(), 1f,
				shared.name() != null ? shared.name() : DEFAULT_TITLE, true);
	}

	private void showImportError() {
		sayNothingShared(R.string.unsuitable_text);
	}

	private void sayNothingShared(@StringRes int why) {
		// Held: what the start says by itself after this, such as what
		// its move did, does not take its place.
		Message.hold(Message.make(activity, activity.getText(why),
				Snackbar.LENGTH_LONG));
		if (nothingSharedListener != null) {
			nothingSharedListener.run();
		}
	}

	@Nullable
	private String readShaderSource(@NonNull Uri uri) throws IOException {
		try (var in = activity.getContentResolver().openInputStream(uri)) {
			if (in == null) {
				return null;
			}
			// A reader keeps characters that span two buffers intact.
			try (var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
				return ShaderSourceReader.read(reader);
			}
		}
	}

	public long duplicateShader(long shaderId) {
		if (files) {
			return NO_SHADER;
		}
		var shader = dataSource.shader.getShader(shaderId);
		if (shader == null) {
			return NO_SHADER;
		}
		var thumbnail = dataSource.shader.getThumbnail(shaderId);
		return dataSource.shader.insertShader(
				shader.fragmentShader(),
				null,
				thumbnail,
				shader.quality());
	}

	// Select a new copy of the shader with this id.
	public void selectCopy(long shaderId) {
		long newId = duplicateShader(shaderId);
		if (newId > 0) {
			selectShader(newId);
			shaderListManager.loadShadersAsync();
		}
	}

	@Override
	public void saveCopy() {
		if (!can(Action.SAVE_COPY)) {
			return;
		}
		if (isModified()) {
			saveShader();
		}
		selectCopy(selectedShaderId);
	}

	public void deleteShader(long shaderId) {
		dataSource.shader.removeShader(shaderId);
		if (shaderId == selectedShaderId) {
			cancelImportIntoEditor();
			selectedShaderId = NO_SHADER;
			setModified(false);
			updatePendingCrashShaderId();
		}
	}

	@Override
	public void delete() {
		if (!can(Action.DELETE)) {
			return;
		}
		deleteShader(selectedShaderId);
		if (!files) {
			selectShader(dataSource.shader.getFirstShaderId());
		} else {
			// What comes next is not another row of the database.
			gone();
		}
		shaderListManager.loadShadersAsync();
	}

	private void gone() {
		deselect();
		if (goneListener != null) {
			goneListener.run();
		}
	}

	// The shader with this id was given this name in the list.
	public void shaderRenamed(long shaderId, @NonNull String name) {
		if (shaderId == selectedShaderId) {
			title = name;
			titleListener.run();
		}
	}

	@Override
	public void share() {
		navigationManager.shareShader(editorFragment.getText(), null);
	}

	@Override
	public boolean isWallpaper() {
		return ShaderEditorApp.preferences.getWallpaperShader() ==
				selectedShaderId;
	}

	@Override
	public void setAsWallpaper() {
		if (!can(Action.WALLPAPER)) {
			return;
		}
		if (isModified()) {
			saveShader();
		}
		ShaderEditorApp.preferences.setWallpaperShader(0); // Force change
		ShaderEditorApp.preferences.setWallpaperShader(selectedShaderId);
	}

	private void applyShader(long shaderId,
			@NonNull String text,
			float quality,
			@NonNull String toolbarTitle,
			boolean unsaved) {
		int ask = ++asked;
		Document document = new Document(Text.of(text));
		// The shader before stays selected as long as the editor shows it.
		awaited = true;
		// Its text is here: only its pages are made.
		editorFragment.setAwaiting(() -> {
		});
		editorFragment.prepare(document, GlslSyntax.INSTANCE, null, -1, () -> {
			if (ask == asked) {
				arrived();
			}
			if (ask == asked && !activity.isDestroyed() &&
					(!isModified() || saveShader())) {
				showShader(shaderId, document, quality, toolbarTitle,
						unsaved);
			}
		});
	}

	private void showShader(long shaderId, @NonNull Document text,
			float quality, @NonNull String toolbarTitle, boolean unsaved) {
		if (shownListener != null) {
			shownListener.run();
		}
		// What was told of another shader is not told of this one.
		if (shaderId != selectedShaderId) {
			viewListener.onOtherShader();
		}
		selectedShaderId = shaderId;
		this.quality = quality;
		shaderViewManager.forgetWaiting();
		editorFragment.setText(text);
		title = toolbarTitle;
		titleListener.run();
		shaderListManager.setSelectedShaderId(selectedShaderId);
		// The editor converts a text in ShaderToy's form as it shows it.
		savedSource = editorFragment.getText();
		shaderViewManager.setShader(savedSource, quality);
		setModified(unsaved);
	}

	// Only a shader stored in the database can be copied, deleted or be
	// the wallpaper.
	static boolean can(@NonNull Action action, long shaderId) {
		return switch (action) {
			case SAVE, SHARE -> true;
			case SAVE_COPY, DELETE, WALLPAPER -> shaderId > 0;
			case RUN_THIS_FILE -> false;
		};
	}

	@NonNull
	static String getTitle(@NonNull DataRecords.Shader shader) {
		String title = shader.getTitle();
		if (title == null || title.trim().isEmpty()) {
			return "Shader " + shader.id();
		}
		return title;
	}

	// The last part of the address of a shared file, without what comes
	// before its last slash or colon.
	@NonNull
	private static String getDisplayName(@Nullable Uri uri) {
		String name = uri != null ? uri.getLastPathSegment() : null;
		if (name == null) {
			return DEFAULT_TITLE;
		}
		int slash = name.lastIndexOf('/');
		if (slash >= 0 && slash + 1 < name.length()) {
			name = name.substring(slash + 1);
		}
		int colon = name.lastIndexOf(':');
		if (colon >= 0 && colon + 1 < name.length()) {
			name = name.substring(colon + 1);
		}
		name = name.trim();
		return name.isEmpty() ? DEFAULT_TITLE : name;
	}

	/**
	 * Between onResume and onPause of the activity. onPause clears the
	 * marker, and a shader set in the background never settles, so it
	 * must not be marked then; onResume marks it again.
	 */
	public void setResumed(boolean resumed) {
		this.resumed = resumed;
	}

	/**
	 * Before the engine is given source, so the marker is written
	 * before that source can crash the app.
	 */
	public void markShaderLoading(@Nullable String source) {
		ShaderEditorApp.preferences.setPendingCrashShaderId(
				getPendingCrashShaderId(resumed && ShaderEditorApp.preferences
								.doesRunInBackground(),
						selectedShaderId, source, savedSource));
	}

	private void updatePendingCrashShaderId() {
		markShaderLoading(shaderViewManager.hasShaderSettled()
				? null
				: shaderViewManager.getShaderSource());
	}

	// Recovery comments out the saved source, so mark the shader only
	// while that is what runs.
	static long getPendingCrashShaderId(boolean runs, long shaderId,
			@Nullable String source, @Nullable String savedSource) {
		return runs && shaderId > 0 && source != null &&
				source.equals(savedSource)
				? shaderId
				: 0;
	}

	@Nullable
	private String loadSavedSource(long shaderId) {
		var shader = shaderId > 0
				? dataSource.shader.getShader(shaderId)
				: null;
		return shader != null ? shader.fragmentShader() : null;
	}
}
