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
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.assertMessageContains;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.describe;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeEntries;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeWithProvenance;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SessionFilesTest {
    private static final XmlTrainingData<String> XML = new XmlTrainingData<>(TAG_PROVIDER);

    record CheckParameters(
            String name,
            String input,
            @Nullable String output,
            SessionFiles.Counts expected,
            boolean expectedComplete
    ) {}

    static Stream<CheckParameters> check() {
        return Stream.of(
                new CheckParameters("absent_output", "=a\n=b\n", null, new SessionFiles.Counts(0, 2), false),
                new CheckParameters("empty_output", "=a\n=b\n", "", new SessionFiles.Counts(0, 2), false),
                new CheckParameters("partial_output", "=a\n=b\n", "=a\n", new SessionFiles.Counts(1, 2), false),
                new CheckParameters(
                        "complete_output_of_other_content",
                        "=a\n=b\n",
                        "=c\nNN=d\n",
                        new SessionFiles.Counts(2, 2),
                        true
                ),
                new CheckParameters("empty_input", "", null, new SessionFiles.Counts(0, 0), true)
        );
    }

    @MethodSource
    @ParameterizedTest
    void check(CheckParameters parameters, @TempDir Path directory) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = lineFiles(directory, parameters.input(), parameters.output());

        // ACT //
        SessionFiles.Counts actual = files.check();

        // ASSERT //
        assertEquals(parameters.expected(), actual);
        assertEquals(parameters.expectedComplete(), actual.complete());
    }

    @Test
    void check__countsInputByParsingEveryEntry(@TempDir Path directory) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = lineFiles(directory, "=a\nmalformed\n", null);

        // ACT + ASSERT //
        assertThrows(InvalidTrainingDataException.class, files::check);
    }

    @Test
    void check__malformedInputLeavesOutputUnrecovered(@TempDir Path directory) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = lineFiles(directory, "bad\n", "=a\nNN=b");

        // ACT //
        assertThrows(InvalidTrainingDataException.class, files::check);

        // ASSERT //
        assertEquals("=a\nNN=b", Files.readString(directory.resolve("output.lines")));
    }

    @Test
    void check__recoversOutputBeforeCounting(@TempDir Path directory) throws IOException {
        // ARRANGE //
        // The last line is cut short and still parses, so counting it first would count two entries.
        SessionFiles<String> files = lineFiles(directory, "=a\n=b\n", "=a\nNN=b");

        // ACT //
        SessionFiles.Counts actual = files.check();

        // ASSERT //
        assertEquals(new SessionFiles.Counts(1, 2), actual);
        assertEquals("=a\n", Files.readString(directory.resolve("output.lines")));
    }

    @Test
    void check__rejectsCutOffFileUsedAsBothInputAndOutput(@TempDir Path directory) throws IOException {
        // ARRANGE //
        Path file = writeEntries(directory.resolve("data.xml"), List.of(untagged("a"), untagged("b")));
        String complete = Files.readString(file);
        String cutOff = complete.substring(0, complete.lastIndexOf("</"));
        Files.writeString(file, cutOff);
        SessionFiles<String> files = new SessionFiles<>(file, XML, file, XML);

        // ACT //
        assertThrows(InvalidTrainingDataException.class, files::check);

        // ASSERT //
        assertEquals(cutOff, Files.readString(file));
    }

    @Test
    void check__tooManyEntries(@TempDir Path directory) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = lineFiles(directory, "=a\n=b\n", "=a\n=b\n=c\n");

        // ACT //
        SessionFileException exception = assertThrows(SessionFileException.class, files::check);

        // ASSERT //
        assertEquals(
                "The output " + directory.resolve("output.lines") + " holds 3 entries, more than the 2 in the input "
                        + directory.resolve("input.lines") + ".",
                exception.getMessage()
        );
    }

    @Test
    void constructor__rejectsOutputThatCannotKeepProvenance(@TempDir Path directory) {
        // ACT //
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> new SessionFiles<>(
                        directory.resolve("input.xml"),
                        XML,
                        directory.resolve("output.lines"),
                        new LineTrainingData()
                )
        );

        // ASSERT //
        assertMessageContains(exception, "the input reader can read provenance", "the output format cannot write it");
    }

    private static SessionFiles<String> lineFiles(Path directory, String input, @Nullable String output)
            throws IOException {
        Path inputFile = Files.writeString(directory.resolve("input.lines"), input);
        Path outputFile = directory.resolve("output.lines");
        if (output != null) {
            Files.writeString(outputFile, output);
        }
        return new SessionFiles<>(inputFile, new LineTrainingData(), outputFile, new LineTrainingData());
    }

    @Test
    void openWriter__existingOutputKeepsItsOwnProvenance(@TempDir Path directory) throws IOException {
        // ARRANGE //
        Path input = directory.resolve("input.xml");
        writeWithProvenance(XML, input, words(List.of("a"), List.of("NN")));
        Path output = directory.resolve("output.xml");
        Provenance existing = Provenance.builder().addSource(ProvenanceSource.builder("Elsewhere").build()).build();
        try (TrainingEntryWriter<String> writer = XML.writer(Files.newOutputStream(output), existing)) {
            writer.write(untagged("kept"));
        }
        SessionFiles<String> files = new SessionFiles<>(input, XML, output, XML);

        // ACT //
        try (TrainingEntryWriter<String> writer = files.openWriter()) {
            writer.write(untagged("b"));
        }

        // ASSERT //
        assertEquals(Optional.of(existing), XML.readProvenance(output));
        assertEquals(List.of("untagged:kept", "untagged:b"), describe(output));
    }

    @Test
    void openWriter__inputWithoutProvenance(@TempDir Path directory) throws IOException {
        // ARRANGE //
        Path input = writeEntries(directory.resolve("input.xml"), List.of(untagged("a")));
        Path output = directory.resolve("output.xml");
        SessionFiles<String> files = new SessionFiles<>(input, XML, output, XML);

        // ACT //
        files.openWriter().close();

        // ASSERT //
        assertEquals(Optional.empty(), XML.readProvenance(output));
        assertEquals(List.of(), describe(output));
    }

    record OpenWriterProvenanceParameters(String name, boolean emptyOutputExists) {}

    static Stream<OpenWriterProvenanceParameters> openWriter__newOutputRecordsInputProvenance() {
        return Stream.of(
                new OpenWriterProvenanceParameters("absent_output", false),
                new OpenWriterProvenanceParameters("empty_output", true)
        );
    }

    @MethodSource
    @ParameterizedTest
    void openWriter__newOutputRecordsInputProvenance(OpenWriterProvenanceParameters parameters, @TempDir Path directory)
            throws IOException {
        // ARRANGE //
        Path input = directory.resolve("input.xml");
        Path output = directory.resolve("output.xml");
        if (parameters.emptyOutputExists()) {
            Files.createFile(output);
        }
        Provenance provenance = writeWithProvenance(XML, input, words(List.of("a"), List.of("NN")));
        SessionFiles<String> files = new SessionFiles<>(input, XML, output, XML);

        // ACT //
        try (TrainingEntryWriter<String> writer = files.openWriter()) {
            writer.write(untagged("b"));
        }

        // ASSERT //
        assertEquals(Optional.of(provenance), XML.readProvenance(output));
        assertEquals(List.of("untagged:b"), describe(output));
    }

    @Test
    void openWriter__readerWithoutProvenanceDropsIt(@TempDir Path directory) throws IOException {
        // ARRANGE //
        Path input = directory.resolve("input.xml");
        writeWithProvenance(XML, input, words(List.of("a"), List.of("NN")));
        Path output = directory.resolve("output.lines");
        SessionFiles<String> files = new SessionFiles<>(
                input,
                stream -> XML.readEntries(stream),
                output,
                new LineTrainingData()
        );

        // ACT //
        files.openWriter().close();

        // ASSERT //
        assertEquals("", Files.readString(output));
        assertFalse(Files.readString(input).isEmpty());
    }

    @Test
    void readInput(@TempDir Path directory) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = lineFiles(directory, "=a\nNN=b\n", null);

        // ACT //
        List<String> actual;
        try (Stream<TrainingEntry<String>> entries = files.readInput()) {
            actual = entries.map(TrainingEntry::surface).toList();
        }

        // ASSERT //
        assertEquals(List.of("a", "b"), actual);
    }
}
