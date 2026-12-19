package de.markusfisch.android.shadereditor.adapter;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.ImageFaces;
import de.markusfisch.android.shadereditor.database.DataRecords.TextureInfo;

public class TextureAdapter extends BaseAdapter {
	/**
	 * A picture of the folder, listed before the textures: its name as
	 * the code says it, its face as the drawer draws it when read, and
	 * what is said instead of its size, or null.
	 */
	public record Picture(@NonNull String id, @NonNull String name,
			@Nullable ImageFaces.Small face, @Nullable String says) {
	}

	/** The pictures of the folder; a row's face is wanted as it binds. */
	public interface Folder {
		int count();

		Picture picture(int index);
	}

	private final String sizeFormat;
	private final List<TextureInfo> textures = new ArrayList<>();
	private Folder folder;

	public TextureAdapter(@NonNull Context context) {
		sizeFormat = context.getString(R.string.texture_size_format);
	}

	@Override
	public int getCount() {
		return pictures() + textures.size();
	}

	/** How many rows, from the first, are pictures of the folder. */
	public int pictures() {
		return folder != null ? folder.count() : 0;
	}

	/** The texture at position, null for a picture of the folder. */
	@Override
	public TextureInfo getItem(int position) {
		int at = position - pictures();
		return at < 0 ? null : textures.get(at);
	}

	@Override
	public long getItemId(int position) {
		int at = position - pictures();
		return at < 0 ? -1 : textures.get(at).id();
	}

	/** The id of the picture view shows, null for a texture. */
	@Nullable
	public String pictureOf(@NonNull View view) {
		return view.getTag() instanceof ViewHolder holder ? holder.id : null;
	}

	/** List the pictures of folder first; null for none. */
	public void setFolder(Folder folder) {
		this.folder = folder;
		notifyDataSetChanged();
	}

	@Override
	public View getView(int position, View convertView, ViewGroup parent) {
		ViewHolder holder;
		if (convertView == null) {
			convertView = LayoutInflater.from(parent.getContext()).inflate(
					R.layout.row_texture, parent, false);
			holder = new ViewHolder(convertView);
			convertView.setTag(holder);
		} else {
			holder = (ViewHolder) convertView.getTag();
		}
		int at = position - pictures();
		if (at < 0) {
			holder.bindTo(folder.picture(position));
		} else {
			holder.bindTo(textures.get(at));
		}
		return convertView;
	}

	public void setData(List<TextureInfo> newTextures) {
		this.textures.clear();
		if (newTextures != null) {
			this.textures.addAll(newTextures);
		}
		notifyDataSetChanged();
	}

	private class ViewHolder {
		private final View itemView;
		// The picture of the folder this row shows, or null.
		String id;
		private final ImageView preview;
		private final TextView name;
		private final TextView size;

		ViewHolder(View itemView) {
			this.itemView = itemView;
			preview = itemView.findViewById(R.id.texture_preview);
			preview.setClipToOutline(true);
			name = itemView.findViewById(R.id.texture_name);
			size = itemView.findViewById(R.id.texture_size);
		}

		void bindTo(Picture picture) {
			id = picture.id();
			ImageFaces.Small face = picture.face();
			preview.setImageBitmap(face != null ? face.bitmap() : null);
			name.setText(picture.name());
			size.setText(picture.says() != null
					? picture.says()
					: face != null
					? String.format(sizeFormat, face.width(), face.height())
					: "");
			// What it reads already is shown quieter, as in the drawer.
			itemView.setAlpha(picture.says() != null ? 0.5f : 1f);
		}

		void bindTo(TextureInfo texture) {
			id = null;
			itemView.setAlpha(1f);
			byte[] bytes = texture.thumb();
			if (bytes != null && bytes.length > 0) {
				preview.setImageBitmap(BitmapFactory.decodeByteArray(
						bytes, 0, bytes.length));
			} else {
				preview.setImageBitmap(null);
			}

			name.setText(texture.name());
			size.setText(String.format(sizeFormat, texture.width(), texture.height()));
		}
	}
}