package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.widget.ButtonRow;

/**
 * The saved states of a shader in a sheet, by their pictures: a tap opens
 * one, and holding one offers what can be done with it. Above them can
 * stand what is done with the one that runs; that and the title scroll away
 * with the tiles, as with large text they would leave them no room. Pictures
 * are read as their tiles come into view, so that hundreds open as fast as
 * three.
 */
final class StatesSheet {
	/** when is null where it is not known; picture is read off the main
	 *  thread; held is empty where holding offers nothing. */
	record Tile(@NonNull String name, @Nullable String when,
			@NonNull Supplier<byte[]> picture, @NonNull Runnable open,
			boolean marked, @NonNull List<List<Act>> held) {
		Tile(@NonNull String name, @Nullable String when,
				@NonNull Supplier<byte[]> picture, @NonNull Runnable open) {
			this(name, when, picture, open, false, List.of());
		}
	}

	private static final class Holder extends RecyclerView.ViewHolder {
		final ImageView picture = itemView.findViewById(R.id.state_picture);
		final TextView name = itemView.findViewById(R.id.state_name);
		final TextView when = itemView.findViewById(R.id.state_when);
		// The tile it shows, also asked by the thread that reads.
		@Nullable
		volatile Tile tile;

		Holder(@NonNull View view) {
			super(view);
		}
	}

	private StatesSheet() {
	}

	@NonNull
	static BottomSheetDialog show(@NonNull Context context,
			@NonNull List<Tile> tiles) {
		return show(context, context.getString(R.string.nav_open), List.of(),
				tiles);
	}

