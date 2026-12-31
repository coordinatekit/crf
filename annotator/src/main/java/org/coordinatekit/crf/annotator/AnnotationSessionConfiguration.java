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

import org.coordinatekit.crf.core.io.TrainingDataAppender;
import org.coordinatekit.crf.core.io.TrainingDataProvenanceReader;
import org.coordinatekit.crf.core.io.TrainingDataProvenanceWriter;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.BiFunction;

/**
 * The files of an {@link AnnotationSession}, with their formats, as
 * {@link AnnotationSessionRunner#run} takes them.
 *
 * <p>
 * The output holds one entry for each settled entry of the input, so running again with the same
 * configuration continues where the last run stopped. A new output holds the input's entries and,
 * when the formats support it, its provenance. Comments and anything else in the input besides
 * those two are not kept.
 *
 * <p>
 * Instances are constructed via the nested {@link Builder}, and no file is touched until the
 * session runs.
 *
 * @param <T> the tag type
 */
@NullMarked
public final class AnnotationSessionConfiguration<T extends Comparable<T>> {
    /**
     * Builder for {@link AnnotationSessionConfiguration}.
     *
     * <p>
     * {@link #commandName(String)}, {@link #input(Path, TrainingDataReader)}, and
     * {@link #output(Path, TrainingDataReader)} are all required.
     *
     * @param <T> the tag type
     */
    public static final class Builder<T extends Comparable<T>> {
        private @Nullable String commandName;
        /** Creates the files once the input is known. It holds the output, with both of its roles. */
        private @Nullable BiFunction<Path, TrainingDataReader<T>, SessionFiles<T>> files;
        private @Nullable Path input;
        private @Nullable TrainingDataReader<T> inputReader;

        private Builder() {}

        /**
         * Builds the configuration.
         *
         * @return a new {@link AnnotationSessionConfiguration}
         * @throws IllegalStateException if a required value has not been set, or if the input reader is a
         *         {@link TrainingDataProvenanceReader} and the output format is not a
         *         {@link TrainingDataProvenanceWriter}
         */
        public AnnotationSessionConfiguration<T> build() {
            if (commandName == null) {
                throw new IllegalStateException("commandName must be set");
            } else if (input == null || inputReader == null) {
                throw new IllegalStateException("input must be set");
            } else if (files == null) {
                throw new IllegalStateException("output must be set");
            }
            return new AnnotationSessionConfiguration<>(commandName, files.apply(input, inputReader));
        }

        /**
         * Sets the name that starts the failure messages of the run, such as {@code crf review}.
         *
         * @param commandName the name of the command that runs the session
         * @return this builder
         * @throws IllegalArgumentException if {@code commandName} is blank
         * @throws NullPointerException if {@code commandName} is {@code null}
         */
        public Builder<T> commandName(String commandName) {
            Objects.requireNonNull(commandName, "commandName must not be null");
            if (commandName.isBlank()) {
                throw new IllegalArgumentException("commandName must not be blank");
            }
            this.commandName = commandName;
            return this;
        }

        /**
         * Sets the file that the session takes its entries from.
         *
         * <p>
         * When the reader is a {@link TrainingDataProvenanceReader}, the input's provenance is carried over
         * to a new output. To drop it, pass {@code format::readEntries}.
         *
         * @param input the input file
         * @param inputReader the reader of the input's format
         * @return this builder
         * @throws NullPointerException if either argument is {@code null}
         * @see UntaggedPlainTextReader
         */
        public Builder<T> input(Path input, TrainingDataReader<T> inputReader) {
            this.input = Objects.requireNonNull(input, "input must not be null");
            this.inputReader = Objects.requireNonNull(inputReader, "inputReader must not be null");
            return this;
        }

        /**
         * Sets the file that the session writes, or continues when it already holds entries.
         *
         * @param output the output file
         * @param outputFormat the format of the output, which reads it and appends to it
         * @param <F> the output format type
         * @return this builder
         * @throws NullPointerException if either argument is {@code null}
         */
        public <F extends TrainingDataReader<T> & TrainingDataAppender<T>> Builder<T> output(
                Path output,
                F outputFormat
        ) {
            Objects.requireNonNull(output, "output must not be null");
            Objects.requireNonNull(outputFormat, "outputFormat must not be null");
            this.files = (input, inputReader) -> new SessionFiles<>(input, inputReader, output, outputFormat);
            return this;
        }
    }

    private final String commandName;
    private final SessionFiles<T> files;

    private AnnotationSessionConfiguration(String commandName, SessionFiles<T> files) {
        this.commandName = commandName;
        this.files = files;
    }

    /**
     * Returns a new builder for {@link AnnotationSessionConfiguration}.
     *
     * @param <T> the tag type
     * @return a new builder with no values set
     */
    public static <T extends Comparable<T>> Builder<T> builder() {
        return new Builder<>();
    }

    /**
     * Returns the name that starts the failure messages of the run.
     *
     * @return the command name
     */
    public String commandName() {
        return commandName;
    }

    /** Returns the files of the session. */
    SessionFiles<T> files() {
        return files;
    }

    /**
     * Returns the file that the session takes its entries from.
     *
     * @return the input file
     */
    public Path input() {
        return files.input();
    }

    /**
     * Returns the file that the session writes.
     *
     * @return the output file
     */
    public Path output() {
        return files.output();
    }
}
