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
package org.coordinatekit.crf.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.coordinatekit.crf.annotator.ReviewConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

import picocli.CommandLine;

/**
 * Tests the {@code review} subcommand's argument handling: the standard flags are parsed into a
 * {@link ReviewConfiguration} via the {@link ReviewCommand#configuration()} seam, and the arguments
 * only {@code review} rejects exit {@code 2}. The exit codes shared with the other subcommands are
 * covered by {@link CommandExecutionTestSupport}; the terminal wiring and the fresh-pass
 * precondition are covered by {@code ReviewRunnerTest} in the annotator module.
 */
class ReviewCommandTest extends CommandExecutionTestSupport {
    record ThresholdAcceptedParameters(String name, String threshold, double expected) {}

    private static List<String> append(List<String> arguments, String... more) {
        return Stream.concat(arguments.stream(), Stream.of(more)).toList();
    }

    @Test
    void configuration__defaults(@TempDir Path tempDirectory) {
        // ACT //
        ReviewConfiguration configuration = parse(requiredArguments(tempDirectory));

        // ASSERT //
        assertEquals(tempDirectory.resolve("in.xml"), configuration.input());
        assertEquals(tempDirectory.resolve("model.bin"), configuration.model());
        assertEquals(tempDirectory.resolve("out.xml"), configuration.output());
        assertEquals(ReviewConfiguration.DEFAULT_START_AT, configuration.startAt());
        assertEquals(ReviewConfiguration.DEFAULT_THRESHOLD, configuration.threshold());
    }

    @Test
    void configuration__longAndShortFlagsParseIdentically(@TempDir Path tempDirectory) {
        // ARRANGE //
        String input = tempDirectory.resolve("in.xml").toString();
        String output = tempDirectory.resolve("out.xml").toString();
        String model = tempDirectory.resolve("model.bin").toString();

        // ACT //
        ReviewConfiguration longConfiguration = parse(
                "--input",
                input,
                "--output",
                output,
                "--model",
                model,
                "--threshold",
                "0.5"
        );
        ReviewConfiguration shortConfiguration = parse("-i", input, "-o", output, "-m", model, "-t", "0.5");

        // ASSERT //
        assertEquals(longConfiguration.input(), shortConfiguration.input());
        assertEquals(longConfiguration.model(), shortConfiguration.model());
        assertEquals(longConfiguration.output(), shortConfiguration.output());
        assertEquals(longConfiguration.threshold(), shortConfiguration.threshold());
    }

    @Test
    void configuration__startAt(@TempDir Path tempDirectory) {
        // ACT //
        ReviewConfiguration configuration = parse(requiredArguments(tempDirectory, "--start-at", "1001"));

        // ASSERT //
        assertEquals(1001, configuration.startAt());
    }

    static Stream<ThresholdAcceptedParameters> configuration__thresholdBoundariesAccepted() {
        return Stream.of(
                new ThresholdAcceptedParameters("lower_bound", "0.0", 0.0),
                new ThresholdAcceptedParameters("upper_bound", "1.0", 1.0)
        );
    }

    @MethodSource
    @ParameterizedTest
    void configuration__thresholdBoundariesAccepted(
            ThresholdAcceptedParameters parameters,
            @TempDir Path tempDirectory
    ) {
        // ACT //
        ReviewConfiguration configuration = parse(
                requiredArguments(tempDirectory, "--threshold", parameters.threshold())
        );

        // ASSERT //
        assertEquals(parameters.expected(), configuration.threshold(), "inclusive boundary must be accepted");
    }

    static Stream<ExitTwoParameters> execute__rejectsBadReviewArguments() {
        List<String> required = List.of("--input", "input", "--output", "output.xml", "--model", "model");
        return Stream.of(
                new ExitTwoParameters(
                        "missing_model",
                        List.of("--input", "input", "--output", "output.xml"),
                        List.of("--model")
                ),
                new ExitTwoParameters(
                        "start_at_zero",
                        append(required, "--start-at", "0"),
                        List.of("startAt must be at least 1, got: 0")
                ),
                new ExitTwoParameters(
                        "start_at_negative",
                        append(required, "--start-at", "-1"),
                        List.of("startAt must be at least 1, got: -1")
                ),
                new ExitTwoParameters(
                        "start_at_with_group_separator",
                        append(required, "--start-at", "1,001"),
                        List.of("--start-at", "1,001")
                ),
                new ExitTwoParameters(
                        "start_at_not_a_number",
                        append(required, "--start-at", "abc"),
                        List.of("--start-at", "abc")
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void execute__rejectsBadReviewArguments(ExitTwoParameters parameters) {
        // ACT //
        Execution execution = execute(parameters.arguments().toArray(String[]::new));

        // ASSERT //
        assertEquals(2, execution.exitCode());
        for (String expected : parameters.expectedErrorSubstrings()) {
            assertTrue(
                    execution.err().contains(expected),
                    "expected stderr to contain '" + expected + "'; was: " + execution.err()
            );
        }
    }

    @Override
    Callable<Integer> newCommand(ResolvedServices.Builder servicesBuilder) {
        return new ReviewCommand(servicesBuilder);
    }

    private static ReviewConfiguration parse(String... arguments) {
        ReviewCommand command = new ReviewCommand(ResolvedServices.builder());
        new CommandLine(command).parseArgs(arguments);
        return command.configuration();
    }

    private static String[] requiredArguments(Path directory, String... more) {
        return append(
                List.of(
                        "--input",
                        directory.resolve("in.xml").toString(),
                        "--output",
                        directory.resolve("out.xml").toString(),
                        "--model",
                        directory.resolve("model.bin").toString()
                ),
                more
        ).toArray(String[]::new);
    }

    @Override
    boolean requiresModel() {
        return true;
    }
}
