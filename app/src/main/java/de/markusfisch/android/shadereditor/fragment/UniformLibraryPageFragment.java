package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.ViewModelProvider;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.managers.CommunityHold;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.project.IncludedNames;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.Projects;

/**
 * The libraries that can be added, each with what its comment says: one's
 * own, those of the app, and those of Community that the list on the phone
 * has. The site is asked for that list on a tap only.
 */
public class UniformLibraryPageFragment extends AddUniformPageFragment {
	// The row that asks Community; no library has such a name.
	private static final String LOOK = "?";

	// answer: what a tap on it chooses, null for a heading.
	private record Row(@Nullable String answer, @NonNull String title,
			@Nullable String line, int icon) {
		boolean has(@NonNull String query) {
			return title.toLowerCase(Locale.getDefault()).contains(query) ||
					line != null && line.toLowerCase(Locale.getDefault())
							.contains(query);
		}
	}

	private final List<Row> bundled = new ArrayList<>();
	private final List<Row> rows = new ArrayList<>();
	private final BaseAdapter adapter = new Rows();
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
		for (String name : bundled(context)) {
			bundled.add(new Row(name, name, comment(context, name),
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
						R.drawable.ic_package));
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

	private void section(int heading, @NonNull List<Row> all) {
		boolean first = true;
		for (Row row : all) {
			if (query != null && !row.has(query.toLowerCase(
					Locale.getDefault()))) {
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
				view = inflate(R.layout.row_preset, parent);
			}
			TextView title = view.findViewById(R.id.name);
			title.setText(row.title());
			title.setCompoundDrawablesRelativeWithIntrinsicBounds(row.icon(),
					0, 0, 0);
			title.setCompoundDrawablePadding(getResources()
					.getDimensionPixelSize(R.dimen.se_margin_screen));
			TextView rationale = view.findViewById(R.id.rationale);
			rationale.setText(row.line());
			rationale.setVisibility(row.line() == null ? View.GONE
					: View.VISIBLE);
			// Under the name, not under the sign before it.
			Drawable sign = title.getCompoundDrawablesRelative()[0];
			rationale.setPaddingRelative(sign == null ? 0
					: sign.getIntrinsicWidth() +
					title.getCompoundDrawablePadding(), 0, 0, 0);
			return view;
		}

		@NonNull
		private View inflate(@LayoutRes int layout,
				@NonNull ViewGroup parent) {
			return LayoutInflater.from(parent.getContext()).inflate(layout,
					parent, false);
		}
	}

	// Those the app brings, which a release build has none of: a few.
	@NonNull
	private static String[] bundled(@NonNull Context context) {
		try {
			String[] names = context.getAssets().list(LibraryAdding.BUNDLED);
			return names != null ? names : new String[0];
		} catch (IOException e) {
			return new String[0];
		}
	}

	@Nullable
	private static String comment(@NonNull Context context,
			@NonNull String name) {
		try (BufferedReader in = new BufferedReader(new InputStreamReader(
				context.getAssets().open(LibraryAdding.BUNDLED + "/" + name +
						"/" + name + ".glsl"), StandardCharsets.UTF_8))) {
			List<String> lines = new ArrayList<>();
			// The head of the file is enough.
			for (String line; lines.size() < 20 &&
					(line = in.readLine()) != null; ) {
				lines.add(line);
			}
			// The list says one sentence, the library's sheet all of it.
			String comment = IncludedNames.comment(lines);
			return comment != null ? WordDocs.sentence(comment) : null;
		} catch (IOException e) {
			return null;
		}
	}
}
