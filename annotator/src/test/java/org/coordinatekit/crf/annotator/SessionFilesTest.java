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
import org.coordinatekit.crf.core.io.TrainingDataAppender;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class SessionFilesTest {
    private static final XmlTrainingData<String> XML = new XmlTrainingData<>(TAG_PROVIDER);

    /** The line format, which can leave damage in its output for the count to find. */
    record LineFormat(boolean recovers) implements TrainingDataAppender<String>, TrainingDataReader<String> {
        @Override
        public TrainingEntryWriter<String> appendingWriter(Path output) throws IOException {
            return new LineTrainingData().appendingWriter(output);
        }

        @Override
        public Stream<TrainingEntry<String>> readEntries(InputStream input) throws IOException {
            return new LineTrainingData().readEntries(input);
        }

        @Override
        public void recover(Path output) throws IOException {
            if (recovers) {
                new LineTrainingData().recover(output);
            }
        }
    }

    record CheckParameters(
            String name,
            String input,
            @Nullable String output,
            SessionFiles.Counts expected,
            boolean expectedComplete
    ) {}

    static Stream<CheckParameters> check() {
        return Stream.of(
                new CheckParameters("absent_output", "=a\n=b\n", null, counts(0, 2), false),
                new CheckParameters("empty_output", "=a\n=b\n", "", counts(0, 2), false),
                new CheckParameters("partial_output", "=a\n=b\n", "=a\n", counts(1, 2), false),
                new CheckParameters(
                        "complete_output_of_other_content",
                        "=a\n=b\n",
                        "=c\nNN=d\n",
                        counts(2, 2, 1),
                        true
                ),
                new CheckParameters(
                        "tagged_and_untagged_output",
                        "=a\n=b\n=c\n=d\n=e\n",
                        "NN=a\n=b\nVB=c\n=d\n",
                        counts(4, 5, 0, 2),
                        false
                ),
                new CheckParameters("empty_input", "", null, counts(0, 0), true)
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
    void check__completeOutputMayBeReadOnly(@TempDir Path directory) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = lineFiles(directory, "=a\n", "=a\n");
        makeReadOnly(directory.resolve("output.lines"));

        // ACT //
        SessionFiles.Counts actual = files.check();

        // ASSERT //
        assertEquals(counts(1, 1), actual);
    }

    @Test
    void check__countsInputByParsingEveryEntry(@TempDir Path directory) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = lineFiles(directory, "=a\nmalformed\n", null);

        // ACT //
        SessionFileException exception = assertThrows(SessionFileException.class, files::check);

        // ASSERT //
        assertInstanceOf(InvalidTrainingDataException.class, exception.getCause());
    }

    /** The paths of files that fail a check, and how the check reports them. */
    record FailingFiles(
            Path input,
            Path output,
            LineFormat outputFormat,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    /** Writes files under a directory that fail a check. */
    @FunctionalInterface
    interface Arrangement {
        FailingFiles arrange(Path directory) throws IOException;
    }

    record CheckExceptionParameters(String name, Arrangement arrangement) {}

    static Stream<CheckExceptionParameters> check__exception() {
        Stream.Builder<CheckExceptionParameters> cases = Stream.builder();
        cases.add(new CheckExceptionParameters("missing_input", directory -> {
            Path input = directory.resolve("input.lines");
            return failing(input, directory.resolve("output.lines"), "The input " + input + " does not exist.");
        }));
        cases.add(new CheckExceptionParameters("input_is_a_directory", directory -> {
            Path input = Files.createDirectory(directory.resolve("input.lines"));
            return failing(input, directory.resolve("output.lines"), "The input " + input + " is a directory.");
        }));
        cases.add(new CheckExceptionParameters("input_is_not_a_regular_file", directory -> {
            assumeTrue(Files.exists(Path.of("/dev/null")), "/dev/null does not exist");
            Path input = Path.of("/dev/null");
            return failing(input, directory.resolve("output.lines"), "The input /dev/null is not a regular file.");
        }));
        cases.add(new CheckExceptionParameters("unreadable_input", directory -> {
            Path input = Files.writeString(directory.resolve("input.lines"), "=a\n");
            makeUnreadable(input);
            return failing(input, directory.resolve("output.lines"), "The input " + input + " cannot be read.");
        }));
        cases.add(new CheckExceptionParameters("output_is_a_directory", directory -> {
            Path input = Files.writeString(directory.resolve("input.lines"), "=a\n");
            Path output = Files.createDirectory(directory.resolve("output.lines"));
            return failing(input, output, "The output " + output + " is a directory.");
        }));
        cases.add(new CheckExceptionParameters("unreadable_output", directory -> {
            Path input = Files.writeString(directory.resolve("input.lines"), "=a\n");
            Path output = Files.writeString(directory.resolve("output.lines"), "=a\n");
            makeUnreadable(output);
            return failing(input, output, "The output " + output + " cannot be read.");
        }));
        cases.add(new CheckExceptionParameters("missing_output_directory", directory -> {
            Path input = Files.writeString(directory.resolve("input.lines"), "=a\n");
            Path output = directory.resolve("absent").resolve("output.lines");
            return failing(input, output, "The directory of the output " + output + " does not exist.");
        }));
        cases.add(new CheckExceptionParameters("same_file_spelled_differently", directory -> {
            Path input = Files.writeString(directory.resolve("input.lines"), "=a\n");
            Path output = directory.resolve(".").resolve("input.lines");
            return failing(input, output, "The input " + input + " and the output " + output + " are the same file.");
        }));
        cases.add(new CheckExceptionParameters("same_file_through_a_link", directory -> {
            Path input = Files.writeString(directory.resolve("input.lines"), "=a\n");
            Path output = Files.createSymbolicLink(directory.resolve("output.lines"), input);
            return failing(input, output, "The input " + input + " and the output " + output + " are the same file.");
        }));
        cases.add(new CheckExceptionParameters("malformed_input", directory -> {
            Path input = Files.writeString(directory.resolve("input.lines"), "bad\n");
            return failing(
                    input,
                    directory.resolve("output.lines"),
                    "Cannot read the input " + input + ": A segment has no '=' separator: bad"
            );
        }));
        cases.add(new CheckExceptionParameters("unrecoverable_output", directory -> {
            Path input = Files.writeString(directory.resolve("input.lines"), "=a\n");
            Path output = Files.writeString(directory.resolve("output.lines"), "bad\n");
            return new FailingFiles(
                    input,
                    output,
                    new LineFormat(true),
                    InvalidTrainingDataException.class,
                    "Cannot append to 'output.lines': A segment has no '=' separator: bad"
            );
        }));
        cases.add(new CheckExceptionParameters("malformed_output", directory -> {
            Path input = Files.writeString(directory.resolve("input.lines"), "=a\n");
            Path output = Files.writeString(directory.resolve("output.lines"), "bad\n");
            return new FailingFiles(
                    input,
                    output,
                    new LineFormat(false),
                    SessionFileException.class,
                    "Cannot read the output " + output + ": A segment has no '=' separator: bad"
            );
        }));
        cases.add(new CheckExceptionParameters("too_many_entries", directory -> {
            Path input = Files.writeString(directory.resolve("input.lines"), "=a\n=b\n");
            Path output = Files.writeString(directory.resolve("output.lines"), "=a\n=b\n=c\n");
            return failing(
                    input,
                    output,
                    "The output " + output + " holds 3 entries, more than the 2 in the input " + input + "."
            );
        }));
        cases.add(new CheckExceptionParameters("unwritable_output", directory -> {
            Path input = Files.writeString(directory.resolve("input.lines"), "=a\n=b\n");
            Path output = Files.writeString(directory.resolve("output.lines"), "=a\n");
            makeReadOnly(output);
            return failing(input, output, "The output " + output + " cannot be written.");
        }));
        return cases.build();
    }

    @MethodSource
    @ParameterizedTest
    void check__exception(CheckExceptionParameters parameters, @TempDir Path directory) throws IOException {
        // ARRANGE //
        FailingFiles failing = parameters.arrangement().arrange(directory);
        SessionFiles<String> files = new SessionFiles<>(
                failing.input(),
                new LineTrainingData(),
                failing.output(),
                failing.outputFormat()
        );

        // ACT //
        Exception exception = assertThrows(failing.expectedClass(), files::check);

        // ASSERT //
        assertEquals(failing.expectedMessage(), exception.getMessage());
    }

    @Test
    void check__malformedInputLeavesOutputUnrecovered(@TempDir Path directory) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = lineFiles(directory, "bad\n", "=a\nNN=b");

        // ACT //
        assertThrows(SessionFileException.class, files::check);

        // ASSERT //
        assertEquals("=a\nNN=b", Files.readString(directory.resolve("output.lines")));
    }

    @Test
    void check__recoversOutputBeforeCounting(@TempDir Path directory) throws IOException {
        // ARRANGE //
        // The last line is cut short and still parses, so counting it first would count two entries.
        SessionFiles<String> files = lineFiles(directory, "=a\n=b\n", "NN=a\nNN=b");

        // ACT //
        SessionFiles.Counts actual = files.check();

        // ASSERT //
        // The cut off entry is tagged, and only the complete one sets a bit.
        assertEquals(counts(1, 2, 0), actual);
        assertEquals("NN=a\n", Files.readString(directory.resolve("output.lines")));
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
        SessionFileException exception = assertThrows(SessionFileException.class, files::check);

        // ASSERT //
        assertEquals("The input " + file + " and the output " + file + " are the same file.", exception.getMessage());
        assertEquals(cutOff, Files.readString(file));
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

    private static SessionFiles.Counts counts(int settled, int total, int... taggedPositions) {
        BitSet tagged = new BitSet();
        for (int position : taggedPositions) {
            tagged.set(position);
        }
        return new SessionFiles.Counts(settled, tagged, total);
    }

    private static FailingFiles failing(Path input, Path output, String expectedMessage) {
        return new FailingFiles(input, output, new LineFormat(true), SessionFileException.class, expectedMessage);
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

    /** Takes away write permission, and skips the test where that has no effect. */
    private static void makeReadOnly(Path file) {
        assumeTrue(file.toFile().setWritable(false) && !Files.isWritable(file), "permissions are not enforced");
    }

    /** Takes away read permission, and skips the test where that has no effect. */
    private static void makeUnreadable(Path file) {
        assumeTrue(file.toFile().setReadable(false) && !Files.isReadable(file), "permissions are not enforced");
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

    record OpenWriterInvalidProvenanceParameters(String name, String body) {}

    static Stream<OpenWriterInvalidProvenanceParameters> openWriter__invalidProvenanceCreatesNoOutput() {
        String header = "<crf:Provenance><crf:Notes>n</crf:Notes></crf:Provenance>";
        String sequence = "<crf:Sequence><NN>a</NN></crf:Sequence>";
        return Stream.of(
                new OpenWriterInvalidProvenanceParameters(
                        "malformed",
                        "<crf:Provenance><crf:Source/></crf:Provenance>" + sequence
                ),
                new OpenWriterInvalidProvenanceParameters("misplaced", sequence + header),
                new OpenWriterInvalidProvenanceParameters("repeated", header + header + sequence)
        );
    }

    @MethodSource
    @ParameterizedTest
    void openWriter__invalidProvenanceCreatesNoOutput(
            OpenWriterInvalidProvenanceParameters parameters,
            @TempDir Path directory
    ) throws IOException {
        // ARRANGE //
        Path input = Files.writeString(
                directory.resolve("input.xml"),
                "<crf:Collection xmlns:crf=\"https://coordinatekit.org/schema/crf/training-data\">" + parameters.body()
                        + "</crf:Collection>\n"
        );
        Path output = directory.resolve("output.xml");
        SessionFiles<String> files = new SessionFiles<>(input, XML, output, XML);

        // ACT //
        assertThrows(InvalidTrainingDataException.class, files::openWriter);

        // ASSERT //
        assertFalse(Files.exists(output));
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
