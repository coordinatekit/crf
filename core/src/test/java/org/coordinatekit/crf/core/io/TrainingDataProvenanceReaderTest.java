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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.ClosedChannelException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertThrows;

class TrainingDataProvenanceReaderTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void readProvenance__closesFileAfterReturn() throws IOException {
        // ARRANGE //
        Path file = Files.createFile(temporaryDirectory.resolve("training.xml"));
        AtomicReference<InputStream> captured = new AtomicReference<>();
        TrainingDataProvenanceReader reader = input -> {
            captured.set(input);
            return Optional.empty();
        };

        // ACT //
        reader.readProvenance(file);

        // ASSERT //
        InputStream input = Objects.requireNonNull(captured.get());
        assertThrows(ClosedChannelException.class, input::read);
    }

    @Test
    void readProvenance__closesFileAfterThrow() throws IOException {
        // ARRANGE //
        Path file = Files.createFile(temporaryDirectory.resolve("training.xml"));
        AtomicReference<InputStream> captured = new AtomicReference<>();
        TrainingDataProvenanceReader reader = input -> {
            captured.set(input);
            throw new IOException("disk error");
        };

        // ACT //
        assertThrows(IOException.class, () -> reader.readProvenance(file));

        // ASSERT //
        InputStream input = Objects.requireNonNull(captured.get());
        assertThrows(ClosedChannelException.class, input::read);
    }

    @Test
    void readProvenance__missingFile() {
        // ARRANGE //
        Path file = temporaryDirectory.resolve("missing.xml");
        TrainingDataProvenanceReader reader = input -> Optional.empty();

        // ACT & ASSERT //
        assertThrows(NoSuchFileException.class, () -> reader.readProvenance(file));
    }
}
