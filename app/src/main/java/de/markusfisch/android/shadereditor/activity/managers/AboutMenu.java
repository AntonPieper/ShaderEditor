package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.text.format.Formatter;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.TextAppearanceSpan;
import android.util.TypedValue;
import android.view.Window;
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
import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Index;

/**
 * The menu of a shader of somebody else, or of an example, the same from
 * a long press on it and from About in the menu of the open one: its
 * name, who made it and its licence once, with its sentence; what can be
 * done with it; apart from that, hiding or reporting it, a step further.
 * A list in a dialog, so that it scrolls at any font size and a keyboard
 * and TalkBack reach every entry. Names and sentences are only text.
 */
final class AboutMenu {
	enum Entry {
		UPDATE, PREVIOUS, WALLPAPER, COPY, SHARE, FILES, LIKE, REMOVE, APART,
		REPORT, HIDE, HIDE_AUTHOR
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
	 * chosen, but Save a copy is copyOpen, the editor's own Save a copy:
	 * the menu is of the shader that is open, and its copy is of what is
	 * seen, unsaved text and all, as the copy the editor offers.
	 */
	@NonNull
	static Chosen ofOpen(@NonNull Runnable copyOpen, @NonNull Chosen chosen) {
		return (entry, answer) -> {
			if (entry != Entry.COPY) {
				chosen.chosen(entry, answer);
			} else if (answer.answered()) {
				copyOpen.run();
			}
		};
	}

	/**
	 * What the menu offers: what the site does not have is left out, never
	 * shown grey, and an example of the app's own is not hidden or
	 * reported. Of one the site dropped, gone, nothing can be asked for.
	 */
	@NonNull
	static List<Entry> entries(boolean example, boolean gone, boolean talk) {
		List<Entry> entries = new ArrayList<>();
		if (!gone) {
			Collections.addAll(entries, Entry.WALLPAPER, Entry.COPY,
					Entry.SHARE, Entry.FILES);
		}
		if (talk) {
			entries.add(Entry.LIKE);
		}
		if (!example) {
			entries.add(Entry.APART);
		}
		return entries;
	}

	/** What Hide or report… offers. */
	@NonNull
	static List<Entry> apart(boolean report) {
		List<Entry> entries = new ArrayList<>();
		if (report) {
			entries.add(Entry.REPORT);
		}
		entries.add(Entry.HIDE);
		entries.add(Entry.HIDE_AUTHOR);
		return entries;
	}

	/**
	 * Shows the menu of the shader called name by author, with shader its
	 * entry in the list where it has one and licence, "" where it is not
	 * known; report says whether it can be reported. versions is what the
	 * phone holds of it, null where that was not asked, and removable
	 * whether that can be removed.
	 */
	static void show(@NonNull Context context, @NonNull String name,
			@NonNull String author, @Nullable Index.Shader shader,
			@NonNull String licence, boolean example, boolean gone,
			boolean report, @Nullable CommunityShaders.Versions versions,
			boolean removable, @NonNull Chosen chosen) {
		String under = example
				? context.getString(R.string.nav_examples)
				: context.getString(R.string.nav_community) + " · " +
						context.getString(R.string.nav_by, author);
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
		List<Entry> entries = entries(example, gone, shader != null &&
				shader.talk() != null);
		// What no list has is only as the phone has it.
		if (shader != null && versions != null && versions.older() != null) {
			entries.add(0, versions.waits() ? Entry.UPDATE : Entry.PREVIOUS);
		}
		if (removable) {
			entries.add(entries.indexOf(Entry.APART), Entry.REMOVE);
		}
		show(context, title, entries, name, author, shader,
				versions != null && versions.olderChanged(),
				removable ? Formatter.formatShortFileSize(context,
						versions.bytes()) : null,
				(entry, answer) -> {
			if (entry == Entry.APART) {
				answer.answered();
				show(context, null, apart(report), name, author, shader,
						false, null, chosen);
			} else {
				chosen.chosen(entry, answer);
			}
		});
	}

	private static void show(@NonNull Context context,
			@Nullable CharSequence title, @NonNull List<Entry> entries,
			@NonNull String name, @NonNull String author,
			@Nullable Index.Shader shader, boolean changed,
			@Nullable String size, @NonNull Chosen tapped) {
		CharSequence[] items = new CharSequence[entries.size()];
		for (int i = 0; i < items.length; ++i) {
			items[i] = label(context, entries.get(i), name, author, shader,
					changed, size);
		}
		MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(
				context).setItems(items, null);
		TextView head = null;
		if (title != null) {
			// The title of a dialog is one line; this one has three.
			head = new TextView(builder.getContext());
			int pad = Math.round(TypedValue.applyDimension(
					TypedValue.COMPLEX_UNIT_DIP, 24,
					context.getResources().getDisplayMetrics()));
			head.setPadding(pad, pad, pad, pad / 3);
			head.setText(title);
		}
		AlertDialog dialog = builder.show();
		ListView list = dialog.getListView();
		BaseAdapter adapter = (BaseAdapter) list.getAdapter();
		// The head is part of the list, not above it: at large type it
		// takes the screen, and all of it and every entry scroll into
		// reach together.
		if (head != null) {
			list.addHeaderView(head, null, false);
			// Said as the title of a dialog is.
			Window window = dialog.getWindow();
			if (window != null) {
				window.setTitle(name);
			}
		}
		boolean[] waits = new boolean[1];
		// The list is over items: an entry waiting says so in its place.
		list.setOnItemClickListener((parent, view, which, id) -> {
			int tappedAt = which - list.getHeaderViewsCount();
			if (waits[0] || tappedAt < 0) {
				return;
			}
			tapped.chosen(entries.get(tappedAt), new Answer() {
				@Override
				public void loading() {
					waits[0] = true;
					items[tappedAt] = context.getString(
							R.string.nav_other_loading, name);
					adapter.notifyDataSetChanged();
					list.announceForAccessibility(items[tappedAt]);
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
			@NonNull Entry entry, @NonNull String name,
			@NonNull String author, @Nullable Index.Shader shader,
			boolean changed, @Nullable String size) {
		SpannableStringBuilder sb = new SpannableStringBuilder(switch (entry) {
			case UPDATE -> context.getString(R.string.about_open_update);
			case PREVIOUS -> context.getString(R.string.about_open_previous);
			case WALLPAPER -> context.getString(R.string.set_as_wallpaper);
			case COPY -> context.getString(R.string.duplicate_shader);
			case SHARE -> context.getString(R.string.share_shader);
			case FILES -> context.getString(R.string.about_files);
			case LIKE -> context.getString(R.string.about_like);
			case REMOVE -> context.getString(R.string.about_remove);
			case APART -> context.getString(R.string.about_apart);
			case REPORT -> context.getString(R.string.about_report, name);
			case HIDE -> context.getString(R.string.about_hide, name);
			case HIDE_AUTHOR -> context.getString(R.string.about_hide_author,
					author);
		});
		String detail = switch (entry) {
			case LIKE -> context.getResources().getQuantityString(
					R.plurals.about_likes, shader.likes(), shader.likes());
			case HIDE, HIDE_AUTHOR -> context.getString(R.string.about_back);
			case REMOVE -> context.getString(R.string.about_remove_size, size);
			case PREVIOUS -> changed
					? context.getString(R.string.about_has_changes)
					: null;
			default -> null;
		};
		if (detail != null) {
			append(context, sb, "\n" + detail, com.google.android.material.R
					.style.TextAppearance_Material3_BodySmall, true);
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
