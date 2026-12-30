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
package org.coordinatekit.crf.core.io;

import org.coordinatekit.crf.core.StringTagProvider;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.DOCTYPE_DOCUMENT;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.NON_COLLECTION_ROOT;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.brownFox;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.describe;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;
import static org.junit.jupiter.api.Assertions.*;

class XmlTrainingDataRecoveryTest {
    private static final XmlTrainingData<String> DATA = new XmlTrainingData<>(new StringTagProvider("0"));

    @TempDir
    Path temporaryDirectory;

    record CutAtEveryOffsetParameters(
            String name,
            XmlTrainingData<String> data,
            @Nullable Provenance provenance,
            List<TrainingEntry<String>> entries
    ) {
        // The default would put every entry, control characters included, into the test's name.
        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<CutAtEveryOffsetParameters> appendingWriter__cutAtEveryOffset() {
        List<TrainingEntry<String>> entries = List.of(
                untagged("123 Main St <N/A> & co"),
                tagged(
                        TrainingSequence.ofSegments(
                                List.of(
                                        token("Noun", "Caf\u00E9"),
                                        excluded("\r\n"),
                                        token("Noun", "a\rb"),
                                        excluded(" "),
                                        token("Adjective", "\uD83D\uDE00<&>")
                                )
                        )
                ),
                untagged("Z\u00FCrich \r"),
                tagged(brownFox())
        );
        Provenance provenance = Provenance.builder()
                .addSource(
                        ProvenanceSource.builder("Stra\u00DFen <portal>").retrieved(LocalDate.of(2026, 11, 2)).build()
                )
                .notes("Tagged by hand \u2713")
                .build();
        XmlTrainingData<String> customData = new XmlTrainingData<>(
                new StringTagProvider("0"),
                XmlTrainingDataConfiguration.builder()
                        .rootElementName("TrainingData")
                        .targetNamespace("https://example.org/tags")
                        .build()
        );
        return Stream.of(
                new CutAtEveryOffsetParameters("mixed_entries", DATA, null, entries),
                new CutAtEveryOffsetParameters("provenance_header", DATA, provenance, entries),
                new CutAtEveryOffsetParameters("custom_root_and_target_namespace", customData, null, entries)
        );
    }

    @MethodSource
    @ParameterizedTest
    void appendingWriter__cutAtEveryOffset(CutAtEveryOffsetParameters parameters) throws IOException {
        byte[] full = cleanDocument(parameters.data(), parameters.provenance(), parameters.entries());
        Path file = temporaryDirectory.resolve("training.xml");
        for (int offset = 0; offset <= full.length; offset++) {
            // ARRANGE //
            byte[] cut = Arrays.copyOf(full, offset);
            Files.write(file, cut);

            if (isRejectedCut(parameters, full, offset)) {
                // ACT & ASSERT //
                assertThrows(
                        InvalidTrainingDataException.class,
                        () -> parameters.data().appendingWriter(file).close(),
                        "Cut at offset " + offset
                );
                assertArrayEquals(cut, Files.readAllBytes(file), "Cut at offset " + offset);
                continue;
            }

            // ACT //
            try (var writer = parameters.data().appendingWriter(file)) {
                writer.write(untagged("appended"));
            }

            // ASSERT //
            List<TrainingEntry<String>> expected = new ArrayList<>(
                    parameters.entries().subList(0, wholeEntryCount(parameters, offset))
            );
            expected.add(untagged("appended"));
            try (var entries = parameters.data().readEntries(file)) {
                assertEquals(describe(expected.stream()), describe(entries), "Cut at offset " + offset);
            }
        }
    }

    private static byte[] cleanDocument(
            XmlTrainingData<String> data,
            @Nullable Provenance provenance,
            List<TrainingEntry<String>> entries
    ) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (var writer = provenance == null ? data.writer(output) : data.writer(output, provenance)) {
            for (var entry : entries) {
                writer.write(entry);
            }
        }
        return output.toByteArray();
    }

    /**
     * Whether a cut lands in the root's opening tag, or where a header would be lost.
     */
    private static boolean isRejectedCut(CutAtEveryOffsetParameters parameters, byte[] full, int offset) {
        if (offset == 0) {
            return false;
        }
        // Decoding one byte to one character keeps every index a byte offset.
        String document = new String(full, StandardCharsets.ISO_8859_1);
        int rootEnd = document.indexOf('>', document.indexOf("?>") + 2) + 1;
        int firstElement = document.indexOf("<crf:", rootEnd);
        // Without a header, "<crf:" could still be the start of one.
        int lastPossibleHeaderOffset = parameters.provenance() == null ? firstElement + "<crf:".length()
                : document.indexOf("</crf:Provenance>") + "</crf:Provenance>".length() - 1;
        return offset < rootEnd || (offset > firstElement && offset <= lastPossibleHeaderOffset);
    }

