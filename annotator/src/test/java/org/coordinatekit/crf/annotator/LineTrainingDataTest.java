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

import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LineTrainingDataTest {
    private static final LineTrainingData LINES = new LineTrainingData();

    @TempDir
    Path temporaryDirectory;

    @Test
    void appendingWriter__cutAtEveryOffset() throws IOException {
        byte[] full = write(entries());
        Path file = temporaryDirectory.resolve("training.txt");
        for (int offset = 0; offset <= full.length; offset++) {
            // ARRANGE //
            byte[] cut = Arrays.copyOf(full, offset);
            Files.write(file, cut);
            List<TrainingEntry<String>> expected = new ArrayList<>(entries().subList(0, wholeLines(cut)));
            expected.add(untagged("appended"));

            // ACT //
            try (TrainingEntryWriter<String> writer = LINES.appendingWriter(file)) {
                writer.write(untagged("appended"));
            }

            // ASSERT //
            assertArrayEquals(write(expected), Files.readAllBytes(file), "Cut at offset " + offset);
        }
    }

    private static List<TrainingEntry<String>> entries() {
        return List.of(
                tagged(TrainingSequence.ofTokens(List.of("Brown", "Fox"), List.of("Adjective", "Noun"))),
                untagged("123 Main St N/A"),
                tagged(TrainingSequence.ofTokens(List.of("Dog"), List.of("Noun")))
        );
    }

    @Test
    void recover__cutAtEveryOffset() throws IOException {
        byte[] full = write(entries());
        Path file = temporaryDirectory.resolve("training.txt");
        for (int offset = 0; offset <= full.length; offset++) {
            // ARRANGE //
            byte[] cut = Arrays.copyOf(full, offset);
            Files.write(file, cut);

            // ACT //
            LINES.recover(file);

            // ASSERT //
            byte[] expected = write(entries().subList(0, wholeLines(cut)));
            assertArrayEquals(expected, Files.readAllBytes(file), "Cut at offset " + offset);
        }
    }

    @Test
    void recover__damagedEarlierLine() throws IOException {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training.txt");
        byte[] content = "Noun=Fox\ndamaged\nNoun=Dog\nNoun=Ca".getBytes(StandardCharsets.UTF_8);
        Files.write(file, content);

        // ACT //
        assertThrows(InvalidTrainingDataException.class, () -> LINES.recover(file));

        // ASSERT //
        assertArrayEquals(content, Files.readAllBytes(file));
    }

    private static int wholeLines(byte[] content) {
        int count = 0;
        for (byte next : content) {
            if (next == '\n') {
                count++;
            }
        }
        return count;
    }

    private byte[] write(List<TrainingEntry<String>> entries) throws IOException {
        Path file = temporaryDirectory.resolve("expected.txt");
        try (TrainingEntryWriter<String> writer = LINES.writer(Files.newOutputStream(file))) {
            for (TrainingEntry<String> entry : entries) {
                writer.write(entry);
            }
        }
        return Files.readAllBytes(file);
    }
}
