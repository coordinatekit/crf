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

import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A single token within an {@link AnnotatorSequence}.
 *
 * <p>
 * Carries the per-token data the user-interface needs: the raw token string, its extracted feature
 * set, the starting tag and confidence to show, and the full set of alternative tags with their
 * scores. The {@link #initialConfidence() initialConfidence} and the values of
 * {@link #alternativeTagScores() alternativeTagScores} are {@code null} when no model scored the
 * token. When a model did, what a starting tag it does not know scores depends on the builder. It
 * is {@code 0.0} for {@link AnnotatorSequence#builder(TaggedTokenization)}, and {@code null} for
 * {@link AnnotatorSequence#builder(TaggedTokenization, TagProvider)}.
 *
 * @param <T> the tag type
 */
public final class AnnotatorToken<T extends Comparable<T>> {
    private final Map<T, @Nullable Double> alternativeTagScores;
    private final Set<Feature> features;
    private final @Nullable Double initialConfidence;
    private final T initialTag;
    private final String token;
    private final Set<Feature> verboseFeatures;

    AnnotatorToken(
            String token,
            Set<Feature> features,
            T initialTag,
            @Nullable Double initialConfidence,
            Map<T, @Nullable Double> alternativeTagScores,
            Set<Feature> verboseFeatures
    ) {
        this.alternativeTagScores = canonicallyOrderedScoreMap(alternativeTagScores);
        this.features = features;
        this.initialConfidence = initialConfidence;
        this.initialTag = initialTag;
        this.token = token;
        this.verboseFeatures = verboseFeatures;
    }

    /**
     * Returns the map from tag to score for the edit screen, in canonical iteration order: tags with a
     * non-null score first (sorted by score descending), then tags with a {@code null} score, with the
     * natural tag order breaking ties.
     *
     * @return the alternative tag scores
     */
    public Map<T, @Nullable Double> alternativeTagScores() {
        return alternativeTagScores;
    }

    private static <T extends Comparable<T>> Map<T, @Nullable Double> canonicallyOrderedScoreMap(
            Map<T, @Nullable Double> scores
    ) {
        List<Map.Entry<T, @Nullable Double>> entries = new ArrayList<>(scores.entrySet());
        entries.sort(
                Comparator.<Map.Entry<T, @Nullable Double>, Boolean>comparing(entry -> entry.getValue() == null)
                        .thenComparingDouble(entry -> entry.getValue() == null ? 0.0 : -entry.getValue())
                        .thenComparing(Map.Entry::getKey)
        );
        Map<T, @Nullable Double> ordered = new LinkedHashMap<>();
        for (Map.Entry<T, @Nullable Double> entry : entries) {
            ordered.put(entry.getKey(), entry.getValue());
        }
        return Collections.unmodifiableMap(ordered);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof AnnotatorToken<?> annotatorToken
                && alternativeTagScores.equals(annotatorToken.alternativeTagScores)
                && features.equals(annotatorToken.features)
                && Objects.equals(initialConfidence, annotatorToken.initialConfidence)
                && initialTag.equals(annotatorToken.initialTag) && token.equals(annotatorToken.token)
                && verboseFeatures.equals(annotatorToken.verboseFeatures);
    }

    /**
     * Returns the key display features for this token, produced by the display feature extractor
     * configured on the annotator. Empty when no display feature extractor is configured. These
     * features are presentational only — they have no effect on tagging or training output.
     *
     * @return the key display features, empty when unconfigured
     */
    public Set<Feature> features() {
        return features;
    }

    @Override
    public int hashCode() {
        return Objects.hash(alternativeTagScores, features, initialConfidence, initialTag, token, verboseFeatures);
    }

    /**
     * Returns the starting confidence value, or {@code null} when no model produced a confidence.
     *
     * @return the starting confidence, or {@code null}
     */
    public @Nullable Double initialConfidence() {
        return initialConfidence;
    }

    /**
     * Returns the starting tag shown to the user.
     *
     * @return the starting tag
     */
    public T initialTag() {
        return initialTag;
    }

    /**
     * Returns the raw token string.
     *
     * @return the token
     */
    public String token() {
        return token;
    }

    @Override
    public String toString() {
        return "AnnotatorToken[alternativeTagScores=" + alternativeTagScores + ", features=" + features
                + ", initialConfidence=" + initialConfidence + ", initialTag=" + initialTag + ", token=" + token
                + ", verboseFeatures=" + verboseFeatures + "]";
    }

    /**
     * Returns the verbose display features for this token — the noisier extras shown only in the
     * all-features view, in addition to {@link #features() features}. Empty when no verbose feature
     * source is configured. These features are presentational only — they have no effect on tagging or
     * training output.
     *
     * @return the verbose display features, empty when unconfigured
     */
    public Set<Feature> verboseFeatures() {
        return verboseFeatures;
    }
}
