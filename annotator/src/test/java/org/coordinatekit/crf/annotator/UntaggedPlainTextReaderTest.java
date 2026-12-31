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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

class UntaggedPlainTextReaderTest {
    private static List<TrainingEntry<String>> read(byte[] content) {
        try (Stream<TrainingEntry<String>> entries = new UntaggedPlainTextReader<String>()
                .readEntries(new ByteArrayInputStream(content))) {
            return entries.toList();
        }
    }

    record ReadEntriesParameters(String name, String text, List<String> expectedSurfaces) {}

    static Stream<ReadEntriesParameters> readEntries() {
        return Stream.of(
                new ReadEntriesParameters("empty_input", "", List.of()),
                new ReadEntriesParameters("line_feed_ends", "a\nb\n", List.of("a", "b")),
                new ReadEntriesParameters("carriage_return_line_feed_ends", "a\r\nb\r\n", List.of("a", "b")),
                new ReadEntriesParameters("carriage_return_ends", "a\rb\r", List.of("a", "b")),
                new ReadEntriesParameters("no_final_line_break", "a\nb", List.of("a", "b")),
                new ReadEntriesParameters("empty_and_whitespace_only_lines", "\n \na\n\t \n\nb\n\n", List.of("a", "b")),
                new ReadEntriesParameters("spaces_kept_at_both_ends", "  a  b \t\n", List.of("  a  b \t")),
                new ReadEntriesParameters("repeated_lines", "a\na\n", List.of("a", "a")),
                new ReadEntriesParameters("non_ascii_text", "Žižkova 5\n東京\n😀\n", List.of("Žižkova 5", "東京", "😀")),
                new ReadEntriesParameters(
                        "byte_order_mark_before_text",
                        "\uFEFF123 Main\nb\n",
                        List.of("123 Main", "b")
                ),
                new ReadEntriesParameters("byte_order_mark_on_blank_first_line", "\uFEFF\na\n", List.of("a")),
                new ReadEntriesParameters("byte_order_mark_later_kept", "a\n\uFEFFb\n", List.of("a", "\uFEFFb"))
        );
    }

    @MethodSource
    @ParameterizedTest
    void readEntries(ReadEntriesParameters parameters) {
        // ACT //
        List<TrainingEntry<String>> entries = read(parameters.text().getBytes(StandardCharsets.UTF_8));

        // ASSERT //
        assertEquals(parameters.expectedSurfaces(), entries.stream().map(TrainingEntry::surface).toList());
        assertTrue(entries.stream().allMatch(entry -> entry.sequence().isEmpty()), "every entry is untagged");
    }

    @Test
    void readEntries__failedReadIsUnchecked() {
        // ARRANGE //
        IOException failure = new IOException("disk is gone");
        InputStream input = new InputStream() {
            @Override
            public int read() throws IOException {
                throw failure;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                throw failure;
            }
        };

        // ACT //
        UncheckedIOException exception = assertThrows(
                UncheckedIOException.class,
                () -> new UntaggedPlainTextReader<String>().readEntries(input)
        );

        // ASSERT //
        assertSame(failure, exception.getCause());
    }

    @Test
    void readEntries__laterFailedReadIsUnchecked() {
        // ARRANGE //
        IOException failure = new IOException("disk is gone");
        InputStream input = new InputStream() {
            private final InputStream start = new ByteArrayInputStream("a\n".getBytes(StandardCharsets.UTF_8));

            @Override
            public int read() throws IOException {
                int next = start.read();
                if (next < 0) {
                    throw failure;
                }
                return next;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                int count = start.read(buffer, offset, length);
                if (count < 0) {
                    throw failure;
                }
                return count;
            }
        };
        Stream<TrainingEntry<String>> entries = new UntaggedPlainTextReader<String>().readEntries(input);

        // ACT //
        UncheckedIOException exception = assertThrows(UncheckedIOException.class, entries::toList);

        // ASSERT //
        assertSame(failure, exception.getCause());
    }

    /** The content is one byte for each character, so that any byte can be written. */
    record NotUtf8Parameters(String name, String content) {}

    static Stream<NotUtf8Parameters> readEntries__notUtf8() {
        return Stream.of(
                new NotUtf8Parameters("malformed_byte_on_the_first_line", "a\u00FF\n"),
                // Far enough that the decoder reaches the byte only while the stream is being consumed.
                new NotUtf8Parameters("malformed_byte_past_the_buffer", "a line of text\n".repeat(2_000) + "\u00FF"),
                // The first two of the three bytes of a character.
                new NotUtf8Parameters("character_cut_off_at_the_end", "a\n\u00E6\u009D")
        );
    }

    @MethodSource
    @ParameterizedTest
    void readEntries__notUtf8(NotUtf8Parameters parameters) {
        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> read(parameters.content().getBytes(StandardCharsets.ISO_8859_1))
        );

        // ASSERT //
        assertEquals("The text is not valid UTF-8.", exception.getMessage());
        assertInstanceOf(CharacterCodingException.class, exception.getCause());
    }

    @Test
    void readSequences__leavesOutEveryLine() throws IOException {
        // ARRANGE //
        InputStream input = new ByteArrayInputStream("a\nb\n".getBytes(StandardCharsets.UTF_8));

        // ACT //
        List<TrainingSequence<String>> actual;
        try (Stream<TrainingSequence<String>> sequences = new UntaggedPlainTextReader<String>().readSequences(input)) {
            actual = sequences.toList();
        }

        // ASSERT //
        assertEquals(List.of(), actual);
    }
}
