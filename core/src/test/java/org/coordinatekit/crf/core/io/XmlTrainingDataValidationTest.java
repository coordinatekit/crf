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
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.assertBrownFox;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.assertLazySleepingDog;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.assertMessageContains;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.brownFox;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.brownFoxWithExcluded;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.emptyTagProviderMessage;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.failingInputStream;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.invalidUtf8Document;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.lazySleepingDog;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.unsupportedEncodingDocument;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class XmlTrainingDataValidationTest {
    // A crf:Excluded run directly under the root, where the structure permits only crf:Sequence.
    // language=XML
    private static final String INVALID__EXCLUDED_UNDER_ROOT = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Excluded> </crf:Excluded>
            </crf:Collection>
            """;

    // A crf:Excluded run containing a child element; its xs:string type forbids element content.
    // language=XML
    private static final String INVALID__EXCLUDED_WITH_CHILD = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence><crf:Excluded><Adjective>Brown</Adjective></crf:Excluded></crf:Sequence>
            </crf:Collection>
            """;

    // A non-well-formed document: the crf:Sequence start tag is never closed.
    // language=XML
    private static final String INVALID__MALFORMED = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence><Noun>Fox</Noun>
            </crf:Collection>
            """;

    // A single sequence with two distinct undeclared tags; the validator should report both, not just
    // the first.
    // language=XML
    private static final String INVALID__MULTIPLE_UNKNOWN_TAGS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence><Pronoun>It</Pronoun><Conjunction>and</Conjunction></crf:Sequence>
            </crf:Collection>
            """;

    // A header that does not come first.
    // language=XML
    private static final String INVALID__PROVENANCE_AFTER_SEQUENCE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence><Noun>Fox</Noun></crf:Sequence>
                <crf:Provenance/>
            </crf:Collection>
            """;

    // A retrieval date that is not an xs:date.
    // language=XML
    private static final String INVALID__PROVENANCE_BAD_DATE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Provenance><crf:Source><crf:Name>Portal</crf:Name><crf:Retrieved>November 2</crf:Retrieved></crf:Source></crf:Provenance>
            </crf:Collection>
            """;

    // A source name of whitespace only, which xs:token collapses to nothing.
    // language=XML
    private static final String INVALID__PROVENANCE_BLANK_NAME = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Provenance><crf:Source><crf:Name>   </crf:Name></crf:Source></crf:Provenance>
            </crf:Collection>
            """;

    // A source without the one element it requires.
    // language=XML
    private static final String INVALID__PROVENANCE_MISSING_NAME = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Provenance><crf:Source><crf:License>CC0</crf:License></crf:Source></crf:Provenance>
            </crf:Collection>
            """;

    // Two headers, where the structure permits one.
    // language=XML
    private static final String INVALID__PROVENANCE_REPEATED = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Provenance/>
                <crf:Provenance/>
            </crf:Collection>
            """;

    // An element the header does not define.
    // language=XML
    private static final String INVALID__PROVENANCE_UNKNOWN_CHILD = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Provenance><crf:Author>Someone</crf:Author></crf:Provenance>
            </crf:Collection>
            """;

    // A skipped entry inside a sequence, where the structure permits only tags and crf:Excluded.
    // language=XML
    private static final String INVALID__SKIPPED_SEQUENCE_INSIDE_SEQUENCE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence><crf:SkippedSequence>Brown</crf:SkippedSequence></crf:Sequence>
            </crf:Collection>
            """;

    // A tag element inside a skipped entry, which holds text alone.
    // language=XML
    private static final String INVALID__SKIPPED_SEQUENCE_WITH_CHILD = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:SkippedSequence><Adjective>Brown</Adjective></crf:SkippedSequence>
            </crf:Collection>
            """;

    // A tag element directly under the root, where the structure permits only crf:Sequence and
    // crf:SkippedSequence after the optional crf:Provenance header.
    // language=XML
    private static final String INVALID__TAG_UNDER_ROOT = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <Adjective>Brown</Adjective>
            </crf:Collection>
            """;

    // A tag element with no declaration in the tag schema; the strict wildcard rejects it.
    // language=XML
    private static final String INVALID__UNKNOWN_TAG = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence><Pronoun>It</Pronoun></crf:Sequence>
            </crf:Collection>
            """;

    // A document carrying a DOCTYPE declaration; with DTDs disabled the validator must reject it.
    // language=XML
    private static final String INVALID__WITH_DOCTYPE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE crf:Collection>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence><Noun>Fox</Noun></crf:Sequence>
            </crf:Collection>
            """;

    private static final String TAGS_NAMESPACE = "https://example.org/tags";

    // A library-shaped document with tags in the default (tag) namespace and a crf:Excluded run.
    // language=XML
    private static final String VALID_DOCUMENT = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Sequence><Adjective>Brown</Adjective><crf:Excluded> </crf:Excluded><Noun>Fox</Noun><crf:Excluded>!</crf:Excluded></crf:Sequence>
            </crf:Collection>
            """;

    // An empty collection: the structural grammar permits zero sequences (minOccurs="0").
    // language=XML
    private static final String VALID_EMPTY_COLLECTION = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags"/>
            """;

    // A no-namespace document: tags carry no namespace (no default xmlns), matching what the writer
    // emits when no target namespace is configured.
    // language=XML
    private static final String VALID_NO_NAMESPACE_DOCUMENT = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                <crf:Sequence><Adjective>Brown</Adjective><crf:Excluded> </crf:Excluded><Noun>Fox</Noun><crf:Excluded>!</crf:Excluded></crf:Sequence>
            </crf:Collection>
            """;

    // Tag elements left in no namespace, validated by a namespace-configured instance whose tag schema
    // declares the tags in the target namespace; the lax no-namespace wildcard finds no matching
    // declaration and skips them, so the document validates.
    // language=XML
    private static final String VALID_NO_NAMESPACE_TAGS_UNDER_NAMESPACE_VALIDATOR = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                <crf:Sequence><Adjective>Brown</Adjective><Noun>Fox</Noun></crf:Sequence>
            </crf:Collection>
            """;

    // A no-namespace document carrying a tag with no declaration; the lax wildcard treats the
    // no-namespace path as an open vocabulary, so it validates (the user's bare-tag case).
    // language=XML
    private static final String VALID_NO_NAMESPACE_UNDECLARED_TAG = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                <crf:Sequence><Pronoun>It</Pronoun></crf:Sequence>
            </crf:Collection>
            """;

    // A full header ahead of a sequence.
    // language=XML
    private static final String VALID_PROVENANCE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data" xmlns="https://example.org/tags">
                <crf:Provenance>
                    <crf:Source>
                        <crf:Name>County open data portal</crf:Name>
                        <crf:Location>https://data.example.gov/addresses</crf:Location>
                        <crf:License>CC-BY-4.0</crf:License>
                        <crf:Retrieved>2026-11-02Z</crf:Retrieved>
                    </crf:Source>
                    <crf:Source><crf:Name>Internal export</crf:Name></crf:Source>
                    <crf:Notes>Tagged by hand.</crf:Notes>
                </crf:Provenance>
                <crf:Sequence><Noun>Fox</Noun></crf:Sequence>
            </crf:Collection>
            """;

    /** Encodes two tags to one element name, which the schema then declares twice. */
    private static final class CollidingTagProvider implements TagProvider<String> {
        @Override
        public String decode(@Nullable String tag) {
            return tag == null ? "Noun" : tag;
        }

        @Override
        public String encode(String rawTag) {
            return "Noun";
        }

        @Override
        public String startingTag() {
            return "Noun";
        }

        @Override
        public SortedSet<String> tags() {
            return new TreeSet<>(Set.of("CommonNoun", "ProperNoun"));
        }
    }

    @TempDir
    Path temporaryDirectory;

    private static XmlTrainingData<String> configuredData() {
        return new XmlTrainingData<>(
                new StringTagProvider(Set.of("Adjective", "Noun"), "Noun"),
                XmlTrainingDataConfiguration.builder().targetNamespace(TAGS_NAMESPACE).build()
        );
    }

    private static ByteArrayInputStream inputStream(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    private static XmlTrainingData<String> noNamespaceData() {
        return new XmlTrainingData<>(new StringTagProvider(Set.of("Adjective", "Noun"), "Noun"));
    }

    @Test
    void validate__appendedFileValidates() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = configuredData();
        Path file = temporaryDirectory.resolve("training.xml");
        try (var writer = data.appendingWriter(file)) {
            writer.write(tagged(brownFox()));
        }
        try (var writer = data.appendingWriter(file)) {
            writer.write(tagged(lazySleepingDog()));
        }

        // ACT & ASSERT //
        assertDoesNotThrow(() -> data.validate(file));
    }

    @Test
    void validate__customRootNameValidates() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = new XmlTrainingData<>(
                new StringTagProvider(Set.of("Adjective", "Noun"), "Noun"),
                XmlTrainingDataConfiguration.builder()
                        .rootElementName("AddressCollection")
                        .targetNamespace(TAGS_NAMESPACE)
                        .build()
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (var writer = data.writer(output)) {
            writer.write(tagged(brownFox()));
        }

        // ACT //
        String emitted = output.toString(StandardCharsets.UTF_8);

        // ASSERT //
        assertTrue(emitted.contains("<crf:AddressCollection"), "Root should use the custom name: " + emitted);
        assertDoesNotThrow(() -> data.validate(new ByteArrayInputStream(output.toByteArray())));
    }

    @Test
    void validate__customRootNameValidatesProvenance() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = new XmlTrainingData<>(
                new StringTagProvider(Set.of("Adjective", "Noun"), "Noun"),
                XmlTrainingDataConfiguration.builder().rootElementName("AddressCollection").build()
        );
        Provenance provenance = Provenance.builder()
                .addSource(ProvenanceSource.builder("Portal").retrieved(LocalDate.of(2026, 11, 2)).build())
                .build();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (var writer = data.writer(output, provenance)) {
            writer.write(tagged(brownFox()));
        }

        // ACT & ASSERT //
        assertDoesNotThrow(() -> data.validate(new ByteArrayInputStream(output.toByteArray())));
    }

    @Test
    void validate__emptyTagProvider() {
        // ARRANGE //
        XmlTrainingData<String> data = new XmlTrainingData<>(
                new StringTagProvider(Set.of(), "O"),
                XmlTrainingDataConfiguration.builder().targetNamespace(TAGS_NAMESPACE).build()
        );

        // ACT //
        EmptyTagSetException exception = assertThrows(
                EmptyTagSetException.class,
                () -> data.validate(new ByteArrayInputStream(new byte[0]))
        );

        // ASSERT //
        assertEquals(emptyTagProviderMessage(StringTagProvider.class), exception.getMessage());
    }

    record ValidateInputFailureParameters(String name, String prefix) {}

    static Stream<ValidateInputFailureParameters> validate__inputFailure() {
        return Stream.of(
                new ValidateInputFailureParameters("at_start", ""),
                new ValidateInputFailureParameters(
                        "partway_through",
                        VALID_DOCUMENT.substring(0, VALID_DOCUMENT.indexOf("<Noun>"))
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void validate__inputFailure(ValidateInputFailureParameters parameters) {
        // ARRANGE //
        IOException failure = new IOException("disk error");
        InputStream input = failingInputStream(parameters.prefix(), failure);

        // ACT //
        UncheckedIOException exception = assertThrows(
                UncheckedIOException.class,
                () -> configuredData().validate(input)
        );

        // ASSERT //
        assertSame(failure, exception.getCause());
    }

    record InvalidDocumentParameters(
            String name,
            Supplier<XmlTrainingData<String>> data,
            String xml,
            String expectedElement
    ) {}

    static Stream<InvalidDocumentParameters> validate__invalidDocument() {
        return Stream.of(
                new InvalidDocumentParameters(
                        "unknown_tag",
                        XmlTrainingDataValidationTest::configuredData,
                        INVALID__UNKNOWN_TAG,
                        "Pronoun"
                ),
                new InvalidDocumentParameters(
                        "tag_under_root",
                        XmlTrainingDataValidationTest::configuredData,
                        INVALID__TAG_UNDER_ROOT,
                        "Adjective"
                ),
                new InvalidDocumentParameters(
                        "excluded_under_root",
                        XmlTrainingDataValidationTest::configuredData,
                        INVALID__EXCLUDED_UNDER_ROOT,
                        "Excluded"
                ),
                new InvalidDocumentParameters(
                        "excluded_with_child",
                        XmlTrainingDataValidationTest::configuredData,
                        INVALID__EXCLUDED_WITH_CHILD,
                        "Excluded"
                ),
                new InvalidDocumentParameters(
                        "skipped_sequence_with_child",
                        XmlTrainingDataValidationTest::configuredData,
                        INVALID__SKIPPED_SEQUENCE_WITH_CHILD,
                        "SkippedSequence"
                ),
                new InvalidDocumentParameters(
                        "skipped_sequence_inside_sequence",
                        XmlTrainingDataValidationTest::configuredData,
                        INVALID__SKIPPED_SEQUENCE_INSIDE_SEQUENCE,
                        "SkippedSequence"
                ),
                new InvalidDocumentParameters(
                        "provenance_after_sequence",
                        XmlTrainingDataValidationTest::configuredData,
                        INVALID__PROVENANCE_AFTER_SEQUENCE,
                        "Provenance"
                ),
                new InvalidDocumentParameters(
                        "provenance_bad_date",
                        XmlTrainingDataValidationTest::configuredData,
                        INVALID__PROVENANCE_BAD_DATE,
                        "November 2"
                ),
                new InvalidDocumentParameters(
                        "provenance_blank_name",
                        XmlTrainingDataValidationTest::configuredData,
                        INVALID__PROVENANCE_BLANK_NAME,
                        "Name"
                ),
                new InvalidDocumentParameters(
                        "provenance_missing_name",
                        XmlTrainingDataValidationTest::configuredData,
                        INVALID__PROVENANCE_MISSING_NAME,
                        "Name"
                ),
                new InvalidDocumentParameters(
                        "provenance_repeated",
                        XmlTrainingDataValidationTest::configuredData,
                        INVALID__PROVENANCE_REPEATED,
                        "Provenance"
                ),
                new InvalidDocumentParameters(
                        "provenance_unknown_child",
                        XmlTrainingDataValidationTest::configuredData,
                        INVALID__PROVENANCE_UNKNOWN_CHILD,
                        "Author"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void validate__invalidDocument(InvalidDocumentParameters parameters) {
        // ARRANGE //
        XmlTrainingData<String> data = parameters.data().get();

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> data.validate(inputStream(parameters.xml()))
        );

        // ASSERT //
        assertMessageContains(exception, parameters.expectedElement());
    }

    @Test
    void validate__invalidUtf8() {
        // ACT & ASSERT //
        assertThrows(InvalidTrainingDataException.class, () -> noNamespaceData().validate(invalidUtf8Document()));
    }

    @Test
    void validate__malformedDocument() {
        // ARRANGE //
        XmlTrainingData<String> data = configuredData();

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> data.validate(inputStream(INVALID__MALFORMED))
        );

        // ASSERT //
        assertMessageContains(exception, "line ");
    }

    @Test
    void validate__missingFile() {
        // ARRANGE //
        Path missing = temporaryDirectory.resolve("missing.xml");

        // ACT //
        UncheckedIOException exception = assertThrows(
                UncheckedIOException.class,
                () -> configuredData().validate(missing)
        );

        // ASSERT //
        assertInstanceOf(NoSuchFileException.class, exception.getCause());
    }

    @Test
    void validate__multipleErrorsAreAllReported() {
        // ARRANGE //
        XmlTrainingData<String> data = configuredData();

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> data.validate(inputStream(INVALID__MULTIPLE_UNKNOWN_TAGS))
        );

        // ASSERT //
        assertMessageContains(exception, "Pronoun", "Conjunction");
    }

    @Test
    void validate__rejectsDoctype() {
        // ARRANGE //
        XmlTrainingData<String> data = configuredData();

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> data.validate(inputStream(INVALID__WITH_DOCTYPE))
        );

        // ASSERT //
        String message = exception.getMessage();
        assertNotNull(message);
        assertTrue(
                message.toLowerCase(Locale.ROOT).contains("doctype"),
                "Rejection should cite the DOCTYPE restriction but was: " + message
        );
    }

    record ValidateSchemaCompilationFailureParameters(
            String name,
            XmlTrainingData<String> data,
            String expectedValue
    ) {}

    static Stream<ValidateSchemaCompilationFailureParameters> validate__schemaCompilationFailure() {
        return Stream.of(
                new ValidateSchemaCompilationFailureParameters(
                        "tag_not_an_xml_name",
                        new XmlTrainingData<>(new StringTagProvider(Set.of("1bad"), "1bad")),
                        "1bad"
                ),
                new ValidateSchemaCompilationFailureParameters(
                        "two_tags_encode_to_one_name",
                        new XmlTrainingData<>(new CollidingTagProvider()),
                        "Noun"
                ),
                new ValidateSchemaCompilationFailureParameters(
                        "root_element_not_an_xml_name",
                        new XmlTrainingData<>(
                                new StringTagProvider(Set.of("Noun"), "Noun"),
                                XmlTrainingDataConfiguration.builder().rootElementName("1bad").build()
                        ),
                        "1bad"
                ),
                new ValidateSchemaCompilationFailureParameters(
                        "target_namespace_not_a_uri",
                        new XmlTrainingData<>(
                                new StringTagProvider(Set.of("Noun"), "Noun"),
                                XmlTrainingDataConfiguration.builder().targetNamespace("not a uri %%").build()
                        ),
                        "not a uri %%"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void validate__schemaCompilationFailure(ValidateSchemaCompilationFailureParameters parameters) {
        // ACT //
        SchemaCompilationException exception = assertThrows(
                SchemaCompilationException.class,
                () -> parameters.data().validate(inputStream(VALID_EMPTY_COLLECTION))
        );

        // ASSERT //
        assertMessageContains(
                exception,
                "The training data schema could not be compiled: ",
                parameters.expectedValue()
        );
    }

    @Test
    void validate__unsupportedEncoding() {
        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> noNamespaceData().validate(unsupportedEncodingDocument())
        );

        // ASSERT //
        assertEquals("The training data declares an unsupported encoding: bogus", exception.getMessage());
    }

    record ValidDocumentParameters(String name, Supplier<XmlTrainingData<String>> data, String xml) {}

    static Stream<ValidDocumentParameters> validate__validDocument() {
        return Stream.of(
                new ValidDocumentParameters(
                        "empty_collection",
                        XmlTrainingDataValidationTest::configuredData,
                        VALID_EMPTY_COLLECTION
                ),
                new ValidDocumentParameters(
                        "with_namespace",
                        XmlTrainingDataValidationTest::configuredData,
                        VALID_DOCUMENT
                ),
                new ValidDocumentParameters(
                        "no_namespace",
                        XmlTrainingDataValidationTest::noNamespaceData,
                        VALID_NO_NAMESPACE_DOCUMENT
                ),
                new ValidDocumentParameters(
                        "no_namespace_undeclared_tag",
                        XmlTrainingDataValidationTest::noNamespaceData,
                        VALID_NO_NAMESPACE_UNDECLARED_TAG
                ),
                new ValidDocumentParameters(
                        "no_namespace_tags_under_namespace_validator",
                        XmlTrainingDataValidationTest::configuredData,
                        VALID_NO_NAMESPACE_TAGS_UNDER_NAMESPACE_VALIDATOR
                ),
                new ValidDocumentParameters(
                        "provenance",
                        XmlTrainingDataValidationTest::configuredData,
                        VALID_PROVENANCE
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void validate__validDocument(ValidDocumentParameters parameters) {
        // ARRANGE //
        XmlTrainingData<String> data = parameters.data().get();

        // ACT & ASSERT //
        assertDoesNotThrow(() -> data.validate(inputStream(parameters.xml())));
    }

    record WrittenRoundTripParameters(
            String name,
            Supplier<XmlTrainingData<String>> data,
            boolean expectsDefaultNamespace
    ) {}

    static Stream<WrittenRoundTripParameters> validate__writtenDocumentValidates() {
        return Stream.of(
                new WrittenRoundTripParameters("with_namespace", XmlTrainingDataValidationTest::configuredData, true),
                new WrittenRoundTripParameters("no_namespace", XmlTrainingDataValidationTest::noNamespaceData, false)
        );
    }

    @MethodSource
    @ParameterizedTest
    void validate__writtenDocumentValidates(WrittenRoundTripParameters parameters) throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = parameters.data().get();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (var writer = data.writer(output)) {
            writer.write(tagged(brownFox()));
            writer.write(tagged(lazySleepingDog()));
            writer.write(tagged(brownFoxWithExcluded()));
        }
        String emitted = output.toString(StandardCharsets.UTF_8);

        // ASSERT //
        if (parameters.expectsDefaultNamespace()) {
            assertTrue(
                    emitted.contains("xmlns=\"" + TAGS_NAMESPACE + "\""),
                    "Namespace-mode output must declare the default namespace: " + emitted
            );
        } else {
            assertFalse(
                    emitted.contains("xmlns=\""),
                    "No-namespace output must not declare a default namespace: " + emitted
            );
        }
        assertDoesNotThrow(() -> data.validate(inputStream(emitted)));
        try (var sequences = data.readSequences(inputStream(emitted))) {
            List<TrainingSequence<String>> actual = sequences.toList();
            assertEquals(3, actual.size());
            assertBrownFox(actual.get(0));
            assertLazySleepingDog(actual.get(1));
            assertBrownFox(actual.get(2));
        }
    }

    record WrittenMixedDocumentParameters(String name, XmlTrainingDataConfiguration configuration) {}

    static Stream<WrittenMixedDocumentParameters> validate__writtenMixedDocumentValidates() {
        return Stream.of(
                new WrittenMixedDocumentParameters("defaults", XmlTrainingDataConfiguration.defaults()),
                new WrittenMixedDocumentParameters(
                        "target_namespace",
                        XmlTrainingDataConfiguration.builder().targetNamespace(TAGS_NAMESPACE).build()
                ),
                new WrittenMixedDocumentParameters(
                        "custom_root",
                        XmlTrainingDataConfiguration.builder().rootElementName("AddressCollection").build()
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void validate__writtenMixedDocumentValidates(WrittenMixedDocumentParameters parameters) throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = new XmlTrainingData<>(
                new StringTagProvider(Set.of("Adjective", "Noun"), "Noun"),
                parameters.configuration()
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (var writer = data.writer(output)) {
            writer.write(untagged("123 Main St N/A"));
            writer.write(tagged(brownFox()));
            writer.write(untagged(""));
            writer.write(tagged(lazySleepingDog()));
            writer.write(untagged("  "));
        }
        String emitted = output.toString(StandardCharsets.UTF_8);

        // ACT & ASSERT //
        assertDoesNotThrow(() -> data.validate(inputStream(emitted)));
    }
}
