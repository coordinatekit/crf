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

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * An immutable, terminal-free description of one tag screen: the header line, the surface line, the
 * token whose tag is being chosen, its current tag, an optional notice about a search, one row per
 * listed tag, and the key line. Cell contents are pre-formatted strings, so a renderer only has to
 * lay them out and a test can assert on them without scraping a terminal.
 *
 * @param headerLine the sequence header shown above the screen
 * @param surfaceLine the sequence's text shown below the header
 * @param tokenLine the line naming the token
 * @param currentTagLine the line naming the token's current tag
 * @param noticeLine the line reporting the result of a search, or {@code null} when there was none
 * @param tagRows the listed tag rows, in canonical order
 * @param keyLine the keys the screen accepts, shown below the table
 */
record TagScreenViewModel(
        String headerLine,
        String surfaceLine,
        String tokenLine,
        String currentTagLine,
        @Nullable String noticeLine,
        List<TagRow> tagRows,
        String keyLine
) {
    /**
     * A tag row: the row number, the tag, and its confidence.
     *
     * @param number the number of the tag in the full list, starting at 1
     * @param tagText the tag, as displayed
     * @param confidenceText the formatted confidence, or a placeholder when absent
     */
    record TagRow(String number, String tagText, String confidenceText) {}

    TagScreenViewModel {
        tagRows = List.copyOf(tagRows);
    }
}
