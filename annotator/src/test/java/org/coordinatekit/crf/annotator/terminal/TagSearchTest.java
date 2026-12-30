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
package org.coordinatekit.crf.annotator.terminal;

import org.coordinatekit.crf.core.StringTagProvider;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.terminal.TagSearch.tagSearch;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TagSearchTest {
    record TagSearchMatchesParameters(String name, List<String> tags, String text, List<String> expectedMatches) {}

    static Stream<TagSearchMatchesParameters> tagSearchMatches() {
        List<String> places = List.of("Stray", "City", "Street");
        List<String> streets = List.of("StreetName", "Street", "StreetType");
        List<String> cases = List.of("Identifier", "ID", "Id");
        return Stream.of(
                new TagSearchMatchesParameters("part_of_a_name", places, "it", List.of("City")),
                new TagSearchMatchesParameters("ignoring_case", places, "RAY", List.of("Stray")),
                new TagSearchMatchesParameters(
                        "several_matches_in_display_order",
                        places,
                        "str",
                        List.of("Stray", "Street")
                ),
                new TagSearchMatchesParameters("no_match", places, "xyz", List.of()),
                new TagSearchMatchesParameters(
                        "full_name_contained_in_other_names",
                        streets,
                        "Street",
                        List.of("Street")
                ),
                new TagSearchMatchesParameters("full_name_in_another_case", streets, "STREET", List.of("Street")),
                new TagSearchMatchesParameters("exact_name_wins_over_a_case_variant", cases, "Id", List.of("Id")),
                new TagSearchMatchesParameters("names_differing_only_by_case", cases, "id", cases)
        );
    }

    @MethodSource
    @ParameterizedTest
    void tagSearchMatches(TagSearchMatchesParameters parameters) {
        // ARRANGE //
        var tagProvider = new StringTagProvider(Set.copyOf(parameters.tags()), parameters.tags().getFirst());

        // ACT //
        TagSearch<String> search = tagSearch(parameters.text(), parameters.tags(), tagProvider);

        // ASSERT //
        assertEquals(parameters.text(), search.text());
        assertEquals(parameters.expectedMatches(), search.matches());
    }

    record TagSearchMatchesEncodedNameParameters(String name, String text, List<String> expectedMatches) {}

    static Stream<TagSearchMatchesEncodedNameParameters> tagSearchMatchesEncodedName() {
        return Stream.of(
                new TagSearchMatchesEncodedNameParameters("encoded_name", "noun", List.of("NN")),
                new TagSearchMatchesEncodedNameParameters("string_value_of_the_tag", "NN", List.of())
        );
    }

    @MethodSource
    @ParameterizedTest
    void tagSearchMatchesEncodedName(TagSearchMatchesEncodedNameParameters parameters) {
        // ARRANGE //
        Map<String, String> names = Map.of("DT", "determiner", "NN", "noun");
        var tagProvider = new StringTagProvider(names.keySet(), "NN") {
            @Override
            public @Nullable String encode(String rawTag) {
                return names.get(rawTag);
            }
        };

        // ACT //
        TagSearch<String> search = tagSearch(parameters.text(), List.of("DT", "NN"), tagProvider);

        // ASSERT //
        assertEquals(parameters.expectedMatches(), search.matches());
    }
}
