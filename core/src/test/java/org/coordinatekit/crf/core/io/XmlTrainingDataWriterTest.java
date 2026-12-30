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
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.preprocessing.TrainingSegment;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.ThrowingConsumer;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.DOCTYPE_DOCUMENT;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.NON_COLLECTION_ROOT;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.assertBrownFox;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.assertContainsBrownFoxThenLazyDog;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.assertLazySleepingDog;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.brownFox;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.describe;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.lazySleepingDog;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;
import static org.junit.jupiter.api.Assertions.*;

class XmlTrainingDataWriterTest {
    private record NullEncodingTagProvider(String nullTag) implements TagProvider<String> {
        @Override
        public String decode(@Nullable String tag) {
            return tag == null ? "0" : tag;
        }

        @Override
        public @Nullable String encode(String rawTag) {
            return nullTag.equals(rawTag) ? null : rawTag;
        }

        @Override
        public String startingTag() {
            return "0";
        }

        @Override
        public SortedSet<String> tags() {
            return new TreeSet<>(Set.of("0", "Adjective", "Noun"));
        }
    }

    private static final XmlTrainingData<String> DATA = new XmlTrainingData<>(new StringTagProvider("0"));

    private static final String MALFORMED_XML = "<crf:Collection xmlns:crf=\"unclosed";

