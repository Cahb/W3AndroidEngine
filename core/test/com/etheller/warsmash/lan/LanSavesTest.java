package com.etheller.warsmash.lan;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The saves a server without a player hands to those who join. */
class LanSavesTest {
	private static final String HERE = "127.0.0.1";

	@TempDir
	Path folder;
	private File got;

	@AfterEach
	void forgetWhatWasKept() {
		if (this.got != null) {
			this.got.delete();
		}
	}

	@Test
	void aMatchThatBeganAnewHasNoSaves() throws IOException {
		final byte[] header = LanSaves.header(new byte[20], LanSaves.serve(this.folder, 0), null);
		assertTrue(LanSaves.served(header));
		assertNull(LanSaves.start(header, HERE));
		assertNull(LanSaves.newest(header, HERE));
	}

	@Test
	void theHeaderOfAnotherHostIsNotOurs() {
		assertFalse(LanSaves.served(new byte[0]));
		assertFalse(LanSaves.served(new byte[20]));
		assertFalse(LanSaves.served(new byte[60]));
	}

	@Test
	void bothSavesArriveWhole() throws IOException {
		final Path start = write("start.w3z", 300000, 7);
		write("newest.w3z", 200000, 8);
		final byte[] header = LanSaves.header(new byte[20], LanSaves.serve(this.folder, 0), start.toFile());
		this.got = LanSaves.start(header, HERE);
		assertArrayEquals(Files.readAllBytes(start), Files.readAllBytes(this.got.toPath()));
		final File newest = LanSaves.newest(header, HERE);
		assertArrayEquals(Files.readAllBytes(this.folder.resolve("newest.w3z")), Files.readAllBytes(newest.toPath()));
		newest.delete();
		// the second time it is there already: the server is not needed
		Files.delete(start);
		assertEquals(this.got, LanSaves.start(header, HERE));
	}

	@Test
	void aSaveThatIsNotTheAnnouncedOneIsRefused() throws IOException {
		final Path start = write("start.w3z", 1000, 9);
		final byte[] header = LanSaves.header(new byte[20], LanSaves.serve(this.folder, 0), start.toFile());
		write("start.w3z", 1000, 10);
		assertThrows(IOException.class, () -> LanSaves.start(header, HERE));
	}

	private Path write(final String name, final int length, final int seed) throws IOException {
		final byte[] bytes = new byte[length];
		new java.util.Random(seed).nextBytes(bytes);
		return Files.write(this.folder.resolve(name), bytes);
	}
}
