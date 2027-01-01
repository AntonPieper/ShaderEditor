package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.managers.ImageFaces;
import de.markusfisch.android.shadereditor.adapter.TextureAdapter;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.dao.TextureDao;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.ShaderInputs;
import de.markusfisch.android.shadereditor.navigation.Finding;
import de.markusfisch.android.shadereditor.project.AppTextures;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The textures of the app and, for a file of a folder, the pictures of
 * the folder before them, the nearest first. A picture is
 * wanted from {@link ImageFaces} as its row binds.
 */
public class UniformSampler2dPageFragment extends AddUniformPageFragment {
	protected String searchQuery;
	private String typed;
	private final List<ProjectPath> found = new ArrayList<>();
	private final List<ProjectPath> listed = new ArrayList<>();
	private FolderInputs folder;
	private ImageFaces faces;

	private int loadGeneration;
	private int settleGeneration;
	// The textures of the app as loaded, and whether the walk of the
	// folder is over: the rows of the app are shown once both are known,
	// so that none shows and goes.
	private List<DataRecords.TextureInfo> loaded;
	private boolean walked;
	private ListView listView;
	private TextureAdapter texturesAdapter;
	private View progressBar;
	private TextView noTexturesMessage;
	private String samplerType = AbstractSamplerPropertiesFragment.SAMPLER_2D;

	@Override
	public View onCreateView(
			@NonNull LayoutInflater inflater,
			ViewGroup container,
			Bundle state) {
		View view = inflater.inflate(
				R.layout.fragment_uniform_sampler_2d_page,
				container,
				false);

		View fab = view.findViewById(R.id.add_texture);
		fab.setOnClickListener(v -> addTexture());
		// A file of a folder takes a photo as it is, seen first.
		boolean whole = FolderInputs.of(requireActivity().getIntent());
		fab.setVisibility(listsApp() && !whole ? View.VISIBLE : View.GONE);
		View phone = view.findViewById(R.id.from_phone);
		phone.setOnClickListener(this::addPhoto);
		phone.setVisibility(listsApp() && whole ? View.VISIBLE : View.GONE);

		progressBar = view.findViewById(R.id.progress_bar);
		noTexturesMessage = view.findViewById(R.id.no_textures_message);

		listView = view.findViewById(R.id.textures);
		layoutOnAttach(listView);
		texturesAdapter = new TextureAdapter(requireActivity());
		listView.setAdapter(texturesAdapter);
		initListView(view);
		if (listsFolder() && FolderInputs.of(
				requireActivity().getIntent())) {
			openFolder();
		}

		return view;
	}

	@Override
	public void onResume() {
		super.onResume();
		if (texturesAdapter.getCount() == 0) {
			progressBar.setVisibility(View.VISIBLE);
			noTexturesMessage.setVisibility(View.GONE);
		}
		loadTexturesAsync(getActivity());
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		if (folder != null) {
			folder.close();
			folder = null;
		}
		if (faces != null) {
			faces.destroy();
			faces = null;
		}
		found.clear();
		listed.clear();
		loaded = null;
		walked = false;
		if (texturesAdapter != null) {
			texturesAdapter.setData(null);
			texturesAdapter = null;
		}
		listView = null;
		progressBar = null;
		noTexturesMessage = null;
	}

	// Whether the page is for a sampler that has no input yet.
	private boolean attaching() {
		return requireActivity().getIntent().hasExtra(
				AddUniformActivity.INPUT_FOR);
	}

	// The textures of the app are for a shader of the database, and for a
	// file of a folder that takes a copy; to give an input only the ones
	// of the sampler's own type.
	private boolean listsApp() {
		Intent intent = requireActivity().getIntent();
		return !FolderInputs.of(intent) ||
				intent.getBooleanExtra(AddUniformActivity.COPIES, false) &&
				(!attaching() || samplerType.equals(intent.getStringExtra(
						AddUniformActivity.INPUT_TYPE)));
	}

	/** Whether the pictures of the folder are listed: not for cubes. */
	protected boolean listsFolder() {
		return true;
	}

