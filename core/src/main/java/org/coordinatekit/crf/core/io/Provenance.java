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
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Where the data in a training data document came from: its sources and free-form notes.
 *
 * <p>
 * A training data format that supports provenance records it through
 * {@link TrainingDataProvenanceWriter} and reads it back through
 * {@link TrainingDataProvenanceReader}. {@link XmlTrainingData} is the format that supports it
 * today. Provenance is for people reading the data, and training never consumes it. Both parts are
 * optional, so an empty provenance is legal. Instances are immutable and constructed through
 * {@link #builder()}:
 *
 * <pre>
 * <code>
 * Provenance provenance = Provenance.builder()
 *         .addSource(ProvenanceSource.builder("County open data portal").build())
 *         .notes("Tagged by hand; units normalized before tagging.")
 *         .build();
 * </code>
 * </pre>
 *
 * @see ProvenanceSource
 * @see TrainingDataProvenanceReader
 * @see TrainingDataProvenanceWriter
 */
@NullMarked
public final class Provenance {
    /**
     * Builder for {@link Provenance}.
     */
    public static final class Builder {
        private @Nullable String notes;
        private final List<ProvenanceSource> sources = new ArrayList<>();

        private Builder() {}

        /**
         * Adds a source after those already added.
         *
         * @param source the source to add
         * @return this builder
         * @throws NullPointerException if source is null
         */
        public Builder addSource(ProvenanceSource source) {
            sources.add(Objects.requireNonNull(source, "source may not be null"));
            return this;
        }

        /**
         * Builds the provenance with the current settings.
         *
         * @return an immutable provenance
         */
        public Provenance build() {
            return new Provenance(this);
        }

        /**
         * Sets the free-form notes, which may span several lines.
         *
         * <p>
         * Leading and trailing whitespace is stripped, each {@code \r\n} or {@code \r} becomes {@code \n},
         * and blank notes are held as {@code null}.
         *
         * @param notes the notes, or {@code null} for none
         * @return this builder
         * @throws IllegalArgumentException if the stripped notes contain a character that XML does not
         *         allow
         */
        public Builder notes(@Nullable String notes) {
            this.notes = notes == null || notes.isBlank() ? null : XmlProvenance.cleanValue("notes", notes);
            return this;
        }
    }

    private final @Nullable String notes;
    private final List<ProvenanceSource> sources;

    private Provenance(Builder builder) {
        this.notes = builder.notes;
        this.sources = List.copyOf(builder.sources);
    }

    /**
     * Returns a new builder for {@link Provenance}.
     *
     * @return a new builder with no sources and no notes
     */
    public static Builder builder() {
        return new Builder();
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof Provenance provenance && Objects.equals(notes, provenance.notes)
                && sources.equals(provenance.sources);
    }

    @Override
    public int hashCode() {
        return Objects.hash(notes, sources);
    }

    /**
     * Returns the free-form notes.
     *
     * @return the notes, or {@code null} if there are none
     */
    public @Nullable String notes() {
        return notes;
    }

    /**
     * Returns the sources in the order they were added.
     *
     * @return an unmodifiable list of sources, possibly empty
     */
    public List<ProvenanceSource> sources() {
        return sources;
    }

    @Override
    public String toString() {
        return "Provenance[notes=" + notes + ", sources=" + sources + "]";
    }
}
