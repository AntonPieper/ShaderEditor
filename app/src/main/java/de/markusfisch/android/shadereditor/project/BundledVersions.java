package de.markusfisch.android.shadereditor.project;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The versions of the libraries the app brings, each with the files it has
 * had, by the first 16 digits of their SHA-256: a file of a copy that is none
 * of them was changed by its user. A change to a file of
 * assets/libraries is a new version, with its hash here and the old text in
 * assets/library-old, the base an update merges from (BundledVersionsTest
 * asks for it).
 */
public final class BundledVersions {
	private static final String MIT = "f97454014f68b14a ";

	// By name: the hashes of version 1, of version 2 and so on.
	private static final Map<String, String[]> SHIPPED = Map.ofEntries(
			Map.entry("color", new String[]{
					MIT + "edaa609d8836fb35 fbf757ec1df10eb5"}),
			Map.entry("digits", new String[]{
					MIT + "9797abf5890df32a 3f6b826287f63105"}),
			Map.entry("drag", new String[]{
					MIT + "a130c1d26fcfd950 5764d69ba9630be1 " +
					"5b3c888a604698d7",
					MIT + "a130c1d26fcfd950 745bb22620810dc3 " +
					"0b24aa4398b43f50 776d4e09d1ca15f5"}),
			Map.entry("fft", new String[]{
					MIT + "9d144f3b978dcc31",
					MIT + "8d79f776d8e5b7be 5e242a6107c2ecc2"}),
			Map.entry("glow", new String[]{
					MIT + "8cc673c499af0ffe cae79246b54930c9 " +
					"cf4a181c1e1f62bd"}),
			Map.entry("march", new String[]{
					MIT + "95d60b9b39254c2d"}),
			Map.entry("noise", new String[]{
					MIT + "92afb047c57c56d6 825b6da5c74c771e",
					MIT + "0f84f3432a2f7cde"}),
			Map.entry("pack", new String[]{
					MIT + "b18c7c1ed86956ed ed11f5b775a8f104"}),
			Map.entry("sdf", new String[]{
					MIT + "dc21075405851dd0 9b7ede04ce0cab56"}),
			Map.entry("spectrum", new String[]{
					MIT + "1f5e12516cfe36b6 " +
					"024b548d00ac89ff e31422691178a18d 05ea7254e0e9f941 " +
					"ef4d511976973aa9 d95dc27346fcde54",
					MIT + "aa6d65f37ab91010 " +
					"024b548d00ac89ff e31422691178a18d 05ea7254e0e9f941 " +
					"ef4d511976973aa9 d95dc27346fcde54",
					MIT + "517c1d9f4bf015e7 4c5e371442ed5e96 " +
					"e5c617d3fad1fdce 2270a5f837debe21 21f2d78beed2ba7d " +
					"90f943e636c3d7cc 5d92ec39893f5e03",
					MIT + "517c1d9f4bf015e7 4c5e371442ed5e96 " +
					"e5c617d3fad1fdce 1fdbc6b1ae32fb01 3ba9ab45688b6680 " +
					"90f943e636c3d7cc 5d92ec39893f5e03"}),
			// Its licence names the font's too.
			Map.entry("text", new String[]{
					"133615f6ea4c2dbb 0580f0ca0c23d659 " +
					"cb81de90909aa222 b15fa73288c3058c",
					"133615f6ea4c2dbb 0580f0ca0c23d659 " +
					"43035efa685e3b58 8cd267852b087e41"}),
			Map.entry("sense", new String[]{
					MIT + "e0d340bdc4193ef4 9b3915d7d12cc69e " +
					"61aca5a9eda4519a",
					MIT + "c6e46cace5bb9f41 59deafd08a2a7e6b " +
					"cf9c56274e069a02"}),
			Map.entry("touch", new String[]{
					MIT + "58e47edcfbffbaed 954509516e3a2cc4",
					MIT + "84d15c42289d5ddd 954509516e3a2cc4"}),
			Map.entry("was", new String[]{
					MIT + "f7431e181f827e66 8f842ef7b08e3fd8",
					MIT + "b3fd2041db3a0ecd 8f842ef7b08e3fd8"}));

	private BundledVersions() {
	}

	/** The version the app brings of the library name. */
	public static int version(String name) {
		String[] versions = SHIPPED.get(name);
		return versions != null ? versions.length : 1;
	}

	// The hashes of the files of version, from 1, of name.
	static String[] hashes(String name, int version) {
		return SHIPPED.get(name)[version - 1].split(" ");
	}

	/** Whether name has had a file of these bytes in any version. */
	static boolean shipped(String name, byte[] content) {
		String[] versions = SHIPPED.get(name);
		return versions != null &&
				String.join(" ", versions).contains(hash(content));
	}

	/**
	 * The files of version of the library name, of which current are those
	 * the app brings now and earlier holds what it brought before, in
	 * folders name/version; null where that version is not one.
	 */
	static Map<String, byte[]> base(String name, int version,
			Map<String, byte[]> current, ProjectStore earlier) {
		String[] versions = SHIPPED.get(name);
		if (versions == null || version < 1 || version > versions.length) {
			return null;
		}
		if (version == versions.length) {
			return current;
		}
		String had = versions[version - 1];
		Map<String, byte[]> base = new LinkedHashMap<>();
		for (Map.Entry<String, byte[]> file : current.entrySet()) {
			if (had.contains(hash(file.getValue()))) {
				base.put(file.getKey(), file.getValue());
			}
		}
		// Each text is stored once, under the first version that had it.
		for (int i = 1; i < versions.length; ++i) {
			ProjectPath folder = ProjectPath.of(name + "/" + i);
			if (earlier.list(folder) instanceof ProjectStore.Entries entries) {
				for (ProjectStore.Entry entry : entries.entries()) {
					if (earlier.read(ProjectPath.of(folder + "/" +
							entry.name())) instanceof ProjectFiles.Content c &&
							had.contains(hash(c.bytes()))) {
						base.put(entry.name(), c.bytes());
					}
				}
			}
		}
		return base;
	}

	// Whether the version the app brings has a file of these bytes.
	static boolean current(String name, byte[] content) {
		String[] versions = SHIPPED.get(name);
		return versions != null &&
				versions[versions.length - 1].contains(hash(content));
	}

	static String hash(byte[] content) {
		try {
			StringBuilder hex = new StringBuilder();
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(content);
			for (int i = 0; i < 8; ++i) {
				hex.append(Character.forDigit((digest[i] >> 4) & 15, 16))
						.append(Character.forDigit(digest[i] & 15, 16));
			}
			return hex.toString();
		} catch (NoSuchAlgorithmException e) {
			// Every Android has it.
			throw new AssertionError(e);
		}
	}
}
