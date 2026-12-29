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

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Parser-free inputs for {@link ReviewRunner}.
 *
 * <p>
 * This immutable, builder-driven class carries the data a review run needs: the input file, the
 * model, the output file, the flagging threshold, and the sequence to start at. It does not depend
 * on a command-line parser, so any CLI framework can build one and hand it to
 * {@link ReviewRunner#run(ReviewConfiguration, ReviewRunner.ReviewerFactory)}.
 *
 * <p>
 * Example usage:
 *
 * <pre>
 * <code>
 * ReviewConfiguration configuration = ReviewConfiguration.builder()
 *         .input(Path.of("labeled.xml"))
 *         .model(Path.of("model.crf"))
 *         .output(Path.of("reviewed.xml"))
 *         .threshold(0.90)
 *         .build();
 * </code>
 * </pre>
 *
 * @see ReviewRunner
 * @see Builder
 */
@NullMarked
public final class ReviewConfiguration {
    /**
     * Builder for constructing {@link ReviewConfiguration} instances.
     *
     * <p>
     * {@link #input(Path)}, {@link #model(Path)}, and {@link #output(Path)} are required. The start
     * position defaults to {@link #DEFAULT_START_AT} and the threshold to {@link #DEFAULT_THRESHOLD}.
     */
    public static final class Builder {
        private @Nullable Path input;
        private @Nullable Path model;
        private @Nullable Path output;
        private int startAt = DEFAULT_START_AT;
        private double threshold = DEFAULT_THRESHOLD;

        private Builder() {}

        /**
         * Builds the configuration with the current settings.
         *
         * @return an immutable configuration instance
         * @throws IllegalStateException if the input, model, or output path was not set
         */
        public ReviewConfiguration build() {
            if (input == null) {
                throw new IllegalStateException("input must be set");
            }
            if (model == null) {
                throw new IllegalStateException("model must be set");
            }
            if (output == null) {
                throw new IllegalStateException("output must be set");
            }
            return new ReviewConfiguration(this);
        }

        /**
         * Sets the path to the training data file to review.
         *
         * @param input the input file path
         * @return this builder
         */
        public Builder input(Path input) {
            this.input = input;
            return this;
        }

        /**
         * Sets the path to the serialized model that scores the stored tags.
         *
         * @param model the model path
         * @return this builder
         */
        public Builder model(Path model) {
            this.model = model;
            return this;
        }

        /**
         * Sets the path to the output file; must be absent or empty, and must differ from the input.
         *
         * @param output the output file path
         * @return this builder
         */
        public Builder output(Path output) {
            this.output = output;
            return this;
        }

        /**
         * Sets the 1-based number of the first sequence to review. Untagged entries count toward the
         * number. Earlier entries are written as stored.
         *
         * @param startAt the sequence number
         * @return this builder
         * @throws IllegalArgumentException if {@code startAt} is less than {@code 1}
         */
        public Builder startAt(int startAt) {
            if (startAt < 1) {
                throw new IllegalArgumentException("startAt must be at least 1, got: " + startAt);
            }
            this.startAt = startAt;
            return this;
        }

        /**
         * Sets the probability below which a stored tag flags its sequence.
         *
         * @param threshold the threshold, in the closed interval {@code [0.0, 1.0]}
         * @return this builder
         * @throws IllegalArgumentException if the threshold is {@code NaN} or outside {@code [0.0, 1.0]}
         */
        public Builder threshold(double threshold) {
            if (Double.isNaN(threshold) || threshold < 0.0 || threshold > 1.0) {
                throw new IllegalArgumentException("threshold must be in [0.0, 1.0], got: " + threshold);
            }
            this.threshold = threshold;
            return this;
        }
    }

    /** The default start position used when none is set on the {@link Builder}. */
    public static final int DEFAULT_START_AT = 1;

    /**
     * The {@link #DEFAULT_START_AT} as a compile-time {@code String}, for annotation values such as
     * picocli's {@code @Option(defaultValue = ...)}, which require a constant expression.
     */
    public static final String DEFAULT_START_AT_TEXT = "1";

    /** The default flagging threshold used when none is set on the {@link Builder}. */
    public static final double DEFAULT_THRESHOLD = 0.80;

    /**
     * The {@link #DEFAULT_THRESHOLD} as a compile-time {@code String}, for annotation values such as
     * picocli's {@code @Option(defaultValue = ...)}, which require a constant expression.
     */
    public static final String DEFAULT_THRESHOLD_TEXT = "0.80";

    private final Path input;
    private final Path model;
    private final Path output;
    private final int startAt;
    private final double threshold;

    private ReviewConfiguration(Builder builder) {
        this.input = Objects.requireNonNull(builder.input);
        this.model = Objects.requireNonNull(builder.model);
        this.output = Objects.requireNonNull(builder.output);
        this.startAt = builder.startAt;
        this.threshold = builder.threshold;
    }

    /**
     * Returns a new {@link Builder} instance for constructing a configuration.
     *
     * @return a new builder with default values
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the path to the training data file to review.
     *
     * @return the input file path
     */
    public Path input() {
        return input;
    }

    /**
     * Returns the path to the serialized model. The factory decides how to materialize a
     * {@link org.coordinatekit.crf.core.tag.CrfTagger CrfTagger} from it.
     *
     * @return the model path
     */
    public Path model() {
        return model;
    }

    /**
     * Returns the path to the output file; must be absent or empty, and must differ from the input.
     *
     * @return the output file path
     */
    public Path output() {
        return output;
    }

    /**
     * Returns the 1-based number of the first sequence to review. Untagged entries count toward the
     * number.
     *
     * @return the sequence number, at least {@code 1}
     */
    public int startAt() {
        return startAt;
    }

    /**
     * Returns the probability below which a stored tag flags its sequence.
     *
     * @return the threshold, in the closed interval {@code [0.0, 1.0]}
     */
    public double threshold() {
        return threshold;
    }
}
