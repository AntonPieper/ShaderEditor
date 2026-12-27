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
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.util.Consumer;

import org.eclipse.jgit.transport.URIish;

import java.net.InetAddress;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.List;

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
	// Hears the answer, also after a turn of the screen; or null.
	@Nullable
	private static Consumer<Boolean> asking;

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
		ConnectivityManager manager =
				context.getSystemService(ConnectivityManager.class);
		Network network = manager.getActiveNetwork();
		NetworkCapabilities of = manager.getNetworkCapabilities(network);
		// Mobile data is no local network, whatever the address.
		if (of != null && of.hasTransport(
				NetworkCapabilities.TRANSPORT_CELLULAR)) {
			return false;
		}
		LinkProperties links = manager.getLinkProperties(network);
		List<RouteInfo> routes = links != null
				? links.getRoutes()
				: List.of();
		boolean vpn = of != null && of.hasTransport(
				NetworkCapabilities.TRANSPORT_VPN);
		String host = null;
		try {
			host = new URIish(url).getHost();
			if (host == null) {
				return false;
			}
			for (InetAddress address : InetAddress.getAllByName(host)) {
				if (isThere(address, routes, vpn)) {
					return true;
				}
			}
			return false;
		} catch (URISyntaxException e) {
			return false;
		} catch (UnknownHostException e) {
			// Such a name is looked up in the local network itself.
			return host.matches("(?i).*\\.local\\.?");
		}
	}

	// What a VPN takes, such as Tailscale its 100.64.0.0/10, is not local.
	// Else what is reached without a gateway is, a public address too.
	@RequiresApi(37)
	private static boolean isThere(InetAddress address,
			List<RouteInfo> routes, boolean vpn) {
		RouteInfo best = null;
		for (RouteInfo route : routes) {
			if (route.matches(address) && (best == null ||
					route.getDestination().getPrefixLength() >
							best.getDestination().getPrefixLength())) {
				best = route;
			}
		}
		boolean taken = best != null && best.getType() == RouteInfo.RTN_UNICAST;
		if (vpn) {
			return !taken && isLocal(address);
		}
		return isLocal(address) || taken && !best.isDefaultRoute() &&
				!best.hasGateway();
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

	/** Each screen anew: the one there is then gets Android's answer. */
	static ActivityResultLauncher<String> launcher(
			@NonNull Activity activity) {
		return activity instanceof ComponentActivity screen
				? screen.getActivityResultRegistry().register(
						"git_local_network",
						new ActivityResultContracts.RequestPermission(),
						LocalNetwork::answered)
				: null;
	}

	/** Ask for it on this screen; then hears whether it is there now. */
	static void ask(@NonNull DrawerGit git, @NonNull Consumer<Boolean> then) {
		asking = then;
		git.localNetwork.launch(PERMISSION);
	}

	/** Whether Android has yet to answer. */
	static boolean asks() {
		return asking != null;
	}

	private static void answered(boolean granted) {
		Consumer<Boolean> then = asking;
		asking = null;
		if (then != null) {
			// It may come while the new screen is still being made.
			DrawerGit.MAIN.post(() -> then.accept(granted));
		}
	}

	/** Where Android has it to be allowed later: "Nearby devices". */
	static void settings(@NonNull Activity activity) {
		activity.startActivity(new Intent(
				Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
				Uri.fromParts("package", activity.getPackageName(), null)));
	}
}
