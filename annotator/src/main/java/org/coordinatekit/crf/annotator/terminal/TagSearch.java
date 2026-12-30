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
package org.coordinatekit.crf.annotator.terminal;

import org.coordinatekit.crf.core.TagProvider;

import java.util.List;
import java.util.Locale;

import static org.coordinatekit.crf.annotator.terminal.TaggingViewModels.tagToString;

/**
 * A search of the tag names: the text that was typed and the tags it matched.
 *
 * @param text the text searched for
 * @param matches the matching tags, in display order
 * @param <T> the tag type
 */
record TagSearch<T> (String text, List<T> matches) {
    TagSearch {
        matches = List.copyOf(matches);
    }

    /**
     * Searches the displayed names of {@code tags} for {@code text}. A tag whose name is exactly the
     * text is the only match. Failing that, so is a tag whose full name equals the text when case is
     * ignored, provided no other tag's name does. Otherwise every tag whose name contains the text,
     * ignoring case, is a match.
     *
     * @param text the text to search for
     * @param tags the tags to search, in display order
     * @param tagProvider the tag provider used to render tags
     * @param <T> the tag type
     * @return the search and its matches
     */
    static <T extends Comparable<T>> TagSearch<T> tagSearch(String text, List<T> tags, TagProvider<T> tagProvider) {
        for (T tag : tags) {
            if (tagToString(tagProvider, tag).equals(text)) {
                return new TagSearch<>(text, List.of(tag));
            }
        }
        String folded = text.toLowerCase(Locale.ROOT);
        List<T> fullNames = tags.stream()
                .filter(tag -> tagToString(tagProvider, tag).toLowerCase(Locale.ROOT).equals(folded))
                .toList();
        if (fullNames.size() == 1) {
            return new TagSearch<>(text, fullNames);
        }
        return new TagSearch<>(
                text,
                tags.stream()
                        .filter(tag -> tagToString(tagProvider, tag).toLowerCase(Locale.ROOT).contains(folded))
                        .toList()
        );
    }
}
