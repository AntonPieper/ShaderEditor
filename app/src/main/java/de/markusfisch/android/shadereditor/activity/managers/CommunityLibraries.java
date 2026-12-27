package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;

import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.PublishedLibrary;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.project.Projects;

/**
 * The published libraries, one at a time and only when somebody asks: the
 * list is the page's of Add to shader. Main thread only.
 */
final class CommunityLibraries {
	interface Done {
		/** Exactly one of the two is null. */
		void done(@Nullable PublishedLibrary library,
				@Nullable Site.Failure failure);
	}

	/** Fetches a library, or tells that it is not newer than above. */
	interface Fetcher {
		/** Return what ends it: then nobody is told. */
		@NonNull
		default Runnable fetch(@NonNull String id, int above,
				@NonNull Done done) {
			return fetch(id, above, 0, 0, done);
		}

		/** For an update, see {@link Site#library}. */
		@NonNull
		Runnable fetch(@NonNull String id, int above, int base, int to,
				@NonNull Done done);
	}

	private CommunityLibraries() {
	}

	/** Null where nothing may be loaded. */
	@Nullable
	static Fetcher of(@NonNull AppCompatActivity activity,
			@NonNull Projects projects) {
		if (!CommunityHold.isOffered(activity)) {
			return null;
		}
		Handler main = new Handler(Looper.getMainLooper());
		return (id, above, base, to, done) -> {
			Catalog catalog = new ViewModelProvider(activity)
					.get(CommunityHold.class)
					.catalog(activity.getApplicationContext(), projects);
			AtomicBoolean ended = new AtomicBoolean();
			Site.Request[] request = {null};
			// What is stored says where the site is; it asks nobody.
			catalog.read(() -> {
				if (!ended.get()) {
					request[0] = catalog.site().library(id, above, base, to,
							(library, failure) -> main.post(() -> {
								if (!ended.getAndSet(true)) {
									done.done(library, failure);
								}
							}));
				}
			});
			return () -> {
				if (!ended.getAndSet(true) && request[0] != null) {
					request[0].cancel();
				}
			};
		};
	}

	/**
	 * What says why a library cannot be had, of its name and the failure's
	 * own message.
	 */
	@StringRes
	static int why(@NonNull Site.Failure failure) {
		if (failure.needsNewerApp()) {
			return R.string.library_newer_app;
		}
		return switch (failure.why()) {
			case OFFLINE -> R.string.library_offline;
			case GONE -> R.string.library_gone;
			case DAMAGED, CUT_OFF -> R.string.library_damaged;
			case TOO_LARGE, UNUSABLE -> R.string.library_cannot_add;
			default -> R.string.nav_other_failed;
		};
	}
}
