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

import java.io.IOException;
import java.nio.file.Path;

/**
 * Appends to training data files, and recovers one that a killed run left unfinished.
 *
 * <p>
 * Implementations of this interface support adding new training entries to a file on disk without
 * rewriting the existing content. Fresh files are initialized with the appropriate envelope (such
 * as an XML prolog and root element); existing files are {@link #recover(Path) recovered}, their
 * close marker is removed, and subsequent writes are appended in place. The close marker is
 * restored when the returned writer is closed.
 *
 * <p>
 * The writers it opens follow the {@link TrainingEntryWriter} contract, so a format that cannot
 * store untagged text does not implement this interface.
 *
 * <p>
 * An implementation reports a file it cannot use with an unchecked exception that implements
 * {@link CrfInputException}, such as {@link InvalidTrainingDataException}. Callers may rely on
 * {@link TrainingEntryWriter#flush()} to keep appended entries in the file if the process dies
 * before the writer is closed, and on {@link #recover(Path)} to make that file complete again.
 *
 * @param <T> the type of tag used in training sequences
 * @see TrainingEntryWriter
 * @see XmlTrainingData
 */
public interface TrainingDataAppender<T extends Comparable<T>> {
    /**
     * Opens a training entry writer that appends to the given file.
     *
     * <p>
     * If the file is missing or empty, the implementation initializes it with the format's envelope. An
     * existing file is first {@link #recover(Path) recovered}, so new entries never follow a partly
     * written one. An {@link InvalidTrainingDataException} is thrown without modifying the file if it
     * cannot be recovered or appended to.
     *
     * <p>
     * The returned writer must be closed to finalize the file. The file is a valid document only after
     * {@link TrainingEntryWriter#close()} returns.
     *
     * @param output the path of the training data file to append to
     * @return a writer positioned to append new entries
     * @throws IOException if the file cannot be opened, read, or prepared for append
     * @throws InvalidTrainingDataException if the existing file cannot be recovered or appended to
     */
    TrainingEntryWriter<T> appendingWriter(Path output) throws IOException;

    /**
     * Completes a training data file that a killed run left unfinished.
     *
     * <p>
     * A partly written last entry is dropped, and the file is completed. Every whole entry is kept. A
     * complete file is left as it is, byte for byte, and a missing or empty file is left alone too. A
     * file damaged anywhere else is rejected and is not changed. The message of the exception names the
     * file, because callers print it as it is.
     *
     * <p>
     * Call this before reading a file that is going to be continued, and read the recovered file.
     * Otherwise a partly written entry that still parses is read, and then dropped when the file is
     * appended to.
     *
     * <p>
     * An empty method body is correct only for a format that can never leave a partial entry. A format
     * with one entry per line is not one: a last line cut in the middle of a token can still parse, and
     * would count as a finished entry.
     *
     * @param output the path of the training data file to recover
     * @throws IOException if the file cannot be read or rewritten
     * @throws InvalidTrainingDataException if the file is damaged somewhere other than its unfinished
     *         end, or is one the implementation cannot append to
     */
    void recover(Path output) throws IOException;
}
