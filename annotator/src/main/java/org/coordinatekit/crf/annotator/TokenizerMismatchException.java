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

import static org.coordinatekit.crf.annotator.AnnotatorSupport.quoteToken;

import org.coordinatekit.crf.core.CrfConfigurationException;
import org.jspecify.annotations.NullMarked;

import java.io.Serial;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Thrown when an {@link AnnotationSession} finds that its tokenizer and its tagger split the same
 * text into different tokens.
 *
 * <p>
 * A model scores one tag per token of its own tokenization, so its tags cannot be shown beside the
 * tokens of another tokenizer. The setup is at fault: configure the tokenizer that the model was
 * trained with.
 */
@NullMarked
public final class TokenizerMismatchException extends RuntimeException implements CrfConfigurationException {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception for the first sequence on which the two disagree.
     *
     * @param sequenceNumber the 1-based number of the sequence among all entries of the input
     * @param tokenizerTokens the tokens of the session's tokenizer
     * @param taggerTokens the tokens of the tagger
     */
    TokenizerMismatchException(int sequenceNumber, List<String> tokenizerTokens, List<String> taggerTokens) {
        super(message(sequenceNumber, tokenizerTokens, taggerTokens));
    }

    // Names only the first difference, which keeps the message short however long the sequence is.
    private static String message(int sequenceNumber, List<String> tokenizerTokens, List<String> taggerTokens) {
        int index = Arrays.mismatch(tokenizerTokens.toArray(), taggerTokens.toArray());
        return String.format(
                Locale.getDefault(),
                "The tokenizer and the model split sequence %,d differently, first at token %,d. Tokenizer: %s."
                        + " Model: %s. Use the tokenizer that the model was trained with.",
                sequenceNumber,
                index + 1,
                quoteToken(tokenizerTokens, index),
                quoteToken(taggerTokens, index)
        );
    }
}
