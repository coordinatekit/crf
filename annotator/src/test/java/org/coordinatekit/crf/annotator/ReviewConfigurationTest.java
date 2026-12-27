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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.stream.Stream;

class ReviewConfigurationTest {
    @Test
    void build__defaultsAndRoundTrips() {
        // ARRANGE //
        Path input = Path.of("in.xml");
        Path model = Path.of("model.bin");
        Path output = Path.of("out.xml");

        // ACT //
        ReviewConfiguration configuration = ReviewConfiguration.builder()
                .input(input)
                .model(model)
                .output(output)
                .startAt(7)
                .threshold(0.5)
                .build();
        ReviewConfiguration defaulted = ReviewConfiguration.builder().input(input).model(model).output(output).build();

        // ASSERT //
        assertEquals(input, configuration.input());
        assertEquals(model, configuration.model());
        assertEquals(output, configuration.output());
        assertEquals(7, configuration.startAt());
        assertEquals(0.5, configuration.threshold());
        assertEquals(ReviewConfiguration.DEFAULT_START_AT, defaulted.startAt());
        assertEquals(ReviewConfiguration.DEFAULT_THRESHOLD, defaulted.threshold());
    }

    record BuildExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    static Stream<BuildExceptionParameters> build__exception() {
        Path input = Path.of("in.xml");
        Path model = Path.of("model.bin");
        Path output = Path.of("out.xml");
        return Stream.of(
                new BuildExceptionParameters(
                        "missing_input",
                        () -> ReviewConfiguration.builder().model(model).output(output).build(),
                        IllegalStateException.class,
                        "input must be set"
                ),
                new BuildExceptionParameters(
                        "missing_model",
                        () -> ReviewConfiguration.builder().input(input).output(output).build(),
                        IllegalStateException.class,
                        "model must be set"
                ),
                new BuildExceptionParameters(
                        "missing_output",
                        () -> ReviewConfiguration.builder().input(input).model(model).build(),
                        IllegalStateException.class,
                        "output must be set"
                ),
                new BuildExceptionParameters(
                        "start_at_negative",
                        () -> ReviewConfiguration.builder().startAt(-1),
                        IllegalArgumentException.class,
                        "startAt must be at least 1, got: -1"
                ),
                new BuildExceptionParameters(
                        "start_at_zero",
                        () -> ReviewConfiguration.builder().startAt(0),
                        IllegalArgumentException.class,
                        "startAt must be at least 1, got: 0"
                ),
                new BuildExceptionParameters(
                        "threshold_above_one",
                        () -> ReviewConfiguration.builder().threshold(1.1),
                        IllegalArgumentException.class,
                        "threshold must be in [0.0, 1.0], got: 1.1"
                ),
                new BuildExceptionParameters(
                        "threshold_nan",
                        () -> ReviewConfiguration.builder().threshold(Double.NaN),
                        IllegalArgumentException.class,
                        "threshold must be in [0.0, 1.0], got: NaN"
                ),
                new BuildExceptionParameters(
                        "threshold_negative",
                        () -> ReviewConfiguration.builder().threshold(-0.1),
                        IllegalArgumentException.class,
                        "threshold must be in [0.0, 1.0], got: -0.1"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void build__exception(BuildExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    record BuildThresholdBoundariesAcceptedParameters(String name, double threshold) {}

    static Stream<BuildThresholdBoundariesAcceptedParameters> build__thresholdBoundariesAccepted() {
        return Stream.of(
                new BuildThresholdBoundariesAcceptedParameters("lower_bound", 0.0),
                new BuildThresholdBoundariesAcceptedParameters("upper_bound", 1.0)
        );
    }

    @MethodSource
    @ParameterizedTest
    void build__thresholdBoundariesAccepted(BuildThresholdBoundariesAcceptedParameters parameters) {
        // ACT //
        ReviewConfiguration configuration = ReviewConfiguration.builder()
                .input(Path.of("in.xml"))
                .model(Path.of("model.bin"))
                .output(Path.of("out.xml"))
                .threshold(parameters.threshold())
                .build();

        // ASSERT //
        assertEquals(
                parameters.threshold(),
                configuration.threshold(),
                "inclusive boundary must be accepted and round-trip"
        );
    }

    @Test
    void defaultText__agreesWithDefaults() {
        // ACT //
        int startAt = Integer.parseInt(ReviewConfiguration.DEFAULT_START_AT_TEXT);
        double threshold = Double.parseDouble(ReviewConfiguration.DEFAULT_THRESHOLD_TEXT);

        // ASSERT //
        assertEquals(ReviewConfiguration.DEFAULT_START_AT, startAt);
        assertEquals(ReviewConfiguration.DEFAULT_THRESHOLD, threshold);
    }
}
