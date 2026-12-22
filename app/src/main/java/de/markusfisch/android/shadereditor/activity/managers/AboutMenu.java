package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.method.ScrollingMovementMethod;
import android.text.style.ForegroundColorSpan;
import android.text.style.TextAppearanceSpan;
import android.util.TypedValue;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StyleRes;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.Index;

/**
 * The menu of a shader of somebody else, or of an example, the same from
 * a long press on it and from About in the menu of the open one: its
 * name, who made it and its licence once, with its sentence, and what can
 * be done with it.
 * A list in a dialog, so that it scrolls at any font size and a keyboard
 * and TalkBack reach every entry. Names and sentences are only text.
 */
final class AboutMenu {
	enum Entry {
		WALLPAPER, SHARE, FILES, LIKE
	}

	interface Chosen {
		void chosen(@NonNull Entry entry, @NonNull Answer answer);
	}

	/** The menu an entry was chosen in, which stays until it is answered. */
	interface Answer {
		/** Says at the entry chosen that it is being loaded. */
		void loading();

		/**
		 * Closes the menu; whether it was still open, and so whether what
		 * was chosen is still wanted.
		 */
		boolean answered();
	}

	private AboutMenu() {
	}

	/**
	 * What the menu offers: what the site does not have is left out, never
	 * shown grey.
	 */
	@NonNull
	static List<Entry> entries(boolean talk) {
		List<Entry> entries = new ArrayList<>(List.of(Entry.WALLPAPER,
				Entry.SHARE, Entry.FILES));
		if (talk) {
			entries.add(Entry.LIKE);
		}
		return entries;
	}

	/**
	 * Shows the menu of the shader called name by author, with shader its
	 * entry in the list where it has one and licence, "" where it is not
	 * known.
	 */
	static void show(@NonNull Context context, @NonNull String name,
			@NonNull String author, @Nullable Index.Shader shader,
			@NonNull String licence, boolean example, @NonNull Chosen chosen) {
		String under = example
				? context.getString(R.string.nav_example)
				: context.getString(R.string.nav_by, author);
		if (!licence.isEmpty()) {
			under += " · " + (licence.equals("other")
					? context.getString(R.string.about_licence_other)
					: context.getString(R.string.about_licence, licence));
		}
		SpannableStringBuilder title = new SpannableStringBuilder();
		append(context, title, name, com.google.android.material.R.style
				.TextAppearance_Material3_TitleLarge, false);
		append(context, title, "\n" + under, com.google.android.material.R
				.style.TextAppearance_Material3_BodyMedium, true);
		String line = shader != null ? shader.line() : "";
		if (!line.isEmpty()) {
			append(context, title, "\n" + line, com.google.android.material.R
					.style.TextAppearance_Material3_BodyMedium, true);
		}
		show(context, title, entries(shader != null && shader.talk() != null),
				name, shader, chosen);
	}

	private static void show(@NonNull Context context,
			@NonNull CharSequence title, @NonNull List<Entry> entries,
			@NonNull String name, @Nullable Index.Shader shader,
			@NonNull Chosen tapped) {
		CharSequence[] items = new CharSequence[entries.size()];
		for (int i = 0; i < items.length; ++i) {
			items[i] = label(context, entries.get(i), shader);
		}
		MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(
				context).setItems(items, null);
		// The title of a dialog is one line; this one has three.
		TextView head = new TextView(builder.getContext());
		int pad = Math.round(TypedValue.applyDimension(
				TypedValue.COMPLEX_UNIT_DIP, 24,
				context.getResources().getDisplayMetrics()));
		head.setPadding(pad, pad, pad, pad / 3);
		head.setText(title);
		// Large type on a phone held across leaves room for the
		// entries: the header scrolls within a third of the screen.
		head.setMaxHeight(context.getResources().getDisplayMetrics()
				.heightPixels / 3);
		head.setVerticalScrollBarEnabled(true);
		head.setMovementMethod(new ScrollingMovementMethod());
		builder.setCustomTitle(head);
		AlertDialog dialog = builder.show();
		ListView list = dialog.getListView();
		boolean[] waits = new boolean[1];
		// The list is over items: an entry waiting says so in its place.
		list.setOnItemClickListener((parent, view, which, id) -> {
			if (waits[0]) {
				return;
			}
			tapped.chosen(entries.get(which), new Answer() {
				@Override
				public void loading() {
					waits[0] = true;
					items[which] = context.getString(
							R.string.nav_other_loading, name);
					((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
					list.announceForAccessibility(items[which]);
				}

				@Override
				public boolean answered() {
					boolean open = dialog.isShowing();
					dialog.dismiss();
					return open;
				}
			});
		});
	}

	@NonNull
	private static CharSequence label(@NonNull Context context,
			@NonNull Entry entry, @Nullable Index.Shader shader) {
		SpannableStringBuilder sb = new SpannableStringBuilder(switch (entry) {
			case WALLPAPER -> context.getString(R.string.set_as_wallpaper);
			case SHARE -> context.getString(R.string.share_shader);
			case FILES -> context.getString(R.string.about_files);
			case LIKE -> context.getString(R.string.about_like);
		});
		if (entry == Entry.LIKE) {
			append(context, sb, "\n" + context.getResources().getQuantityString(
					R.plurals.about_likes, shader.likes(), shader.likes()),
					com.google.android.material.R.style
							.TextAppearance_Material3_BodySmall, true);
		}
		return sb;
	}

	// quiet: what is said of the line before, in the quieter colour.
	private static void append(@NonNull Context context,
			@NonNull SpannableStringBuilder sb, @NonNull String text,
			@StyleRes int style, boolean quiet) {
		int start = sb.length();
		sb.append(text);
		sb.setSpan(new TextAppearanceSpan(context, style), start, sb.length(),
				Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		if (quiet) {
			sb.setSpan(new ForegroundColorSpan(MaterialColors.getColor(
					context, com.google.android.material.R.attr
							.colorOnSurfaceVariant, 0)), start, sb.length(),
					Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		}
	}
}
