package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.ViewModelProvider;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.managers.CommunityHold;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.navigation.Readme;
import de.markusfisch.android.shadereditor.project.AssetProjectFiles;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.LibraryDemo;

/**
 * The libraries that can be added: one's own, those of the app with the
 * lines of their READMEs, and those of Community that the list on the phone
 * has. The site is asked for that list on a tap only.
 */
public class UniformLibraryPageFragment extends AddUniformPageFragment {
	// The row that asks Community; no library has such a name.
	private static final String LOOK = "?";

	// answer: what a tap on it chooses, null for a heading. square: the
	// address of its picture, or null.
	private record Row(@Nullable String answer, @NonNull String title,
			@Nullable String line, int icon, @Nullable String square) {
		Row(@Nullable String answer, @NonNull String title,
				@Nullable String line, int icon) {
			this(answer, title, line, icon, null);
		}

		// english: searched beside the line, or null.
		boolean has(@NonNull String query, @Nullable String english) {
			return holds(title, query) || holds(line, query) ||
					holds(english, query);
		}

		private static boolean holds(@Nullable String text,
				@NonNull String query) {
			return text != null && text.toLowerCase(Locale.getDefault())
					.contains(query);
		}
	}

	private final List<Row> bundled = new ArrayList<>();
	// The English lines of the app's libraries, by name.
	private Map<String, String> english = Map.of();
	private final List<Row> rows = new ArrayList<>();
	private final BaseAdapter adapter = new Rows();
	// The pictures there are: of the app's libraries by name, of those of
	// Community by address, null for one that is asked for.
	private final Map<String, Bitmap> pictures = new HashMap<>();
	private final Handler main = new Handler(Looper.getMainLooper());
	private final List<Site.Request> loading = new ArrayList<>();
	@Nullable
	private ExecutorService loader;
	private TextView none;
	@Nullable
	private String query;
	// Null where nothing may be loaded, as in a release.
	@Nullable
	private Catalog catalog;
	// Whether the site was being asked when this was listed last.
	private boolean asking;

	@Override
	public View onCreateView(
			@NonNull LayoutInflater inflater,
			ViewGroup container,
			Bundle state) {
		View view = inflater.inflate(R.layout.fragment_uniform_preset_page,
				container, false);
		Context context = view.getContext();
		none = view.findViewById(R.id.no_uniforms);
		bundled.clear();
		// No README is in Locale.ROOT: the one without a language.
		english = bundled(context, Locale.ROOT);
		for (Map.Entry<String, String> library : bundled(context,
				Locale.getDefault()).entrySet()) {
			String name = library.getKey();
			pictures.put(name, LibraryDemo.picture(context.getAssets(), name));
			bundled.add(new Row(name, name, library.getValue(),
					R.drawable.ic_package));
		}
		if (CommunityHold.isOffered(context)) {
			catalog = new ViewModelProvider(requireActivity())
					.get(CommunityHold.class)
					.catalog(context.getApplicationContext(),
							new Projects(context));
			asking = catalog.isAsking();
			catalog.setListener(this::changed);
			// Reads what is on the phone.
			catalog.read(this::list);
		}
		list();
		ListView list = view.findViewById(R.id.uniforms);
		layoutOnAttach(list);
		list.setAdapter(adapter);
		list.setOnItemClickListener((parent, row, position, id) -> {
			String answer = rows.get(position).answer();
			if (LOOK.equals(answer)) {
				if (!catalog.isAsking()) {
					catalog.reload((fresh, updates) -> {
					});
				}
				return;
			}
			AddUniformActivity activity =
					(AddUniformActivity) requireActivity();
			activity.answer(new Intent().putExtra(AddUniformActivity.LIBRARY,
					answer));
			activity.finish();
		});
		return view;
	}

	@Override
	protected void onSearch(@Nullable String query) {
		this.query = query != null && !query.isEmpty() ? query : null;
		list();
	}

	@Override
	public void onDestroyView() {
		none = null;
		if (catalog != null) {
			catalog.setListener(null);
		}
		for (Site.Request request : loading) {
			request.cancel();
		}
		loading.clear();
		pictures.clear();
		if (loader != null) {
			loader.shutdown();
			loader = null;
		}
		super.onDestroyView();
	}

	private void changed() {
		if (none == null || !isAdded()) {
			return;
		}
		list();
		if (asking != catalog.isAsking()) {
			asking = catalog.isAsking();
			String answer = answer(catalog);
			requireView().announceForAccessibility(answer != null ? answer
					: getString(R.string.library_community));
		}
	}

	// What asking came to, until it is asked again; null for a list.
	@Nullable
	private String answer(@NonNull Catalog catalog) {
		Site.Failure failure = catalog.failure();
		if (catalog.isAsking()) {
			return getString(R.string.nav_others_loading);
		} else if (failure == null) {
			return catalog.isAnswered() && catalog.libraries().isEmpty()
					? getString(R.string.library_community_none) : null;
		}
		return failure.why() == Site.Failure.Why.OFFLINE
				? getString(R.string.nav_no_connection)
				: getString(failure.needsNewerApp()
						? R.string.library_newer_app
						: R.string.nav_other_failed,
						getString(R.string.nav_community));
	}

