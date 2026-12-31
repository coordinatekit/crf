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

import org.coordinatekit.crf.core.preprocessing.Segment;
import org.coordinatekit.crf.core.preprocessing.SegmentKind;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Finds the tokens that an edit to the text of a sequence left alone.
 *
 * <p>
 * The edited part is what remains between the longest common start and end of the old and new text.
 * A token is kept when it lies wholly outside that part and the old text had the same token there.
 * When {@code 123 Main St} is edited to {@code 123 Mane St}, the kept tokens are {@code 123} and
 * {@code St}.
 */
@NullMarked
final class TextEdit {
    /** The characters of one token: from {@code start}, up to but not including {@code end}. */
    private record Span(int start, int end) {}

    private TextEdit() {}

    /**
     * Returns where each token of the edited text was in the previous one.
     *
     * @param previous the tokenization of the text before the edit
     * @param edited the tokenization of the text after the edit
     * @return for each token of {@code edited}, the position of the token of {@code previous} that it
     *         keeps, or empty when it keeps none
     */
    static List<OptionalInt> keptPositions(Tokenization previous, Tokenization edited) {
        String previousText = previous.surface();
        String editedText = edited.surface();
        int shorterLength = Math.min(previousText.length(), editedText.length());
        int prefix = 0;
        while (prefix < shorterLength && previousText.charAt(prefix) == editedText.charAt(prefix)) {
            prefix++;
        }
        // Bounded by what the prefix left, so that the two never overlap.
        int suffix = 0;
        while (suffix < shorterLength - prefix && previousText.charAt(previousText.length() - 1 - suffix) == editedText
                .charAt(editedText.length() - 1 - suffix)) {
            suffix++;
        }

        // Counted per token, not per distinct span, so that repeated empty tokens keep later positions
        // right.
        Map<Span, Integer> previousPositions = new HashMap<>();
        int previousPosition = 0;
        for (Span span : spans(previous)) {
            previousPositions.putIfAbsent(span, previousPosition);
            previousPosition++;
        }
        int suffixStart = editedText.length() - suffix;
        int shift = editedText.length() - previousText.length();
        List<OptionalInt> keptPositions = new ArrayList<>();
        for (Span span : spans(edited)) {
            @Nullable
            Integer position = null;
            if (span.end() <= prefix) {
                position = previousPositions.get(span);
            } else if (span.start() >= suffixStart) {
                position = previousPositions.get(new Span(span.start() - shift, span.end() - shift));
            }
            keptPositions.add(position == null ? OptionalInt.empty() : OptionalInt.of(position));
        }
        return keptPositions;
    }

    /** Returns the span of each token, in token order. */
    private static List<Span> spans(Tokenization tokenization) {
        List<Span> spans = new ArrayList<>();
        int start = 0;
        for (Segment segment : tokenization.segments()) {
            int end = start + segment.text().length();
            if (segment.kind() == SegmentKind.TOKEN) {
                spans.add(new Span(start, end));
            }
            start = end;
        }
        return spans;
    }
}
