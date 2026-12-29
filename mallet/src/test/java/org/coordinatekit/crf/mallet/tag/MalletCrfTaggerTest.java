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
package org.coordinatekit.crf.mallet.tag;

import org.coordinatekit.crf.core.Sequence;
import org.coordinatekit.crf.core.StringTagProvider;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.DefaultFeatureFormat;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.feature.FeatureFormat;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.coordinatekit.crf.core.tag.NoDefinedTagsException;
import org.coordinatekit.crf.core.tag.TagScore;
import org.coordinatekit.crf.core.tag.TaggedPositionedToken;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.coordinatekit.crf.core.util.DeserializationException;
import org.coordinatekit.crf.core.util.Serializables;
import org.coordinatekit.crf.mallet.model.PartsOfSpeechModel;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InvalidClassException;
import java.io.Serializable;
import java.io.StreamCorruptedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MalletCrfTaggerTest {
    static class DisallowedPayload implements Serializable {}

    // Tags whose encoded names differ from toString(), so comparing the wrong one defines too little
    enum PartOfSpeech {
        DETERMINER("DET"), NOUN("NOUN");

        private final String encodedName;

        PartOfSpeech(String encodedName) {
            this.encodedName = encodedName;
        }
    }

    // decode rejects every other name, as an enum's valueOf does
    static class PartOfSpeechTagProvider implements TagProvider<PartOfSpeech> {
        @Override
        public PartOfSpeech decode(@Nullable String tag) {
            return Arrays.stream(PartOfSpeech.values())
                    .filter(partOfSpeech -> partOfSpeech.encodedName.equals(tag))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("unknown tag: " + tag));
        }

        @Override
        public String encode(PartOfSpeech rawTag) {
            return rawTag.encodedName;
        }

        @Override
        public PartOfSpeech startingTag() {
            return PartOfSpeech.DETERMINER;
        }

        @Override
        public SortedSet<PartOfSpeech> tags() {
            return Collections.unmodifiableSortedSet(new TreeSet<>(EnumSet.allOf(PartOfSpeech.class)));
        }
    }

    private static final SortedSet<String> MODEL_TAG_NAMES = PartsOfSpeechModel.INSTANCE.validTags();

    private MalletCrfTagger<String> tagger;

    private static void assertTaggedToken(
            TaggedPositionedToken<String> token,
            int expectedPosition,
            String expectedTag,
            String expectedToken
    ) {
        assertEquals(expectedPosition, token.position());
        assertEquals(expectedTag, token.tag());
        assertEquals(expectedToken, token.token());
        assertIterableEquals(
                PartsOfSpeechModel.INSTANCE.validTags(),
                token.tagScores().stream().map(TagScore::tag).collect(Collectors.toCollection(TreeSet::new))
        );
        assertTrue(token.tagScores().stream().mapToDouble(TagScore::score).allMatch(s -> s >= 0 && s <= 1));
        assertEquals(1.0, token.tagScores().stream().mapToDouble(TagScore::score).sum(), 0.001);
    }

    record ConstructorExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    static Stream<ConstructorExceptionParameters> constructor__exception() {
        TagProvider<String> partlyEncodingProvider = new StringTagProvider(Set.of("NN", "UNENCODED"), "NN") {
            @Override
            public @Nullable String encode(String rawTag) {
                return rawTag.equals("UNENCODED") ? null : rawTag;
            }
        };
        return Stream.of(
                new ConstructorExceptionParameters(
                        "no_tag_is_defined",
                        () -> taggerWith(new StringTagProvider(Set.of("VB", "NN"), "NN")),
                        NoDefinedTagsException.class,
                        "The model holds none of the defined tags. "
                                + "(model: 0, ADJ, ADV, DET, NOUN, PREP, PRON, VERB; defined: NN, VB)"
                ),
                new ConstructorExceptionParameters(
                        "no_tag_is_defined_and_one_encodes_to_null",
                        () -> taggerWith(partlyEncodingProvider),
                        NoDefinedTagsException.class,
                        "The model holds none of the defined tags. "
                                + "(model: 0, ADJ, ADV, DET, NOUN, PREP, PRON, VERB; defined: NN)"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void constructor__exception(ConstructorExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    @Test
    void constructor__loadsProviderThatRejectsUndefinedNames() throws IOException {
        // ARRANGE //
        PartOfSpeechTagProvider tagProvider = new PartOfSpeechTagProvider();
        List<Map<PartOfSpeech, Double>> expected = scoresByToken(tagger, Set.of("DET", "NOUN")::contains).stream()
                .map(
                        scores -> scores.entrySet()
                                .stream()
                                .collect(
                                        Collectors
                                                .toMap(entry -> tagProvider.decode(entry.getKey()), Map.Entry::getValue)
                                )
                )
                .toList();

        // ACT //
        MalletCrfTagger<PartOfSpeech> typedTagger = taggerWith(tagProvider);

        // ASSERT //
        assertEquals(expected, scoresByToken(typedTagger, tag -> true));
        assertEquals(MODEL_TAG_NAMES, typedTagger.tagNames());
    }

    @Test
    void constructorRejectsDisallowedClassInModelFile() throws IOException {
        // A serialized object whose class lives in a package outside the model deserialization allowlist
        // (cc.mallet.**;gnu.trove.**;java.**) must be rejected before its graph is materialized.
        Path maliciousPath = Files.createTempFile("malicious_model", ".crf");
        try {
            Serializables.serialize(new DisallowedPayload(), maliciousPath);

            DeserializationException exception = assertThrows(
                    DeserializationException.class,
                    () -> new MalletCrfTagger<>(
                            PartsOfSpeechModel.INSTANCE.featureExtractor(),
                            PartsOfSpeechModel.INSTANCE.featureFormat(),
                            maliciousPath,
                            PartsOfSpeechModel.INSTANCE.tagProvider(),
                            new WhitespaceTokenizer()
                    )
            );
            assertInstanceOf(InvalidClassException.class, exception.getCause());
        } finally {
            Files.deleteIfExists(maliciousPath);
        }
    }

    @Test
    void constructorThrowsExceptionForCorruptModelFile() throws IOException {
        Path tempFile = Files.createTempFile("corrupt_model", ".crf");
        try {
            Files.writeString(tempFile, "not a valid serialized CRF model");

            DeserializationException exception = assertThrows(
                    DeserializationException.class,
                    () -> new MalletCrfTagger<>(
                            PartsOfSpeechModel.INSTANCE.featureExtractor(),
                            PartsOfSpeechModel.INSTANCE.featureFormat(),
                            tempFile,
                            PartsOfSpeechModel.INSTANCE.tagProvider(),
                            new WhitespaceTokenizer()
                    )
            );
            assertInstanceOf(StreamCorruptedException.class, exception.getCause());
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @Test
    void constructorThrowsIOExceptionForNonExistentPath() {
        Path nonExistentPath = Path.of("/non/existent/model.crf");

        assertThrows(
                IOException.class,
                () -> new MalletCrfTagger<>(
                        PartsOfSpeechModel.INSTANCE.featureExtractor(),
                        PartsOfSpeechModel.INSTANCE.featureFormat(),
                        nonExistentPath,
                        PartsOfSpeechModel.INSTANCE.tagProvider(),
                        new WhitespaceTokenizer()
                )
        );
    }

    @Test
    void probabilityOf__bestTaggingIsProbableAndDominatesWorstTagging() {
        // ARRANGE //
        TaggedTokenization<String> tagged = tagger.tag("They quickly opened the door");
        // The model's per-token best tags, and the per-token worst tags (the lowest-marginal tag at each
        // position), which together make an obviously-wrong tagging.
        List<String> bestTags = tagged.taggedSequence().stream().map(TaggedPositionedToken::tag).toList();
        List<String> worstTags = tagged.taggedSequence().stream().map(token -> token.tagScores().last().tag()).toList();

        // ACT //
        double best = tagged.probabilityOf(bestTags);
        double worst = tagged.probabilityOf(worstTags);

        // ASSERT //
        assertTrue(best > 0.0 && best <= 1.0, "the best tagging's probability must lie in (0, 1], got: " + best);
        assertTrue(worst >= 0.0 && worst <= 1.0, "the worst tagging's probability must lie in [0, 1], got: " + worst);
        assertTrue(worst < best, "an obviously-wrong tagging must score strictly lower than the best, got: " + worst);
    }

    @Test
    void probabilityOf__tagUnknownToModelScoresZero() {
        // ARRANGE //
        TaggedTokenization<String> tagged = tagger.tag("They quickly opened the door");
        List<String> tags = new ArrayList<>(tagged.taggedSequence().stream().map(TaggedPositionedToken::tag).toList());
        tags.set(2, "UNSEEN");

        // ACT //
        double actual = tagged.probabilityOf(tags);

        // ASSERT //
        assertEquals(0.0, actual);
    }

    private static <T extends Comparable<T>> List<Map<T, Double>> scoresByToken(
            MalletCrfTagger<T> tagger,
            Predicate<T> included
    ) {
        return tagger.tag("They quickly opened the door")
                .taggedSequence()
                .stream()
                .map(
                        token -> token.tagScores()
                                .stream()
                                .filter(score -> included.test(score.tag()))
                                .collect(Collectors.toMap(TagScore::tag, TagScore::score))
                )
                .toList();
    }

    @BeforeEach
    void setup() throws IOException {
        tagger = new MalletCrfTagger<>(
                PartsOfSpeechModel.INSTANCE.featureExtractor(),
                PartsOfSpeechModel.INSTANCE.featureFormat(),
                PartsOfSpeechModel.INSTANCE.modelPath(),
                PartsOfSpeechModel.INSTANCE.tagProvider(),
                new WhitespaceTokenizer()
        );
    }

    @Test
    void tag() {
        TaggedTokenization<String> tagged = tagger.tag("They quickly opened the door");
        Sequence<TaggedPositionedToken<String>> actual = tagged.taggedSequence();

        assertEquals(
                "They quickly opened the door",
                tagged.tokenization().surface(),
                "the tokenization round-trips the input surface"
        );
        assertEquals(5, actual.size());

        assertTaggedToken(actual.get(0), 0, "DET", "They");
        assertTaggedToken(actual.get(1), 1, "ADJ", "quickly");
        assertTaggedToken(actual.get(2), 2, "NOUN", "opened");
        assertTaggedToken(actual.get(3), 3, "VERB", "the");
        assertTaggedToken(actual.get(4), 4, "ADV", "door");
    }

    @Test
    void tag__routesFeaturesThroughFeatureFormat() throws IOException {
        // ARRANGE //
        // A recording format wrapping the default proves the tagger renders every feature at the alphabet
        // edge rather than touching feature strings itself.
        AtomicInteger renderCount = new AtomicInteger();
        FeatureFormat recordingFormat = new FeatureFormat() {
            private final FeatureFormat delegate = new DefaultFeatureFormat();

            @Override
            public Feature parse(String rendered) {
                return delegate.parse(rendered);
            }

            @Override
            public String render(Feature feature) {
                renderCount.incrementAndGet();
                return delegate.render(feature);
            }
        };
        MalletCrfTagger<String> recordingTagger = new MalletCrfTagger<>(
                PartsOfSpeechModel.INSTANCE.featureExtractor(),
                recordingFormat,
                PartsOfSpeechModel.INSTANCE.modelPath(),
                PartsOfSpeechModel.INSTANCE.tagProvider(),
                new WhitespaceTokenizer()
        );

        // ACT //
        recordingTagger.tag("They quickly opened the door");

        // ASSERT //
        assertTrue(renderCount.get() > 0, "the tagger must render every feature through the FeatureFormat");
    }

    record TagUndefinedTagsHaveNoScoreParameters(String name, String startingTag) {}

    static Stream<TagUndefinedTagsHaveNoScoreParameters> tag__undefinedTagsHaveNoScore() {
        return Stream.of("0", "DET", "NOUN", "PREP", "PRON", "VERB")
                .map(tag -> new TagUndefinedTagsHaveNoScoreParameters("starting_tag_" + tag, tag));
    }

    @MethodSource
    @ParameterizedTest
    void tag__undefinedTagsHaveNoScore(TagUndefinedTagsHaveNoScoreParameters parameters) throws IOException {
        // ARRANGE //
        Set<String> definedTags = Set.of("0", "DET", "NOUN", "PREP", "PRON", "VERB");
        MalletCrfTagger<String> reducedTagger = taggerWith(
                new StringTagProvider(definedTags, parameters.startingTag())
        );
        List<Map<String, Double>> expected = scoresByToken(tagger, definedTags::contains);

        // ACT //
        List<Map<String, Double>> actual = scoresByToken(reducedTagger, tag -> true);

        // ASSERT //
        assertEquals(expected, actual, "an undefined tag must not be credited to the starting tag");
    }

    @Test
    void tag_emptyInput() {
        assertThrows(RuntimeException.class, () -> tagger.tag(""));
    }

    @Test
    void tag_singleToken() {
        Sequence<TaggedPositionedToken<String>> actual = tagger.tag("Hello").taggedSequence();

        assertEquals(1, actual.size());
        assertEquals(0, actual.get(0).position());
        assertEquals("Hello", actual.get(0).token());
        assertIterableEquals(
                PartsOfSpeechModel.INSTANCE.validTags(),
                actual.get(0).tagScores().stream().map(TagScore::tag).collect(Collectors.toCollection(TreeSet::new))
        );
    }

    private static <T extends Comparable<T>> MalletCrfTagger<T> taggerWith(TagProvider<T> tagProvider)
            throws IOException {
        return new MalletCrfTagger<>(
                PartsOfSpeechModel.INSTANCE.featureExtractor(),
                PartsOfSpeechModel.INSTANCE.featureFormat(),
                PartsOfSpeechModel.INSTANCE.modelPath(),
                tagProvider,
                new WhitespaceTokenizer()
        );
    }

    record TagNamesParameters(String name, TagProvider<String> tagProvider) {}

    static Stream<TagNamesParameters> tagNames() {
        return Stream.of(
                new TagNamesParameters("provider_without_tags", PartsOfSpeechModel.INSTANCE.tagProvider()),
                new TagNamesParameters("provider_with_every_tag", new StringTagProvider(MODEL_TAG_NAMES, "0")),
                new TagNamesParameters(
                        "provider_with_some_tags",
                        new StringTagProvider(Set.of("0", "DET", "NOUN"), "0")
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void tagNames(TagNamesParameters parameters) throws IOException {
        // ARRANGE //
        MalletCrfTagger<String> namedTagger = taggerWith(parameters.tagProvider());

        // ACT //
        Set<String> actual = namedTagger.tagNames();

        // ASSERT //
        assertEquals(MODEL_TAG_NAMES, actual);
    }

    @Test
    void tagNames__returnsUnmodifiableSet() {
        // ARRANGE //
        Set<String> actual = tagger.tagNames();

        // ACT & ASSERT //
        assertThrows(UnsupportedOperationException.class, () -> actual.add("UNSEEN"));
    }
}
