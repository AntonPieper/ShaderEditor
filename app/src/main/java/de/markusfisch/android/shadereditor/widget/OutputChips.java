package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.util.Consumer;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.PassOutputs;

/**
 * The pictures of a pass that writes several, as a line of chips: each
 * its picture and the name of its out variable, the one chosen filled.
 */
final class OutputChips {
	private OutputChips() {
	}

	/**
	 * Adds a chip for each output to group.
	 *
	 * @param onTap what a tap on an output does; null where none can be shown
	 */
	static void fill(@NonNull ChipGroup group,
			@NonNull List<PassOutputs.Output> outputs,
			@Nullable Consumer<PassOutputs.Output> onTap) {
		var inflater = LayoutInflater.from(group.getContext());
		for (var output : outputs) {
			Chip chip = (Chip) inflater.inflate(R.layout.chip_output, group,
					false);
			chip.setText(output.name());
			chip.setChipIconTint(null);
			if (onTap != null) {
				chip.setOnClickListener(v -> onTap.accept(output));
			} else {
				chip.setClickable(false);
			}
			group.addView(chip);
		}
	}

	/** Fills the chip of the k-th output, as the row shown is filled. */
	static void choose(@NonNull ChipGroup group, int k) {
		if (k >= 0 && k < group.getChildCount()) {
			((Chip) group.getChildAt(k)).setChecked(true);
		}
	}

	/** The picture of the k-th output, cut square; empty while none. */
	static void picture(@NonNull ChipGroup group, int k,
			@Nullable Bitmap bitmap) {
		Context context = group.getContext();
		float dp = context.getResources().getDisplayMetrics().density;
		((Chip) group.getChildAt(k)).setChipIcon(bitmap != null
				? new PictureIcon(bitmap, 2 * dp)
				: AppCompatResources.getDrawable(context,
				R.drawable.picture_empty_frame));
	}
}
