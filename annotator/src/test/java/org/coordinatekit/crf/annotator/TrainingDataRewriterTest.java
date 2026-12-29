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

import org.coordinatekit.crf.annotator.TrainingDataRewriter.Outcome;
import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.io.Provenance;
import org.coordinatekit.crf.core.io.ProvenanceSource;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.coordinatekit.crf.core.io.TrainingDataStreamer;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.readLines;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.readOutput;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeInput;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeLines;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeWithProvenance;
import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TrainingDataRewriterTest {
    @Test
    void count__failsOnMalformedLaterSequence(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = Files.createFile(tempDirectory.resolve("input.lines"));
        // A list-backed stream knows its size, so Stream.count() would not parse any of it.
        TrainingDataReader<String> sized = input -> Stream.of("the", "malformed").toList().stream().map(entry -> {
            if (entry.equals("malformed")) {
                throw new InvalidTrainingDataException("The entry is malformed.");
            }
            return tagged(words(List.of(entry), List.of("DT")));
        });
        TrainingDataRewriter<String> rewriter = new TrainingDataRewriter<>(sized, new LineTrainingData());

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> rewriter.count(inputFile)
        );

        // ASSERT //
        assertEquals("The entry is malformed.", exception.getMessage());
    }

    @Test
    void count__includesUntaggedEntries(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeMixedLines(tempDirectory);

        // ACT //
        int count = lineRewriter().count(inputFile);

        // ASSERT //
        assertEquals(6, count);
    }

    @Test
    void count__returnsNumberOfSequences(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeThreeLines(tempDirectory);

        // ACT //
        int count = lineRewriter().count(inputFile);

        // ASSERT //
        assertEquals(3, count);
    }

    private static TrainingDataRewriter<String> lineRewriter() {
        LineTrainingData lines = new LineTrainingData();
        return new TrainingDataRewriter<>(lines, lines);
    }

    @Test
    void readProvenance__absentFromInput(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        Path inputFile = writeInput(tempDirectory, words(List.of("the"), List.of("DT")));

        // ACT //
        Provenance actual = new TrainingDataRewriter<>(xml, xml).readProvenance(inputFile);

        // ASSERT //
        assertNull(actual);
    }

    @Test
    void readProvenance__present(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        Path inputFile = tempDirectory.resolve("input.xml");
        Provenance provenance = writeWithProvenance(xml, inputFile, words(List.of("first"), List.of("NN")));

        // ACT //
        Provenance actual = new TrainingDataRewriter<>(xml, xml).readProvenance(inputFile);

        // ASSERT //
        assertEquals(provenance, actual);
    }

    @Test
    void readProvenance__readerCannotReadIt(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        Path inputFile = tempDirectory.resolve("input.xml");
        writeWithProvenance(xml, inputFile, words(List.of("first"), List.of("NN")));

        // A lambda exposes only the reading role, which hides the provenance support of xml itself.
        TrainingDataRewriter<String> rewriter = new TrainingDataRewriter<>(input -> xml.readEntries(input), xml);

        // ACT //
        Provenance actual = rewriter.readProvenance(inputFile);

        // ASSERT //
        assertNull(actual);
    }

    record RewriteExceptionParameters(
            String name,
            String outputName,
            @Nullable Provenance provenance,
            Class<? extends Exception> expectedClass,
            Function<Path, String> expectedMessage
    ) {}

    static Stream<RewriteExceptionParameters> rewrite__exception() {
        return Stream.of(
                new RewriteExceptionParameters(
                        "output_equal_to_input",
                        "input.lines",
                        null,
                        ReviewPreconditionException.class,
                        output -> "input and output must be different paths: " + output
                ),
                new RewriteExceptionParameters(
                        "output_not_empty",
                        "output.lines",
                        null,
                        ReviewPreconditionException.class,
                        output -> "output must be absent or empty: " + output
                ),
                new RewriteExceptionParameters(
                        "provenance_the_streamer_cannot_write",
                        "output.lines",
                        Provenance.builder().addSource(ProvenanceSource.builder("Portal").build()).build(),
                        IllegalArgumentException.class,
                        output -> "provenance was given, but the streamer cannot write it"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void rewrite__exception(RewriteExceptionParameters parameters, @TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeThreeLines(tempDirectory);
        Path outputFile = tempDirectory.resolve(parameters.outputName());
        if (!outputFile.equals(inputFile)) {
            Files.writeString(outputFile, "DT=the");
        }
        String contentBefore = Files.readString(outputFile);

        // ACT //
        Exception exception = assertThrows(
                parameters.expectedClass(),
                () -> lineRewriter().rewrite(
                        inputFile,
                        outputFile,
                        parameters.provenance(),
                        (index, sequence) -> Outcome.proceed(sequence)
                )
        );

        // ASSERT //
        assertEquals(parameters.expectedMessage().apply(outputFile), exception.getMessage());
        assertEquals(contentBefore, Files.readString(outputFile));
    }

    @Test
    void rewrite__flushesCopiedSequences(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeThreeLines(tempDirectory);
        Path outputFile = tempDirectory.resolve("output.lines");
        List<String> calls = new ArrayList<>();
        TrainingDataStreamer<String> recording = output -> new TrainingEntryWriter<>() {
            @Override
            public void close() {}

            @Override
            public void flush() {
                calls.add("flush");
            }

            @Override
            public void write(TrainingEntry<String> entry) {
                calls.add("write " + entry.surface());
            }
        };

        // ACT //
        new TrainingDataRewriter<>(new LineTrainingData(), recording)
                .rewrite(inputFile, outputFile, null, (index, sequence) -> Outcome.stop(sequence));

        // ASSERT //
        assertEquals(List.of("write first", "flush", "write second", "flush", "write third", "flush"), calls);
    }

    @Test
    void rewrite__flushesEachSequence(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeThreeLines(tempDirectory);
        Path outputFile = tempDirectory.resolve("output.lines");
        List<List<String>> writtenWhenPresented = new ArrayList<>();

        // ACT //
        lineRewriter().rewrite(inputFile, outputFile, null, (index, sequence) -> {
            writtenWhenPresented.add(surfacesOf(readLines(outputFile)));
            return Outcome.proceed(sequence);
        });

        // ASSERT //
        assertEquals(List.of(List.of(), List.of("first"), List.of("first", "second")), writtenWhenPresented);
    }

    @Test
    void rewrite__keepsOrderAndWritesStepResults(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeThreeLines(tempDirectory);
        Path outputFile = tempDirectory.resolve("output.lines");
        List<Integer> indexes = new ArrayList<>();
        List<String> presented = new ArrayList<>();

        // ACT //
        int copied = lineRewriter().rewrite(inputFile, outputFile, null, (index, sequence) -> {
            indexes.add(index);
            presented.add(sequence.surface());
            return Outcome.proceed(words(List.of(sequence.surface() + "-rewritten"), List.of("VB")));
        });

        // ASSERT //
        assertEquals(0, copied);
        assertEquals(List.of(0, 1, 2), indexes);
        assertEquals(List.of("first", "second", "third"), presented);
        assertEquals(
                List.of("first-rewritten", "second-rewritten", "third-rewritten"),
                surfacesOf(readLines(outputFile))
        );
    }

    @Test
    void rewrite__stepThrows(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeThreeLines(tempDirectory);
        Path outputFile = tempDirectory.resolve("output.lines");

        // ACT //
        IOException exception = assertThrows(
                IOException.class,
                () -> lineRewriter().rewrite(inputFile, outputFile, null, (index, sequence) -> {
                    if (index == 1) {
                        throw new IOException("The step failed.");
                    }
                    return Outcome.proceed(sequence);
                })
        );

        // ASSERT //
        assertEquals("The step failed.", exception.getMessage());
        assertEquals(List.of("first"), surfacesOf(readLines(outputFile)));
    }

    record RewriteStopParameters(
            String name,
            int stopIndex,
            int expectedCopied,
            int expectedStepCalls,
            List<String> expectedTags
    ) {}

    static Stream<RewriteStopParameters> rewrite__stop() {
        return Stream.of(
                new RewriteStopParameters("first_sequence", 0, 2, 1, List.of("VB", "NN", "NN")),
                new RewriteStopParameters("middle_sequence", 1, 1, 2, List.of("VB", "VB", "NN")),
                new RewriteStopParameters("last_sequence", 2, 0, 3, List.of("VB", "VB", "VB")),
                new RewriteStopParameters("never_stops", -1, 0, 3, List.of("VB", "VB", "VB"))
        );
    }

    @MethodSource
    @ParameterizedTest
    void rewrite__stop(RewriteStopParameters parameters, @TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeThreeLines(tempDirectory);
        Path outputFile = tempDirectory.resolve("output.lines");
        List<Integer> stepCalls = new ArrayList<>();

        // ACT //
        int copied = lineRewriter().rewrite(inputFile, outputFile, null, (index, sequence) -> {
            stepCalls.add(index);
            return new Outcome<>(words(List.of(sequence.surface()), List.of("VB")), index == parameters.stopIndex());
        });

        // ASSERT //
        assertEquals(parameters.expectedCopied(), copied);
        assertEquals(parameters.expectedStepCalls(), stepCalls.size());
        List<TrainingSequence<String>> written = readLines(outputFile);
        assertEquals(List.of("first", "second", "third"), surfacesOf(written));
        assertEquals(
                parameters.expectedTags(),
                written.stream().flatMap(sequence -> AnnotatorTestSupport.tagsOf(sequence).stream()).toList()
        );
    }

    @Test
    void rewrite__writesProvenance(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        Path inputFile = tempDirectory.resolve("input.xml");
        Provenance provenance = writeWithProvenance(xml, inputFile, words(List.of("first"), List.of("NN")));
        Path outputFile = tempDirectory.resolve("output.xml");

        // ACT //
        new TrainingDataRewriter<>(xml, xml)
                .rewrite(inputFile, outputFile, provenance, (index, sequence) -> Outcome.proceed(sequence));

        // ASSERT //
        assertEquals(provenance, xml.readProvenance(outputFile).orElseThrow());
        assertEquals(List.of("first"), surfacesOf(readOutput(outputFile)));
    }

    record RewriteUntaggedEntriesParameters(
            String name,
            int stopIndex,
            List<Integer> expectedIndexes,
            int expectedCopied
    ) {}

    static Stream<RewriteUntaggedEntriesParameters> rewrite__writesUntaggedEntriesThroughInPlace() {
        return Stream.of(
                new RewriteUntaggedEntriesParameters("never_stopped", -1, List.of(1, 3, 5), 0),
                // Untagged entries sit both before and after the stop, and none of them counts as copied.
                new RewriteUntaggedEntriesParameters("stopped_at_the_first_sequence", 1, List.of(1), 2)
        );
    }

    @MethodSource
    @ParameterizedTest
    void rewrite__writesUntaggedEntriesThroughInPlace(
            RewriteUntaggedEntriesParameters parameters,
            @TempDir Path tempDirectory
    ) throws Exception {
        // ARRANGE //
        Path inputFile = writeMixedLines(tempDirectory);
        Path outputFile = tempDirectory.resolve("output.lines");
        List<Integer> indexes = new ArrayList<>();

        // ACT //
        int copied = lineRewriter().rewrite(inputFile, outputFile, null, (index, sequence) -> {
            indexes.add(index);
            return index == parameters.stopIndex() ? Outcome.stop(sequence) : Outcome.proceed(sequence);
        });

        // ASSERT //
        assertEquals(parameters.expectedIndexes(), indexes);
        assertEquals(parameters.expectedCopied(), copied);
        assertEquals(Files.readString(inputFile), Files.readString(outputFile));
    }

    private static List<String> surfacesOf(List<TrainingSequence<String>> sequences) {
        return sequences.stream().map(TrainingSequence::surface).toList();
    }

    record ValidateFreshPassExceptionParameters(
            String name,
            String outputName,
            Class<? extends Exception> expectedClass,
            String expectedMessagePrefix
    ) {}

    static Stream<ValidateFreshPassExceptionParameters> validateFreshPass__exception() {
        return Stream.of(
                new ValidateFreshPassExceptionParameters(
                        "output_equal_to_input",
                        "input.lines",
                        ReviewPreconditionException.class,
                        "input and output must be different paths: "
                ),
                new ValidateFreshPassExceptionParameters(
                        "output_not_empty",
                        "output.lines",
                        ReviewPreconditionException.class,
                        "output must be absent or empty: "
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void validateFreshPass__exception(ValidateFreshPassExceptionParameters parameters, @TempDir Path tempDirectory)
            throws Exception {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("input.lines");
        Path outputFile = tempDirectory.resolve(parameters.outputName());
        Files.writeString(outputFile, "DT=the");

        // ACT //
        Exception exception = assertThrows(
                parameters.expectedClass(),
                () -> TrainingDataRewriter.validateFreshPass(inputFile, outputFile)
        );

        // ASSERT //
        assertEquals(parameters.expectedMessagePrefix() + outputFile, exception.getMessage());
    }

    private static Path writeMixedLines(Path tempDirectory) throws IOException {
        Path file = tempDirectory.resolve("input.lines");
        LineTrainingData lines = new LineTrainingData();
        try (var writer = lines.appendingWriter(file)) {
            writer.write(untagged("123 Main St N/A"));
            writer.write(tagged(words(List.of("first"), List.of("DT"))));
            writer.write(untagged("  "));
            writer.write(tagged(words(List.of("second"), List.of("DT"))));
            writer.write(untagged(""));
            writer.write(tagged(words(List.of("third"), List.of("DT"))));
        }
        return file;
    }

    private static Path writeThreeLines(Path directory) throws IOException {
        return writeLines(
                directory.resolve("input.lines"),
                words(List.of("first"), List.of("NN")),
                words(List.of("second"), List.of("NN")),
                words(List.of("third"), List.of("NN"))
        );
    }
}
