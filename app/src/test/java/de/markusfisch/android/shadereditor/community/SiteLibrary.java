package de.markusfisch.android.shadereditor.community;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** A library as the site has it: its own file and its ZIP, by their paths. */
public final class SiteLibrary {
	public final Map<String, byte[]> files = new TreeMap<>();
	public final String id;
	public final String file;
	public String zip;
	private final int version;

	// needs as in a manifest; files: paths in its folder and texts in turn.
	public SiteLibrary(String id, int version, Map<String, String> needs,
			String... files) throws IOException {
		this(id.substring(id.indexOf('/') + 1), id, version, needs, files);
	}

	// folder: the one in its ZIP.
	SiteLibrary(String folder, String id, int version,
			Map<String, String> needs, String... files) throws IOException {
		this.id = id;
		this.version = version;
		file = "library/" + id + ".json";
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream made = new ZipOutputStream(out)) {
			for (int i = 0; i < files.length; i += 2) {
				ZipEntry entry = new ZipEntry(folder + "/" + files[i]);
				entry.setTime(0);
				made.putNextEntry(entry);
				made.write(files[i + 1].getBytes(StandardCharsets.UTF_8));
				made.closeEntry();
			}
		}
		byte[] bytes = out.toByteArray();
		String sha = sha256(bytes);
		zip = "zips/" + id.replace('/', '-') + "-" + sha.substring(0, 8) +
				".zip";
		StringBuilder named = new StringBuilder();
		for (Map.Entry<String, String> need : needs.entrySet()) {
			named.append(named.length() > 0 ? "," : "").append('"')
					.append(need.getKey()).append("\":\"")
					.append(need.getValue()).append('"');
		}
		this.files.put(zip, bytes);
		this.files.put(file, ("{\"version\":1,\"library\":{\"id\":\"" + id +
				"\",\"name\":\"" + id.substring(id.indexOf('/') + 1) +
				"\",\"line\":\"Soft clouds that drift, and fog\"," +
				"\"author\":\"" + id.substring(0, id.indexOf('/')) +
				"\",\"licence\":\"MIT\",\"version\":" + version +
				",\"zip\":{\"url\":\"" + zip + "\",\"bytes\":" + bytes.length +
				",\"sha256\":\"" + sha + "\"},\"libraries\":{" + named +
				"},\"was\":[]}}\n").getBytes(StandardCharsets.UTF_8));
	}

	/** Its own file says the site still has these older ones too. */
	SiteLibrary keeping(SiteLibrary... older) {
		StringBuilder versions = new StringBuilder("\"versions\":{");
		for (SiteLibrary one : older) {
			byte[] bytes = one.files.get(one.zip);
			versions.append(versions.length() > 12 ? "," : "").append('"')
					.append(one.version).append("\":{\"url\":\"")
					.append(one.zip).append("\",\"bytes\":")
					.append(bytes.length).append(",\"sha256\":\"")
					.append(sha256(bytes)).append("\"}");
			files.put(one.zip, bytes);
		}
		files.put(file, new String(files.get(file), StandardCharsets.UTF_8)
				.replace("\"was\":[]", versions + "},\"was\":[]")
				.getBytes(StandardCharsets.UTF_8));
		return this;
	}

	/** Its own file says it had the id was before. */
	SiteLibrary renamedFrom(String was) {
		files.put(file, new String(files.get(file), StandardCharsets.UTF_8)
				.replace("\"was\":[]", "\"was\":[\"" + was + "\"]")
				.getBytes(StandardCharsets.UTF_8));
		return this;
	}

	private static String sha256(byte[] bytes) {
		try {
			StringBuilder hex = new StringBuilder();
			for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
				hex.append(String.format("%02x", b));
			}
			return hex.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new AssertionError(e);
		}
	}
}
