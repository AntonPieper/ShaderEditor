package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.graphics.Color;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.opengl.PictureLimit;

/**
 * The running picture behind everything: how bright it is, and whether it
 * fills the screen or stands in the large place of the open sheet.
 */
final class PictureBehind {
	private final EditorFragment editorFragment;
	private final ShaderViewManager shaderViewManager;
	private final ShaderSheet sheet;
	private final View statusbar;
	private boolean alone;
	private boolean placed;

	PictureBehind(@NonNull EditorFragment editorFragment,
			@NonNull ShaderViewManager shaderViewManager,
			@NonNull ShaderSheet sheet, @NonNull View statusbar) {
		this.editorFragment = editorFragment;
		this.shaderViewManager = shaderViewManager;
		this.sheet = sheet;
		this.statusbar = statusbar;
	}

	/** Take whether it is shown alone, in Full screen. */
	void setAlone(boolean alone) {
		this.alone = alone;
		limit(false);
	}

	/**
	 * Take whether the sheet stands. The stored picture is seen until the
	 * running one is drawn in its place, and again before that leaves it.
	 */
	void setStands(boolean stands) {
		float[] part = stands ? sheet.picture().getPart() : null;
		placed = part != null;
		if (part == null) {
			sheet.picture().showStored();
			shaderViewManager.unplacePicture();
		} else {
			shaderViewManager.placePicture(part, () -> {
				if (placed) {
					sheet.picture().showLive(sheet.animates());
				}
			});
		}
		limit(false);
	}

	/**
	 * Code in front limits its brightness, so that the code can be read;
	 * not in Full screen nor in the large place.
	 */
	void limit(boolean fade) {
		boolean code = editorFragment.isCodeShown() && !alone;
		shaderViewManager.limitPicture(code && !placed
				? ShaderEditorApp.preferences.getPictureCeiling()
				: PictureLimit.NONE, fade);
		// Android's signs are white: they need a ground on a bright picture.
		Context context = statusbar.getContext();
		statusbar.setBackgroundColor(code
				? Color.TRANSPARENT
				: ContextCompat.getColor(context, R.color.se_bars_ground));
	}
}
