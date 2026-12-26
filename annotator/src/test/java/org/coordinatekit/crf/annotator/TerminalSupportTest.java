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
import org.jline.terminal.impl.DumbTerminal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * Direct tests for the parser-free terminal glue {@link TerminalSupport} shared by
 * {@link AnnotatorRunner} and {@link RetokenizeRunner}: the interactive-terminal precondition, the
 * action-failure mapping, and the terminal lifecycle of the supplier-based entry.
 */
class TerminalSupportTest {
    record ActionFailureParameters(String name, RuntimeException thrown, String expectedMessage) {}

    /** A configuration marker outside the {@link UncheckedCrfException} hierarchy. */
    private static final class StubConfigurationException extends RuntimeException
            implements CrfConfigurationException {
        private static final long serialVersionUID = 1L;

        StubConfigurationException(String message) {
            super(message);
        }
    }

    @Test
    void runInteractive__closeFailurePropagates() throws IOException {
        // ARRANGE //
        StringWriter sink = new StringWriter();
        PrintWriter err = new PrintWriter(sink);
        IOException failure = new IOException("terminal gone");
        Terminal terminal = new DumbTerminal(
                "test",
                "ansi",
                new ByteArrayInputStream(new byte[0]),
                OutputStream.nullOutputStream(),
                StandardCharsets.UTF_8
        ) {
            @Override
            protected void doClose() throws IOException {
                super.doClose();
                throw failure;
            }
        };

        // ACT //
        IOException propagated = assertThrows(
                IOException.class,
                () -> TerminalSupport.runInteractive("annotator", "Annotation", () -> terminal, err, ignored -> 0)
        );
        err.flush();

        // ASSERT //
        assertSame(failure, propagated);
        assertEquals("", sink.toString(), "a close failure is left to the caller to report: " + sink);
    }

    @Test
    void runInteractive__defectClosesTerminal() throws IOException {
        // ARRANGE //
        StringWriter sink = new StringWriter();
        PrintWriter err = new PrintWriter(sink);
        IllegalStateException defect = new IllegalStateException("broken invariant");
        AtomicBoolean closeCalled = new AtomicBoolean();
        Terminal terminal = new DumbTerminal(
                "test",
                "ansi",
                new ByteArrayInputStream(new byte[0]),
                OutputStream.nullOutputStream(),
                StandardCharsets.UTF_8
        ) {
            @Override
            protected void doClose() throws IOException {
                closeCalled.set(true);
                super.doClose();
            }
        };

        // ACT //
        IllegalStateException propagated = assertThrows(
                IllegalStateException.class,
                () -> TerminalSupport.runInteractive("annotator", "Annotation", () -> terminal, err, ignored -> {
                    throw defect;
                })
        );
        err.flush();

        // ASSERT //
        assertSame(defect, propagated);
        assertTrue(closeCalled.get(), "the terminal should be closed when a defect propagates");
        assertEquals("", sink.toString(), "a defect is left to the caller to report: " + sink);
    }

    @Test
    void runInteractive__opensSuppliedTerminalAndRunsAction() throws IOException {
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
    void runInteractive__terminalOpenFailurePropagates() {
        // ARRANGE //
        StringWriter sink = new StringWriter();
        PrintWriter err = new PrintWriter(sink);
        IOException failure = new IOException("no tty");

        // ACT //
        IOException propagated = assertThrows(
                IOException.class,
                () -> TerminalSupport.runInteractive("retokenize", "Retokenize", () -> {
                    throw failure;
                }, err, terminal -> {
                    throw new AssertionError("action must not run when the terminal cannot open");
                })
        );
        err.flush();

        // ASSERT //
        assertSame(failure, propagated);
        assertEquals("", sink.toString(), "an open failure is left to the caller to report: " + sink);
    }

    static Stream<ActionFailureParameters> runInTerminal__actionFailureReturnsOne() {
        return Stream.of(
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
                throw parameters.thrown();
            });
        }
        err.flush();

        // ASSERT //
        assertEquals(1, exitCode);
        assertEquals(parameters.expectedMessage() + System.lineSeparator(), sink.toString());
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

    record UnrecognizedFailureParameters(String name, Exception thrown) {}

    static Stream<UnrecognizedFailureParameters> runInTerminal__unrecognizedFailurePropagates() {
        return Stream.of(
                new UnrecognizedFailureParameters("defect", new IllegalStateException("broken invariant")),
                new UnrecognizedFailureParameters("io_exception", new IOException("disk full")),
                new UnrecognizedFailureParameters(
                        "unchecked_io_exception",
                        new UncheckedIOException(new IOException("disk full"))
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void runInTerminal__unrecognizedFailurePropagates(UnrecognizedFailureParameters parameters) throws IOException {
        // ARRANGE //
        StringWriter sink = new StringWriter();
        PrintWriter err = new PrintWriter(sink);

        // ACT //
        Exception propagated;
        try (Terminal terminal = quietTerminal()) {
            propagated = assertThrows(
                    Exception.class,
                    () -> TerminalSupport.runInTerminal("retokenize", "Retokenize", terminal, err, ignored -> {
                        if (parameters.thrown()instanceof IOException ioException) {
                            throw ioException;
                        }
                        throw (RuntimeException) parameters.thrown();
                    })
            );
        }
        err.flush();

        // ASSERT //
        assertSame(parameters.thrown(), propagated);
        assertEquals("", sink.toString(), "the failure is left to the caller to report: " + sink);
    }
}
