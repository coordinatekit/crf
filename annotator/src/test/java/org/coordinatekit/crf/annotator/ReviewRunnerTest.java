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

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.MALFORMED_XML;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.interactiveTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.nonInteractiveTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.quietTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.readOutput;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tagsOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeInput;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeSequences;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.coordinatekit.crf.annotator.AnnotatorTestSupport.FixedTagger;
import org.coordinatekit.crf.annotator.terminal.TerminalTaggingInterface;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.jline.terminal.Terminal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Tests the parser-free review invocation: the interactive-terminal precondition, the fresh-pass
 * precondition, execution, and the exit-code mapping driven through the caller-owned-terminal seam
 * {@link ReviewRunner#run(ReviewConfiguration, ReviewRunner.ReviewerFactory, Terminal)}.
 */
class ReviewRunnerTest {
    private static final ReviewRunner.ReviewerFactory UNUSED_FACTORY = (configuration, terminal) -> {
        throw new AssertionError("factory should not be invoked");
    };

    @RegisterExtension
    final CapturedStandardStreams streams = new CapturedStandardStreams();

    private static ReviewConfiguration configuration(Path input, Path output) {
        return ReviewConfiguration.builder().input(input).model(Path.of("model.crf")).output(output).build();
    }

    /**
     * Returns standard error without SLF4J's missing-provider warning, which is printed once per JVM,
     * by whichever test reaches SLF4J first.
     */
    private String errorOutput() {
        return streams.err()
                .lines()
                .filter(line -> !line.startsWith("SLF4J("))
                .map(line -> line + System.lineSeparator())
                .collect(Collectors.joining());
    }

    /**
     * Builds a reviewer whose tagger, in place of the configured model, prefers {@code VB} for "dog".
     */
    private static ReviewRunner.ReviewerFactory reviewerFactory() {
        return (configuration, sharedTerminal) -> {
            TerminalTaggingInterface<String> ui = TerminalTaggingInterface.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .terminal(sharedTerminal)
                    .threshold(configuration.threshold())
                    .build();
            FixedTagger tagger = new FixedTagger(
                    Map.of(
                            "the dog",
                            List.of(Map.of("DT", 0.95), Map.of("VB", 0.70, "NN", 0.20, "DT", 0.10)),
                            "thedog",
                            List.of(Map.of("NN", 0.95))
                    ),
                    new WhitespaceTokenizer()
            );
            return TrainingDataReviewer.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .tagger(tagger)
                    .taggingInterface(ui)
                    .terminal(sharedTerminal)
                    .threshold(configuration.threshold())
                    .build();
        };
    }

    @Test
    void run__dumbTerminalRejected(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        ReviewConfiguration configuration = configuration(
                tempDirectory.resolve("in.xml"),
                tempDirectory.resolve("out.xml")
        );

        // ACT //
        int exitCode;
        try (Terminal terminal = nonInteractiveTerminal()) {
            exitCode = ReviewRunner.run(configuration, UNUSED_FACTORY, terminal);
        }

        // ASSERT //
        assertEquals(1, exitCode);
        assertTrue(
                streams.err().contains("review requires an interactive terminal"),
                "expected stderr to contain precondition message, was: " + streams.err()
        );
    }

    @Test
    void run__happyPathWritesEditedTag(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("the", "dog"), List.of("DT", "NN")));
        Path outputFile = tempDirectory.resolve("out.xml");

        // ACT //
        int exitCode;
        // Edit the second token, take the highest-scoring candidate (VB), then accept.
        try (Terminal terminal = interactiveTerminal("2\n1\nA\n")) {
            exitCode = ReviewRunner.run(configuration(inputFile, outputFile), reviewerFactory(), terminal);
        }

        // ASSERT //
        assertEquals(0, exitCode);
        assertTrue(errorOutput().isBlank(), "happy path should not write to err; was: " + errorOutput());
        List<TrainingSequence<String>> written = readOutput(outputFile);
        assertEquals(1, written.size());
        assertEquals(List.of("DT", "VB"), tagsOf(written.getFirst()));
        assertEquals("the dog", written.getFirst().surface());
    }

    @Test
    void run__honorsStartAt(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        TrainingSequence<String> sequence = words(List.of("the", "dog"), List.of("DT", "NN"));
        Path inputFile = writeInput(tempDirectory, sequence, sequence);
        Path outputFile = tempDirectory.resolve("out.xml");
        ReviewConfiguration configuration = ReviewConfiguration.builder()
                .input(inputFile)
                .model(Path.of("model.crf"))
                .output(outputFile)
                .startAt(2)
                .build();

        // ACT //
        int exitCode;
        // One edit and accept, which lands on the second sequence only when the first is passed over.
        try (Terminal terminal = interactiveTerminal("2\n1\nA\n")) {
            exitCode = ReviewRunner.run(configuration, reviewerFactory(), terminal);
        }

        // ASSERT //
        assertEquals(0, exitCode);
        assertEquals(
                List.of(List.of("DT", "NN"), List.of("DT", "VB")),
                readOutput(outputFile).stream().map(AnnotatorTestSupport::tagsOf).toList()
        );
    }

    @Test
    void run__malformedInputReturnsExitCodeOne(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("in.xml");
        Files.writeString(inputFile, MALFORMED_XML, StandardCharsets.UTF_8);
        ReviewConfiguration configuration = configuration(inputFile, tempDirectory.resolve("out.xml"));

        // ACT //
        int exitCode;
        try (Terminal terminal = quietTerminal()) {
            exitCode = ReviewRunner.run(configuration, reviewerFactory(), terminal);
        }

        // ASSERT //
        assertEquals(1, exitCode);
        String stderr = errorOutput();
        assertTrue(
                stderr.startsWith("Review failed: The training data is not well-formed XML: ParseError at "),
                "expected stderr to identify the parse-failure path; was: " + stderr
        );
        assertEquals(1, stderr.lines().count(), "expected a one-line error; was: " + stderr);
    }

    @Test
    void run__misalignedInputReturnsExitCodeOne(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path inputFile = writeInput(
                tempDirectory,
                TrainingSequence.ofTokens(List.of("the", "dog"), List.of("DT", "NN"))
        );
        Path outputFile = tempDirectory.resolve("out.xml");

        // ACT //
        int exitCode;
        try (Terminal terminal = quietTerminal()) {
            exitCode = ReviewRunner.run(configuration(inputFile, outputFile), reviewerFactory(), terminal);
        }

        // ASSERT //
        assertEquals(1, exitCode);
        String stderr = errorOutput();
        assertTrue(stderr.startsWith("Review failed: 1 of 1 sequences in "), "was: " + stderr);
        assertEquals(1, stderr.lines().count(), "expected a one-line error; was: " + stderr);
        assertFalse(Files.exists(outputFile), "no output file after a mismatch");
    }

    @Test
    void run__missingInputPropagates(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        ReviewConfiguration configuration = configuration(
                tempDirectory.resolve("does-not-exist.xml"),
                tempDirectory.resolve("out.xml")
        );

        // ACT & ASSERT //
        try (Terminal terminal = quietTerminal()) {
            assertThrows(NoSuchFileException.class, () -> ReviewRunner.run(configuration, reviewerFactory(), terminal));
        }
        assertEquals("", errorOutput(), "an I/O failure is left to the caller to report");
    }

    @Test
    void run__nonEmptyOutputRejectedBeforeTheFactory(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("the", "dog"), List.of("DT", "NN")));
        Path outputFile = writeSequences(
                tempDirectory.resolve("out.xml"),
                words(List.of("already", "here"), List.of("NN", "NN"))
        );

        // ACT //
        int exitCode;
        try (Terminal terminal = quietTerminal()) {
            exitCode = ReviewRunner.run(configuration(inputFile, outputFile), UNUSED_FACTORY, terminal);
        }

        // ASSERT //
        assertEquals(1, exitCode);
        String stderr = errorOutput();
        assertTrue(stderr.startsWith("Review failed: output must be absent or empty"), "was: " + stderr);
    }
}
