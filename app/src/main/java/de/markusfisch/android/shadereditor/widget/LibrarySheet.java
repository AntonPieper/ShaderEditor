package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;

/**
 * What adding a library brings, asked before it is added: the files to
 * include, chosen by their boxes, and the libraries that come with it.
 */
public final class LibrarySheet {
	public interface Chosen {
		void add(@NonNull List<String> files);
	}

	public interface Named {
		void name(@NonNull String name);
	}

	private LibrarySheet() {
	}

	// remove: asked for where the project has the library already.
	// from: where it is from; target: the file the lines go into. The
	// sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	@NonNull
	public static BottomSheetDialog show(@NonNull Context context,
			@NonNull String name, @NonNull String from,
			@NonNull String target, @NonNull LibraryAdding.Look look,
			@NonNull Chosen chosen, @NonNull Runnable remove) {
		View view = LayoutInflater.from(context).inflate(
				R.layout.sheet_library, null);
		((TextView) view.findViewById(R.id.library_name)).setText(name);
		((TextView) view.findViewById(R.id.library_from)).setText(from);
		// A sheet shows no code in other letters, so no marks of it.
		set(view.findViewById(R.id.library_comment), look.comment() == null
				? null : look.comment().replace("`", ""));
		LibraryAdding.Home home = look.home();
		moves(view, home, target);
		if (home != null) {
			StringBuilder libraries = new StringBuilder("lib / " + name);
			for (String needed : look.needed()) {
				libraries.append("\nlib / ").append(needed);
			}
			((TextView) view.findViewById(R.id.library_lib)).setText(libraries);
			((TextView) view.findViewById(R.id.library_add)).setText(
					R.string.library_move_add);
		}
		((TextView) view.findViewById(R.id.library_files_heading)).setText(
				look.there() != null
				? context.getString(R.string.library_already,
						"lib/" + look.there().getFileName())
				: context.getString(R.string.library_files, home != null
						? home.main().getFileName() : target));
		List<String> notes = new ArrayList<>();
		if (!look.needed().isEmpty()) {
			notes.add(context.getString(R.string.library_needed, name) + "\n" +
					String.join(", ", look.needed()));
		}
		for (LibraryAdding.Older older : look.older()) {
			notes.add(older(context, older));
		}
		// A taken name says why nothing can be added.
		set(view.findViewById(R.id.library_needed), look.taken() != null
				? look.taken()
				: notes.isEmpty() ? null : String.join("\n", notes));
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
			if (LibraryAdding.isPass(include.file())) {
				functions.append("\nuniform sampler2D ")
						.append(InsertTexture.name("", include.file()));
			}
			box.setText(include.file() + functions);
			box.setChecked(LibraryAdding.ticked(name, look.entry(),
					include.file()));
			box.setOnCheckedChangeListener((button, checked) -> {
				boolean any = false;
				for (MaterialCheckBox one : boxes) {
					any |= one.isChecked();
				}
				add.setEnabled(any && look.taken() == null);
			});
			boxes.add(box);
			// Its tick comes back with the sheet after a turn.
			box.setId(boxes.size());
			files.addView(box, LinearLayout.LayoutParams.MATCH_PARENT,
					LinearLayout.LayoutParams.WRAP_CONTENT);
		}
		add.setEnabled(look.taken() == null);
		BottomSheetDialog dialog = dialog(context, view, name);
		add.setOnClickListener(v -> {
			// A second tap comes after the sheet was answered.
			if (!dialog.isShowing()) {
				return;
			}
			List<String> checked = new ArrayList<>();
			for (int i = 0; i < boxes.size(); ++i) {
				if (boxes.get(i).isChecked()) {
					checked.add(look.files().get(i).file());
				}
			}
			dialog.dismiss();
			chosen.add(checked);
		});
		View removes = view.findViewById(R.id.library_remove);
		removes.setVisibility(look.there() != null
				? View.VISIBLE : View.GONE);
		removes.setOnClickListener(v -> {
			if (dialog.isShowing()) {
				dialog.dismiss();
				remove.run();
			}
		});
		dialog.show();
		return dialog;
	}

	/** Puts demo into the sheet of show(), under who it is from. */
	public static void demo(@NonNull BottomSheetDialog dialog,
			@NonNull View demo) {
		LinearLayout content = dialog.findViewById(R.id.library_content);
		int at = content.indexOfChild(content.findViewById(
				R.id.library_from)) + 1;
		LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT);
		params.topMargin = content.getResources().getDimensionPixelSize(
				R.dimen.se_margin_screen);
		params.setMarginStart(content.getResources().getDimensionPixelSize(
				R.dimen.se_margin_sheet));
		params.setMarginEnd(params.getMarginStart());
		content.addView(demo, at, params);
	}

	/**
	 * Asks for the name of the library that functions of target go into.
	 *
	 * @param naming the names it cannot have
	 * @param home   where target moves for it, or null
	 */
	@SuppressLint("InflateParams")
	@NonNull
	public static BottomSheetDialog name(@NonNull Context context,
			@NonNull Naming naming, @NonNull String suggested,
			@NonNull String target, @NonNull List<String> functions,
			@Nullable LibraryAdding.Home home, @NonNull Named named) {
		View view = LayoutInflater.from(context).inflate(
				R.layout.sheet_library, null);
		String title = context.getString(R.string.to_library_title);
		((TextView) view.findViewById(R.id.library_name)).setText(title);
		view.findViewById(R.id.library_from).setVisibility(View.GONE);
		view.findViewById(R.id.library_comment).setVisibility(View.GONE);
		moves(view, home, target);
		((TextView) view.findViewById(R.id.library_files_heading)).setText(
				context.getString(R.string.to_library_functions, target));
		TextView list = new TextView(context);
		list.setTextAppearance(com.google.android.material.R.style
				.TextAppearance_Material3_BodyLarge);
		list.setText(String.join("\n", functions));
		((LinearLayout) view.findViewById(R.id.library_files)).addView(list);
		TextInputLayout layout = view.findViewById(R.id.library_new_layout);
		layout.setVisibility(View.VISIBLE);
		EditText field = view.findViewById(R.id.library_new);
		TextView copy = view.findViewById(R.id.library_needed);
		TextView lib = view.findViewById(R.id.library_lib);
		Button move = view.findViewById(R.id.library_add);
		move.setText(R.string.to_library_move);
		NewSheet.follow(field, move, () -> {
			String name = field.getText().toString().trim();
			Naming.Problem problem = naming.check(name);
			String says = NewSheet.describe(context, problem, name);
			layout.setError(says == null || says.isEmpty() ? null : says);
			move.setEnabled(problem == Naming.Problem.NONE);
			copy.setText(context.getString(R.string.to_library_copy, name));
			lib.setText("lib / " + name);
		});
		field.setText(naming.unused(suggested, ""));
		field.selectAll();
		// The buttons stand below what scrolls, so that they are above
		// the keyboard however much the sheet says, as far as that
		// leaves the field its room.
		View buttons = view.findViewById(R.id.library_buttons);
		((ViewGroup) buttons.getParent()).removeView(buttons);
		buttons.setPadding(0, 0, 0, context.getResources()
				.getDimensionPixelSize(R.dimen.se_margin_screen));
		view.findViewById(R.id.library_content).setPadding(0, 0, 0, 0);
		SheetColumn sheet = new SheetColumn(context);
		sheet.addView(view, new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT, 1));
		sheet.addView(buttons);
		BottomSheetDialog dialog = new BottomSheetDialog(context);
		buttons.findViewById(R.id.library_cancel).setOnClickListener(v ->
				dialog.dismiss());
		move.setOnClickListener(v -> {
			// A second tap comes after the sheet was answered.
			if (dialog.isShowing()) {
				dialog.dismiss();
				named.name(field.getText().toString().trim());
			}
		});
		NewSheet.keyboard(dialog, true);
		stand(dialog, sheet, buttons, title);
		dialog.show();
		field.requestFocus();
		return dialog;
	}

	@NonNull
	static String older(@NonNull Context context,
			@NonNull LibraryAdding.Older older) {
		return context.getString(R.string.library_older, older.name(),
				older.has(), older.version());
	}

	// The folder of its own target moves into, or nothing for none.
	private static void moves(@NonNull View view,
			@Nullable LibraryAdding.Home home, @NonNull String target) {
		Context context = view.getContext();
		view.findViewById(R.id.library_move).setVisibility(home != null
				? View.VISIBLE : View.GONE);
		if (home != null) {
			String folder = home.main().getFolder();
			((TextView) view.findViewById(R.id.library_move_heading)).setText(
					context.getString(R.string.library_moves, target));
			((TextView) view.findViewById(R.id.library_folder)).setText(
					folder.substring(folder.lastIndexOf('/') + 1));
			SpannableStringBuilder main = new SpannableStringBuilder();
			lines(main, home.main().getFileName(), context.getString(
					R.string.library_until_now, target));
			if (home.vertex()) {
				lines(main.append('\n'), ShaderLanguage.vertexOf(
						home.main().getFileName()), context.getString(
						R.string.library_until_now,
						ShaderLanguage.vertexOf(target)));
			}
			((TextView) view.findViewById(R.id.library_main)).setText(main);
		}
	}

	// The dialog of a sheet with a library_content and a library_cancel.
	@NonNull
	static BottomSheetDialog dialog(@NonNull Context context,
			@NonNull View view, @NonNull String title) {
		BottomSheetDialog dialog = new BottomSheetDialog(context);
		view.findViewById(R.id.library_cancel).setOnClickListener(v ->
				dialog.dismiss());
		stand(dialog, view, view.findViewById(R.id.library_content), title);
		return dialog;
	}

	// inside: what ends at the bottom of the sheet.
	private static void stand(@NonNull BottomSheetDialog dialog,
			@NonNull View view, @NonNull View inside,
			@NonNull String title) {
		int bottom = inside.getPaddingBottom();
		ViewCompat.setOnApplyWindowInsetsListener(inside, (v, insets) -> {
			v.setPadding(v.getPaddingLeft(), v.getPaddingTop(),
					v.getPaddingRight(),
					bottom + SystemBarMetrics.navigationInset(insets));
			return insets;
		});
		dialog.setTitle(title);
		dialog.setContentView(view);
		dialog.getBehavior().setSkipCollapsed(true);
		dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
	}

	// Adds a line to text, and what is said of it below in smaller print.
	@NonNull
	static SpannableStringBuilder lines(@NonNull SpannableStringBuilder text,
			@NonNull String line, @NonNull String below) {
		text.append(line).append('\n');
		int from = text.length();
		text.append(below);
		text.setSpan(new RelativeSizeSpan(.85f), from, text.length(),
				Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		return text;
	}

	private static void set(@NonNull View view, CharSequence text) {
		((TextView) view).setText(text);
		view.setVisibility(text != null ? View.VISIBLE : View.GONE);
	}
}
