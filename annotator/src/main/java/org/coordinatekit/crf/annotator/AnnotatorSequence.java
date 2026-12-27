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

import org.coordinatekit.crf.core.Sequence;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.tag.TagScore;
import org.coordinatekit.crf.core.tag.TaggedPositionedToken;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.function.ToDoubleFunction;

/**
 * A single sequence to present to a user for tagging.
 *
 * <p>
 * The sequence carries a non-empty, immutable list of {@link AnnotatorToken} entries, one per
 * token, each bundling the data the user-interface needs to render and edit that token.
 *
 * <p>
 * {@link #builder(Sequence)} starts from a tagger's output and {@link #builder(List, TagProvider)}
 * starts from untagged tokens. Either can begin from tags chosen earlier through
 * {@link Builder#initialTags(List) initialTags}, for example to review stored training data.
 *
 * <pre>
 * <code>
 * AnnotatorSequence&lt;String&gt; sequence = AnnotatorSequence.builder(tokens, tagProvider)
 *         .position(1, 10)
 *         .initialTags(storedTags)
 *         .build();
 * </code>
 * </pre>
 *
 * @param <T> the tag type
 */
public final class AnnotatorSequence<T extends Comparable<T>> {
    /**
     * Builds an {@link AnnotatorSequence}. The {@link #position(int, int) position} is required and
     * every other setting is optional.
     *
     * @param <T> the tag type
     */
    public static final class Builder<T extends Comparable<T>> {
        private final @Nullable Double addedTagScore;
        private final List<T> defaultInitialTags;
        private @Nullable List<Set<Feature>> features;
        private @Nullable List<T> initialTags;
        private @Nullable ToDoubleFunction<List<T>> probabilityFunction;
        private final List<Map<T, @Nullable Double>> scoreMaps;
        private int sequenceNumber;
        private final boolean tagged;
        private final List<String> tokens;
        private int totalSequences;
        private @Nullable List<Set<Feature>> verboseFeatures;

        private Builder(
                List<String> tokens,
                List<Map<T, @Nullable Double>> scoreMaps,
                List<T> defaultInitialTags,
                boolean tagged
        ) {
            this.addedTagScore = tagged ? 0.0 : null;
            this.defaultInitialTags = defaultInitialTags;
            this.scoreMaps = scoreMaps;
            this.tagged = tagged;
            this.tokens = tokens;
        }

        /**
         * Returns a new sequence from the current settings.
         *
         * @return a new annotator sequence
         * @throws IllegalArgumentException if the size of the initial tags or of either feature list
         *         differs from the token count
         * @throws IllegalStateException if the position was never set, or a probability function was
         *         supplied for a sequence that no tagger produced
         */
        public AnnotatorSequence<T> build() {
            if (sequenceNumber == 0) {
                throw new IllegalStateException("position must be set");
            }
            if (probabilityFunction != null && !tagged) {
                throw new IllegalStateException("probabilityFunction must not be set without a tagged sequence");
            }
            validateSize("initialTags", initialTags);
            validateSize("features", features);
            validateSize("verboseFeatures", verboseFeatures);

            List<AnnotatorToken<T>> annotatorTokens = new ArrayList<>(tokens.size());
            for (int index = 0; index < tokens.size(); index++) {
                Map<T, @Nullable Double> scoreMap = new LinkedHashMap<>(scoreMaps.get(index));
                T initialTag = defaultInitialTags.get(index);
                if (initialTags != null) {
                    initialTag = initialTags.get(index);
                    scoreMap.putIfAbsent(initialTag, addedTagScore);
                }
                annotatorTokens.add(
                        new AnnotatorToken<>(
                                tokens.get(index),
                                features != null ? features.get(index) : Set.of(),
                                initialTag,
                                scoreMap.get(initialTag),
                                scoreMap,
                                verboseFeatures != null ? verboseFeatures.get(index) : Set.of()
                        )
                );
            }
            return new AnnotatorSequence<>(
                    sequenceNumber,
                    totalSequences,
                    annotatorTokens,
                    FeatureAvailability.of(features != null, verboseFeatures != null),
                    probabilityFunction
            );
        }

        private static @Nullable List<Set<Feature>> copyFeatures(@Nullable List<Set<Feature>> features) {
            return features != null ? features.stream().map(Set::copyOf).toList() : null;
        }

