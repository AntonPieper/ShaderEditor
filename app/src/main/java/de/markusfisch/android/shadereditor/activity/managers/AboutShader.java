package de.markusfisch.android.shadereditor.activity.managers;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.text.format.Formatter;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.project.Projects;

/**
 * What the sheet of the open shader offers besides where that is one of
 * somebody else or an example: who made it and its licence, its other
 * version, liking, reporting and hiding it, and taking it off the phone.
 * What the site does not have is left out. Main thread only.
 */
final class AboutShader {
	interface Host {
		/** Another version is open now. */
		void opened(@NonNull Projects.Shown shown);

		/** Take it off the phone. */
		void remove(@NonNull CommunityShaders.Versions versions);

		/** What is hidden is another: search again. */
		void hidden();

		/** Tell message, with Undo where that is not null. */
		void tell(@NonNull String message, @Nullable Runnable undo);
	}

	private final AppCompatActivity activity;
	@Nullable
	private final OtherShaders others;
	private final Host host;
	// What the phone holds of the shader asked about last, or null.
	@Nullable
	private CommunityShaders.Versions versions;
	@Nullable
	private String asked;

	AboutShader(@NonNull AppCompatActivity activity,
			@Nullable OtherShaders others, @NonNull Host host) {
		this.activity = activity;
		this.others = others;
		this.host = host;
	}

	/** Read what is known of the shader called id; found runs after. */
	void look(@NonNull String id, boolean example, @NonNull Runnable found) {
		if (!id.equals(asked)) {
			versions = null;
		}
		asked = id;
		if (others == null) {
			return;
		}
		others.read(() -> {
			if (!id.equals(asked) || activity.isDestroyed()) {
				return;
			}
			found.run();
			if (example) {
				return;
			}
			others.versions(id, read -> {
				if (id.equals(asked) && !activity.isDestroyed()) {
					versions = read;
					found.run();
				}
			});
		});
	}

	/** The sentence of the site's list about id, or null. */
	@Nullable
	String line(@NonNull String id) {
		Index.Shader shader = others != null ? others.find(id) : null;
		return shader != null ? shader.line() : null;
	}

	/**
	 * What there is to do with the shader the site knows by asked, in
	 * groups; version is the checksum of the ZIP open, or null: a licence
	 * is only told where the list's entry is of that.
	 */
	@NonNull
	List<List<Act>> acts(@NonNull String asked, boolean example,
			@Nullable String version) {
		Index.Shader shader = others != null ? others.find(asked) : null;
		// What the list says it is now, also after its author was renamed.
		String id = shader != null ? shader.id() : asked;
		String author = shader != null ? shader.author()
				: id.substring(0, id.indexOf('/'));
		String licence = shader != null && (version == null ||
				version.equals(shader.zip().sha256()))
				? shader.licence() : "";
		CommunityShaders.Versions held = asked.equals(this.asked)
				? versions : null;
		List<List<Act>> groups = new ArrayList<>();
		List<Act> acts = new ArrayList<>();
		String said = licence.isEmpty() ? null : licence.equals("other")
				? activity.getString(R.string.about_licence_other)
				: activity.getString(R.string.about_licence, licence);
		if (!example || said != null) {
			acts.add(new Act(example
					? activity.getString(R.string.nav_examples)
					: activity.getString(R.string.nav_community) + " · " +
							activity.getString(R.string.nav_by, author),
					R.drawable.ic_info, said, false, null));
		}
		// What no list has is only as the phone has it.
		if (shader != null && held != null && held.older() != null) {
			acts.add(held.waits()
					? new Act(activity.getString(R.string.about_open_update),
							R.drawable.ic_history,
							() -> others.openUpdate(id, host::opened))
					: new Act(activity.getString(R.string.about_open_previous),
							R.drawable.ic_history, held.olderChanged()
									? activity.getString(
											R.string.about_has_changes)
									: null, false,
							() -> others.openPrevious(held.older(),
									host::opened)));
		}
		if (shader != null && shader.talk() != null) {
			acts.add(new Act(activity.getString(R.string.about_like),
					R.drawable.ic_like, activity.getResources()
							.getQuantityString(R.plurals.about_likes,
									shader.likes(), shader.likes()), false,
					() -> browse(shader.talk())));
		}
		groups.add(acts);
		if (!example && others != null) {
			groups.add(apart(id, name(shader, id), author));
		}
		if (held != null && others.isRemovable(held)) {
			groups.add(List.of(new Act(activity.getString(
					R.string.about_remove), R.drawable.ic_delete,
					Formatter.formatShortFileSize(activity, held.bytes()),
					true, () -> host.remove(held))));
		}
		return groups;
	}

	@NonNull
	private String name(@Nullable Index.Shader shader, @NonNull String id) {
		// Taken off the site: only the phone has it.
		Index.Shader named = shader != null ? shader : others.dropped(id);
		return named != null ? named.name()
				: id.substring(id.indexOf('/') + 1);
	}

	@NonNull
	private List<Act> apart(@NonNull String id, @NonNull String name,
			@NonNull String author) {
		List<Act> acts = new ArrayList<>();
		String report = others.report(id);
		if (report != null) {
			acts.add(new Act(activity.getString(R.string.about_report, name),
					R.drawable.ic_report, () -> browse(report)));
		}
		acts.add(new Act(activity.getString(R.string.about_hide, name),
				R.drawable.ic_hide, () -> hide(id, name,
						R.string.about_hidden, R.string.about_not_hidden)));
		acts.add(new Act(activity.getString(R.string.about_hide_author,
				author), R.drawable.ic_hide, () -> hide(author, author,
						R.string.about_hidden_author,
						R.string.about_not_hidden_author)));
		return acts;
	}

	// Gone from every list, the search too, once the disk took it; Undo
	// takes back only what this Hide added.
	private void hide(@NonNull String what, @NonNull String name,
			@StringRes int hidden, @StringRes int notHidden) {
		others.hide(what, true, (taken, changed) -> {
			if (activity.isDestroyed()) {
				return;
			}
			host.hidden();
			if (!taken) {
				host.tell(activity.getString(notHidden, name), null);
				return;
			}
			host.tell(activity.getString(hidden, name),
					!changed ? null : () -> others.hide(what, false,
							(back, again) -> {
						if (!activity.isDestroyed()) {
							host.hidden();
						}
					}));
		});
	}

	// Only https leaves the app, as the list was read.
	private void browse(@NonNull String address) {
		try {
			activity.startActivity(new Intent(Intent.ACTION_VIEW,
					Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE));
		} catch (ActivityNotFoundException e) {
			host.tell(activity.getString(R.string.about_no_browser), null);
		}
	}
}
