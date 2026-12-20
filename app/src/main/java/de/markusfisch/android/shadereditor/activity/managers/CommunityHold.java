package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModel;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.community.BuiltIn;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Shelf;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.project.AssetProjectFiles;
import de.markusfisch.android.shadereditor.project.Projects;

/**
 * What of Community outlives a rotation: the list shown, the pictures
 * loaded and the threads both are loaded on. Nothing is opened and no
 * thread runs before something is asked for.
 */
public final class CommunityHold extends ViewModel {
	private static final long CACHE = 20L << 20;
	// A request that hangs holds its thread until it times out, so there
	// are a few; pictures have their own, so that they hold up no list.
	private static final int THREADS = 4;
	private static final long IDLE_SECONDS = 30;

	private final ExecutorService disk = threads(1);
	private final ExecutorService network = threads(THREADS);
	private final ExecutorService pictureThreads = threads(THREADS);
	private Catalog catalog;
	private CommunityPictures pictures;

	@NonNull
	Catalog catalog(@NonNull Context context) {
		if (catalog == null) {
			Context app = context.getApplicationContext();
			catalog = new Catalog(() -> {
				Shelf shelf = new Shelf(
						new File(app.getCacheDir(), "community"),
						new File(app.getNoBackupFilesDir(), "community"),
						CACHE, System::currentTimeMillis);
				return new Catalog.Opened(
						new Site(BuiltIn.HOME, shelf, network), shelf,
						BuiltIn.of(BuiltIn.HOME, AssetProjectFiles.of(
								app.getAssets(), Projects.EXAMPLES)));
			}, disk, new Handler(Looper.getMainLooper())::post);
		}
		return catalog;
	}

	@NonNull
	CommunityPictures pictures(@NonNull Context context) {
		if (pictures == null) {
			pictures = new CommunityPictures(context, catalog(context),
					pictureThreads);
		}
		return pictures;
	}

	@Override
	protected void onCleared() {
		if (catalog != null) {
			catalog.leave();
		}
		if (pictures != null) {
			pictures.stop();
		}
		disk.shutdownNow();
		network.shutdownNow();
		pictureThreads.shutdownNow();
	}

	@NonNull
	private static ExecutorService threads(int count) {
		ThreadPoolExecutor threads = new ThreadPoolExecutor(count, count,
				IDLE_SECONDS, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
		threads.allowCoreThreadTimeOut(true);
		return threads;
	}
}
