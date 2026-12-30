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

import org.coordinatekit.crf.annotator.AnnotatorTestSupport.ComponentInputException;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.PunctuationTokenizer;
import org.coordinatekit.crf.core.align.AlignmentStrategy;
import org.coordinatekit.crf.core.io.EmptyTagSetException;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.preprocessing.Tokenizer;
import org.jspecify.annotations.NullUnmarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.core.align.AlignmentModels.exactMatchStrategy;
import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EntryFiltersTest {
    /** {@link PunctuationTokenizer} splits the comma off the third entry, and no other. */
    private static final List<TrainingEntry<String>> ENTRIES = List.of(
            tagged(words(List.of("Main"), List.of("NN"))),
            untagged("Main"),
            tagged(words(List.of("Elm,"), List.of("NN"))),
            untagged("Elm,")
    );

    record FiltersParameters(String name, Predicate<TrainingEntry<String>> filter, List<Boolean> expected) {}

    static Stream<FiltersParameters> filters() {
        Tokenizer punctuation = new PunctuationTokenizer();
        Tokenizer lowercasing = input -> punctuation.tokenize(input.toLowerCase(Locale.ROOT));
        AlignmentStrategy ignoringCase = (stored, retokenized) -> exactMatchStrategy()
                .compare(lowercase(stored), lowercase(retokenized));
        return Stream.of(
                new FiltersParameters("all", EntryFilters.all(), List.of(true, true, true, true)),
                new FiltersParameters(
                        "misaligned",
                        EntryFilters.misaligned(punctuation, exactMatchStrategy()),
                        List.of(false, false, true, false)
                ),
                new FiltersParameters(
                        "misaligned_by_case_under_exact_match",
                        EntryFilters.misaligned(lowercasing, exactMatchStrategy()),
                        List.of(true, false, true, false)
                ),
                new FiltersParameters(
                        "misaligned_under_a_strategy_that_ignores_case",
                        EntryFilters.misaligned(lowercasing, ignoringCase),
                        List.of(false, false, true, false)
                ),
                new FiltersParameters(
                        "misaligned_or_untagged",
                        EntryFilters.<String>misaligned(punctuation, exactMatchStrategy()).or(EntryFilters.untagged()),
                        List.of(false, true, true, true)
                ),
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

    private static List<String> lowercase(List<String> tokens) {
        return tokens.stream().map(token -> token.toLowerCase(Locale.ROOT)).toList();
    }

    record MisalignedExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    // Unmarked, because the cases pass null on purpose.
    @NullUnmarked
    static Stream<MisalignedExceptionParameters> misaligned__exception() {
        return Stream.of(
                new MisalignedExceptionParameters(
                        "null_strategy",
                        () -> EntryFilters.<String>misaligned(new PunctuationTokenizer(), null),
                        NullPointerException.class,
                        "strategy must not be null"
                ),
                new MisalignedExceptionParameters(
                        "null_tokenizer",
                        () -> EntryFilters.<String>misaligned(null, exactMatchStrategy()),
                        NullPointerException.class,
                        "tokenizer must not be null"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void misaligned__exception(MisalignedExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    record MisalignedTokenizerFailureParameters(String name, RuntimeException failure) {}

    static Stream<MisalignedTokenizerFailureParameters> misaligned__tokenizerFailurePropagates() {
        return Stream.of(
                new MisalignedTokenizerFailureParameters("configuration_failure", new EmptyTagSetException("no tags")),
                new MisalignedTokenizerFailureParameters("input_failure", new ComponentInputException("bad text")),
                new MisalignedTokenizerFailureParameters("unexpected_exception", new IllegalStateException("a defect"))
        );
    }

    @MethodSource
    @ParameterizedTest
    void misaligned__tokenizerFailurePropagates(MisalignedTokenizerFailureParameters parameters) {
        // ARRANGE //
        Predicate<TrainingEntry<String>> filter = EntryFilters.misaligned(input -> {
            throw parameters.failure();
        }, exactMatchStrategy());
        TrainingEntry<String> entry = tagged(words(List.of("Main"), List.of("NN")));

        // ACT //
        RuntimeException thrown = assertThrows(RuntimeException.class, () -> filter.test(entry));

        // ASSERT //
        assertSame(parameters.failure(), thrown);
    }

    @Test
    void misaligned__untaggedEntryNeverReachesTheTokenizer() {
        // ARRANGE //
        Predicate<TrainingEntry<String>> filter = EntryFilters.misaligned(input -> {
            throw new AssertionError("the tokenizer was given " + input);
        }, exactMatchStrategy());

        // ACT //
        boolean actual = filter.test(untagged("Main"));

        // ASSERT //
        assertFalse(actual);
    }
}
