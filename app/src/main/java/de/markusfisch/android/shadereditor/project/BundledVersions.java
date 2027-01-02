package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The versions of the libraries the app brings, each with the files it has
 * had, by the first 16 digits of the SHA-256 of its name, a line end and its
 * text: a file of a copy that is none of its version was changed by its user.
 * A change to a file of assets/libraries is a new version, with its hash here
 * and the old text in assets/library-old, the base an update merges from
 * (BundledVersionsTest asks for it).
 */
public final class BundledVersions {
	private static final String MIT = "cc878a94aa5cee37 ";

	// By name: the hashes of version 1, of version 2 and so on.
	private static final Map<String, String[]> SHIPPED = Map.ofEntries(
			Map.entry("buttons", new String[]{
					MIT + "1340d1a2aeb71fb7"}),
			Map.entry("color", new String[]{
					MIT + "d72a2bfe02ddb63e ceeb6ce0766316ce"}),
			Map.entry("digits", new String[]{
					MIT + "cc9661b1d3a52b0e 5224e9d130282b1d"}),
			Map.entry("drag", new String[]{
					MIT + "95ebeaf337b4a908 df3bedf0a77385d8 " +
					"e5d53a7d4f6dfd7b",
					MIT + "95ebeaf337b4a908 ac7a00854f29c866 " +
					"3b4961f9cd04c616 168f5ace6ad49e94",
					MIT + "95ebeaf337b4a908 ac7a00854f29c866 " +
					"8b61db5270911335 168f5ace6ad49e94"}),
			Map.entry("fft", new String[]{
					MIT + "714e8c27e54b8efb",
					MIT + "47a448895f67a0bc e62ff0c7010cc9b1",
					MIT + "47a448895f67a0bc f54a449dcc2f0d34",
					MIT + "47a448895f67a0bc 146b9b0c9c3f3a56"}),
			Map.entry("glow", new String[]{
					MIT + "6b8bbc395053bfa5 2d77756e19f6c9ef " +
					"d6c6335da1014db9"}),
			Map.entry("look", new String[]{
					MIT + "e3b882a1f7afe949 64c2bf61abcfdf0a " +
					"e7383a86ed310f98 cd0b1cd81e613874"}),
			Map.entry("march", new String[]{
					MIT + "51595a4ae684ade0"}),
			Map.entry("noise", new String[]{
					MIT + "8397e395fcfbd983 54b1067d68ff4633",
					MIT + "2ff901d3cc57d54d",
					MIT + "1aa5e63730d88be0"}),
			Map.entry("pack", new String[]{
					MIT + "9d9a522c76fe7ce4 c03ae0c0deaed19e"}),
			Map.entry("photo", new String[]{
					MIT + "7e89256845ab7845"}),
			Map.entry("sdf", new String[]{
					MIT + "5d1741fc853f06d7 3b7acd8211fd7000"}),
			Map.entry("sky", new String[]{
					MIT + "4c4b11411cdc4492"}),
			Map.entry("spectrum", new String[]{
					MIT + "3832a1097374feca " +
					"803b4b50f14b099f 755c994a074008df a0612db1850f6711 " +
					"5b172db397316ee5 d031b5a1f3b00bc5",
					MIT + "4f84891e9cac64e7 " +
					"803b4b50f14b099f 755c994a074008df a0612db1850f6711 " +
					"5b172db397316ee5 d031b5a1f3b00bc5",
					MIT + "691ca5e6ac72e5ec b395bbe152ae4afe " +
					"8bd736c47bb8ebc2 9439426dcc0d3b2e 586544f69305934c " +
					"6dc3ca107129d212 3d2fedad53fab696",
					MIT + "691ca5e6ac72e5ec b395bbe152ae4afe " +
					"8bd736c47bb8ebc2 3d79b0929aa6e1ba ceccb62a635f7202 " +
					"6dc3ca107129d212 3d2fedad53fab696",
					MIT + "28458c9855918612 7f0e9821d0afa19f 7e38f612ff0b6056 " +
					"937813bd5aa69b62 a2658e1d13265980 fc640061108b6830 " +
					"3d79b0929aa6e1ba 6dc3ca107129d212 6dfd1030553c5fb5 " +
					"3d2fedad53fab696 8bd736c47bb8ebc2 253c5faa169c5e54 " +
					"f5ce4f829a7bb91f",
					MIT + "28458c9855918612 7f0e9821d0afa19f 7e38f612ff0b6056 " +
					"937813bd5aa69b62 dd86348eadc5fe7e 8d533a2636cb7f77 " +
					"18f470726ad7c1aa 6dc3ca107129d212 6dfd1030553c5fb5 " +
					"3d2fedad53fab696 8bd736c47bb8ebc2 253c5faa169c5e54 " +
					"f5ce4f829a7bb91f",
					MIT + "28458c9855918612 7f0e9821d0afa19f 7e38f612ff0b6056 " +
					"dd653cc8884d1043 d0373cbf493e2b24 " +
					"937813bd5aa69b62 dd86348eadc5fe7e 8d533a2636cb7f77 " +
					"18f470726ad7c1aa 6dc3ca107129d212 6dfd1030553c5fb5 " +
					"3d2fedad53fab696 8bd736c47bb8ebc2 253c5faa169c5e54 " +
					"f5ce4f829a7bb91f"}),
			// Its licence names the font's too.
			Map.entry("text", new String[]{
					"e30629d6543a46c6 2e0bf3e6d22193b5 " +
					"29f292fa5a751dd2 288bb0ad98f068eb",
					"e30629d6543a46c6 2e0bf3e6d22193b5 " +
					"dd52d9ce56eeda1d b65e3050bd4e194f"}),
			Map.entry("sense", new String[]{
					MIT + "1949e020ac20fa94 d58088f5d2d39aa3 " +
					"7b797afad4287241",
					MIT + "a3b469fe950e8196 e13a8d3676468123 " +
					"c8bfbe5c403baf0f",
					MIT + "b56f16b5f9dceaf8 e13a8d3676468123 c8bfbe5c403baf0f"}),
			Map.entry("touch", new String[]{
					MIT + "8bb6dafa6766d51e ddf0efa667888cc5",
					MIT + "2f43ae1273965fd9 ddf0efa667888cc5",
					MIT + "44e04d6295b2ca0c ddf0efa667888cc5",
					MIT + "754fc3dd11066e12 b1305492385b5044"}),
			Map.entry("was", new String[]{
					MIT + "d36ae436c6840daf f8b310101524fb5f",
					MIT + "0a6be33c26a6dc51 f8b310101524fb5f",
					MIT + "f7f66a8ecd4710d2 f8b310101524fb5f"}));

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

	/** Whether version, from 1, of name has had this text at path. */
	static boolean shipped(String name, int version, String path,
			byte[] content) {
		String[] versions = SHIPPED.get(name);
		return versions != null && version > 0 &&
				version <= versions.length &&
				versions[version - 1].contains(hash(path,
						LineMerge.plain(content)));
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
			if (had.contains(hash(file.getKey(), file.getValue()))) {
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
							had.contains(hash(entry.name(), c.bytes()))) {
						base.put(entry.name(), c.bytes());
					}
				}
			}
		}
		return base;
	}

	static String hash(String path, byte[] content) {
		try {
			StringBuilder hex = new StringBuilder();
			MessageDigest sha = MessageDigest.getInstance("SHA-256");
			sha.update((path + "\n").getBytes(StandardCharsets.UTF_8));
			byte[] digest = sha.digest(content);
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
