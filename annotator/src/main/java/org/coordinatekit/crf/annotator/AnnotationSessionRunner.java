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
import org.jline.terminal.TerminalBuilder;
import org.jspecify.annotations.NullMarked;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/**
 * Runs an {@link AnnotationSession} from a command: checks its files, opens the terminal, builds
 * the session, reports what happens, and returns an exit code.
 *
 * <p>
 * The files are checked before anything else happens, so a wrong path fails before a model is
 * loaded. A session with nothing left to do, because the input is empty or the output is complete,
 * is reported on standard output without opening a terminal. Otherwise the {@link SessionFactory}
 * builds the session on the opened terminal. A warning is printed for tags of the model that are
 * not defined and for each sequence that fails, and the run ends with its counts and whether the
 * output is complete.
 *
 * <p>
 * Exit codes:
 *
 * <ul>
 * <li>{@code 0}: the session finished or the user ended it, or there was nothing to do;</li>
 * <li>{@code 1}: the terminal is not interactive, or a file check or the run failed with a
 * {@link CrfException}.</li>
 * </ul>
 *
 * <p>
 * This class parses no arguments and imports no command-line parser.
 *
 * @see AnnotationSessionConfiguration
 */
@NullMarked
public final class AnnotationSessionRunner {
    /**
     * Builds the session on the terminal that the runner opened.
     *
     * <p>
     * The runner calls the factory only after the files pass their checks and only when there is work
     * to do. Load the model inside {@link #create}: a model loaded earlier delays the report of a wrong
     * path, and is loaded even when there is nothing to do.
     *
     * @param <T> the tag type
     */
    @FunctionalInterface
    public interface SessionFactory<T extends Comparable<T>> {
        /**
         * Constructs the session.
         *
         * @param terminal the terminal to install on the session's tagging interface; ownership remains
         *        with the runner
         * @return the session to run
         * @throws IOException if reading what the session needs, such as a model, fails
         */
        AnnotationSession<T> create(Terminal terminal) throws IOException;
    }

    private AnnotationSessionRunner() {
        throw new UnsupportedOperationException(
                "AnnotationSessionRunner is a utility class and cannot be instantiated"
        );
    }

    /** Runs the session, printing what surrounds its screens to the terminal. */
    private static <T extends Comparable<T>> void annotate(
            SessionFiles<T> files,
            SessionFiles.Counts counts,
            AnnotationSession<T> session,
            PrintWriter writer
    ) throws IOException {
        List<String> undefinedTags = session.undefinedModelTags();
        if (!undefinedTags.isEmpty()) {
            print(writer, SessionMessages.undefinedTags(undefinedTags));
        }
        if (counts.settled() > 0) {
            print(writer, SessionMessages.continuing(counts));
        }
        SessionSummary summary = session.run(
                files,
                counts,
                (sequenceNumber, reason) -> print(writer, SessionMessages.skipped(sequenceNumber, reason))
        );
        SessionMessages.closing(files.output(), summary).forEach(line -> print(writer, line));
    }

    /** Prints a line and flushes it, so that it shows before the next screen. */
    private static void print(PrintWriter writer, String line) {
        writer.println(line);
        writer.flush();
    }

    /**
     * Runs a session over the files of {@code configuration} on an interactive system terminal. Returns
     * a process exit code suitable for {@link System#exit(int)}.
     *
     * <p>
     * A rejected terminal, and a {@link CrfException} from a file check, the factory, or the session,
     * are reported as one line on standard error and returned as exit code {@code 1}. Any other
     * exception propagates to the caller unchanged.
     *
     * @param configuration the files of the session and the name of the command that runs it
     * @param factory the factory that constructs the session
     * @param <T> the tag type
     * @return the process exit code
     * @throws IllegalArgumentException if the session's tagging interface changes the tag of a position
     *         past the last token, or to a tag that the tag provider does not define
     * @throws IOException if the terminal cannot be opened or closed, a file cannot be read or written,
     *         or the factory throws one
     * @throws java.io.UncheckedIOException if reading a file fails after it is opened
     */
    public static <T extends Comparable<T>> int run(
            AnnotationSessionConfiguration<T> configuration,
            SessionFactory<T> factory
    ) throws IOException {
        return run(configuration, factory, () -> TerminalBuilder.builder().system(true).build());
    }

    /**
     * Runs a session on the terminal that {@code supplier} returns. This is the testable seam behind
     * {@link #run(AnnotationSessionConfiguration, SessionFactory)}. The supplier is not called when the
     * files fail a check or there is nothing to do, and the terminal that it returns is closed.
     *
     * @param configuration the files of the session and the name of the command that runs it
     * @param factory the factory that constructs the session
     * @param supplier supplies the terminal to run against
     * @param <T> the tag type
     * @return the process exit code
     * @throws IOException if the terminal cannot be opened or closed, a file cannot be read or written,
     *         or the factory throws one
     */
    static <T extends Comparable<T>> int run(
            AnnotationSessionConfiguration<T> configuration,
            SessionFactory<T> factory,
            TerminalSupport.TerminalSupplier supplier
    ) throws IOException {
        Objects.requireNonNull(configuration, "configuration must not be null");
        Objects.requireNonNull(factory, "factory must not be null");
        Objects.requireNonNull(supplier, "supplier must not be null");

        PrintWriter err = utf8Writer(System.err);
        try {
            return start(configuration, factory, supplier, utf8Writer(System.out), err);
        } catch (RuntimeException exception) {
            if (!(exception instanceof CrfException)) {
                throw exception;
            }
            // The terminal is closed by now, so the line is not lost among its screens.
            err.println(configuration.commandName() + ": " + AnnotatorSupport.oneLineMessage(exception));
            return 1;
        }
    }

    private static <T extends Comparable<T>> int start(
            AnnotationSessionConfiguration<T> configuration,
            SessionFactory<T> factory,
            TerminalSupport.TerminalSupplier supplier,
            PrintWriter out,
            PrintWriter err
    ) throws IOException {
        SessionFiles<T> files = configuration.files();
        SessionFiles.Counts counts = files.check();
        if (counts.total() == 0) {
            out.println(SessionMessages.noSequences(files.input()));
            return 0;
        }
        if (counts.complete()) {
            out.println(SessionMessages.alreadyComplete(files.output(), counts.total()));
            return 0;
        }
        try (Terminal terminal = supplier.get()) {
            if (TerminalSupport.rejectDumbTerminal(configuration.commandName(), terminal, err)) {
                return 1;
            }
            annotate(files, counts, factory.create(terminal), terminal.writer());
            return 0;
        }
    }

    private static PrintWriter utf8Writer(OutputStream stream) {
        return new PrintWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8), true);
    }
}