        /**
         * Sets the key display features, in token order. They populate {@link AnnotatorToken#features()}.
         *
         * @param features the per-token key display features, or {@code null} when not configured
         * @return this builder
         */
        public Builder<T> features(@Nullable List<Set<Feature>> features) {
            this.features = copyFeatures(features);
            return this;
        }

        /**
         * Sets the tag each token starts from, in token order.
         *
         * <p>
         * When unset, tokens start from the tagger's top tags or from {@link TagProvider#startingTag()}. A
         * tag that is not among a token's choices is added to them, with a score of {@code 0.0} for a
         * tagged sequence and no score otherwise.
         *
         * @param initialTags the starting tag for each token
         * @return this builder
         * @throws NullPointerException if {@code initialTags} is {@code null}
         */
        public Builder<T> initialTags(List<T> initialTags) {
            Objects.requireNonNull(initialTags, "initialTags must not be null");
            this.initialTags = List.copyOf(initialTags);
            return this;
        }

        /**
         * Sets where this sequence falls in the annotation batch.
         *
         * @param sequenceNumber the 1-based position of this sequence within the batch
         * @param totalSequences the total number of sequences in the batch
         * @return this builder
         * @throws IllegalArgumentException if {@code sequenceNumber < 1} or
         *         {@code totalSequences < sequenceNumber}
         */
        public Builder<T> position(int sequenceNumber, int totalSequences) {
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
         * Sets the function that scores candidate taggings of this sequence. Only a sequence built from a
         * tagger's output accepts one.
         *
         * @param probabilityFunction the scoring function, or {@code null} for none
         * @return this builder
         */
        public Builder<T> probabilityFunction(@Nullable ToDoubleFunction<List<T>> probabilityFunction) {
            this.probabilityFunction = probabilityFunction;
            return this;
        }

        private void validateSize(String name, @Nullable List<?> values) {
            if (values != null && values.size() != tokens.size()) {
                throw new IllegalArgumentException(
                        name + " must have one entry per token, got: " + name + "=" + values.size() + ", tokens="
                                + tokens.size()
                );
            }
        }

        /**
         * Sets the verbose display features, in token order. They populate
         * {@link AnnotatorToken#verboseFeatures()}.
         *
         * @param verboseFeatures the per-token verbose display features, or {@code null} when not
         *        configured
         * @return this builder
         */
        public Builder<T> verboseFeatures(@Nullable List<Set<Feature>> verboseFeatures) {
            this.verboseFeatures = copyFeatures(verboseFeatures);
            return this;
        }
    }

    private final FeatureAvailability featureAvailability;
    private final @Nullable ToDoubleFunction<List<T>> probabilityFunction;
    private final int sequenceNumber;
    private final List<AnnotatorToken<T>> tokens;
    private final int totalSequences;

    private AnnotatorSequence(
            int sequenceNumber,
            int totalSequences,
            List<AnnotatorToken<T>> tokens,
            FeatureAvailability featureAvailability,
            @Nullable ToDoubleFunction<List<T>> probabilityFunction
    ) {
        this.featureAvailability = featureAvailability;
        this.probabilityFunction = probabilityFunction;
        this.sequenceNumber = sequenceNumber;
        this.tokens = List.copyOf(tokens);
        this.totalSequences = totalSequences;
    }

    /**
     * Returns a builder that starts from a tagger's output.
     *
     * <p>
     * Each token starts from its {@link TaggedPositionedToken#tag() top tag}, and its
     * {@link TaggedPositionedToken#tagScores() tag scores} become its choices.
     *
     * @param taggedSequence the tagger's output for the sequence
     * @param <T> the tag type
     * @return a new builder
     * @throws IllegalArgumentException if {@code taggedSequence} is empty
     * @throws NullPointerException if {@code taggedSequence} is {@code null}
     */
    public static <T extends Comparable<T>> Builder<T> builder(Sequence<TaggedPositionedToken<T>> taggedSequence) {
        Objects.requireNonNull(taggedSequence, "taggedSequence must not be null");
        if (taggedSequence.size() == 0) {
            throw new IllegalArgumentException("taggedSequence must not be empty");
        }
        List<String> tokens = new ArrayList<>(taggedSequence.size());
        List<Map<T, @Nullable Double>> scoreMaps = new ArrayList<>(taggedSequence.size());
        List<T> topTags = new ArrayList<>(taggedSequence.size());
        for (TaggedPositionedToken<T> token : taggedSequence) {
            Map<T, @Nullable Double> scoreMap = new LinkedHashMap<>();
            for (TagScore<T> tagScore : token.tagScores()) {
                scoreMap.put(tagScore.tag(), tagScore.score());
            }
            tokens.add(token.token());
            scoreMaps.add(scoreMap);
            topTags.add(token.tag());
        }
        return new Builder<>(tokens, scoreMaps, topTags, true);
    }

