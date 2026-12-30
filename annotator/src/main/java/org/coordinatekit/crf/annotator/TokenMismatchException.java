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

import static org.coordinatekit.crf.annotator.AnnotatorSupport.quote;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.quoteToken;

import org.coordinatekit.crf.core.CrfConfigurationException;
import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.preprocessing.SegmentKind;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jspecify.annotations.NullMarked;

import java.io.Serial;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Thrown when a tagger splits the text of a stored sequence into other tokens than the sequence
 * holds.
 *
 * <p>
 * The {@link EntryFilters#doubtful EntryFilters.doubtful} rule throws it. A model scores one tag
 * per token of its own tokenization, so the stored tags of such a sequence cannot be scored, and
 * the session ends before it writes anything. The message quotes the sequence's text and the first
 * token that differs. An {@link AnnotationSession} with the {@link EntryFilters#misaligned
 * EntryFilters.misaligned} rule repairs the mismatch, unless the file lost the spacing between its
 * tokens.
 */
@NullMarked
public final class TokenMismatchException extends RuntimeException implements CrfConfigurationException {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception for a sequence that the tagger splits differently.
     *
     * @param stored the stored sequence
     * @param taggerTokens the tagger's tokens for the stored sequence's text, which differ from its
     *        stored tokens
     */
    TokenMismatchException(TrainingSequence<?> stored, List<String> taggerTokens) {
        super(message(stored, taggerTokens));
    }

    // Without text between its tokens, a sequence either never had any, as in "$5", or has lost its
    // spacing, which retokenizing cannot restore.
    private static boolean isUnspaced(TrainingSequence<?> sequence) {
        return sequence.size() > 1
                && sequence.segments().stream().noneMatch(segment -> segment.kind() == SegmentKind.EXCLUDED);
    }

    // Names only the first difference, which keeps the message short however many tokens differ.
    private static String message(TrainingSequence<?> stored, List<String> taggerTokens) {
        List<String> storedTokens = stored.stream().map(PositionedToken::token).toList();
        int index = Arrays.mismatch(storedTokens.toArray(), taggerTokens.toArray());
        String advice = isUnspaced(stored)
                ? "The stored sequence has no text between its tokens. Check that the file kept its spacing, then"
                        + " retokenize it."
                : "Retokenize the file first.";
        return String.format(
                Locale.getDefault(),
                "The model splits the stored sequence %s into other tokens, first at token %,d. Stored: %s."
                        + " Model: %s. %s",
                quote(stored.surface()),
                index + 1,
                quoteToken(storedTokens, index),
                quoteToken(taggerTokens, index),
                advice
        );
    }
}
