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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.LocalDate;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProvenanceSourceTest {
    record BuilderExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    @SuppressWarnings({"DataFlowIssue", "NullAway"})
    static Stream<BuilderExceptionParameters> builder__exception() {
        return Stream.of(
                new BuilderExceptionParameters(
                        "blank_name",
                        () -> ProvenanceSource.builder("  \t\n "),
                        IllegalArgumentException.class,
                        "name may not be blank"
                ),
                new BuilderExceptionParameters(
                        "empty_name",
                        () -> ProvenanceSource.builder(""),
                        IllegalArgumentException.class,
                        "name may not be blank"
                ),
                new BuilderExceptionParameters(
                        "null_name",
                        () -> ProvenanceSource.builder(null),
                        NullPointerException.class,
                        "name may not be null"
                )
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

    @Test
    void builder__optionalValuesDefaultToNull() {
        // ACT //
        ProvenanceSource source = ProvenanceSource.builder("Portal").build();

        // ASSERT //
        assertEquals("Portal", source.name());
        assertNull(source.license());
        assertNull(source.location());
        assertNull(source.retrieved());
    }

    @Test
    void builder__storesConfiguredValues() {
        // ACT //
        ProvenanceSource source = fullSource().build();

        // ASSERT //
        assertEquals("Portal", source.name());
        assertEquals("CC-BY-4.0", source.license());
        assertEquals("https://example.org/data", source.location());
        assertEquals(LocalDate.of(2026, 11, 2), source.retrieved());
    }

    record BuilderStringsParameters(String name, String input, String expectedName, String expectedOptional) {}

    static Stream<BuilderStringsParameters> builder__stripsEnds() {
        return Stream.of(
                new BuilderStringsParameters("surrounding_whitespace", "  Portal \n", "Portal", "Portal"),
                new BuilderStringsParameters("interior_whitespace_kept", " a  b\nc ", "a  b\nc", "a  b\nc")
        );
    }

    @MethodSource
    @ParameterizedTest
    void builder__stripsEnds(BuilderStringsParameters parameters) {
        // ACT //
        ProvenanceSource source = ProvenanceSource.builder(parameters.input())
                .license(parameters.input())
                .location(parameters.input())
                .build();

        // ASSERT //
        assertEquals(parameters.expectedName(), source.name());
        assertEquals(parameters.expectedOptional(), source.license());
        assertEquals(parameters.expectedOptional(), source.location());
    }

    @Test
    void builder__turnsBlankOptionalValuesIntoNull() {
        // ACT //
        ProvenanceSource source = fullSource().license("   ").location("").build();

        // ASSERT //
        assertNull(source.license());
        assertNull(source.location());
    }

    @Test
    void equals__differingName() {
        // ACT & ASSERT //
        assertNotEquals(ProvenanceSource.builder("a").build(), ProvenanceSource.builder("b").build());
    }

    record EqualsParameters(String name, UnaryOperator<ProvenanceSource.Builder> change) {}

    static Stream<EqualsParameters> equals__differingValue() {
        return Stream.of(
                new EqualsParameters("license", builder -> builder.license("CC0")),
                new EqualsParameters("location", builder -> builder.location(null)),
                new EqualsParameters("retrieved", builder -> builder.retrieved(LocalDate.of(2025, 1, 1)))
        );
    }

    @MethodSource
    @ParameterizedTest
    void equals__differingValue(EqualsParameters parameters) {
        // ARRANGE //
        ProvenanceSource original = fullSource().build();

        // ACT //
        ProvenanceSource changed = parameters.change().apply(fullSource()).build();

        // ASSERT //
        assertNotEquals(original, changed);
    }

    @Test
    void equals__equalValues() {
        // ARRANGE //
        ProvenanceSource first = fullSource().build();
        ProvenanceSource second = fullSource().build();

        // ACT & ASSERT //
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, new Object());
    }

    private static ProvenanceSource.Builder fullSource() {
        return ProvenanceSource.builder("Portal")
                .license("CC-BY-4.0")
                .location("https://example.org/data")
                .retrieved(LocalDate.of(2026, 11, 2));
    }

    @Test
    void toString__listsValues() {
        // ACT //
        String actual = fullSource().build().toString();

        // ASSERT //
        assertEquals(
                "ProvenanceSource[license=CC-BY-4.0, location=https://example.org/data, name=Portal, "
                        + "retrieved=2026-11-02]",
                actual
        );
    }
}
