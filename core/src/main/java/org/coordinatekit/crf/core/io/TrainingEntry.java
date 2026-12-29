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

import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;

/**
 * One entry of training data: a tagged {@link TrainingSequence}, or text that has no tags.
 *
 * <p>
 * An untagged entry records an example that was set aside, such as {@code 123 Main St N/A}, in its
 * position among the tagged ones. It holds the text alone and is never trained on. A
 * {@link TrainingDataReader} returns both kinds from
 * {@link TrainingDataReader#readEntries(java.io.InputStream) readEntries} and only the tagged ones
 * from {@link TrainingDataReader#readSequences(java.io.InputStream) readSequences}.
 *
 * <p>
 * Entries have identity equality.
 *
 * @param <T> the type of tag used in training sequences
 * @see TrainingEntryWriter
 */
@NullMarked
public final class TrainingEntry<T extends Comparable<T>> {
    private final @Nullable TrainingSequence<T> sequence;
    private final String surface;

    private TrainingEntry(@Nullable TrainingSequence<T> sequence, String surface) {
        this.sequence = sequence;
        this.surface = surface;
    }

    /**
     * Returns the tagged sequence of this entry.
     *
     * @return the sequence, or empty when the entry is untagged
     */
    public Optional<TrainingSequence<T>> sequence() {
        return Optional.ofNullable(sequence);
    }

    /**
     * Returns the text of this entry, tagged or not.
     *
     * @return the sequence's {@link TrainingSequence#surface() surface}, or the text of an untagged
     *         entry
     */
    public String surface() {
        return surface;
    }

    /**
     * Returns an entry that holds a tagged sequence.
     *
     * @param sequence the tagged sequence
     * @param <T> the type of tag used in training sequences
     * @return a tagged entry
     * @throws NullPointerException if sequence is null
     */
    public static <T extends Comparable<T>> TrainingEntry<T> tagged(TrainingSequence<T> sequence) {
        Objects.requireNonNull(sequence, "sequence may not be null");
        return new TrainingEntry<>(sequence, sequence.surface());
    }

    /**
     * Returns an entry that holds text with no tags.
     *
     * <p>
     * Empty text is allowed, because an entry keeps its position even when there is nothing in it.
     *
     * @param text the text, taken verbatim
     * @param <T> the type of tag used in training sequences
     * @return an untagged entry
     * @throws NullPointerException if text is null
     */
    public static <T extends Comparable<T>> TrainingEntry<T> untagged(String text) {
        Objects.requireNonNull(text, "text may not be null");
        return new TrainingEntry<>(null, text);
    }
}
