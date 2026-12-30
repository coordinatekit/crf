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

import org.coordinatekit.crf.annotator.AnnotatorTestSupport.Answer;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.ComponentInputException;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.PunctuationTokenizer;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.ScriptedTaggingInterface;
import org.coordinatekit.crf.core.io.EmptyTagSetException;
import org.coordinatekit.crf.core.io.TrainingDataAppender;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.jline.terminal.impl.DumbTerminal;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.accept;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.exit;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.skip;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.taggerWithTagNames;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnnotationSessionRunnerTest {
    /** A terminal that records what it was given and what was on standard error when it closed. */
    private final class RecordingTerminal extends DumbTerminal {
        private String errorOutputAtClose = "";
        private boolean wasClosed;
        private final ByteArrayOutputStream written;

        private RecordingTerminal(ByteArrayOutputStream written) throws IOException {
            super("test", "ansi", new ByteArrayInputStream(new byte[0]), written, StandardCharsets.UTF_8);
            this.written = written;
        }

        @Override
        protected void doClose() throws IOException {
            wasClosed = true;
            errorOutputAtClose = errorOutput();
            super.doClose();
        }

        /** Returns the lines that reached the terminal, which holds only what was flushed. */
        private List<String> lines() {
            return written.toString(StandardCharsets.UTF_8).lines().toList();
        }
    }

    /** The line format, with a writer that cannot be opened. */
    private record UnopenableFormat(IOException failure)
            implements TrainingDataAppender<String>, TrainingDataReader<String> {
        @Override
        public TrainingEntryWriter<String> appendingWriter(Path output) throws IOException {
            throw failure;
        }

        @Override
        public Stream<TrainingEntry<String>> readEntries(InputStream input) throws IOException {
            return new LineTrainingData().readEntries(input);
        }

        @Override
        public void recover(Path output) throws IOException {
            new LineTrainingData().recover(output);
        }
    }

    @TempDir
    Path directory;

    @RegisterExtension
    final CapturedStandardStreams streams = new CapturedStandardStreams();

    private final ScriptedTaggingInterface<String> taggingInterface = new ScriptedTaggingInterface<>();

    private AnnotationSessionConfiguration<String> configuration(Path input, Path output) {
        return AnnotationSessionConfiguration.<String>builder()
                .commandName("crf review")
                .input(input, new LineTrainingData())
                .output(output, new LineTrainingData())
                .build();
    }

    private String errorOutput() {
        return streams.err()
                .lines()
                .filter(line -> !line.startsWith("SLF4J("))
                .map(line -> line + System.lineSeparator())
                .collect(Collectors.joining());
    }

    private static <T extends Comparable<T>> AnnotationSessionRunner.SessionFactory<T> failingFactory() {
        return terminal -> {
            throw new AssertionError("the factory was called");
        };
    }

    private static TerminalSupport.TerminalSupplier failingSupplier() {
        return () -> {
            throw new AssertionError("a terminal was opened");
        };
    }

    private Path inputFile(String content) throws IOException {
        return Files.writeString(directory.resolve("input.lines"), content);
    }

    private Path outputFile() {
        return directory.resolve("output.lines");
    }

    record RunExceptionParameters(String name, Site site, RuntimeException failure, String expectedMessage) {}

    enum Site {
        FACTORY, SESSION
    }

    static Stream<RunExceptionParameters> run__exception() {
        return Stream.of(Site.values())
                .flatMap(
                        site -> Stream.of(
                                new RunExceptionParameters(
                                        "input_from_" + site,
                                        site,
                                        new ComponentInputException("bad input"),
                                        "bad input"
                                ),
                                new RunExceptionParameters(
                                        "configuration_from_" + site,
                                        site,
                                        new EmptyTagSetException("setup is wrong"),
                                        "setup is wrong"
                                ),
                                new RunExceptionParameters(
                                        "line_breaks_from_" + site,
                                        site,
                                        new ComponentInputException("first\nsecond"),
                                        "first second"
                                ),
                                new RunExceptionParameters(
                                        "no_message_from_" + site,
                                        site,
                                        new ComponentInputException(null),
                                        ComponentInputException.class.getName()
                                )
                        )
                );
    }

    @MethodSource
    @ParameterizedTest
    void run__exception(RunExceptionParameters parameters) throws IOException {
        // ARRANGE //
        AnnotationSessionConfiguration<String> configuration = configuration(inputFile("=a\n"), outputFile());
        RecordingTerminal terminal = new RecordingTerminal(new ByteArrayOutputStream());
        taggingInterface.throwAfterScriptedResults = parameters.failure();
        AnnotationSessionRunner.SessionFactory<String> factory = opened -> {
            if (parameters.site() == Site.FACTORY) {
                throw parameters.failure();
            }
            return session().build();
        };

        // ACT //
        int exitCode = AnnotationSessionRunner.run(configuration, factory, () -> terminal);

        // ASSERT //
        assertEquals(1, exitCode);
        assertEquals("crf review: " + parameters.expectedMessage() + System.lineSeparator(), errorOutput());
        assertTrue(terminal.wasClosed);
        assertEquals("", terminal.errorOutputAtClose, "the line is printed after the terminal closes");
        assertEquals(List.of(), terminal.lines(), "a session that throws prints no closing message");
    }

    @MethodSource("org.coordinatekit.crf.annotator.SessionFilesTest#check__exception")
    @ParameterizedTest
    void run__failedFileCheck(SessionFilesTest.CheckExceptionParameters parameters) throws IOException {
        // ARRANGE //
        SessionFilesTest.FailingFiles failing = parameters.arrangement().arrange(directory);
        AnnotationSessionConfiguration<String> configuration = AnnotationSessionConfiguration.<String>builder()
                .commandName("crf review")
                .input(failing.input(), new LineTrainingData())
                .output(failing.output(), failing.outputFormat())
                .build();

        // ACT //
        int exitCode = AnnotationSessionRunner.run(configuration, failingFactory(), failingSupplier());

        // ASSERT //
        assertEquals(1, exitCode);
        assertEquals("crf review: " + failing.expectedMessage() + System.lineSeparator(), errorOutput());
        assertEquals("", streams.out());
    }

    record NothingToDoParameters(String name, String input, @Nullable String existingOutput, String expected) {}

    static Stream<NothingToDoParameters> run__nothingToDo() {
        return Stream.of(
                new NothingToDoParameters(
                        "complete_output",
                        "=a\n=b\n",
                        "=a\n=b\n",
                        "%2$s is already complete: it holds all 2 sequences."
                ),
                new NothingToDoParameters(
                        "empty_input",
                        "",
                        null,
                        "%1$s holds no sequences, so there is nothing to do."
                ),
                new NothingToDoParameters(
                        "empty_input_with_empty_output",
                        "",
                        "",
                        "%1$s holds no sequences, so there is nothing to do."
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__nothingToDo(NothingToDoParameters parameters) throws IOException {
        // ARRANGE //
        Path input = inputFile(parameters.input());
        String existingOutput = parameters.existingOutput();
        if (existingOutput != null) {
            Files.writeString(outputFile(), existingOutput);
        }

        // ACT //
        int exitCode = AnnotationSessionRunner
                .run(configuration(input, outputFile()), failingFactory(), failingSupplier());

        // ASSERT //
        assertEquals(0, exitCode);
        assertEquals(String.format(parameters.expected(), input, outputFile()) + System.lineSeparator(), streams.out());
        assertEquals("", errorOutput());
        assertEquals(existingOutput != null, Files.exists(outputFile()));
    }

    @Test
    void run__opensNoTerminalFromThePublicEntryPointWhenThereIsNothingToDo() throws IOException {
        // ARRANGE //
        AnnotationSessionConfiguration<String> configuration = configuration(inputFile(""), outputFile());

        // ACT //
        int exitCode = AnnotationSessionRunner.run(configuration, failingFactory());

        // ASSERT //
        assertEquals(0, exitCode);
    }

    record PropagatedParameters(String name, Site site, Exception failure) {}

    static Stream<PropagatedParameters> run__otherFailurePropagates() {
        return Stream.of(
                new PropagatedParameters("io_from_factory", Site.FACTORY, new IOException("no model")),
                new PropagatedParameters("defect_from_factory", Site.FACTORY, new IllegalStateException("a defect")),
                new PropagatedParameters("io_from_session", Site.SESSION, new IOException("disk is full")),
                new PropagatedParameters("defect_from_session", Site.SESSION, new IllegalStateException("a defect"))
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__otherFailurePropagates(PropagatedParameters parameters) throws IOException {
        // ARRANGE //
        AnnotationSessionConfiguration.Builder<String> builder = AnnotationSessionConfiguration.<String>builder()
                .commandName("crf review")
                .input(inputFile("=a\n"), new LineTrainingData());
        // A presentation cannot throw a checked exception, so the session's I/O failure comes from its
        // writer.
        if (parameters.site() == Site.SESSION && parameters.failure()instanceof IOException failure) {
            builder.output(outputFile(), new UnopenableFormat(failure));
        } else {
            builder.output(outputFile(), new LineTrainingData());
        }
        if (parameters.failure()instanceof RuntimeException defect) {
            taggingInterface.throwAfterScriptedResults = defect;
        }
        RecordingTerminal terminal = new RecordingTerminal(new ByteArrayOutputStream());
        AnnotationSessionRunner.SessionFactory<String> factory = opened -> {
            if (parameters.site() == Site.FACTORY) {
                if (parameters.failure()instanceof IOException failure) {
                    throw failure;
                }
                throw (RuntimeException) parameters.failure();
            }
            return session().build();
        };
        AnnotationSessionConfiguration<String> configuration = builder.build();

        // ACT //
        Exception thrown = assertThrows(
                Exception.class,
                () -> AnnotationSessionRunner.run(configuration, factory, () -> terminal)
        );

        // ASSERT //
        assertSame(parameters.failure(), thrown);
        assertTrue(terminal.wasClosed);
        assertEquals("", errorOutput());
        assertEquals(List.of(), terminal.lines());
    }

    @Test
    void run__rejectsDumbTerminalBeforeTheFactory() throws IOException {
        // ARRANGE //
        AnnotationSessionConfiguration<String> configuration = configuration(inputFile("=a\n"), outputFile());

        // ACT //
        int exitCode = AnnotationSessionRunner
                .run(configuration, failingFactory(), AnnotatorTestSupport::nonInteractiveTerminal);

        // ASSERT //
        assertEquals(1, exitCode);
        assertEquals(
                "crf review requires an interactive terminal; got terminal type: dumb" + System.lineSeparator(),
                errorOutput()
        );
        assertFalse(Files.exists(outputFile()));
    }

    record SessionParameters(
            String name,
            String input,
            @Nullable String existingOutput,
            List<Answer<String>> answers,
            List<String> expectedLines
    ) {}

    static Stream<SessionParameters> run__session() {
        return Stream.of(
                new SessionParameters(
                        "finishing",
                        "=a\n=b\n",
                        null,
                        List.of(accept("NN"), accept("VB")),
                        List.of("This run: 2 accepted (1 changed).", "%s is complete: it holds all 2 sequences.")
                ),
                new SessionParameters(
                        "stopping",
                        "=a\n=b\n=c\n",
                        null,
                        List.of(accept("NN"), exit()),
                        List.of(
                                "This run: 1 accepted.",
                                "%s is incomplete: it holds 1 of 3 sequences, and 2 are left.",
                                "Run the same command again to continue."
                        )
                ),
                new SessionParameters(
                        "stopping_at_once",
                        "=a\n",
                        null,
                        List.of(exit()),
                        List.of(
                                "%s is incomplete: it holds 0 of 1 sequence, and 1 is left.",
                                "Run the same command again to continue."
                        )
                ),
                new SessionParameters(
                        "continuing",
                        "=a\n=b\n=c\n",
                        "=a\n",
                        List.of(skip(), skip()),
                        List.of(
                                "Continuing at sequence 2 of 3.",
                                "This run: 2 skipped.",
                                "%s is complete: it holds all 3 sequences."
                        )
                ),
                new SessionParameters(
                        "passing_over",
                        "=pass\n=a\n",
                        null,
                        List.of(accept("NN")),
                        List.of("This run: 1 passed over, 1 accepted.", "%s is complete: it holds all 2 sequences.")
                ),
                new SessionParameters(
                        "failing_at_the_end",
                        "=a\n=b%3F\n",
                        null,
                        List.of(accept("NN")),
                        List.of(
                                "Warning: sequence 2 was skipped: The input sequence `b?` is invalid with the"
                                        + " following reason: `The input string contains an unsupported '?'"
                                        + " character`.",
                                "This run: 1 accepted, 1 could not be prepared.",
                                "%s is incomplete: it holds 1 of 2 sequences.",
                                "The last one could not be prepared. Running the same command again will retry it."
                        )
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__session(SessionParameters parameters) throws IOException {
        // ARRANGE //
        AnnotationSessionConfiguration<String> configuration = configuration(
                inputFile(parameters.input()),
                outputFile()
        );
        String existingOutput = parameters.existingOutput();
        if (existingOutput != null) {
            Files.writeString(outputFile(), existingOutput);
        }
        taggingInterface.results.addAll(parameters.answers());
        RecordingTerminal terminal = new RecordingTerminal(new ByteArrayOutputStream());

        // ACT //
        int exitCode = AnnotationSessionRunner.run(configuration, opened -> session().build(), () -> terminal);

        // ASSERT //
        assertEquals(0, exitCode);
        assertEquals(
                parameters.expectedLines().stream().map(line -> String.format(line, outputFile())).toList(),
                terminal.lines()
        );
        assertEquals("", errorOutput());
        assertTrue(terminal.wasClosed);
    }

    @Test
    void run__warnsOfEachFailureAsItHappens() throws IOException {
        // ARRANGE //
        AnnotationSessionConfiguration<String> configuration = configuration(inputFile("=b%3F\n=c\n"), outputFile());
        RecordingTerminal terminal = new RecordingTerminal(new ByteArrayOutputStream());
        List<List<String>> linesAtEachPresentation = new ArrayList<>();
        TaggingInterface<String> recording = (sequence, progress) -> {
            linesAtEachPresentation.add(terminal.lines());
            return TaggingAction.skip();
        };

        // ACT //
        AnnotationSessionRunner
                .run(configuration, opened -> session().taggingInterface(recording).build(), () -> terminal);

        // ASSERT //
        assertEquals(1, linesAtEachPresentation.size());
        assertEquals(1, linesAtEachPresentation.getFirst().size());
        assertTrue(linesAtEachPresentation.getFirst().getFirst().startsWith("Warning: sequence 1 was skipped: "));
    }

    @Test
    void run__warnsOfUndefinedTagsBeforeContinuing() throws IOException {
        // ARRANGE //
        AnnotationSessionConfiguration<String> configuration = configuration(inputFile("=a\n=b\n"), outputFile());
        Files.writeString(outputFile(), "=a\n");
        CrfTagger<String> tagger = taggerWithTagNames(Set.of("NN", "Floor", "Building"));
        taggingInterface.results.add(skip());
        RecordingTerminal terminal = new RecordingTerminal(new ByteArrayOutputStream());

        // ACT //
        AnnotationSessionRunner.run(configuration, opened -> session().tagger(tagger).build(), () -> terminal);

        // ASSERT //
        assertEquals(
                List.of(
                        "Warning: the model has tags that are not defined, so their scores are ignored: Building, Floor",
                        "Continuing at sequence 2 of 2.",
                        "This run: 1 skipped.",
                        outputFile() + " is complete: it holds all 2 sequences."
                ),
                terminal.lines()
        );
    }

    /**
     * A session that passes over an entry that starts with {@code pass} and presents every other one.
     */
    private AnnotationSession.Builder<String> session() {
        return AnnotationSession.<String>builder()
                .tagProvider(TAG_PROVIDER)
                .tokenizer(new PunctuationTokenizer())
                .filter(entry -> !entry.surface().startsWith("pass"))
                .taggingInterface(taggingInterface);
    }
}