	private void list() {
		if (none == null || !isAdded()) {
			return;
		}
		rows.clear();
		if (query == null) {
			// The folder of one's own, "" as its name.
			rows.add(new Row("", getString(R.string.library_mine), null,
					R.drawable.ic_folder_open));
		}
		section(R.string.library_official, bundled);
		if (catalog != null) {
			List<Row> published = new ArrayList<>();
			for (Index.ListedLibrary library : catalog.libraries()) {
				published.add(new Row(library.id(), library.name(),
						library.line().isEmpty()
								? getString(R.string.nav_by, library.author())
								: getString(R.string.library_by,
										library.author(), library.line()),
						R.drawable.ic_package, library.square()));
			}
			section(R.string.library_community, published);
		}
		boolean nothing = rows.isEmpty();
		if (nothing) {
			none.setText(getString(R.string.search_none, query));
		}
		none.setVisibility(nothing ? View.VISIBLE : View.GONE);
		if (catalog != null && query == null) {
			rows.add(new Row(LOOK, getString(R.string.library_community_look),
					answer(catalog), R.drawable.ic_search));
		}
		adapter.notifyDataSetChanged();
	}

	// Asks for a picture of Community once; a row without it has its sign.
	private void want(@NonNull String url) {
		if (catalog == null || pictures.containsKey(url)) {
			return;
		}
		pictures.put(url, null);
		if (loader == null) {
			loader = Executors.newSingleThreadExecutor();
		}
		loading.add(catalog.site().on(loader).get(URI.create(url),
				Site.Kind.PICTURE, (got, failure) -> {
			Bitmap bitmap = got == null ? null : BitmapFactory
					.decodeByteArray(got.bytes(), 0, got.bytes().length);
			main.post(() -> {
				if (bitmap != null && none != null) {
					pictures.put(url, bitmap);
					adapter.notifyDataSetChanged();
				}
			});
		}));
	}

	private void section(int heading, @NonNull List<Row> all) {
		boolean first = true;
		for (Row row : all) {
			if (query != null && !row.has(query.toLowerCase(
					Locale.getDefault()), english.get(row.answer()))) {
				continue;
			}
			if (first) {
				rows.add(new Row(null, getString(heading), null, 0));
				first = false;
			}
			rows.add(row);
		}
	}

	private final class Rows extends BaseAdapter {
		@Override
		public int getCount() {
			return rows.size();
		}

		@Override
		public Row getItem(int position) {
			return rows.get(position);
		}

		@Override
		public long getItemId(int position) {
			return position;
		}

		@Override
		public int getViewTypeCount() {
			return 2;
		}

		@Override
		public int getItemViewType(int position) {
			return isEnabled(position) ? 0 : 1;
		}

		@Override
		public boolean areAllItemsEnabled() {
			return false;
		}

		@Override
		public boolean isEnabled(int position) {
			return rows.get(position).answer() != null;
		}

		@NonNull
		@Override
		public View getView(int position, @Nullable View view,
				@NonNull ViewGroup parent) {
			Row row = rows.get(position);
			if (row.answer() == null) {
				TextView heading = (TextView) (view != null ? view
						: inflate(R.layout.row_library_heading, parent));
				heading.setText(row.title());
				ViewCompat.setAccessibilityHeading(heading, true);
				return heading;
			}
			if (view == null) {
				view = inflate(R.layout.row_library_pick, parent);
			}
			((TextView) view.findViewById(R.id.name)).setText(row.title());
			ImageView picture = view.findViewById(R.id.picture);
			if (row.square() != null) {
				want(row.square());
			}
			Bitmap bitmap = pictures.get(row.square() != null
					? row.square() : row.answer());
			if (bitmap != null) {
				picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
				picture.setImageBitmap(bitmap);
			} else {
				picture.setScaleType(ImageView.ScaleType.CENTER);
				picture.setImageResource(row.icon());
			}
			TextView rationale = view.findViewById(R.id.rationale);
			rationale.setText(row.line());
			rationale.setVisibility(row.line() == null ? View.GONE
					: View.VISIBLE);
			return view;
		}

		@NonNull
		private View inflate(@LayoutRes int layout,
				@NonNull ViewGroup parent) {
			return LayoutInflater.from(parent.getContext()).inflate(layout,
					parent, false);
		}
	}

	// Those the app brings, which a release build has none of, by name,
	// with the line its README says of each for reader.
	@NonNull
	static Map<String, String> bundled(@NonNull Context context,
			@NonNull Locale reader) {
		AssetProjectFiles files = AssetProjectFiles.of(context.getAssets(),
				LibraryAdding.BUNDLED);
		// The READMEs lie beside the libraries' folders.
		Set<String> folders = new LinkedHashSet<>();
		Set<String> beside = new HashSet<>();
		if (files.list(null) instanceof ProjectStore.Entries entries) {
			for (ProjectStore.Entry entry : entries.entries()) {
				(entry.folder() ? folders : beside).add(entry.name());
			}
		}
		Map<String, String> bundled = new LinkedHashMap<>();
		for (String folder : folders) {
			bundled.put(folder, null);
		}
		Readme.Page page = Readme.page(Readme.of(beside, reader), folders,
				name -> files.head(ProjectPath.of(name), Readme.HEAD));
		if (page != null) {
			for (Readme.Linked linked : page.linked()) {
				bundled.put(linked.name(), linked.line());
			}
		}
		return bundled;
	}

	/**
	 * What the sheet of the library name of the app says for comment, its
	 * first: the list's line for reader, then what the comment says after
	 * its first sentence.
	 */
	@Nullable
	public static String said(@NonNull Context context, @NonNull String name,
			@Nullable String comment, @NonNull Locale reader) {
		String line = bundled(context, reader).get(name);
		if (line == null) {
			return comment;
		}
		return comment == null ? line
				: line + comment.substring(
						WordDocs.sentence(comment).length());
	}
}
