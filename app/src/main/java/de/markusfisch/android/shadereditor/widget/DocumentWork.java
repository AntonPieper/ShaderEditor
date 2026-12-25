package de.markusfisch.android.shadereditor.widget;

import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.editor.Analysis;
import de.markusfisch.android.shadereditor.editor.AnalysisScheduler;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.LineStylesScheduler;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// The background work for the document a CodeView shows, on a thread that ends
// when it has nothing to do: the continuations of its line styles, and its
// analysis, whose names colour the lines.
final class DocumentWork {
	private static final long ANALYSIS_DELAY = 50;
	// One for all, that stays: starting it takes longer than what asks for
	// it may.
	private static final Executor SOON = new ThreadPoolExecutor(1, 1, 0,
			TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
			named("DocumentWork soon", Process.THREAD_PRIORITY_DEFAULT));

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final AnalysisScheduler.MainThread main =
			new AnalysisScheduler.MainThread() {
				@Override
				public void post(Runnable task, long delayMillis) {
					handler.postDelayed(task, delayMillis);
				}

				@Override
				public void cancel(Runnable task) {
					handler.removeCallbacks(task);
				}
			};
	private final Executor thread = thread("DocumentWork",
			Process.THREAD_PRIORITY_BACKGROUND);
	private LineStylesScheduler stylesScheduler;
	private AnalysisScheduler analysisScheduler;
	private int version = 100;

	private static Executor thread(String name, int priority) {
		return new ThreadPoolExecutor(0, 1, 1, TimeUnit.SECONDS,
				new LinkedBlockingQueue<>(), named(name, priority));
	}

	private static ThreadFactory named(String name, int priority) {
		return task -> new Thread(() -> {
			Process.setThreadPriority(priority);
			task.run();
		}, name);
	}

	// In place of the work before; restyled runs after lines may have new
	// colours, analysed after each analysis.
	void start(Document document, LineStyles styles, Runnable restyled,
			AnalysisScheduler.Callback analysed) {
		stop();
		stylesScheduler = new LineStylesScheduler(document, styles,
				thread, main, restyled::run);
		analysisScheduler = new AnalysisScheduler(document, styles.syntax(),
				ANALYSIS_DELAY, thread, main, analysis -> {
			if (styles.setNames(analysis.names())) {
				restyled.run();
			}
			analysed.onAnalysis(analysis);
		});
		analysisScheduler.setVersion(version);
	}

	// Possibly of an older text.
	Analysis latest() {
		return analysisScheduler != null
				? analysisScheduler.latest()
				: Analysis.NONE;
	}

	// See AnalysisScheduler.setVersion; kept for what is started later.
	void setVersion(int version) {
		this.version = version;
		if (analysisScheduler != null) {
			analysisScheduler.setVersion(version);
		}
	}

	// See AnalysisScheduler.alike.
	int alike() {
		return analysisScheduler != null
				? analysisScheduler.alike()
				: Syntax.CURRENT;
	}

	// After the work queued before it: the thread owns the tree of the
	// analysis, whose table of symbols is one thread's at a time.
	void run(Runnable task) {
		thread.execute(task);
	}

	// At once, beside that work: a frame waits for it.
	void soon(Runnable task) {
		SOON.execute(task);
	}

	// Results still on their way are dropped.
	void stop() {
		if (stylesScheduler != null) {
			stylesScheduler.close();
			stylesScheduler = null;
		}
		if (analysisScheduler != null) {
			analysisScheduler.close();
			analysisScheduler = null;
		}
	}
}
