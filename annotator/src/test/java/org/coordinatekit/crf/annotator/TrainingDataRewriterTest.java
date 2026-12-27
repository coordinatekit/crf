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

import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.io.Provenance;
import org.coordinatekit.crf.core.io.ProvenanceSource;
import org.coordinatekit.crf.core.io.TrainingSequenceWriter;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.readOutput;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeInput;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TrainingDataRewriterTest {
    @Test
    void count__failsOnMalformedLaterSequence(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("input.lines");
        Files.write(inputFile, List.of("DT=the", "no separator"));
        TrainingDataRewriter<String> rewriter = lineRewriter();

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> rewriter.count(inputFile)
        );

        // ASSERT //
        assertEquals("A segment has no '=' separator: no separator", exception.getMessage());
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

    private static List<TrainingSequence<String>> readLines(Path file) throws IOException {
        try (Stream<TrainingSequence<String>> stream = new LineTrainingData().read(file)) {
            return stream.toList();
        }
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
        Provenance provenance = writeWithProvenance(xml, inputFile);

        // ACT //
        Provenance actual = new TrainingDataRewriter<>(xml, xml).readProvenance(inputFile);

        // ASSERT //
        assertEquals(provenance, actual);
    }

    @Test
    void readProvenance__sequencerCannotReadIt(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        Path inputFile = tempDirectory.resolve("input.xml");
        writeWithProvenance(xml, inputFile);

        // A lambda exposes only the reading role, which hides the provenance support of xml itself.
        TrainingDataRewriter<String> rewriter = new TrainingDataRewriter<>(input -> xml.read(input), xml);

        // ACT //
        Provenance actual = rewriter.readProvenance(inputFile);

        // ASSERT //
        assertNull(actual);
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
            return new TrainingDataRewriter.Outcome<>(sequence, false);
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
            return new TrainingDataRewriter.Outcome<>(
                    words(List.of(sequence.surface() + "-rewritten"), List.of("VB")),
                    false
            );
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
            return new TrainingDataRewriter.Outcome<>(
                    words(List.of(sequence.surface()), List.of("VB")),
                    index == parameters.stopIndex()
            );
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
        Provenance provenance = writeWithProvenance(xml, inputFile);
        Path outputFile = tempDirectory.resolve("output.xml");

        // ACT //
        new TrainingDataRewriter<>(xml, xml).rewrite(
                inputFile,
                outputFile,
                provenance,
                (index, sequence) -> new TrainingDataRewriter.Outcome<>(sequence, false)
        );

        // ASSERT //
        assertEquals(provenance, xml.readProvenance(outputFile).orElseThrow());
        assertEquals(List.of("first"), surfacesOf(readOutput(outputFile)));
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
                        "inputFile and outputFile must be different paths: "
                ),
                new ValidateFreshPassExceptionParameters(
                        "output_not_empty",
                        "output.lines",
                        ReviewPreconditionException.class,
                        "outputFile must be absent or empty for a fresh review pass: "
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

    private static Path writeThreeLines(Path directory) throws IOException {
        Path file = directory.resolve("input.lines");
        try (TrainingSequenceWriter<String> writer = new LineTrainingData().appendingWriter(file)) {
            for (String word : List.of("first", "second", "third")) {
                writer.write(words(List.of(word), List.of("NN")));
            }
        }
        return file;
    }

    private static Provenance writeWithProvenance(XmlTrainingData<String> xml, Path file) throws IOException {
        Provenance provenance = Provenance.builder()
                .addSource(ProvenanceSource.builder("Portal").build())
                .notes("Tagged by hand.")
                .build();
        try (TrainingSequenceWriter<String> writer = xml.writer(Files.newOutputStream(file), provenance)) {
            writer.write(words(List.of("first"), List.of("NN")));
        }
        return provenance;
    }
}
