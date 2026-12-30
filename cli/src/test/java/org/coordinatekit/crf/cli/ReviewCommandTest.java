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

import static org.coordinatekit.crf.cli.TestCrfTagger.scoring;
import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

/**
 * Runs the {@link SessionCommandTestSupport} contract for the {@code review} subcommand, whose
 * sessions present the sequences whose stored tags the model finds unlikely. Each presented entry
 * of the input is stored with the tag {@code NN}, which the default tagger scores {@code 0.5}. The
 * passed-over entry has no tags, so it is passed over whatever a tagger scores.
 */
class ReviewCommandTest extends SessionCommandTestSupport {
    private static final TrainingEntry<String> PASSED_OVER = untagged("Side entrance");

    @Override
    String commandName() {
        return "review";
    }

    @Test
    void execute__mismatchReportsOneLine(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        // The model splits on whitespace, so it splits the one stored token in two.
        Path input = tempDirectory.resolve("in.xml");
        Files.writeString(
                input,
                document(tempDirectory, List.of(tagged(TrainingSequence.ofSegments(List.of(token("NN", "123 Main"))))))
        );
        Path output = tempDirectory.resolve("out.xml");
        terminal.script("");

        // ACT //
        int exitCode = runCommand(servicesBuilder(), "-i", input.toString(), "-o", output.toString());

        // ASSERT //
        assertEquals(1, exitCode);
        assertEquals(
                List.of(
                        "crf review: The model splits the stored sequence `123 Main` into other tokens, first at"
                                + " token 1. Stored: `123 Main`. Model: `123`. Retokenize the file first."
                ),
                standardErrorLines()
        );
        assertFalse(Files.exists(output), "a mismatch leaves no output");
    }

    @Test
    void execute__passesOverSequencesThatTheModelIsConfidentOf(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = tempDirectory.resolve("in.xml");
        Files.writeString(input, document(tempDirectory, List.of(stored("123", "Main"))));
        Path output = tempDirectory.resolve("out.xml");
        terminal.script("");

        // ACT //
        int exitCode = runCommand(
                servicesBuilder().taggerLoader(TestCrfTaggerLoader.returning(scoring(0.95))),
                "-i",
                input.toString(),
                "-o",
                output.toString()
        );

        // ASSERT //
        assertEquals(0, exitCode);
        assertEquals(Files.readString(input), Files.readString(output));
        assertFalse(terminal.output().contains("Sequence 1 of 1"), "a confident sequence is not presented");
    }

    static Stream<ExitTwoParameters> execute__rejectsBadReviewArguments() {
        return Stream.of(
                new ExitTwoParameters(
                        "missing_model",
                        List.of("--input", "input", "--output", "output.xml"),
                        List.of("Missing required option: '--model=<model>'")
                ),
                new ExitTwoParameters(
                        "start_at",
                        List.of("--input", "input", "--output", "output.xml", "--model", "model", "--start-at", "2"),
                        List.of("Unknown options: '--start-at', '2'")
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void execute__rejectsBadReviewArguments(ExitTwoParameters parameters) {
        // ACT & ASSERT //
        assertExitsTwo(parameters.expectedErrorSubstrings(), parameters.arguments().toArray(String[]::new));
    }

    record ThresholdSelectionParameters(String name, List<String> thresholdArguments, boolean expectPresented) {}

    static Stream<ThresholdSelectionParameters> execute__thresholdDecidesWhatIsPresented() {
        return Stream.of(
                new ThresholdSelectionParameters("score_below_given_threshold", List.of("-t", "0.90"), true),
                new ThresholdSelectionParameters("score_above_default_threshold", List.of(), false)
        );
    }

    @MethodSource
    @ParameterizedTest
    void execute__thresholdDecidesWhatIsPresented(ThresholdSelectionParameters parameters, @TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        Path input = tempDirectory.resolve("in.xml");
        Files.writeString(input, document(tempDirectory, List.of(stored("123", "Main"))));
        List<String> arguments = Stream
                .concat(
                        Stream.of("-i", input.toString(), "-o", tempDirectory.resolve("out.xml").toString()),
                        parameters.thresholdArguments().stream()
                )
                .toList();
        terminal.script("X\n");

        // ACT //
        int exitCode = runCommand(
                servicesBuilder().taggerLoader(TestCrfTaggerLoader.returning(scoring(0.85))),
                arguments.toArray(String[]::new)
        );

        // ASSERT //
        assertEquals(0, exitCode);
        assertEquals(
                parameters.expectPresented(),
                terminal.output().contains("Sequence 1 of 1"),
                "presentation mismatch; output was: " + terminal.output()
        );
    }

    @Override
    List<TrainingEntry<String>> inputEntries() {
        return List.of(PASSED_OVER, stored("123", "Main"), stored("N/A", "unit"));
    }

    @Override
    Callable<Integer> newCommand(ResolvedServices.Builder servicesBuilder) {
        return new ReviewCommand(servicesBuilder);
    }

    @Override
    List<TrainingEntry<String>> passedOverEntries() {
        return List.of(PASSED_OVER);
    }

    @Override
    boolean requiresModel() {
        return true;
    }

    private static TrainingEntry<String> stored(String first, String second) {
        return tagged(TrainingSequence.ofSegments(List.of(token("NN", first), excluded(" "), token("NN", second))));
    }
}
