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

import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

/**
 * Runs the {@link SessionCommandTestSupport} contract for the {@code annotate} subcommand, whose
 * sessions present every line of a plain-text input.
 */
class AnnotateCommandTest extends SessionCommandTestSupport {
    @Override
    String commandName() {
        return "annotate";
    }

    @Test
    void execute__formFeedEndsTheRunAndKeepsEarlierEntries(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = Files.writeString(tempDirectory.resolve("in.txt"), "123 Main\nN/A\funit\n");
        Path output = tempDirectory.resolve("out.xml");
        terminal.script("A\nA\n");

        // ACT //
        int exitCode = runCommand(servicesBuilder(), "-i", input.toString(), "-o", output.toString());

        // ASSERT //
        assertEquals(1, exitCode);
        assertEquals(
                List.of(
                        "crf annotate: The sequence cannot be written as XML: it contains U+000C at index 3, which"
                                + " XML does not allow."
                ),
                standardErrorLines()
        );
        assertEquals(document(tempDirectory, List.of(acceptedAddress("NN"))), Files.readString(output));
    }

    @Test
    void execute__ignoresBlankLinesAndWritesEachRepeatedLine(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = Files.writeString(tempDirectory.resolve("in.txt"), "\n  the   dog \n \t \n  the   dog \n\n");
        Path output = tempDirectory.resolve("out.xml");
        terminal.script("A\nA\n");

        // ACT //
        int exitCode = runCommand(servicesBuilder(), "-i", input.toString(), "-o", output.toString());

        // ASSERT //
        assertEquals(0, exitCode);
        assertTrue(terminal.output().contains("Sequence 2 of 2"), "both lines are presented: " + terminal.output());
        TrainingEntry<String> accepted = tagged(
                TrainingSequence.ofSegments(
                        List.of(excluded("  "), token("NN", "the"), excluded("   "), token("NN", "dog"), excluded(" "))
                )
        );
        assertEquals(document(tempDirectory, List.of(accepted, accepted)), Files.readString(output));
    }

    @Test
    void execute__inputNotUtf8FailsBeforeTheModelAndTheOutput(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = Files.write(tempDirectory.resolve("in.txt"), new byte[] {'t', 'h', 'e', ' ', (byte) 0xFF, '\n'});
        Path model = Files.createFile(tempDirectory.resolve("model.bin"));
        Path output = tempDirectory.resolve("out.xml");
        TestCrfTaggerLoader loader = TestCrfTaggerLoader.throwing(new IllegalStateException("the loader was called"));

        // ACT //
        int exitCode = runCommand(
                servicesBuilder().taggerLoader(loader),
                "-i",
                input.toString(),
                "-o",
                output.toString(),
                "-m",
                model.toString()
        );

        // ASSERT //
        assertEquals(1, exitCode);
        assertEquals(
                List.of("crf annotate: Cannot read the input " + input + ": The text is not valid UTF-8."),
                standardErrorLines()
        );
        assertNull(loader.capturedFeatureExtractor(), "the tagger loader must not be called");
        assertFalse(Files.exists(output), "an input that cannot be read leaves no output");
    }

    @Override
    List<TrainingEntry<String>> inputEntries() {
        return List.of(untagged("123 Main"), untagged("N/A unit"));
    }

    @Override
    boolean keepsProvenance() {
        return false;
    }

    @Override
    Callable<Integer> newCommand(ResolvedServices.Builder servicesBuilder) {
        return new AnnotateCommand(servicesBuilder);
    }

    @Override
    List<TrainingEntry<String>> passedOverEntries() {
        return List.of();
    }

    @Override
    void writeInput(Path input, List<TrainingEntry<String>> entries) throws IOException {
        String lines = entries.stream().map(TrainingEntry::surface).collect(Collectors.joining("\n", "", "\n"));
        Files.writeString(input, lines, StandardCharsets.UTF_8);
    }
}
