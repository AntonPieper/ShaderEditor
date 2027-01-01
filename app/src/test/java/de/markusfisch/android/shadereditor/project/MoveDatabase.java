package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.LibraryMove.Converted;
import de.markusfisch.android.shadereditor.project.LibraryMove.Shader;
import de.markusfisch.android.shadereditor.project.legacy.KeptText;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter.LibraryTexture;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter.TextureFile;

/**
 * A database of shaders and library textures as the move reads one,
 * converted by the real converter. Nothing here can write to it.
 */
final class MoveDatabase implements LibraryMove.Source {
	static final long DAY = 86_400_000L;

	// A shader of the database, and nothing that writes to it.
	record Row(long id, String title, String text, float quality,
			long modified, byte[] thumbnail) {
	}

	final List<Row> rows = new ArrayList<>();
	final Map<String, LibraryTexture> textures = new LinkedHashMap<>();
	// The row of each, from 101 on as they are listed first.
	final Map<String, Long> ids = new HashMap<>();
	final Map<String, byte[]> images = new HashMap<>();
	// Textures that cannot be read now, and why.
	final Map<String, String> broken = new HashMap<>();
	// Shaders whose row cannot be read now, and why listing fails.
	final java.util.Set<Long> unreadable = new java.util.HashSet<>();
	String unlistable;
	long id;
	int conversions;
	int reads;

	MoveDatabase add(long id, String title, String text) {
		rows.add(new Row(id, title, text, 1f, id * DAY,
				Pictures.png((int) id + 10)));
		return this;
	}

	@Override
	public long id() {
		return id;
	}

	@Override
	public List<Shader> shaders() {
		if (unlistable != null) {
			throw new IllegalStateException(unlistable);
		}
		List<Shader> shaders = new ArrayList<>();
		for (Row row : rows) {
			shaders.add(new Shader(row.id, row.title, row.quality,
					row.modified, row.text.getBytes(
							StandardCharsets.UTF_8).length));
		}
		return shaders;
	}

	@Override
	public Converted convert(long id) {
		for (Row row : rows) {
			if (row.id == id) {
				if (unreadable.contains(id)) {
					throw new IllegalStateException(
							"database read failed");
				}
				++conversions;
				return converted(row);
			}
		}
		return null;
	}

	MoveDatabase texture(String name, boolean cube, byte[] image) {
		textures.put(name, new LibraryTexture(cube, 64, cube ? 96 : 64));
		images.put(name, image);
		return this;
	}

	@Override
	public List<LibraryMove.Texture> textures() {
		List<LibraryMove.Texture> rows = new ArrayList<>();
		for (String name : textures.keySet()) {
			if (!ids.containsKey(name)) {
				ids.put(name, 101L + ids.size());
			}
			rows.add(new LibraryMove.Texture(ids.get(name), name,
					textures.get(name).atlas()));
		}
		return rows;
	}

	@Override
	public ProjectFiles.Read read(LibraryMove.Texture texture) {
		++reads;
		String problem = broken.get(texture.name());
		return problem != null
				? new ProjectFiles.Failed(problem)
				: content(images.get(texture.name()));
	}

	// The texture a preset names by its row.
	private String named(String name) {
		for (Map.Entry<String, Long> row : ids.entrySet()) {
			if (!textures.containsKey(name) &&
					name.equals(String.valueOf(row.getValue()))) {
				return row.getKey();
			}
		}
		return name;
	}

	private Converted converted(Row row) {
		LegacyShaderConverter.Result conversion =
				LegacyShaderConverter.convert(row.text,
						new LegacyShaderConverter.Library() {
					@Override
					public LibraryTexture find(String name) {
						return textures.get(name);
					}

					@Override
					public LibraryTexture find(long id) {
						return textures.get(named(String.valueOf(id)));
					}
				}, BuiltinNames.ALL.names());
		ProjectFiles files = path -> {
			String text = conversion.files().get(path);
			if (text != null) {
				return content(text.getBytes(StandardCharsets.UTF_8));
			}
			for (TextureFile texture : conversion.textures()) {
				if (texture.path().equals(path)) {
					String problem = broken.get(texture.name());
					return problem != null
							? new ProjectFiles.Failed(problem)
							: content(images.get(named(texture.name())));
				}
			}
			return null;
		};
		KeptText.Kept kept = KeptText.of(row.text, conversion);
		return new Converted(conversion, kept.shader(), kept.loss(), files,
				row.thumbnail);
	}

	private static ProjectFiles.Read content(byte[] bytes) {
		return bytes != null ? new ProjectFiles.Content(bytes,
				ProjectFiles.revision(bytes)) : null;
	}
}
