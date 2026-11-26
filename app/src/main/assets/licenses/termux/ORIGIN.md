# Terminal code provenance

The com.termux Java sources and resources are vendored from ExTV/Podroid
commit e3fc1befa3c135d28bf8d40e3c2264d93fea87ef, terminal-emulator and terminal-view.
That fork credits Termux / MatanZ's sixel4 branch. Original headers are retained.

The two text-selection Java classes import the application resource namespace. The only new Java file is StreamTerminalSession.java. It adapts an external byte
stream without creating an Android process or using libtermux JNI. Kotlin files
under dev.alr.terminal are ALR's adapter and Compose entry point.

The files in this directory preserve Podroid's license and Termux's license/exception statement.
Termux's statement identifies the terminal libraries as Apache-2.0 exceptions;
Podroid's additional modifications retain their upstream licensing. This record
is provenance, not a completed release licensing review.
