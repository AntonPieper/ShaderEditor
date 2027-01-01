package de.markusfisch.android.shadereditor.fragment;

import android.content.Intent;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.editor.AttachInput;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Photo;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.legacy.LegacySamplerSettings;
import de.markusfisch.android.shadereditor.widget.NewSheet;
import de.markusfisch.android.shadereditor.widget.PhotoView;

/**
 * A photo of the phone before it goes into a shader (UX 4): all of it is
 * there and one tap adds it; the part taken, its size, how it is read and
 * its name can be changed first. A panorama can become a cubemap.
 */
public final class PhotoSheet extends BottomSheetDialogFragment {
	public static final String TAG = "PhotoSheet";

	private static final String URI = "uri";
	private static final String AROUND = "around";
	private static final String TURN = "turn";
	private static final String CUT = "cut";
	private static final String SHAPE = "shape";
	private static final String LONGEST = "longest";
	private static final String NAME = "name";
	private static final String SAMPLING = "sampling";
	private static final String CROP = "crop";
	// The longer side of a picture, and the side of a face.
	private static final int[] SIZES = {2048, 1024, 512};
	private static final int[] FACES = {1024, 512, 256};

	private PhotoModel model;
	/** What was chosen: degrees clockwise. */
	int turn;
	// None for all of the photo.
	@Nullable
	private RectF cut;
	private PhotoCrop.Shape shape = PhotoCrop.Shape.ORIGINAL;
	private boolean around;
	private int longest;
	// Null until the text it must not be in is known.
	@Nullable
	private String name;
	// As LegacySamplerSettings.withShortcuts() takes them.
	private String[] sampling;
	// The sampler that gets the photo, null for a new one.
	@Nullable
	private String sampler;
	@Nullable
	private AlertDialog asking;

	@NonNull
	public static PhotoSheet of(@NonNull Uri uri, boolean around) {
		Bundle arguments = new Bundle();
		arguments.putParcelable(URI, uri);
		arguments.putBoolean(AROUND, around);
		PhotoSheet sheet = new PhotoSheet();
		sheet.setArguments(arguments);
		return sheet;
	}

	@SuppressWarnings("deprecation")
	@Override
	public void onCreate(@Nullable Bundle state) {
		super.onCreate(state);
		around = requireArguments().getBoolean(AROUND);
		if (state != null) {
			turn = state.getInt(TURN);
			cut = state.getParcelable(CUT);
			shape = PhotoCrop.Shape.valueOf(state.getString(SHAPE));
			around = state.getBoolean(AROUND);
			longest = state.getInt(LONGEST);
			name = state.getString(NAME);
			sampling = state.getStringArray(SAMPLING);
		}
		Intent intent = requireActivity().getIntent();
		sampler = intent.getStringExtra(AddUniformActivity.INPUT_FOR);
		model = new ViewModelProvider(this).get(PhotoModel.class);
		model.start(requireContext(),
				requireArguments().getParcelable(URI), intent);
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle state) {
		super.onSaveInstanceState(state);
		state.putInt(TURN, turn);
		state.putParcelable(CUT, cut);
		state.putString(SHAPE, shape.name());
		state.putBoolean(AROUND, around);
		state.putInt(LONGEST, longest);
		state.putString(NAME, name);
		state.putStringArray(SAMPLING, sampling);
	}

	@Override
	public void onStart() {
		super.onStart();
		if (getDialog() instanceof BottomSheetDialog dialog) {
			BottomSheetBehavior<?> behavior = dialog.getBehavior();
			behavior.setSkipCollapsed(true);
			behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
			NewSheet.keyboard(dialog, false);
		}
	}

