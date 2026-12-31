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

import static org.coordinatekit.crf.annotator.terminal.KeyLines.TEXT_KEY_LINE;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TextScreenRendererTest {
    record AppendToParameters(String name, @Nullable String noticeLine, String expectedScreen) {}

    static Stream<AppendToParameters> appendTo() {
        return Stream.of(
                new AppendToParameters("without_a_notice", null, """
                        Sequence 812 of 5,000 (43 accepted, 3 skipped, 14 left)
                        123 Main St Boston

                        Edit the text

                        Enter apply   Ctrl-C cancel"""),
                new AppendToParameters("with_a_notice", "Not applied: The tokenizer found no tokens.", """
                        Sequence 812 of 5,000 (43 accepted, 3 skipped, 14 left)
                        123 Main St Boston

                        Edit the text
                        Not applied: The tokenizer found no tokens.

                        Enter apply   Ctrl-C cancel""")
        );
    }

    @MethodSource
    @ParameterizedTest
    void appendTo(AppendToParameters parameters) {
        // ARRANGE //
        TextScreenViewModel viewModel = new TextScreenViewModel(
                "Sequence 812 of 5,000 (43 accepted, 3 skipped, 14 left)",
                "123 Main St Boston",
                "Edit the text",
                parameters.noticeLine(),
                TEXT_KEY_LINE
        );
        AttributedStringBuilder builder = new AttributedStringBuilder();

        // ACT //
        new TextScreenRenderer().appendTo(builder, viewModel);

        // ASSERT //
        String output = builder.toAttributedString().toAnsi();
        List<String> lines = AttributedString.stripAnsi(output).lines().map(String::stripTrailing).toList();
        assertEquals(parameters.expectedScreen().lines().toList(), lines);
    }
}
