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

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TokenizerMismatchExceptionTest {
    record MessageParameters(
            String name,
            List<String> tokenizerTokens,
            List<String> taggerTokens,
            int expectedPosition,
            String expectedTokenizerToken,
            String expectedTaggerToken
    ) {}

    static Stream<MessageParameters> message() {
        return Stream.of(
                new MessageParameters("comma_inside_token", List.of("a, b"), List.of("a", "b"), 1, "`a, b`", "`a`"),
                new MessageParameters(
                        "first_of_several_differences",
                        List.of("a", "b", "c"),
                        List.of("a", "x", "y"),
                        2,
                        "`b`",
                        "`x`"
                ),
                new MessageParameters("model_is_shorter", List.of("a", "b"), List.of("a"), 2, "`b`", "none"),
                new MessageParameters("tokenizer_is_shorter", List.of("a"), List.of("a", "b"), 2, "none", "`b`"),
                new MessageParameters(
                        "line_breaks_are_escaped",
                        List.of("a\r\nb"),
                        List.of("a\u2028$"),
                        1,
                        "`a\\u000D\\u000Ab`",
                        "`a\\u2028$`"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void message(MessageParameters parameters) {
        // ACT //
        var actual = new TokenizerMismatchException(7, parameters.tokenizerTokens(), parameters.taggerTokens());

        // ASSERT //
        assertEquals(
                "The tokenizer and the model split sequence 7 differently, first at token "
                        + parameters.expectedPosition() + ". Tokenizer: " + parameters.expectedTokenizerToken()
                        + ". Model: " + parameters.expectedTaggerToken()
                        + ". Use the tokenizer that the model was trained with.",
                actual.getMessage()
        );
    }
}
