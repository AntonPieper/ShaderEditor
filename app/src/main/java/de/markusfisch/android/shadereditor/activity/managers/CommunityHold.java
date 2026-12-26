package de.markusfisch.android.shadereditor.activity.managers;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModel;

import java.io.IOException;
import java.net.URI;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;

import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Link;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.community.SiteTrust;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.project.Projects;

/**
 * What of the shaders of other people outlives a screen made again: the
 * list and what was asked of it, so that nothing in it moves, its pictures
 * and the threads both are loaded on. Nothing is opened before something
 * is asked for.
 */
public final class CommunityHold extends ViewModel {
	/** The top of the site, whose pages a link may name. */
	public static final URI HOME = URI.create(
			"https://antonpieper.github.io/shadereditor-community/");

	// A request that hangs holds its thread until it times out: pictures,
	// of which there are many, have a few of their own.
	private final ExecutorService threads = ending(
			Executors.newCachedThreadPool());
	private final ExecutorService few = ending(
			Executors.newFixedThreadPool(4));
	final CommunityPictures pictures = new CommunityPictures(few,
			new CommunityPictures.Returning() {
				@Override
				public void listen(@NonNull Runnable back) {
					listenForNetwork(back);
				}

				@Override
				public void stop() {
					stopListening();
				}
			});
	private ConnectivityManager network;
	@Nullable
	private ConnectivityManager.NetworkCallback returned;
	// The names of the examples that come with the app, of every subject.
	volatile Set<String> names = Set.of();
	// The session of the examples, whose levels list the others too.
	@Nullable
	String examples;
	// What each example says, by its folder, or null before it is read, and
	// what the screen there is then does with it.
	@Nullable
	Map<String, Set<String>> words;
	boolean reading;
	Runnable read = () -> {
	};
	// Whether all that is new is shown, not the first of it.
	boolean allNew;
	// Whether the site was asked for since somebody last looked. Kept, as
	// a screen made again is no look.
	boolean asked;
	// What the last reload brought, until somebody looks anew.
	@Nullable
	Came answered;
	// The id of the shader a link named, until it is opened or not to be
	// had: a screen made again goes on with it.
	final Link.Held linked = new Link.Held();
	private Catalog catalog;
	// What was taken off the phone while its message with Undo stands: a
	// screen made again says it anew.
	@Nullable
	Left left;

	record Came(int listed, int updates) {
	}

	// closed: what Undo opens again, or null.
	record Left(List<CommunityShaders.Versions> going, String said,
			@Nullable NavigationDrawer.Closed closed) {
	}

	// An answer that comes when the screen is gone may ask for the next file:
	// then nobody waits for that, and it is no error.
	@NonNull
	private static ExecutorService ending(@NonNull ExecutorService threads) {
		((ThreadPoolExecutor) threads).setRejectedExecutionHandler(
				new ThreadPoolExecutor.DiscardPolicy());
		return threads;
	}

	/** Whether anything may be loaded: a release has no such permission. */
	public static boolean isOffered(@NonNull Context context) {
		return ContextCompat.checkSelfPermission(context,
				Manifest.permission.INTERNET) ==
				PackageManager.PERMISSION_GRANTED;
	}

	@NonNull
	public Catalog catalog(@NonNull Context app, @NonNull Projects projects) {
		if (catalog == null) {
			Resources resources = app.getResources();
			network = app.getSystemService(ConnectivityManager.class);
			catalog = new Catalog(() -> {
				Set<String> found = new HashSet<>();
				try {
					for (String subject : Explore.SUBJECTS) {
						found.addAll(Arrays.asList(resources.getAssets().list(
								Projects.EXAMPLES + "/" + subject)));
					}
				} catch (IOException e) {
					// The app has none.
				}
				names = found;
				return new Catalog.Opened(new Site(HOME, projects.shelf(),
						threads, new SiteTrust(resources)), projects.shelf(),
						() -> CommunityShaders.names(projects.sessions(),
								projects.shelf()));
			}, () -> isConnected(network), threads,
					new Handler(Looper.getMainLooper())::post);
		}
		return catalog;
	}

	// Not whether the network is validated: one that blocks the server
	// asked for that would count as none. Only what needs INTERNET gets
	// here, and the debug manifest asks for both.
	@SuppressLint("MissingPermission")
	private static boolean isConnected(@NonNull ConnectivityManager network) {
		try {
			NetworkCapabilities active = network.getNetworkCapabilities(
					network.getActiveNetwork());
			// Up to Android 8 a VPN may carry traffic without saying
			// INTERNET.
			return active != null && (active.hasCapability(
					NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
					active.hasTransport(NetworkCapabilities.TRANSPORT_VPN));
		} catch (SecurityException e) {
			// A bug of Android 11 throws it here now and then.
			return true;
		}
	}

	@SuppressLint("MissingPermission")
	private void listenForNetwork(@NonNull Runnable back) {
		returned = new ConnectivityManager.NetworkCallback() {
			// Those there without being validated, as before a sign-in.
			private final Set<Network> unvalidated = new HashSet<>();

			@Override
			public void onCapabilitiesChanged(@NonNull Network network,
					@NonNull NetworkCapabilities capabilities) {
				if (!capabilities.hasCapability(
						NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
					unvalidated.add(network);
				} else if (unvalidated.remove(network)) {
					back.run();
				}
			}

			@Override
			public void onAvailable(@NonNull Network available) {
				back.run();
			}
		};
		try {
			network.registerNetworkCallback(new NetworkRequest.Builder()
					.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
					.build(), returned);
		} catch (SecurityException e) {
			// The same bug of Android 11: the rows stay as they are.
			returned = null;
		}
	}

	private void stopListening() {
		if (returned != null) {
			network.unregisterNetworkCallback(returned);
			returned = null;
		}
	}

	@Override
	protected void onCleared() {
		pictures.forget();
		threads.shutdownNow();
		few.shutdownNow();
	}
}
