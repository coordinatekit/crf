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

import static org.coordinatekit.crf.annotator.AnnotatorSupport.tokensOf;
import static org.coordinatekit.crf.annotator.TextEdit.keptPositions;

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
import java.util.OptionalInt;
import java.util.Set;
import java.util.SortedSet;

/**
 * A single sequence to present to a user for tagging.
 *
 * <p>
 * The sequence carries a non-empty, immutable list of {@link AnnotatorToken} entries, one per
 * token, each bundling the data the user-interface needs to render and edit that token. It also
 * carries the {@link #surface() surface} the tokens were split from and the tag each token
 * currently has. After an edit to the text that could not be prepared, it also carries that
 * {@link #rejectedEdit() rejected edit}.
 *
 * <p>
 * {@link #builder(TaggedTokenization, TagProvider)} starts from a tagger's output, and
 * {@link #builder(Tokenization, TagProvider)} starts from untagged tokens. Both offer every tag of
 * the tag provider. Either can begin from tags chosen earlier through
 * {@link Builder#initialTags(List) initialTags}, for example to review stored training data.
 *
 * <pre>
 * <code>
 * AnnotatorSequence&lt;String&gt; sequence = AnnotatorSequence.builder(tokenization, tagProvider)
 *         .initialTags(storedTags)
 *         .build();
 * </code>
 * </pre>
 *
 * @param <T> the tag type
 */
public final class AnnotatorSequence<T extends Comparable<T>> {
    /**
     * Builds an {@link AnnotatorSequence}. Every setting is optional.
     *
     * @param <T> the tag type
     */
    public static final class Builder<T extends Comparable<T>> {
        private final List<T> defaultInitialTags;
        private @Nullable List<Set<Feature>> features;
        private @Nullable List<T> initialTags;
        private final List<Map<T, @Nullable Double>> scoreMaps;
        private final @Nullable TaggedTokenization<T> taggedTokenization;
        private Tokenization tokenization;
        private final List<String> tokens;
        private @Nullable List<Set<Feature>> verboseFeatures;

        private Builder(
                Tokenization tokenization,
                @Nullable TaggedTokenization<T> taggedTokenization,
                List<Map<T, @Nullable Double>> scoreMaps,
                List<T> defaultInitialTags
        ) {
            this.defaultInitialTags = defaultInitialTags;
            this.scoreMaps = scoreMaps;
            this.taggedTokenization = taggedTokenization;
            this.tokenization = tokenization;
            this.tokens = tokensOf(tokenization.sequence());
        }

