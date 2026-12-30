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

import static org.coordinatekit.crf.core.feature.Feature.createFeature;
import static org.coordinatekit.crf.core.preprocessing.Segments.excluded;
import static org.coordinatekit.crf.core.preprocessing.Segments.token;
import org.coordinatekit.crf.annotator.AnnotatorSequence;
import org.coordinatekit.crf.annotator.FeatureAvailability;
import org.coordinatekit.crf.annotator.SessionProgress;
import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.feature.DefaultFeatureFormat;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.preprocessing.Segment;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.tag.TaggedSequence;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.coordinatekit.crf.core.tag.TaggedTokenizations;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.scoreMap;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.sequenceWith;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tokenization;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.withCurrentTags;
import static org.coordinatekit.crf.annotator.terminal.TaggingPrompts.ALL_VIEW_PROMPT;
import static org.coordinatekit.crf.annotator.terminal.TaggingPrompts.KEY_FEATURES_PROMPT;
import static org.coordinatekit.crf.annotator.terminal.TaggingPrompts.KEY_ONLY_VIEW_PROMPT;
import static org.coordinatekit.crf.annotator.terminal.TaggingPrompts.KEY_VIEW_PROMPT;
import static org.coordinatekit.crf.annotator.terminal.TaggingPrompts.SEQUENCE_PROMPT;
import static org.coordinatekit.crf.annotator.terminal.TaggingPrompts.VERBOSE_FEATURES_PROMPT;
import static org.coordinatekit.crf.annotator.terminal.TaggingPrompts.VERBOSE_ONLY_VIEW_PROMPT;
import static org.coordinatekit.crf.annotator.terminal.TaggingViewModels.editScreen;
import static org.coordinatekit.crf.annotator.terminal.TaggingViewModels.sequenceViewModel;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class TaggingViewModelsTest {
    record FeatureRowsParameters(String name, FeatureView effectiveView, List<String> expectedFeaturesText) {}

    record FooterPromptParameters(
            String name,
            FeatureAvailability availability,
            FeatureView effectiveView,
            String expectedPrompt
    ) {}

    record TotalLikelihoodParameters(
            String name,
            List<String> currentTags,
            @Nullable Double currentTotal,
            @Nullable Double originalTotal,
            @Nullable String expectedText
    ) {}

    private static final List<String> TOKENS = List.of("The", "fox");

    @Test
    void editScreen__listsCandidateTagsInCanonicalOrder() {
        // ARRANGE //
        AnnotatorSequence<String> sequence = AnnotatorSequence
                .builder(tokenization(List.of("the", "fox")), TAG_PROVIDER)
                .position(1, 1)
                .build();

        // ACT //
        EditScreen<String> editScreen = editScreen(sequence, 0, TAG_PROVIDER);

        // ASSERT //
        EditViewModel viewModel = editScreen.viewModel();
        assertEquals("Sequence 1 of 1", viewModel.headerLine());
        assertEquals("Token 1 of 2: the", viewModel.tokenLine());
        assertEquals(
                List.of(
                        new EditViewModel.TagRow("1", "DT", "—"),
                        new EditViewModel.TagRow("2", "NN", "—"),
                        new EditViewModel.TagRow("3", "VB", "—")
                ),
                viewModel.tagRows()
        );
        assertEquals(List.of("DT", "NN", "VB"), editScreen.candidateTags());
    }

    static Stream<FooterPromptParameters> footerPrompt() {
        return Stream.of(
                new FooterPromptParameters(
                        "no_features_legacy_prompt",
                        FeatureAvailability.NONE,
                        FeatureView.NONE,
                        SEQUENCE_PROMPT
                ),
                new FooterPromptParameters(
                        "key_only",
                        FeatureAvailability.KEY_ONLY,
                        FeatureView.NONE,
                        KEY_FEATURES_PROMPT
                ),
                new FooterPromptParameters(
                        "key_and_verbose",
                        FeatureAvailability.BOTH,
                        FeatureView.NONE,
                        KEY_FEATURES_PROMPT
                ),
                new FooterPromptParameters(
                        "verbose_only",
                        FeatureAvailability.VERBOSE_ONLY,
                        FeatureView.NONE,
                        VERBOSE_FEATURES_PROMPT
                ),
                new FooterPromptParameters(
                        "key_view_offers_hide_and_show_all",
                        FeatureAvailability.BOTH,
                        FeatureView.KEY,
                        KEY_VIEW_PROMPT
                ),
                new FooterPromptParameters(
                        "all_view_offers_show_key_only",
                        FeatureAvailability.BOTH,
                        FeatureView.ALL,
                        ALL_VIEW_PROMPT
                ),
                new FooterPromptParameters(
                        "key_only_view_offers_hide",
                        FeatureAvailability.KEY_ONLY,
                        FeatureView.KEY,
                        KEY_ONLY_VIEW_PROMPT
                ),
                new FooterPromptParameters(
                        "verbose_only_view_offers_hide",
                        FeatureAvailability.VERBOSE_ONLY,
                        FeatureView.ALL,
                        VERBOSE_ONLY_VIEW_PROMPT
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void footerPrompt(FooterPromptParameters parameters) {
        // ARRANGE //
        AnnotatorSequence<String> sequence = sequenceWith(parameters.availability());

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                sequence,
                parameters.effectiveView(),
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );

        // ASSERT //
        assertEquals(parameters.expectedPrompt(), viewModel.footerPrompt());
    }

    record HeaderAndSurfaceLineParameters(
            String name,
            List<Segment> segments,
            int sequenceNumber,
            int totalSequences,
            @Nullable SessionProgress progress,
            String expectedHeaderLine,
            String expectedSurfaceLine
    ) {}

    static Stream<HeaderAndSurfaceLineParameters> headerAndSurfaceLines() {
        SessionProgress progress = SessionProgress.builder().accepted(43).left(14).skipped(3).build();
        String header = "Sequence 1 of 60 (43 accepted, 3 skipped, 14 left)";
        List<Segment> dollars = List.of(token("$"), token("5"));
        return Stream.of(
                new HeaderAndSurfaceLineParameters(
                        "without_progress_shows_the_position_alone",
                        dollars,
                        1,
                        60,
                        null,
                        "Sequence 1 of 60",
                        "$5"
                ),
                new HeaderAndSurfaceLineParameters(
                        "with_progress_keeps_the_spacing",
                        dollars,
                        1,
                        60,
                        progress,
                        header,
                        "$5"
                ),
                new HeaderAndSurfaceLineParameters(
                        "groups_every_number",
                        dollars,
                        6_000,
                        10_000,
                        SessionProgress.builder().accepted(1_234).left(5_678).skipped(2_345).build(),
                        "Sequence 6,000 of 10,000 (1,234 accepted, 2,345 skipped, 5,678 left)",
                        "$5"
                ),
                new HeaderAndSurfaceLineParameters(
                        "shows_zero_counts",
                        dollars,
                        812,
                        5_000,
                        SessionProgress.builder().accepted(0).left(1).skipped(0).build(),
                        "Sequence 812 of 5,000 (0 accepted, 0 skipped, 1 left)",
                        "$5"
                ),
                new HeaderAndSurfaceLineParameters(
                        "line_feed",
                        List.of(token("a"), excluded("\n\n"), token("b")),
                        1,
                        60,
                        progress,
                        header,
                        "a  b"
                ),
                new HeaderAndSurfaceLineParameters(
                        "carriage_return_and_line_feed_are_one_space",
                        List.of(token("a"), excluded("\r\n"), token("b")),
                        1,
                        60,
                        progress,
                        header,
                        "a b"
                ),
                new HeaderAndSurfaceLineParameters(
                        "line_separator",
                        List.of(token("a"), excluded("\u2028"), token("b")),
                        1,
                        60,
                        progress,
                        header,
                        "a b"
                ),
                new HeaderAndSurfaceLineParameters(
                        "tab",
                        List.of(token("a"), excluded("\t"), token("b")),
                        1,
                        60,
                        progress,
                        header,
                        "a b"
                ),
                new HeaderAndSurfaceLineParameters(
                        "escape_character_inside_a_token",
                        List.of(token("a\u001b[31mb")),
                        1,
                        60,
                        progress,
                        header,
                        "a [31mb"
                ),
                new HeaderAndSurfaceLineParameters(
                        "c1_control_character_inside_a_token",
                        List.of(token("a\u009b31mb")),
                        1,
                        60,
                        progress,
                        header,
                        "a 31mb"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void headerAndSurfaceLines(HeaderAndSurfaceLineParameters parameters) {
        // ARRANGE //
        AnnotatorSequence.Builder<String> builder = AnnotatorSequence
                .builder(new Tokenization(parameters.segments()), TAG_PROVIDER)
                .position(parameters.sequenceNumber(), parameters.totalSequences());
        SessionProgress progress = parameters.progress();
        if (progress != null) {
            builder.progress(progress);
        }
        AnnotatorSequence<String> sequence = builder.build();

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                sequence,
                FeatureView.NONE,
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );
        EditViewModel editViewModel = editScreen(sequence, 0, TAG_PROVIDER).viewModel();

        // ASSERT //
        assertEquals(parameters.expectedHeaderLine(), viewModel.headerLine());
        assertEquals(parameters.expectedSurfaceLine(), viewModel.surfaceLine());
        assertEquals(parameters.expectedHeaderLine(), editViewModel.headerLine());
        assertEquals(parameters.expectedSurfaceLine(), editViewModel.surfaceLine());
    }

    @Test
    void sequenceViewModel__buildsTokenRowsWithLowConfidenceFlag() {
        // ARRANGE //
        AnnotatorSequence<String> sequence = taggedSequence(null, null);

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                sequence,
                FeatureView.NONE,
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );

        // ASSERT //
        assertEquals("Sequence 1 of 1", viewModel.headerLine());
        assertEquals(
                List.of(
                        new TaggingViewModel.TokenRow("1", "The", "DT", "0.9000", false, null),
                        new TaggingViewModel.TokenRow("2", "fox", "NN", "0.5000", true, null)
                ),
                viewModel.tokenRows()
        );
        assertNull(viewModel.featureRows());
    }

    static Stream<FeatureRowsParameters> sequenceViewModel__featureRows() {
        return Stream.of(
                new FeatureRowsParameters(
                        "key_view_shows_key_features",
                        FeatureView.KEY,
                        List.of("CAP", "ANIMAL, LOWER")
                ),
                new FeatureRowsParameters(
                        "all_view_shows_key_and_verbose_union",
                        FeatureView.ALL,
                        List.of("CAP, WINDOW", "ANIMAL, LOWER")
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void sequenceViewModel__featureRows(FeatureRowsParameters parameters) {
        // ARRANGE //
        List<Set<Feature>> key = List
                .of(Set.of(createFeature("CAP")), Set.of(createFeature("ANIMAL"), createFeature("LOWER")));
        List<Set<Feature>> verbose = List.of(Set.of(createFeature("WINDOW")), Set.of(createFeature("ANIMAL")));
        AnnotatorSequence<String> sequence = taggedSequence(key, verbose);

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                sequence,
                parameters.effectiveView(),
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );

        // ASSERT //
        assertNotNull(viewModel.featureRows());
        List<String> actual = viewModel.featureRows().stream().map(TaggingViewModel.FeatureRow::featuresText).toList();
        assertEquals(parameters.expectedFeaturesText(), actual);
    }

    @Test
    void sequenceViewModel__formatsPlaceholdersForEmptyFeaturesAndAbsentConfidence() {
        // ARRANGE //
        AnnotatorSequence<String> sequence = AnnotatorSequence.builder(tokenization(TOKENS), TAG_PROVIDER)
                .position(1, 1)
                .features(List.of(Set.of(createFeature("CAP")), Set.of()))
                .build();

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                sequence,
                FeatureView.KEY,
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );

        // ASSERT //
        assertEquals("—", viewModel.tokenRows().getFirst().confidenceText());
        assertNotNull(viewModel.featureRows());
        assertEquals("CAP", viewModel.featureRows().getFirst().featuresText());
        assertEquals("—", viewModel.featureRows().get(1).featuresText());
    }

    @Test
    void sequenceViewModel__keepsSuggestionAfterEditingToSuggestedTag() {
        // ARRANGE //
        AnnotatorSequence<String> sequence = storedTagSequence(scoreMap("VB", 0.97, "NN", 0.02), "NN");

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                withCurrentTags(sequence, List.of("VB")),
                FeatureView.NONE,
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );

        // ASSERT //
        assertEquals(
                List.of(
                        new TaggingViewModel.TokenRow(
                                "1",
                                "jumps",
                                "VB",
                                "0.9700 (was 0.0200)",
                                false,
                                new TaggingViewModel.Suggestion("VB", "0.9700")
                        )
                ),
                viewModel.tokenRows()
        );
    }

    record ScorelessTagParameters(
            String name,
            AnnotatorSequence<String> sequence,
            double threshold,
            TaggingViewModel.TokenRow expectedRow
    ) {}

    static Stream<ScorelessTagParameters> sequenceViewModel__scorelessTag() {
        AnnotatorSequence<String> storedDeterminer = storedTagSequence(scoreMap("DT", 0.9, "NN", 0.1), "DT");
        AnnotatorSequence<String> withoutModel = AnnotatorSequence.builder(tokenization(List.of("jumps")), TAG_PROVIDER)
                .position(1, 1)
                .build();
        return Stream.of(
                new ScorelessTagParameters(
                        "changed_to_a_tag_without_a_score",
                        withCurrentTags(storedDeterminer, List.of("VB")),
                        0.80,
                        new TaggingViewModel.TokenRow("1", "jumps", "VB", "— (was 0.9000)", true, null)
                ),
                new ScorelessTagParameters(
                        "threshold_of_zero_highlights_nothing",
                        storedTagSequence(scoreMap("DT", 0.9, "NN", 0.1), "VB"),
                        0.0,
                        new TaggingViewModel.TokenRow(
                                "1",
                                "jumps",
                                "VB",
                                "—",
                                false,
                                new TaggingViewModel.Suggestion("DT", "0.9000")
                        )
                ),
                new ScorelessTagParameters(
                        "without_a_model",
                        withoutModel,
                        0.80,
                        new TaggingViewModel.TokenRow("1", "jumps", "NN", "—", false, null)
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void sequenceViewModel__scorelessTag(ScorelessTagParameters parameters) {
        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                parameters.sequence(),
                FeatureView.NONE,
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                parameters.threshold(),
                null,
                null
        );

        // ASSERT //
        assertEquals(List.of(parameters.expectedRow()), viewModel.tokenRows());
    }

    @Test
    void sequenceViewModel__showsChosenTagConfidenceWithOriginalOnlyAfterEdit() {
        // ARRANGE //
        // Initial tags are the top-scoring tags: token 1 = DT (0.9), token 2 = NN (0.5). Editing
        // token 1 to NN diverges from its initial tag; token 2 keeps its initial tag.
        AnnotatorSequence<String> sequence = taggedSequence(null, null);

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                withCurrentTags(sequence, List.of("NN", "NN")),
                FeatureView.NONE,
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );

        // ASSERT //
        // The edited token shows its chosen tag's confidence and the original; the unedited one does not.
        assertEquals("0.1000 (was 0.9000)", viewModel.tokenRows().get(0).confidenceText());
        assertEquals("0.5000", viewModel.tokenRows().get(1).confidenceText());
    }

    record SuggestionParameters(
            String name,
            Map<String, Double> scores,
            String storedTag,
            String expectedConfidenceText,
            TaggingViewModel.@Nullable Suggestion expectedSuggestion,
            boolean expectedLowConfidence
    ) {}

    static Stream<SuggestionParameters> sequenceViewModel__suggestion() {
        return Stream.of(
                new SuggestionParameters(
                        "model_disagrees",
                        scoreMap("VB", 0.97, "NN", 0.02),
                        "NN",
                        "0.0200",
                        new TaggingViewModel.Suggestion("VB", "0.9700"),
                        true
                ),
                new SuggestionParameters(
                        "unknown_stored_tag",
                        scoreMap("DT", 0.9, "NN", 0.1),
                        "VB",
                        "—",
                        new TaggingViewModel.Suggestion("DT", "0.9000"),
                        true
                ),
                new SuggestionParameters(
                        "tie_with_the_top_score",
                        scoreMap("NN", 0.5, "VB", 0.5),
                        "VB",
                        "0.5000",
                        null,
                        true
                ),
                new SuggestionParameters("no_disagreement", scoreMap("DT", 0.9, "NN", 0.1), "DT", "0.9000", null, false)
        );
    }

    @MethodSource
    @ParameterizedTest
    void sequenceViewModel__suggestion(SuggestionParameters parameters) {
        // ARRANGE //
        AnnotatorSequence<String> sequence = storedTagSequence(parameters.scores(), parameters.storedTag());

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                sequence,
                FeatureView.NONE,
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );

        // ASSERT //
        TaggingViewModel.TokenRow row = viewModel.tokenRows().getFirst();
        assertEquals(parameters.expectedConfidenceText(), row.confidenceText());
        assertEquals(parameters.expectedSuggestion(), row.suggestion());
        assertEquals(parameters.expectedLowConfidence(), row.lowConfidence());
    }

    static Stream<TotalLikelihoodParameters> sequenceViewModel__totalLikelihoodText() {
        return Stream.of(
                new TotalLikelihoodParameters(
                        "shows_original_after_divergent_edit",
                        List.of("NN", "NN"),
                        0.6210,
                        0.8804,
                        "0.6210 (was 0.8804)"
                ),
                new TotalLikelihoodParameters(
                        "omits_original_when_tags_unchanged",
                        List.of("DT", "NN"),
                        0.8804,
                        0.8804,
                        "0.8804"
                ),
                new TotalLikelihoodParameters("absent_without_scorer", List.of("DT", "NN"), null, null, null)
        );
    }

    @MethodSource
    @ParameterizedTest
    void sequenceViewModel__totalLikelihoodText(TotalLikelihoodParameters parameters) {
        // ARRANGE //
        AnnotatorSequence<String> sequence = taggedSequence(null, null);

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                withCurrentTags(sequence, parameters.currentTags()),
                FeatureView.NONE,
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                parameters.currentTotal(),
                parameters.originalTotal()
        );

        // ASSERT //
        assertEquals(parameters.expectedText(), viewModel.totalLikelihoodText());
    }

    private static AnnotatorSequence<String> storedTagSequence(Map<String, Double> scores, String storedTag) {
        TaggedSequence<String> tagged = new TaggedSequence<>(List.of("jumps"), List.of(Set.of()), List.of(scores));
        return AnnotatorSequence.builder(tagging(tagged), TAG_PROVIDER)
                .position(1, 1)
                .initialTags(List.of(storedTag))
                .build();
    }

    private static AnnotatorSequence<String> taggedSequence(
            @Nullable List<Set<Feature>> key,
            @Nullable List<Set<Feature>> verbose
    ) {
        Map<String, Double> firstScores = scoreMap("DT", 0.9, "NN", 0.1);
        Map<String, Double> secondScores = scoreMap("NN", 0.5, "VB", 0.5);
        TaggedSequence<String> tagged = new TaggedSequence<>(
                TOKENS,
                List.of(Set.of(), Set.of()),
                List.of(firstScores, secondScores)
        );
        return AnnotatorSequence.builder(tagging(tagged), TAG_PROVIDER)
                .position(1, 1)
                .features(key)
                .verboseFeatures(verbose)
                .build();
    }

    private static TaggedTokenization<String> tagging(TaggedSequence<String> tagged) {
        List<String> tokens = tagged.stream().map(PositionedToken::token).toList();
        return TaggedTokenizations.of(tagged, tokenization(tokens), tags -> 0.0);
    }
}
