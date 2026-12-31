package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.util.AttributeSet;
import android.view.MotionEvent;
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
	 * @param net      whether file is the vertex shader of a pass, and the
	 *                 output its mesh
	 */
	record Output(@NonNull ProjectPath file, int location, boolean result,
			@NonNull String name, boolean net) {
		Output(@NonNull ProjectPath file, int location, boolean result,
				@NonNull String name) {
			this(file, location, result, name, false);
		}
	}

	private final LinearLayout tiles;
	private List<Output> outputs = List.of();
	private int chosen = -1;
	private OnOutput onOutput = (file, location) -> {
	};
	private boolean reveals;
	private boolean keepsSwipe;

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

	// For a sheet that a swipe to its side closes: the swipe is the row's
	// while it can scroll back that way.
	void keepSwipes() {
		keepsSwipe = true;
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent event) {
		// Before the sheet sees the finger move.
		if (keepsSwipe && event.getActionMasked() == MotionEvent.ACTION_DOWN &&
				canScrollHorizontally(
						getLayoutDirection() == LAYOUT_DIRECTION_RTL ? 1 : -1)) {
			getParent().requestDisallowInterceptTouchEvent(true);
		}
		return super.dispatchTouchEvent(event);
	}

	public void setOnOutput(@NonNull OnOutput onOutput) {
		this.onOutput = onOutput;
	}

	/** The outputs of passes that can be shown, the result first. */
	@NonNull
	static List<Output> of(@NonNull RunningPasses passes,
			@NonNull PassesSheet.Host host) {
		var result = new ArrayList<Output>();
		var others = new ArrayList<Output>();
		for (var row : passes.rows()) {
			if (!row.drawn()) {
				continue;
			}
			var to = row.output() ? result : others;
			var outs = row.outputs();
			String called = host.called(row.file());
			String file = row.file().getFileName();
			String name = called == null || called.equals(file)
					? withoutEnding(file) : called;
			int before = to.size();
			if (outs.size() < 2) {
				to.add(new Output(row.file(), outs.isEmpty() ? 0
						: outs.get(0).location(), row.output(), name));
			}
			for (int k = 0; outs.size() > 1 && k < outs.size(); ++k) {
				to.add(new Output(row.file(), outs.get(k).location(),
						row.output() && k == 0, outs.get(k).name()));
			}
			// The mesh goes before the picture it becomes, but the result
			// stays first.
			var vertex = row.vertex();
			if (vertex != null) {
				to.add(row.output() ? to.size() : before, new Output(vertex,
						0, false, vertex.getFileName(), true));
			}
		}
		result.addAll(others);
		return told(result);
	}

	// Two of one name have the path or the file in front: of a path no more
	// than tells it from the others, as the end of a long one is cut off.
	@NonNull
	static List<Output> told(@NonNull List<Output> outputs) {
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
			told.add(!twice.contains(output.name()) ? output
					: output.net() ? new Output(output.file(), 0, false,
							output.file().toString(), true)
					: new Output(output.file(), output.location(),
							output.result(), isNamedByFile(output)
							? shortest(output, outputs)
							: fileName(output) + " \u00b7 " + output.name()));
		}
		return told;
	}

	private static boolean isNamedByFile(@NonNull Output output) {
		return !output.net() && output.name().equals(fileName(output));
	}

	@NonNull
	private static String fileName(@NonNull Output output) {
		return withoutEnding(output.file().getFileName());
	}

	// The end of the path that no other file of this name ends in; the
	// outputs that are not named by their file get that in front.
	@NonNull
	private static String shortest(@NonNull Output output,
			@NonNull List<Output> outputs) {
		String path = "/" + withoutEnding(output.file().toString());
		int slash = path.length() - output.name().length() - 1;
		for (; slash > 0; slash = path.lastIndexOf('/', slash - 1)) {
			String end = path.substring(slash);
			boolean alone = true;
			for (var other : outputs) {
				alone &= other == output || !isNamedByFile(other) ||
						!("/" + withoutEnding(other.file().toString()))
								.endsWith(end);
			}
			if (alone) {
				break;
			}
		}
		return path.substring(slash + 1);
	}

	@NonNull
	private static String withoutEnding(@NonNull String name) {
		int end = name.lastIndexOf('.');
		return end > name.lastIndexOf('/') + 1 ? name.substring(0, end) : name;
	}

	/** Take the outputs of passes. */
	void setPasses(@NonNull RunningPasses passes,
			@NonNull PassesSheet.Host host) {
		var next = of(passes, host);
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
			if (outputs.get(at).net()) {
				// No picture is made of a mesh.
				picture.setImageResource(R.drawable.picture_vertex_net);
			} else if (bitmap == null) {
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
