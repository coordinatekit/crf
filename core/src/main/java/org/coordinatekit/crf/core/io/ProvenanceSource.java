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

import java.time.LocalDate;
import java.util.Objects;

/**
 * One source of the data in a training data file, such as an open data portal or an internal
 * export.
 *
 * <p>
 * A source has a name and, optionally, the location it was obtained from, the license it is under,
 * and the date it was retrieved. Every string is stripped of leading and trailing whitespace, and a
 * blank optional value is held as {@code null}. Interior whitespace is kept, except that each
 * {@code \r\n} or {@code \r} becomes {@code \n}. Instances are immutable and constructed through
 * {@link #builder(String)}:
 *
 * <pre>
 * <code>
 * ProvenanceSource source = ProvenanceSource.builder("County open data portal, street addresses")
 *         .license("CC-BY-4.0")
 *         .location("https://data.example.gov/addresses")
 *         .retrieved(LocalDate.of(2026, 11, 2))
 *         .build();
 * </code>
 * </pre>
 *
 * @see Provenance
 */
@NullMarked
public final class ProvenanceSource {
    /**
     * Builder for {@link ProvenanceSource}.
     */
    public static final class Builder {
        private @Nullable String license;
        private @Nullable String location;
        private final String name;
        private @Nullable LocalDate retrieved;

        private Builder(String name) {
            this.name = name;
        }

        /**
         * Builds the source with the current settings.
         *
         * @return an immutable source
         */
        public ProvenanceSource build() {
            return new ProvenanceSource(this);
        }

        private static @Nullable String cleanToNull(String field, @Nullable String value) {
            if (value == null || value.isBlank()) {
                return null;
            }
            return XmlProvenance.cleanValue(field, value);
        }

        /**
         * Sets the license the data is under.
         *
         * @param license the license, such as {@code CC-BY-4.0}, or {@code null} if unrecorded
         * @return this builder
         * @throws IllegalArgumentException if the stripped license contains a character that XML does not
         *         allow
         */
        public Builder license(@Nullable String license) {
            this.license = cleanToNull("license", license);
            return this;
        }

        /**
         * Sets where the data was obtained.
         *
         * @param location the location, such as a URL or a path, or {@code null} if unrecorded
         * @return this builder
         * @throws IllegalArgumentException if the stripped location contains a character that XML does not
         *         allow
         */
        public Builder location(@Nullable String location) {
            this.location = cleanToNull("location", location);
            return this;
        }

        /**
         * Sets the date the data was retrieved.
         *
         * @param retrieved the retrieval date, or {@code null} if unrecorded
         * @return this builder
         */
        public Builder retrieved(@Nullable LocalDate retrieved) {
            this.retrieved = retrieved;
            return this;
        }
    }

    private final @Nullable String license;
    private final @Nullable String location;
    private final String name;
    private final @Nullable LocalDate retrieved;

    private ProvenanceSource(Builder builder) {
        this.license = builder.license;
        this.location = builder.location;
        this.name = builder.name;
        this.retrieved = builder.retrieved;
    }

    /**
     * Returns a new builder for a source with the given name.
     *
     * @param name the name of the source
     * @return a new builder with no optional values set
     * @throws NullPointerException if name is null
     * @throws IllegalArgumentException if name is blank, or contains a character that XML does not
     *         allow once stripped
     */
    public static Builder builder(String name) {
        Objects.requireNonNull(name, "name may not be null");
        if (name.isBlank()) {
            throw new IllegalArgumentException("name may not be blank");
        }
        return new Builder(XmlProvenance.cleanValue("name", name));
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof ProvenanceSource source && Objects.equals(license, source.license)
                && Objects.equals(location, source.location) && name.equals(source.name)
                && Objects.equals(retrieved, source.retrieved);
    }

    @Override
    public int hashCode() {
        return Objects.hash(license, location, name, retrieved);
    }

    /**
     * Returns the license the data is under.
     *
     * @return the license, or {@code null} if unrecorded
     */
    public @Nullable String license() {
        return license;
    }

    /**
     * Returns where the data was obtained.
     *
     * @return the location, or {@code null} if unrecorded
     */
    public @Nullable String location() {
        return location;
    }

    /**
     * Returns the name of the source.
     *
     * @return the name, never blank
     */
    public String name() {
        return name;
    }

    /**
     * Returns the date the data was retrieved.
     *
     * @return the retrieval date, or {@code null} if unrecorded
     */
    public @Nullable LocalDate retrieved() {
        return retrieved;
    }

    @Override
    public String toString() {
        return "ProvenanceSource[license=" + license + ", location=" + location + ", name=" + name + ", retrieved="
                + retrieved + "]";
    }
}
