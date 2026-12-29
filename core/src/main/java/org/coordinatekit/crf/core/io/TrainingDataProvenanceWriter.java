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
import java.io.OutputStream;

/**
 * Opens training entry writers that record provenance in a fresh document.
 *
 * <p>
 * Provenance support is optional for a training data format. A format that cannot record provenance
 * does not implement this interface, and its documents are written through
 * {@link TrainingDataStreamer} alone. A format that also implements {@link TrainingDataStreamer}
 * writes the same format through both.
 *
 * <p>
 * The writers it opens follow the {@link TrainingEntryWriter} contract, so a format that cannot
 * store untagged text does not implement this interface.
 *
 * @param <T> the type of tag used in training sequences
 * @see Provenance
 * @see TrainingDataProvenanceReader
 * @see XmlTrainingData
 */
@FunctionalInterface
@NullMarked
public interface TrainingDataProvenanceWriter<T extends Comparable<T>> {
    /**
     * Opens a training entry writer whose fresh document records the given provenance.
     *
     * <p>
     * The writer follows the {@link TrainingDataStreamer#writer(OutputStream)} contract: it takes
     * ownership of the stream and closes it on {@link TrainingEntryWriter#close()}, and the output is a
     * valid document only after {@code close()} returns. If this method throws, the stream is left open
     * for the caller to close.
     *
     * @param output the output stream to write training data to
     * @param provenance the provenance to record
     * @return a writer positioned to emit new entries
     * @throws IOException if writing the envelope or the provenance fails
     * @throws NullPointerException if provenance is null
     */
    TrainingEntryWriter<T> writer(OutputStream output, Provenance provenance) throws IOException;
}
