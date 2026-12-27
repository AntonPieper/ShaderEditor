package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.net.InetAddress;

public class LocalNetworkTest {
	@Test
	public void whatAndroidCountsAsTheLocalNetwork() throws Exception {
		for (String there : new String[]{"192.168.1.2", "10.0.2.2",
				"172.16.0.1", "172.31.255.255", "169.254.1.1", "100.64.0.1",
				"100.127.255.254", "224.0.0.251", "255.255.255.255",
				"fe80::1", "fd00::1", "ff02::fb"}) {
			assertEquals(there, true, isLocal(there));
		}
		for (String elsewhere : new String[]{"140.82.121.3", "172.32.0.1",
				"100.128.0.1", "100.63.255.255", "127.0.0.1", "::1",
				"2606:50c0:8000::153"}) {
			assertEquals(elsewhere, false, isLocal(elsewhere));
		}
	}

	private static boolean isLocal(String literal) throws Exception {
		return LocalNetwork.isLocal(InetAddress.getByName(literal));
	}
}
