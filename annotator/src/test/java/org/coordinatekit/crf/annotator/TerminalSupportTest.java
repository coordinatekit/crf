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

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.nonInteractiveTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.quietTerminal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.coordinatekit.crf.core.CrfConfigurationException;
import org.coordinatekit.crf.core.UncheckedCrfException;
import org.jline.terminal.Terminal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.stream.Stream;

/**
 * Direct tests for the parser-free terminal glue {@link TerminalSupport} shared by
 * {@link AnnotatorRunner} and {@link RetokenizeRunner}: the interactive-terminal precondition, the
 * action-failure mapping, and the terminal lifecycle of the supplier-based entry.
 */
class TerminalSupportTest {
    record ActionFailureParameters(String name, Exception thrown, String expectedMessage) {}

    /** A configuration marker outside the {@link UncheckedCrfException} hierarchy. */
    private static final class StubConfigurationException extends RuntimeException
            implements CrfConfigurationException {
        private static final long serialVersionUID = 1L;

        StubConfigurationException(String message) {
            super(message);
        }
    }

    @Test
    void runInteractive__opensSuppliedTerminalAndRunsAction() {
        // ARRANGE //
        StringWriter sink = new StringWriter();
        PrintWriter err = new PrintWriter(sink);

        // ACT //
        int exitCode = TerminalSupport
                .runInteractive("annotator", "Annotation", AnnotatorTestSupport::quietTerminal, err, terminal -> 0);
        err.flush();

        // ASSERT //
        assertEquals(0, exitCode);
        assertEquals("", sink.toString(), "no diagnostics on success: " + sink);
    }

    @Test
    void runInteractive__terminalOpenFailureReturnsOne() {
        // ARRANGE //
        StringWriter sink = new StringWriter();
        PrintWriter err = new PrintWriter(sink);

        // ACT //
        int exitCode = TerminalSupport.runInteractive("retokenize", "Retokenize", () -> {
            throw new IOException("no tty");
        }, err, terminal -> {
            throw new AssertionError("action must not run when the terminal cannot open");
        });
        err.flush();

        // ASSERT //
        assertEquals(1, exitCode);
        assertTrue(
                sink.toString().contains("Failed to open terminal:"),
                "stderr should report the terminal-open failure: " + sink
        );
    }

    static Stream<ActionFailureParameters> runInTerminal__actionFailureReturnsOne() {
        return Stream.of(
                new ActionFailureParameters(
                        "io_exception",
                        new IOException("disk full"),
                        "Retokenize failed: disk full"
                ),
                new ActionFailureParameters(
                        "unchecked_parse_failure",
                        new UncheckedCrfException("malformed XML"),
                        "Retokenize failed: malformed XML"
                ),
                new ActionFailureParameters(
                        "input_marker",
                        new ReviewPreconditionException("output is not empty"),
                        "Retokenize failed: output is not empty"
                ),
                new ActionFailureParameters(
                        "configuration_marker",
                        new StubConfigurationException("no tag provider"),
                        "Retokenize failed: no tag provider"
                ),
                new ActionFailureParameters(
                        "unchecked_io_exception",
                        new UncheckedIOException("stream closed", new IOException()),
                        "Retokenize failed: stream closed"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void runInTerminal__actionFailureReturnsOne(ActionFailureParameters parameters) throws IOException {
        // ARRANGE //
        StringWriter sink = new StringWriter();
        PrintWriter err = new PrintWriter(sink);

        // ACT //
        int exitCode;
        try (Terminal terminal = quietTerminal()) {
            exitCode = TerminalSupport.runInTerminal("retokenize", "Retokenize", terminal, err, ignored -> {
                if (parameters.thrown()instanceof IOException ioException) {
                    throw ioException;
                }
                throw (RuntimeException) parameters.thrown();
            });
        }
        err.flush();

        // ASSERT //
        assertEquals(1, exitCode);
        assertEquals(parameters.expectedMessage() + System.lineSeparator(), sink.toString());
    }

    @Test
    void runInTerminal__defectPropagates() throws IOException {
        // ARRANGE //
        StringWriter sink = new StringWriter();
        PrintWriter err = new PrintWriter(sink);
        IllegalStateException defect = new IllegalStateException("broken invariant");

        // ACT //
        IllegalStateException propagated;
        try (Terminal terminal = quietTerminal()) {
            propagated = assertThrows(
                    IllegalStateException.class,
                    () -> TerminalSupport.runInTerminal("retokenize", "Retokenize", terminal, err, ignored -> {
                        throw defect;
                    })
            );
        }
        err.flush();

        // ASSERT //
        assertSame(defect, propagated);
        assertEquals("", sink.toString(), "a defect is left to the caller to report: " + sink);
    }

    @Test
    void runInTerminal__dumbTerminalRejected() throws IOException {
        // ARRANGE //
        StringWriter sink = new StringWriter();
        PrintWriter err = new PrintWriter(sink);

        // ACT //
        int exitCode;
        try (Terminal terminal = nonInteractiveTerminal()) {
            exitCode = TerminalSupport.runInTerminal("retokenize", "Retokenize", terminal, err, ignored -> {
                throw new AssertionError("action must not run for a dumb terminal");
            });
        }
        err.flush();

        // ASSERT //
        assertEquals(1, exitCode);
        assertTrue(
                sink.toString().contains("requires an interactive terminal"),
                "stderr should report the precondition failure: " + sink
        );
    }

    @Test
    void runInTerminal__successReturnsActionExitCode() throws IOException {
        // ARRANGE //
        StringWriter sink = new StringWriter();
        PrintWriter err = new PrintWriter(sink);

        // ACT //
        int exitCode;
        try (Terminal terminal = quietTerminal()) {
            exitCode = TerminalSupport.runInTerminal("annotator", "Annotation", terminal, err, ignored -> 0);
        }
        err.flush();

        // ASSERT //
        assertEquals(0, exitCode);
        assertEquals("", sink.toString(), "no diagnostics on success: " + sink);
    }
}
