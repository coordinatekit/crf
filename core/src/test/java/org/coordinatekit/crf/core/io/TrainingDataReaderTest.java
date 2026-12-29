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
package org.coordinatekit.crf.core.io;

import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.brownFox;
import static org.coordinatekit.crf.core.io.TrainingSequenceFixtures.lazySleepingDog;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrainingDataReaderTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void readEntries__opensFileAndDelegatesFileContents() throws IOException {
        // ARRANGE // the delegate reads the file's bytes, so the content is exercised end to end
        Path file = temporaryDirectory.resolve("training-data");
        Files.writeString(file, "Brown Fox");

        TrainingDataReader<String> reader = input -> Stream
                .of(untagged(new String(input.readAllBytes(), StandardCharsets.UTF_8)));

        // ACT // readEntries(Path) opens the file and feeds its bytes to the delegate
        List<String> surfaces;
        try (var entries = reader.readEntries(file)) {
            surfaces = entries.map(TrainingEntry::surface).toList();
        }

        // ASSERT //
        assertEquals(List.of("Brown Fox"), surfaces);
    }

    @Test
    void readSequences__fromInputStream__leavesOutUntaggedEntries() throws IOException {
        // ARRANGE //
        TrainingSequence<String> first = brownFox();
        TrainingSequence<String> second = lazySleepingDog();
        AtomicBoolean closed = new AtomicBoolean();
        List<TrainingEntry<String>> entries = List.of(untagged("N/A"), tagged(first), untagged(""), tagged(second));
        TrainingDataReader<String> reader = input -> entries.stream().onClose(() -> closed.set(true));

        // ACT //
        List<TrainingSequence<String>> actual;
        try (var sequences = reader.readSequences(new ByteArrayInputStream(new byte[0]))) {
            actual = sequences.toList();
            assertFalse(closed.get());
        }

        // ASSERT //
        assertEquals(List.of(first, second), actual);
        assertTrue(closed.get());
    }

    @Test
    void readSequences__fromPath__leavesOutUntaggedEntriesAndClosesInput() throws IOException {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("training-data");
        Files.writeString(file, "Brown Fox");
        TrainingSequence<String> sequence = brownFox();
        AtomicReference<InputStream> opened = new AtomicReference<>();
        List<TrainingEntry<String>> entries = List.of(untagged("N/A"), tagged(sequence));
        TrainingDataReader<String> reader = input -> {
            opened.set(input);
            return entries.stream();
        };

        // ACT //
        List<TrainingSequence<String>> actual;
        try (var sequences = reader.readSequences(file)) {
            actual = sequences.toList();
        }

        // ASSERT //
        assertEquals(List.of(sequence), actual);
        assertThrows(IOException.class, () -> opened.get().read());
    }
}
