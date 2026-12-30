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
 * How far annotation has come through the sequences selected for it.
 *
 * <p>
 * The counts cover every selected sequence of the whole input, including those settled by earlier
 * runs and those that the selection rule failed on, and leave out the entries passed over.
 * {@link #left()} includes the sequence on screen, so it is at least 1, and the three counts add up
 * to the number of selected sequences. For example, 43 accepted, 3 skipped, and 14 left account for
 * 60 selected sequences.
 *
 * <p>
 * Instances are constructed via the nested {@link Builder}.
 */
public final class SessionProgress {
    /**
     * Builds a {@link SessionProgress}. All three counts are required.
     */
    public static final class Builder {
        private @Nullable Integer accepted;
        private @Nullable Integer left;
        private @Nullable Integer skipped;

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
         * Returns the progress with the counts that were set.
         *
         * @return the progress
         * @throws IllegalStateException if a count was never set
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
            return new SessionProgress(accepted, left, skipped);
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
    private final int skipped;

    private SessionProgress(int accepted, int left, int skipped) {
        this.accepted = accepted;
        this.left = left;
        this.skipped = skipped;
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
     * @return a new builder with no counts set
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
                && skipped == progress.skipped;
    }

    @Override
    public int hashCode() {
        return Objects.hash(accepted, left, skipped);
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
        return "SessionProgress[accepted=" + accepted + ", left=" + left + ", skipped=" + skipped + "]";
    }
}
