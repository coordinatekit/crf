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
package org.coordinatekit.crf.core.tag;

import org.coordinatekit.crf.core.preprocessing.InvalidInputException;
import org.coordinatekit.crf.core.preprocessing.NoTokensException;
import org.jspecify.annotations.NullMarked;

import java.util.Set;

/**
 * A conditional random field (CRF) tagger that assigns tags to tokens in an input string.
 *
 * <p>
 * This interface defines the contract for CRF-based sequence labeling. Implementations process raw
 * text input by tokenizing it, extracting features, and applying a trained CRF model to produce a
 * sequence of tagged tokens with their associated scores.
 *
 * @param <T> the type of tags (labels) assigned to tokens
 * @see TaggedPositionedToken
 * @see TaggedSequence
 * @see TaggedTokenization
 */
@NullMarked
public interface CrfTagger<T extends Comparable<T>> {
    /**
     * Tags the tokens in the input string using the CRF model.
     *
     * <p>
     * The result carries both the tagged tokens and the authoritative
     * {@link TaggedTokenization#tokenization() tokenization} the tagger computed — the full segment
     * decomposition of tokens and the excluded runs dropped around them — so callers can reconstruct
     * the original surface without re-tokenizing.
     *
     * <p>
     * A tag in the model is defined when its encoded name is that of a tag in
     * {@link org.coordinatekit.crf.core.TagProvider#tags()}, and an empty set defines every tag. The
     * provider's {@code decode} method is not consulted for any other name, so it cannot map a retired
     * name to a current tag. An undefined tag has no score, and its score is not credited to another
     * tag. The scores of a token can therefore add up to less than 1.
     *
     * @param input the raw text to tag
     * @return the tagged tokens paired with the tokenization they came from
     * @throws InvalidInputException if the input string is empty or blank
     * @throws NoTokensException if the input holds no token
     * @throws NullPointerException if the input string is null
     */
    TaggedTokenization<T> tag(String input);

    /**
     * Returns the names of all tags the model holds.
     *
     * <p>
     * Each name is a tag in its encoded form, and the set includes any tag that the
     * {@link org.coordinatekit.crf.core.TagProvider} does not define. The names are strings because an
     * undefined tag cannot be decoded.
     *
     * @return the encoded tag names, as an unmodifiable set
     */
    Set<String> tagNames();
}
