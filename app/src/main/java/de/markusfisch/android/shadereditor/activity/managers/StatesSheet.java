package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;

/**
 * The saved states of a shader in a sheet, by their pictures: a tap opens
 * one. Pictures are read as their tiles come into view, so that hundreds
 * open as fast as three.
 */
final class StatesSheet {
	/** when is null where it is not known; picture is read off the main
	 *  thread. */
	record Tile(@NonNull String name, @Nullable String when,
			@NonNull Supplier<byte[]> picture, @NonNull Runnable open) {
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
		list.setLayoutManager(new GridLayoutManager(context,
				Math.max(1, (int) (width / cell))));
		list.setAdapter(adapter(tiles, reader, tile -> {
			dialog.dismiss();
			tile.open().run();
		}));
		dialog.setOnDismissListener(d -> reader.shutdownNow());
		dialog.show();
		return dialog;
	}

	@NonNull
	private static RecyclerView.Adapter<Holder> adapter(
			@NonNull List<Tile> tiles, @NonNull ExecutorService reader,
			@NonNull Consumer<Tile> tapped) {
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
