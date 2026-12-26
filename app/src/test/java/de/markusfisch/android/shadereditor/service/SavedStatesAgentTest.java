package de.markusfisch.android.shadereditor.service;

import static org.junit.Assert.assertEquals;

import android.content.pm.ApplicationInfo;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

@RunWith(RobolectricTestRunner.class)
@Config(application = android.app.Application.class)
public class SavedStatesAgentTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void theCloudGetsNoSavedState() throws IOException {
		assertEquals(Set.of("files", "files/library", "shared_prefs",
				"shared_prefs/p.xml", "user-files", "user-files/a.frag",
				"user-files/Pond", "user-files/Pond/main.frag"),
				kept(data(), false));
	}

	@Test
	public void aTransferBetweenPhonesTakesThem() throws IOException {
		Set<String> kept = kept(data(), true);
		assertEquals(true, kept.containsAll(List.of("user-files/a 1.state",
				"user-files/Pond/Pond 2.STATE",
				"files/library/before/x.state",
				"files/library/kept/ab/list")));
		assertEquals(false, kept.contains("cache/big"));
	}

	@Test
	public void theAppHasTheAgentForItsBackups() {
		ApplicationInfo app = RuntimeEnvironment.getApplication()
				.getApplicationInfo();
		assertEquals(SavedStatesAgent.class.getName(), app.backupAgentName);
		assertEquals(true, (app.flags & ApplicationInfo.FLAG_FULL_BACKUP_ONLY)
				!= 0);
	}

	private File data() throws IOException {
		File root = temp.newFolder();
		for (String path : new String[]{"cache/big", "code_cache/c",
				"no_backup/n", "lib/so", "shared_prefs/p.xml",
				"user-files/a.frag", "user-files/a 1.state",
				"user-files/Pond/main.frag", "user-files/Pond/Pond 2.STATE",
				"files/library/before/x.state",
				"files/library/kept/ab/list"}) {
			File file = new File(root, path);
			file.getParentFile().mkdirs();
			file.createNewFile();
		}
		return root;
	}

	private static Set<String> kept(File root, boolean transfer) {
		Set<String> kept = new TreeSet<>();
		for (File file : SavedStatesAgent.kept(root, transfer)) {
			kept.add(file.getPath().substring(root.getPath().length() + 1));
		}
		return kept;
	}
}