	@NonNull
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle state) {
		return inflater.inflate(R.layout.sheet_photo, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
		view.findViewById(R.id.photo_cancel).setOnClickListener(v -> dismiss());
		view.findViewById(R.id.photo_add).setOnClickListener(v ->
				model.add(plan()));
		view.findViewById(R.id.photo_crop).setOnClickListener(v ->
				crop(shape));
		view.findViewById(R.id.photo_sampling).setOnClickListener(v ->
				PhotoSampling.of(sampling, around).show(
						getChildFragmentManager(), SAMPLING));
		view.<MaterialButtonToggleGroup>findViewById(R.id.photo_kind)
				.addOnButtonCheckedListener((group, id, checked) -> {
					if (checked && around != (id == R.id.photo_around)) {
						around = !around;
						render();
					}
				});
		view.<MaterialAutoCompleteTextView>findViewById(R.id.photo_size)
				.setOnItemClickListener((list, row, position, id) -> {
					longest = position == 0 ? 0 : sizes().get(position);
					render();
				});
		EditText field = view.findViewById(R.id.photo_name);
		field.setText(name);
		field.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				// Android restores the field before its photo is there.
				if (name != null) {
					name = s.toString();
					render();
				}
			}
		});
		model.changed.observe(getViewLifecycleOwner(), changed -> render());
		render();
	}

	@Override
	public void onDestroyView() {
		if (asking != null) {
			asking.dismiss();
			asking = null;
		}
		super.onDestroyView();
	}

	@NonNull
	PhotoModel model() {
		return model;
	}

	/** The part taken, if it is of the shape asked. */
	@Nullable
	RectF cut(@NonNull PhotoCrop.Shape asked) {
		return shape == asked ? cut : null;
	}

	/** Take the part cut, null for all, of the shape shape, turned so. */
	void setCut(int turn, @Nullable RectF cut,
			@NonNull PhotoCrop.Shape shape) {
		this.turn = turn;
		this.cut = cut;
		this.shape = shape;
	}

	void setSampling(@NonNull String[] sampling) {
		this.sampling = sampling;
	}

	private void crop(@NonNull PhotoCrop.Shape shape) {
		PhotoCrop.of(shape).show(getChildFragmentManager(), CROP);
	}

	private Photo.Plan plan() {
		return model.plan(wish(longest));
	}

	private Photo.Wish wish(int longest) {
		return new Photo.Wish(turn, cut, around, longest);
	}

	// The part taken, in pixels.
	private Rect taken() {
		return model.plan(new Photo.Wish(turn, cut, false, 0)).cut();
	}

	// Whether what is taken is a panorama all around.
	private boolean isPanorama() {
		Rect taken = taken();
		return taken.width() == 2L * taken.height();
	}

	/** Show what there is of the photo, and what was chosen. */
	void render() {
		View view = getView();
		if (view == null || getDialog() == null) {
			return;
		} else if (model.added != null) {
			answer();
			return;
		}
		boolean ready = model.photo != null;
		boolean busy = model.isAdding();
		// Exact numbers stay what they are: nothing is cut or made smaller.
		around &= !ready || model.photo.exact == null;
		visible(view, R.id.photo_progress,
				busy || !ready && model.problem == null);
		visible(view, R.id.photo_picture, ready);
		visible(view, R.id.photo_choices, ready);
		visible(view, R.id.photo_add, ready);
		if (!ready) {
			text(view, R.id.photo_info, model.problem != null ? model.problem
					: getString(R.string.photo_loading));
			return;
		}
		if (around && !isPanorama()) {
			askForPanorama();
			return;
		}
		getDialog().show();
		if (name == null) {
			name = suggest();
			// In place of another it is read as that one was.
			LegacySamplerSettings read = LegacySamplerSettings.of(
					model.photo.exact != null ? RenderPlan.Sampling.PASS
							: sampler != null ? AttachInput.sampling(model.text, sampler)
							: RenderPlan.Sampling.IMAGE);
			sampling = new String[]{read.minShortcut(), read.magShortcut(),
					read.wrapSShortcut(), read.wrapTShortcut()};
			if (model.photo.exact != null && sampler != null) {
				// Its edges stay those of the line it goes into.
				read = LegacySamplerSettings.of(AttachInput.sampling(
						model.text, sampler));
				sampling[2] = read.wrapSShortcut();
				sampling[3] = read.wrapTShortcut();
			}
			view.<EditText>findViewById(R.id.photo_name).setText(name);
		}
		Photo.Plan plan = plan();
		text(view, R.id.photo_info, busy ? getString(R.string.photo_adding)
				: size(model.photo.width, model.photo.height) + " · " +
						format());
		renderChoices(view, plan, busy);
		String wrong = sampler == null ? wrong(name) : null;
		view.<TextInputLayout>findViewById(R.id.photo_name_layout)
				.setError(wrong);
		TextView add = view.findViewById(R.id.photo_add);
		add.setText(plan.shrinks() ? R.string.photo_shrink
				: R.string.add_uniform);
		// Exact numbers come in as they are, so only once they were read.
		add.setEnabled(!busy && wrong == null &&
				(model.photo.exact == null || model.seen != null));
		model.look(wish(longest));
		if (model.seenAround == around) {
			view.<PhotoView>findViewById(R.id.photo_picture)
					.show(model.seen, around ? 0 : turn,
							around ? null : cut);
		}
	}

	private void renderChoices(View view, Photo.Plan plan, boolean busy) {
		boolean exact = model.photo.exact != null;
		visible(view, R.id.photo_kind, sampler == null && !exact &&
				isPanorama());
		MaterialButtonToggleGroup kind = view.findViewById(R.id.photo_kind);
		kind.check(around ? R.id.photo_around : R.id.photo_flat);
		for (int id : new int[]{R.id.photo_flat, R.id.photo_around}) {
			MaterialButton button = view.findViewById(id);
			button.setIconResource(button.isChecked() ? R.drawable.ic_check
					: 0);
		}
		visible(view, R.id.photo_crop, !around && !exact);
		visible(view, R.id.photo_size_layout, !exact);
		String taken = getString(cut == null ? R.string.photo_whole
				: shape.words);
		text(view, R.id.photo_cropped, taken);
		// Beside large text there is no room for it.
		visible(view, R.id.photo_cropped, getResources().getConfiguration()
				.fontScale <= 1.3f);
		view.findViewById(R.id.photo_crop).setContentDescription(
				getString(R.string.photo_crop) + ", " + taken);
		visible(view, R.id.photo_name_layout, sampler == null);
		MaterialAutoCompleteTextView size = view.findViewById(R.id.photo_size);
		List<String> words = new ArrayList<>();
		for (int most : sizes()) {
			words.add(said(model.plan(wish(most))));
		}
		size.setText(said(plan), false);
		if (!plan.shrinks()) {
			words.set(0, words.get(0) + " · " +
					getString(R.string.photo_full_size));
		}
		size.setSimpleItems(words.toArray(new String[0]));
		TextView note = view.findViewById(R.id.photo_note);
		note.setText(model.problem != null ? model.problem
				: getString(R.string.photo_too_large, size(plan.cut().width(),
						plan.cut().height())));
		visible(view, R.id.photo_note, model.problem != null ||
				plan.shrinks());
		for (int id : new int[]{R.id.photo_crop, R.id.photo_sampling,
				R.id.photo_flat, R.id.photo_around, R.id.photo_name_layout,
				R.id.photo_size_layout}) {
			view.findViewById(id).setEnabled(!busy);
		}
	}

	// What can be chosen for longest: 0, for all that fits, and less.
	private List<Integer> sizes() {
		Photo.Plan most = model.plan(wish(0));
		int side = around ? most.height()
				: Math.max(most.width(), most.height());
		List<Integer> sizes = new ArrayList<>();
		sizes.add(0);
		for (int size : around ? FACES : SIZES) {
			if (size < side) {
				sizes.add(size);
			}
		}
		return sizes;
	}

	private String said(Photo.Plan plan) {
		return plan.around() ? getString(R.string.photo_faces, plan.height())
				: size(plan.width(), plan.height());
	}

	private String size(int width, int height) {
		return getString(R.string.passes_size, width, height);
	}

	private String format() {
		String type = String.valueOf(model.photo.mime);
		type = type.substring(type.indexOf('/') + 1);
		return switch (type) {
			case "jpeg" -> "JPG";
			case "png" -> "PNG";
			case FileKind.EXR -> type;
			default -> getString(R.string.photo_becomes_png,
					type.startsWith("hei") ? "HEIC"
							: type.equals("webp") ? "WebP"
							: type.toUpperCase(Locale.ROOT));
		};
	}

	private String suggest() {
		String stem = model.photo.stem;
		// The names of the app's own uniforms count as used.
		return InsertTexture.name(model.text + "\n" + String.join(" ",
				UniformTable.builtins().names()),
				(stem.matches(".*[a-zA-Z].*") ? stem : "photo") + ".png");
	}

	// Why the sampler cannot be called name, or null.
	@Nullable
	private String wrong(@NonNull String name) {
		if (!name.matches(AbstractSamplerPropertiesFragment
				.TEXTURE_NAME_PATTERN) || name.contains("__") ||
				!InsertTexture.isFree("", name) ||
				UniformTable.builtins().names().contains(name)) {
			return getString(R.string.invalid_texture_name);
		}
		return InsertTexture.isFree(model.text, name) ? null
				: getString(R.string.photo_name_taken, name);
	}

	// A cubemap cannot be made of it: nothing is stretched for that.
	private void askForPanorama() {
		requireDialog().hide();
		if (asking != null ||
				getChildFragmentManager().findFragmentByTag(CROP) != null) {
			return;
		}
		Rect taken = taken();
		asking = new MaterialAlertDialogBuilder(requireContext())
				.setTitle(R.string.photo_no_panorama)
				.setMessage(getString(R.string.photo_no_panorama_says,
						size(taken.width(), taken.height())))
				.setNegativeButton(android.R.string.cancel,
						(dialog, which) -> dismiss())
				.setPositiveButton(R.string.photo_crop_panorama,
						(dialog, which) -> {
							asking = null;
							crop(PhotoCrop.Shape.PANORAMA);
						})
				.setOnCancelListener(dialog -> dismiss())
				.show();
	}

	private void answer() {
		Format exact = model.photo.exact;
		RenderPlan.Sampling image = exact != null ? RenderPlan.Sampling.PASS
				: RenderPlan.Sampling.IMAGE;
		InsertTexture.Lines lines = InsertTexture.of(model.edited.toString(),
				model.added.toString(), around,
				sampler != null ? sampler : name,
				LegacySamplerSettings.TEXTURE.withShortcuts(sampling[0],
						sampling[1], sampling[2], sampling[3])
						.options(image, !around || sampler != null));
		if (requireActivity() instanceof AddUniformActivity activity &&
				!activity.isFinishing()) {
			activity.answer(new Intent()
					.putExtra(AddUniformActivity.STATEMENT, exact != null
							? InsertTexture.exact(lines.statement(),
							exact.whole) : lines.statement())
					.putExtra(AddUniformActivity.SAMPLER, lines.name())
					.putExtra(AddUniformActivity.PHOTO,
							model.added.toString()));
			activity.finish();
		}
	}

	private static void text(View view, int id, String text) {
		TextView at = view.findViewById(id);
		// Set again it would be read out again.
		if (!text.contentEquals(at.getText())) {
			at.setText(text);
		}
	}

	private static void visible(View view, int id, boolean visible) {
		view.findViewById(id).setVisibility(visible ? View.VISIBLE
				: View.GONE);
	}
}
