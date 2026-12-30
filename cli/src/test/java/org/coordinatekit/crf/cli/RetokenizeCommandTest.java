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

import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.preprocessing.Segments;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.preprocessing.Tokenizer;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Runs the {@link SessionCommandTestSupport} contract for the {@code retokenize} subcommand, whose
 * sessions present the sequences that the tokenizer now splits differently. Each presented entry of
 * the input is stored as one token tagged {@code VB}, which
 * {@link org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer} splits in two.
 */
class RetokenizeCommandTest extends SessionCommandTestSupport {
    @Override
    String commandName() {
        return "retokenize";
    }

    @Test
    void execute__passesOverAlignedAndSkippedEntries(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = tempDirectory.resolve("in.xml");
        Files.writeString(input, document(tempDirectory, List.of(TAGGED, untagged("123 Main"))));
        Path output = tempDirectory.resolve("out.xml");
        terminal.script("");

        // ACT //
        int exitCode = runCommand(servicesBuilder(), "-i", input.toString(), "-o", output.toString());

        // ASSERT //
        assertEquals(0, exitCode);
        assertEquals(Files.readString(input), Files.readString(output));
        assertFalse(terminal.output().contains("Sequence 1 of 2"), "an aligned sequence is not presented");
        assertFalse(terminal.output().contains("Sequence 2 of 2"), "a skipped entry is not presented");
    }

    @Test
    void execute__presentsSequencesThatTheRegisteredTokenizerSplitsDifferently(@TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        // Whitespace splitting leaves the stored token whole, so only the registered tokenizer presents it.
        Tokenizer hyphenTokenizer = text -> {
            String[] parts = text.split("-", 2);
            return new Tokenization(
                    List.of(Segments.token(parts[0]), Segments.excluded("-"), Segments.token(parts[1]))
            );
        };
        Path input = tempDirectory.resolve("in.xml");
        Files.writeString(input, document(tempDirectory, List.of(misaligned("Winston-Salem"))));
        Path output = tempDirectory.resolve("out.xml");
        terminal.script("A\n");

        // ACT //
        int exitCode = runCommand(
                servicesBuilder().tokenizer(hyphenTokenizer),
                "-i",
                input.toString(),
                "-o",
                output.toString()
        );

        // ASSERT //
        assertEquals(0, exitCode);
        TrainingEntry<String> retokenized = tagged(
                TrainingSequence.ofSegments(List.of(token("NN", "Winston"), excluded("-"), token("NN", "Salem")))
        );
        assertEquals(document(tempDirectory, List.of(retokenized)), Files.readString(output));
    }

    @Override
    List<TrainingEntry<String>> inputEntries() {
        return List.of(TAGGED, misaligned("123 Main"), misaligned("N/A unit"));
    }

    private static TrainingEntry<String> misaligned(String text) {
        return tagged(TrainingSequence.ofSegments(List.of(token("VB", text))));
    }

    @Override
    Callable<Integer> newCommand(ResolvedServices.Builder servicesBuilder) {
        return new RetokenizeCommand(servicesBuilder);
    }
}
