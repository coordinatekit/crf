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

import org.coordinatekit.crf.core.io.TrainingEntry;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.junit.jupiter.api.Assertions.assertEquals;

class EntryFiltersTest {
    private static final List<TrainingEntry<String>> ENTRIES = List.of(
            tagged(words(List.of("Main"), List.of("NN"))),
            untagged("Main"),
            tagged(words(List.of("Elm"), List.of("NN"))),
            untagged("Elm")
    );

    record FiltersParameters(String name, Predicate<TrainingEntry<String>> filter, List<Boolean> expected) {}

    static Stream<FiltersParameters> filters() {
        return Stream.of(
                new FiltersParameters("all", EntryFilters.all(), List.of(true, true, true, true)),
                new FiltersParameters("untagged", EntryFilters.untagged(), List.of(false, true, false, true)),
                new FiltersParameters(
                        "untagged_or_another_rule",
                        EntryFilters.<String>untagged().or(entry -> entry.surface().equals("Main")),
                        List.of(true, true, false, true)
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void filters(FiltersParameters parameters) {
        // ACT //
        List<Boolean> actual = ENTRIES.stream().map(parameters.filter()::test).toList();

        // ASSERT //
        assertEquals(parameters.expected(), actual);
    }
}
