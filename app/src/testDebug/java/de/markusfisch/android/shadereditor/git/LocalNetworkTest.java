package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.net.ConnectivityManager;
import android.net.IpPrefix;
import android.net.LinkProperties;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.os.Build;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.net.InetAddress;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class LocalNetworkTest {
	private static final int UNICAST = 1;
	private static final int UNREACHABLE = 7;
	private static final int THROW = 9;

	private int sdk;

	@Before
	public void onAndroid17() {
		sdk = Build.VERSION.SDK_INT;
		ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", 37);
		LocalNetwork.context = RuntimeEnvironment.getApplication();
	}

	@After
	public void asBefore() {
		ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", sdk);
	}

	@Test
	public void whatAndroidCountsAsTheLocalNetwork() throws Exception {
		on(NetworkCapabilities.TRANSPORT_WIFI,
				route("0.0.0.0/0", "192.168.1.1", UNICAST));
		for (String there : new String[]{"192.168.1.2", "10.0.2.2",
				"172.16.0.1", "172.31.255.255", "169.254.1.1", "100.64.0.1",
				"100.127.255.254", "224.0.0.251", "255.255.255.255",
				"[fe80::1]", "[fd00::1]", "[ff02::fb]"}) {
			asks(true, there);
		}
		for (String elsewhere : new String[]{"140.82.121.3", "172.32.0.1",
				"100.128.0.1", "100.63.255.255", "127.0.0.1", "[::1]",
				"[2606:50c0:8000::153]"}) {
			asks(false, elsewhere);
		}
	}

	// A server at home with a public address: its route has no gateway.
	@Test
	public void aPublicAddressOnTheSameLinkIsLocal() throws Exception {
		on(NetworkCapabilities.TRANSPORT_WIFI,
				route("::/0", "fe80::1", UNICAST),
				route("2001:db8:1::/64", null, UNICAST));
		asks(true, "[2001:db8:1::2]");
		asks(false, "[2001:db8:2::2]");
	}

	@Test
	public void mobileDataHasNoLocalNetwork() throws Exception {
		on(NetworkCapabilities.TRANSPORT_CELLULAR,
				route("10.20.0.0/16", null, UNICAST));
		asks(false, "192.168.1.2");
		asks(false, "10.20.0.1");
		asks(false, "nas.invalid.local");
	}

	@Test
	public void whatAVpnTakesIsNotLocal() throws Exception {
		on(NetworkCapabilities.TRANSPORT_VPN,
				route("100.64.0.0/10", null, UNICAST),
				route("::/0", null, UNREACHABLE));
		asks(false, "100.100.1.2");
		asks(true, "192.168.1.2");
		// All of it, but for the network at home.
		on(NetworkCapabilities.TRANSPORT_VPN,
				route("0.0.0.0/0", null, UNICAST),
				route("192.168.1.0/24", null, THROW));
		asks(false, "10.1.2.3");
		asks(true, "192.168.1.2");
	}

	@Test
	public void aNameOfTheLocalNetworkAsksInAnyCase() throws Exception {
		on(NetworkCapabilities.TRANSPORT_WIFI);
		asks(true, "nas.invalid.local");
		asks(true, "NAS.invalid.Local.");
		asks(false, "nas.invalid");
	}

	@Test
	public void before17NothingAsks() throws Exception {
		on(NetworkCapabilities.TRANSPORT_WIFI);
		ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", 36);
		asks(false, "192.168.1.2");
	}

	// Over https and over ssh.
	private static void asks(boolean asks, String host) {
		for (String url : new String[]{"https://" + host + ":8443/sky.git",
				"ssh://git@" + host + ":2222/sky.git"}) {
			boolean asked = false;
			try {
				LocalNetwork.guard(url);
			} catch (Repo.Failure e) {
				asked = e.problem == Repo.Problem.LOCAL_NETWORK;
			}
			assertEquals(url, asks, asked);
		}
	}

	// The network in use is one of transport, with routes.
	static void on(int transport, RouteInfo... routes) {
		ConnectivityManager manager = RuntimeEnvironment.getApplication()
				.getSystemService(ConnectivityManager.class);
		NetworkCapabilities of = ShadowNetworkCapabilities.newInstance();
		shadowOf(of).addTransportType(transport);
		LinkProperties links = new LinkProperties();
		for (RouteInfo route : routes) {
			ReflectionHelpers.callInstanceMethod(links, "addRoute",
					ClassParameter.from(RouteInfo.class, route));
		}
		shadowOf(manager).setNetworkCapabilities(manager.getActiveNetwork(),
				of);
		shadowOf(manager).setLinkProperties(manager.getActiveNetwork(),
				links);
	}

	private static RouteInfo route(String to, String gateway, int type)
			throws Exception {
		return ReflectionHelpers.callConstructor(RouteInfo.class,
				ClassParameter.from(IpPrefix.class,
						ReflectionHelpers.callConstructor(IpPrefix.class,
								ClassParameter.from(String.class, to))),
				ClassParameter.from(InetAddress.class, gateway != null
						? InetAddress.getByName(gateway)
						: null),
				ClassParameter.from(String.class, null),
				ClassParameter.from(int.class, type));
	}
}
