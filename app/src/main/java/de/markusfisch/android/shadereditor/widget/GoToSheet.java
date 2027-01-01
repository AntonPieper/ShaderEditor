package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;

/**
 * Go to, in a sheet above the keyboard: one field over the declarations
 * of the file, its functions first, and of the files it includes. A name
 * narrows the list, the best match first, a number goes to that line, and
 * Enter takes the first row.
 */
public final class GoToSheet {
	public interface Go {
		void go(@NonNull Row row);
	}

	// A declaration, a heading over some of the file's or over an included
	// file's, which is its path, or a line. file is null for this one; line
	// is from 0, -1 when not known.
	public record Row(@NonNull Kind kind, @Nullable String file,
			@NonNull String name, @NonNull String parameters, int line) {
		public enum Kind {DECLARATION, HEADING, LINE}
	}

	// Under this height the sheet is low, see compact; from this width on
	// a low one has its rows in two columns.
	private static final int LOW_DP = 300;
	private static final int WIDE_DP = 480;

	private final BottomSheetDialog dialog;
	private final Adapter adapter;

	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	public GoToSheet(@NonNull Context context, @NonNull List<Row> outline,
			@NonNull String folder, @NonNull Text text, @NonNull Typeface font,
			@NonNull Go go) {
		View view = LayoutInflater.from(context).inflate(R.layout.sheet_go_to,
				null);
		dialog = new BottomSheetDialog(context);
		adapter = new Adapter(font, folder, MaterialColors.getColor(view,
				androidx.appcompat.R.attr.colorPrimary),
				MaterialColors.getColor(view, com.google.android.material.R
						.attr.colorOnSurfaceVariant), row -> {
			dialog.dismiss();
			go.go(row);
		});
		RecyclerView list = view.findViewById(R.id.go_to_list);
		GridLayoutManager columns = new GridLayoutManager(context, 1);
		list.setLayoutManager(columns);
		list.setAdapter(adapter);
		EditText field = view.findViewById(R.id.go_to_field);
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
				adapter.show(narrow(outline, s.toString(), text),
						s.toString().trim());
				list.scrollToPosition(0);
			}
		});
		field.setOnEditorActionListener((v, action, event) -> {
			if (action == EditorInfo.IME_ACTION_GO || (event != null &&
					event.getKeyCode() == KeyEvent.KEYCODE_ENTER &&
					event.getAction() == KeyEvent.ACTION_DOWN)) {
				Row first = adapter.first();
				if (first != null) {
					dialog.dismiss();
					go.go(first);
				}
				return true;
			}
			return false;
		});
		adapter.show(outline, "");
		dialog.setContentView(view);
		BottomSheetBehavior<?> behavior = dialog.getBehavior();
		behavior.setSkipCollapsed(true);
		behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
		// From 8 dp under the status bar down to the keyboard, which the
		// window makes room for, so that the list is never under either.
		float density = context.getResources().getDisplayMetrics().density;
		int gap = Math.round(8 * density);
		View handle = view.findViewById(R.id.go_to_handle);
		int[] top = new int[1];
		ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
			top[0] = insets.getInsets(WindowInsetsCompat.Type.statusBars())
					.top;
			v.setPadding(v.getPaddingLeft(), v.getPaddingTop(),
					v.getPaddingRight(),
					SystemBarMetrics.navigationInset(insets));
			return insets;
		});
		// What the sheet has above the keyboard is what is left of its height
		// once the window or the sheet has made room for it, on any Android:
		// a window that is low there gives up the handle, the gap and the
		// paddings, 8 dp of the field and the headings, so that rows show.
		boolean[] low = new boolean[1];
		compact(false, handle, field, list, density);
		view.addOnLayoutChangeListener((v, left, t, right, bottom, oldLeft,
				oldTop, oldRight, oldBottom) -> {
			// Without the gap it got for being low, or it would take turns.
			boolean now = bottom - t - (low[0] ? gap : 0) < LOW_DP * density;
			if (now != low[0]) {
				low[0] = now;
				compact(now, handle, field, list, density);
				adapter.setLow(now);
			}
			columns.setSpanCount(low[0] && right - left >= WIDE_DP * density
					? 2 : 1);
		});
		dialog.setOnShowListener(d -> {
			View sheet = (View) view.getParent();
			View parent = (View) sheet.getParent();
			parent.addOnLayoutChangeListener((p, left, t, right, bottom,
					oldLeft, oldTop, oldRight, oldBottom) -> {
				int height = bottom - t - top[0] - (low[0] ? 0 : gap);
				if (sheet.getLayoutParams().height != height) {
					sheet.getLayoutParams().height = height;
					sheet.post(sheet::requestLayout);
				}
			});
			parent.requestLayout();
			field.requestFocus();
		});
		if (dialog.getWindow() != null) {
			dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams
					.SOFT_INPUT_STATE_ALWAYS_VISIBLE |
					WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
		}
	}

	// The window is low: the field is 40 dp tall, the list rests on it.
	private static void compact(boolean low, @NonNull View handle,
			@NonNull EditText field, @NonNull RecyclerView list,
			float density) {
		handle.setVisibility(low ? View.GONE : View.VISIBLE);
		field.setMinHeight(Math.round((low ? 40 : 48) * density));
		ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams)
				list.getLayoutParams();
		params.topMargin = Math.round((low ? 0 : 8) * density);
		list.setPadding(0, 0, 0, Math.round((low ? 0 : 8) * density));
	}

	public void show() {
		dialog.show();
	}

	/** The screen goes: the sheet goes with it. */
	public void close() {
		dialog.dismiss();
	}

	// The file's declarations as the programs that compile it see them
	// where scope tells, else as known tells, under headings: functions,
	// values, types; then each included file's, paths in order, in the same
	// order. A macro that stands for nothing, as an include guard, is not
	// listed.
	@NonNull
	public static List<Row> outline(@NonNull Knowledge known,
			@NonNull Text text, @NonNull Knowledge.Scope scope,
			@NonNull String folder, @NonNull String... headings) {
		List<Row> rows = new ArrayList<>();
		List<List<Row>> own = groups();
		List<Knowledge.Symbol> compiled = scope.compiled();
		for (Knowledge.Symbol symbol : compiled != null ? compiled
				: known.symbols()) {
			if (!isFlag(symbol)) {
				own.get(group(symbol)).add(row(symbol.in(null), compiled != null
						? scope.line(symbol)
						: text.lineOf(Math.max(0, Math.min(symbol.start(),
								text.length())))));
			}
		}
		for (int i = 0; i < own.size(); ++i) {
			if (!own.get(i).isEmpty()) {
				rows.add(new Row(Row.Kind.HEADING, null, headings[i], "", -1));
				rows.addAll(own.get(i));
			}
		}
		Map<String, List<List<Row>>> files = new TreeMap<>();
		for (Knowledge.Symbol symbol : scope.declarations()) {
			if (symbol.file() == null || isFlag(symbol)) {
				continue;
			}
			List<List<Row>> declared = files.get(symbol.file());
			if (declared == null) {
				declared = groups();
				files.put(symbol.file(), declared);
			}
			declared.get(group(symbol)).add(row(symbol, scope.line(symbol)));
		}
		for (Map.Entry<String, List<List<Row>>> file : files.entrySet()) {
			rows.add(new Row(Row.Kind.HEADING, file.getKey(),
					inFolder(file.getKey(), folder), "", -1));
			for (List<Row> group : file.getValue()) {
				Collections.sort(group, (a, b) -> Integer.compare(a.line(),
						b.line()));
				rows.addAll(group);
			}
		}
		return rows;
	}

	// For functions, values and types, as group tells.
	@NonNull
	private static List<List<Row>> groups() {
		return List.of(new ArrayList<>(), new ArrayList<>(),
				new ArrayList<>());
	}

	private static int group(@NonNull Knowledge.Symbol symbol) {
		return isCalled(symbol) ? 0
				: symbol.kind() == Knowledge.Kind.TYPE ? 2 : 1;
	}

	@NonNull
	private static String inFolder(@NonNull String path,
			@NonNull String folder) {
		return path.startsWith(folder) ? path.substring(folder.length())
				: path;
	}

	// A number gives its one line; else of all files the name that is
	// typed, then those that start with it, then those that contain it, in
	// any case, without headings.
	@NonNull
	public static List<Row> narrow(@NonNull List<Row> outline,
			@NonNull String typed, @NonNull Text text) {
		String query = typed.trim().toLowerCase(Locale.ROOT);
		if (query.isEmpty()) {
			return outline;
		} else if (isNumber(query)) {
			int line = query.length() > 9
					? text.lineCount() - 1
					: Math.max(0, Math.min(Integer.parseInt(query),
					text.lineCount()) - 1);
			return List.of(new Row(Row.Kind.LINE, null,
					text.line(line).trim(), "", line));
		}
		List<Row> rows = new ArrayList<>();
		List<Row> starting = new ArrayList<>();
		List<Row> containing = new ArrayList<>();
		for (Row row : withoutHeadings(outline)) {
			String name = row.name().toLowerCase(Locale.ROOT);
			if (name.equals(query)) {
				rows.add(row);
			} else if (name.startsWith(query)) {
				starting.add(row);
			} else if (name.contains(query)) {
				containing.add(row);
			}
		}
		rows.addAll(starting);
		rows.addAll(containing);
		return rows;
	}

	@NonNull
	private static List<Row> withoutHeadings(@NonNull List<Row> rows) {
		List<Row> left = new ArrayList<>();
		for (Row row : rows) {
			if (row.kind() != Row.Kind.HEADING) {
				left.add(row);
			}
		}
		return left;
	}

	@NonNull
	private static Row row(@NonNull Knowledge.Symbol symbol, int line) {
		String parameters = "";
		if (isCalled(symbol)) {
			StringBuilder sb = new StringBuilder("(");
			for (Knowledge.Symbol part : symbol.parts()) {
				if (sb.length() > 1) {
					sb.append(", ");
				}
				sb.append(part.name());
			}
			parameters = sb.append(')').toString();
		}
		return new Row(Row.Kind.DECLARATION, symbol.file(), symbol.name(),
				parameters, line);
	}

	// A function, or a macro that takes something.
	private static boolean isCalled(@NonNull Knowledge.Symbol symbol) {
		return symbol.kind() == Knowledge.Kind.FUNCTION ||
				(symbol.kind() == Knowledge.Kind.MACRO &&
						symbol.detail().contains(symbol.name() + "("));
	}

	// A macro that stands for nothing.
	public static boolean isFlag(@NonNull Knowledge.Symbol symbol) {
		return symbol.kind() == Knowledge.Kind.MACRO &&
				symbol.detail().trim().endsWith(symbol.name());
	}

	private static boolean isNumber(@NonNull String s) {
		for (int i = s.length(); i-- > 0; ) {
			if (s.charAt(i) < '0' || s.charAt(i) > '9') {
				return false;
			}
		}
		return true;
	}

	private static final class Adapter
			extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
		private final Typeface font;
		private final String folder;
		private final int typedColor;
		private final int dimColor;
		private final Go go;
		@NonNull
		private List<Row> all = Collections.emptyList();
		@NonNull
		private List<Row> rows = Collections.emptyList();
		private boolean low;
		@NonNull
		private String typed = "";

		private Adapter(@NonNull Typeface font, @NonNull String folder,
				int typedColor, int dimColor, @NonNull Go go) {
			this.font = font;
			this.folder = folder;
			this.typedColor = typedColor;
			this.dimColor = dimColor;
			this.go = go;
		}

		@SuppressLint("NotifyDataSetChanged")
		private void show(@NonNull List<Row> rows, @NonNull String typed) {
			all = rows;
			this.rows = low ? withoutHeadings(rows) : rows;
			this.typed = typed;
			notifyDataSetChanged();
		}

		// A low window has no room for headings.
		private void setLow(boolean low) {
			this.low = low;
			show(all, typed);
		}

		// The file of a row no heading tells it of, or "".
		@NonNull
		private String file(@NonNull Row row) {
			return row.file() != null && (low || !typed.isEmpty())
					? inFolder(row.file(), folder) : "";
		}

		@Nullable
		private Row first() {
			for (Row row : rows) {
				if (row.kind() != Row.Kind.HEADING) {
					return row;
				}
			}
			return null;
		}

		@Override
		public int getItemViewType(int position) {
			return rows.get(position).kind() == Row.Kind.HEADING ? 1 : 0;
		}

		@Override
		public int getItemCount() {
			return rows.size();
		}

		@NonNull
		@Override
		public RecyclerView.ViewHolder onCreateViewHolder(
				@NonNull ViewGroup parent, int type) {
			View view = LayoutInflater.from(parent.getContext()).inflate(
					type == 1 ? R.layout.row_go_to_heading : R.layout.row_go_to,
					parent, false);
			if (type == 1) {
				return new RecyclerView.ViewHolder(view) {
				};
			}
			((TextView) view.findViewById(R.id.go_to_name)).setTypeface(font);
			((TextView) view.findViewById(R.id.go_to_file)).setTypeface(font);
			return new RecyclerView.ViewHolder(view) {
			};
		}

		@Override
		public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,
				int position) {
			Row row = rows.get(position);
			View view = holder.itemView;
			if (row.kind() == Row.Kind.HEADING) {
				((TextView) view).setText(row.name());
				ViewCompat.setAccessibilityHeading(view, true);
				return;
			}
			TextView label = view.findViewById(R.id.go_to_label);
			TextView name = view.findViewById(R.id.go_to_name);
			TextView line = view.findViewById(R.id.go_to_line);
			Context context = view.getContext();
			boolean isLine = row.kind() == Row.Kind.LINE;
			label.setVisibility(isLine ? View.VISIBLE : View.GONE);
			line.setVisibility(isLine || row.line() < 0
					? View.GONE
					: View.VISIBLE);
			if (isLine) {
				label.setText(context.getString(R.string.go_to_line_row,
						row.line() + 1));
				name.setText(row.name());
			} else {
				name.setText(spans(row));
				line.setText(String.valueOf(row.line() + 1));
			}
			// The name, then its line in words, then its file.
			String file = file(row);
			TextView path = view.findViewById(R.id.go_to_file);
			path.setText(file);
			path.setVisibility(file.isEmpty() ? View.GONE : View.VISIBLE);
			name.setMaxLines(file.isEmpty() ? 2 : 1);
			view.setContentDescription(isLine || row.line() < 0
					? null
					: row.name() + row.parameters() + ", " +
					context.getString(R.string.go_to_line_row,
							row.line() + 1) +
					(file.isEmpty() ? "" : ", " + file));
			view.setOnClickListener(v -> go.go(row));
		}

		// The name, the part typed in the accent, then the parameters
		// dimmed.
		@NonNull
		private CharSequence spans(@NonNull Row row) {
			String name = row.name();
			SpannableString s = new SpannableString(name + row.parameters());
			int at = typed.isEmpty()
					? -1
					: name.toLowerCase(Locale.ROOT).indexOf(
					typed.toLowerCase(Locale.ROOT));
			if (at > -1) {
				s.setSpan(new ForegroundColorSpan(typedColor), at,
						at + typed.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			}
			if (!row.parameters().isEmpty()) {
				s.setSpan(new ForegroundColorSpan(dimColor), name.length(),
						s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			}
			return s;
		}
	}
}
