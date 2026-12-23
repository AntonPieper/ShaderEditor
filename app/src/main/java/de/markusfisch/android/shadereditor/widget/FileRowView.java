package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.R;

/**
 * The row of files. Its names share the room there is: the files that
 * scroll keep up to half of it, the shader's name has the rest, and no name
 * is wider than what shows of it, so a long one is cut in the middle.
 */
public final class FileRowView extends LinearLayout {
	public FileRowView(@NonNull Context context,
			@Nullable AttributeSet attributes) {
		super(context, attributes);
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		ViewGroup first = findViewById(R.id.file_row_first);
		ViewGroup others = findViewById(R.id.file_row_others);
		int room = MeasureSpec.getSize(widthSpec) - getPaddingLeft() -
				getPaddingRight() - taken(findViewById(R.id.file_row_back)) -
				taken(findViewById(R.id.file_row_divider));
		int wanted = 0;
		for (int i = 0; i < others.getChildCount(); ++i) {
			TextView name = (TextView) others.getChildAt(i);
			wanted += width(name) + margins(name);
		}
		if (first.getChildCount() > 0) {
			TextView shader = (TextView) first.getChildAt(0);
			int most = limit(shader, room - Math.min(wanted, room / 2));
			room -= Math.min(most, width(shader)) + margins(shader);
		}
		for (int i = 0; i < others.getChildCount(); ++i) {
			limit((TextView) others.getChildAt(i), room);
		}
		super.onMeasure(widthSpec, heightSpec);
	}

	// Lets name be as wide as it may in room, and returns that.
	private int limit(@NonNull TextView name, int room) {
		int most = Math.max(0, Math.min(room - margins(name), getResources()
				.getDimensionPixelSize(R.dimen.strip_word_max_width)));
		if (name.getMaxWidth() != most) {
			name.setMaxWidth(most);
		}
		return most;
	}

	// As wide as name is with nothing to limit it.
	private static int width(@NonNull TextView name) {
		return Math.max(name.getMinWidth(), (int) Math.ceil(name.getPaint()
				.measureText(name.getText().toString())) +
				name.getCompoundPaddingLeft() +
				name.getCompoundPaddingRight());
	}

	private static int margins(@NonNull View view) {
		MarginLayoutParams params =
				(MarginLayoutParams) view.getLayoutParams();
		return params.leftMargin + params.rightMargin;
	}

	// What view takes of the row, before the names.
	private static int taken(@NonNull View view) {
		if (view.getVisibility() == GONE) {
			return 0;
		}
		int any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
		int width = view.getLayoutParams().width;
		if (width < 0) {
			view.measure(any, any);
			width = view.getMeasuredWidth();
		}
		return width + margins(view);
	}
}
