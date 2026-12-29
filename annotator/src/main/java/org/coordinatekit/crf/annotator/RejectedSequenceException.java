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

import org.coordinatekit.crf.core.CrfInputException;
import org.jspecify.annotations.NullMarked;

import java.io.Serial;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Thrown when a {@link TrainingDataReviewer#review(Path, Path, int) review} finds stored sequences
 * whose surface the tagger rejects.
 *
 * <p>
 * A rejected sequence has no scores, and retokenizing does not repair it. The cause is the tagger's
 * exception for the first one. The file may also hold sequences that the tagger splits into other
 * tokens. Those are reported, with {@link TokenMismatchException}, only once no sequence is
 * rejected.
 */
@NullMarked
public final class RejectedSequenceException extends RuntimeException implements CrfInputException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** The 1-based number of the first rejected sequence. */
    private final int firstRejected;
    /** The number of rejected sequences. */
    private final int rejectedCount;
    /** The number of entries in the file, tagged or not. */
    private final int totalCount;

    /**
     * Constructs the exception from what the review found.
     *
     * @param inputFile the reviewed file, named in the message
     * @param totalCount the number of entries in the file, tagged or not
     * @param rejectedCount the number of rejected sequences
     * @param firstRejected the 1-based number of the first rejected sequence
     * @param cause the tagger's exception for the first rejected sequence, whose message is quoted
     */
    RejectedSequenceException(
            Path inputFile,
            int totalCount,
            int rejectedCount,
            int firstRejected,
            RuntimeException cause
    ) {
        super(message(inputFile, totalCount, rejectedCount, firstRejected, cause), cause);
        this.firstRejected = firstRejected;
        this.rejectedCount = rejectedCount;
        this.totalCount = totalCount;
    }

    /**
     * Returns the 1-based number of the first rejected sequence.
     *
     * @return the sequence number, in document order
     */
    public int firstRejected() {
        return firstRejected;
    }

    private static String message(
            Path inputFile,
            int totalCount,
            int rejectedCount,
            int firstRejected,
            RuntimeException cause
    ) {
        String reason = cause.getMessage();
        return String.format(
                Locale.getDefault(),
                "%,d of %,d sequences in %s were rejected by the tagger (first: sequence %,d)%s",
                rejectedCount,
                totalCount,
                inputFile,
                firstRejected,
                reason == null ? "" : ": " + reason.replaceAll("\\R+", " ")
        );
    }

    /**
     * Returns the number of sequences that the tagger rejects.
     *
     * @return the count, at least {@code 1}
     */
    public int rejectedCount() {
        return rejectedCount;
    }

    /**
     * Returns the number of entries in the file, including the sequences that the tagger accepts and
     * any untagged entries.
     *
     * @return the count, at least {@link #rejectedCount()}
     */
    public int totalCount() {
        return totalCount;
    }
}