    // language=XML
    private static final String VALID_EMPTY_COLLECTION = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
            </crf:Collection>
            """;

    // language=XML
    private static final String WRONG_NAMESPACE_ROOT = """
            <Collection xmlns="https://example.org/other">
            </Collection>
            """;

    @TempDir
    Path temporaryDirectory;

    record AfterCloseExceptionParameters(
            String name,
            ThrowingConsumer<TrainingEntryWriter<String>> action,
            String expectedMessage
    ) {}

    static Stream<AfterCloseExceptionParameters> afterClose__exception() {
        return Stream.of(
                new AfterCloseExceptionParameters("flush", TrainingEntryWriter::flush, "Cannot flush after close."),
                new AfterCloseExceptionParameters(
                        "write",
                        writer -> writer.write(tagged(brownFox())),
                        "Cannot write after close."
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void afterClose__exception(AfterCloseExceptionParameters parameters) throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        TrainingEntryWriter<String> writer = DATA.writer(output);
        writer.close();

        // ACT //
        IOException exception = assertThrows(IOException.class, () -> parameters.action().accept(writer));

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    @Test
    void appendingWriter__customRootElementName() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> customData = withRoot("TrainingData");
        Path file = temporaryDirectory.resolve("training.xml");

        // ACT //
        try (var writer = customData.appendingWriter(file)) {
            writer.write(tagged(brownFox()));
        }
        try (var writer = customData.appendingWriter(file)) {
            writer.write(tagged(lazySleepingDog()));
        }

        // ASSERT //
        String emitted = Files.readString(file);
        assertTrue(
                emitted.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<crf:TrainingData"),
                "File should begin with XML prolog and configured root open tag: " + emitted
        );
        assertTrue(
                emitted.endsWith("</crf:TrainingData>\n"),
                "File should end with configured root close tag: " + emitted
        );
        assertContainsBrownFoxThenLazyDog(file, customData);
    }

    @Test
    void appendingWriter__declaresTargetNamespaceAsDefault() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = new XmlTrainingData<>(
                new StringTagProvider("0"),
                XmlTrainingDataConfiguration.builder().targetNamespace("https://example.org/tags").build()
        );
        Path file = temporaryDirectory.resolve("training.xml");

        // ACT //
        try (var writer = data.appendingWriter(file)) {
            writer.write(tagged(brownFox()));
        }

        // ASSERT //
        assertTrue(
                Files.readString(file).contains("xmlns=\"https://example.org/tags\""),
                "Configured appending writer should declare the target namespace as the default"
        );
    }

    record AppendingWriterExceptionParameters(String name, String existingContent, String expectedMessageSubstring) {}

    static Stream<AppendingWriterExceptionParameters> appendingWriter__exception() {
        return Stream.of(
                new AppendingWriterExceptionParameters("doctype", DOCTYPE_DOCUMENT, "DOCTYPE"),
                new AppendingWriterExceptionParameters("malformedXml", MALFORMED_XML, "malformed XML"),
                new AppendingWriterExceptionParameters("wrongRootLocalName", NON_COLLECTION_ROOT, "expected root"),
                new AppendingWriterExceptionParameters("wrongNamespace", WRONG_NAMESPACE_ROOT, "expected root"),
                new AppendingWriterExceptionParameters("defaultNamespaceRoot", """
                        <Collection xmlns="https://coordinatekit.org/schema/crf/training-data">
                        </Collection>
                        """, "expected it to end with </crf:Collection>"),
                new AppendingWriterExceptionParameters("selfClosingRoot", """
                        <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data"/>
                        """, "expected it to end with </crf:Collection>"),
                new AppendingWriterExceptionParameters(
                        "commentAfterRootCloseTag",
                        VALID_EMPTY_COLLECTION + "<!-- reviewed by Ann -->\n",
                        "expected it to end with </crf:Collection>"
                ),
                new AppendingWriterExceptionParameters(
                        "closeTagInCommentAfterRootCloseTag",
                        VALID_EMPTY_COLLECTION + "<!-- ends with </crf:Collection> -->\n",
                        "expected it to end with </crf:Collection>"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void appendingWriter__exception(AppendingWriterExceptionParameters parameters) throws IOException {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.xml");
        Files.writeString(file, parameters.existingContent());
        String originalContent = Files.readString(file);

        // ACT //
        InvalidTrainingDataException exception = assertThrows(InvalidTrainingDataException.class, () -> {
            try (var writer = DATA.appendingWriter(file)) {
                assertNotNull(writer);
                fail();
            }
        });

        // ASSERT //
        String message = exception.getMessage();
        assertNotNull(message);
        assertTrue(
                message.contains(parameters.expectedMessageSubstring()),
                "Expected message to contain '" + parameters.expectedMessageSubstring() + "' but was: " + message
        );
        assertEquals(originalContent, Files.readString(file), "File should be unchanged after rejection");

        // ACT (recovery) //
        Files.writeString(file, VALID_EMPTY_COLLECTION);
        try (var writer = DATA.appendingWriter(file)) {
            writer.write(tagged(brownFox()));
        }

        // ASSERT (recovery) //
        try (var sequences = DATA.readSequences(file)) {
            List<TrainingSequence<String>> actual = sequences.toList();
            assertEquals(1, actual.size());
            assertBrownFox(actual.getFirst());
        }
    }

    record AppendHappyPathParameters(String name, ThrowingConsumer<Path> seed) {}

    static Stream<AppendHappyPathParameters> appendingWriter__happyPath() {
        return Stream.of(new AppendHappyPathParameters("cleanCloseTag", file -> {
            try (var writer = DATA.appendingWriter(file)) {
                writer.write(tagged(brownFox()));
            }
        }), new AppendHappyPathParameters("chunkBoundaryStraddle", file -> {
            try (var writer = DATA.appendingWriter(file)) {
                writer.write(tagged(brownFox()));
            }
            // Place the chunk boundary mid-needle so the test would fail if the chunk-overlap
            // mechanism in findLastOffset were dropped. The close tag occupies the 18
            // bytes ending at fileSize - 1 (the trailing newline). Padding by 8182 spaces makes
            // the first chunk start at oldSize - 10, splitting the close tag in half.
            Files.writeString(file, Files.readString(file) + " ".repeat(8182));
        }), new AppendHappyPathParameters("multiChunkSearch", file -> {
            try (var writer = DATA.appendingWriter(file)) {
                writer.write(tagged(brownFox()));
            }
            Files.writeString(file, Files.readString(file) + " ".repeat(8300));
        }), new AppendHappyPathParameters("trailingWhitespace", file -> {
            try (var writer = DATA.appendingWriter(file)) {
                writer.write(tagged(brownFox()));
            }
            Files.writeString(file, Files.readString(file) + "\n   \n  ");
        }), new AppendHappyPathParameters("missingCloseTag", file -> Files.writeString(file, """
                <?xml version="1.0" encoding="UTF-8"?>
                <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                    <crf:Sequence><Adjective>Brown</Adjective><Noun>Fox</Noun></crf:Sequence>
                """)), new AppendHappyPathParameters("noXmlDeclaration", file -> Files.writeString(file, """
                <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                    <crf:Sequence><Adjective>Brown</Adjective><Noun>Fox</Noun></crf:Sequence>
                </crf:Collection>
                """)), new AppendHappyPathParameters("lowerCaseEncodingName", file -> Files.writeString(file, """
                <?xml version="1.0" encoding="utf-8"?>
                <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                    <crf:Sequence><Adjective>Brown</Adjective><Noun>Fox</Noun></crf:Sequence>
                </crf:Collection>
                """)));
    }

    @MethodSource
    @ParameterizedTest
    void appendingWriter__happyPath(AppendHappyPathParameters parameters) throws Throwable {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.xml");
        parameters.seed().accept(file);

        // ACT //
        try (var writer = DATA.appendingWriter(file)) {
            writer.write(tagged(lazySleepingDog()));
        }

        // ASSERT //
        assertContainsBrownFoxThenLazyDog(file, DATA);
    }

    @Test
    void appendingWriter__noWrites() throws IOException {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.xml");

        // ACT //
        try (var writer = DATA.appendingWriter(file)) {
            assertNotNull(writer);
        }

        // ASSERT //
        String emitted = Files.readString(file);
        assertTrue(emitted.contains("<crf:Collection"), "File should contain root open tag: " + emitted);
        assertTrue(emitted.contains("</crf:Collection>"), "File should contain root close tag: " + emitted);
        try (var sequences = DATA.readSequences(file)) {
            assertTrue(sequences.findAny().isEmpty());
        }
    }

    record OtherEncodingParameters(String name, String prolog, Charset charset, String expectedEncoding) {}

    static Stream<OtherEncodingParameters> appendingWriter__otherEncoding() {
        return Stream.of(
                new OtherEncodingParameters(
                        "latin_1",
                        "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n",
                        StandardCharsets.ISO_8859_1,
                        "ISO-8859-1"
                ),
                new OtherEncodingParameters(
                        "ascii",
                        "<?xml version=\"1.0\" encoding=\"US-ASCII\"?>\n",
                        StandardCharsets.US_ASCII,
                        "US-ASCII"
                ),
                new OtherEncodingParameters(
                        "declared_utf_16",
                        "<?xml version=\"1.0\" encoding=\"UTF-16\"?>\n",
                        StandardCharsets.UTF_16,
                        "UTF-16"
                ),
                new OtherEncodingParameters(
                        "byte_order_mark_without_declaration",
                        "\uFEFF",
                        StandardCharsets.UTF_16LE,
                        "UTF-16LE"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void appendingWriter__otherEncoding(OtherEncodingParameters parameters) throws IOException {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.xml");
        String document = parameters.prolog() + """
                <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                </crf:Collection>
                """;
        Files.writeString(file, document, parameters.charset());
        byte[] original = Files.readAllBytes(file);

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> DATA.appendingWriter(file).close()
        );

        // ASSERT //
        assertEquals(
                "Cannot append to '" + file + "': it is encoded in " + parameters.expectedEncoding()
                        + ", and entries are written in UTF-8.",
                exception.getMessage()
        );
        assertArrayEquals(original, Files.readAllBytes(file), "File should be unchanged after rejection");
    }

    @Test
    void appendingWriter__readFailurePropagates() {
        // A directory opens as a stream and then fails on the first read, which must not be reported
        // as malformed XML.
        // ACT & ASSERT //
        assertThrows(IOException.class, () -> DATA.appendingWriter(temporaryDirectory).close());
    }

    @Test
    void appendingWriter__refusedSequenceLeavesFileUnchanged() throws IOException {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.xml");
        try (var writer = DATA.appendingWriter(file)) {
            writer.write(tagged(brownFox()));
        }
        byte[] original = Files.readAllBytes(file);

        // ACT //
        try (var writer = DATA.appendingWriter(file)) {
            assertThrows(InvalidTrainingDataException.class, () -> writer.write(tagged(formFeedSequence())));
        }

        // ASSERT //
        assertArrayEquals(original, Files.readAllBytes(file));
    }

    @Test
    void appendingWriter__refusedSkippedSequenceLeavesFileUnchanged() throws IOException {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.xml");
        try (var writer = DATA.appendingWriter(file)) {
            writer.write(tagged(brownFox()));
        }
        byte[] original = Files.readAllBytes(file);

        // ACT //
        try (var writer = DATA.appendingWriter(file)) {
            assertThrows(InvalidTrainingDataException.class, () -> writer.write(untagged("a\fb")));
        }

        // ASSERT //
        assertArrayEquals(original, Files.readAllBytes(file));
    }

    @ParameterizedTest(name = "preCreate={0}")
    @ValueSource(booleans = {true, false})
    void appendingWriter__singleSession__freshFile(boolean preCreate) throws IOException {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.xml");
        if (preCreate) {
            Files.createFile(file);
        }

        // ACT //
        try (var writer = DATA.appendingWriter(file)) {
            writer.write(tagged(brownFox()));
            writer.write(tagged(lazySleepingDog()));
        }

        // ASSERT //
        assertContainsBrownFoxThenLazyDog(file, DATA);
    }

    @Test
    void appendingWriter__writesAfterRefusal() throws IOException {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.xml");

        // ACT //
        try (var writer = DATA.appendingWriter(file)) {
            writer.write(tagged(brownFox()));
            assertThrows(InvalidTrainingDataException.class, () -> writer.write(tagged(formFeedSequence())));
            writer.write(tagged(lazySleepingDog()));
        }

        // ASSERT //
        assertContainsBrownFoxThenLazyDog(file, DATA);
    }

    private static void assertSameText(String expected, String actual) {
        // assertEquals on the whole texts would put both into the failure message.
        int index = Arrays.mismatch(expected.toCharArray(), actual.toCharArray());
        if (index >= 0) {
            assertEquals(codePointAt(expected, index), codePointAt(actual, index), "Text differs at index " + index);
        }
    }

    @Test
    void close__idempotent() throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        TrainingEntryWriter<String> writer = DATA.writer(output);
        writer.write(tagged(brownFox()));

        // ACT //
        writer.close();
        byte[] snapshot = output.toByteArray();
        assertDoesNotThrow(writer::close);

        // ASSERT //
        assertArrayEquals(snapshot, output.toByteArray());
    }

    private static String codePointAt(String text, int index) {
        return index < text.length() ? String.format("U+%04X", text.codePointAt(index)) : "end of text";
    }

    private static TrainingSequence<String> formFeedSequence() {
        return TrainingSequence.ofTokens(List.of("a\fb"), List.of("Noun"));
    }

    private static boolean isXmlCharacter(int codePoint) {
        return codePoint == 0x9 || codePoint == 0xA || codePoint == 0xD || (codePoint >= 0x20 && codePoint <= 0xD7FF)
                || (codePoint >= 0xE000 && codePoint <= 0xFFFD) || codePoint >= 0x10000;
    }

    private static List<TrainingEntry<String>> mixedEntries() {
        return List.of(
                untagged("123 Main St N/A"),
                tagged(brownFox()),
                untagged(" \r\n "),
                tagged(lazySleepingDog()),
                untagged("")
        );
    }

    private static XmlTrainingData<String> withRoot(String rootElementName) {
        return new XmlTrainingData<>(
                new StringTagProvider("0"),
                XmlTrainingDataConfiguration.builder().rootElementName(rootElementName).build()
        );
    }

    @Test
    void write__exceptionWhenTagEncodesToNull() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = new XmlTrainingData<>(new NullEncodingTagProvider("Noun"));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        TrainingEntryWriter<String> writer = data.writer(output);
        writer.flush();
        int sizeBeforeWrite = output.size();

        // ACT //
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> writer.write(tagged(brownFox()))
        );

        // ASSERT //
        assertEquals("Tag 'Noun' encodes to null and cannot be serialized.", exception.getMessage());
        writer.flush();
        assertEquals(
                sizeBeforeWrite,
                output.size(),
                "No partial <crf:Sequence> bytes should be emitted when a tag in the sequence encodes to null"
        );
        assertFalse(
                output.toString(StandardCharsets.UTF_8).contains("<crf:Sequence>"),
                "No dangling <crf:Sequence> open tag should be left in the stream"
        );
        assertDoesNotThrow(writer::close);
    }

    record WriteRefusesEmptyTokenParameters(String name, List<TrainingSegment<String>> segments, int expectedIndex) {}

    static Stream<WriteRefusesEmptyTokenParameters> write__refusesEmptyToken() {
        return Stream.of(
                new WriteRefusesEmptyTokenParameters("only_token", List.of(token("Noun", "")), 0),
                new WriteRefusesEmptyTokenParameters(
                        "later_token",
                        List.of(token("Adjective", "Brown"), excluded(" "), token("Noun", "")),
                        6
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void write__refusesEmptyToken(WriteRefusesEmptyTokenParameters parameters) throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        TrainingEntryWriter<String> writer = DATA.writer(output);
        writer.flush();
        int sizeBeforeWrite = output.size();
        TrainingSequence<String> sequence = TrainingSequence.ofSegments(parameters.segments());

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> writer.write(tagged(sequence))
        );

        // ASSERT //
        assertEquals(
                "The sequence cannot be written as XML: the token tagged 'Noun' at index " + parameters.expectedIndex()
                        + " is empty, and reading would drop it.",
                exception.getMessage()
        );
        writer.flush();
        assertEquals(sizeBeforeWrite, output.size(), "No part of a refused sequence should be written");
        writer.close();
    }

    record WriteRefusesForbiddenCharacterParameters(
            String name,
            List<TrainingSegment<String>> segments,
            String expectedCharacter,
            int expectedIndex
    ) {}

    static Stream<WriteRefusesForbiddenCharacterParameters> write__refusesForbiddenCharacter() {
        return Stream.of(
                new WriteRefusesForbiddenCharacterParameters(
                        "form_feed_in_token",
                        List.of(token("Noun", "a\fb")),
                        "U+000C",
                        1
                ),
                new WriteRefusesForbiddenCharacterParameters(
                        "form_feed_in_excluded_run",
                        List.of(excluded("\f"), token("Noun", "Fox")),
                        "U+000C",
                        0
                ),
                new WriteRefusesForbiddenCharacterParameters(
                        "form_feed_in_later_segment",
                        List.of(token("Adjective", "Brown"), excluded(" "), token("Noun", "F\fx")),
                        "U+000C",
                        7
                ),
                new WriteRefusesForbiddenCharacterParameters(
                        "null_character",
                        List.of(token("Noun", "a\0")),
                        "U+0000",
                        1
                ),
                new WriteRefusesForbiddenCharacterParameters(
                        "noncharacter",
                        List.of(token("Noun", "\uFFFE")),
                        "U+FFFE",
                        0
                ),
                new WriteRefusesForbiddenCharacterParameters(
                        "unpaired_surrogate",
                        List.of(token("Noun", "ab\uDE00")),
                        "U+DE00",
                        2
                ),
                // The joined surface holds a valid pair, but each element would hold half of it.
                new WriteRefusesForbiddenCharacterParameters(
                        "surrogate_pair_split_across_segments",
                        List.of(token("Noun", "a\uD83D"), token("Noun", "\uDE00b")),
                        "U+D83D",
                        1
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void write__refusesForbiddenCharacter(WriteRefusesForbiddenCharacterParameters parameters) throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        TrainingEntryWriter<String> writer = DATA.writer(output);
        writer.flush();
        int sizeBeforeWrite = output.size();
        TrainingSequence<String> sequence = TrainingSequence.ofSegments(parameters.segments());

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> writer.write(tagged(sequence))
        );

        // ASSERT //
        assertEquals(
                "The sequence cannot be written as XML: it contains " + parameters.expectedCharacter() + " at index "
                        + parameters.expectedIndex() + ", which XML does not allow.",
                exception.getMessage()
        );
        writer.flush();
        assertEquals(sizeBeforeWrite, output.size(), "No part of a refused sequence should be written");
        writer.close();
    }

    @Test
    void writer__customRootElementName() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> customData = withRoot("Sequences");
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        // ACT //
        try (var writer = customData.writer(output)) {
            writer.write(tagged(brownFox()));
        }

        // ASSERT //
        String emitted = output.toString(StandardCharsets.UTF_8);
        assertTrue(
                emitted.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<crf:Sequences"),
                "Output should begin with XML prolog and configured root open tag: " + emitted
        );
        assertTrue(
                emitted.endsWith("</crf:Sequences>\n"),
                "Output should end with configured root close tag: " + emitted
        );

        try (var sequences = DATA.readSequences(new ByteArrayInputStream(output.toByteArray()))) {
            List<TrainingSequence<String>> actual = sequences.toList();
            assertEquals(1, actual.size());
            assertBrownFox(actual.getFirst());
        }
    }

    @Test
    void writer__declaresTargetNamespaceAsDefault() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = new XmlTrainingData<>(
                new StringTagProvider("0"),
                XmlTrainingDataConfiguration.builder().targetNamespace("https://example.org/tags").build()
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        // ACT //
        try (var writer = data.writer(output)) {
            writer.write(tagged(brownFox()));
        }

        // ASSERT //
        String emitted = output.toString(StandardCharsets.UTF_8);
        assertTrue(
                emitted.contains("xmlns=\"https://example.org/tags\""),
                "Configured writer should declare the target namespace as the default: " + emitted
        );
    }

    record EmitParameters(String name, TrainingSequence<String> sequence, List<String> expectedFragments) {}

    static Stream<EmitParameters> writer__emitsAdjacentTagElementsForTokenOnlySequence() {
        return Stream.of(
                new EmitParameters(
                        "two_tokens",
                        brownFox(),
                        List.of("<crf:Sequence><Adjective>Brown</Adjective><Noun>Fox</Noun></crf:Sequence>")
                ),
                new EmitParameters(
                        "three_tokens_with_repeated_tag",
                        lazySleepingDog(),
                        List.of(
                                "<crf:Sequence><Adjective>Lazy</Adjective>"
                                        + "<Adjective>Sleeping</Adjective><Noun>Dog</Noun></crf:Sequence>"
                        )
                ),
                new EmitParameters(
                        "single_token",
                        TrainingSequence.ofTokens(List.of("Fox"), List.of("Noun")),
                        List.of("<crf:Sequence><Noun>Fox</Noun></crf:Sequence>")
                )
        );
    }

    static Stream<EmitParameters> writer__emitsExcludedRunsBetweenTokens() {
        return Stream.of(
                new EmitParameters(
                        "spaces_and_punctuation_between_tokens",
                        TrainingSequence.ofSegments(
                                List.of(token("Adjective", "Brown"), excluded(" "), token("Noun", "Fox"), excluded("!"))
                        ),
                        List.of(
                                "<crf:Sequence><Adjective>Brown</Adjective>"
                                        + "<crf:Excluded> </crf:Excluded><Noun>Fox</Noun>"
                                        + "<crf:Excluded>!</crf:Excluded></crf:Sequence>"
                        )
                ),
                new EmitParameters(
                        "leading_and_trailing_excluded_runs",
                        TrainingSequence.ofSegments(List.of(excluded("  "), token("Noun", "Fox"), excluded("\n"))),
                        List.of(
                                "<crf:Sequence><crf:Excluded>  </crf:Excluded>"
                                        + "<Noun>Fox</Noun><crf:Excluded>\n</crf:Excluded></crf:Sequence>"
                        )
                )
        );
    }

    static Stream<EmitParameters> writer__emitsExpectedFragments() {
        return Stream.concat(
                writer__emitsAdjacentTagElementsForTokenOnlySequence(),
                writer__emitsExcludedRunsBetweenTokens()
        );
    }

    @MethodSource
    @ParameterizedTest
    void writer__emitsExpectedFragments(EmitParameters parameters) throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        // ACT //
        try (var writer = DATA.writer(output)) {
            writer.write(tagged(parameters.sequence()));
        }

        // ASSERT //
        String emitted = output.toString(StandardCharsets.UTF_8);
        parameters.expectedFragments()
                .forEach(
                        fragment -> assertTrue(emitted.contains(fragment), "Expected '" + fragment + "' in: " + emitted)
                );
    }

    @Test
    void writer__escapesSpecialCharacters() throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        TrainingSequence<String> sequence = TrainingSequence
                .ofTokens(List.of("a<b", "c&d", "e>f"), List.of("Symbol", "Symbol", "Symbol"));

        // ACT //
        try (var writer = DATA.writer(output)) {
            writer.write(tagged(sequence));
        }

        // ASSERT //
        try (var sequences = DATA.readSequences(new ByteArrayInputStream(output.toByteArray()))) {
            List<TrainingSequence<String>> actual = sequences.toList();
            assertEquals(1, actual.size());
            TrainingSequence<String> read = actual.getFirst();
            assertEquals(3, read.size());
            assertEquals("a<b", read.get(0).token());
            assertEquals("c&d", read.get(1).token());
            assertEquals("e>f", read.get(2).token());
        }
    }

    @Test
    void writer__excludedRunsRoundTripLosslessly() throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        TrainingSequence<String> sequence = TrainingSequence.ofSegments(
                List.of(
                        excluded("  "),
                        token("Adjective", "Brown"),
                        excluded("  "),
                        token("Noun", "Fox"),
                        excluded(" .")
                )
        );

        // ACT //
        try (var writer = DATA.writer(output)) {
            writer.write(tagged(sequence));
        }

        // ASSERT //
        try (var sequences = DATA.readSequences(new ByteArrayInputStream(output.toByteArray()))) {
            TrainingSequence<String> read = sequences.toList().getFirst();
            assertEquals(sequence.surface(), read.surface());
            assertEquals("  Brown  Fox .", read.surface());
            assertEquals(
                    sequence.segments().stream().map(TrainingSegment::text).toList(),
                    read.segments().stream().map(TrainingSegment::text).toList()
            );
        }
    }

    @Test
    void writer__flush() throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        // ACT //
        try (var writer = DATA.writer(output)) {
            writer.write(tagged(brownFox()));
            writer.flush();
            String emitted = output.toString(StandardCharsets.UTF_8);

            // ASSERT //
            assertTrue(
                    emitted.contains("<Adjective>Brown</Adjective>"),
                    "Bytes should be on the underlying stream after flush: " + emitted
            );
            assertFalse(
                    emitted.contains("</crf:Collection>"),
                    "Root close tag should not be present after flush: " + emitted
            );
        }

        try (var sequences = DATA.readSequences(new ByteArrayInputStream(output.toByteArray()))) {
            List<TrainingSequence<String>> actual = sequences.toList();
            assertEquals(1, actual.size());
            assertBrownFox(actual.getFirst());
        }
    }

    @Test
    void writer__fromStream() throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        // ACT //
        try (var writer = DATA.writer(output)) {
            writer.write(tagged(brownFox()));
            writer.write(tagged(lazySleepingDog()));
        }

        // ASSERT //
        String emitted = output.toString(StandardCharsets.UTF_8);
        assertTrue(
                emitted.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<crf:Collection"),
                "Output should begin with XML prolog and root open tag: " + emitted
        );
        assertTrue(emitted.endsWith("</crf:Collection>\n"), "Output should end with root close tag: " + emitted);

        try (var sequences = DATA.readSequences(new ByteArrayInputStream(output.toByteArray()))) {
            List<TrainingSequence<String>> actual = sequences.toList();
            assertEquals(2, actual.size());
            assertBrownFox(actual.get(0));
            assertLazySleepingDog(actual.get(1));
        }
    }

    record WriterRoundTripsExactTextParameters(String name, String text) {
        // The default would put the whole text, control characters included, into the test's name.
        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<WriterRoundTripsExactTextParameters> writer__roundTripsExactText() {
        String everyXmlCharacter = IntStream.rangeClosed(0, Character.MAX_CODE_POINT)
                .filter(XmlTrainingDataWriterTest::isXmlCharacter)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
        return Stream.of(
                new WriterRoundTripsExactTextParameters("carriage_return_at_start", "\rab"),
                new WriterRoundTripsExactTextParameters("carriage_return_in_middle", "a\rb"),
                new WriterRoundTripsExactTextParameters("carriage_return_at_end", "ab\r"),
                new WriterRoundTripsExactTextParameters("carriage_return_line_feed", "a\r\nb"),
                new WriterRoundTripsExactTextParameters("consecutive_carriage_returns", "a\r\rb"),
                new WriterRoundTripsExactTextParameters("whitespace_only", " \t\n "),
                new WriterRoundTripsExactTextParameters("leading_and_trailing_whitespace", " \ta b\n "),
                new WriterRoundTripsExactTextParameters("cdata_end_marker", "a]]>b"),
                new WriterRoundTripsExactTextParameters("markup_characters", "<a b=\"c\">&amp;'"),
                new WriterRoundTripsExactTextParameters("supplementary_character", "a\uD83D\uDE00b"),
                new WriterRoundTripsExactTextParameters("every_xml_character", everyXmlCharacter)
        );
    }

    @MethodSource
    @ParameterizedTest
    void writer__roundTripsExactText(WriterRoundTripsExactTextParameters parameters) throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        TrainingSequence<String> sequence = TrainingSequence
                .ofSegments(List.of(token("Noun", parameters.text()), excluded(parameters.text())));

        // ACT //
        try (var writer = DATA.writer(output)) {
            writer.write(tagged(sequence));
        }

        // ASSERT //
        try (var sequences = DATA.readSequences(new ByteArrayInputStream(output.toByteArray()))) {
            List<TrainingSegment<String>> actual = sequences.toList().getFirst().segments();
            assertEquals(sequence.segments().size(), actual.size());
            for (int index = 0; index < actual.size(); index++) {
                TrainingSegment<String> expected = sequence.segments().get(index);
                assertEquals(expected.kind(), actual.get(index).kind());
                assertEquals(expected.tag(), actual.get(index).tag());
                assertSameText(expected.text(), actual.get(index).text());
            }
        }
    }

    record RoundTripsMixedEntriesParameters(String name, ThrowingConsumer<Path> write) {}

    static Stream<RoundTripsMixedEntriesParameters> writer__roundTripsMixedEntries() {
        return Stream.of(new RoundTripsMixedEntriesParameters("writer", file -> {
            try (var writer = DATA.writer(Files.newOutputStream(file))) {
                for (var entry : mixedEntries()) {
                    writer.write(entry);
                }
            }
        }), new RoundTripsMixedEntriesParameters("appending_writer", file -> {
            // The second session appends after a file that ends in a skipped sequence.
            try (var writer = DATA.appendingWriter(file)) {
                for (var entry : mixedEntries().subList(0, 3)) {
                    writer.write(entry);
                }
            }
            try (var writer = DATA.appendingWriter(file)) {
                for (var entry : mixedEntries().subList(3, mixedEntries().size())) {
                    writer.write(entry);
                }
            }
        }), new RoundTripsMixedEntriesParameters("provenance_writer", file -> {
            Provenance provenance = Provenance.builder().addSource(ProvenanceSource.builder("Portal").build()).build();
            try (var writer = DATA.writer(Files.newOutputStream(file), provenance)) {
                for (var entry : mixedEntries()) {
                    writer.write(entry);
                }
            }
        }));
    }

    @MethodSource
    @ParameterizedTest
    void writer__roundTripsMixedEntries(RoundTripsMixedEntriesParameters parameters) throws Throwable {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.xml");

        // ACT //
        parameters.write().accept(file);

        // ASSERT //
        try (var entries = DATA.readEntries(file)) {
            assertEquals(describe(mixedEntries().stream()), describe(entries));
        }
    }

    @Test
    void writer__skippedSequence__emitsOneIndentedLine() throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        // ACT //
        try (var writer = DATA.writer(output)) {
            writer.write(untagged("123 Main St <N/A> & co"));
            writer.write(untagged(""));
        }

        // ASSERT //
        assertEquals("""
                <?xml version="1.0" encoding="UTF-8"?>
                <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                    <crf:SkippedSequence>123 Main St &lt;N/A&gt; &amp; co</crf:SkippedSequence>
                    <crf:SkippedSequence></crf:SkippedSequence>
                </crf:Collection>
                """, output.toString(StandardCharsets.UTF_8));
    }

    @Test
    void writer__writesCarriageReturnsAsCharacterReferences() throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        TrainingSequence<String> sequence = TrainingSequence
                .ofSegments(List.of(token("Noun", "a\rb"), excluded("\r\n")));

        // ACT //
        try (var writer = DATA.writer(output)) {
            writer.write(tagged(sequence));
        }

        // ASSERT //
        String emitted = output.toString(StandardCharsets.UTF_8);
        assertTrue(
                emitted.contains("<Noun>a&#xD;b</Noun><crf:Excluded>&#xD;\n</crf:Excluded>"),
                "Each carriage return should be a character reference: " + emitted
        );
        assertFalse(emitted.contains("\r"), "No raw carriage return should be written: " + emitted);
    }
}
