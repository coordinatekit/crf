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

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Where a session is in its input, and how many of the selected sequences it has settled.
 *
 * <p>
 * {@link #sequenceNumber()} is a position among all entries of the input, and
 * {@link #totalSequences()} is their number. The three counts cover only the selected sequences of
 * the whole input, including those settled by earlier runs and those that the selection rule failed
 * on, and leave out the entries passed over. {@link #left()} includes the sequence on screen, so it
 * is at least 1, and the three counts add up to the number of selected sequences. For example, 43
 * accepted, 3 skipped, and 14 left account for 60 selected sequences.
 *
 * <p>
 * Instances are constructed via the nested {@link Builder}.
 */
public final class SessionProgress {
    /**
     * Builds a {@link SessionProgress}. All three counts and the {@link #position(int, int) position}
     * are required.
     */
    public static final class Builder {
        private @Nullable Integer accepted;
        private @Nullable Integer left;
        private int sequenceNumber;
        private @Nullable Integer skipped;
        private int totalSequences;

        private Builder() {}

        /**
         * Sets the number of accepted sequences.
         *
         * @param accepted the accepted sequences
         * @return this builder
         * @throws IllegalArgumentException if {@code accepted} is negative
         */
        public Builder accepted(int accepted) {
            if (accepted < 0) {
                throw new IllegalArgumentException("accepted must not be negative, got: " + accepted);
            }
            this.accepted = accepted;
            return this;
        }

        /**
         * Returns the progress with the counts and the position that were set.
         *
         * @return the progress
         * @throws IllegalStateException if a count or the position was never set
         */
        public SessionProgress build() {
            if (accepted == null) {
                throw new IllegalStateException("accepted must be set");
            }
            if (left == null) {
                throw new IllegalStateException("left must be set");
            }
            if (skipped == null) {
                throw new IllegalStateException("skipped must be set");
            }
            if (sequenceNumber == 0) {
                throw new IllegalStateException("position must be set");
            }
            return new SessionProgress(accepted, left, sequenceNumber, skipped, totalSequences);
        }

        /**
         * Sets the number of sequences left, including the one on screen.
         *
         * @param left the sequences left
         * @return this builder
         * @throws IllegalArgumentException if {@code left} is less than 1
         */
        public Builder left(int left) {
            if (left < 1) {
                throw new IllegalArgumentException("left must be at least 1, got: " + left);
            }
            this.left = left;
            return this;
        }

        /**
         * Sets where the sequence on screen falls among the entries of the input.
         *
         * @param sequenceNumber the 1-based position of the sequence
         * @param totalSequences the number of entries in the input
         * @return this builder
         * @throws IllegalArgumentException if {@code sequenceNumber < 1} or
         *         {@code totalSequences < sequenceNumber}
         */
        public Builder position(int sequenceNumber, int totalSequences) {
            if (sequenceNumber < 1) {
                throw new IllegalArgumentException("sequenceNumber must be at least 1, got: " + sequenceNumber);
            }
            if (totalSequences < sequenceNumber) {
                throw new IllegalArgumentException(
                        "totalSequences must be at least sequenceNumber, got: totalSequences=" + totalSequences
                                + ", sequenceNumber=" + sequenceNumber
                );
            }
            this.sequenceNumber = sequenceNumber;
            this.totalSequences = totalSequences;
            return this;
        }

        /**
         * Sets the number of skipped sequences, including those that failed before they could be presented.
         *
         * @param skipped the skipped sequences
         * @return this builder
         * @throws IllegalArgumentException if {@code skipped} is negative
         */
        public Builder skipped(int skipped) {
            if (skipped < 0) {
                throw new IllegalArgumentException("skipped must not be negative, got: " + skipped);
            }
            this.skipped = skipped;
            return this;
        }
    }

    private final int accepted;
    private final int left;
    private final int sequenceNumber;
    private final int skipped;
    private final int totalSequences;

    private SessionProgress(int accepted, int left, int sequenceNumber, int skipped, int totalSequences) {
        this.accepted = accepted;
        this.left = left;
        this.sequenceNumber = sequenceNumber;
        this.skipped = skipped;
        this.totalSequences = totalSequences;
    }

    /**
     * Returns the number of accepted sequences.
     *
     * @return the accepted sequences
     */
    public int accepted() {
        return accepted;
    }

    /**
     * Returns a new builder for {@link SessionProgress}.
     *
     * @return a new builder with no values set
     */
    public static Builder builder() {
        return new Builder();
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof SessionProgress progress && accepted == progress.accepted && left == progress.left
                && sequenceNumber == progress.sequenceNumber && skipped == progress.skipped
                && totalSequences == progress.totalSequences;
    }

    @Override
    public int hashCode() {
        return Objects.hash(accepted, left, sequenceNumber, skipped, totalSequences);
    }

    /**
     * Returns the number of sequences left, including the one on screen.
     *
     * @return the sequences left, at least 1
     */
    public int left() {
        return left;
    }

    /**
     * Returns the 1-based position of the sequence on screen among the entries of the input.
     *
     * @return the sequence number
     */
    public int sequenceNumber() {
        return sequenceNumber;
    }

    /**
     * Returns the number of skipped sequences, including those that failed before they could be
     * presented.
     *
     * @return the skipped sequences
     */
    public int skipped() {
        return skipped;
    }

    @Override
    public String toString() {
        return "SessionProgress[accepted=" + accepted + ", left=" + left + ", sequenceNumber=" + sequenceNumber
                + ", skipped=" + skipped + ", totalSequences=" + totalSequences + "]";
    }

    /**
     * Returns the number of entries in the input.
     *
     * @return the number of entries, including those passed over
     */
    public int totalSequences() {
        return totalSequences;
    }
}
