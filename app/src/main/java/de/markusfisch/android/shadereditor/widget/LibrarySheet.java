package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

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
		void name(@NonNull String name, boolean library);
	}

	/**
	 * What code can go into, a file or a library.
	 *
	 * @param naming    the names it cannot have
	 * @param suggested one it can have
	 * @param moves     what goes there
	 * @param refused   why it cannot be that, or null
	 */
	public record Into(@NonNull Naming naming, @NonNull String suggested,
			@NonNull List<String> moves, @Nullable String refused) {
	}

	private LibrarySheet() {
	}

	// remove: asked for where the project has the library already.
	// from: where it is from; target: the file the lines go into; included:
	// the files of look that target reads already, which get a tick in
	// place of a box; typing: the caret's line holds an unfinished include,
	// which adding takes away. The sheet gives its content a parent only
	// once it is set.
	@SuppressLint("InflateParams")
	@NonNull
	public static BottomSheetDialog show(@NonNull Context context,
			@NonNull String name, @NonNull String from,
			@NonNull String target, @NonNull LibraryAdding.Look look,
			@NonNull Set<String> included, boolean typing,
			@NonNull Chosen chosen, @NonNull Runnable remove) {
		View view = LayoutInflater.from(context).inflate(
				R.layout.sheet_library, null);
		((TextView) view.findViewById(R.id.library_name)).setText(name);
		((TextView) view.findViewById(R.id.library_from)).setText(from);
		comment(view.findViewById(R.id.library_comment), look.comment());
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
				? SaidWords.of(context, look.taken())
				: notes.isEmpty() ? null : String.join("\n", notes));
		LinearLayout files = view.findViewById(R.id.library_files);
		View add = view.findViewById(R.id.library_add);
		List<MaterialCheckBox> boxes = new ArrayList<>();
		for (int i = 0; i < look.files().size(); ++i) {
			LibraryAdding.Include include = look.files().get(i);
			StringBuilder functions = new StringBuilder();
			for (String function : include.functions()) {
				functions.append(functions.length() > 0 ? " " : "\n")
						.append(function).append("()");
			}
			if (LibraryAdding.isPass(include.file())) {
				functions.append("\nuniform sampler2D ")
						.append(InsertTexture.name("", include.file()));
			}
			if (included.contains(include.file())) {
				files.addView(ticked(context, include.file() + functions),
						LinearLayout.LayoutParams.MATCH_PARENT,
						LinearLayout.LayoutParams.WRAP_CONTENT);
				continue;
			}
			MaterialCheckBox box = new MaterialCheckBox(context);
			box.setText(include.file() + functions);
			box.setTag(include.file());
			box.setChecked(include.file().equals(look.entry()));
			box.setOnCheckedChangeListener((button, checked) -> add.setEnabled(
					anyChecked(boxes) && look.taken() == null));
			boxes.add(box);
			// Its tick comes back with the sheet after a turn.
			box.setId(i + 1);
			files.addView(box, LinearLayout.LayoutParams.MATCH_PARENT,
					LinearLayout.LayoutParams.WRAP_CONTENT);
		}
		add.setEnabled(look.taken() == null &&
				(boxes.isEmpty() || anyChecked(boxes)));
		if (look.there() != null && look.needed().isEmpty()) {
			// Nothing to add: the file has all, and no line waits to be
			// taken away.
			if (boxes.isEmpty() && !typing) {
				add.setVisibility(View.GONE);
				((TextView) view.findViewById(R.id.library_cancel)).setText(
						R.string.look_close);
			} else {
				((TextView) add).setText(R.string.library_include);
			}
		}
		BottomSheetDialog dialog = dialog(context, view, name);
		add.setOnClickListener(v -> {
			// A second tap comes after the sheet was answered.
			if (!dialog.isShowing()) {
				return;
			}
			List<String> checked = new ArrayList<>();
			for (MaterialCheckBox box : boxes) {
				if (box.isChecked()) {
					checked.add((String) box.getTag());
				}
			}
			// The file has them all: named, so that what is left of the
			// include typed goes, and what they need comes.
			if (boxes.isEmpty()) {
				for (LibraryAdding.Include include : look.files()) {
					checked.add(include.file());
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

	private static boolean anyChecked(@NonNull List<MaterialCheckBox> boxes) {
		for (MaterialCheckBox box : boxes) {
			if (box.isChecked()) {
				return true;
			}
		}
		return false;
	}

	// The row of a file that is included already: a tick where the box is,
	// its words where those of a box are.
	@NonNull
	private static TextView ticked(@NonNull Context context,
			@NonNull String text) {
		MaterialCheckBox box = new MaterialCheckBox(context);
		Drawable tick = AppCompatResources.getDrawable(context,
				R.drawable.ic_check).mutate();
		DrawableCompat.setTint(tick, MaterialColors.getColor(box,
				androidx.appcompat.R.attr.colorPrimary));
		int in = (int) (4 * context.getResources().getDisplayMetrics().density);
		TextView row = new TextView(context);
		row.setText(text);
		// TalkBack hears no tick.
		row.setContentDescription(text + "\n" +
				context.getString(R.string.library_file_included));
		row.setTextSize(TypedValue.COMPLEX_UNIT_PX, box.getTextSize());
		row.setTextColor(box.getTextColors());
		row.setTypeface(box.getTypeface());
		row.setLetterSpacing(box.getLetterSpacing());
		row.setMinimumHeight(box.getMinimumHeight());
		row.setMinHeight(box.getMinHeight());
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setCompoundDrawablesRelativeWithIntrinsicBounds(tick, null, null,
				null);
		row.setCompoundDrawablePadding(Math.max(0,
				box.getCompoundPaddingStart() - in - tick.getIntrinsicWidth()));
		row.setPaddingRelative(in, box.getPaddingTop(), 0,
				box.getPaddingBottom());
		return row;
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
		// Before Android 7 the dim behind a dialog lies over a surface in
		// it, which is what the demo draws on.
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
			dialog.getWindow().clearFlags(
					WindowManager.LayoutParams.FLAG_DIM_BEHIND);
		}
	}

	/**
	 * Asks whether code of target goes into a file or a library, and for the
	 * name of that.
	 *
	 * @param home where target moves for a library, or null
	 */
	@SuppressLint("InflateParams")
	@NonNull
	public static BottomSheetDialog name(@NonNull Context context,
			@NonNull Into file, @NonNull Into library,
			@NonNull String target, @Nullable LibraryAdding.Home home,
			@NonNull Named named) {
		View view = LayoutInflater.from(context).inflate(
				R.layout.sheet_library, null);
		String title = context.getString(R.string.to_library_title);
		((TextView) view.findViewById(R.id.library_name)).setText(title);
		view.findViewById(R.id.library_from).setVisibility(View.GONE);
		view.findViewById(R.id.library_comment).setVisibility(View.GONE);
		((TextView) view.findViewById(R.id.library_files_heading)).setText(
				context.getString(R.string.to_library_functions, target));
		TextView list = new TextView(context);
		list.setTextAppearance(com.google.android.material.R.style
				.TextAppearance_Material3_BodyLarge);
		((LinearLayout) view.findViewById(R.id.library_files)).addView(list);
		TextInputLayout layout = view.findViewById(R.id.library_new_layout);
		layout.setVisibility(View.VISIBLE);
		EditText field = view.findViewById(R.id.library_new);
		TextView copy = view.findViewById(R.id.library_needed);
		TextView lib = view.findViewById(R.id.library_lib);
		Button move = view.findViewById(R.id.library_add);
		move.setText(R.string.to_library_move);
		ChipGroup kinds = view.findViewById(R.id.library_kind);
		kinds.setVisibility(View.VISIBLE);
		NewSheet.follow(field, move, () -> {
			String name = typed(kinds, field);
			Into into = isLibrary(kinds) ? library : file;
			Naming.Problem problem = into.naming().check(name);
			String says = NewSheet.describe(context, problem, name);
			layout.setError(says == null || says.isEmpty() ? null : says);
			layout.setHelperText(problem != Naming.Problem.NONE ||
					field.getText().toString().trim().equals(name) ? null
					: context.getString(R.string.nav_name_becomes, name));
			move.setEnabled(problem == Naming.Problem.NONE &&
					into.refused() == null);
			copy.setText(into.refused() != null ? into.refused()
					: context.getString(R.string.to_library_copy, name));
			lib.setText("lib / " + name);
		});
		ColorStateList plain = copy.getTextColors();
		Runnable show = () -> {
			boolean is = isLibrary(kinds);
			Into into = is ? library : file;
			boolean goes = into.refused() == null;
			layout.setHint(context.getString(is ? R.string.to_library_name
					: R.string.to_file_name));
			moves(view, is && goes ? home : null, target);
			view.findViewById(R.id.library_files_heading).setVisibility(
					goes ? View.VISIBLE : View.GONE);
			list.setVisibility(goes ? View.VISIBLE : View.GONE);
			list.setText(String.join("\n", into.moves()));
			copy.setVisibility(is ? View.VISIBLE : View.GONE);
			copy.setTextColor(goes ? plain : ColorStateList.valueOf(
					MaterialColors.getColor(copy,
							androidx.appcompat.R.attr.colorError)));
		};
		kinds.setOnCheckedStateChangeListener((group, ids) -> {
			show.run();
			// What was typed stays, but for the ending of a file.
			boolean is = isLibrary(kinds);
			String typed = field.getText().toString().trim();
			suggest(field, typed.equals((is ? file : library).suggested())
					? (is ? library : file).suggested()
					: is ? typed.substring(0, stem(typed)) : typed);
		});
		show.run();
		suggest(field, file.suggested());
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
				named.name(typed(kinds, field), isLibrary(kinds));
			}
		});
		NewSheet.keyboard(dialog, true);
		stand(dialog, sheet, buttons, title);
		dialog.show();
		field.requestFocus();
		return dialog;
	}

	private static boolean isLibrary(@NonNull ChipGroup kinds) {
		return kinds.getCheckedChipId() == R.id.library_kind_library;
	}

	// The name in field, a file's with its ending.
	@NonNull
	private static String typed(@NonNull ChipGroup kinds,
			@NonNull EditText field) {
		String name = field.getText().toString().trim();
		return isLibrary(kinds) ? name : Naming.include(name);
	}

	// name, its stem to be typed over.
	private static void suggest(@NonNull EditText field,
			@NonNull String name) {
		field.setText(name);
		field.setSelection(0, stem(name));
	}

	private static int stem(@NonNull String name) {
		return name.length() - (name.endsWith(ShaderLanguage.INCLUDE)
				? ShaderLanguage.INCLUDE.length() : 0);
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
	static void stand(@NonNull BottomSheetDialog dialog,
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

	// The words of comment, and between them its code, each in a box as a
	// README's is; comment as IncludedNames.commentWithCode says it.
	static void comment(@NonNull LinearLayout into,
			@Nullable String comment) {
		into.setVisibility(comment != null ? View.VISIBLE : View.GONE);
		if (comment == null) {
			return;
		}
		StringBuilder part = new StringBuilder();
		boolean code = false;
		for (String line : (comment + "\n```").split("\n")) {
			if (!line.equals("```")) {
				part.append(part.length() > 0 ? "\n" : "").append(line);
				continue;
			}
			if (part.length() > 0) {
				TextView view = new TextView(into.getContext());
				if (code) {
					MarkdownView.showCode(view, part.toString());
				} else {
					view.setTextAppearance(com.google.android.material.R.style
							.TextAppearance_Material3_BodyLarge);
					// Words show no code in other letters, so no marks of it.
					view.setText(part.toString().replace("`", ""));
				}
				LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(
						LinearLayout.LayoutParams.MATCH_PARENT,
						LinearLayout.LayoutParams.WRAP_CONTENT);
				at.topMargin = into.getChildCount() > 0 ? Math.round(8 * into
						.getResources().getDisplayMetrics().density) : 0;
				into.addView(view, at);
				part.setLength(0);
			}
			code = !code;
		}
	}

	private static void set(@NonNull View view, CharSequence text) {
		((TextView) view).setText(text);
		view.setVisibility(text != null ? View.VISIBLE : View.GONE);
	}
}
