package de.markusfisch.android.shadereditor.activity.managers;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.navigation.ImageDecode;

/**
 * The pictures of other people's shaders, as small as a tile shows them,
 * loaded while their rows are shown. A picture has its checksum in its
 * address: one that is stored is not asked for again, and one that is no
 * picture is not decoded twice. One that could not be had while its row is
 * shown is asked for again when the network is back. Call it on the main
 * thread.
 */
final class CommunityPictures {
	/** Tells when a network comes back. */
	interface Returning {
		/** Run back, on any thread, each time one is there. */
		void listen(@NonNull Runnable back);

		void stop();
	}

	// One picture may be in two rows: in a folder, and as itself.
	private static final class Wait {
		private final List<Runnable> ready = new ArrayList<>();
		private int wanted;
		private Site site;
		private int width;
		// Whether it is asked for again after it could not be had.
		private boolean again;
		// Null while nothing is being loaded.
		private Site.Request request;
		private boolean failed;
		// How often a network was told of when the request began.
		private int told;
	}

	// The tiles of a screen, and those beside it.
	private static final int KEPT = 8 << 20;

	private final LruCache<String, Bitmap> kept = new LruCache<>(KEPT) {
		@Override
		protected int sizeOf(String url, Bitmap bitmap) {
			return bitmap.getByteCount();
		}
	};
	private final Set<String> broken = new HashSet<>();
	private final Map<String, Wait> waits = new HashMap<>();
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Executor threads;

	private final Returning returning;
	// Whether the rows can be seen, and whether returning is listened to.
	private boolean shown = true;
	private boolean listening;
	// How often a network was told of.
	private int told;

	CommunityPictures(@NonNull Executor threads,
			@NonNull Returning returning) {
		this.threads = threads;
		this.returning = returning;
	}

	/** The picture at url, or null while it is not loaded. */
	@Nullable
	Bitmap get(@NonNull String url) {
		return kept.get(url);
	}

	/**
	 * Load the picture at url of site, to fill a place width pixels wide;
	 * ready is called when it is there, unless it was no longer wanted.
	 * again is false for a site that does not ask the network.
	 */
	void want(@NonNull Site site, @NonNull String url, int width,
			boolean again, @NonNull Runnable ready) {
		if (broken.contains(url)) {
			return;
		}
		Wait wait = waits.get(url);
		if (wait == null) {
			wait = new Wait();
			waits.put(url, wait);
		}
		wait.ready.add(ready);
		++wait.wanted;
		if (wait.request == null) {
			wait.site = site;
			wait.width = width;
			wait.again = again;
			ask(url, wait);
		}
	}

	private void ask(@NonNull String url, @NonNull Wait wait) {
		int width = wait.width;
		wait.told = told;
		wait.request = wait.site.on(threads).get(URI.create(url),
				Site.Kind.PICTURE, (got, failure) -> {
			Bitmap bitmap = got != null ? decode(got.bytes(), width) : null;
			handler.post(() -> loaded(url, wait, got != null,
					failure != null && mayPass(failure), bitmap));
		});
	}

	// Whether another network or a later answer may bring what failed: not
	// where the site answered that it has no such file.
	private static boolean mayPass(@NonNull Site.Failure failure) {
		return failure.why() == Site.Failure.Why.OFFLINE ||
				failure.why() == Site.Failure.Why.CUT_OFF ||
				failure.why() == Site.Failure.Why.UNTRUSTED ||
				failure.status() >= 500;
	}

	private void loaded(@NonNull String url, @NonNull Wait wait,
			boolean there, boolean mayPass, @Nullable Bitmap bitmap) {
		if (bitmap != null) {
			kept.put(url, bitmap);
		} else if (there) {
			broken.add(url);
		}
		if (waits.get(url) != wait) {
			return;
		}
		if (mayPass && wait.again) {
			wait.request = null;
			wait.failed = true;
			// A network told of while this ran will not be told of again.
			if (wait.told != told) {
				ask(url, wait);
			}
		} else {
			waits.remove(url);
			if (bitmap != null) {
				for (Runnable ready : wait.ready) {
					ready.run();
				}
			}
		}
		watch();
	}

	/** The rows are out of sight, as with the drawer closed, or back. */
	void shown(boolean shown) {
		this.shown = shown;
		watch();
	}

	/** Their screen is gone: nothing is waited for anymore. */
	void forget() {
		for (Wait wait : waits.values()) {
			if (wait.request != null) {
				wait.request.cancel();
			}
		}
		waits.clear();
		watch();
	}

	// Listens while a failed picture is shown, also while it is asked for
	// again: listening anew would tell of the network there at once.
	private void watch() {
		boolean failed = false;
		for (Wait wait : waits.values()) {
			failed |= wait.failed;
		}
		if (listening != (failed && shown)) {
			listening = !listening;
			if (listening) {
				returning.listen(() -> handler.post(this::again));
			} else {
				returning.stop();
			}
		}
	}

	private void again() {
		if (!listening) {
			return;
		}
		++told;
		for (Map.Entry<String, Wait> entry : waits.entrySet()) {
			Wait wait = entry.getValue();
			if (wait.failed && wait.request == null) {
				ask(entry.getKey(), wait);
			}
		}
	}

	/** A row of the picture at url is not shown anymore. */
	void unwant(@NonNull String url) {
		Wait wait = waits.get(url);
		if (wait != null) {
			--wait.wanted;
			// A list that is made again lets its rows go and shows them
			// again at once: what is loading goes on then.
			handler.post(() -> {
				if (wait.wanted == 0 && waits.get(url) == wait) {
					waits.remove(url);
					if (wait.request != null) {
						wait.request.cancel();
					}
					watch();
				}
			});
		}
	}

	// What the header says is looked at before anything is decoded.
	@Nullable
	private static Bitmap decode(@NonNull byte[] bytes, int width) {
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inJustDecodeBounds = true;
		BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
		options.inSampleSize = ImageDecode.filling(options.outWidth,
				options.outHeight, width);
		if (options.inSampleSize == 0) {
			return null;
		}
		options.inJustDecodeBounds = false;
		Bitmap whole = BitmapFactory.decodeByteArray(bytes, 0, bytes.length,
				options);
		// The site's is as high as a screen; a tile shows its middle.
		int high = whole != null ? whole.getWidth() * 3 / 2 : 0;
		return whole == null || whole.getHeight() <= high
				? whole
				: Bitmap.createBitmap(whole, 0,
						(whole.getHeight() - high) / 2, whole.getWidth(),
						high);
	}
}
