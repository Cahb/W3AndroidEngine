package com.etheller.warsmash.desktop.server;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.badlogic.gdx.files.FileHandle;
import com.etheller.warsmash.viewer5.handlers.w3x.save.SavedGame;

/**
 * The saves a server can go on from, in one folder. A save put there by hand is listed too; the seats are only known of
 * those the server made. The server's own oldest ones go when there are more than {@link #MOST}.
 */
final class SaveShelf {
	static final int MOST = 50;
	private static final String END = ".w3z";
	private static final String OWN = "match-";
	private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)
			.withZone(ZoneId.systemDefault());

	/** One save. */
	static final class Entry {
		final String id;
		final Path file;
		final long time;
		/** The file name of its map, or nothing when the save does not say. */
		String map = "";
		int seconds;
		boolean readable;
		/** Slot numbers from 0 and who sat there. */
		final Map<Integer, String> seats = new TreeMap<>();

		Entry(final Path file, final long time) {
			this.file = file;
			final String name = file.getFileName().toString();
			this.id = name.substring(0, name.length() - END.length());
			this.time = time;
		}

		String players() {
			return String.join(", ", this.seats.values());
		}
	}

	private final Path folder;
	/** What was read of a save, by its name and time: a list asks for all of them. */
	private final Map<String, Entry> known = new HashMap<>();

	SaveShelf(final Path folder) throws IOException {
		this.folder = Files.createDirectories(folder);
	}

	/** Keeps a copy of a save of the running match. */
	synchronized Entry add(final Path save, final Map<Integer, String> seats) throws IOException {
		final String base = OWN + NAME.format(Instant.now());
		String name = base;
		for (int i = 2; Files.exists(this.folder.resolve(name + END)); i++) {
			name = base + "-" + i;
		}
		final Properties told = new Properties();
		seats.forEach((slot, player) -> told.setProperty("seat." + slot, player));
		try (OutputStream out = Files.newOutputStream(seatsOf(name))) {
			told.store(out, null);
		}
		final Path part = this.folder.resolve(name + ".part");
		Files.copy(save, part, StandardCopyOption.REPLACE_EXISTING);
		final Path file = this.folder.resolve(name + END);
		Files.move(part, file, StandardCopyOption.ATOMIC_MOVE);
		prune();
		return entry(file);
	}

	private Path seatsOf(final String id) {
		return this.folder.resolve(id + ".seats");
	}

	private void prune() throws IOException {
		final List<Entry> own = list().stream().filter(e -> e.id.startsWith(OWN)).collect(Collectors.toList());
		for (int i = MOST; i < own.size(); i++) {
			Files.deleteIfExists(own.get(i).file);
			Files.deleteIfExists(seatsOf(own.get(i).id));
		}
	}

	/** Newest first. */
	synchronized List<Entry> list() throws IOException {
		final List<Entry> all = new ArrayList<>();
		try (Stream<Path> files = Files.list(this.folder)) {
			for (final Path file : files.filter(f -> f.getFileName().toString().endsWith(END)).collect(Collectors.toList())) {
				all.add(entry(file));
			}
		}
		all.sort(Comparator.comparingLong((Entry e) -> e.time).thenComparing(e -> e.id).reversed());
		return Collections.unmodifiableList(all);
	}

	/** The save of that name, or null; only names in the list are taken, so none leads out of the folder. */
	synchronized Entry find(final String id) throws IOException {
		for (final Entry entry : list()) {
			if (entry.id.equals(id)) {
				return entry;
			}
		}
		return null;
	}

	private Entry entry(final Path file) throws IOException {
		final long time = Files.getLastModifiedTime(file).toMillis();
		final String key = file.getFileName() + "|" + time;
		Entry entry = this.known.get(key);
		if (entry == null) {
			entry = new Entry(file, time);
			try {
				final SavedGame.Header header = SavedGame.readHeader(new FileHandle(file.toFile()));
				entry.map = header.mapFile == null ? "" : new File(header.mapFile.replace('\\', '/')).getName();
				entry.seconds = Math.round(header.gameTime);
				entry.readable = true;
			}
			catch (final IOException | RuntimeException e) {
				entry.readable = false;
			}
			final Path seats = seatsOf(entry.id);
			if (Files.exists(seats)) {
				final Properties told = new Properties();
				try (InputStream in = Files.newInputStream(seats)) {
					told.load(in);
				}
				for (final String name : told.stringPropertyNames()) {
					if (name.matches("seat\\.\\d{1,2}")) {
						entry.seats.put(Integer.parseInt(name.substring(5)), told.getProperty(name));
					}
				}
			}
			this.known.put(key, entry);
		}
		return entry;
	}
}
