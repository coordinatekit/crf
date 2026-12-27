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

import java.util.List;
import java.util.Objects;

/**
 * Factory for {@link TaggingResult}.
 *
 * <p>
 * {@link TaggingResult} is paired with a private record implementation here and a static factory
 * method that constructs and validates instances. Callers should statically import the factory
 * method.
 */
public final class AnnotatorModels {
    private record DefaultTaggingResult<T> (TaggingAction action, List<T> finalTags) implements TaggingResult<T> {
        private DefaultTaggingResult {
            Objects.requireNonNull(action, "action must not be null");
            Objects.requireNonNull(finalTags, "finalTags must not be null");
            finalTags = List.copyOf(finalTags);
        }
    }

    private AnnotatorModels() {}

    /**
     * Creates a {@link TaggingResult}.
     *
     * <p>
     * The {@code finalTags} list is defensively copied.
     *
     * @param action the action chosen by the user
     * @param finalTags the per-token tags chosen by the user (may be empty)
     * @param <T> the tag type
     * @return a new tagging result
     */
    public static <T> TaggingResult<T> taggingResult(TaggingAction action, List<T> finalTags) {
        return new DefaultTaggingResult<>(action, finalTags);
    }
}
