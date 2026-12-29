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

import java.io.Flushable;
import java.io.IOException;

/**
 * One open training data output, which takes {@link TrainingEntry entries} one at a time.
 *
 * <p>
 * The {@code TrainingData*} interfaces, such as {@link TrainingDataAppender},
 * {@link TrainingDataStreamer}, and {@link TrainingDataProvenanceWriter}, are roles that a format
 * implements. A writer is what one of them hands out: it is stateful and tied to a single output
 * destination. Callers write entries via {@link #write(TrainingEntry)}, optionally call
 * {@link #flush()} to make previously written entries durable, and must invoke {@link #close()} to
 * finalize the output.
 *
 * <p>
 * A writer stores every entry it is given, tagged or untagged, and a {@link TrainingDataReader} of
 * the same format returns each one in the position it was written. A tool that continues a file by
 * position depends on this. If an untagged entry such as {@code 123 Main St N/A} were dropped,
 * every later entry would move up by one.
 *
 * <p>
 * Every implementation's {@link #flush()} hands previously written entries to the destination.
 * Specific implementations document any durability guarantee beyond that.
 *
 * <p>
 * An implementation refuses an entry that its format cannot hold with an unchecked exception that
 * implements {@link org.coordinatekit.crf.core.CrfInputException}, before it writes any of that
 * entry. The writer stays usable afterward.
 *
 * @param <T> the type of tag used in training sequences
 * @see XmlTrainingData
 * @see TrainingDataReader
 */
@NullMarked
public interface TrainingEntryWriter<T extends Comparable<T>> extends AutoCloseable, Flushable {
    /**
     * Finalizes the output and releases any underlying resources.
     *
     * <p>
     * After {@code close} returns, further calls to {@link #write(TrainingEntry)} or {@link #flush()}
     * will throw {@link IOException}. Calling {@code close} more than once is permitted and is a no-op
     * after the first call.
     *
     * @throws IOException if an error occurs while finalizing the output
     */
    @Override
    void close() throws IOException;

    /**
     * Flushes any buffered output so that previously written entries are visible to other readers of
     * the same destination.
     *
     * <p>
     * An implementation must pass every previously written entry on to the destination before this
     * method returns, so that they remain there if the process dies without calling {@link #close()}.
     * The document may still lack its closing marker. Whether the entries also survive an operating
     * system crash or a power loss is implementation-defined; see the factory method that produced this
     * writer for details.
     *
     * @throws IOException if an error occurs while flushing
     */
    @Override
    void flush() throws IOException;

    /**
     * Writes a single entry to the output.
     *
     * <p>
     * The entry is serialized in the format defined by the writer's implementation. The output position
     * advances after the call returns.
     *
     * @param entry the entry to write, tagged or untagged
     * @throws IOException if an error occurs while writing
     * @throws InvalidTrainingDataException if the XML writer is given an empty token or text that XML
     *         does not allow
     */
    void write(TrainingEntry<T> entry) throws IOException;
}
