package de.markusfisch.android.shadereditor.widget;

import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SearchView;

import java.util.Objects;

import de.markusfisch.android.shadereditor.R;

public class SearchMenu {
	public interface OnSearchListener {
		void filter(@Nullable String value);
	}

	// With a query the field is open and holds it, without the keyboard.
	public static void addSearchMenu(@NonNull Menu menu,
			@NonNull MenuInflater inflater,
			@Nullable String query,
			@NonNull OnSearchListener onSearchListener) {
		inflater.inflate(R.menu.search, menu);
		MenuItem item = menu.findItem(R.id.search);
		SearchView searchView =
				(SearchView) Objects.requireNonNull(item.getActionView());
		if (query != null && !query.isEmpty()) {
			item.expandActionView();
			searchView.setQuery(query, false);
			searchView.clearFocus();
		}
		searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
			@Override
			public boolean onQueryTextChange(String newText) {
				onSearchListener.filter(newText);
				return false;
			}

			@Override
			public boolean onQueryTextSubmit(String query) {
				onSearchListener.filter(query);
				// Not handled here: the field takes the keyboard down.
				return false;
			}
		});
		searchView.setOnCloseListener(() -> {
			onSearchListener.filter(null);
			return false;
		});
	}
}
