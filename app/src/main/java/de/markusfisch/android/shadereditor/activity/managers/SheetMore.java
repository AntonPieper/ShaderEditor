package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Space;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.widget.FileNameView;

/**
 * Headings with their tiles, one below the other: Last opened, and what
 * the open sheet scrolls on to. A picture that is not on the phone is asked for when
 * somebody scrolled its tile into view, as Explore does. Main thread.
 */
final class SheetMore {
	/** A shader to open, with its picture. */
	interface Tile {
		@NonNull
		String name();

		/** Who made it, null where the heading says it. */
		@Nullable
		String by();

		@Nullable
		Bitmap picture();

		/**
		 * Load the picture; ready is called when there is one.
		 *
		 * @param stored whether only the phone is asked
		 */
		void want(@NonNull Runnable ready, boolean stored);

		void unwant();

		void open();
	}

	/**
	 * A heading and its tiles; all leads to where the app shows all of
	 * them. large: in columns, not in one row.
	 */
	record Section(@NonNull String heading, boolean large,
			@NonNull List<Tile> tiles, @NonNull Runnable all) {
	}

	// The narrowest a large tile gets where there is room for more.
	private static final int COLUMN = 132;

	private final ViewGroup place;
	private final Runnable close;
	private final LayoutInflater inflater;
	// The tiles still without their picture, each with its view.
	private final List<Waiting> waiting = new ArrayList<>();

	private static final class Waiting {
		private final Tile tile;
		private final View view;
		private boolean asked;

		private Waiting(@NonNull Tile tile, @NonNull View view) {
			this.tile = tile;
			this.view = view;
		}
	}

	SheetMore(@NonNull ViewGroup place, @NonNull Runnable close) {
		this.place = place;
		this.close = close;
		inflater = LayoutInflater.from(place.getContext());
		place.addOnAttachStateChangeListener(
				new View.OnAttachStateChangeListener() {
			@Override
			public void onViewAttachedToWindow(@NonNull View view) {
				view.getViewTreeObserver().addOnScrollChangedListener(
						SheetMore.this::scrolled);
			}

			@Override
			public void onViewDetachedFromWindow(@NonNull View view) {
				clear();
			}
		});
	}

	void clear() {
		for (Waiting one : waiting) {
			one.tile.unwant();
		}
		waiting.clear();
		place.removeAllViews();
	}

	void show(@NonNull List<Section> sections) {
		clear();
		for (Section section : sections) {
			View head = inflater.inflate(R.layout.sheet_section, place, false);
			((TextView) head.findViewById(R.id.section_name)).setText(
					section.heading());
			View all = head.findViewById(R.id.section_all);
			// More than one says All: which, is to be heard.
			all.setContentDescription(((TextView) all).getText() + ", " +
					section.heading());
			all.setOnClickListener(v -> {
				close.run();
				section.all().run();
			});
			place.addView(head);
			if (section.large()) {
				addColumns(section.tiles());
			} else {
				ViewGroup strip = (ViewGroup) inflater.inflate(
						R.layout.sheet_strip, place, false);
				ViewGroup tiles = strip.findViewById(R.id.strip_tiles);
				for (Tile tile : section.tiles()) {
					View view = inflater.inflate(R.layout.sheet_seen_tile,
							tiles, false);
					((FileNameView) view.findViewById(R.id.seen_name))
							.setName(tile.name());
					add(tile, view, tiles);
				}
				place.addView(strip);
			}
		}
		// Each may be told at once, and leaves the list then.
		for (Waiting one : new ArrayList<>(waiting)) {
			one.tile.want(() -> showPicture(one), true);
		}
	}

	private void addColumns(@NonNull List<Tile> tiles) {
		int columns = columns();
		float density = place.getResources().getDisplayMetrics().density;
		for (int i = 0; i < tiles.size(); i += columns) {
			LinearLayout row = new LinearLayout(place.getContext());
			row.setBaselineAligned(false);
			int side = Math.round(10 * density);
			row.setPadding(side, 0, side, 0);
			for (int j = i; j < i + columns; ++j) {
				if (j >= tiles.size()) {
					row.addView(new Space(place.getContext()),
							new LinearLayout.LayoutParams(0, 0, 1));
					continue;
				}
				Tile tile = tiles.get(j);
				View view = inflater.inflate(R.layout.sheet_large_tile, row,
						false);
				((TextView) view.findViewById(R.id.seen_name)).setText(
						tile.name());
				((TextView) view.findViewById(R.id.seen_by)).setText(
						tile.by());
				add(tile, view, row);
			}
			place.addView(row);
		}
	}

	// Two; sideways as many as fit beside the shader, in full rows of six:
	// one on a split screen, which is sideways where it is low.
	private int columns() {
		Configuration now = place.getResources().getConfiguration();
		int fit = now.orientation == Configuration.ORIENTATION_LANDSCAPE
				? now.screenWidthDp / 2 / COLUMN : 2;
		return fit >= 6 ? 6 : Math.max(1, Math.min(3, fit));
	}

	private void add(@NonNull Tile tile, @NonNull View view,
			@NonNull ViewGroup in) {
		view.setOnClickListener(v -> {
			close.run();
			tile.open();
		});
		SheetContent.asButton(view);
		in.addView(view);
		Bitmap picture = tile.picture();
		if (picture != null) {
			picture(view).setImageBitmap(picture);
		} else {
			waiting.add(new Waiting(tile, view));
		}
	}

	@NonNull
	private static ImageView picture(@NonNull View view) {
		return view.findViewById(R.id.seen_picture);
	}

	private void showPicture(@NonNull Waiting one) {
		// Gone from the list, it is of tiles that were let go.
		if (waiting.remove(one)) {
			picture(one.view).setImageBitmap(one.tile.picture());
		}
	}

	private void scrolled() {
		for (Waiting one : new ArrayList<>(waiting)) {
			if (!one.asked && one.view.getGlobalVisibleRect(new Rect())) {
				one.asked = true;
				one.tile.want(() -> showPicture(one), false);
			}
		}
	}
}
