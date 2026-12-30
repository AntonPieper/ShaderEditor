package de.markusfisch.android.shadereditor.app;

import leakcanary.LeakCanary;

/** What the tools that only debug builds carry are told at the start. */
final class DebugTools {
	// LeakCanary asks to send notifications when it first has one to
	// show, over whatever is being done. What it finds is still in its
	// own list of leaks.
	static void set() {
		LeakCanary.setConfig(LeakCanary.getConfig().newBuilder()
				.showNotifications(false)
				.build());
	}
}
