package de.markusfisch.android.shadereditor.fragment;

import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.chip.ChipGroup;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.Photo;
import de.markusfisch.android.shadereditor.widget.PhotoFrameView;
import de.markusfisch.android.shadereditor.widget.PhotoView;

/**
 * The page that takes a part of the photo of {@link PhotoSheet}: a frame
 * of one of four shapes, under which the photo is moved and zoomed.
 */
public final class PhotoCrop extends DialogFragment {
	enum Shape {
		ORIGINAL(R.id.crop_original, R.string.photo_original),
		SQUARE(R.id.crop_square, R.string.photo_square),
		SCREEN(R.id.crop_screen, R.string.photo_screen),
		PANORAMA(R.id.crop_panorama, R.string.photo_two_to_one);

		private final int chip;
		@StringRes
		final int words;

		Shape(int chip, @StringRes int words) {
			this.chip = chip;
			this.words = words;
		}
	}

	private static final String SHAPE = "shape";
	private static final String CUT = "cut";
	private static final String TURN = "turn";

	private PhotoSheet sheet;
	private PhotoFrameView frame;
	private ChipGroup shapes;
	private int turn;
	// The width of the frame for a height of 1.
	private double ratio;
	// What is in the frame before the photo is there.
	@Nullable
	private RectF cut;

	@NonNull
	static PhotoCrop of(@NonNull Shape shape) {
		Bundle arguments = new Bundle();
		arguments.putString(SHAPE, shape.name());
		PhotoCrop crop = new PhotoCrop();
		crop.setArguments(arguments);
		return crop;
	}

	@Override
	public void onCreate(@Nullable Bundle state) {
		super.onCreate(state);
		setStyle(STYLE_NO_FRAME, R.style.ThemeOverlay_ShaderEditor_Page);
		sheet = (PhotoSheet) requireParentFragment();
	}

	@NonNull
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle state) {
		return inflater.inflate(R.layout.page_photo_crop, container, false);
	}

	@SuppressWarnings("deprecation")
	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
		frame = view.findViewById(R.id.crop_frame);
		shapes = view.findViewById(R.id.crop_shapes);
		Shape asked = Shape.valueOf(requireArguments().getString(SHAPE));
		cut = state != null ? state.getParcelable(CUT) : sheet.cut(asked);
		turn = state != null ? state.getInt(TURN) : sheet.turn;
		shapes.check((state != null
				? Shape.valueOf(state.getString(SHAPE)) : asked).chip);
		shapes.setOnCheckedStateChangeListener((group, ids) -> {
			if (frame.getDrawable() != null) {
				ratio = ratio();
				frame.setFrame(ratio, null);
			}
		});
		Toolbar toolbar = view.findViewById(R.id.crop_toolbar);
		toolbar.setNavigationOnClickListener(v -> dismiss());
		toolbar.inflateMenu(R.menu.fragment_crop_image);
		toolbar.setOnMenuItemClickListener(item -> {
			if (frame.getDrawable() != null) {
				turn = (turn + 90) % 360;
				lay(null);
			}
			return true;
		});
		view.findViewById(R.id.crop_cancel).setOnClickListener(v ->
				dismiss());
		view.findViewById(R.id.crop_done).setOnClickListener(v -> {
			sheet.setCut(turn, taken(), shape());
			dismiss();
		});
		sheet.model().changed.observe(getViewLifecycleOwner(), changed ->
				show(view));
		show(view);
		ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
			Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() |
					WindowInsetsCompat.Type.displayCutout());
			v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
			return WindowInsetsCompat.CONSUMED;
		});
	}

	private void show(View view) {
		PhotoModel model = sheet.model();
		if (model.photo != null) {
			model.look(Photo.Wish.WHOLE);
		}
		if (model.seen == null || model.seenAround) {
			if (model.problem != null) {
				// The sheet says it.
				dismiss();
			}
		} else if (frame.getDrawable() == null) {
			lay(cut);
			view.findViewById(R.id.crop_done).setEnabled(true);
		}
	}

	// The photo as it is turned, with cut in the frame. One made for the
	// screen before the phone was turned keeps its shape; the other shapes
	// are exact, which a part measured on the preview is not.
	private void lay(@Nullable RectF cut) {
		frame.setImageBitmap(PhotoView.turned(sheet.model().seen, turn));
		ratio = ratio();
		if (cut != null && shape() == Shape.SCREEN) {
			Rect photo = photo();
			double width = cut.width() * photo.width();
			double height = cut.height() * photo.height();
			if (Math.abs(width - height * ratio) > 1) {
				ratio = width / height;
			}
		}
		frame.setFrame(ratio, cut);
	}

	@Override
	public void onStart() {
		super.onStart();
		Window window = requireDialog().getWindow();
		if (window != null) {
			window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.MATCH_PARENT);
			WindowCompat.setDecorFitsSystemWindows(window, false);
		}
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle state) {
		super.onSaveInstanceState(state);
		if (shapes != null) {
			state.putString(SHAPE, shape().name());
			state.putInt(TURN, turn);
			state.putParcelable(CUT, frame.getDrawable() != null
					? frame.cut() : cut);
		}
	}

	// Only now the sheet no longer finds this page. Where the phone is
	// turned it has no view, and draws nothing.
	@Override
	public void onDetach() {
		super.onDetach();
		sheet.render();
	}

	private Shape shape() {
		for (Shape shape : Shape.values()) {
			if (shape.chip == shapes.getCheckedChipId()) {
				return shape;
			}
		}
		return Shape.ORIGINAL;
	}

	// The one of the shape, as the screen is now.
	private double ratio() {
		Rect photo = photo();
		View screen = requireActivity().getWindow().getDecorView();
		return switch (shape()) {
			case ORIGINAL -> (double) photo.width() / photo.height();
			case SQUARE -> 1;
			case SCREEN -> (double) Math.max(1, screen.getWidth()) /
					Math.max(1, screen.getHeight());
			case PANORAMA -> 2;
		};
	}

	@Nullable
	private RectF taken() {
		Rect photo = photo();
		return exact(frame.cut(), photo.width(), photo.height(), ratio);
	}

	// All of it, as it is turned.
	private Rect photo() {
		return sheet.model().plan(new Photo.Wish(turn, null, false, 0)).cut();
	}

	/**
	 * cut in whole pixels of a photo of width by height, so that its shape
	 * is exact; null for all of the photo.
	 */
	@Nullable
	@VisibleForTesting
	static RectF exact(@NonNull RectF cut, int width, int height,
			double ratio) {
		int h = (int) Math.max(1, Math.min(Math.round(cut.height() * height),
				Math.min(height, (long) (width / ratio + 1e-6))));
		int w = (int) Math.max(1, Math.min(width, Math.round(h * ratio)));
		if (w == width && h == height) {
			return null;
		}
		int left = Math.max(0, Math.min(width - w,
				Math.round(cut.left * width)));
		int top = Math.max(0, Math.min(height - h,
				Math.round(cut.top * height)));
		return new RectF((float) left / width, (float) top / height,
				(float) (left + w) / width, (float) (top + h) / height);
	}
}
