package com.termux.terminal;

/** A terminal attached to external streams, without a local Android subprocess or JNI PTY. */
public final class StreamTerminalSession extends TerminalSession {
    public interface Input { void write(byte[] bytes); }
    private final Input input;

    public StreamTerminalSession(Input input, TerminalSessionClient client) {
        super("", "/", new String[0], new String[0], 4000, client);
        this.input = input;
        mEmulator = new TerminalEmulator(this, 100, 32, 1, 1, 4000, client);
    }

    public void append(byte[] bytes) {
        mEmulator.append(bytes, bytes.length);
        notifyScreenUpdate();
    }

    @Override public void updateSize(int columns, int rows, int cellWidth, int cellHeight) {
        mEmulator.resize(columns, rows, cellWidth, cellHeight);
    }

    @Override public void write(byte[] bytes, int offset, int count) {
        input.write(java.util.Arrays.copyOfRange(bytes, offset, offset + count));
    }

    @Override public boolean isRunning() { return true; }
    @Override public void finishIfRunning() { /* The Runtime API owns the Guest lifecycle. */ }
}