    /**
     * Returns a builder that starts from untagged tokens, where the user chooses tags from scratch.
     *
     * <p>
     * Each token starts from {@link TagProvider#startingTag()} with no confidence, and its choices are
     * {@link TagProvider#tags()} with no scores.
     *
     * @param tokens the tokens of the sequence
     * @param tagProvider the tag provider that defines the tag space
     * @param <T> the tag type
     * @return a new builder
     * @throws IllegalArgumentException if {@code tokens} or {@code tagProvider.tags()} is empty
     * @throws NullPointerException if {@code tokens} or {@code tagProvider} is {@code null}
     */
    public static <T extends Comparable<T>> Builder<T> builder(List<String> tokens, TagProvider<T> tagProvider) {
        Objects.requireNonNull(tokens, "tokens must not be null");
        Objects.requireNonNull(tagProvider, "tagProvider must not be null");
        if (tokens.isEmpty()) {
            throw new IllegalArgumentException("tokens must not be empty");
        }
        SortedSet<T> availableTags = tagProvider.tags();
        if (availableTags.isEmpty()) {
            throw new IllegalArgumentException("tagProvider.tags() must not be empty");
        }
        Map<T, @Nullable Double> unscored = new LinkedHashMap<>();
        for (T tag : availableTags) {
            unscored.put(tag, null);
        }
        return new Builder<>(
                List.copyOf(tokens),
                Collections.nCopies(tokens.size(), unscored),
                Collections.nCopies(tokens.size(), tagProvider.startingTag()),
                false
        );
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof AnnotatorSequence<?> sequence && featureAvailability == sequence.featureAvailability
                && Objects.equals(probabilityFunction, sequence.probabilityFunction)
                && sequenceNumber == sequence.sequenceNumber && tokens.equals(sequence.tokens)
                && totalSequences == sequence.totalSequences;
    }

    /**
     * Returns which display-feature sources this sequence carries, derived from which feature
     * extractors were configured. {@link FeatureAvailability#keyAvailable() Key} availability backs the
     * key-feature view and {@link FeatureAvailability#verboseAvailable() verbose} availability backs
     * the all-features view; when a source is unavailable, every token's corresponding feature set is
     * empty and the user-interface offers no view for it.
     *
     * @return the feature availability
     */
    public FeatureAvailability featureAvailability() {
        return featureAvailability;
    }

    @Override
    public int hashCode() {
        return Objects.hash(featureAvailability, probabilityFunction, sequenceNumber, tokens, totalSequences);
    }

    /**
     * Returns the conditional probability the model assigns to the given tagging of this sequence, or
     * {@code null} when no probability function was supplied.
     *
     * <p>
     * When non-null, it is bound to this sequence's input and expects one tag per {@link #tokens()
     * token}; the terminal interface uses it to show a total likelihood that updates as the user
     * revises tags.
     *
     * <p>
     * This method does not guarantee that a wrong-sized {@code tags} list is rejected; how such a
     * mismatch is handled is left to the backing scorer.
     *
     * @param tags the candidate tag for each token, in token order; must have one entry per
     *        {@link #tokens() token}
     * @return the conditional probability of {@code tags} given the input in {@code [0, 1]}, or
     *         {@code null} when no probability function was supplied
     */
    public @Nullable Double probabilityOf(List<T> tags) {
        return probabilityFunction == null ? null : probabilityFunction.applyAsDouble(tags);
    }

    /**
     * Returns the 1-based position of this sequence within the overall annotation batch.
     *
     * @return the sequence number
     */
    public int sequenceNumber() {
        return sequenceNumber;
    }

    /**
     * Returns the per-token entries for the sequence.
     *
     * @return the tokens
     */
    public List<AnnotatorToken<T>> tokens() {
        return tokens;
    }

    @Override
    public String toString() {
        return "AnnotatorSequence[featureAvailability=" + featureAvailability + ", probabilityFunction="
                + probabilityFunction + ", sequenceNumber=" + sequenceNumber + ", tokens=" + tokens
                + ", totalSequences=" + totalSequences + "]";
    }

    /**
     * Returns the total number of sequences in the overall annotation batch.
     *
     * @return the total number of sequences
     */
    public int totalSequences() {
        return totalSequences;
    }
}