    @Test
    void lengthLimitedInputStream__closeClosesInput() throws IOException {
        // ARRANGE //
        AtomicBoolean closed = new AtomicBoolean();
        InputStream input = new ByteArrayInputStream(new byte[0]) {
            @Override
            public void close() {
                closed.set(true);
            }
        };

        // ACT //
        new XmlRecovery.LengthLimitedInputStream(input, 0).close();

        // ASSERT //
        assertTrue(closed.get());
    }

    @Test
    void lengthLimitedInputStream__doesNotSupportMark() throws IOException {
        // ARRANGE //
        InputStream input = new ByteArrayInputStream("abcdef".getBytes(StandardCharsets.UTF_8));

        // ACT & ASSERT //
        try (InputStream limited = new XmlRecovery.LengthLimitedInputStream(input, 3)) {
            assertFalse(limited.markSupported());
        }
    }

    @Test
    void lengthLimitedInputStream__skipStopsAtLimit() throws IOException {
        // ARRANGE //
        InputStream input = new ByteArrayInputStream("abcdef".getBytes(StandardCharsets.UTF_8));

        try (InputStream limited = new XmlRecovery.LengthLimitedInputStream(input, 3)) {
            // ACT //
            long skipped = limited.skip(10);

            // ASSERT //
            assertEquals(3, skipped);
            assertEquals(-1, limited.read());
        }
    }

