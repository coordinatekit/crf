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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EditScreenRendererTest {
    record AppendToParameters(String name, List<EditViewModel.TagRow> tagRows, String expectedScreen) {}

    static Stream<AppendToParameters> appendTo() {
        return Stream.of(
                new AppendToParameters(
                        "tag_rows",
                        List.of(
                                new EditViewModel.TagRow("1", "Adjective", "—"),
                                new EditViewModel.TagRow("2", "Determiner", "—"),
                                new EditViewModel.TagRow("3", "Noun", "—"),
                                new EditViewModel.TagRow("4", "Preposition", "—"),
                                new EditViewModel.TagRow("5", "Unknown", "—"),
                                new EditViewModel.TagRow("6", "Verb", "—")
                        ),
                        """
                                Sequence 1 of 4 (0 accepted, 0 skipped, 4 left)
                                A cat sat on the mat

                                Token 1 of 6: A

                                ##  Tag          Confidence
                                --  -----------  ----------
                                1   Adjective    —
                                2   Determiner   —
                                3   Noun         —
                                4   Preposition  —
                                5   Unknown      —
                                6   Verb         —

                                Enter the number to select the correct tag or C to cancel."""
                ),
                new AppendToParameters("no_tag_rows", List.of(), """
                        Sequence 1 of 4 (0 accepted, 0 skipped, 4 left)
                        A cat sat on the mat

                        Token 1 of 6: A

                        ##  Tag  Confidence
                        --  ---  ----------

                        Enter the number to select the correct tag or C to cancel.""")
        );
    }

    @MethodSource
    @ParameterizedTest
    void appendTo(AppendToParameters parameters) {
        // ARRANGE //
        EditViewModel viewModel = new EditViewModel(
                "Sequence 1 of 4 (0 accepted, 0 skipped, 4 left)",
                "A cat sat on the mat",
                "Token 1 of 6: A",
                parameters.tagRows(),
                "Enter the number to select the correct tag or C to cancel."
        );

        // ACT //
        String output = render(viewModel);

        // ASSERT //
        List<String> lines = AttributedString.stripAnsi(output).lines().map(String::stripTrailing).toList();
        assertEquals(parameters.expectedScreen().lines().toList(), lines);
    }

    private static String render(EditViewModel viewModel) {
        AttributedStringBuilder builder = new AttributedStringBuilder();
        new EditScreenRenderer().appendTo(builder, viewModel);
        return builder.toAttributedString().toAnsi();
    }
}
