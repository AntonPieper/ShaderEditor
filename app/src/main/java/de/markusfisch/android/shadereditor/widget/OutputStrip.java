package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.util.AttributeSet;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.imageview.ShapeableImageView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.PathName;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The outputs of what runs side by side, each its small picture over its
 * name: the result first, then the passes in the order they are drawn, one
 * for each out variable. A tap shows one. It makes no picture itself: it
 * shows those the rows have. Of a single output there is nothing to choose,
 * so it is not there.
 */
public final class OutputStrip extends HorizontalScrollView {
	/** Shows the output of file at location, the result for null. */
	public interface OnOutput {
		void onOutput(@Nullable ProjectPath file, int location);
	}

	/** Gives the latest picture of an output, null for none yet. */
	public interface Pictures {
		@Nullable
		Bitmap of(@NonNull ProjectPath file, int location);
	}

	/**
	 * One output.
	 *
	 * @param file     the pass that writes it
	 * @param location of its out variable
	 * @param result   whether it is what the shader shows
	 * @param name     as briefly as tells it from the others
	 */
	record Output(@NonNull ProjectPath file, int location, boolean result,
			@NonNull String name) {
	}

	private final LinearLayout tiles;
	private List<Output> outputs = List.of();
	private int chosen = -1;
	private OnOutput onOutput = (file, location) -> {
	};
	private boolean reveals;

	public OutputStrip(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		setHorizontalScrollBarEnabled(false);
		setClipToPadding(false);
		setVisibility(GONE);
		tiles = new LinearLayout(context) {
			@Override
			public void onInitializeAccessibilityNodeInfo(
					AccessibilityNodeInfo info) {
				super.onInitializeAccessibilityNodeInfo(info);
				info.setCollectionInfo(AccessibilityNodeInfo.CollectionInfo
						.obtain(1, getChildCount(), false, AccessibilityNodeInfo
								.CollectionInfo.SELECTION_MODE_SINGLE));
			}
		};
		addView(tiles);
	}

	public void setOnOutput(@NonNull OnOutput onOutput) {
		this.onOutput = onOutput;
	}

	/** The outputs of passes that can be shown, the result first. */
	@NonNull
	static List<Output> of(@NonNull RunningPasses passes) {
		var result = new ArrayList<Output>();
		var others = new ArrayList<Output>();
		for (var row : passes.rows()) {
			if (!row.drawn()) {
				continue;
			}
			var to = row.output() ? result : others;
			var outs = row.outputs();
			String name = called(row.file());
			if (outs.size() < 2) {
				to.add(new Output(row.file(), outs.isEmpty() ? 0
						: outs.get(0).location(), row.output(), name));
				continue;
			}
			for (int k = 0; k < outs.size(); ++k) {
				to.add(new Output(row.file(), outs.get(k).location(),
						row.output() && k == 0, outs.get(k).name()));
			}
		}
		result.addAll(others);
		return told(result);
	}

	// A main.frag is called as its folder is, as everywhere.
	@NonNull
	private static String called(@NonNull ProjectPath file) {
		String name = PathName.called(file.toString(), null);
		return name.equals(file.getFileName()) ? withoutEnding(name) : name;
	}

	// Two of one name have the path or the file in front.
	@NonNull
	private static List<Output> told(@NonNull List<Output> outputs) {
		Set<String> seen = new HashSet<>();
		Set<String> twice = new HashSet<>();
		for (var output : outputs) {
			if (!seen.add(output.name())) {
				twice.add(output.name());
			}
		}
		if (twice.isEmpty()) {
			return outputs;
		}
		var told = new ArrayList<Output>();
		for (var output : outputs) {
			String path = withoutEnding(output.file().toString());
			String file = path.substring(path.lastIndexOf('/') + 1);
			told.add(!twice.contains(output.name()) ? output
					: new Output(output.file(), output.location(),
							output.result(), output.name().equals(file) ? path
							: file + " \u00b7 " + output.name()));
		}
		return told;
	}

