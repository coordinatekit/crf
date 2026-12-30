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
import org.coordinatekit.crf.core.align.AlignmentStrategy;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.preprocessing.Tokenizer;
import org.coordinatekit.crf.core.preprocessing.TrainingPositionedToken;
import org.jspecify.annotations.NullMarked;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * The stock rules that choose which {@link TrainingEntry entries} an {@link AnnotationSession}
 * presents.
 *
 * <p>
 * A rule is a {@link Predicate} that is true for an entry to present, so rules combine with
 * {@link Predicate#and and}, {@link Predicate#or or}, and {@link Predicate#negate negate}. To
 * present every untagged entry and every entry that mentions a post office box:
 *
 * <pre>
 * <code>
 * Predicate&lt;TrainingEntry&lt;String&gt;&gt; filter = EntryFilters.&lt;String&gt;untagged()
 *         .or(entry -&gt; entry.surface().contains("PO Box"));
 * </code>
 * </pre>
 */
@NullMarked
public final class EntryFilters {
    private EntryFilters() {}

    /**
     * Returns a rule that presents every entry.
     *
     * @param <T> the tag type
     * @return the rule
     */
    public static <T extends Comparable<T>> Predicate<TrainingEntry<T>> all() {
        return entry -> true;
    }

    /**
     * Returns a rule that presents the tagged entries whose stored tokens the tokenizer no longer
     * produces.
     *
     * <p>
     * The rule splits the entry's {@link TrainingEntry#surface() surface} with {@code tokenizer} and
     * presents the entry when {@code strategy} does not find the new tokens aligned with the stored
     * ones. {@link org.coordinatekit.crf.core.align.AlignmentModels#exactMatchStrategy()} presents
     * every difference. Give the session the same tokenizer, so that it presents the split that the
     * rule judged.
     *
     * <p>
     * An untagged entry has no stored tokens, so the rule passes over it without calling the tokenizer.
     * The rule catches nothing: an exception from the tokenizer or the strategy propagates, and the
     * session decides by its type whether to skip the sequence or to end. The session also fails a
     * selected sequence whose text the tokenizer does not keep.
     *
     * @param tokenizer splits each tagged entry's text
     * @param strategy compares the stored tokens with the new ones
     * @param <T> the tag type
     * @return the rule
     * @throws NullPointerException if either argument is {@code null}
     */
    public static <T extends Comparable<T>> Predicate<TrainingEntry<T>> misaligned(
            Tokenizer tokenizer,
            AlignmentStrategy strategy
    ) {
        Objects.requireNonNull(tokenizer, "tokenizer must not be null");
        Objects.requireNonNull(strategy, "strategy must not be null");
        return entry -> entry.sequence().map(sequence -> {
            List<String> storedTokens = sequence.stream().map(TrainingPositionedToken::token).toList();
            List<String> newTokens = tokenizer.tokenize(entry.surface())
                    .sequence()
                    .stream()
                    .map(PositionedToken::token)
                    .toList();
            return !strategy.compare(storedTokens, newTokens).aligned();
        }).orElse(false);
    }

    /**
     * Returns a rule that presents the entries that have no tags.
     *
     * @param <T> the tag type
     * @return the rule
     */
    public static <T extends Comparable<T>> Predicate<TrainingEntry<T>> untagged() {
        return entry -> entry.sequence().isEmpty();
    }
}
