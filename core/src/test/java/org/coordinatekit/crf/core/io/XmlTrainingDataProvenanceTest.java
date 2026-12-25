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
import org.coordinatekit.crf.core.UncheckedCrfException;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.DOCTYPE_DOCUMENT;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.assertBrownFox;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.assertContainsBrownFoxThenLazyDog;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.assertMessageContains;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.brownFox;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.lazySleepingDog;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class XmlTrainingDataProvenanceTest {
    private static final String ROOT_OPEN = "<crf:Collection xmlns:crf=\"https://coordinatekit.org/schema/crf/training-data\">";

    private static final String SEQUENCE = "<crf:Sequence><Adjective>Brown</Adjective><Noun>Fox</Noun></crf:Sequence>";

    @TempDir
    Path temporaryDirectory;

    @Test
    void appendingWriter__fileWithContentThrowsAndIsUnchanged() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = data();
        Path file = temporaryDirectory.resolve("training.xml");
        try (var writer = data.appendingWriter(file)) {
            writer.write(brownFox());
        }
        byte[] before = Files.readAllBytes(file);

        // ACT //
        IOException exception = assertThrows(IOException.class, () -> data.appendingWriter(file, fullProvenance()));

        // ASSERT //
        assertMessageContains(exception, "already has content", file.toString());
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test
    void appendingWriter__withoutProvenancePreservesHeader() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = data();
        Path file = temporaryDirectory.resolve("training.xml");
        try (var writer = data.appendingWriter(file, fullProvenance())) {
            writer.write(brownFox());
        }

        // ACT //
        try (var writer = data.appendingWriter(file)) {
            writer.write(lazySleepingDog());
        }

        // ASSERT //
        assertEquals(Optional.of(fullProvenance()), data.readProvenance(file));
        assertContainsBrownFoxThenLazyDog(file, data);
        assertDoesNotThrow(() -> data.validate(file));
    }

    record AppendingWriterNewFileParameters(String name, boolean createEmptyFile) {}

    static Stream<AppendingWriterNewFileParameters> appendingWriter__writesHeaderToNewFile() {
        return Stream.of(
                new AppendingWriterNewFileParameters("missing_file", false),
                new AppendingWriterNewFileParameters("empty_file", true)
        );
    }

    @MethodSource
    @ParameterizedTest
    void appendingWriter__writesHeaderToNewFile(AppendingWriterNewFileParameters parameters) throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = data();
        Path file = temporaryDirectory.resolve("training.xml");
        if (parameters.createEmptyFile()) {
            Files.createFile(file);
        }

        // ACT //
        try (var writer = data.appendingWriter(file, fullProvenance())) {
            writer.write(brownFox());
        }

        // ASSERT //
        assertEquals(Optional.of(fullProvenance()), data.readProvenance(file));
        assertDoesNotThrow(() -> data.validate(file));
    }

    private static XmlTrainingData<String> data() {
        return new XmlTrainingData<>(new StringTagProvider(Set.of("Adjective", "Noun"), "Noun"));
    }

    private static String document(String body) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + ROOT_OPEN + body + "</crf:Collection>\n";
    }

    private static Provenance fullProvenance() {
        return Provenance.builder()
                .addSource(
                        ProvenanceSource.builder("County open data portal, street addresses")
                                .license("CC-BY-4.0")
                                .location("https://data.example.gov/addresses")
                                .retrieved(LocalDate.of(2026, 11, 2))
                                .build()
                )
                .notes("Tagged by hand; units normalized before tagging.")
                .build();
    }

    private static ByteArrayInputStream inputStream(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    private static MalformedParameters malformed(String name, String headerContent, String expectedFragment) {
        return new MalformedParameters(
                name,
                document("<crf:Provenance>" + headerContent + "</crf:Provenance>"),
                expectedFragment
        );
    }

    @Test
    void read__sameSequencesWithAndWithoutHeader() {
        // ARRANGE //
        XmlTrainingData<String> data = data();
        String header = "<crf:Provenance><crf:Source><crf:Name>Portal</crf:Name></crf:Source>"
                + "<crf:Notes>n</crf:Notes></crf:Provenance>";

        // ACT //
        List<TrainingSequence<String>> withHeader;
        List<TrainingSequence<String>> withoutHeader;
        try (var sequences = data.read(inputStream(document(header + SEQUENCE)))) {
            withHeader = sequences.toList();
        }
        try (var sequences = data.read(inputStream(document(SEQUENCE)))) {
            withoutHeader = sequences.toList();
        }

        // ASSERT //
        assertEquals(1, withHeader.size());
        assertBrownFox(withHeader.getFirst());
        assertEquals(withoutHeader.getFirst().segments(), withHeader.getFirst().segments());
    }

    @Test
    void readProvenance__leavesInputStreamOpen() {
        // ARRANGE //
        boolean[] closed = {false};
        var input = new FilterInputStream(inputStream(document(""))) {
            @Override
            public void close() throws IOException {
                closed[0] = true;
                super.close();
            }
        };

        // ACT //
        data().readProvenance(input);

        // ASSERT //
        assertFalse(closed[0], "the caller owns the input stream");
    }

    record MalformedParameters(String name, String xml, String expectedFragment) {}

    static Stream<MalformedParameters> readProvenance__malformed() {
        return Stream.of(
                malformed("unknown_header_element", "<crf:Author>a</crf:Author>", "unknown element 'Author'"),
                malformed(
                        "unknown_source_element",
                        "<crf:Source><crf:Name>a</crf:Name><crf:Url>u</crf:Url></crf:Source>",
                        "unknown element 'Url'"
                ),
                malformed(
                        "duplicate_notes",
                        "<crf:Notes>a</crf:Notes><crf:Notes>b</crf:Notes>",
                        "duplicate element 'Notes'"
                ),
                malformed("duplicate_blank_notes", "<crf:Notes/><crf:Notes>b</crf:Notes>", "duplicate element 'Notes'"),
                malformed(
                        "duplicate_name",
                        "<crf:Source><crf:Name>a</crf:Name><crf:Name>b</crf:Name></crf:Source>",
                        "duplicate element 'Name'"
                ),
                malformed(
                        "duplicate_license",
                        "<crf:Source><crf:Name>a</crf:Name><crf:License/><crf:License>b</crf:License></crf:Source>",
                        "duplicate element 'License'"
                ),
                malformed("missing_name", "<crf:Source><crf:License>CC0</crf:License></crf:Source>", "'Name'"),
                malformed("blank_name", "<crf:Source><crf:Name>  </crf:Name></crf:Source>", "'Name'"),
                malformed(
                        "nested_child_in_name",
                        "<crf:Source><crf:Name>a<b/></crf:Name></crf:Source>",
                        "element 'Name' must contain only text"
                ),
                malformed(
                        "nested_child_in_notes",
                        "<crf:Notes>a<crf:Excluded>x</crf:Excluded></crf:Notes>",
                        "element 'Notes' must contain only text"
                ),
                malformed(
                        "unparseable_date",
                        "<crf:Source><crf:Name>a</crf:Name><crf:Retrieved>2026-13-40</crf:Retrieved></crf:Source>",
                        "element 'Retrieved' is not a date: '2026-13-40'"
                ),
                new MalformedParameters(
                        "truncated_inside_header",
                        ROOT_OPEN + "<crf:Provenance><crf:Source><crf:Name>a</crf:Name>",
                        "XML"
                ),
                new MalformedParameters("doctype", DOCTYPE_DOCUMENT, "DOCTYPE")
        );
    }

    @MethodSource
    @ParameterizedTest
    void readProvenance__malformed(MalformedParameters parameters) {
        // ARRANGE //
        XmlTrainingData<String> data = data();

        // ACT //
        UncheckedCrfException exception = assertThrows(
                UncheckedCrfException.class,
                () -> data.readProvenance(inputStream(parameters.xml()))
        );

        // ASSERT //
        assertMessageContains(exception, parameters.expectedFragment());
    }

    record ReadProvenanceParameters(String name, String xml, @Nullable Provenance expected) {}

    static Stream<ReadProvenanceParameters> readProvenance__reads() {
        Provenance minimal = Provenance.builder().addSource(ProvenanceSource.builder("Portal").build()).build();
        Provenance empty = Provenance.builder().build();
        String minimalHeader = "<crf:Provenance><crf:Source><crf:Name>Portal</crf:Name></crf:Source></crf:Provenance>";
        return Stream.of(
                new ReadProvenanceParameters("full", document("""

                            <!-- added by hand -->
                            <crf:Provenance>
                                <crf:Source>
                                    <crf:Name>County open data portal, street addresses</crf:Name>
                                    <crf:Location>https://data.example.gov/addresses</crf:Location>
                                    <crf:License>CC-BY-4.0</crf:License>
                                    <crf:Retrieved>2026-11-02</crf:Retrieved>
                                </crf:Source>
                                <crf:Notes>Tagged by hand; units normalized before tagging.</crf:Notes>
                            </crf:Provenance>
                        """ + SEQUENCE), fullProvenance()),
                new ReadProvenanceParameters("minimal", document(minimalHeader + SEQUENCE), minimal),
                new ReadProvenanceParameters("empty_element", document("<crf:Provenance/>"), empty),
                new ReadProvenanceParameters("absent", document(SEQUENCE), null),
                new ReadProvenanceParameters("empty_collection", document(""), null),
                new ReadProvenanceParameters("not_first_child", document(SEQUENCE + minimalHeader), null),
                new ReadProvenanceParameters(
                        "no_namespace",
                        "<Collection><Provenance><Source><Name>Portal</Name></Source></Provenance></Collection>",
                        minimal
                ),
                new ReadProvenanceParameters(
                        "offset_date",
                        document(
                                "<crf:Provenance><crf:Source><crf:Name>Portal</crf:Name>"
                                        + "<crf:Retrieved>2026-11-02Z</crf:Retrieved></crf:Source></crf:Provenance>"
                        ),
                        Provenance.builder()
                                .addSource(
                                        ProvenanceSource.builder("Portal").retrieved(LocalDate.of(2026, 11, 2)).build()
                                )
                                .build()
                ),
                new ReadProvenanceParameters(
                        "blank_optional_values",
                        document(
                                "<crf:Provenance><crf:Source><crf:Name> Portal </crf:Name><crf:License> </crf:License>"
                                        + "<crf:Retrieved/></crf:Source><crf:Notes/></crf:Provenance>"
                        ),
                        minimal
                ),
                new ReadProvenanceParameters(
                        "any_child_order",
                        document(
                                "<crf:Provenance><crf:Notes>n</crf:Notes><crf:Source><crf:License>l</crf:License>"
                                        + "<crf:Name>Portal</crf:Name></crf:Source></crf:Provenance>"
                        ),
                        Provenance.builder()
                                .addSource(ProvenanceSource.builder("Portal").license("l").build())
                                .notes("n")
                                .build()
                ),
                new ReadProvenanceParameters(
                        "cdata_and_comment_in_text",
                        document(
                                "<crf:Provenance><crf:Notes>a<!-- c --><![CDATA[ <b> ]]>d</crf:Notes></crf:Provenance>"
                        ),
                        Provenance.builder().notes("a <b> d").build()
                ),
                new ReadProvenanceParameters("missing_close_tag", ROOT_OPEN + minimalHeader, minimal),
                new ReadProvenanceParameters("unread_malformed_tail", ROOT_OPEN + minimalHeader + "<<<", minimal)
        );
    }

    @MethodSource
    @ParameterizedTest
    void readProvenance__reads(ReadProvenanceParameters parameters) {
        // ACT //
        Optional<Provenance> actual = data().readProvenance(inputStream(parameters.xml()));

        // ASSERT //
        assertEquals(Optional.ofNullable(parameters.expected()), actual);
    }

    private static Provenance specialCharacterProvenance() {
        return Provenance.builder()
                .addSource(
                        ProvenanceSource.builder("Research & Development <internal>")
                                .location("https://example.org/data?a=1&b=2")
                                .build()
                )
                .addSource(ProvenanceSource.builder("Second \"quoted\" source").license("CC0").build())
                .notes("First line & <second>\n\n    Indented third line ]]> done")
                .build();
    }

    @Test
    void writer__emptyProvenanceRoundTrips() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = data();
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        // ACT //
        data.writer(output, Provenance.builder().build()).close();

        // ASSERT //
        String emitted = output.toString(StandardCharsets.UTF_8);
        assertEquals(Optional.of(Provenance.builder().build()), data.readProvenance(inputStream(emitted)));
        assertDoesNotThrow(() -> data.validate(inputStream(emitted)));
    }

    @Test
    void writer__formatsHeaderAndOmitsNullValues() throws IOException {
        // ARRANGE //
        Provenance provenance = Provenance.builder()
                .addSource(ProvenanceSource.builder("Portal").retrieved(LocalDate.of(2026, 11, 2)).build())
                .notes("n")
                .build();
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        // ACT //
        try (var writer = data().writer(output, provenance)) {
            writer.write(brownFox());
        }

        // ASSERT //
        assertEquals("""
                <?xml version="1.0" encoding="UTF-8"?>
                <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                    <crf:Provenance>
                        <crf:Source>
                            <crf:Name>Portal</crf:Name>
                            <crf:Retrieved>2026-11-02</crf:Retrieved>
                        </crf:Source>
                        <crf:Notes>n</crf:Notes>
                    </crf:Provenance>
                    <crf:Sequence><Adjective>Brown</Adjective><Noun>Fox</Noun></crf:Sequence>
                </crf:Collection>
                """, output.toString(StandardCharsets.UTF_8));
    }

    @Test
    void writer__roundTrips() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = data();
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        // ACT //
        try (var writer = data.writer(output, specialCharacterProvenance())) {
            writer.write(brownFox());
        }

        // ASSERT //
        String emitted = output.toString(StandardCharsets.UTF_8);
        assertEquals(Optional.of(specialCharacterProvenance()), data.readProvenance(inputStream(emitted)));
        assertDoesNotThrow(() -> data.validate(inputStream(emitted)));
    }

    @Test
    void writer__roundTripsThroughAppendingWriter() throws IOException {
        // ARRANGE //
        XmlTrainingData<String> data = data();
        Path file = temporaryDirectory.resolve("training.xml");

        // ACT //
        try (var writer = data.appendingWriter(file, specialCharacterProvenance())) {
            writer.write(brownFox());
        }

        // ASSERT //
        assertEquals(Optional.of(specialCharacterProvenance()), data.readProvenance(file));
        assertDoesNotThrow(() -> data.validate(file));
    }
}
