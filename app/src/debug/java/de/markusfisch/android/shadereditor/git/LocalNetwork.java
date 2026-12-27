package de.markusfisch.android.shadereditor.git;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.activity.ComponentActivity;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.util.Consumer;

import org.eclipse.jgit.transport.URIish;

import java.net.InetAddress;
import java.net.URISyntaxException;
import java.net.UnknownHostException;

/**
 * Android 17 lets an app that targets it reach the local network only with
 * ACCESS_LOCAL_NETWORK, and lets a connection without it time out. Git asks
 * for it when an address is one there; what goes elsewhere asks nothing.
 */
@RequiresApi(26)
final class LocalNetwork {
	static final String PERMISSION =
			"android.permission.ACCESS_LOCAL_NETWORK";
	/** The application, once a screen with Git was there. */
	static Context context;

	private LocalNetwork() {
	}

	/** Before anything goes to url, off the main thread. */
	static void guard(@Nullable String url) throws Repo.Failure {
		if (Build.VERSION.SDK_INT >= 37 && context != null && url != null &&
				context.checkSelfPermission(PERMISSION) !=
						PackageManager.PERMISSION_GRANTED && isThere(url)) {
			throw new Repo.Failure(Repo.Problem.LOCAL_NETWORK, null);
		}
	}

	@RequiresApi(37)
	private static boolean isThere(String url) {
		String host = null;
		try {
			host = new URIish(url).getHost();
			if (host == null) {
				return false;
			}
			for (InetAddress address : InetAddress.getAllByName(host)) {
				if (isThere(address)) {
					return true;
				}
			}
			return false;
		} catch (URISyntaxException e) {
			return false;
		} catch (UnknownHostException e) {
			// Such a name is looked up in the local network itself.
			return host.endsWith(".local");
		}
	}

	// A VPN, such as Tailscale with its 100.64.0.0/10, is no local network.
	@RequiresApi(37)
	private static boolean isThere(InetAddress address) {
		ConnectivityManager manager =
				context.getSystemService(ConnectivityManager.class);
		Network network = manager.getActiveNetwork();
		LinkProperties links = manager.getLinkProperties(network);
		NetworkCapabilities of = manager.getNetworkCapabilities(network);
		if (links != null && of != null &&
				of.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
			for (RouteInfo route : links.getRoutes()) {
				if (!route.isDefaultRoute() && route.matches(address)) {
					return false;
				}
			}
		}
		return isLocal(address);
	}

	// https://developer.android.com/privacy-and-security/local-network-definition
	static boolean isLocal(@NonNull InetAddress address) {
		if (address.isSiteLocalAddress() || address.isLinkLocalAddress() ||
				address.isMulticastAddress()) {
			return true;
		}
		byte[] b = address.getAddress();
		return b.length == 4
				// Behind a carrier's NAT, and broadcast.
				? b[0] == 100 && (b[1] & 0xc0) == 64 ||
						(b[0] & b[1] & b[2] & b[3]) == -1
				// Unique local.
				: (b[0] & 0xfe) == 0xfc;
	}

	/** Ask for it; then hears whether it is there now. */
	static void ask(@NonNull Activity activity,
			@NonNull Consumer<Boolean> then) {
		((ComponentActivity) activity).getActivityResultRegistry()
				.register("git_local_network",
						new ActivityResultContracts.RequestPermission(),
						then::accept)
				.launch(PERMISSION);
	}

	/** Where Android has it to be allowed later: "Nearby devices". */
	static void settings(@NonNull Activity activity) {
		activity.startActivity(new Intent(
				Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
				Uri.fromParts("package", activity.getPackageName(), null)));
	}
}
