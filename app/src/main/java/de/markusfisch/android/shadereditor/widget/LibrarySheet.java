package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.checkbox.MaterialCheckBox;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.LibraryAdding;

/**
 * What adding a library brings, asked before it is added: the files to
 * include, chosen by their boxes, and the libraries that come with it.
 */
public final class LibrarySheet {
	public interface Chosen {
		void add(@NonNull List<String> files);
	}

	private LibrarySheet() {
	}

	// from: where it is from; target: the file the lines go into. The
	// sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	@NonNull
	public static BottomSheetDialog show(@NonNull Context context,
			@NonNull String name, @NonNull String from,
			@NonNull String target, @NonNull LibraryAdding.Look look,
			@NonNull Chosen chosen) {
		View view = LayoutInflater.from(context).inflate(
				R.layout.sheet_library, null);
		((TextView) view.findViewById(R.id.library_name)).setText(name);
		((TextView) view.findViewById(R.id.library_from)).setText(from);
		set(view.findViewById(R.id.library_comment), look.comment());
		((TextView) view.findViewById(R.id.library_files_heading)).setText(
				context.getString(R.string.library_files, target));
		// A taken name says why nothing can be added.
		set(view.findViewById(R.id.library_needed), look.taken() != null
				? look.taken()
				: look.needed().isEmpty() ? null
				: context.getString(R.string.library_needed, name) + "\n" +
				String.join(", ", look.needed()));
		LinearLayout files = view.findViewById(R.id.library_files);
		View add = view.findViewById(R.id.library_add);
		List<MaterialCheckBox> boxes = new ArrayList<>();
		for (LibraryAdding.Include include : look.files()) {
			MaterialCheckBox box = new MaterialCheckBox(context);
			StringBuilder functions = new StringBuilder();
			for (String function : include.functions()) {
				functions.append(functions.length() > 0 ? " " : "\n")
						.append(function).append("()");
			}
			box.setText(include.file() + functions);
			box.setChecked(include.file().equals(look.entry()));
			box.setOnCheckedChangeListener((button, checked) -> {
				boolean any = false;
				for (MaterialCheckBox one : boxes) {
					any |= one.isChecked();
				}
				add.setEnabled(any && look.taken() == null);
			});
			boxes.add(box);
			files.addView(box, LinearLayout.LayoutParams.MATCH_PARENT,
					LinearLayout.LayoutParams.WRAP_CONTENT);
		}
		add.setEnabled(look.taken() == null);
		BottomSheetDialog dialog = new BottomSheetDialog(context);
		view.findViewById(R.id.library_cancel).setOnClickListener(v ->
				dialog.dismiss());
		add.setOnClickListener(v -> {
			List<String> checked = new ArrayList<>();
			for (int i = 0; i < boxes.size(); ++i) {
				if (boxes.get(i).isChecked()) {
					checked.add(look.files().get(i).file());
				}
			}
			dialog.dismiss();
			chosen.add(checked);
		});
		View inside = view.findViewById(R.id.library_content);
		int bottom = inside.getPaddingBottom();
		ViewCompat.setOnApplyWindowInsetsListener(inside, (v, insets) -> {
			Insets bars = insets.getInsets(
					WindowInsetsCompat.Type.navigationBars());
			v.setPadding(v.getPaddingLeft(), v.getPaddingTop(),
					v.getPaddingRight(), bottom + bars.bottom);
			return insets;
		});
		dialog.setTitle(name);
		dialog.setContentView(view);
		dialog.getBehavior().setSkipCollapsed(true);
		dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
		dialog.show();
		return dialog;
	}

	private static void set(@NonNull View view, CharSequence text) {
		((TextView) view).setText(text);
		view.setVisibility(text != null ? View.VISIBLE : View.GONE);
	}
}