	@NonNull
	private static String withoutEnding(@NonNull String name) {
		int end = name.lastIndexOf('.');
		return end > name.lastIndexOf('/') + 1 ? name.substring(0, end) : name;
	}

	/** Take the outputs of passes. */
	void setPasses(@NonNull RunningPasses passes) {
		var next = of(passes);
		if (next.equals(outputs)) {
			return;
		}
		outputs = next;
		chosen = -1;
		tiles.removeAllViews();
		boolean several = outputs.size() > 1;
		setVisibility(several ? VISIBLE : GONE);
		for (int i = 0; several && i < outputs.size(); ++i) {
			tiles.addView(new Tile(getContext(), i));
		}
	}

	/** Mark the output of file at location as shown, the result for null. */
	void choose(@Nullable ProjectPath file, int location) {
		int next = -1;
		for (int i = 0; i < outputs.size() && next < 0; ++i) {
			var output = outputs.get(i);
			if (file == null ? output.result() : file.equals(output.file()) &&
					location == output.location()) {
				next = i;
			}
		}
		// A row stands for the first of its outputs.
		for (int i = 0; i < outputs.size() && next < 0; ++i) {
			next = outputs.get(i).file().equals(file) ? i : -1;
		}
		if (next == chosen) {
			return;
		}
		chosen = next;
		for (int i = 0; i < tiles.getChildCount(); ++i) {
			((Tile) tiles.getChildAt(i)).mark(i == chosen);
		}
		reveals = true;
		requestLayout();
	}

	/** Show the latest pictures; one that stays is not set again. */
	void setPictures(@NonNull Pictures pictures) {
		for (int i = 0; i < tiles.getChildCount(); ++i) {
			var output = outputs.get(i);
			((Tile) tiles.getChildAt(i)).setPicture(pictures.of(output.file(),
					output.location()));
		}
	}

	@Override
	protected void onLayout(boolean changed, int left, int top, int right,
			int bottom) {
		super.onLayout(changed, left, top, right, bottom);
		if (reveals || changed) {
			reveals = false;
			View tile = tiles.getChildAt(chosen);
			if (tile != null) {
				Reveal.middle(this, tile);
			}
		}
	}

	private final class Tile extends LinearLayout {
		private final int at;
		private final ShapeableImageView picture;
		private final TextView name;
		@Nullable
		private Bitmap shown;

		Tile(@NonNull Context context, int at) {
			super(context);
			this.at = at;
			setOrientation(VERTICAL);
			inflate(context, R.layout.output_tile, this);
			picture = findViewById(R.id.output_picture);
			name = findViewById(R.id.output_name);
			name.setText(outputs.get(at).name());
			setContentDescription(outputs.get(at).name());
			setForeground(AppCompatResources.getDrawable(context,
					R.drawable.ripple_button_wide));
			setFocusable(true);
			setOnClickListener(v -> {
				var output = outputs.get(at);
				onOutput.onOutput(output.result() ? null : output.file(),
						output.result() ? 0 : output.location());
			});
			setPicture(null);
			mark(false);
		}

		void mark(boolean chosen) {
			setSelected(chosen);
			int color = MaterialColors.getColor(this, chosen
					? androidx.appcompat.R.attr.colorPrimary
					: com.google.android.material.R.attr.colorOnSurfaceVariant);
			name.setTextColor(color);
			picture.setStrokeColor(ColorStateList.valueOf(chosen ? color
					: 0));
		}

		void setPicture(@Nullable Bitmap bitmap) {
			if (bitmap == null) {
				shown = null;
				picture.setImageResource(R.drawable.picture_empty_frame);
			} else if (bitmap != shown) {
				shown = bitmap;
				picture.setImageBitmap(bitmap);
			}
		}

		@Override
		public void onInitializeAccessibilityNodeInfo(
				AccessibilityNodeInfo info) {
			super.onInitializeAccessibilityNodeInfo(info);
			info.setClassName(Button.class.getName());
			info.setCollectionItemInfo(AccessibilityNodeInfo
					.CollectionItemInfo.obtain(0, 1, at, 1, false,
							isSelected()));
		}
	}
}
