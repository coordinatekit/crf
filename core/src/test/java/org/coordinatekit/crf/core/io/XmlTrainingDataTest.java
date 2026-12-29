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
import org.coordinatekit.crf.core.preprocessing.SegmentKind;
import org.coordinatekit.crf.core.preprocessing.TrainingSegment;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.xml.XMLConstants;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.SchemaFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Stream;

import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.DOCTYPE_DOCUMENT;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.assertBrownFox;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.assertLazySleepingDog;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.assertMessageContains;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.emptyTagProviderMessage;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.failingInputStream;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.invalidUtf8Document;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.unsupportedEncodingDocument;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class XmlTrainingDataTest {
    private static final XmlTrainingData<String> DATA = new XmlTrainingData<>(new StringTagProvider("0"));

    // language=XML
    private static final String GENERATE_SCHEMA__ADJECTIVE_NOUN_VERB = """
            <?xml version="1.0" encoding="UTF-8"?>
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns="https://example.org/tags" targetNamespace="https://example.org/tags" elementFormDefault="qualified">
                <xs:complexType name="TagType" mixed="true">
                    <xs:simpleContent>
                        <xs:extension base="xs:string"/>
                    </xs:simpleContent>
                </xs:complexType>

                <xs:element name="Adjective" type="TagType"/>
                <xs:element name="Noun" type="TagType"/>
                <xs:element name="Verb" type="TagType"/>
            </xs:schema>
            """;
    // A schema generated with no target namespace: TagType and the tag elements are declared in no
    // namespace, so the bare tag elements the writer emits by default validate against it.
    // language=XML
    private static final String GENERATE_SCHEMA__NO_NAMESPACE__NOUN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
                <xs:complexType name="TagType" mixed="true">
                    <xs:simpleContent>
                        <xs:extension base="xs:string"/>
                    </xs:simpleContent>
                </xs:complexType>

                <xs:element name="Noun" type="TagType"/>
            </xs:schema>
            """;
    // language=XML
    private static final String GENERATE_SCHEMA__NOUN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns="https://example.org/tags" targetNamespace="https://example.org/tags" elementFormDefault="qualified">
                <xs:complexType name="TagType" mixed="true">
                    <xs:simpleContent>
                        <xs:extension base="xs:string"/>
                    </xs:simpleContent>
                </xs:complexType>

                <xs:element name="Noun" type="TagType"/>
            </xs:schema>
            """;
    // language=XML
    private static final String GENERATE_SCHEMA__NOUN_VERB = """
            <?xml version="1.0" encoding="UTF-8"?>
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns="https://example.org/tags" targetNamespace="https://example.org/tags" elementFormDefault="qualified">
                <xs:complexType name="TagType" mixed="true">
                    <xs:simpleContent>
                        <xs:extension base="xs:string"/>
                    </xs:simpleContent>
                </xs:complexType>

                <xs:element name="Noun" type="TagType"/>
                <xs:element name="Verb" type="TagType"/>
            </xs:schema>
            """;
    // language=XML
    private static final String GENERATE_SCHEMA__NOUN_VERB__DIFFERENT_NAMESPACE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns="https://example.org/my-tags" targetNamespace="https://example.org/my-tags" elementFormDefault="qualified">
                <xs:complexType name="TagType" mixed="true">
                    <xs:simpleContent>
                        <xs:extension base="xs:string"/>
                    </xs:simpleContent>
                </xs:complexType>

                <xs:element name="Noun" type="TagType"/>
                <xs:element name="Verb" type="TagType"/>
            </xs:schema>
            """;
    private static final XmlTrainingData<String> LISTED_TAGS_DATA = new XmlTrainingData<>(
            new StringTagProvider(Set.of("DT", "NN", "VB"), "NN")
    );
    // A classic "billion laughs" document: nested internal entity definitions inside a DOCTYPE.
    // With DTDs disabled the parser must reject it (via the DOCTYPE guard) rather than expand.
    // language=XML
    private static final String READ__BILLION_LAUGHS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE crf:Collection [
                <!ENTITY lol "lol">
                <!ENTITY lol2 "&lol;&lol;&lol;&lol;&lol;">
                <!ENTITY lol3 "&lol2;&lol2;&lol2;&lol2;&lol2;">
            ]>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence><Noun>&lol3;</Noun></crf:Sequence>
            </crf:Collection>
            """;
    // language=XML
    private static final String READ__MIXED_ENTRIES_XML = """
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                <crf:SkippedSequence>123 Main St N/A</crf:SkippedSequence>
                <crf:Sequence><Noun>Fox</Noun></crf:Sequence>
                <crf:SkippedSequence/>
                <crf:Sequence><Noun>Dog</Noun></crf:Sequence>
                <crf:SkippedSequence>unknown</crf:SkippedSequence>
            </crf:Collection>
            """;
    // language=XML
    private static final String READ__MULTIPLE_RECORDS_SCHEMA_XML = """
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence>
                    <Adjective>Brown</Adjective>
                    <crf:Excluded> </crf:Excluded>
                    <Noun>Fox</Noun>
                    <crf:Excluded>!</crf:Excluded>
                </crf:Sequence>
                <crf:Sequence>
                    <Adjective>Lazy</Adjective>
                    <crf:Excluded> </crf:Excluded>
                    <Adjective>Sleeping</Adjective>
                    <Noun>Dog</Noun>
                    <crf:Excluded>!</crf:Excluded>
                </crf:Sequence>
            </crf:Collection>
            """;
    // language=XML
    private static final String READ__MULTIPLE_RECORDS_XML = """
            <Collection>
                <Sequence><Adjective>Brown</Adjective> <Noun>Fox</Noun>!</Sequence>
                <Sequence><Adjective>Lazy</Adjective> <Adjective>Sleeping</Adjective> <Noun>Dog</Noun>!</Sequence>
            </Collection>
            """;
    // language=XML
    private static final String READ__NO_RECORDS_SCHEMA_XML = """
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" />
            """;
    // language=XML
    private static final String READ__NO_RECORDS_XML = "<Collection />";
    // language=XML
    private static final String READ__SINGLE_RECORD_SCHEMA_XML = """
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence>
                    <Adjective>Brown</Adjective>
                    <crf:Excluded> </crf:Excluded>
                    <Noun>Fox</Noun>
                    <crf:Excluded>!</crf:Excluded>
                </crf:Sequence>
            </crf:Collection>
            """;
    // language=XML
    private static final String READ__SINGLE_RECORD_XML = """
            <Collection>
                <Sequence><Adjective>Brown</Adjective> <Noun>Fox</Noun>!</Sequence>
            </Collection>
            """;
    // An undeclared general entity with no DOCTYPE: with DTDs/external entities disabled it must
    // fail as undeclared rather than expand or resolve (probes the SUPPORT_DTD=false posture
    // directly, surviving a narrowing of the explicit DOCTYPE guard).
    // language=XML
    private static final String READ__UNDECLARED_ENTITY = """
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence><Noun>&xxe;</Noun></crf:Sequence>
            </crf:Collection>
            """;

    // The XSD will not allow there to be a nested element in `crf:Excluded`. However, a user may not
    // use an XSD and do something unexpected. This facilitates testing that anything within the crf
    // namespace is ignored within a `crf:Sequence` is ignored.
    // language=XML
    private static final String SINGLE_RECORD_SCHEMA_XML__DEEP_EXCLUDED = """
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence>
                    <crf:Excluded>
                        <Adverb>Quick</Adverb>
                    </crf:Excluded>
                    <Adjective>Brown</Adjective>
                    <crf:Excluded> </crf:Excluded>
                    <Noun>Fox</Noun>
                    <crf:Excluded>!</crf:Excluded>
                </crf:Sequence>
            </crf:Collection>
            """;

    // A hand-authored document may contain an empty <crf:Excluded></crf:Excluded>, which the XSD does
    // not require. A zero-length excluded run carries no characters and is dropped on read.
    @SuppressWarnings("CheckTagEmptyBody")
    // language=XML
    private static final String SINGLE_RECORD_SCHEMA_XML__EMPTY_EXCLUDED = """
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence>
                    <Adjective>Brown</Adjective>
                    <crf:Excluded></crf:Excluded>
                    <crf:Excluded> </crf:Excluded>
                    <Noun>Fox</Noun>
                    <crf:Excluded>!</crf:Excluded>
                </crf:Sequence>
            </crf:Collection>
            """;

    // The XSD models tag elements as text-only, but a hand-authored document may nest an element
    // inside one. Such a token run is skipped (logged, not aborted) and the remaining tokens still
    // parse, mirroring the crf:Excluded skip-and-log behavior.
    // language=XML
    private static final String SINGLE_RECORD_SCHEMA_XML__TOKEN_WITH_CHILD = """
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence>
                    <Verb>Jumped<Adverb>quickly</Adverb></Verb>
                    <Adjective>Brown</Adjective>
                    <crf:Excluded> </crf:Excluded>
                    <Noun>Fox</Noun>
                    <crf:Excluded>!</crf:Excluded>
                </crf:Sequence>
            </crf:Collection>
            """;

    // A document that ends inside its second sequence.
    // language=XML
    private static final String TRUNCATED_DOCUMENT = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                <crf:Sequence><Noun>Fox</Noun></crf:Sequence>
                <crf:Sequence><Noun>Dog</Noun>""";

    @TempDir
    Path temporaryDirectory;

    @Test
    @SuppressWarnings("deprecation")
    void constructor__deprecatedTargetNamespaceOverload__delegatesToBuilder() {
        // ARRANGE //
        StringTagProvider provider = new StringTagProvider(Set.of("Noun"), "Noun");
        String namespace = "https://example.org/tags";
        ByteArrayOutputStream deprecatedOutput = new ByteArrayOutputStream();
        ByteArrayOutputStream builderOutput = new ByteArrayOutputStream();

        // ACT //
        new XmlTrainingData<>(provider, namespace).generateSchema(deprecatedOutput);
        new XmlTrainingData<>(provider, XmlTrainingDataConfiguration.builder().targetNamespace(namespace).build())
                .generateSchema(builderOutput);

        // ASSERT //
        assertArrayEquals(builderOutput.toByteArray(), deprecatedOutput.toByteArray());
    }

    record GenerateSchemaParameters(StringTagProvider tagProvider, @Nullable String targetNamespace, String expected) {}

    static Stream<GenerateSchemaParameters> generateSchema() {
        return Stream.of(
                new GenerateSchemaParameters(
                        new StringTagProvider(Set.of("Noun"), "Noun"),
                        "https://example.org/tags",
                        GENERATE_SCHEMA__NOUN
                ),
                new GenerateSchemaParameters(
                        new StringTagProvider(Set.of("Noun"), "Noun"),
                        null,
                        GENERATE_SCHEMA__NO_NAMESPACE__NOUN
                ),
                new GenerateSchemaParameters(
                        new StringTagProvider(Set.of("Noun"), "Noun"),
                        "  \t ",
                        GENERATE_SCHEMA__NO_NAMESPACE__NOUN
                ),
                new GenerateSchemaParameters(
                        new StringTagProvider(Set.of("Noun", "Verb"), "Noun"),
                        "https://example.org/tags",
                        GENERATE_SCHEMA__NOUN_VERB
                ),
                new GenerateSchemaParameters(
                        new StringTagProvider(Set.of("Adjective", "Noun", "Verb"), "Noun"),
                        "https://example.org/tags",
                        GENERATE_SCHEMA__ADJECTIVE_NOUN_VERB
                ),
                new GenerateSchemaParameters(
                        new StringTagProvider(Set.of("Noun", "Verb"), "Noun"),
                        "https://example.org/my-tags",
                        GENERATE_SCHEMA__NOUN_VERB__DIFFERENT_NAMESPACE
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void generateSchema(GenerateSchemaParameters parameters) {
        // ARRANGE //
        XmlTrainingData<String> data = new XmlTrainingData<>(
                parameters.tagProvider(),
                XmlTrainingDataConfiguration.builder().targetNamespace(parameters.targetNamespace()).build()
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        // ACT //
        data.generateSchema(output);

        // ASSERT //
        String schema = output.toString(StandardCharsets.UTF_8);
        assertEquals(parameters.expected(), schema);
        assertDoesNotThrow(
                () -> SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
                        .newSchema(new StreamSource(new ByteArrayInputStream(output.toByteArray())))
        );
    }

    @Test
    void generateSchema__emptyTagProvider() {
        // ARRANGE //
        XmlTrainingData<String> data = new XmlTrainingData<>(
                new StringTagProvider(Set.of(), "O"),
                XmlTrainingDataConfiguration.builder().targetNamespace("https://fake.url").build()
        );

        // ACT //
        EmptyTagSetException exception = assertThrows(
                EmptyTagSetException.class,
                () -> data.generateSchema(new ByteArrayOutputStream())
        );

        // ASSERT //
        assertEquals(emptyTagProviderMessage(StringTagProvider.class), exception.getMessage());
    }

    @Test
    void generateSchema__failingOutputStream() {
        // ARRANGE //
        IOException failure = new IOException("disk full");
        OutputStream output = new OutputStream() {
            @Override
            public void write(int value) throws IOException {
                throw failure;
            }
        };

        XmlTrainingData<String> data = new XmlTrainingData<>(new StringTagProvider(Set.of("Noun"), "Noun"));

        // ACT //
        UncheckedIOException exception = assertThrows(UncheckedIOException.class, () -> data.generateSchema(output));

        // ASSERT //
        assertMessageContains(exception, "Could not write the training data schema: ");
        assertSame(failure, exception.getCause());
    }

    private static InputStream inputStream(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    private static List<TrainingSequence<String>> readAll(InputStream input) {
        try (var sequences = DATA.readSequences(input)) {
            return sequences.toList();
        }
    }

    private static List<TrainingSequence<String>> readAll(XmlTrainingData<String> data, String xml) {
        try (var sequences = data.readSequences(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))) {
            return sequences.toList();
        }
    }

    record ReadEntriesKeepsSkippedTextParameters(String name, String element, String expectedText) {}

    static Stream<ReadEntriesKeepsSkippedTextParameters> readEntries__keepsSkippedTextVerbatim() {
        return Stream.of(
                new ReadEntriesKeepsSkippedTextParameters(
                        "surrounding_whitespace",
                        "<crf:SkippedSequence>  123  Main\tSt </crf:SkippedSequence>",
                        "  123  Main\tSt "
                ),
                new ReadEntriesKeepsSkippedTextParameters(
                        "whitespace_only",
                        "<crf:SkippedSequence>   </crf:SkippedSequence>",
                        "   "
                ),
                new ReadEntriesKeepsSkippedTextParameters(
                        "entities",
                        "<crf:SkippedSequence>a &lt; b &amp; c &gt; d</crf:SkippedSequence>",
                        "a < b & c > d"
                ),
                new ReadEntriesKeepsSkippedTextParameters(
                        "character_data_section",
                        "<crf:SkippedSequence><![CDATA[<N/A>]]></crf:SkippedSequence>",
                        "<N/A>"
                ),
                new ReadEntriesKeepsSkippedTextParameters(
                        "empty_element",
                        "<crf:SkippedSequence></crf:SkippedSequence>",
                        ""
                ),
                new ReadEntriesKeepsSkippedTextParameters("self_closing_element", "<crf:SkippedSequence/>", "")
        );
    }

    @MethodSource
    @ParameterizedTest
    void readEntries__keepsSkippedTextVerbatim(ReadEntriesKeepsSkippedTextParameters parameters) {
        // ARRANGE //
        String xml = "<crf:Collection xmlns:crf=\"https://coordinatekit.org/schema/crf/training-data\">"
                + parameters.element() + "</crf:Collection>";

        // ACT //
        List<TrainingEntry<String>> actual;
        try (var entries = DATA.readEntries(inputStream(xml))) {
            actual = entries.toList();
        }

        // ASSERT //
        assertEquals(1, actual.size());
        assertTrue(actual.getFirst().sequence().isEmpty());
        assertEquals(parameters.expectedText(), actual.getFirst().surface());
    }

    @Test
    void readEntries__mixedEntriesInDocumentOrder() {
        // ACT //
        List<String> actual;
        try (var entries = DATA.readEntries(inputStream(READ__MIXED_ENTRIES_XML))) {
            actual = TrainingSequenceFixtures.describe(entries);
        }

        // ASSERT //
        assertEquals(
                List.of("untagged:123 Main St N/A", "tagged:Fox", "untagged:", "tagged:Dog", "untagged:unknown"),
                actual
        );
    }

    @Test
    void readEntries__rejectsChildInSkippedSequence() {
        // ARRANGE //
        String xml = """
                <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                    <crf:SkippedSequence>N/A</crf:SkippedSequence>
                    <crf:SkippedSequence>123 <Noun>Main</Noun> St</crf:SkippedSequence>
                </crf:Collection>
                """;

        // ACT //
        InvalidTrainingDataException exception = assertThrows(InvalidTrainingDataException.class, () -> {
            try (var entries = DATA.readEntries(inputStream(xml))) {
                entries.toList();
            }
        });

        // ASSERT //
        assertEquals(
                "The training data has a child element inside SkippedSequence on line 3; it may hold only text.",
                exception.getMessage()
        );
    }

    @Test
    void readSequences__bareExcludedElementIsToken() {
        // Only <crf:Excluded> marks an excluded run. A bare <Excluded> is a tag element like any other,
        // so its whitespace is a token.
        // ARRANGE //
        String xml = """
                <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                    <crf:Sequence><Noun>Dog</Noun><Excluded> </Excluded></crf:Sequence>
                </crf:Collection>
                """;

        // ACT //
        List<TrainingSequence<String>> actual = readAll(DATA, xml);

        // ASSERT //
        assertEquals(List.of(token("Noun", "Dog"), token("Excluded", " ")), actual.getFirst().segments());
    }

    record ReadSegmentsParameters(
            String name,
            String xml,
            List<SegmentKind> expectedKinds,
            List<String> expectedTexts,
            String expectedSurface
    ) {}

    static Stream<ReadSegmentsParameters> readSequences__capturesSegments() {
        List<SegmentKind> brownFoxKinds = List
                .of(SegmentKind.TOKEN, SegmentKind.EXCLUDED, SegmentKind.TOKEN, SegmentKind.EXCLUDED);
        List<String> brownFoxTexts = List.of("Brown", " ", "Fox", "!");
        return Stream.of(
                new ReadSegmentsParameters(
                        "captures_excluded_runs_as_segments",
                        READ__SINGLE_RECORD_SCHEMA_XML,
                        brownFoxKinds,
                        brownFoxTexts,
                        "Brown Fox!"
                ),
                // An empty <crf:Excluded></crf:Excluded> carries no characters; the zero-length run is
                // dropped, so it produces no EXCLUDED segment and does not affect the surface.
                new ReadSegmentsParameters(
                        "empty_excluded_run_dropped",
                        SINGLE_RECORD_SCHEMA_XML__EMPTY_EXCLUDED,
                        brownFoxKinds,
                        brownFoxTexts,
                        "Brown Fox!"
                ),
                // A crf:Excluded element containing a child element is skipped entirely; its run is not
                // captured, so it does not appear in the reconstructed surface.
                new ReadSegmentsParameters(
                        "deep_excluded_ignored_but_tokens_captured",
                        SINGLE_RECORD_SCHEMA_XML__DEEP_EXCLUDED,
                        brownFoxKinds,
                        brownFoxTexts,
                        "Brown Fox!"
                ),
                // A token element containing a nested child element is skipped (not aborted); the
                // remaining tokens and excluded runs still parse, so the brown-fox shape is preserved.
                new ReadSegmentsParameters(
                        "token_with_child_skipped_but_rest_captured",
                        SINGLE_RECORD_SCHEMA_XML__TOKEN_WITH_CHILD,
                        brownFoxKinds,
                        brownFoxTexts,
                        "Brown Fox!"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void readSequences__capturesSegments(ReadSegmentsParameters parameters) {
        try (var sequences = DATA
                .readSequences(new ByteArrayInputStream(parameters.xml().getBytes(StandardCharsets.UTF_8)))) {
            TrainingSequence<String> sequence = sequences.toList().getFirst();

            assertBrownFox(sequence);
            assertEquals(parameters.expectedSurface(), sequence.surface());
            assertEquals(parameters.expectedKinds(), sequence.segments().stream().map(TrainingSegment::kind).toList());
            assertEquals(parameters.expectedTexts(), sequence.segments().stream().map(TrainingSegment::text).toList());
        }
    }

    record ReadEncodingExceptionParameters(String name, Executable action) {}

    static Stream<ReadEncodingExceptionParameters> readSequences__encodingException() {
        return Stream.of(
                new ReadEncodingExceptionParameters("invalid_utf_8", () -> readAll(invalidUtf8Document())),
                new ReadEncodingExceptionParameters(
                        "unsupported_encoding",
                        () -> readAll(unsupportedEncodingDocument())
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void readSequences__encodingException(ReadEncodingExceptionParameters parameters) {
        // ACT //
        InvalidTrainingDataException exception = assertThrows(InvalidTrainingDataException.class, parameters.action());

        // ASSERT //
        assertMessageContains(exception, "The training data is not well-formed XML: ");
    }

    record ReadInputFailureParameters(String name, String prefix) {}

    static Stream<ReadInputFailureParameters> readSequences__inputFailure() {
        return Stream.of(
                new ReadInputFailureParameters("at_start", ""),
                new ReadInputFailureParameters("partway_through", TRUNCATED_DOCUMENT)
        );
    }

    @MethodSource
    @ParameterizedTest
    void readSequences__inputFailure(ReadInputFailureParameters parameters) {
        // ARRANGE //
        IOException failure = new IOException("disk error");
        InputStream input = failingInputStream(parameters.prefix(), failure);

        // ACT //
        UncheckedIOException exception = assertThrows(UncheckedIOException.class, () -> readAll(input));

        // ASSERT //
        assertSame(failure, exception.getCause());
    }

    @Test
    void readSequences__leavesOutSkippedSequences() {
        // ACT //
        List<TrainingSequence<String>> actual = readAll(DATA, READ__MIXED_ENTRIES_XML);

        // ASSERT //
        assertEquals(List.of("Fox", "Dog"), actual.stream().map(TrainingSequence::surface).toList());
    }

    record ReadLoadsAllowedTagsParameters(
            String name,
            XmlTrainingData<String> data,
            String tokenElements,
            List<String> expectedTags,
            List<String> expectedTexts
    ) {}

    static Stream<ReadLoadsAllowedTagsParameters> readSequences__loadsAllowedTags() {
        return Stream.of(
                new ReadLoadsAllowedTagsParameters(
                        "listed_tags",
                        LISTED_TAGS_DATA,
                        "<DT>the</DT><NN>dog</NN><VB>ran</VB>",
                        List.of("DT", "NN", "VB"),
                        List.of("the", "dog", "ran")
                ),
                new ReadLoadsAllowedTagsParameters(
                        "listed_whitespace_only_token",
                        LISTED_TAGS_DATA,
                        "<DT>the</DT><NN>  </NN>",
                        List.of("DT", "NN"),
                        List.of("the", "  ")
                ),
                new ReadLoadsAllowedTagsParameters(
                        "token_with_whitespace_at_both_edges",
                        LISTED_TAGS_DATA,
                        "<NN> \tdog\n </NN>",
                        List.of("NN"),
                        List.of(" \tdog\n ")
                ),
                new ReadLoadsAllowedTagsParameters(
                        "unlisted_empty_element_dropped",
                        LISTED_TAGS_DATA,
                        "<DT>the</DT><JJ/><NN>dog</NN>",
                        List.of("DT", "NN"),
                        List.of("the", "dog")
                ),
                new ReadLoadsAllowedTagsParameters(
                        "unlisted_element_with_child_dropped",
                        LISTED_TAGS_DATA,
                        "<DT>the</DT><JJ>red<NN>dish</NN></JJ><NN>dog</NN>",
                        List.of("DT", "NN"),
                        List.of("the", "dog")
                ),
                new ReadLoadsAllowedTagsParameters(
                        "any_tag_when_tags_are_empty",
                        DATA,
                        "<JJ>red</JJ>",
                        List.of("JJ"),
                        List.of("red")
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void readSequences__loadsAllowedTags(ReadLoadsAllowedTagsParameters parameters) {
        // ARRANGE //
        String xml = "<crf:Collection xmlns:crf=\"https://coordinatekit.org/schema/crf/training-data\">"
                + "<crf:Sequence>" + parameters.tokenElements() + "</crf:Sequence></crf:Collection>";

        // ACT //
        List<TrainingSequence<String>> actual = readAll(parameters.data(), xml);

        // ASSERT //
        List<TrainingSegment<String>> segments = actual.getFirst().segments();
        assertEquals(parameters.expectedTags(), segments.stream().map(TrainingSegment::tag).toList());
        assertEquals(parameters.expectedTexts(), segments.stream().map(TrainingSegment::text).toList());
    }

    @Test
    void readSequences__malformedMessageIsOneLine() {
        // ARRANGE //
        InputStream input = new ByteArrayInputStream(TRUNCATED_DOCUMENT.getBytes(StandardCharsets.UTF_8));

        // ACT //
        InvalidTrainingDataException exception = assertThrows(InvalidTrainingDataException.class, () -> readAll(input));

        // ASSERT //
        String message = exception.getMessage();
        assertNotNull(message);
        assertEquals(1, message.lines().count(), "Expected a one-line message but was: " + message);
    }

    record ReadRejectsParameters(String name, String xml, String expectedMessageSubstring) {}

    static Stream<ReadRejectsParameters> readSequences__rejects() {
        return Stream.of(
                new ReadRejectsParameters("doctype", DOCTYPE_DOCUMENT, "DOCTYPE"),
                new ReadRejectsParameters("billionLaughs", READ__BILLION_LAUGHS, "DOCTYPE"),
                new ReadRejectsParameters("undeclaredEntity", READ__UNDECLARED_ENTITY, "xxe"),
                new ReadRejectsParameters(
                        "truncatedDocument",
                        TRUNCATED_DOCUMENT,
                        "The training data is not well-formed XML: ParseError at [row,col]:"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void readSequences__rejects(ReadRejectsParameters parameters) {
        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> readAll(new ByteArrayInputStream(parameters.xml().getBytes(StandardCharsets.UTF_8)))
        );

        // ASSERT //
        String message = exception.getMessage();
        assertNotNull(message);
        assertTrue(
                message.contains(parameters.expectedMessageSubstring()),
                "Expected message to contain '" + parameters.expectedMessageSubstring() + "' but was: " + message
        );
    }

    record ReadRejectsSequenceWithoutTokensParameters(String name, String element) {}

    static Stream<ReadRejectsSequenceWithoutTokensParameters> readSequences__rejectsSequenceWithoutTokens() {
        return Stream.of(
                new ReadRejectsSequenceWithoutTokensParameters("self_closing_element", "<crf:Sequence/>"),
                new ReadRejectsSequenceWithoutTokensParameters(
                        "only_excluded_text",
                        "<crf:Sequence><crf:Excluded>x</crf:Excluded></crf:Sequence>"
                ),
                new ReadRejectsSequenceWithoutTokensParameters(
                        "only_empty_token",
                        "<crf:Sequence><NN></NN></crf:Sequence>"
                ),
                new ReadRejectsSequenceWithoutTokensParameters(
                        "closing_tag_on_later_line",
                        "<crf:Sequence>\n\n</crf:Sequence>"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void readSequences__rejectsSequenceWithoutTokens(ReadRejectsSequenceWithoutTokensParameters parameters) {
        // ARRANGE //
        String xml = "<crf:Collection xmlns:crf=\"https://coordinatekit.org/schema/crf/training-data\">\n"
                + "<crf:Sequence><NN>dog</NN></crf:Sequence>\n" + parameters.element() + "</crf:Collection>";

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> readAll(DATA, xml)
        );

        // ASSERT //
        assertEquals(
                "The training data has a Sequence with no tokens on line 3; it needs at least one.",
                exception.getMessage()
        );
    }

    record ReadRejectsUnlistedTagParameters(String name, String xml, String expectedMessage) {}

    static Stream<ReadRejectsUnlistedTagParameters> readSequences__rejectsUnlistedTag() {
        return Stream.of(
                new ReadRejectsUnlistedTagParameters("no_namespace", """
                        <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                            <crf:Sequence>
                                <JJ>red</JJ>
                            </crf:Sequence>
                        </crf:Collection>
                        """, "The training data has an unknown tag 'JJ' on line 3; expected one of: DT, NN, VB."),
                new ReadRejectsUnlistedTagParameters("target_namespace", """
                        <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data"
                                xmlns="https://example.org/tags">
                            <crf:Sequence>
                                <DT>the</DT>
                                <JJ>red</JJ>
                            </crf:Sequence>
                        </crf:Collection>
                        """, "The training data has an unknown tag 'JJ' on line 5; expected one of: DT, NN, VB."),
                new ReadRejectsUnlistedTagParameters("later_sequence", """
                        <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                            <crf:Sequence><DT>the</DT></crf:Sequence>
                            <crf:Sequence><NN>dog</NN></crf:Sequence>
                            <crf:Sequence><JJ>red</JJ></crf:Sequence>
                        </crf:Collection>
                        """, "The training data has an unknown tag 'JJ' on line 4; expected one of: DT, NN, VB."),
                new ReadRejectsUnlistedTagParameters("whitespace_only_element", """
                        <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                            <crf:Sequence><DT>the</DT><JJ>  </JJ><NN>dog</NN></crf:Sequence>
                        </crf:Collection>
                        """, "The training data has an unknown tag 'JJ' on line 2; expected one of: DT, NN, VB.")
        );
    }

    @MethodSource
    @ParameterizedTest
    void readSequences__rejectsUnlistedTag(ReadRejectsUnlistedTagParameters parameters) {
        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> readAll(LISTED_TAGS_DATA, parameters.xml())
        );

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    @Test
    void readSequences__rejectsUnlistedTagBeforeDecoding() {
        // ARRANGE //
        StringTagProvider strictProvider = new StringTagProvider(Set.of("NN"), "NN") {
            @Override
            public String decode(@Nullable String tag) {
                if (!"NN".equals(tag)) {
                    throw new IllegalArgumentException("No such tag: " + tag);
                }
                return super.decode(tag);
            }
        };
        XmlTrainingData<String> data = new XmlTrainingData<>(strictProvider);
        String xml = "<Collection><Sequence><JJ>red</JJ></Sequence></Collection>";

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> readAll(data, xml)
        );

        // ASSERT //
        assertEquals(
                "The training data has an unknown tag 'JJ' on line 1; expected one of: NN.",
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {READ__MULTIPLE_RECORDS_XML, READ__MULTIPLE_RECORDS_SCHEMA_XML})
    void readSequences_fromPath(String xml) throws IOException {
        Path xmlFile = temporaryDirectory.resolve("training.xml");
        Files.writeString(xmlFile, xml);

        try (var sequences = DATA.readSequences(xmlFile)) {
            List<TrainingSequence<String>> actual = sequences.toList();

            assertEquals(2, actual.size());
            assertBrownFox(actual.get(0));
            assertLazySleepingDog(actual.get(1));
        }
    }

    @Test
    void readSequences_iteratorExhausted() {
        try (var sequences = DATA
                .readSequences(new ByteArrayInputStream(READ__SINGLE_RECORD_XML.getBytes(StandardCharsets.UTF_8)))) {
            Iterator<TrainingSequence<String>> actual = sequences.iterator();

            assertBrownFox(actual.next());
            assertFalse(actual.hasNext());
            assertThrows(NoSuchElementException.class, actual::next);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {READ__MULTIPLE_RECORDS_XML, READ__MULTIPLE_RECORDS_SCHEMA_XML})
    void readSequences_multipleRecord(String xml) {
        try (var sequences = DATA.readSequences(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))) {
            List<TrainingSequence<String>> actual = sequences.toList();

            assertEquals(2, actual.size());
            assertBrownFox(actual.get(0));
            assertLazySleepingDog(actual.get(1));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {READ__NO_RECORDS_XML, READ__NO_RECORDS_SCHEMA_XML})
    void readSequences_noRecords(String xml) {
        try (var sequences = DATA.readSequences(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))) {
            assertTrue(sequences.findAny().isEmpty());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {READ__SINGLE_RECORD_XML, READ__SINGLE_RECORD_SCHEMA_XML})
    void readSequences_singleRecord(String xml) {
        try (var sequences = DATA.readSequences(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))) {
            List<TrainingSequence<String>> actual = sequences.toList();

            assertEquals(1, actual.size());
            assertBrownFox(actual.getFirst());
        }
    }
}
