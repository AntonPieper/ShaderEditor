package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.navigation.ImageDecode;

/**
 * The pictures of Community's shaders, small as a row shows them, loaded
 * while their rows are shown: what is stored first, the site only when
 * the list shown may ask it. A picture has its checksum in its address,
 * so one that is no picture is not asked for twice; one that could not
 * be had for now is, when its row is shown again. Call it on the main
 * thread.
 */
final class CommunityPictures {
	private static final class Wait {
		private Runnable ready;
		private boolean wanted = true;
		private Site.Request request;
	}

	private final LruCache<String, Bitmap> kept =
			new LruCache<>(ImageFaces.KEPT) {
				@Override
				protected int sizeOf(String url, Bitmap bitmap) {
					return bitmap.getByteCount();
				}
			};
	private final Set<String> broken = new HashSet<>();
	private final Map<String, Wait> waiting = new HashMap<>();
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Catalog catalog;
	private final Executor threads;
	private final int side;
	// The site of the list shown, asked on threads of its own.
	@Nullable
	private Site site;

	CommunityPictures(@NonNull Context context, @NonNull Catalog catalog,
			@NonNull Executor threads) {
		this.catalog = catalog;
		this.threads = threads;
		side = context.getResources().getDimensionPixelSize(
				R.dimen.se_thumbnail);
	}

	/** The picture at url, or null while it is not loaded. */
	@Nullable
	Bitmap get(@NonNull String url) {
		return kept.get(url);
	}

	/**
	 * Load the picture at url; ready is called when it is there, unless
	 * it was no longer wanted by then.
	 */
	void want(@NonNull String url, @NonNull Runnable ready) {
		Wait known = waiting.get(url);
		if (known != null) {
			known.ready = ready;
			known.wanted = true;
			return;
		}
		Site from = site();
		if (from == null || broken.contains(url) || kept.get(url) != null) {
			return;
		}
		Wait wait = new Wait();
		wait.ready = ready;
		waiting.put(url, wait);
		URI address = URI.create(url);
		// While the site cannot be reached each would wait for it in vain.
		if (catalog.asks() && catalog.failure() == null) {
			wait.request = from.get(address, Site.Kind.PICTURE,
					(got, failure) -> loaded(url, wait, got,
							failure != null && isForGood(failure)));
		} else {
			threads.execute(() -> loaded(url, wait, from.stored(address),
					false));
		}
	}

	/** The row of the picture at url is not shown anymore. */
	void unwant(@NonNull String url) {
		Wait wait = waiting.get(url);
		if (wait == null) {
			return;
		}
		wait.wanted = false;
		// A list that is made again lets a row go and shows it again at
		// once: what is loading goes on then.
		handler.post(() -> {
			if (!wait.wanted && waiting.get(url) == wait) {
				waiting.remove(url);
				cancel(wait);
			}
		});
	}

	/** Nothing asked for is wanted anymore. */
	void stop() {
		for (Wait wait : waiting.values()) {
			cancel(wait);
		}
		waiting.clear();
	}

	private static void cancel(@NonNull Wait wait) {
		if (wait.request != null) {
			wait.request.cancel();
		}
	}

	@Nullable
	private Site site() {
		Site shown = catalog.site();
		if (shown != null && (site == null ||
				!site.root().equals(shown.root()))) {
			site = new Site(shown.root(), catalog.shelf(), threads);
		}
		return site;
	}

	// The site answered, and will answer the same again.
	private static boolean isForGood(@NonNull Site.Failure failure) {
		return switch (failure.why()) {
			case STATUS, TOO_LARGE, REFUSED -> true;
			default -> false;
		};
	}

	// Off the main thread.
	private void loaded(@NonNull String url, @NonNull Wait wait,
			@Nullable Site.Got got, boolean isGone) {
		Bitmap bitmap = got != null ? decode(got.bytes()) : null;
		handler.post(() -> {
			if (bitmap != null) {
				kept.put(url, bitmap);
			} else if (got != null || isGone) {
				broken.add(url);
			}
			if (waiting.get(url) != wait) {
				return;
			}
			waiting.remove(url);
			if (bitmap != null && wait.wanted) {
				wait.ready.run();
			}
		});
	}

	// What the header says is looked at before anything is decoded.
	@Nullable
	private Bitmap decode(@NonNull byte[] bytes) {
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inJustDecodeBounds = true;
		BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
		options.inSampleSize = ImageDecode.filling(options.outWidth,
				options.outHeight, side);
		if (options.inSampleSize == 0) {
			return null;
		}
		options.inJustDecodeBounds = false;
		return BitmapFactory.decodeByteArray(bytes, 0, bytes.length,
				options);
	}
}
