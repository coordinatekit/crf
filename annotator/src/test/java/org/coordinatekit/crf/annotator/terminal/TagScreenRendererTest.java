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

import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStringBuilder;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TagScreenRendererTest {
    record AppendToParameters(
            String name,
            @Nullable String noticeLine,
            List<TagScreenViewModel.TagRow> tagRows,
            String keyLine,
            String expectedScreen
    ) {}

    static Stream<AppendToParameters> appendTo() {
        List<TagScreenViewModel.TagRow> allRows = List.of(
                new TagScreenViewModel.TagRow("1", "Street", "0.9417"),
                new TagScreenViewModel.TagRow("2", "City", "0.0581"),
                new TagScreenViewModel.TagRow("3", "Stray", "—")
        );
        return Stream.of(
                new AppendToParameters("full_list", null, allRows, "# select tag   text find tag   Ctrl-C cancel", """
                        Sequence 812 of 5,000 (43 accepted, 3 skipped, 14 left)
                        123 Main St Boston

                        Token 3 of 4: St
                        Current tag: City

                        ##  Tag     Confidence
                        --  ------  ----------
                        1   Street  0.9417
                        2   City    0.0581
                        3   Stray   —

                        # select tag   text find tag   Ctrl-C cancel"""),
                new AppendToParameters(
                        "filtered_list_with_gaps_in_the_numbers",
                        "Tags matching \"str\"",
                        List.of(allRows.get(0), allRows.get(2)),
                        "# select tag   text find tag   Enter show all   Ctrl-C cancel",
                        """
                                Sequence 812 of 5,000 (43 accepted, 3 skipped, 14 left)
                                123 Main St Boston

                                Token 3 of 4: St
                                Current tag: City
                                Tags matching "str"

                                ##  Tag     Confidence
                                --  ------  ----------
                                1   Street  0.9417
                                3   Stray   —

                                # select tag   text find tag   Enter show all   Ctrl-C cancel"""
                ),
                new AppendToParameters(
                        "no_match",
                        "No tags match \"xyz\"",
                        allRows,
                        "# select tag   text find tag   Ctrl-C cancel",
                        """
                                Sequence 812 of 5,000 (43 accepted, 3 skipped, 14 left)
                                123 Main St Boston

                                Token 3 of 4: St
                                Current tag: City
                                No tags match "xyz"

                                ##  Tag     Confidence
                                --  ------  ----------
                                1   Street  0.9417
                                2   City    0.0581
                                3   Stray   —

                                # select tag   text find tag   Ctrl-C cancel"""
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void appendTo(AppendToParameters parameters) {
        // ARRANGE //
        TagScreenViewModel viewModel = new TagScreenViewModel(
                "Sequence 812 of 5,000 (43 accepted, 3 skipped, 14 left)",
                "123 Main St Boston",
                "Token 3 of 4: St",
                "Current tag: City",
                parameters.noticeLine(),
                parameters.tagRows(),
                parameters.keyLine()
        );

        // ACT //
        String output = render(viewModel);

        // ASSERT //
        List<String> lines = AttributedString.stripAnsi(output).lines().map(String::stripTrailing).toList();
        assertEquals(parameters.expectedScreen().lines().toList(), lines);
    }

    private static String render(TagScreenViewModel viewModel) {
        AttributedStringBuilder builder = new AttributedStringBuilder();
        new TagScreenRenderer().appendTo(builder, viewModel);
        return builder.toAttributedString().toAnsi();
    }
}
