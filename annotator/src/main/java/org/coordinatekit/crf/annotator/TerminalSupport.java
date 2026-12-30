/*
 * Copyright 2025-present Andy Marek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.coordinatekit.crf.annotator;

import org.coordinatekit.crf.core.CrfException;
import org.jline.terminal.Terminal;
import org.jspecify.annotations.NullMarked;

import java.io.IOException;
import java.io.PrintWriter;

/**
 * Shared, parser-free terminal glue for the annotator's runners ({@link AnnotatorRunner},
 * {@link RetokenizeRunner}, and {@link ReviewRunner}).
 *
 * <p>
 * Each runner opens an interactive terminal, rejects JLine "dumb" terminal types (which signal a
 * non-TTY context such as CI scripts, piped input, or {@code nohup}-style backgrounding), runs its
 * work inside the terminal, and maps a {@link CrfException} from that work to exit code {@code 1}.
 * A failure to open or close the terminal propagates as an {@link IOException}. That skeleton lives
 * here so each runner only supplies its command-specific labels and the action to run.
 *
 * <p>
 * {@link AnnotationSessionRunner} maps its own failures, because it checks its files before it
 * opens a terminal. It shares {@link TerminalSupplier} and {@link #rejectDumbTerminal}.
 *
 * <p>
 * This class imports no command-line parser; the picocli commands in the {@code cli} module own all
 * parsing. {@link #runInteractive} owns the terminal lifecycle for the common case, while
 * {@link #runInTerminal} runs the precondition and the action against a terminal the caller already
 * owns.
 */
@NullMarked
final class TerminalSupport {
    /** The command-specific work run inside an opened, interactive terminal. */
    @FunctionalInterface
    interface InteractiveAction {
        /**
         * Runs the command's work against the opened terminal.
         *
         * @param terminal the opened, interactive terminal
         * @return the process exit code
         * @throws IOException if the work fails
         */
        int run(Terminal terminal) throws IOException;
    }

    /** Supplies the JLine {@link Terminal} an interactive command runs against. */
    @FunctionalInterface
    interface TerminalSupplier {
        /**
         * Returns a terminal to run against.
         *
         * @return the terminal
         * @throws IOException if the terminal cannot be opened
         */
        Terminal get() throws IOException;
    }

    private TerminalSupport() {
        throw new UnsupportedOperationException("TerminalSupport is a utility class and cannot be instantiated");
    }

    /**
     * Reports a JLine "dumb" terminal type, which cannot run an interactive command.
     *
     * @param commandLabel the command name that starts the message
     * @param terminal the open terminal to check
     * @param err the writer for the message
     * @return {@code true} when the terminal is rejected
     */
    static boolean rejectDumbTerminal(String commandLabel, Terminal terminal, PrintWriter err) {
        String type = terminal.getType();
        if (Terminal.TYPE_DUMB.equals(type) || Terminal.TYPE_DUMB_COLOR.equals(type)) {
            err.println(commandLabel + " requires an interactive terminal; got terminal type: " + type);
            return true;
        }
        return false;
    }

    /**
     * Opens a terminal via {@code supplier}, runs {@code action} inside it through
     * {@link #runInTerminal}, and closes the terminal it opened.
     *
     * <p>
     * The interactive-terminal precondition and the action's failure mapping are delegated to
     * {@link #runInTerminal}. The terminal is closed even when the action's exception propagates.
     *
     * @param commandLabel the command name used in the interactive-terminal precondition message
     * @param failureLabel the label prefixing a run-failure message
     * @param supplier supplies the JLine terminal to run against
     * @param err the writer for diagnostic output
     * @param action the work to run inside the opened terminal
     * @return {@code 0} on success, {@code 1} on a rejected terminal or a failure that
     *         {@link #runInTerminal} recognizes
     * @throws IOException if the terminal cannot be opened or closed, or {@code action} throws one
     */
    static int runInteractive(
            String commandLabel,
            String failureLabel,
            TerminalSupplier supplier,
            PrintWriter err,
            InteractiveAction action
    ) throws IOException {
        try (Terminal terminal = supplier.get()) {
            return runInTerminal(commandLabel, failureLabel, terminal, err, action);
        }
    }

    /**
     * Enforces the interactive-terminal precondition on the already-open {@code terminal}, then runs
     * {@code action} inside it. The terminal is neither opened nor closed here; the caller owns its
     * lifecycle.
     *
     * <p>
     * JLine "dumb" terminal types are rejected with
     * {@code commandLabel + " requires an interactive terminal; got terminal type: …"} and exit
     * {@code 1}.
     *
     * <p>
     * A {@link CrfException} thrown by {@code action} maps to exit {@code 1} with
     * {@code failureLabel + " failed: …"}. Any other exception propagates to the caller unchanged.
     *
     * @param commandLabel the command name used in the interactive-terminal precondition message
     * @param failureLabel the label prefixing a run-failure message
     * @param terminal the already-open JLine terminal to run against
     * @param err the writer for diagnostic output
     * @param action the work to run inside the terminal
     * @return {@code 0} on success, {@code 1} on a rejected terminal or a {@link CrfException}
     * @throws IOException if {@code action} throws one
     */
    static int runInTerminal(
            String commandLabel,
            String failureLabel,
            Terminal terminal,
            PrintWriter err,
            InteractiveAction action
    ) throws IOException {
        if (rejectDumbTerminal(commandLabel, terminal, err)) {
            return 1;
        }
        try {
            return action.run(terminal);
        } catch (RuntimeException exception) {
            if (!(exception instanceof CrfException)) {
                throw exception;
            }
            err.println(failureLabel + " failed: " + exception.getMessage());
            return 1;
        }
    }
}
