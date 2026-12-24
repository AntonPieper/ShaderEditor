package de.markusfisch.android.shadereditor.activity.managers;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.net.URI;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.navigation.ImageDecode;

/**
 * The pictures of other people's shaders, as small as a tile shows them,
 * loaded while their rows are shown. A picture has its checksum in its
 * address: one that is stored is not asked for again, and one that is no
 * picture is not decoded twice. Call it on the main thread.
 */
final class CommunityPictures {
	// What is run when the picture is there, and whether only the phone may
	// be asked for it.
	private record Wish(@NonNull Runnable ready, boolean stored) {
	}

	// One picture may be in two rows, in a folder and as itself, and in the
	// sheet: each has its own wish.
	private static final class Wait {
		private final Map<Object, Wish> wishes = new LinkedHashMap<>();
		private Site.Request request;
		private boolean stored;

		private boolean asksSite() {
			for (Wish wish : wishes.values()) {
				if (!wish.stored) {
					return true;
				}
			}
			return false;
		}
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

	CommunityPictures(@NonNull Executor threads) {
		this.threads = threads;
	}

	/** The picture at url, or null while it is not loaded. */
	@Nullable
	Bitmap get(@NonNull String url) {
		return kept.get(url);
	}

	/**
	 * Load the picture at url of site, to fill a place width pixels wide;
	 * ready is called when it is there, unless who, who has one wish for
	 * it, wanted it no longer. Where stored is set, only the phone is asked.
	 */
	void want(@NonNull Site site, @NonNull String url, @NonNull Object who,
			int width, boolean stored, @NonNull Runnable ready) {
		if (broken.contains(url)) {
			return;
		}
		Wait wait = waits.get(url);
		boolean asks = wait == null;
		if (asks) {
			wait = new Wait();
			waits.put(url, wait);
		}
		wait.wishes.put(who, new Wish(ready, stored));
		if (asks) {
			ask(site, url, width, wait, stored);
		}
	}

	private void ask(@NonNull Site site, @NonNull String url, int width,
			@NonNull Wait wait, boolean stored) {
		wait.stored = stored;
		wait.request = (stored ? site.stored() : site).on(threads).get(
				URI.create(url), Site.Kind.PICTURE, (got, failure) -> {
			Bitmap bitmap = got != null ? decode(got.bytes(), width) : null;
			handler.post(() -> {
				if (got == null && waits.get(url) == wait && wait.stored &&
						wait.asksSite()) {
					// The phone lacks it, and one who joined asks further.
					ask(site, url, width, wait, false);
				} else {
					loaded(url, wait, got != null, bitmap);
				}
			});
		});
	}

	private void loaded(@NonNull String url, @NonNull Wait wait,
			boolean there, @Nullable Bitmap bitmap) {
		if (bitmap != null) {
			kept.put(url, bitmap);
		} else if (there) {
			broken.add(url);
		}
		if (waits.get(url) == wait) {
			waits.remove(url);
			if (bitmap != null) {
				for (Wish wish : wait.wishes.values()) {
					wish.ready.run();
				}
			}
		}
	}

	/** Who does not show the picture at url anymore. */
	void unwant(@NonNull String url, @NonNull Object who) {
		Wait wait = waits.get(url);
		if (wait != null && wait.wishes.remove(who) != null) {
			// A list that is made again lets its rows go and shows them
			// again at once: what is loading goes on then.
			handler.post(() -> {
				if (wait.wishes.isEmpty() && waits.get(url) == wait) {
					waits.remove(url);
					wait.request.cancel();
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
