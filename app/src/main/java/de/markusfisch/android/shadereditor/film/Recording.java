package de.markusfisch.android.shadereditor.film;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

// A film of the screen of which another takes what ran smoothly as it was
// encoded: stretches from one key frame to the next, or to the end. The
// film's thread, but for holds().
final class Recording {
	interface Gaps {
		// Whether something is missing between the frames from and to, or
		// the end, of those shown at these nanoseconds.
		boolean lacks(@NonNull long[] shown, int from, int to);
	}

	interface Writer {
		void write(@NonNull ByteBuffer bytes,
				@NonNull MediaCodec.BufferInfo info);
	}

	// In microseconds, without the frame at to.
	record Stretch(long from, long to) {
	}

	// A picture drawn again and its frame here may be apart by what lies
	// between two looks at the clock. Less than half of what is between two.
	private static final long NEAR = 4000;

	private final MediaExtractor from;
	private final MediaFormat format;
	private final List<Stretch> all;
	private final ArrayDeque<Stretch> left;

	private Recording(@NonNull MediaExtractor from,
			@NonNull MediaFormat format, @NonNull List<Stretch> all) {
		this.from = from;
		this.format = format;
		this.all = all;
		left = new ArrayDeque<>(all);
	}

	// Null where no stretch is without a gap.
	@Nullable
	static Recording of(@NonNull File film, @NonNull Gaps gaps)
			throws IOException {
		var from = new MediaExtractor();
		try {
			from.setDataSource(film.getPath());
			for (int i = 0; i < from.getTrackCount(); ++i) {
				var format = from.getTrackFormat(i);
				if (!MediaFormat.MIMETYPE_VIDEO_AVC.equals(
						format.getString(MediaFormat.KEY_MIME))) {
					continue;
				}
				from.selectTrack(i);
				var shown = new ArrayList<Long>();
				var keys = new ArrayList<Integer>();
				for (; from.getSampleTime() >= 0; from.advance()) {
					if (isKey(from)) {
						keys.add(shown.size());
					}
					shown.add(from.getSampleTime());
				}
				var all = stretches(shown, keys, gaps);
				if (!all.isEmpty()) {
					var its = new Recording(from, format, all);
					from = null;
					return its;
				}
			}
			return null;
		} finally {
			if (from != null) {
				from.release();
			}
		}
	}

	private static boolean isKey(@NonNull MediaExtractor of) {
		return (of.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0;
	}

	// shown: when each frame is, in microseconds; keys: which are key frames.
	@VisibleForTesting
	@NonNull
	static List<Stretch> stretches(@NonNull List<Long> shown,
			@NonNull List<Integer> keys, @NonNull Gaps gaps) {
		var nanos = new long[shown.size()];
		for (int i = 0; i < nanos.length; ++i) {
			nanos[i] = shown.get(i) * 1000;
		}
		var all = new ArrayList<Stretch>();
		for (int i = 0; i < keys.size(); ++i) {
			int key = keys.get(i);
			int next = i + 1 < keys.size() ? keys.get(i + 1) : nanos.length;
			if (gaps.lacks(nanos, key, next)) {
				continue;
			}
			long begins = shown.get(key);
			int last = all.size() - 1;
			if (last >= 0 && all.get(last).to == begins) {
				begins = all.remove(last).from;
			}
			all.add(new Stretch(begins, next < nanos.length ? shown.get(next)
					: Long.MAX_VALUE));
		}
		return all;
	}

	// Whether an encoder that says this goes on where these end: with the
	// same parameters, which are of the size, the rate and the colours too.
	boolean fits(@NonNull MediaFormat other) {
		for (var key : new String[]{"csd-0", "csd-1"}) {
			var mine = format.getByteBuffer(key);
			if (mine == null || !mine.equals(other.getByteBuffer(key))) {
				return false;
			}
		}
		return true;
	}

	// Any thread. Whether the picture at nanos is in one of them.
	boolean holds(long nanos) {
		long at = nanos / 1000 + NEAR;
		for (var stretch : all) {
			if (at >= stretch.from && at < stretch.to) {
				return true;
			}
		}
		return false;
	}

	// Those that begin before nanos and were not written yet.
	void write(long nanos, @NonNull Writer to) {
		// No frame is larger than what it was made of.
		var bytes = ByteBuffer.allocate(
				format.getInteger(MediaFormat.KEY_WIDTH) *
						format.getInteger(MediaFormat.KEY_HEIGHT) * 3 / 2);
		var info = new MediaCodec.BufferInfo();
		while (!left.isEmpty() && left.peek().from < nanos / 1000) {
			var stretch = left.poll();
			from.seekTo(stretch.from, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
			if (from.getSampleTime() != stretch.from) {
				throw new IllegalStateException("no frame there");
			}
			for (long at; (at = from.getSampleTime()) >= 0 &&
					at < stretch.to; from.advance()) {
				info.set(0, from.readSampleData(bytes, 0), at, isKey(from)
						? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
				to.write(bytes, info);
			}
		}
	}

	void release() {
		from.release();
	}
}
