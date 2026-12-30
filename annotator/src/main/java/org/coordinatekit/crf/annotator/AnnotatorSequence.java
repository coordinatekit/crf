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

import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.tag.TagScore;
import org.coordinatekit.crf.core.tag.TaggedPositionedToken;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;

/**
 * A single sequence to present to a user for tagging.
 *
 * <p>
 * The sequence carries a non-empty, immutable list of {@link AnnotatorToken} entries, one per
 * token, each bundling the data the user-interface needs to render and edit that token. It also
 * carries the {@link #surface() surface} the tokens were split from and the tag each token
 * currently has. A sequence from a session carries the {@link #progress() progress} of that session
 * too.
 *
 * <p>
 * {@link #builder(TaggedTokenization)} and {@link #builder(TaggedTokenization, TagProvider)} start
 * from a tagger's output, and {@link #builder(Tokenization, TagProvider)} starts from untagged
 * tokens. The first offers each token the tags the tagger scored, and the other two offer every tag
 * of the tag provider. Any of them can begin from tags chosen earlier through
 * {@link Builder#initialTags(List) initialTags}, for example to review stored training data.
 *
 * <pre>
 * <code>
 * AnnotatorSequence&lt;String&gt; sequence = AnnotatorSequence.builder(tokenization, tagProvider)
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
        private @Nullable SessionProgress progress;
        private final List<Map<T, @Nullable Double>> scoreMaps;
        private int sequenceNumber;
        private final @Nullable TaggedTokenization<T> taggedTokenization;
        private final Tokenization tokenization;
        private final List<String> tokens;
        private int totalSequences;
        private @Nullable List<Set<Feature>> verboseFeatures;

        private Builder(
                Tokenization tokenization,
                @Nullable TaggedTokenization<T> taggedTokenization,
                List<Map<T, @Nullable Double>> scoreMaps,
                List<T> defaultInitialTags,
                @Nullable Double addedTagScore
        ) {
            this.addedTagScore = addedTagScore;
            this.defaultInitialTags = defaultInitialTags;
            this.scoreMaps = scoreMaps;
            this.taggedTokenization = taggedTokenization;
            this.tokenization = tokenization;
            this.tokens = tokenization.sequence().stream().map(PositionedToken::token).toList();
        }

        /**
         * Returns a new sequence from the current settings.
         *
         * @return a new annotator sequence
         * @throws IllegalArgumentException if the size of the initial tags or of either feature list
         *         differs from the token count
         * @throws IllegalStateException if the position was never set
         */
        public AnnotatorSequence<T> build() {
            if (sequenceNumber == 0) {
                throw new IllegalStateException("position must be set");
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
                    tokenization,
                    taggedTokenization,
                    annotatorTokens.stream().map(AnnotatorToken::initialTag).toList(),
                    progress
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
         * tag that is not among a token's choices is added to them. It has a score of {@code 0.0} for a
         * builder from {@link AnnotatorSequence#builder(TaggedTokenization)}, and no score otherwise.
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
         * Sets how far the session that presents this sequence has come.
         *
         * @param progress the counts, with this sequence among those left
         * @return this builder
         * @throws NullPointerException if {@code progress} is {@code null}
         */
        public Builder<T> progress(SessionProgress progress) {
            this.progress = Objects.requireNonNull(progress, "progress must not be null");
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

    private final List<T> currentTags;
    private final FeatureAvailability featureAvailability;
    private final @Nullable SessionProgress progress;
    private final int sequenceNumber;
    private final @Nullable TaggedTokenization<T> taggedTokenization;
    private final Tokenization tokenization;
    private final List<AnnotatorToken<T>> tokens;
    private final int totalSequences;

    private AnnotatorSequence(
            int sequenceNumber,
            int totalSequences,
            List<AnnotatorToken<T>> tokens,
            FeatureAvailability featureAvailability,
            Tokenization tokenization,
            @Nullable TaggedTokenization<T> taggedTokenization,
            List<T> currentTags,
            @Nullable SessionProgress progress
    ) {
        this.currentTags = List.copyOf(currentTags);
        this.featureAvailability = featureAvailability;
        this.progress = progress;
        this.sequenceNumber = sequenceNumber;
        this.taggedTokenization = taggedTokenization;
        this.tokenization = tokenization;
        this.tokens = List.copyOf(tokens);
        this.totalSequences = totalSequences;
    }

    /**
     * Returns a builder that starts from a tagger's output.
     *
     * <p>
     * Each token starts from its {@link TaggedPositionedToken#tag() top tag}, and its
     * {@link TaggedPositionedToken#tagScores() tag scores} become its choices. The tagging also
     * supplies the {@link #surface() surface} and backs {@link #probabilityOf(List)}.
     *
     * @param taggedTokenization the tagger's output for the sequence
     * @param <T> the tag type
     * @return a new builder
     * @throws NullPointerException if {@code taggedTokenization} is {@code null}
     */
    public static <T extends Comparable<T>> Builder<T> builder(TaggedTokenization<T> taggedTokenization) {
        Objects.requireNonNull(taggedTokenization, "taggedTokenization must not be null");
        List<Map<T, @Nullable Double>> scoreMaps = new ArrayList<>();
        List<T> topTags = new ArrayList<>();
        for (TaggedPositionedToken<T> token : taggedTokenization.taggedSequence()) {
            Map<T, @Nullable Double> scoreMap = new LinkedHashMap<>();
            for (TagScore<T> tagScore : token.tagScores()) {
                scoreMap.put(tagScore.tag(), tagScore.score());
            }
            scoreMaps.add(scoreMap);
            topTags.add(token.tag());
        }
        return new Builder<>(taggedTokenization.tokenization(), taggedTokenization, scoreMaps, topTags, 0.0);
    }

    /**
     * Returns a builder that starts from a tagger's output and offers every tag of the tag provider.
     *
     * <p>
     * Each token starts from its {@link TaggedPositionedToken#tag() top tag}, and its choices are
     * {@link TagProvider#tags()}. A choice has the tagger's score where the tagger gave one and no
     * score where it did not, and scores for other tags are dropped. The tagging also supplies the
     * {@link #surface() surface} and backs {@link #probabilityOf(List)}.
     *
     * @param taggedTokenization the tagger's output for the sequence
     * @param tagProvider the tag provider that defines the tag space
     * @param <T> the tag type
     * @return a new builder
     * @throws IllegalArgumentException if {@code tagProvider.tags()} is empty, or does not hold the top
     *         tag of a token
     * @throws NullPointerException if {@code taggedTokenization} or {@code tagProvider} is {@code null}
     */
    public static <T extends Comparable<T>> Builder<T> builder(
            TaggedTokenization<T> taggedTokenization,
            TagProvider<T> tagProvider
    ) {
        Objects.requireNonNull(taggedTokenization, "taggedTokenization must not be null");
        Objects.requireNonNull(tagProvider, "tagProvider must not be null");
        SortedSet<T> availableTags = requireAvailableTags(tagProvider);
        List<Map<T, @Nullable Double>> scoreMaps = new ArrayList<>();
        List<T> topTags = new ArrayList<>();
        for (TaggedPositionedToken<T> token : taggedTokenization.taggedSequence()) {
            T topTag = token.tag();
            if (!availableTags.contains(topTag)) {
                throw new IllegalArgumentException(
                        "the tagger's top tag is not one of tagProvider.tags(), token: " + token.token() + ", tag: "
                                + topTag
                );
            }
            Map<T, @Nullable Double> scoreMap = unscored(availableTags);
            for (TagScore<T> tagScore : token.tagScores()) {
                if (availableTags.contains(tagScore.tag())) {
                    scoreMap.put(tagScore.tag(), tagScore.score());
                }
            }
            scoreMaps.add(scoreMap);
            topTags.add(topTag);
        }
        return new Builder<>(taggedTokenization.tokenization(), taggedTokenization, scoreMaps, topTags, null);
    }

    /**
     * Returns a builder that starts from untagged tokens, where the user chooses tags from scratch.
     *
     * <p>
     * Each token starts from {@link TagProvider#startingTag()} with no confidence, and its choices are
     * {@link TagProvider#tags()} with no scores.
     *
     * @param tokenization the tokenization of the sequence
     * @param tagProvider the tag provider that defines the tag space
     * @param <T> the tag type
     * @return a new builder
     * @throws IllegalArgumentException if {@code tagProvider.tags()} is empty
     * @throws NullPointerException if {@code tokenization} or {@code tagProvider} is {@code null}
     */
    public static <T extends Comparable<T>> Builder<T> builder(Tokenization tokenization, TagProvider<T> tagProvider) {
        Objects.requireNonNull(tokenization, "tokenization must not be null");
        Objects.requireNonNull(tagProvider, "tagProvider must not be null");
        Map<T, @Nullable Double> unscored = unscored(requireAvailableTags(tagProvider));
        int tokenCount = tokenization.sequence().size();
        return new Builder<>(
                tokenization,
                null,
                Collections.nCopies(tokenCount, unscored),
                Collections.nCopies(tokenCount, tagProvider.startingTag()),
                null
        );
    }

    /**
     * Returns the tag each token currently has, in token order. A sequence that was just built has its
     * {@link AnnotatorToken#initialTag() initial tags}.
     *
     * @return the current tags, unmodifiable
     */
    public List<T> currentTags() {
        return currentTags;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof AnnotatorSequence<?> sequence && currentTags.equals(sequence.currentTags)
                && featureAvailability == sequence.featureAvailability && Objects.equals(progress, sequence.progress)
                && sequenceNumber == sequence.sequenceNumber && surface().equals(sequence.surface())
                && Objects.equals(taggedTokenization, sequence.taggedTokenization) && tokens.equals(sequence.tokens)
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
        return Objects.hash(
                currentTags,
                featureAvailability,
                progress,
                sequenceNumber,
                surface(),
                taggedTokenization,
                tokens,
                totalSequences
        );
    }

    /**
     * Returns the conditional probability the model assigns to the given tagging of this sequence, or
     * {@code null} when no tagger produced the sequence.
     *
     * <p>
     * The terminal interface uses it to show a total likelihood that updates as the user revises tags.
     *
     * @param tags the candidate tag for each token, in token order; must have one entry per
     *        {@link #tokens() token}
     * @return the conditional probability of {@code tags} given the input in {@code [0, 1]}, or
     *         {@code null} when no tagger produced the sequence
     * @throws IllegalArgumentException if a tagger produced the sequence and rejects a {@code tags}
     *         list without one entry per token
     * @see TaggedTokenization#probabilityOf(List)
     */
    public @Nullable Double probabilityOf(List<T> tags) {
        return taggedTokenization == null ? null : taggedTokenization.probabilityOf(tags);
    }

    /**
     * Returns how far the session that presents this sequence has come.
     *
     * @return the progress, or empty when the sequence was built without it
     */
    public Optional<SessionProgress> progress() {
        return Optional.ofNullable(progress);
    }

    private static <T extends Comparable<T>> SortedSet<T> requireAvailableTags(TagProvider<T> tagProvider) {
        SortedSet<T> availableTags = tagProvider.tags();
        if (availableTags.isEmpty()) {
            throw new IllegalArgumentException("tagProvider.tags() must not be empty");
        }
        return availableTags;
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
     * Returns the text the tokens were split from, including the characters the tokenizer excluded.
     *
     * @return the surface
     * @see Tokenization#surface()
     */
    public String surface() {
        return tokenization.surface();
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
        return "AnnotatorSequence[currentTags=" + currentTags + ", featureAvailability=" + featureAvailability
                + ", progress=" + progress + ", sequenceNumber=" + sequenceNumber + ", surface=" + surface()
                + ", taggedTokenization=" + taggedTokenization + ", tokens=" + tokens + ", totalSequences="
                + totalSequences + "]";
    }

    /**
     * Returns the total number of sequences in the overall annotation batch.
     *
     * @return the total number of sequences
     */
    public int totalSequences() {
        return totalSequences;
    }

    private static <T> Map<T, @Nullable Double> unscored(SortedSet<T> tags) {
        Map<T, @Nullable Double> scoreMap = new LinkedHashMap<>();
        for (T tag : tags) {
            scoreMap.put(tag, null);
        }
        return scoreMap;
    }

    /**
     * Returns a sequence with other current tags that shares everything else with this one.
     *
     * @param currentTags the tag for each token, in token order
     * @return the new sequence
     * @throws IllegalArgumentException if the number of tags differs from the token count
     * @throws NullPointerException if {@code currentTags} or any tag is {@code null}
     */
    AnnotatorSequence<T> withCurrentTags(List<T> currentTags) {
        Objects.requireNonNull(currentTags, "currentTags must not be null");
        if (currentTags.size() != tokens.size()) {
            throw new IllegalArgumentException(
                    "currentTags must have one entry per token, got: currentTags=" + currentTags.size() + ", tokens="
                            + tokens.size()
            );
        }
        return new AnnotatorSequence<>(
                sequenceNumber,
                totalSequences,
                tokens,
                featureAvailability,
                tokenization,
                taggedTokenization,
                currentTags,
                progress
        );
    }
}
