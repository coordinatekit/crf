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
 * An immutable, terminal-free description of one sequence screen: the header line, the surface
 * line, one row per token, an optional feature section, an optional total-likelihood line, and the
 * key lines. Cell contents are pre-formatted strings, so a renderer only has to lay them out and a
 * test can assert on them without scraping a terminal.
 *
 * @param headerLine the sequence header shown above the table
 * @param surfaceLine the sequence's text shown below the header
 * @param tokenRows the per-token rows, in token order
 * @param featureRows the per-token feature rows, or {@code null} when no feature view is active
 * @param totalLikelihoodText the formatted total likelihood shown below the tables, or {@code null}
 *        when no scorer is available (no model)
 * @param keyLines the lines at the bottom of the screen that name the keys it accepts
 */
record TaggingViewModel(
        String headerLine,
        String surfaceLine,
        List<TokenRow> tokenRows,
        @Nullable List<FeatureRow> featureRows,
        @Nullable String totalLikelihoodText,
        List<String> keyLines
) {
    /**
     * A feature row: the row number, the token, and its formatted feature list.
     *
     * @param number the one-based row number, as displayed
     * @param token the token string
     * @param featuresText the formatted feature list, or a placeholder when empty
     */
    record FeatureRow(String number, String token, String featuresText) {}

    /**
     * A token row: the row number, the token, its current tag, its confidence, whether the confidence
     * is below the highlight threshold, and the model's suggestion when it has one.
     *
     * @param number the one-based row number, as displayed
     * @param token the token string
     * @param tagText the current tag, as displayed
     * @param confidenceText the formatted confidence, or a placeholder when absent
     * @param lowConfidence whether the row should be highlighted as low-confidence
     * @param suggestionText the model's preferred tag and its confidence, or {@code null} when no tag
     *        outscores the initial tag
     */
    record TokenRow(
            String number,
            String token,
            String tagText,
            String confidenceText,
            boolean lowConfidence,
            @Nullable String suggestionText
    ) {}

    TaggingViewModel {
        tokenRows = List.copyOf(tokenRows);
        featureRows = featureRows == null ? null : List.copyOf(featureRows);
        keyLines = List.copyOf(keyLines);
    }
}