	@NonNull
	static BottomSheetDialog show(@NonNull Context context,
			@NonNull CharSequence title, @NonNull List<Act> buttons,
			@NonNull List<Tile> tiles) {
		var dialog = new BottomSheetDialog(context);
		dialog.setContentView(R.layout.sheet_states);
		RecyclerView list = dialog.findViewById(R.id.states);
		ExecutorService reader = Executors.newSingleThreadExecutor();
		var metrics = context.getResources().getDisplayMetrics();
		float cell = 112 * metrics.density *
				Math.max(1f, context.getResources().getConfiguration()
						.fontScale * .8f);
		int width = Math.min(metrics.widthPixels,
				dialog.getBehavior().getMaxWidth() > 0
						? dialog.getBehavior().getMaxWidth()
						: Integer.MAX_VALUE) - 2 * context.getResources()
				.getDimensionPixelSize(R.dimen.se_margin_sheet);
		var grid = new GridLayoutManager(context,
				Math.max(1, (int) (width / cell)));
		grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
			@Override
			public int getSpanSize(int at) {
				return at == 0 ? grid.getSpanCount() : 1;
			}
		});
		list.setLayoutManager(grid);
		list.setAdapter(new ConcatAdapter(head(dialog, title, buttons),
				adapter(tiles, reader, tile -> {
					dialog.dismiss();
					tile.open().run();
				}, dialog)));
		dialog.setOnDismissListener(d -> reader.shutdownNow());
		// As every sheet of ours: all of it at once, not the part that a low
		// screen would give it at first.
		dialog.getBehavior().setSkipCollapsed(true);
		dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
		dialog.show();
		return dialog;
	}

	// The title and, under it, what is done with the one that runs.
	@NonNull
	private static RecyclerView.Adapter<RecyclerView.ViewHolder> head(
			@NonNull BottomSheetDialog dialog, @NonNull CharSequence title,
			@NonNull List<Act> buttons) {
		return new RecyclerView.Adapter<>() {
			@NonNull
			@Override
			public RecyclerView.ViewHolder onCreateViewHolder(
					@NonNull ViewGroup parent, int type) {
				View head = LayoutInflater.from(parent.getContext())
						.inflate(R.layout.sheet_states_head, parent, false);
				((TextView) head.findViewById(R.id.states_title))
						.setText(title);
				ViewGroup row = head.findViewById(R.id.states_buttons);
				// ButtonRow stacks them where their words do not fit side by
				// side.
				((ButtonRow) row).setGravity(Gravity.CENTER);
				row.setVisibility(buttons.isEmpty() ? View.GONE : View.VISIBLE);
				for (Act act : buttons) {
					var button = (MaterialButton) LayoutInflater
							.from(row.getContext()).inflate(
									R.layout.sheet_states_button, row, false);
					button.setText(act.title());
					button.setIconResource(act.icon());
					button.setOnClickListener(v -> {
						dialog.dismiss();
						act.run().run();
					});
					row.addView(button);
				}
				return new RecyclerView.ViewHolder(head) {
				};
			}

			@Override
			public void onBindViewHolder(
					@NonNull RecyclerView.ViewHolder holder, int at) {
			}

			@Override
			public int getItemCount() {
				return 1;
			}
		};
	}

	// The tiles read their pictures again: one came after the sheet.
	static void refresh(@NonNull BottomSheetDialog dialog) {
		RecyclerView list = dialog.findViewById(R.id.states);
		if (list != null && list.getAdapter() != null) {
			list.getAdapter().notifyDataSetChanged();
		}
	}

	// Choosing one closes the sheet, which is built from what was.
	@NonNull
	private static List<List<Act>> closing(@NonNull BottomSheetDialog dialog,
			@NonNull List<List<Act>> groups) {
		List<List<Act>> closing = new ArrayList<>();
		for (List<Act> group : groups) {
			List<Act> acts = new ArrayList<>();
			for (Act act : group) {
				acts.add(new Act(act.title(), act.icon(), act.value(),
						act.danger(), () -> {
					dialog.dismiss();
					act.run().run();
				}));
			}
			closing.add(acts);
		}
		return closing;
	}

	@NonNull
	private static RecyclerView.Adapter<Holder> adapter(
			@NonNull List<Tile> tiles, @NonNull ExecutorService reader,
			@NonNull Consumer<Tile> tapped,
			@NonNull BottomSheetDialog dialog) {
		var main = new Handler(Looper.getMainLooper());
		return new RecyclerView.Adapter<>() {
			@NonNull
			@Override
			public Holder onCreateViewHolder(@NonNull ViewGroup parent,
					int type) {
				return new Holder(LayoutInflater.from(parent.getContext())
						.inflate(R.layout.row_state, parent, false));
			}

			@Override
			public void onBindViewHolder(@NonNull Holder holder, int at) {
				Tile tile = tiles.get(at);
				holder.tile = tile;
				holder.name.setText(tile.name());
				holder.when.setText(tile.when());
				holder.when.setVisibility(tile.when() != null
						? View.VISIBLE : View.GONE);
				holder.itemView.setOnClickListener(v -> tapped.accept(tile));
				holder.itemView.setBackgroundResource(tile.marked()
						? R.drawable.state_running : 0);
				holder.itemView.setSelected(tile.marked());
				holder.itemView.setOnLongClickListener(tile.held().isEmpty()
						? null : v -> {
							ActMenu.show(v, closing(dialog, tile.held()),
									() -> {
									});
							return true;
						});
				holder.itemView.setLongClickable(!tile.held().isEmpty());
				holder.picture.setImageDrawable(null);
				if (reader.isShutdown()) {
					return;
				}
				reader.execute(() -> {
					// Scrolled past meanwhile.
					if (holder.tile != tile) {
						return;
					}
					byte[] bytes = tile.picture().get();
					Bitmap bitmap = bytes != null
							? BitmapFactory.decodeByteArray(bytes, 0,
									bytes.length)
							: null;
					main.post(() -> {
						if (holder.tile == tile && bitmap != null) {
							holder.picture.setImageBitmap(bitmap);
						}
					});
				});
			}

			@Override
			public void onViewRecycled(@NonNull Holder holder) {
				holder.tile = null;
				holder.picture.setImageDrawable(null);
			}

			@Override
			public int getItemCount() {
				return tiles.size();
			}
		};
	}
}