    record RecoverContentParameters(String name, String existingContent, String expectedContent) {
        // The default would put the whole content, NUL bytes included, into the test's name.
        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<RecoverContentParameters> recover__content() {
        String open = """
                <?xml version="1.0" encoding="UTF-8"?>
                <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                """;
        String close = "</crf:Collection>\n";
        String entry = "    <crf:Sequence><Noun>Fox</Noun></crf:Sequence>\n";
        String handFormatted = """
                <?xml version="1.0"?>
                <!-- Tagged by hand. -->
                <crf:Collection
                        xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                \t<!-- first batch -->
                \t<crf:Sequence>
                \t\t<Noun>Fox</Noun>
                \t</crf:Sequence>

                \t<crf:SkippedSequence/>
                </crf:Collection>""";
        // Longer than a chunk on both sides of the cut.
        String manyEntries = open + entry.repeat(400);
        return Stream.of(
                new RecoverContentParameters("complete_hand_formatted_file", handFormatted, handFormatted),
                new RecoverContentParameters(
                        "nul_bytes_after_whole_entry",
                        open + entry + "\0".repeat(16),
                        open + entry + close
                ),
                new RecoverContentParameters("nul_bytes_after_root_tag", open + "\0".repeat(16), open + close),
                new RecoverContentParameters(
                        "nul_bytes_after_partly_written_first_entry",
                        open + "    <crf:Se" + "\0".repeat(16),
                        open + close
                ),
                new RecoverContentParameters(
                        "longer_than_one_chunk",
                        manyEntries + "    <crf:Sequence><Noun>" + "x".repeat(10_000),
                        manyEntries + close
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void recover__content(RecoverContentParameters parameters) throws IOException {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.xml");
        Files.writeString(file, parameters.existingContent());

        // ACT //
        DATA.recover(file);

        // ASSERT //
        assertEquals(parameters.expectedContent(), Files.readString(file));
    }

    @MethodSource("appendingWriter__cutAtEveryOffset")
    @ParameterizedTest
    void recover__cutAtEveryOffset(CutAtEveryOffsetParameters parameters) throws IOException {
        byte[] full = cleanDocument(parameters.data(), parameters.provenance(), parameters.entries());
        Path file = temporaryDirectory.resolve("training.xml");
        for (int offset = 0; offset <= full.length; offset++) {
            // ARRANGE //
            byte[] cut = Arrays.copyOf(full, offset);
            Files.write(file, cut);

            if (isRejectedCut(parameters, full, offset)) {
                // ACT & ASSERT //
                assertThrows(
                        InvalidTrainingDataException.class,
                        () -> parameters.data().recover(file),
                        "Cut at offset " + offset
                );
                assertArrayEquals(cut, Files.readAllBytes(file), "Cut at offset " + offset);
                continue;
            }

            // ACT //
            parameters.data().recover(file);

            // ASSERT //
            // An empty file stays empty, and a file that lacks only its final newline is complete.
            byte[] expected = cut;
            if (offset > 0 && offset < full.length - 1) {
                String document = new String(full, StandardCharsets.ISO_8859_1);
                // A cut before the header starts leaves a file that never had one.
                Provenance provenance = offset > document.indexOf("<crf:Provenance") ? parameters.provenance() : null;
                expected = cleanDocument(
                        parameters.data(),
                        provenance,
                        parameters.entries().subList(0, wholeEntryCount(parameters, offset))
                );
            }
            assertArrayEquals(expected, Files.readAllBytes(file), "Cut at offset " + offset);
        }
    }

    record RecoverExceptionParameters(String name, String existingContent, String expectedMessage) {}

    static Stream<RecoverExceptionParameters> recover__exception() {
        String open = """
                <?xml version="1.0" encoding="UTF-8"?>
                <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                """;
        return Stream.of(
                new RecoverExceptionParameters("damage_before_last_entry", open + """
                            <crf:Sequence><Noun>Fox</Nounn></crf:Sequence>
                            <crf:Sequence><Noun>Dog</Noun></crf:Sequence>
                        """, "malformed XML on line 3."),
                new RecoverExceptionParameters("junk_after_root_close_tag", open + """
                            <crf:Sequence><Noun>Fox</Noun></crf:Sequence>
                        </crf:Collection>
                        junk""", "malformed XML on line 5."),
                new RecoverExceptionParameters("damaged_entry_before_self_closing_entry", open + """
                            <crf:Sequence><Noun>Fox</Noun></crf:Sequence>
                            <crf:Sequence><Noun>Dog</Nounn>
                            <crf:SkippedSequence/>
                        """, "malformed XML on line 4."),
                new RecoverExceptionParameters("whole_self_closing_entry_before_cut", open + """
                        <crf:Sequence><Noun>Fox</Noun></crf:Sequence>
                        <crf:SkippedSequence/>
                        <crf:Sequence><Noun>Do""", "malformed XML on line 5."),
                new RecoverExceptionParameters("whole_self_closing_entry_without_root_close_tag", open + """
                            <crf:Sequence><Noun>Fox</Noun></crf:Sequence>
                            <crf:SkippedSequence/>
                        """, "malformed XML on line 5."),
                new RecoverExceptionParameters("cut_header_after_comment", open + """
                        <!-- by hand -->
                        <crf:Provenance>
                            <crf:Notes>Tag""", "malformed XML on line 5."),
                new RecoverExceptionParameters("cut_header_under_another_prefix", open + """
                        <c:Provenance xmlns:c="https://coordinatekit.org/schema/crf/training-data">
                            <c:Notes>Tag""", "malformed XML on line 4."),
                new RecoverExceptionParameters(
                        "element_that_only_begins_like_an_entry",
                        open + "    <crf:Source><crf:Na",
                        "malformed XML on line 3."
                ),
                new RecoverExceptionParameters("hand_written_root_without_whole_entry", """
                        <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                            <crf:Sequence><Noun>Fo""", "malformed XML on line 2."),
                new RecoverExceptionParameters(
                        "wrong_root",
                        NON_COLLECTION_ROOT,
                        "expected root <crf:Collection> in namespace "
                                + "'https://coordinatekit.org/schema/crf/training-data' but found "
                                + "<{https://coordinatekit.org/schema/crf/training-data}TrainingData>."
                ),
                new RecoverExceptionParameters("doctype", DOCTYPE_DOCUMENT, "DOCTYPE declarations are not allowed.")
        );
    }

    @MethodSource
    @ParameterizedTest
    void recover__exception(RecoverExceptionParameters parameters) throws IOException {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.xml");
        Files.writeString(file, parameters.existingContent());

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> DATA.recover(file)
        );

        // ASSERT //
        assertEquals("Cannot append to '" + file + "': " + parameters.expectedMessage(), exception.getMessage());
        assertEquals(parameters.existingContent(), Files.readString(file), "File should be unchanged after rejection");
    }

    @Test
    void recover__missingFileIsNotCreated() throws IOException {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.xml");

        // ACT //
        DATA.recover(file);

        // ASSERT //
        assertFalse(Files.exists(file));
    }

    @Test
    void recover__readFailurePropagates() {
        // ACT & ASSERT //
        assertThrows(IOException.class, () -> DATA.recover(temporaryDirectory));
    }

    /**
     * The number of entries whose end tag is within the first {@code offset} bytes of the document.
     */
    private static int wholeEntryCount(CutAtEveryOffsetParameters parameters, int offset) throws IOException {
        int count = 0;
        while (count < parameters.entries().size()) {
            List<TrainingEntry<String>> next = parameters.entries().subList(0, count + 1);
            byte[] document = cleanDocument(parameters.data(), parameters.provenance(), next);
            String text = new String(document, StandardCharsets.ISO_8859_1);
            // The last line is the root close tag, and the newline before it ends the last entry.
            if (offset < text.lastIndexOf("\n</crf:")) {
                break;
            }
            count++;
        }
        return count;
    }
}
