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
package org.coordinatekit.crf.cli;

import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.coordinatekit.crf.core.tag.TaggedSequence;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.coordinatekit.crf.core.tag.TaggedTokenizations;
import org.jspecify.annotations.NullMarked;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * A package-private fake {@link CrfTagger} for the CLI tests, which tags with a given function and
 * reports no tag names.
 */
@NullMarked
final class TestCrfTagger implements CrfTagger<String> {
    private final Function<String, TaggedTokenization<String>> tag;

    private TestCrfTagger(Function<String, TaggedTokenization<String>> tag) {
        this.tag = tag;
    }

    /**
     * Returns a tagger that splits on whitespace and gives every token the tag {@code NN} with
     * {@code score}.
     */
    static TestCrfTagger scoring(double score) {
        WhitespaceTokenizer tokenizer = new WhitespaceTokenizer();
        return taggerOf(input -> {
            Tokenization tokenization = tokenizer.tokenize(input);
            List<String> tokens = tokenization.sequence().stream().map(PositionedToken::token).toList();
            TaggedSequence<String> taggedSequence = new TaggedSequence<>(
                    tokens,
                    Collections.nCopies(tokens.size(), Set.of()),
                    Collections.nCopies(tokens.size(), Map.of("NN", score))
            );
            return TaggedTokenizations.of(taggedSequence, tokenization, tags -> score);
        });
    }

    @Override
    public TaggedTokenization<String> tag(String input) {
        return tag.apply(input);
    }

    /** Returns a tagger that tags with {@code tag}. */
    static TestCrfTagger taggerOf(Function<String, TaggedTokenization<String>> tag) {
        return new TestCrfTagger(tag);
    }

    @Override
    public Set<String> tagNames() {
        return Set.of();
    }
}