	// The pictures of the folder, the nearest first, as rows before the
	// textures.
	private void openFolder() {
		folder = new FolderInputs(requireContext(),
				requireActivity().getIntent());
		FolderInputs inputs = folder;
		faces = new ImageFaces(requireContext(), inputs.sessions());
		texturesAdapter.setFolder(new TextureAdapter.Folder() {
			@Override
			public int count() {
				return listed.size();
			}

			@Override
			public TextureAdapter.Picture picture(int index) {
				return row(listed.get(index), inputs);
			}
		});
		// A row that goes wants its face no more.
		listView.setRecyclerListener(view -> {
			String id = texturesAdapter.pictureOf(view);
			if (id != null) {
				faces.unwant(id);
			}
		});
		TextureDao dao = Database.getInstance(requireContext())
				.getDataSource().texture;
		inputs.open(items -> AppTextures.withoutCubes(dao,
						ShaderInputs.picturesAmong(items),
						inputs.project().files()),
				new FolderInputs.Listener() {
					@Override
					public void onFound(@NonNull List<ProjectPath> files) {
						found.addAll(files);
						filter();
					}

					@Override
					public void onNone(@NonNull String why) {
						// The textures of the app are there to choose.
						walked = true;
						settle();
					}
				});
	}

	// Named as the code will say it; its face is wanted where it shows.
	@NonNull
	private TextureAdapter.Picture row(@NonNull ProjectPath path,
			@NonNull FolderInputs inputs) {
		String id = path.toString();
		ImageFaces.Small face = faces.get(id);
		if (face == null && inputs.project() != null) {
			faces.want(id, inputs.project(), path, () -> changed(path));
		}
		boolean read = inputs.already().contains(path);
		return new TextureAdapter.Picture(id, InsertTexture.relative(
				inputs.edited().toString(), id), face,
				read ? getString(R.string.inputs_reads_already,
						inputs.edited().getFileName()) : null);
	}

	// Its face came: only its own row is bound again.
	private void changed(@NonNull ProjectPath path) {
		if (listView == null) {
			return;
		}
		int at = listed.indexOf(path);
		View row = listView.getChildAt(at - listView.getFirstVisiblePosition());
		if (at > -1 && row != null) {
			texturesAdapter.getView(at, row, listView);
		}
	}

	// The pictures whose path holds what is searched.
	private void filter() {
		listed.clear();
		FolderInputs inputs = folder;
		for (ProjectPath path : found) {
			if (searchQuery == null || Finding.at(InsertTexture.relative(
					inputs.edited().toString(), path.toString()),
					searchQuery) > -1) {
				listed.add(path);
			}
		}
		texturesAdapter.notifyDataSetChanged();
	}

	// The two lines, as Add to shader adds them.
	private void insert(@NonNull ProjectPath path) {
		FolderInputs inputs = folder;
		if (inputs.already().contains(path)) {
			return;
		}
		InsertTexture.Lines any = InsertTexture.of(inputs.text(),
				inputs.edited().toString(), path.toString());
		if (requireActivity() instanceof AddUniformActivity activity) {
			ProjectFiles files = inputs.project().files();
			ExecutorService reader = inputs.reader();
			reader.execute(() -> {
				InsertTexture.Lines lines = any.reading(
						files.head(path, ImageFaces.HEAD));
				inputs.post(reader, () -> {
					// Else it was tapped twice.
					if (!activity.isFinishing()) {
						activity.answer(new Intent().putExtra(
								AddUniformActivity.STATEMENT,
								lines.statement()).putExtra(
								AddUniformActivity.SAMPLER, lines.name()));
						activity.finish();
					}
				});
			});
		}
	}

	public void setSamplerType(String type) {
		samplerType = type;
	}

	protected void addPhoto(@NonNull View button) {
		if (getActivity() instanceof AddUniformActivity activity) {
			activity.startPickPhoto(false);
		}
	}

	protected void addTexture() {
		Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
		intent.setType("image/*");
		if (getActivity() instanceof AddUniformActivity activity) {
			activity.startPickImage();
		}
	}

	private void showTexture(long id) {
		if ((getActivity() instanceof AddUniformActivity activity)) {
			activity.startPickTexture(id, samplerType);
		}
	}

