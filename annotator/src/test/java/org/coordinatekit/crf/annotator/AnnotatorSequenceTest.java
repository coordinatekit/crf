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

import static org.coordinatekit.crf.core.feature.Feature.createFeature;
import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.coordinatekit.crf.core.tag.TaggedSequence;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.coordinatekit.crf.core.tag.TaggedTokenizations;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.scoreMap;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tokenization;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;

class AnnotatorSequenceTest {
    record CanonicalOrderingParameters(String name, Map<TestTag, Double> inputScores, List<TestTag> expectedKeyOrder) {}

    record DefensiveCopyParameters(
            String name,
            BiFunction<List<Set<Feature>>, List<Set<Feature>>, AnnotatorSequence<TestTag>> factory
    ) {}

    record ExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            @Nullable String expectedMessage
    ) {}

    record ImmutabilityParameters(String name, Executable action) {}

    enum TestTag {
        ALPHA, BETA, GAMMA
    }

    static final class TestTagProvider implements TagProvider<TestTag> {
        private final SortedSet<TestTag> tags;

        TestTagProvider(TestTag... values) {
            SortedSet<TestTag> sorted = new TreeSet<>();
            Collections.addAll(sorted, values);
            this.tags = Collections.unmodifiableSortedSet(sorted);
        }

        @Override
        public TestTag decode(@Nullable String tag) {
            return tag == null ? TestTag.ALPHA : TestTag.valueOf(tag);
        }

        @Override
        public String encode(TestTag rawTag) {
            return rawTag.name();
        }

        @Override
        public TestTag startingTag() {
            return TestTag.ALPHA;
        }

        @Override
        public SortedSet<TestTag> tags() {
            return tags;
        }
    }

    record WithFeaturesParameters(
            String name,
            Supplier<AnnotatorSequence<TestTag>> sequenceSupplier,
            boolean expectedFeaturesAvailable,
            List<Set<Feature>> expectedFeatures,
            boolean expectedVerboseFeaturesAvailable,
            List<Set<Feature>> expectedVerboseFeatures
    ) {}

    private static final TestTagProvider EVERY_TAG = new TestTagProvider(TestTag.values());
    private static final List<Set<Feature>> KEY_FEATURES = List
            .of(Set.of(createFeature("k1")), Set.of(createFeature("k2a"), createFeature("k2b")));
    private static final SessionProgress PROGRESS = SessionProgress.builder().accepted(1).left(2).skipped(3).build();
    private static final List<Set<Feature>> VERBOSE_FEATURES = List.of(Set.of(createFeature("v1")), Set.of());

    private static void assertToken(
            AnnotatorToken<TestTag> token,
            String expectedToken,
            TestTag expectedTag,
            Double expectedConfidence,
            List<TestTag> expectedKeyOrder,
            Double expectedTopScore
    ) {
        assertEquals(expectedToken, token.token());
        assertEquals(Set.of(), token.features());
        assertEquals(Set.of(), token.verboseFeatures());
        assertEquals(expectedTag, token.initialTag());
        assertEquals(expectedConfidence, token.initialConfidence());
        assertEquals(expectedKeyOrder, List.copyOf(token.alternativeTagScores().keySet()));
        assertEquals(expectedTopScore, token.alternativeTagScores().get(expectedTag));
    }

    @Test
    void builder__defaultStartingTagOutsideTagsIsNotAdded() {
        // ARRANGE //
        TestTagProvider tagProvider = new TestTagProvider(TestTag.BETA, TestTag.GAMMA);

        // ACT //
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence.builder(tokenization(List.of("a")), tagProvider)
                .position(1, 1)
                .build();

        // ASSERT //
        AnnotatorToken<TestTag> token = sequence.tokens().getFirst();
        assertEquals(TestTag.ALPHA, token.initialTag());
        Assertions.assertNull(token.initialConfidence());
        assertEquals(List.of(TestTag.BETA, TestTag.GAMMA), List.copyOf(token.alternativeTagScores().keySet()));
    }

    static Stream<DefensiveCopyParameters> builder__defensivelyCopiesFeatureInputs() {
        return Stream.of(
                new DefensiveCopyParameters(
                        "withoutTagger",
                        (features, verboseFeatures) -> AnnotatorSequence
                                .builder(tokenization(List.of("a")), new TestTagProvider(TestTag.values()))
                                .position(1, 1)
                                .features(features)
                                .verboseFeatures(verboseFeatures)
                                .build()
                ),
                new DefensiveCopyParameters(
                        "withTagger",
                        (features, verboseFeatures) -> AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG)
                                .position(1, 1)
                                .features(features)
                                .verboseFeatures(verboseFeatures)
                                .build()
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void builder__defensivelyCopiesFeatureInputs(DefensiveCopyParameters parameters) {
        // ARRANGE //
        List<Set<Feature>> features = new ArrayList<>(List.of(new HashSet<>(Set.of(createFeature("k1")))));
        List<Set<Feature>> verboseFeatures = new ArrayList<>(List.of(new HashSet<>(Set.of(createFeature("v1")))));
        AnnotatorSequence<TestTag> sequence = parameters.factory().apply(features, verboseFeatures);

        // ACT //
        features.getFirst().add(createFeature("late"));
        verboseFeatures.getFirst().add(createFeature("late"));

        // ASSERT //
        assertEquals(Set.of(createFeature("k1")), sequence.tokens().getFirst().features());
        assertEquals(Set.of(createFeature("v1")), sequence.tokens().getFirst().verboseFeatures());
    }

    @Test
    void builder__defensivelyCopiesInitialTags() {
        // ARRANGE //
        List<TestTag> initialTags = new ArrayList<>(List.of(TestTag.BETA));
        AnnotatorSequence.Builder<TestTag> builder = AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG)
                .position(1, 1)
                .initialTags(initialTags);

        // ACT //
        initialTags.set(0, TestTag.GAMMA);
        AnnotatorSequence<TestTag> sequence = builder.build();

        // ASSERT //
        assertEquals(TestTag.BETA, sequence.tokens().getFirst().initialTag());
    }

    @SuppressWarnings({"DataFlowIssue", "NullAway"})
    static Stream<ExceptionParameters> builder__exception() {
        TestTagProvider provider = new TestTagProvider(TestTag.values());
        return Stream.of(
                new ExceptionParameters(
                        "position_sequenceNumberZero",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG).position(0, 1),
                        IllegalArgumentException.class,
                        "sequenceNumber must be at least 1, got: 0"
                ),
                new ExceptionParameters(
                        "position_sequenceNumberNegative",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG).position(-1, 1),
                        IllegalArgumentException.class,
                        "sequenceNumber must be at least 1, got: -1"
                ),
                new ExceptionParameters(
                        "position_totalSequencesNegative",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG).position(1, -1),
                        IllegalArgumentException.class,
                        "totalSequences must be at least sequenceNumber, got: totalSequences=-1, sequenceNumber=1"
                ),
                new ExceptionParameters(
                        "position_totalSequencesLessThanSequenceNumber",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG).position(3, 2),
                        IllegalArgumentException.class,
                        "totalSequences must be at least sequenceNumber, got: totalSequences=2, sequenceNumber=3"
                ),
                new ExceptionParameters(
                        "position_notSet",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG).build(),
                        IllegalStateException.class,
                        "position must be set"
                ),
                new ExceptionParameters(
                        "withTagger_featuresSizeMismatch",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG)
                                .position(1, 1)
                                .features(List.of(Set.of(createFeature("f1")), Set.of(createFeature("f2"))))
                                .build(),
                        IllegalArgumentException.class,
                        "features must have one entry per token, got: features=2, tokens=1"
                ),
                new ExceptionParameters(
                        "withTagger_verboseFeaturesSizeMismatch",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG)
                                .position(1, 1)
                                .features(List.of(Set.of(createFeature("f1"))))
                                .verboseFeatures(List.of(Set.of(createFeature("v1")), Set.of(createFeature("v2"))))
                                .build(),
                        IllegalArgumentException.class,
                        "verboseFeatures must have one entry per token, got: verboseFeatures=2, tokens=1"
                ),
                new ExceptionParameters(
                        "withoutTagger_emptyTags",
                        () -> AnnotatorSequence.builder(tokenization(List.of("a")), new TestTagProvider()),
                        IllegalArgumentException.class,
                        "tagProvider.tags() must not be empty"
                ),
                new ExceptionParameters(
                        "withoutTagger_nullTokenization",
                        () -> AnnotatorSequence.builder((Tokenization) null, provider),
                        NullPointerException.class,
                        "tokenization must not be null"
                ),
                new ExceptionParameters(
                        "withoutTagger_nullTagProvider",
                        () -> AnnotatorSequence.builder(tokenization(List.of("a")), null),
                        NullPointerException.class,
                        "tagProvider must not be null"
                ),
                new ExceptionParameters(
                        "withoutTagger_featuresSizeMismatch",
                        () -> AnnotatorSequence.builder(tokenization(List.of("a")), provider)
                                .position(1, 1)
                                .features(List.of(Set.of(createFeature("f1")), Set.of(createFeature("f2"))))
                                .build(),
                        IllegalArgumentException.class,
                        "features must have one entry per token, got: features=2, tokens=1"
                ),
                new ExceptionParameters(
                        "withoutTagger_verboseFeaturesSizeMismatch",
                        () -> AnnotatorSequence.builder(tokenization(List.of("a")), provider)
                                .position(1, 1)
                                .features(List.of(Set.of(createFeature("f1"))))
                                .verboseFeatures(List.of(Set.of(createFeature("v1")), Set.of(createFeature("v2"))))
                                .build(),
                        IllegalArgumentException.class,
                        "verboseFeatures must have one entry per token, got: verboseFeatures=2, tokens=1"
                ),
                new ExceptionParameters(
                        "initialTags_sizeMismatch",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG)
                                .position(1, 1)
                                .initialTags(List.of(TestTag.ALPHA, TestTag.BETA))
                                .build(),
                        IllegalArgumentException.class,
                        "initialTags must have one entry per token, got: initialTags=2, tokens=1"
                ),
                new ExceptionParameters(
                        "initialTags_null",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG).initialTags(null),
                        NullPointerException.class,
                        "initialTags must not be null"
                ),
                new ExceptionParameters(
                        "progress_null",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG).progress(null),
                        NullPointerException.class,
                        "progress must not be null"
                ),
                new ExceptionParameters(
                        "tagged_with_provider_null_tagging",
                        () -> AnnotatorSequence.builder((TaggedTokenization<TestTag>) null, provider),
                        NullPointerException.class,
                        "taggedTokenization must not be null"
                ),
                new ExceptionParameters(
                        "tagged_with_provider_null_provider",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), (TagProvider<TestTag>) null),
                        NullPointerException.class,
                        "tagProvider must not be null"
                ),
                new ExceptionParameters(
                        "tagged_with_provider_no_tags",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), new TestTagProvider()),
                        IllegalArgumentException.class,
                        "tagProvider.tags() must not be empty"
                ),
                new ExceptionParameters(
                        "tagged_with_provider_undefined_top_tag",
                        () -> AnnotatorSequence.builder(singleTokenTagging(), new TestTagProvider(TestTag.BETA)),
                        IllegalArgumentException.class,
                        "the tagger's top tag is not one of tagProvider.tags(), token: a, tag: ALPHA"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void builder__exception(ExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    record InitialTagsParameters(
            String name,
            Map<TestTag, Double> scores,
            TestTag initialTag,
            @Nullable Double expectedInitialConfidence,
            List<Map.Entry<TestTag, Double>> expectedScores
    ) {}

    static Stream<InitialTagsParameters> builder__initialTags() {
        return Stream.of(
                new InitialTagsParameters(
                        "model_disagrees",
                        scoreMap(TestTag.ALPHA, 0.97, TestTag.BETA, 0.02),
                        TestTag.BETA,
                        0.02,
                        List.of(Map.entry(TestTag.ALPHA, 0.97), Map.entry(TestTag.BETA, 0.02))
                ),
                new InitialTagsParameters(
                        "initial_tag_outside_the_choices",
                        scoreMap(TestTag.ALPHA, 0.9, TestTag.BETA, 0.1),
                        TestTag.GAMMA,
                        null,
                        List.of(
                                Map.entry(TestTag.ALPHA, 0.9),
                                Map.entry(TestTag.BETA, 0.1),
                                new AbstractMap.SimpleEntry<>(TestTag.GAMMA, null)
                        )
                ),
                new InitialTagsParameters(
                        "tie_with_the_top_score",
                        scoreMap(TestTag.ALPHA, 0.5, TestTag.BETA, 0.5),
                        TestTag.BETA,
                        0.5,
                        List.of(Map.entry(TestTag.ALPHA, 0.5), Map.entry(TestTag.BETA, 0.5))
                ),
                new InitialTagsParameters(
                        "no_disagreement",
                        scoreMap(TestTag.ALPHA, 0.9, TestTag.BETA, 0.1),
                        TestTag.ALPHA,
                        0.9,
                        List.of(Map.entry(TestTag.ALPHA, 0.9), Map.entry(TestTag.BETA, 0.1))
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void builder__initialTags(InitialTagsParameters parameters) {
        // ARRANGE //
        TaggedSequence<TestTag> tagged = new TaggedSequence<>(
                List.of("token"),
                List.of(Set.of()),
                List.of(parameters.scores())
        );

        // ACT //
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence
                .builder(tagging(tagged), new TestTagProvider(TestTag.ALPHA, TestTag.BETA))
                .position(1, 1)
                .initialTags(List.of(parameters.initialTag()))
                .build();

        // ASSERT //
        AnnotatorToken<TestTag> token = sequence.tokens().getFirst();
        assertEquals(parameters.initialTag(), token.initialTag());
        assertEquals(parameters.expectedInitialConfidence(), token.initialConfidence());
        assertEquals(parameters.expectedScores(), List.copyOf(token.alternativeTagScores().entrySet()));
    }

    @Test
    void builder__initialTagsAddUnknownTagToItsTokenOnly() {
        // ARRANGE //
        TestTagProvider tagProvider = new TestTagProvider(TestTag.ALPHA, TestTag.GAMMA);

        // ACT //
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence.builder(tokenization(List.of("a", "b")), tagProvider)
                .position(1, 1)
                .initialTags(List.of(TestTag.BETA, TestTag.ALPHA))
                .build();

        // ASSERT //
        assertEquals(
                List.of(TestTag.ALPHA, TestTag.BETA, TestTag.GAMMA),
                List.copyOf(sequence.tokens().getFirst().alternativeTagScores().keySet())
        );
        assertEquals(
                List.of(TestTag.ALPHA, TestTag.GAMMA),
                List.copyOf(sequence.tokens().get(1).alternativeTagScores().keySet())
        );
    }

    record InitialTagsWithoutTaggerParameters(
            String name,
            TestTagProvider tagProvider,
            TestTag initialTag,
            List<TestTag> expectedKeyOrder
    ) {}

    static Stream<InitialTagsWithoutTaggerParameters> builder__initialTagsWithoutTagger() {
        return Stream.of(
                new InitialTagsWithoutTaggerParameters(
                        "known_tag",
                        new TestTagProvider(TestTag.values()),
                        TestTag.BETA,
                        List.of(TestTag.ALPHA, TestTag.BETA, TestTag.GAMMA)
                ),
                new InitialTagsWithoutTaggerParameters(
                        "unknown_tag",
                        new TestTagProvider(TestTag.ALPHA, TestTag.GAMMA),
                        TestTag.BETA,
                        List.of(TestTag.ALPHA, TestTag.BETA, TestTag.GAMMA)
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void builder__initialTagsWithoutTagger(InitialTagsWithoutTaggerParameters parameters) {
        // ACT //
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence
                .builder(tokenization(List.of("a")), parameters.tagProvider())
                .position(1, 1)
                .initialTags(List.of(parameters.initialTag()))
                .build();

        // ASSERT //
        AnnotatorToken<TestTag> token = sequence.tokens().getFirst();
        assertEquals(parameters.initialTag(), token.initialTag());
        Assertions.assertNull(token.initialConfidence());
        assertEquals(parameters.expectedKeyOrder(), List.copyOf(token.alternativeTagScores().keySet()));
        token.alternativeTagScores().values().forEach(Assertions::assertNull);
    }

    @Test
    void builder__offersEveryDefinedTagAndDropsTheOthers() {
        // ARRANGE //
        TaggedTokenization<TestTag> tagged = tagging(
                new TaggedSequence<>(
                        List.of("a"),
                        List.of(Set.of()),
                        List.of(Map.of(TestTag.BETA, 0.7, TestTag.GAMMA, 0.3))
                )
        );

        // ACT //
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence
                .builder(tagged, new TestTagProvider(TestTag.ALPHA, TestTag.BETA))
                .position(1, 1)
                .build();

        // ASSERT //
        AnnotatorToken<TestTag> token = sequence.tokens().getFirst();
        assertEquals(TestTag.BETA, token.initialTag());
        assertEquals(0.7, token.initialConfidence());
        assertEquals(List.of(TestTag.BETA, TestTag.ALPHA), List.copyOf(token.alternativeTagScores().keySet()));
        Assertions.assertNull(token.alternativeTagScores().get(TestTag.ALPHA));
        assertEquals(1.0, sequence.probabilityOf(List.of(TestTag.BETA)));
    }

    record UnscoredStartingTagParameters(
            String name,
            AnnotatorSequence.Builder<TestTag> builder,
            TestTag initialTag,
            @Nullable Double expectedConfidence
    ) {}

    static Stream<UnscoredStartingTagParameters> builder__unscoredStartingTag() {
        TestTagProvider everyTag = new TestTagProvider(TestTag.values());
        return Stream.of(
                new UnscoredStartingTagParameters(
                        "tagger_and_provider",
                        AnnotatorSequence.builder(singleTokenTagging(), everyTag),
                        TestTag.GAMMA,
                        null
                ),
                new UnscoredStartingTagParameters(
                        "tagger_and_provider_with_tag_outside_it",
                        AnnotatorSequence.builder(singleTokenTagging(), new TestTagProvider(TestTag.ALPHA)),
                        TestTag.GAMMA,
                        null
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void builder__unscoredStartingTag(UnscoredStartingTagParameters parameters) {
        // ACT //
        AnnotatorSequence<TestTag> sequence = parameters.builder()
                .position(1, 1)
                .initialTags(List.of(parameters.initialTag()))
                .build();

        // ASSERT //
        AnnotatorToken<TestTag> token = sequence.tokens().getFirst();
        assertEquals(parameters.initialTag(), token.initialTag());
        assertEquals(parameters.expectedConfidence(), token.initialConfidence());
        Assertions.assertTrue(token.alternativeTagScores().containsKey(parameters.initialTag()));
    }

    static Stream<CanonicalOrderingParameters> canonicalOrdering() {
        return Stream.of(
                new CanonicalOrderingParameters(
                        "descending_scores_distinct",
                        scoreMap(TestTag.BETA, 0.5, TestTag.GAMMA, 0.3, TestTag.ALPHA, 0.1),
                        List.of(TestTag.BETA, TestTag.GAMMA, TestTag.ALPHA)
                ),
                new CanonicalOrderingParameters(
                        "ties_broken_by_natural_tag_order",
                        scoreMap(TestTag.GAMMA, 0.5, TestTag.ALPHA, 0.5, TestTag.BETA, 0.2),
                        List.of(TestTag.ALPHA, TestTag.GAMMA, TestTag.BETA)
                ),
                new CanonicalOrderingParameters(
                        "all_tied_natural_order",
                        scoreMap(TestTag.GAMMA, 0.5, TestTag.BETA, 0.5, TestTag.ALPHA, 0.5),
                        List.of(TestTag.ALPHA, TestTag.BETA, TestTag.GAMMA)
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void canonicalOrdering(CanonicalOrderingParameters parameters) {
        // ARRANGE //
        TaggedSequence<TestTag> tagged = new TaggedSequence<>(
                List.of("token"),
                List.of(Set.of()),
                List.of(parameters.inputScores())
        );

        // ACT //
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence.builder(tagging(tagged), EVERY_TAG)
                .position(1, 1)
                .build();

        // ASSERT //
        assertEquals(
                parameters.expectedKeyOrder(),
                List.copyOf(sequence.tokens().getFirst().alternativeTagScores().keySet())
        );
    }

    @Test
    void canonicalOrdering__nullScoresSortLastInTagProviderOrder() {
        // ARRANGE //
        TestTagProvider tagProvider = new TestTagProvider(TestTag.values());

        // ACT //
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence.builder(tokenization(List.of("a")), tagProvider)
                .position(1, 1)
                .build();

        // ASSERT //
        AnnotatorToken<TestTag> annotatorToken = sequence.tokens().getFirst();
        assertEquals(
                List.of(TestTag.ALPHA, TestTag.BETA, TestTag.GAMMA),
                List.copyOf(annotatorToken.alternativeTagScores().keySet())
        );
        annotatorToken.alternativeTagScores().values().forEach(Assertions::assertNull);
    }

    @Test
    void currentTags__equalInitialTagsWhenBuilt() {
        // ACT //
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence
                .builder(tokenization(List.of("a", "b")), new TestTagProvider(TestTag.values()))
                .position(1, 1)
                .initialTags(List.of(TestTag.GAMMA, TestTag.BETA))
                .build();

        // ASSERT //
        assertEquals(List.of(TestTag.GAMMA, TestTag.BETA), sequence.currentTags());
    }

    record EqualsAnnotatorSequenceParameters(
            String name,
            AnnotatorSequence<TestTag> first,
            AnnotatorSequence<TestTag> second,
            boolean expectedEqual
    ) {}

    static Stream<EqualsAnnotatorSequenceParameters> equals__annotatorSequence() {
        TestTagProvider provider = new TestTagProvider(TestTag.values());
        TaggedTokenization<TestTag> tagged = singleTokenTagging();
        AnnotatorSequence<TestTag> baseline = AnnotatorSequence.builder(tagged, EVERY_TAG).position(1, 2).build();
        AnnotatorSequence<TestTag> untagged = AnnotatorSequence.builder(tokenization(List.of("a", "b")), provider)
                .position(1, 2)
                .build();
        return Stream.of(
                new EqualsAnnotatorSequenceParameters(
                        "equal",
                        baseline,
                        AnnotatorSequence.builder(tagged, EVERY_TAG).position(1, 2).build(),
                        true
                ),
                new EqualsAnnotatorSequenceParameters("same_instance", baseline, baseline, true),
                new EqualsAnnotatorSequenceParameters(
                        "equal_separate_tokenizations",
                        untagged,
                        AnnotatorSequence.builder(tokenization(List.of("a", "b")), provider).position(1, 2).build(),
                        true
                ),
                new EqualsAnnotatorSequenceParameters(
                        "different_currentTags",
                        baseline,
                        baseline.withCurrentTags(List.of(TestTag.BETA)),
                        false
                ),
                new EqualsAnnotatorSequenceParameters(
                        "different_featureAvailability",
                        baseline,
                        AnnotatorSequence.builder(tagged, EVERY_TAG).position(1, 2).features(List.of(Set.of())).build(),
                        false
                ),
                new EqualsAnnotatorSequenceParameters(
                        "equal_progress",
                        AnnotatorSequence.builder(tagged, EVERY_TAG).position(1, 2).progress(PROGRESS).build(),
                        AnnotatorSequence.builder(tagged, EVERY_TAG)
                                .position(1, 2)
                                .progress(SessionProgress.builder().accepted(1).left(2).skipped(3).build())
                                .build(),
                        true
                ),
                new EqualsAnnotatorSequenceParameters(
                        "different_progress",
                        baseline,
                        AnnotatorSequence.builder(tagged, EVERY_TAG).position(1, 2).progress(PROGRESS).build(),
                        false
                ),
                new EqualsAnnotatorSequenceParameters(
                        "different_sequenceNumber",
                        baseline,
                        AnnotatorSequence.builder(tagged, EVERY_TAG).position(2, 2).build(),
                        false
                ),
                new EqualsAnnotatorSequenceParameters(
                        "different_surface",
                        untagged,
                        AnnotatorSequence.builder(new WhitespaceTokenizer().tokenize("a  b"), provider)
                                .position(1, 2)
                                .build(),
                        false
                ),
                new EqualsAnnotatorSequenceParameters(
                        "different_taggedTokenization",
                        baseline,
                        AnnotatorSequence.builder(singleTokenTagging(tags -> 0.5), EVERY_TAG).position(1, 2).build(),
                        false
                ),
                new EqualsAnnotatorSequenceParameters(
                        "different_tokens",
                        baseline,
                        AnnotatorSequence.builder(tagged, EVERY_TAG)
                                .position(1, 2)
                                .initialTags(List.of(TestTag.BETA))
                                .build(),
                        false
                ),
                new EqualsAnnotatorSequenceParameters(
                        "different_totalSequences",
                        baseline,
                        AnnotatorSequence.builder(tagged, EVERY_TAG).position(1, 3).build(),
                        false
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void equals__annotatorSequence(EqualsAnnotatorSequenceParameters parameters) {
        // ACT //
        boolean actual = parameters.first().equals(parameters.second());

        // ASSERT //
        assertEquals(parameters.expectedEqual(), actual);
        assertEquals(parameters.expectedEqual(), parameters.first().hashCode() == parameters.second().hashCode());
        assertEquals(parameters.expectedEqual(), parameters.first().toString().equals(parameters.second().toString()));
    }

    record EqualsAnnotatorTokenParameters(String name, AnnotatorToken<TestTag> other, boolean expectedEqual) {}

    static Stream<EqualsAnnotatorTokenParameters> equals__annotatorToken() {
        Set<Feature> features = Set.of(createFeature("k1"));
        Set<Feature> verbose = Set.of(createFeature("v1"));
        Map<TestTag, @Nullable Double> scores = Map.of(TestTag.ALPHA, 0.9);
        return Stream.of(
                new EqualsAnnotatorTokenParameters(
                        "equal",
                        new AnnotatorToken<>("a", features, TestTag.ALPHA, 0.9, scores, verbose),
                        true
                ),
                new EqualsAnnotatorTokenParameters(
                        "different_alternativeTagScores",
                        new AnnotatorToken<>("a", features, TestTag.ALPHA, 0.9, Map.of(TestTag.BETA, 0.9), verbose),
                        false
                ),
                new EqualsAnnotatorTokenParameters(
                        "different_features",
                        new AnnotatorToken<>("a", Set.of(), TestTag.ALPHA, 0.9, scores, verbose),
                        false
                ),
                new EqualsAnnotatorTokenParameters(
                        "different_initialConfidence",
                        new AnnotatorToken<>("a", features, TestTag.ALPHA, null, scores, verbose),
                        false
                ),
                new EqualsAnnotatorTokenParameters(
                        "different_initialTag",
                        new AnnotatorToken<>("a", features, TestTag.BETA, 0.9, scores, verbose),
                        false
                ),
                new EqualsAnnotatorTokenParameters(
                        "different_token",
                        new AnnotatorToken<>("b", features, TestTag.ALPHA, 0.9, scores, verbose),
                        false
                ),
                new EqualsAnnotatorTokenParameters(
                        "different_verboseFeatures",
                        new AnnotatorToken<>("a", features, TestTag.ALPHA, 0.9, scores, Set.of()),
                        false
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void equals__annotatorToken(EqualsAnnotatorTokenParameters parameters) {
        // ARRANGE //
        AnnotatorToken<TestTag> baseline = new AnnotatorToken<>(
                "a",
                Set.of(createFeature("k1")),
                TestTag.ALPHA,
                0.9,
                Map.of(TestTag.ALPHA, 0.9),
                Set.of(createFeature("v1"))
        );

        // ACT //
        boolean actual = baseline.equals(parameters.other());

        // ASSERT //
        assertEquals(parameters.expectedEqual(), actual);
        assertEquals(parameters.expectedEqual(), baseline.hashCode() == parameters.other().hashCode());
        assertEquals(parameters.expectedEqual(), baseline.toString().equals(parameters.other().toString()));
    }

    record EqualsNullOrOtherTypeParameters(String name, Object value, @Nullable Object other) {}

    static Stream<EqualsNullOrOtherTypeParameters> equals__nullOrOtherType() {
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG)
                .position(1, 1)
                .build();
        AnnotatorToken<TestTag> token = sequence.tokens().getFirst();
        return Stream.of(
                new EqualsNullOrOtherTypeParameters("annotatorSequence_null", sequence, null),
                new EqualsNullOrOtherTypeParameters("annotatorSequence_otherType", sequence, "a"),
                new EqualsNullOrOtherTypeParameters("annotatorToken_null", token, null),
                new EqualsNullOrOtherTypeParameters("annotatorToken_otherType", token, "a")
        );
    }

    @MethodSource
    @ParameterizedTest
    void equals__nullOrOtherType(EqualsNullOrOtherTypeParameters parameters) {
        // ACT + ASSERT //
        // The value goes first so that its own equals method is the one called.
        assertNotEquals(parameters.value(), parameters.other());
    }

    private static AnnotatorSequence<TestTag> immutableFeaturedSequence() {
        return AnnotatorSequence.builder(tokenization(List.of("a")), new TestTagProvider(TestTag.values()))
                .position(1, 1)
                .features(List.of(Set.of(createFeature("k1"))))
                .verboseFeatures(List.of(Set.of(createFeature("v1"))))
                .build();
    }

    private static AnnotatorSequence<TestTag> immutableSequence() {
        return AnnotatorSequence.builder(tokenization(List.of("a")), new TestTagProvider(TestTag.values()))
                .position(1, 1)
                .build();
    }

    @Test
    void probabilityOf__delegatesToTaggingAndNullWithoutTagger() {
        // ARRANGE //
        List<TestTag> tags = List.of(TestTag.ALPHA);

        // ACT //
        AnnotatorSequence<TestTag> tagged = AnnotatorSequence.builder(singleTokenTagging(candidate -> 0.5), EVERY_TAG)
                .position(1, 1)
                .build();
        AnnotatorSequence<TestTag> untagged = immutableSequence();

        // ASSERT //
        assertEquals(0.5, tagged.probabilityOf(tags));
        Assertions.assertNull(untagged.probabilityOf(tags));
    }

    @Test
    void probabilityOf__scoresInitialTags() {
        // ARRANGE //
        ToDoubleFunction<List<TestTag>> probabilityFunction = tags -> tags.equals(List.of(TestTag.BETA)) ? 0.25 : 0.75;

        // ACT //
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence
                .builder(singleTokenTagging(probabilityFunction), EVERY_TAG)
                .position(1, 1)
                .initialTags(List.of(TestTag.BETA))
                .build();

        // ASSERT //
        List<TestTag> initialTags = sequence.tokens().stream().map(AnnotatorToken::initialTag).toList();
        assertEquals(0.25, sequence.probabilityOf(initialTags));
    }

    @Test
    void progress__emptyByDefault() {
        // ACT //
        AnnotatorSequence<TestTag> sequence = immutableSequence();

        // ASSERT //
        assertEquals(Optional.empty(), sequence.progress());
    }

    @Test
    void progress__returnsTheOneSet() {
        // ACT //
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence.builder(singleTokenTagging(), EVERY_TAG)
                .position(1, 1)
                .progress(PROGRESS)
                .build();

        // ASSERT //
        assertEquals(Optional.of(PROGRESS), sequence.progress());
    }

    private static TaggedTokenization<TestTag> singleTokenTagging() {
        return singleTokenTagging(tags -> 1.0);
    }

    private static TaggedTokenization<TestTag> singleTokenTagging(ToDoubleFunction<List<TestTag>> probabilityFunction) {
        TaggedSequence<TestTag> tagged = new TaggedSequence<>(
                List.of("a"),
                List.of(Set.of()),
                List.of(Map.of(TestTag.ALPHA, 1.0))
        );
        return TaggedTokenizations.of(tagged, tokenization(List.of("a")), probabilityFunction);
    }

    record SurfaceParameters(String name, AnnotatorSequence<TestTag> sequence) {}

    static Stream<SurfaceParameters> surface() {
        Tokenization irregular = new WhitespaceTokenizer().tokenize("Smith,  Jones .");
        TaggedSequence<TestTag> tagged = new TaggedSequence<>(
                irregular.sequence().stream().map(PositionedToken::token).toList(),
                List.of(Set.of(), Set.of(), Set.of()),
                Collections.nCopies(3, Map.of(TestTag.ALPHA, 1.0))
        );
        return Stream.of(
                new SurfaceParameters(
                        "withTagger",
                        AnnotatorSequence.builder(TaggedTokenizations.of(tagged, irregular, tags -> 1.0), EVERY_TAG)
                                .position(1, 1)
                                .build()
                ),
                new SurfaceParameters(
                        "withoutTagger",
                        AnnotatorSequence.builder(irregular, new TestTagProvider(TestTag.values()))
                                .position(1, 1)
                                .build()
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void surface(SurfaceParameters parameters) {
        // ACT //
        String surface = parameters.sequence().surface();

        // ASSERT //
        assertEquals("Smith,  Jones .", surface);
    }

    private static TaggedTokenization<TestTag> tagging(TaggedSequence<TestTag> tagged) {
        List<String> tokens = tagged.stream().map(PositionedToken::token).toList();
        return TaggedTokenizations.of(tagged, tokenization(tokens), tags -> 1.0);
    }

    private static TaggedTokenization<TestTag> twoTokenTagging() {
        return tagging(
                new TaggedSequence<>(
                        List.of("the", "fox"),
                        List.of(Set.of(createFeature("e1")), Set.of(createFeature("e2"))),
                        List.of(Map.of(TestTag.ALPHA, 1.0), Map.of(TestTag.BETA, 1.0))
                )
        );
    }

    // The null cases pass null on purpose to check the documented contract.
    @SuppressWarnings({"DataFlowIssue", "NullAway"})
    static Stream<ExceptionParameters> withCurrentTags__exception() {
        return Stream.of(
                new ExceptionParameters(
                        "size_mismatch",
                        () -> immutableSequence().withCurrentTags(List.of(TestTag.ALPHA, TestTag.BETA)),
                        IllegalArgumentException.class,
                        "currentTags must have one entry per token, got: currentTags=2, tokens=1"
                ),
                new ExceptionParameters(
                        "null_list",
                        () -> immutableSequence().withCurrentTags(null),
                        NullPointerException.class,
                        "currentTags must not be null"
                ),
                // List.copyOf rejects the null element without a message.
                new ExceptionParameters(
                        "null_tag",
                        () -> immutableSequence().withCurrentTags(Collections.singletonList(null)),
                        NullPointerException.class,
                        null
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void withCurrentTags__exception(ExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    @Test
    void withCurrentTags__sharesEverythingElse() {
        // ARRANGE //
        AnnotatorSequence<TestTag> original = AnnotatorSequence.builder(twoTokenTagging(), EVERY_TAG)
                .position(2, 5)
                .features(KEY_FEATURES)
                .progress(PROGRESS)
                .build();
        List<TestTag> tags = new ArrayList<>(List.of(TestTag.GAMMA, TestTag.GAMMA));

        // ACT //
        AnnotatorSequence<TestTag> changed = original.withCurrentTags(tags);
        tags.set(0, TestTag.ALPHA);

        // ASSERT //
        assertEquals(List.of(TestTag.GAMMA, TestTag.GAMMA), changed.currentTags());
        assertEquals(List.of(TestTag.ALPHA, TestTag.BETA), original.currentTags());
        assertEquals(original.tokens(), changed.tokens());
        assertEquals(original.surface(), changed.surface());
        assertEquals(original.featureAvailability(), changed.featureAvailability());
        assertEquals(Optional.of(PROGRESS), changed.progress());
        assertEquals(original.sequenceNumber(), changed.sequenceNumber());
        assertEquals(original.totalSequences(), changed.totalSequences());
        assertEquals(original, changed.withCurrentTags(original.currentTags()));
    }

    static Stream<WithFeaturesParameters> withFeatures__populatesTokensAndAvailability() {
        TestTagProvider provider = new TestTagProvider(TestTag.values());
        List<Set<Feature>> noFeatures = List.of(Set.of(), Set.of());
        return Stream.of(
                new WithFeaturesParameters(
                        "withTagger_keyOnly",
                        () -> AnnotatorSequence.builder(twoTokenTagging(), EVERY_TAG)
                                .position(1, 1)
                                .features(KEY_FEATURES)
                                .build(),
                        true,
                        KEY_FEATURES,
                        false,
                        noFeatures
                ),
                new WithFeaturesParameters(
                        "withTagger_keyAndVerbose",
                        () -> AnnotatorSequence.builder(twoTokenTagging(), EVERY_TAG)
                                .position(1, 1)
                                .features(KEY_FEATURES)
                                .verboseFeatures(VERBOSE_FEATURES)
                                .build(),
                        true,
                        KEY_FEATURES,
                        true,
                        VERBOSE_FEATURES
                ),
                new WithFeaturesParameters(
                        "withTagger_verboseOnly",
                        () -> AnnotatorSequence.builder(twoTokenTagging(), EVERY_TAG)
                                .position(1, 1)
                                .verboseFeatures(VERBOSE_FEATURES)
                                .build(),
                        false,
                        noFeatures,
                        true,
                        VERBOSE_FEATURES
                ),
                new WithFeaturesParameters(
                        "withoutTagger_keyOnly",
                        () -> AnnotatorSequence.builder(tokenization(List.of("the", "fox")), provider)
                                .position(1, 1)
                                .features(KEY_FEATURES)
                                .build(),
                        true,
                        KEY_FEATURES,
                        false,
                        noFeatures
                ),
                new WithFeaturesParameters(
                        "withoutTagger_keyAndVerbose",
                        () -> AnnotatorSequence.builder(tokenization(List.of("the", "fox")), provider)
                                .position(1, 1)
                                .features(KEY_FEATURES)
                                .verboseFeatures(VERBOSE_FEATURES)
                                .build(),
                        true,
                        KEY_FEATURES,
                        true,
                        VERBOSE_FEATURES
                ),
                new WithFeaturesParameters(
                        "withoutTagger_verboseOnly",
                        () -> AnnotatorSequence.builder(tokenization(List.of("the", "fox")), provider)
                                .position(1, 1)
                                .verboseFeatures(VERBOSE_FEATURES)
                                .build(),
                        false,
                        noFeatures,
                        true,
                        VERBOSE_FEATURES
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void withFeatures__populatesTokensAndAvailability(WithFeaturesParameters parameters) {
        // ACT //
        AnnotatorSequence<TestTag> sequence = parameters.sequenceSupplier().get();

        // ASSERT //
        assertEquals(parameters.expectedFeaturesAvailable(), sequence.featureAvailability().keyAvailable());
        assertEquals(parameters.expectedVerboseFeaturesAvailable(), sequence.featureAvailability().verboseAvailable());
        assertEquals(parameters.expectedFeatures(), sequence.tokens().stream().map(AnnotatorToken::features).toList());
        assertEquals(
                parameters.expectedVerboseFeatures(),
                sequence.tokens().stream().map(AnnotatorToken::verboseFeatures).toList()
        );
    }

    @Test
    void withoutTagger__populatesDefaults() {
        // ARRANGE //
        var tokens = List.of("a", "b", "c");
        var tagProvider = new TestTagProvider(TestTag.values());

        // ACT //
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence.builder(tokenization(tokens), tagProvider)
                .position(1, 1)
                .build();

        // ASSERT //
        assertEquals(3, sequence.tokens().size());
        assertEquals(FeatureAvailability.NONE, sequence.featureAvailability());
        for (int index = 0; index < tokens.size(); index++) {
            AnnotatorToken<TestTag> annotatorToken = sequence.tokens().get(index);
            assertEquals(tokens.get(index), annotatorToken.token());
            assertEquals(Set.of(), annotatorToken.features());
            assertEquals(Set.of(), annotatorToken.verboseFeatures());
            assertEquals(TestTag.ALPHA, annotatorToken.initialTag());
            Assertions.assertNull(annotatorToken.initialConfidence());
        }
    }

    static Stream<ImmutabilityParameters> withoutTagger__resultIsImmutable() {
        return Stream.of(
                new ImmutabilityParameters(
                        "currentTags_set",
                        () -> immutableSequence().currentTags().set(0, TestTag.BETA)
                ),
                new ImmutabilityParameters(
                        "tokens_add",
                        () -> immutableSequence().tokens().add(immutableSequence().tokens().getFirst())
                ),
                new ImmutabilityParameters("tokens_clear", () -> immutableSequence().tokens().clear()),
                new ImmutabilityParameters("tokens_iteratorRemove", () -> {
                    var iterator = immutableSequence().tokens().iterator();
                    iterator.next();
                    iterator.remove();
                }),
                new ImmutabilityParameters("tokens_remove", () -> immutableSequence().tokens().removeFirst()),
                new ImmutabilityParameters(
                        "tokens_set",
                        () -> immutableSequence().tokens().set(0, immutableSequence().tokens().getFirst())
                ),
                new ImmutabilityParameters(
                        "alternativeTagScores_clear",
                        () -> immutableSequence().tokens().getFirst().alternativeTagScores().clear()
                ),
                new ImmutabilityParameters(
                        "alternativeTagScores_put",
                        () -> immutableSequence().tokens().getFirst().alternativeTagScores().put(TestTag.ALPHA, 0.5)
                ),
                new ImmutabilityParameters(
                        "alternativeTagScores_remove",
                        () -> immutableSequence().tokens().getFirst().alternativeTagScores().remove(TestTag.ALPHA)
                ),
                new ImmutabilityParameters(
                        "features_add",
                        () -> immutableFeaturedSequence().tokens().getFirst().features().add(createFeature("extra"))
                ),
                new ImmutabilityParameters(
                        "verboseFeatures_add",
                        () -> immutableFeaturedSequence().tokens()
                                .getFirst()
                                .verboseFeatures()
                                .add(createFeature("extra"))
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void withoutTagger__resultIsImmutable(ImmutabilityParameters parameters) {
        // ACT + ASSERT //
        assertThrowsExactly(UnsupportedOperationException.class, parameters.action());
    }

    @Test
    void withTagger__copiesFromTaggedSequence() {
        // ARRANGE //
        List<String> tokens = List.of("the", "fox");
        List<Set<Feature>> features = List
                .of(Set.of(createFeature("f1")), Set.of(createFeature("f2"), createFeature("f3")));
        Map<TestTag, Double> firstScores = scoreMap(TestTag.ALPHA, 0.7, TestTag.BETA, 0.2, TestTag.GAMMA, 0.1);
        Map<TestTag, Double> secondScores = scoreMap(TestTag.BETA, 0.6, TestTag.GAMMA, 0.3, TestTag.ALPHA, 0.1);
        TaggedSequence<TestTag> tagged = new TaggedSequence<>(tokens, features, List.of(firstScores, secondScores));

        // ACT //
        AnnotatorSequence<TestTag> sequence = AnnotatorSequence.builder(tagging(tagged), EVERY_TAG)
                .position(2, 5)
                .build();

        // ASSERT //
        assertEquals(2, sequence.sequenceNumber());
        assertEquals(5, sequence.totalSequences());
        assertEquals(2, sequence.tokens().size());
        assertEquals(
                FeatureAvailability.NONE,
                sequence.featureAvailability(),
                "embedded tagger features must not enable the feature display"
        );
        assertToken(
                sequence.tokens().getFirst(),
                "the",
                TestTag.ALPHA,
                0.7,
                List.of(TestTag.ALPHA, TestTag.BETA, TestTag.GAMMA),
                0.7
        );
        assertToken(
                sequence.tokens().get(1),
                "fox",
                TestTag.BETA,
                0.6,
                List.of(TestTag.BETA, TestTag.GAMMA, TestTag.ALPHA),
                0.6
        );
    }
}
