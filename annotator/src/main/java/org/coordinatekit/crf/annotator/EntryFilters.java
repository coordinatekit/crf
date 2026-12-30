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

import org.coordinatekit.crf.core.io.TrainingEntry;
import org.jspecify.annotations.NullMarked;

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
     * Returns a rule that presents the entries that have no tags.
     *
     * @param <T> the tag type
     * @return the rule
     */
    public static <T extends Comparable<T>> Predicate<TrainingEntry<T>> untagged() {
        return entry -> entry.sequence().isEmpty();
    }
}