	private void loadTexturesAsync(final Context context) {
		if (context == null) {
			return;
		}
		if (!listsApp()) {
			updateAdapter(List.of());
			return;
		}
		Handler handler = new Handler(Looper.getMainLooper());
		View loadingView = getView();
		int generation = ++loadGeneration;
		loaded = null;
		++settleGeneration;
		String query = searchQuery;
		ExecutorService executor = Executors.newSingleThreadExecutor();
		try {
			executor.execute(() -> {
				DataSource dataSource = Database.getInstance(context).getDataSource();
				// Call the new overridable method to get the textures.
				final List<DataRecords.TextureInfo> textures = getTextures(dataSource,
						query);

				handler.post(() -> {
					if (isAdded() && getView() == loadingView &&
							loadingView != null && generation == loadGeneration) {
						loaded = textures;
						settle();
					}
				});
			});
		} finally {
			executor.shutdown();
		}
	}

	// Shows the textures of the app but those whose copy the folder
	// lists above; the copies are told apart off the main thread.
	private void settle() {
		List<DataRecords.TextureInfo> textures = loaded;
		FolderInputs inputs = folder;
		if (textures == null || listView == null ||
				inputs != null && !walked) {
			return;
		}
		if (inputs == null || inputs.project() == null || found.isEmpty() ||
				textures.isEmpty()) {
			updateAdapter(textures);
			return;
		}
		int generation = ++settleGeneration;
		List<ProjectPath> pictures = new ArrayList<>(found);
		DataSource dataSource = Database.getInstance(requireContext())
				.getDataSource();
		ProjectFiles files = inputs.project().files();
		Library library = inputs.library();
		ExecutorService reader = inputs.reader();
		reader.execute(() -> {
			List<DataRecords.TextureInfo> left = AppTextures.uncopied(
					textures, pictures, files,
					library != null ? library.note() : null,
					dataSource.texture::getTextureData);
			inputs.post(reader, () -> {
				if (generation == settleGeneration && listView != null) {
					updateAdapter(left);
				}
			});
		});
	}

	/**
	 * This method can be overridden by subclasses to load different
	 * types of textures (e.g., samplerCube).
	 */
	protected List<DataRecords.TextureInfo> getTextures(DataSource dataSource, String query) {
		return dataSource.texture.getTextures(query);
	}

	private void updateAdapter(List<DataRecords.TextureInfo> textures) {
		progressBar.setVisibility(View.GONE);
		if (typed != null && !typed.isEmpty()) {
			noTexturesMessage.setText(getString(R.string.search_none, typed));
		} else {
			noTexturesMessage.setText(R.string.no_textures);
		}
		noTexturesMessage.setVisibility(textures.isEmpty()
				? View.VISIBLE
				: View.GONE);
		if (texturesAdapter != null) {
			texturesAdapter.setData(textures);
		}
	}

	private void initListView(@NonNull View view) {
		listView.setEmptyView(view.findViewById(R.id.no_textures));
		listView.setOnItemClickListener((parent, view1, position, id) -> {
			if (position < texturesAdapter.pictures()) {
				insert(listed.get(position));
			} else if (FolderInputs.of(requireActivity().getIntent()) &&
					requireActivity() instanceof AddUniformActivity activity) {
				// A file of a folder: the defaults of the parameters
				// screen stand in the line, where they can be changed.
				AddUniformActivity.setAddUniformResult(activity,
						"uniform " + samplerType + " " +
								texturesAdapter.getItem(position).name() + ";");
				activity.finish();
			} else {
				showTexture(id);
			}
		});
		// The whole picture, to rename or remove it, or to set the
		// parameters first, for a file of a folder.
		listView.setOnItemLongClickListener((parent, row, position, id) -> {
			if (position < texturesAdapter.pictures() ||
					!FolderInputs.of(requireActivity().getIntent())) {
				return false;
			}
			showTexture(id);
			return true;
		});
	}

	protected void onSearch(@Nullable String query) {
		typed = query;
		searchQuery = query == null
				? null
				: query.toLowerCase(Locale.getDefault());
		if (folder != null) {
			filter();
		}

		progressBar.setVisibility(View.VISIBLE);
		noTexturesMessage.setVisibility(View.GONE);
		loadTexturesAsync(getActivity());
	}
}
