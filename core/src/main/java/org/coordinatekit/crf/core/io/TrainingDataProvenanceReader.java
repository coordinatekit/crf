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

import org.jspecify.annotations.NullMarked;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Reads the provenance recorded in a training data document.
 *
 * <p>
 * Provenance support is optional for a training data format. A format that cannot record provenance
 * does not implement this interface, so an empty result always means that the document has none.
 *
 * @see Provenance
 * @see TrainingDataProvenanceWriter
 * @see XmlTrainingData
 */
@FunctionalInterface
@NullMarked
public interface TrainingDataProvenanceReader {
    /**
     * Reads the provenance of a training data document.
     *
     * <p>
     * Provenance that is misplaced or repeated is rejected. The input stream is left open for the
     * caller to close, and the position it is left at is unspecified.
     *
     * @param input the input stream to read the document from
     * @return the provenance, or an empty optional if the document has none
     * @throws IOException if an error occurs while reading the input stream
     * @throws InvalidTrainingDataException if the document is malformed, or its provenance is misplaced
     *         or repeated
     * @throws java.io.UncheckedIOException if an implementation reports a failed read as unchecked, as
     *         {@link XmlTrainingData} does
     */
    Optional<Provenance> readProvenance(InputStream input) throws IOException;

    /**
     * Reads the provenance of a training data file.
     *
     * <p>
     * This reads as {@link #readProvenance(InputStream)} does and closes the file before returning.
     *
     * @param path the path to the training data file
     * @return the provenance, or an empty optional if the file has none
     * @throws IOException if the file cannot be opened or closed, or an implementation fails to read it
     * @throws InvalidTrainingDataException if the file is malformed, or its provenance is misplaced or
     *         repeated
     * @throws java.io.UncheckedIOException if an implementation reports a failed read as unchecked, as
     *         {@link XmlTrainingData} does
     */
    default Optional<Provenance> readProvenance(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            return readProvenance(input);
        }
    }
}
