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

import org.coordinatekit.crf.annotator.AnnotatorTestSupport;
import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStringBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SequenceScreenRendererTest {
    private static final String BOLD_YELLOW = AnnotatorTestSupport.boldYellowEscape();

    record AppendToParameters(String name, TaggingViewModel viewModel, String expectedScreen) {}

    static Stream<AppendToParameters> appendTo() {
        List<TaggingViewModel.TokenRow> addressRows = List.of(
                new TaggingViewModel.TokenRow("1", "123", "Number", "0.9912", false, null),
                new TaggingViewModel.TokenRow("2", "Main", "Street", "0.9874", false, null),
                new TaggingViewModel.TokenRow("3", "St", "City", "0.0310", true, "Street (0.9417)"),
                new TaggingViewModel.TokenRow("4", "Boston", "City", "0.9903", false, null)
        );
        String addressHeader = "Sequence 812 of 5,000 (43 accepted, 3 skipped, 14 left)";
        String actionKeys = "A accept   # change tag   E edit text   S skip   U undo   X exit";
        return Stream.of(
                new AppendToParameters(
                        "suggestion_and_total_likelihood",
                        new TaggingViewModel(
                                addressHeader,
                                "123 Main St Boston",
                                addressRows,
                                null,
                                "0.0301",
                                List.of(actionKeys, "FA show all features")
                        ),
                        """
                                Sequence 812 of 5,000 (43 accepted, 3 skipped, 14 left)
                                123 Main St Boston

                                ##  Token   Tag     Confidence  Suggestion
                                --  ------  ------  ----------  ---------------
                                1   123     Number  0.9912
                                2   Main    Street  0.9874
                                3   St      City    0.0310      Street (0.9417)
                                4   Boston  City    0.9903

                                Total likelihood: 0.0301

                                A accept   # change tag   E edit text   S skip   U undo   X exit
                                FA show all features"""
                ),
                new AppendToParameters(
                        "feature_table",
                        new TaggingViewModel(
                                addressHeader,
                                "123 Main St Boston",
                                addressRows,
                                List.of(
                                        new TaggingViewModel.FeatureRow("1", "123", "DIGITS"),
                                        new TaggingViewModel.FeatureRow("2", "Main", "CAPITALIZED"),
                                        new TaggingViewModel.FeatureRow("3", "St", "CAPITALIZED, SHORT"),
                                        new TaggingViewModel.FeatureRow("4", "Boston", "CAPITALIZED")
                                ),
                                "0.0301",
                                List.of(actionKeys, "FA hide features")
                        ),
                        """
                                Sequence 812 of 5,000 (43 accepted, 3 skipped, 14 left)
                                123 Main St Boston

                                ##  Token   Tag     Confidence  Suggestion
                                --  ------  ------  ----------  ---------------
                                1   123     Number  0.9912
                                2   Main    Street  0.9874
                                3   St      City    0.0310      Street (0.9417)
                                4   Boston  City    0.9903

                                ##  Token   Features
                                --  ------  ------------------
                                1   123     DIGITS
                                2   Main    CAPITALIZED
                                3   St      CAPITALIZED, SHORT
                                4   Boston  CAPITALIZED

                                Total likelihood: 0.0301

                                A accept   # change tag   E edit text   S skip   U undo   X exit
                                FA hide features"""
                ),
                new AppendToParameters(
                        "feature_table_without_total_likelihood",
                        new TaggingViewModel(
                                "Sequence 1 of 4 (0 accepted, 0 skipped, 4 left)",
                                "A cat",
                                List.of(
                                        new TaggingViewModel.TokenRow("1", "A", "Unknown", "—", false, null),
                                        new TaggingViewModel.TokenRow("2", "cat", "Unknown", "—", false, null)
                                ),
                                List.of(
                                        new TaggingViewModel.FeatureRow("1", "A", "—"),
                                        new TaggingViewModel.FeatureRow("2", "cat", "—")
                                ),
                                null,
                                List.of(actionKeys, "F hide features")
                        ),
                        """
                                Sequence 1 of 4 (0 accepted, 0 skipped, 4 left)
                                A cat

                                ##  Token  Tag      Confidence
                                --  -----  -------  ----------
                                1   A      Unknown  —
                                2   cat    Unknown  —

                                ##  Token  Features
                                --  -----  --------
                                1   A      —
                                2   cat    —

                                A accept   # change tag   E edit text   S skip   U undo   X exit
                                F hide features"""
                ),
                new AppendToParameters(
                        "no_model_suggestions_or_features",
                        new TaggingViewModel(
                                "Sequence 1 of 4 (0 accepted, 0 skipped, 4 left)",
                                "A cat",
                                List.of(
                                        new TaggingViewModel.TokenRow("1", "A", "Unknown", "—", false, null),
                                        new TaggingViewModel.TokenRow("2", "cat", "Unknown", "—", false, null)
                                ),
                                null,
                                null,
                                List.of(actionKeys)
                        ),
                        """
                                Sequence 1 of 4 (0 accepted, 0 skipped, 4 left)
                                A cat

                                ##  Token  Tag      Confidence
                                --  -----  -------  ----------
                                1   A      Unknown  —
                                2   cat    Unknown  —

                                A accept   # change tag   E edit text   S skip   U undo   X exit"""
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void appendTo(AppendToParameters parameters) {
        // ACT //
        String output = render(parameters.viewModel());

        // ASSERT //
        List<String> lines = AttributedString.stripAnsi(output).lines().map(String::stripTrailing).toList();
        assertEquals(parameters.expectedScreen().lines().toList(), lines);
    }

    @Test
    void appendTo__stylesLowConfidenceRowsOnly() {
        // ARRANGE //
        TaggingViewModel viewModel = new TaggingViewModel(
                "Sequence 1 of 1",
                "The fox",
                List.of(
                        new TaggingViewModel.TokenRow("1", "The", "DT", "0.9000", false, null),
                        new TaggingViewModel.TokenRow("2", "fox", "NN", "0.5000", true, null)
                ),
                null,
                null,
                List.of("KEYS")
        );

        // ACT //
        String output = render(viewModel);

        // ASSERT //
        assertEquals(1, output.lines().filter(line -> line.contains(BOLD_YELLOW)).count());
        assertTrue(
                output.lines().anyMatch(line -> line.contains(BOLD_YELLOW) && line.contains("fox")),
                "expected the low-confidence row to be styled"
        );
    }

    record SurfaceLineParameters(String name, String surfaceLine, List<String> expectedLinesBelowHeader) {}

    static Stream<SurfaceLineParameters> appendTo__surfaceLine() {
        String columns = "##  Token  Tag  Confidence";
        String longSurface = "123 Main Street, ".repeat(10).strip();
        return Stream.of(
                new SurfaceLineParameters("printed_below_the_header", "$5", List.of("$5", "", columns)),
                new SurfaceLineParameters(
                        "printed_in_full_past_the_terminal_width",
                        longSurface,
                        List.of(longSurface, "", columns)
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void appendTo__surfaceLine(SurfaceLineParameters parameters) {
        // ARRANGE //
        TaggingViewModel viewModel = new TaggingViewModel(
                "HEADER",
                parameters.surfaceLine(),
                List.of(new TaggingViewModel.TokenRow("1", "The", "DT", "0.9000", false, null)),
                null,
                null,
                List.of("KEYS")
        );

        // ACT //
        String output = render(viewModel);

        // ASSERT //
        List<String> lines = AttributedString.stripAnsi(output).lines().map(String::stripTrailing).toList();
        assertEquals("HEADER", lines.getFirst());
        assertEquals(
                parameters.expectedLinesBelowHeader(),
                lines.subList(1, 1 + parameters.expectedLinesBelowHeader().size())
        );
    }

    private static String render(TaggingViewModel viewModel) {
        AttributedStringBuilder builder = new AttributedStringBuilder();
        new SequenceScreenRenderer(30).appendTo(builder, viewModel, 80);
        return builder.toAttributedString().toAnsi();
    }
}
