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

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

class TokenMismatchExceptionTest {
    record MessageParameters(
            String name,
            TrainingSequence<String> stored,
            List<String> taggerTokens,
            String expectedSurface,
            String expectedDifference,
            String expectedAdvice
    ) {}

    static Stream<MessageParameters> message() {
        String retokenize = "Retokenize the file first.";
        return Stream.of(
                new MessageParameters(
                        "first_of_several_differences",
                        words(List.of("123", "Main St"), List.of("NN", "NN")),
                        List.of("123", "Main", "St"),
                        "`123 Main St`",
                        "first at token 2. Stored: `Main St`. Model: `Main`.",
                        retokenize
                ),
                new MessageParameters(
                        "model_is_shorter",
                        words(List.of("a", "b"), List.of("NN", "NN")),
                        List.of("a"),
                        "`a b`",
                        "first at token 2. Stored: `b`. Model: none.",
                        retokenize
                ),
                new MessageParameters(
                        "stored_is_shorter",
                        words(List.of("a b"), List.of("NN")),
                        List.of("a b", "c"),
                        "`a b`",
                        "first at token 2. Stored: none. Model: `c`.",
                        retokenize
                ),
                new MessageParameters(
                        "single_token_without_excluded_text",
                        words(List.of("$5"), List.of("NN")),
                        List.of("$", "5"),
                        "`$5`",
                        "first at token 1. Stored: `$5`. Model: `$`.",
                        retokenize
                ),
                new MessageParameters(
                        "unspaced",
                        TrainingSequence.ofSegments(List.of(token("NN", "$"), token("NN", "5"))),
                        List.of("$5"),
                        "`$5`",
                        "first at token 1. Stored: `$`. Model: `$5`.",
                        "The stored sequence has no text between its tokens. Check that the file kept its spacing,"
                                + " then retokenize it."
                ),
                new MessageParameters(
                        "line_breaks_are_escaped",
                        words(List.of("a\r\nb"), List.of("NN")),
                        List.of("a", "b"),
                        "`a\\u000D\\u000Ab`",
                        "first at token 1. Stored: `a\\u000D\\u000Ab`. Model: `a`.",
                        retokenize
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void message(MessageParameters parameters) {
        // ACT //
        var actual = new TokenMismatchException(parameters.stored(), parameters.taggerTokens());

        // ASSERT //
        assertEquals(
                "The model splits the stored sequence " + parameters.expectedSurface() + " into other tokens, "
                        + parameters.expectedDifference() + " " + parameters.expectedAdvice(),
                actual.getMessage()
        );
    }
}
