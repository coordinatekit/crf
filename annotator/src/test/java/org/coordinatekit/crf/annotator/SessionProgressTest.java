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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Objects;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SessionProgressTest {
    @Test
    void accessors() {
        // ACT //
        SessionProgress progress = progress(812, 5_000, 43, 3, 14);

        // ASSERT //
        assertEquals(43, progress.accepted());
        assertEquals(14, progress.left());
        assertEquals(812, progress.sequenceNumber());
        assertEquals(3, progress.skipped());
        assertEquals(5_000, progress.totalSequences());
    }

    record BuilderExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    static Stream<BuilderExceptionParameters> builder__exception() {
        return Stream.of(
                new BuilderExceptionParameters(
                        "negative_accepted",
                        () -> SessionProgress.builder().accepted(-1),
                        IllegalArgumentException.class,
                        "accepted must not be negative, got: -1"
                ),
                new BuilderExceptionParameters(
                        "negative_skipped",
                        () -> SessionProgress.builder().skipped(-1),
                        IllegalArgumentException.class,
                        "skipped must not be negative, got: -1"
                ),
                new BuilderExceptionParameters(
                        "sequence_number_zero",
                        () -> SessionProgress.builder().position(0, 1),
                        IllegalArgumentException.class,
                        "sequenceNumber must be at least 1, got: 0"
                ),
                new BuilderExceptionParameters(
                        "sequence_number_negative",
                        () -> SessionProgress.builder().position(-1, 1),
                        IllegalArgumentException.class,
                        "sequenceNumber must be at least 1, got: -1"
                ),
                new BuilderExceptionParameters(
                        "total_sequences_negative",
                        () -> SessionProgress.builder().position(1, -1),
                        IllegalArgumentException.class,
                        "totalSequences must be at least sequenceNumber, got: totalSequences=-1, sequenceNumber=1"
                ),
                new BuilderExceptionParameters(
                        "total_sequences_less_than_sequence_number",
                        () -> SessionProgress.builder().position(3, 2),
                        IllegalArgumentException.class,
                        "totalSequences must be at least sequenceNumber, got: totalSequences=2, sequenceNumber=3"
                ),
                new BuilderExceptionParameters(
                        "zero_left",
                        () -> SessionProgress.builder().left(0),
                        IllegalArgumentException.class,
                        "left must be at least 1, got: 0"
                ),
                new BuilderExceptionParameters(
                        "missing_accepted",
                        () -> SessionProgress.builder().build(),
                        IllegalStateException.class,
                        "accepted must be set"
                ),
                new BuilderExceptionParameters(
                        "missing_left",
                        () -> SessionProgress.builder().accepted(0).build(),
                        IllegalStateException.class,
                        "left must be set"
                ),
                new BuilderExceptionParameters(
                        "missing_skipped",
                        () -> SessionProgress.builder().accepted(0).left(1).build(),
                        IllegalStateException.class,
                        "skipped must be set"
                ),
                new BuilderExceptionParameters(
                        "missing_position",
                        () -> SessionProgress.builder().accepted(0).left(1).skipped(0).build(),
                        IllegalStateException.class,
                        "position must be set"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void builder__exception(BuilderExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    record EqualsParameters(String name, SessionProgress first, @Nullable Object second, boolean expectedEqual) {}

    static Stream<EqualsParameters> equals() {
        SessionProgress baseline = progress(812, 5_000, 1, 3, 2);
        return Stream.of(
                new EqualsParameters("same_instance", baseline, baseline, true),
                new EqualsParameters("same_counts", baseline, progress(812, 5_000, 1, 3, 2), true),
                new EqualsParameters("different_accepted", baseline, progress(812, 5_000, 4, 3, 2), false),
                new EqualsParameters("different_left", baseline, progress(812, 5_000, 1, 3, 4), false),
                new EqualsParameters("different_skipped", baseline, progress(812, 5_000, 1, 4, 3), false),
                new EqualsParameters("different_sequence_number", baseline, progress(813, 5_000, 1, 3, 2), false),
                new EqualsParameters("different_total_sequences", baseline, progress(812, 5_001, 1, 3, 2), false),
                new EqualsParameters("null", baseline, null, false),
                new EqualsParameters("other_type", baseline, "progress", false)
        );
    }

    @MethodSource
    @ParameterizedTest
    void equals(EqualsParameters parameters) {
        // ACT //
        boolean actual = parameters.first().equals(parameters.second());

        // ASSERT //
        assertEquals(parameters.expectedEqual(), actual);
        if (parameters.expectedEqual()) {
            assertEquals(parameters.first().hashCode(), Objects.hashCode(parameters.second()));
        }
    }

    /** Returns the progress with its values in the order the header shows them. */
    private static SessionProgress progress(
            int sequenceNumber,
            int totalSequences,
            int accepted,
            int skipped,
            int left
    ) {
        return SessionProgress.builder()
                .accepted(accepted)
                .left(left)
                .position(sequenceNumber, totalSequences)
                .skipped(skipped)
                .build();
    }

    @Test
    void toString__namesEveryValue() {
        // ACT //
        String actual = progress(812, 5_000, 43, 3, 14).toString();

        // ASSERT //
        assertEquals(
                "SessionProgress[accepted=43, left=14, sequenceNumber=812, skipped=3, totalSequences=5000]",
                actual
        );
    }
}
