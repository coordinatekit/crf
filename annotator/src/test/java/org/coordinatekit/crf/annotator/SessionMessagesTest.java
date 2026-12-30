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

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SessionMessagesTest {
    private static final Path OUTPUT = Path.of("output.xml");
    private static final String RUN_AGAIN = "Run the same command again to continue.";

    private @Nullable Locale originalLocale;

    record AlreadyCompleteParameters(String name, int total, String expected) {}

    static Stream<AlreadyCompleteParameters> alreadyComplete() {
        return Stream.of(
                new AlreadyCompleteParameters(
                        "many",
                        5000,
                        "output.xml is already complete: it holds all 5,000 sequences."
                ),
                new AlreadyCompleteParameters("one", 1, "output.xml is already complete: it holds its only sequence.")
        );
    }

    @MethodSource
    @ParameterizedTest
    void alreadyComplete(AlreadyCompleteParameters parameters) {
        // ACT //
        String actual = SessionMessages.alreadyComplete(OUTPUT, parameters.total());

        // ASSERT //
        assertEquals(parameters.expected(), actual);
    }

    record ClosingParameters(String name, SessionSummary summary, List<String> expected) {}

    static Stream<ClosingParameters> closing() {
        return Stream.of(
                new ClosingParameters(
                        "finished",
                        new SessionSummary(31, 12, 0, 4870, 5000, 6, 5000, 0),
                        List.of(
                                "This run: 4,870 passed over, 31 accepted (12 changed), 6 skipped.",
                                "output.xml is complete: it holds all 5,000 sequences."
                        )
                ),
                new ClosingParameters(
                        "stopped",
                        new SessionSummary(8, 3, 1, 36, 93, 2, 5000, 0),
                        List.of(
                                "This run: 36 passed over, 8 accepted (3 changed), 2 skipped, 1 could not be prepared.",
                                "output.xml is incomplete: it holds 93 of 5,000 sequences, and 4,907 are left.",
                                RUN_AGAIN
                        )
                ),
                new ClosingParameters(
                        "nothing_changed",
                        new SessionSummary(2, 0, 0, 0, 2, 0, 2, 0),
                        List.of("This run: 2 accepted.", "output.xml is complete: it holds all 2 sequences.")
                ),
                new ClosingParameters(
                        "no_counts",
                        new SessionSummary(0, 0, 0, 0, 0, 0, 5000, 0),
                        List.of(
                                "output.xml is incomplete: it holds 0 of 5,000 sequences, and 5,000 are left.",
                                RUN_AGAIN
                        )
                ),
                new ClosingParameters(
                        "one_left",
                        new SessionSummary(0, 0, 0, 0, 4999, 0, 5000, 0),
                        List.of(
                                "output.xml is incomplete: it holds 4,999 of 5,000 sequences, and 1 is left.",
                                RUN_AGAIN
                        )
                ),
                new ClosingParameters(
                        "only_sequence_complete",
                        new SessionSummary(0, 0, 0, 1, 1, 0, 1, 0),
                        List.of("This run: 1 passed over.", "output.xml is complete: it holds its only sequence.")
                ),
                new ClosingParameters(
                        "only_sequence_left",
                        new SessionSummary(0, 0, 0, 0, 0, 0, 1, 0),
                        List.of("output.xml is incomplete: it holds 0 of 1 sequence, and 1 is left.", RUN_AGAIN)
                ),
                new ClosingParameters(
                        "last_two_unsettled",
                        new SessionSummary(0, 0, 2, 0, 4998, 0, 5000, 2),
                        List.of(
                                "This run: 2 could not be prepared.",
                                "output.xml is incomplete: it holds 4,998 of 5,000 sequences.",
                                "The last 2 could not be prepared. Running the same command again will retry them."
                        )
                ),
                new ClosingParameters(
                        "last_thousand_unsettled",
                        new SessionSummary(0, 0, 1000, 0, 4000, 0, 5000, 1000),
                        List.of(
                                "This run: 1,000 could not be prepared.",
                                "output.xml is incomplete: it holds 4,000 of 5,000 sequences.",
                                "The last 1,000 could not be prepared. Running the same command again will retry them."
                        )
                ),
                new ClosingParameters(
                        "only_sequence_unsettled",
                        new SessionSummary(0, 0, 1, 0, 0, 0, 1, 1),
                        List.of(
                                "This run: 1 could not be prepared.",
                                "output.xml is incomplete: it holds 0 of 1 sequence.",
                                "The last one could not be prepared. Running the same command again will retry it."
                        )
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void closing(ClosingParameters parameters) {
        // ACT //
        List<String> actual = SessionMessages.closing(OUTPUT, parameters.summary());

        // ASSERT //
        assertEquals(parameters.expected(), actual);
    }

    @Test
    void continuing() {
        // ACT //
        String actual = SessionMessages.continuing(new SessionFiles.Counts(46, new BitSet(), 5000));

        // ASSERT //
        assertEquals("Continuing at sequence 47 of 5,000.", actual);
    }

    @Test
    void continuing__formatsNumbersForTheDefaultLocale() {
        // ARRANGE //
        Locale.setDefault(Locale.GERMANY);

        // ACT //
        String actual = SessionMessages.continuing(new SessionFiles.Counts(1000, new BitSet(), 5000));

        // ASSERT //
        assertEquals("Continuing at sequence 1.001 of 5.000.", actual);
    }

    @Test
    void noSequences() {
        // ACT //
        String actual = SessionMessages.noSequences(Path.of("in.xml"));

        // ASSERT //
        assertEquals("in.xml holds no sequences, so there is nothing to do.", actual);
    }

    @BeforeEach
    void setUp() {
        originalLocale = Locale.getDefault();
        Locale.setDefault(Locale.US);
    }

    @Test
    void skipped() {
        // ACT //
        String actual = SessionMessages.skipped(60, "The tokenizer found no tokens.");

        // ASSERT //
        assertEquals("Warning: sequence 60 was skipped: The tokenizer found no tokens.", actual);
    }

    @AfterEach
    void tearDown() {
        if (originalLocale != null) {
            Locale.setDefault(originalLocale);
        }
    }

    @Test
    void undefinedTags() {
        // ACT //
        String actual = SessionMessages.undefinedTags(List.of("Building", "Floor"));

        // ASSERT //
        assertEquals(
                "Warning: the model has tags that are not defined, so their scores are ignored: Building, Floor",
                actual
        );
    }
}
