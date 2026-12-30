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
import java.util.OptionalInt;

/**
 * Thrown when a {@link TrainingDataReviewer#review(Path, Path, int) review} finds stored sequences
 * that the tagger splits into other tokens.
 *
 * <p>
 * The model scores one tag per token of its own tokenization, so the stored tags of such a sequence
 * cannot be scored. An {@link AnnotationSession} with the {@link EntryFilters#misaligned
 * EntryFilters.misaligned} rule repairs the mismatch, unless the file lost the spacing between its
 * tokens. {@link #firstUnspaced()} identifies a sequence to check for that.
 */
@NullMarked
public final class TokenMismatchException extends RuntimeException implements CrfInputException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** The 1-based number of the first mismatched sequence. */
    private final int firstMismatched;
    /** The 1-based number of the sequence, or {@code 0} when there is none. */
    private final int firstUnspaced;
    /** The number of mismatched sequences. */
    private final int mismatchedCount;
    /** The number of entries in the file, tagged or not. */
    private final int totalCount;

    /**
     * Constructs the exception from what the review found. Sequence numbers are 1-based.
     *
     * @param inputFile the reviewed file, named in the message
     * @param totalCount the number of entries in the file, tagged or not
     * @param mismatchedCount the number of mismatched sequences
     * @param firstMismatched the first mismatched sequence
     * @param firstUnspaced the first mismatched sequence that has several tokens and no text between
     *        them, or {@code 0} when there is none
     */
    TokenMismatchException(
            Path inputFile,
            int totalCount,
            int mismatchedCount,
            int firstMismatched,
            int firstUnspaced
    ) {
        super(message(inputFile, totalCount, mismatchedCount, firstMismatched, firstUnspaced));
        this.firstMismatched = firstMismatched;
        this.firstUnspaced = firstUnspaced;
        this.mismatchedCount = mismatchedCount;
        this.totalCount = totalCount;
    }

    /**
     * Returns the 1-based number of the first mismatched sequence.
     *
     * @return the sequence number, in document order
     */
    public int firstMismatched() {
        return firstMismatched;
    }

    /**
     * Returns the 1-based number of the first mismatched sequence that has several tokens and no text
     * between them. Either the file lost its spacing, which retokenizing cannot restore, or the text
     * never had any, as in {@code $5}.
     *
     * @return the sequence number, or empty when every mismatched sequence has a single token or some
     *         text outside its tokens
     */
    public OptionalInt firstUnspaced() {
        return firstUnspaced == 0 ? OptionalInt.empty() : OptionalInt.of(firstUnspaced);
    }

    private static String message(
            Path inputFile,
            int totalCount,
            int mismatchedCount,
            int firstMismatched,
            int firstUnspaced
    ) {
        String advice = firstUnspaced == 0 ? "Retokenize the file first."
                : String.format(
                        Locale.getDefault(),
                        "Sequence %,d has no text between its tokens. Check that the file kept its spacing, then"
                                + " retokenize it.",
                        firstUnspaced
                );
        return String.format(
                Locale.getDefault(),
                "%,d of %,d entries in %s do not match the model's tokenizer (first: sequence %,d). %s",
                mismatchedCount,
                totalCount,
                inputFile,
                firstMismatched,
                advice
        );
    }

    /**
     * Returns the number of sequences that the tagger splits into other tokens.
     *
     * @return the count, at least {@code 1}
     */
    public int mismatchedCount() {
        return mismatchedCount;
    }

    /**
     * Returns the number of entries in the file, including the sequences that match and any untagged
     * entries.
     *
     * @return the count, at least {@link #mismatchedCount()}
     */
    public int totalCount() {
        return totalCount;
    }
}
