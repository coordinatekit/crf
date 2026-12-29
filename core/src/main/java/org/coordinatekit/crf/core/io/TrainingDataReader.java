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

import org.coordinatekit.crf.core.CrfInputException;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jspecify.annotations.NullMarked;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Reads training data as a stream of {@link TrainingEntry entries}, or of the training sequences
 * among them.
 *
 * <p>
 * Implementations of this interface parse training data from various formats (such as XML). An
 * implementation provides {@link #readEntries(InputStream)}, which returns every entry in document
 * order. An untagged entry that the format stores is returned in its place among the tagged ones,
 * as the {@link TrainingEntryWriter} contract requires. {@link #readSequences(InputStream)} leaves
 * out the untagged ones, so a caller that trains a CRF model never receives text without tags.
 *
 * <p>
 * An implementation reports a file it cannot use, such as a malformed one, with an unchecked
 * exception that implements {@link CrfInputException}, thrown from {@code readEntries} or from the
 * returned stream. {@link InvalidTrainingDataException} is one such exception. Callers rely on the
 * marker to tell a bad file from a defect in the program.
 *
 * <p>
 * The returned streams should be closed after use to release any underlying resources. When using
 * try-with-resources, the stream and any associated resources will be automatically closed.
 *
 * @param <T> the type of tag used in training sequences
 * @see XmlTrainingData
 */
@FunctionalInterface
@NullMarked
public interface TrainingDataReader<T extends Comparable<T>> {

    /**
     * Reads training data from an input stream and returns a stream of its entries.
     *
     * <p>
     * The caller is responsible for closing both the returned stream and the input stream.
     *
     * @param input the input stream to read training data from
     * @return every entry in document order, in a stream that should be closed after use
     * @throws IOException if an error occurs while reading the input stream
     * @throws InvalidTrainingDataException if the XML reader reads input that is not well-formed XML or
     *         carries a {@code DOCTYPE} declaration, from this call or from the returned stream
     * @throws java.io.UncheckedIOException if the XML reader fails to read the input, from this call or
     *         from the returned stream
     */
    Stream<TrainingEntry<T>> readEntries(InputStream input) throws IOException;

    /**
     * Reads training data from a file path and returns a stream of its entries.
     *
     * <p>
     * The returned stream must be closed after use to release the underlying file handle. Using
     * try-with-resources is recommended.
     *
     * @param path the path to the training data file
     * @return every entry in document order, in a stream that should be closed after use
     * @throws IOException if the file cannot be opened, or an implementation fails to read it
     * @throws InvalidTrainingDataException if the XML reader reads a file that is not well-formed XML
     *         or carries a {@code DOCTYPE} declaration, from this call or from the returned stream
     * @throws java.io.UncheckedIOException if the XML reader fails to read the file after opening it,
     *         from this call or from the returned stream
     */
    default Stream<TrainingEntry<T>> readEntries(Path path) throws IOException {
        return ManagedEntryStreams.readManaged(Files.newInputStream(path), this);
    }

    /**
     * Reads the training sequences from an input stream, leaving out untagged entries.
     *
     * <p>
     * The caller is responsible for closing both the returned stream and the input stream.
     *
     * @param input the input stream to read training data from
     * @return the tagged sequences in document order, in a stream that should be closed after use
     * @throws IOException if an error occurs while reading the input stream
     * @throws InvalidTrainingDataException if the XML reader reads input that is not well-formed XML or
     *         carries a {@code DOCTYPE} declaration, from this call or from the returned stream
     * @throws java.io.UncheckedIOException if the XML reader fails to read the input, from this call or
     *         from the returned stream
     */
    default Stream<TrainingSequence<T>> readSequences(InputStream input) throws IOException {
        return readEntries(input).flatMap(entry -> entry.sequence().stream());
    }

    /**
     * Reads the training sequences from a file path, leaving out untagged entries.
     *
     * <p>
     * The returned stream must be closed after use to release the underlying file handle.
     *
     * @param path the path to the training data file
     * @return the tagged sequences in document order, in a stream that should be closed after use
     * @throws IOException if the file cannot be opened, or an implementation fails to read it
     * @throws InvalidTrainingDataException if the XML reader reads a file that is not well-formed XML
     *         or carries a {@code DOCTYPE} declaration, from this call or from the returned stream
     * @throws java.io.UncheckedIOException if the XML reader fails to read the file after opening it,
     *         from this call or from the returned stream
     */
    default Stream<TrainingSequence<T>> readSequences(Path path) throws IOException {
        return readEntries(path).flatMap(entry -> entry.sequence().stream());
    }
}
