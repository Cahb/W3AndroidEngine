package com.etheller.warsmash.viewer5.handlers.w3x;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;

import com.badlogic.gdx.files.FileHandle;
import com.etheller.warsmash.util.Log;
import com.etheller.warsmash.util.WarsmashConstants;
import com.etheller.warsmash.viewer5.handlers.w3x.simulation.campaign.CSaveStorage;

/**
 * LOCAL CHANGE: "-autosave on 5" in the chat saves the game every 5 minutes of game time, "-autosave off" ends it.
 * It is this player's own setting and file. Three files take turns, so a crash in the middle of one leaves the others.
 */
public final class AutoSave {
	private static final int FILES = 3;
	private static final int DEFAULT_MINUTES = 5;
	private static final int MOST_MINUTES = 60;

	/** For tests: logs the longest wait between two steps in every 100. */
	private static final boolean GAPS = Boolean.getBoolean("warsmash.autosave.gaps");

	/** The folder a server gives its players saves from, or nothing. */
	private static final String SHARED = System.getProperty("warsmash.autosave.share", "");

	private final War3MapViewer viewer;
	private int leftAt = -1;
	private int gapStep;
	private long gapAt;
	private long longestGap;
	private Consumer<String> message = text -> {
	};
	private int everySteps;
	private int nextStep;
	private int number;
	/** What is to be done once a save asked for from outside is on the disk; null when none is asked for. */
	private volatile Consumer<Boolean> asked;

	/** Asks for a save at the next step, for a server; the answer comes from another thread. */
	public void saveNow(final Consumer<Boolean> done) {
		this.asked = done;
	}

	AutoSave(final War3MapViewer viewer) {
		this.viewer = viewer;
		// For tests: on from the start, in minutes.
		final int minutes = Integer.getInteger("warsmash.autosave", 0);
		if (minutes > 0) {
			this.everySteps = steps(minutes);
		}
		this.everySteps = Integer.getInteger("warsmash.autosave.steps", this.everySteps);
		this.nextStep = this.everySteps;
	}

	private static int steps(final int minutes) {
		return Math.round((minutes * 60) / WarsmashConstants.SIMULATION_STEP_TIME);
	}

	/** Reads a chat line of this machine's player. */
	public void command(final String line, final Consumer<String> message) {
		final String[] words = line.trim().toLowerCase().split("\\s+");
		if (!"-autosave".equals(words[0])) {
			return;
		}
		this.message = message;
		int at = 1;
		if ((words.length > at) && "off".equals(words[at])) {
			this.everySteps = 0;
			message.accept("Autosave is off.");
			return;
		}
		if ((words.length > at) && "on".equals(words[at])) {
			at++;
		}
		int minutes = words.length == 1 ? 0 : DEFAULT_MINUTES;
		if (words.length > at) {
			try {
				minutes = Integer.parseInt(words[at]);
			}
			catch (final NumberFormatException e) {
				minutes = 0;
			}
		}
		if ((minutes < 1) || (minutes > MOST_MINUTES)) {
			message.accept("Use -autosave on 5 (minutes, 1 to " + MOST_MINUTES + ") or -autosave off.");
			return;
		}
		this.everySteps = steps(minutes);
		this.nextStep = this.viewer.simulation.getGameTurnTick() + this.everySteps;
		message.accept("Autosave every " + minutes + " min is on.");
		Log.warn("Autosave: every " + minutes + " min from step " + this.viewer.simulation.getGameTurnTick());
	}

	/**
	 * A match that waits for a player makes no step to save after, and does not count as paused either; a save asked
	 * for by the server is made where it stands. No turn beyond the last step is applied at that point.
	 */
	void whileWaiting() {
		if ((this.asked != null) && !this.viewer.gameEnded && !this.viewer.isGamePausedOnSimulation()
				&& (this.viewer.gameTurnManager.getLatestCompletedTurn() < this.viewer.simulation.getGameTurnTick())) {
			afterStep();
		}
	}

	/** Between two steps: asks for the save when it is time. */
	void afterStep() {
		if (GAPS) {
			measureGap();
		}
		final Consumer<Boolean> done = this.asked;
		if ((this.everySteps == 0) && (done == null)) {
			return;
		}
		final int step = this.viewer.simulation.getGameTurnTick();
		if ((step < this.nextStep) && (done == null)) {
			return;
		}
		this.asked = null;
		this.nextStep = step + this.everySteps;
		if (this.viewer.isReplayPlayback() || this.viewer.isFastForwarding()) {
			return;
		}
		final FileHandle file = CSaveStorage.savedGame("Autosave " + ((this.number++ % FILES) + 1));
		final long start = System.nanoTime();
		final boolean saved = com.etheller.warsmash.viewer5.handlers.w3x.save.SavedGame.save(this.viewer, file);
		final long millis = (System.nanoTime() - start) / 1_000_000;
		Log.warn("Autosave: step " + step + (saved ? " saved, the game stood still for " : " FAILED after ") + millis
				+ " ms");
		if (saved) {
			// The file is still being written, and the match need not wait for it.
			new Thread(() -> {
				final boolean shared = share(file, "newest.w3z", step);
				if (done != null) {
					done.accept(shared);
				}
			}, "autosave-share").start();
		}
		else if (done != null) {
			done.accept(false);
		}
		this.message.accept(saved ? "Autosaved (" + millis + " ms)." : "Autosave failed.");
	}

	/**
	 * For a server without a player: keeps the game as it is before a player leaves it, to go on from another day. When
	 * several leave within two minutes, as at the end of an evening, the save from before the first one stays.
	 */
	public void beforeLeaving() {
		if (SHARED.isEmpty() || this.viewer.isReplayPlayback() || this.viewer.isFastForwarding()) {
			return;
		}
		final int step = this.viewer.simulation.getGameTurnTick();
		if ((this.leftAt >= 0) && ((step - this.leftAt) < steps(2))) {
			return;
		}
		this.leftAt = step;
		final FileHandle file = CSaveStorage.savedGame("Before leaving");
		final boolean saved = com.etheller.warsmash.viewer5.handlers.w3x.save.SavedGame.save(this.viewer, file);
		Log.warn("Autosave: step " + step + (saved ? " saved" : " FAILED") + ", a player leaves");
		if (saved) {
			share(file, "resume.w3z", step);
		}
	}

	/** Puts a finished save where the players fetch it from; whole or not at all, they may be reading. */
	private static boolean share(final FileHandle file, final String name, final int step) {
		if (SHARED.isEmpty()) {
			return false;
		}
		CSaveStorage.finishBackgroundWrites();
		try {
			final Path whole = Paths.get(SHARED, name);
			final Path part = Paths.get(SHARED, name + ".part");
			Files.copy(file.file().toPath(), part, StandardCopyOption.REPLACE_EXISTING);
			Files.move(part, whole, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			com.etheller.warsmash.lan.ServerLink.tell("saved " + name + " " + step);
			return true;
		}
		catch (final IOException e) {
			Log.error("Autosave: cannot share " + name + ": " + e);
			return false;
		}
	}

	private void measureGap() {
		final int step = this.viewer.simulation.getGameTurnTick();
		if (step == this.gapStep) {
			return;
		}
		final long now = System.nanoTime();
		if (this.gapAt != 0) {
			this.longestGap = Math.max(this.longestGap, now - this.gapAt);
		}
		this.gapAt = now;
		this.gapStep = step;
		if ((step % 100) == 0) {
			Log.warn("Gap: to step " + step + " longest " + (this.longestGap / 1_000_000) + " ms");
			this.longestGap = 0;
		}
	}
}
