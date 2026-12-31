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

import org.coordinatekit.crf.annotator.AnnotatorTestSupport.PunctuationTokenizer;
import org.coordinatekit.crf.core.preprocessing.Segments;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.preprocessing.Tokenizer;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TextEditTest {
    /** Expected positions list the previous position of each edited token, or -1 for none. */
    record KeptPositionsParameters(
            String name,
            Tokenizer tokenizer,
            String previous,
            String edited,
            List<Integer> expectedPositions
    ) {}

    static Stream<KeptPositionsParameters> keptPositions() {
        Tokenizer whitespace = new WhitespaceTokenizer();
        Tokenizer punctuation = new PunctuationTokenizer();
        return Stream.of(
                new KeptPositionsParameters("unchanged", whitespace, "123 Main St", "123 Main St", List.of(0, 1, 2)),
                new KeptPositionsParameters(
                        "change_at_the_start",
                        whitespace,
                        "12 Main St",
                        "99 Main St",
                        List.of(-1, 1, 2)
                ),
                new KeptPositionsParameters(
                        "change_in_the_middle",
                        whitespace,
                        "123 Main St",
                        "123 Oak St",
                        List.of(0, -1, 2)
                ),
                new KeptPositionsParameters(
                        "change_at_the_end",
                        whitespace,
                        "123 Main St",
                        "123 Main Rd",
                        List.of(0, 1, -1)
                ),
                new KeptPositionsParameters(
                        "insertion",
                        whitespace,
                        "123 Main St",
                        "123 North Main St",
                        List.of(0, -1, 1, 2)
                ),
                new KeptPositionsParameters(
                        "deletion",
                        whitespace,
                        "123 North Main St",
                        "123 Main St",
                        List.of(0, 2, 3)
                ),
                new KeptPositionsParameters(
                        "repeated_word_deleted",
                        whitespace,
                        "a the the b",
                        "a the b",
                        List.of(0, 1, 3)
                ),
                new KeptPositionsParameters(
                        "repeated_text_does_not_count_twice",
                        whitespace,
                        "a a",
                        "a a a",
                        List.of(0, 1, -1)
                ),
                new KeptPositionsParameters("tokens_joined", whitespace, "123 Main St", "123 MainSt", List.of(0, -1)),
                new KeptPositionsParameters("token_split", whitespace, "123 MainSt", "123 Main St", List.of(0, -1, -1)),
                new KeptPositionsParameters(
                        "character_added_after_a_token",
                        whitespace,
                        "123 Main St",
                        "123 Mains St",
                        List.of(0, -1, 2)
                ),
                new KeptPositionsParameters(
                        "character_added_before_a_token",
                        whitespace,
                        "123 Main St",
                        "123 EMain St",
                        List.of(0, -1, 2)
                ),
                new KeptPositionsParameters(
                        "punctuation_added_after_a_token",
                        punctuation,
                        "Main St",
                        "Main, St",
                        List.of(0, -1, 1)
                ),
                new KeptPositionsParameters(
                        "everything_replaced",
                        whitespace,
                        "123 Main St",
                        "PO Box",
                        List.of(-1, -1)
                ),
                new KeptPositionsParameters(
                        "changed_gap_keeps_every_token",
                        whitespace,
                        "123 Main St",
                        "123   Main St",
                        List.of(0, 1, 2)
                ),
                new KeptPositionsParameters(
                        "adjacent_empty_tokens_keep_later_positions",
                        input -> new Tokenization(
                                List.of(
                                        Segments.token("a"),
                                        Segments.token(""),
                                        Segments.token(""),
                                        Segments.token("b"),
                                        Segments.token("c")
                                )
                        ),
                        "abc",
                        "abc",
                        List.of(0, 1, 1, 3, 4)
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void keptPositions(KeptPositionsParameters parameters) {
        // ARRANGE //
        var previous = parameters.tokenizer().tokenize(parameters.previous());
        var edited = parameters.tokenizer().tokenize(parameters.edited());

        // ACT //
        List<Integer> actual = TextEdit.keptPositions(previous, edited)
                .stream()
                .map(position -> position.orElse(-1))
                .toList();

        // ASSERT //
        assertEquals(parameters.expectedPositions(), actual);
    }
}
