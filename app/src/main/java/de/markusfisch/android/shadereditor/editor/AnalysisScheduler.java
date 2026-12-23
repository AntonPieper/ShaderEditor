package de.markusfisch.android.shadereditor.editor;

import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.syntax.Syntax;

// Analyses the current text on a background executor a delay after the last
// change, and delivers the result on the main thread if the document is still
// at that revision. After a pass of d ms the next starts no sooner than SPACING
// d after it, so while the user types analysis keeps the background thread busy
// at most a ninth of the time, however long the text. A pass gives up once the
// document changes; when changes stop, one more runs to the end.
public final class AnalysisScheduler {
	// A Handler on Android.
	public interface MainThread {
		// May be called on any thread.
		void post(Runnable task, long delayMillis);

		void cancel(Runnable task);
	}

	public interface Callback {
		void onAnalysis(Analysis analysis);
	}

	// Analysis.of but in tests.
	interface Pass {
		Analysis run(Text text, int revision, Analysis previous,
				Analysis.Cancel cancel);
	}

	static final int SPACING = 8;
	// The longest span that alike() reads.
	private static final int WORD = 400;
	// What a span may hold: anything that opens or closes no scope, no
	// comment, no directive and no string. "(" and ")" change scopes
	// only where "type name (" stands in a function's body, and a word
	// only if it is one as "in" there. The compiler refuses both anyway,
	// and the next analysis corrects that.
	private static final String SPAN = "[^{};#/\"\\\\]*";

	private final Document document;
	private final long delayMillis;
	private final Executor background;
	private final MainThread main;
	private final Callback callback;
	private final Document.Clock clock;
	private final Pass pass;
	private final Runnable start = this::start;
	private final Document.Listener listener = new Document.Listener() {
		@Override
		public void onChange(Document.Change change, Text before) {
			from = Math.min(from, change.start());
			tail = Math.min(tail, before.length() - change.start() -
					change.removed().length());
			Text now = document.text();
			// A longer difference is not copied on the main thread,
			// however large the edit.
			if (Math.max(now.length(), analysed.length()) - tail - from > WORD) {
				alike = -1;
				return;
			}
			String was = analysed.substring(from, analysed.length() - tail);
			String is = now.substring(from, now.length() - tail);
			alike = was.matches(SPAN) && is.matches(SPAN) ? from : -1;
			// Back to the text of latest, as by an undo, it is current.
			if (was.equals(is)) {
				from = tail = alike = Syntax.CURRENT;
			}
		}

		@Override
		public void onUpdate() {
			if (document.revision() != scheduled) {
				wanted = -1;
				changedAt = clock.millis();
				schedule();
			}
		}
	};
	// The revision the running pass should still analyse.
	private volatile int wanted = -1;
	private int scheduled;
	private long changedAt;
	private long idleUntil;
	private boolean running;
	private boolean closed;
	private Analysis latest = Analysis.NONE;
	// The text of latest: the document's text but for the characters
	// between the first from and the last tail ones.
	private Text analysed;
	private int from = Syntax.CURRENT;
	private int tail = Syntax.CURRENT;
	private int alike = Syntax.CURRENT;

	// Now, and delayMillis after each change, until close().
	public AnalysisScheduler(Document document, Syntax syntax,
			long delayMillis, Executor background, MainThread main,
			Callback callback) {
		this(document, delayMillis, background, main, callback,
				() -> System.nanoTime() / 1_000_000,
				(text, revision, previous, cancel) -> Analysis.of(syntax,
						text, revision, previous, cancel));
	}

	AnalysisScheduler(Document document, long delayMillis,
			Executor background, MainThread main, Callback callback,
			Document.Clock clock, Pass pass) {
		this.document = document;
		this.delayMillis = delayMillis;
		this.background = background;
		this.main = main;
		this.callback = callback;
		this.clock = clock;
		this.pass = pass;
		analysed = document.text();
		document.addListener(listener);
		changedAt = clock.millis() - delayMillis;
		schedule();
	}

	// Its revision may be older than the document's.
	public Analysis latest() {
		return latest;
	}

	// How many characters the document's text begins with as the text of
	// latest did, if the caret is before them, or if the two differ only
	// in what a SPAN holds and a SPAN follows up to the caret, else -1:
	// Syntax.CURRENT while they are the same.
	public int alike() {
		int caret = document.selection().head();
		return caret <= from ? from : alike >= 0 && caret - alike < WORD &&
				document.text().substring(alike, caret).matches(SPAN) ? alike : -1;
	}

	// What the text is in where it says none; reads it again if that is
	// news.
	public void setVersion(int version) {
		if (version != latest.version) {
			latest = latest.in(version);
			schedule();
		}
	}

	// Results still on their way are dropped.
	public void close() {
		closed = true;
		wanted = -1;
		main.cancel(start);
		document.removeListener(listener);
	}

	// Starts the next pass when the rule allows, or, while one runs,
	// leaves that to finish.
	private void schedule() {
		scheduled = document.revision();
		main.cancel(start);
		if (!running) {
			main.post(start, Math.max(0, Math.max(changedAt + delayMillis,
					idleUntil) - clock.millis()));
		}
	}

	private void start() {
		Text text = document.text();
		int revision = document.revision();
		Analysis previous = latest;
		wanted = revision;
		running = true;
		background.execute(() -> {
			long begin = clock.millis();
			Analysis analysis;
			try {
				analysis = pass.run(text, revision, previous,
						() -> revision != wanted);
			} catch (OutOfMemoryError e) {
				analysis = Analysis.givenUp(revision, previous.version);
			}
			Analysis made = analysis;
			long took = clock.millis() - begin;
			main.post(() -> finish(made, took), 0);
		});
	}

	private void finish(Analysis analysis, long took) {
		running = false;
		if (closed) {
			return;
		}
		idleUntil = clock.millis() + SPACING * took;
		if (analysis != null && analysis.revision() == document.revision() &&
				analysis.version == latest.version) {
			latest = analysis;
			analysed = document.text();
			from = tail = alike = Syntax.CURRENT;
			callback.onAnalysis(analysis);
		} else {
			schedule();
		}
	}
}
