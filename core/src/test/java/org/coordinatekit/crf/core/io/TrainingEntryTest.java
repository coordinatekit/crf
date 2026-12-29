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

import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;
import java.util.stream.Stream;

import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.brownFoxWithExcluded;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TrainingEntryTest {
    record FactoryExceptionParameters(String name, Executable action, String expectedMessage) {}

    @SuppressWarnings({"DataFlowIssue", "NullAway"})
    static Stream<FactoryExceptionParameters> factory__exception() {
        return Stream.of(
                new FactoryExceptionParameters("tagged_null", () -> tagged(null), "sequence may not be null"),
                new FactoryExceptionParameters("untagged_null", () -> untagged(null), "text may not be null")
        );
    }

    @MethodSource
    @ParameterizedTest
    void factory__exception(FactoryExceptionParameters parameters) {
        // ACT //
        NullPointerException exception = assertThrows(NullPointerException.class, parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    @Test
    void tagged__holdsSequence() {
        // ARRANGE //
        TrainingSequence<String> sequence = brownFoxWithExcluded();

        // ACT //
        TrainingEntry<String> entry = tagged(sequence);

        // ASSERT //
        assertSame(sequence, entry.sequence().orElseThrow());
        assertEquals("Brown Fox!", entry.surface());
    }

    @ParameterizedTest
    @ValueSource(strings = {"123 Main St N/A", "  padded  ", ""})
    void untagged__holdsText(String text) {
        // ACT //
        TrainingEntry<String> entry = untagged(text);

        // ASSERT //
        assertEquals(Optional.empty(), entry.sequence());
        assertEquals(text, entry.surface());
    }
}
