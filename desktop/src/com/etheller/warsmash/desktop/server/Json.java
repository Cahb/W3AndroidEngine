package com.etheller.warsmash.desktop.server;

/** Writes the little JSON the server's page reads. */
final class Json {
	private final StringBuilder out = new StringBuilder();
	private boolean first = true;

	Json open(final char bracket) {
		comma();
		this.out.append(bracket);
		this.first = true;
		return this;
	}

	Json close(final char bracket) {
		this.out.append(bracket);
		this.first = false;
		return this;
	}

	Json name(final String name) {
		comma();
		quoted(name);
		this.out.append(':');
		this.first = true;
		return this;
	}

	Json put(final String name, final String value) {
		name(name);
		quoted(value);
		this.first = false;
		return this;
	}

	Json put(final String name, final long value) {
		name(name).out.append(value);
		this.first = false;
		return this;
	}

	Json put(final String name, final boolean value) {
		name(name).out.append(value);
		this.first = false;
		return this;
	}

	Json value(final String value) {
		comma();
		quoted(value);
		return this;
	}

	private void comma() {
		if (!this.first) {
			this.out.append(',');
		}
		this.first = false;
	}

	private void quoted(final String text) {
		this.out.append('"');
		for (int i = 0; i < text.length(); i++) {
			final char c = text.charAt(i);
			if ((c == '"') || (c == '\\')) {
				this.out.append('\\').append(c);
			}
			else if (c < ' ') {
				this.out.append(String.format("\\u%04x", (int) c));
			}
			else {
				this.out.append(c);
			}
		}
		this.out.append('"');
	}

	@Override
	public String toString() {
		return this.out.toString();
	}
}