        /**
         * Returns a new sequence from the current settings.
         *
         * @return a new annotator sequence
         * @throws IllegalArgumentException if the size of the initial tags or of either feature list
         *         differs from the token count
         */
        public AnnotatorSequence<T> build() {
            validateSize("initialTags", initialTags);
            validateSize("features", features);
            validateSize("verboseFeatures", verboseFeatures);

            List<AnnotatorToken<T>> annotatorTokens = new ArrayList<>(tokens.size());
            for (int index = 0; index < tokens.size(); index++) {
                Map<T, @Nullable Double> scoreMap = new LinkedHashMap<>(scoreMaps.get(index));
                T initialTag = defaultInitialTags.get(index);
                if (initialTags != null) {
                    initialTag = initialTags.get(index);
                    scoreMap.putIfAbsent(initialTag, null);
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
                    annotatorTokens,
                    FeatureAvailability.of(features != null, verboseFeatures != null),
                    null,
                    tokenization,
                    taggedTokenization,
                    annotatorTokens.stream().map(AnnotatorToken::initialTag).toList()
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
         * tag that is not among a token's choices is added to them with no score.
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
         * Replaces the tokenization that supplies the {@link AnnotatorSequence#surface() surface}. A
         * tagger's tokenization can lose the spacing that the session's tokenizer keeps.
         *
         * @param tokenization a tokenization with the same tokens
         * @return this builder
         * @throws IllegalArgumentException if the tokens differ from the ones the builder started from
         */
        Builder<T> tokenization(Tokenization tokenization) {
            List<String> replacements = tokensOf(tokenization.sequence());
            if (!replacements.equals(tokens)) {
                throw new IllegalArgumentException(
                        "tokenization must have the same tokens, got: tokenization=" + replacements + ", tokens="
                                + tokens
                );
            }
            this.tokenization = tokenization;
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
    private final @Nullable RejectedEdit rejectedEdit;
    private final @Nullable TaggedTokenization<T> taggedTokenization;
    private final Tokenization tokenization;
    private final List<AnnotatorToken<T>> tokens;

    private AnnotatorSequence(
            List<AnnotatorToken<T>> tokens,
            FeatureAvailability featureAvailability,
            @Nullable RejectedEdit rejectedEdit,
            Tokenization tokenization,
            @Nullable TaggedTokenization<T> taggedTokenization,
            List<T> currentTags
    ) {
        this.currentTags = List.copyOf(currentTags);
        this.featureAvailability = featureAvailability;
        this.rejectedEdit = rejectedEdit;
        this.taggedTokenization = taggedTokenization;
        this.tokenization = tokenization;
        this.tokens = List.copyOf(tokens);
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
        return new Builder<>(taggedTokenization.tokenization(), taggedTokenization, scoreMaps, topTags);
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
                Collections.nCopies(tokenCount, tagProvider.startingTag())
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
                && featureAvailability == sequence.featureAvailability
                && Objects.equals(rejectedEdit, sequence.rejectedEdit) && surface().equals(sequence.surface())
                && Objects.equals(taggedTokenization, sequence.taggedTokenization) && tokens.equals(sequence.tokens);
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
        return Objects.hash(currentTags, featureAvailability, rejectedEdit, surface(), taggedTokenization, tokens);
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
     * Returns the edit to the text that could not be prepared. A session sets one for the presentation
     * that follows the edit, and for no other.
     *
     * @return the rejected edit, or empty when there is none
     */
    public Optional<RejectedEdit> rejectedEdit() {
        return Optional.ofNullable(rejectedEdit);
    }

    private static <T extends Comparable<T>> SortedSet<T> requireAvailableTags(TagProvider<T> tagProvider) {
        SortedSet<T> availableTags = tagProvider.tags();
        if (availableTags.isEmpty()) {
            throw new IllegalArgumentException("tagProvider.tags() must not be empty");
        }
        return availableTags;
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

    /** Returns the tokenization that supplies the {@link #surface() surface}. */
    Tokenization tokenization() {
        return tokenization;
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
                + ", rejectedEdit=" + rejectedEdit + ", surface=" + surface() + ", taggedTokenization="
                + taggedTokenization + ", tokens=" + tokens + "]";
    }

    private static <T> Map<T, @Nullable Double> unscored(SortedSet<T> tags) {
        Map<T, @Nullable Double> scoreMap = new LinkedHashMap<>();
        for (T tag : tags) {
            scoreMap.put(tag, null);
        }
        return scoreMap;
    }

    /**
     * Returns a sequence with other current tags and no rejected edit that shares everything else with
     * this one.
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
                tokens,
                featureAvailability,
                null,
                tokenization,
                taggedTokenization,
                currentTags
        );
    }

    /**
     * Returns a token that starts from the tag {@code previous} started from, with the confidence that
     * the scores of {@code token} give that tag.
     */
    private static <T extends Comparable<T>> AnnotatorToken<T> withInitialTagOf(
            AnnotatorToken<T> token,
            AnnotatorToken<T> previous
    ) {
        T initialTag = previous.initialTag();
        Map<T, @Nullable Double> scoreMap = new LinkedHashMap<>(token.alternativeTagScores());
        // A starting tag outside the tag space was never a choice, and must not become one.
        if (previous.alternativeTagScores().containsKey(initialTag)) {
            scoreMap.putIfAbsent(initialTag, null);
        }
        return new AnnotatorToken<>(
                token.token(),
                token.features(),
                initialTag,
                scoreMap.get(initialTag),
                scoreMap,
                token.verboseFeatures()
        );
    }

    /**
     * Returns this sequence with a rejected edit.
     *
     * @param rejectedEdit the edit that could not be prepared
     * @return the new sequence
     */
    AnnotatorSequence<T> withRejectedEdit(RejectedEdit rejectedEdit) {
        return new AnnotatorSequence<>(
                tokens,
                featureAvailability,
                rejectedEdit,
                tokenization,
                taggedTokenization,
                currentTags
        );
    }

    /**
     * Returns this sequence with the tags of the tokens that an edit to the text of {@code previous}
     * left alone. Such a token has the current tag and the initial tag that it had in {@code previous},
     * and the confidence that this sequence's scores give that initial tag. Every other token is as it
     * is here.
     *
     * @param previous the sequence from before the edit
     * @return the new sequence
     * @see TextEdit
     */
    AnnotatorSequence<T> withTagsKeptFrom(AnnotatorSequence<T> previous) {
        List<OptionalInt> keptPositions = keptPositions(previous.tokenization, tokenization);
        List<AnnotatorToken<T>> keptTokens = new ArrayList<>(tokens);
        List<T> keptTags = new ArrayList<>(currentTags);
        for (int position = 0; position < tokens.size(); position++) {
            OptionalInt previousPosition = keptPositions.get(position);
            if (previousPosition.isPresent()) {
                int index = previousPosition.getAsInt();
                keptTokens.set(position, withInitialTagOf(tokens.get(position), previous.tokens.get(index)));
                keptTags.set(position, previous.currentTags.get(index));
            }
        }
        return new AnnotatorSequence<>(
                keptTokens,
                featureAvailability,
                null,
                tokenization,
                taggedTokenization,
                keptTags
        );
    }
}
