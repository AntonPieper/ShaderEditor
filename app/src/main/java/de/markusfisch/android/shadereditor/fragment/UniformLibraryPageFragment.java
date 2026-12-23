package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.project.IncludedNames;
import de.markusfisch.android.shadereditor.project.LibraryAdding;

/** The libraries that can be added, each with what its comment says. */
public class UniformLibraryPageFragment extends AddUniformPageFragment {
	private ArrayAdapter<String> adapter;
	private TextView none;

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

	@Override
	public View onCreateView(
			@NonNull LayoutInflater inflater,
			ViewGroup container,
			Bundle state) {
		View view = inflater.inflate(R.layout.fragment_uniform_preset_page,
				container, false);
		Context context = view.getContext();
		none = view.findViewById(R.id.no_uniforms);
		// The first row is the folder of one's own, "" as its name.
		List<String> names = new ArrayList<>(List.of(""));
		names.addAll(List.of(bundled(context)));
		adapter = new ArrayAdapter<String>(context, 0, names) {
			@NonNull
			@Override
			public View getView(int position, @Nullable View row,
					@NonNull ViewGroup parent) {
				if (row == null) {
					row = inflater.inflate(R.layout.row_preset, parent, false);
				}
				String name = getItem(position);
				TextView title = row.findViewById(R.id.name);
				boolean own = name.isEmpty();
				title.setText(own ? context.getString(R.string.library_mine)
						: name);
				title.setCompoundDrawablesRelativeWithIntrinsicBounds(
						own ? R.drawable.ic_folder_open : R.drawable.ic_package,
						0, 0, 0);
				title.setCompoundDrawablePadding(context.getResources()
						.getDimensionPixelSize(R.dimen.se_margin_screen));
				TextView rationale = row.findViewById(R.id.rationale);
				rationale.setText(own ? null : comment(context, name));
				rationale.setVisibility(own ? View.GONE : View.VISIBLE);
				return row;
			}
		};
		ListView list = view.findViewById(R.id.uniforms);
		layoutOnAttach(list);
		list.setAdapter(adapter);
		list.setOnItemClickListener((parent, row, position, id) -> {
			AddUniformActivity activity =
					(AddUniformActivity) requireActivity();
			activity.answer(new Intent().putExtra(AddUniformActivity.LIBRARY,
					adapter.getItem(position)));
			activity.finish();
		});
		return view;
	}

	@Override
	protected void onSearch(@Nullable String query) {
		adapter.getFilter().filter(query, count -> {
			boolean nothing = count == 0 && query != null &&
					!query.isEmpty();
			if (nothing) {
				none.setText(none.getContext().getString(
						R.string.search_none, query));
			}
			none.setVisibility(nothing ? View.VISIBLE : View.GONE);
		});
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
