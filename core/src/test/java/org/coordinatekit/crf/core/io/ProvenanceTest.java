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

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProvenanceTest {
    private static final ProvenanceSource FIRST = ProvenanceSource.builder("first").build();
    private static final ProvenanceSource SECOND = ProvenanceSource.builder("second").build();

    @SuppressWarnings({"DataFlowIssue", "NullAway"})
    @Test
    void addSource__nullThrows() {
        // ARRANGE //
        Executable action = () -> Provenance.builder().addSource(null);

        // ACT //
        NullPointerException exception = assertThrows(NullPointerException.class, action);

        // ASSERT //
        assertEquals("source may not be null", exception.getMessage());
    }

    @Test
    void builder__emptyIsLegal() {
        // ACT //
        Provenance provenance = Provenance.builder().build();

        // ASSERT //
        assertTrue(provenance.sources().isEmpty());
        assertNull(provenance.notes());
    }

    record BuilderExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    static Stream<BuilderExceptionParameters> builder__exception() {
        Stream<BuilderExceptionParameters> forbidden = IntStream.of(0x0, 0x1, 0x1F, 0xD800, 0xDFFF, 0xFFFE, 0xFFFF)
                .mapToObj(
                        codePoint -> rejectedNotes(
                                String.format("notes_U+%04X", codePoint),
                                "a" + Character.toString(codePoint) + "b",
                                String.format("U+%04X at index 1", codePoint)
                        )
                );
        return Stream.concat(
                forbidden,
                Stream.of(rejectedNotes("index_counts_into_input", "  a\r\nb" + (char) 0x1, "U+0001 at index 6"))
        );
    }

    @MethodSource
    @ParameterizedTest
    void builder__exception(BuilderExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    record NotesParameters(String name, @Nullable String input, @Nullable String expected) {}

    static Stream<NotesParameters> builder__notes() {
        return Stream.of(
                new NotesParameters("null_stays_null", null, null),
                new NotesParameters("blank_becomes_null", " \n\t ", null),
                new NotesParameters("ends_stripped", "\n  Tagged by hand. \n", "Tagged by hand."),
                new NotesParameters("interior_kept", "line one\n    line  two", "line one\n    line  two"),
                new NotesParameters("crlf_normalized", "a\r\nb", "a\nb"),
                new NotesParameters("cr_normalized", "a\rb", "a\nb"),
                new NotesParameters("cr_before_crlf_normalized", "a\r\r\nb", "a\n\nb"),
                new NotesParameters("stripped_form_feed_accepted", "a\f", "a"),
                new NotesParameters("only_form_feed_becomes_null", "\f", null)
        );
    }

    @MethodSource
    @ParameterizedTest
    void builder__notes(NotesParameters parameters) {
        // ACT //
        Provenance provenance = Provenance.builder().notes(parameters.input()).build();

        // ASSERT //
        assertEquals(parameters.expected(), provenance.notes());
    }

    record NotesAcceptedParameters(String name, int codePoint) {}

    static Stream<NotesAcceptedParameters> builder__notesAcceptsAllowedCharacters() {
        return IntStream.of(0x9, 0x20, 0xD7FF, 0xE000, 0xFFFD, 0x10000, 0x10FFFF)
                .mapToObj(codePoint -> new NotesAcceptedParameters(String.format("U+%04X", codePoint), codePoint));
    }

    @MethodSource
    @ParameterizedTest
    void builder__notesAcceptsAllowedCharacters(NotesAcceptedParameters parameters) {
        // ARRANGE //
        String input = "a" + Character.toString(parameters.codePoint()) + "b";

        // ACT //
        Provenance provenance = Provenance.builder().notes(input).build();

        // ASSERT //
        assertEquals(input, provenance.notes());
    }

    record EqualsParameters(String name, Provenance other) {}

    static Stream<EqualsParameters> equals__differing() {
        return Stream.of(
                new EqualsParameters("notes", Provenance.builder().addSource(FIRST).addSource(SECOND).build()),
                new EqualsParameters("sources", Provenance.builder().addSource(FIRST).notes("n").build()),
                new EqualsParameters(
                        "source_order",
                        Provenance.builder().addSource(SECOND).addSource(FIRST).notes("n").build()
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void equals__differing(EqualsParameters parameters) {
        // ACT & ASSERT //
        assertNotEquals(sample(), parameters.other());
    }

    @Test
    void equals__equalValues() {
        // ACT & ASSERT //
        assertEquals(sample(), sample());
        assertEquals(sample().hashCode(), sample().hashCode());
        assertNotEquals(sample(), new Object());
    }

    private static BuilderExceptionParameters rejectedNotes(String name, String notes, String where) {
        return new BuilderExceptionParameters(
                name,
                () -> Provenance.builder().notes(notes),
                IllegalArgumentException.class,
                "notes may not contain " + where + ", which XML does not allow"
        );
    }

    private static Provenance sample() {
        return Provenance.builder().addSource(FIRST).addSource(SECOND).notes("n").build();
    }

    @Test
    void sources__keepsOrderAndIsUnaffectedByLaterAdds() {
        // ARRANGE //
        Provenance.Builder builder = Provenance.builder().addSource(FIRST);
        Provenance provenance = builder.build();

        // ACT //
        builder.addSource(SECOND);

        // ASSERT //
        assertEquals(List.of(FIRST), provenance.sources());
        assertEquals(List.of(FIRST, SECOND), builder.build().sources());
    }

    @Test
    void sources__unmodifiable() {
        // ARRANGE //
        List<ProvenanceSource> sources = sample().sources();

        // ACT & ASSERT //
        assertThrows(UnsupportedOperationException.class, () -> sources.add(FIRST));
    }

    @Test
    void toString__listsValues() {
        // ACT //
        String actual = Provenance.builder().notes("n").build().toString();

        // ASSERT //
        assertEquals("Provenance[notes=n, sources=[]]", actual);
    }
}
