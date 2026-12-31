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

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.ONE_SEQUENCE_PROGRESS;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.scoreMap;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.sequenceWith;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tokenization;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.withCurrentTags;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.ACTION_KEY_LINE;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.BOTH_ALL_VIEW;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.BOTH_KEY_VIEW;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.BOTH_NONE_VIEW;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.FILTERED_TAG_KEY_LINE;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.KEY_ONLY_KEY_VIEW;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.KEY_ONLY_NONE_VIEW;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.TAG_KEY_LINE;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.TEXT_KEY_LINE;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.VERBOSE_ONLY_ALL_VIEW;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.VERBOSE_ONLY_NONE_VIEW;
import static org.coordinatekit.crf.annotator.terminal.TaggingViewModels.sequenceViewModel;
import static org.coordinatekit.crf.annotator.terminal.TaggingViewModels.tagScreen;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class TaggingViewModelsTest {
    record FeatureRowsParameters(String name, FeatureView effectiveView, List<String> expectedFeaturesText) {}

    record TotalLikelihoodParameters(
            String name,
            List<String> currentTags,
            @Nullable Double currentTotal,
            @Nullable Double originalTotal,
            @Nullable String expectedText
    ) {}

    private static final List<String> TOKENS = List.of("The", "fox");

    record HeaderAndSurfaceLineParameters(
            String name,
            List<Segment> segments,
            SessionProgress progress,
            String expectedHeaderLine,
            String expectedSurfaceLine
    ) {}

    static Stream<HeaderAndSurfaceLineParameters> headerAndSurfaceLines() {
        SessionProgress progress = SessionProgress.builder().accepted(43).left(14).position(1, 60).skipped(3).build();
        String header = "Sequence 1 of 60 (43 accepted, 3 skipped, 14 left)";
        List<Segment> dollars = List.of(token("$"), token("5"));
        return Stream.of(
                new HeaderAndSurfaceLineParameters("keeps_the_spacing", dollars, progress, header, "$5"),
                new HeaderAndSurfaceLineParameters(
                        "groups_every_number",
                        dollars,
                        SessionProgress.builder()
                                .accepted(1_234)
                                .left(5_678)
                                .position(6_000, 10_000)
                                .skipped(2_345)
                                .build(),
                        "Sequence 6,000 of 10,000 (1,234 accepted, 2,345 skipped, 5,678 left)",
                        "$5"
                ),
                new HeaderAndSurfaceLineParameters(
                        "shows_zero_counts",
                        dollars,
                        SessionProgress.builder().accepted(0).left(1).position(812, 5_000).skipped(0).build(),
                        "Sequence 812 of 5,000 (0 accepted, 0 skipped, 1 left)",
                        "$5"
                ),
                new HeaderAndSurfaceLineParameters(
                        "line_feed",
                        List.of(token("a"), excluded("\n\n"), token("b")),
                        progress,
                        header,
                        "a  b"
                ),
                new HeaderAndSurfaceLineParameters(
                        "carriage_return_and_line_feed_are_one_space",
                        List.of(token("a"), excluded("\r\n"), token("b")),
                        progress,
                        header,
                        "a b"
                ),
                new HeaderAndSurfaceLineParameters(
                        "line_separator",
                        List.of(token("a"), excluded("\u2028"), token("b")),
                        progress,
                        header,
                        "a b"
                ),
                new HeaderAndSurfaceLineParameters(
                        "tab",
                        List.of(token("a"), excluded("\t"), token("b")),
                        progress,
                        header,
                        "a b"
                ),
                new HeaderAndSurfaceLineParameters(
                        "escape_character_inside_a_token",
                        List.of(token("a\u001b[31mb")),
                        progress,
                        header,
                        "a [31mb"
                ),
                new HeaderAndSurfaceLineParameters(
                        "c1_control_character_inside_a_token",
                        List.of(token("a\u009b31mb")),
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
        AnnotatorSequence<String> sequence = AnnotatorSequence
                .builder(new Tokenization(parameters.segments()), TAG_PROVIDER)
                .build();

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                sequence,
                parameters.progress(),
                FeatureView.NONE,
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );
        TagScreenViewModel tagViewModel = tagScreen(sequence, parameters.progress(), 0, TAG_PROVIDER, null).viewModel();

        // ASSERT //
        assertEquals(parameters.expectedHeaderLine(), viewModel.headerLine());
        assertEquals(parameters.expectedSurfaceLine(), viewModel.surfaceLine());
        assertEquals(parameters.expectedHeaderLine(), tagViewModel.headerLine());
        assertEquals(parameters.expectedSurfaceLine(), tagViewModel.surfaceLine());
    }

    record KeyLinesParameters(
            String name,
            FeatureAvailability availability,
            FeatureView effectiveView,
            List<String> expectedKeyLines
    ) {}

    static Stream<KeyLinesParameters> keyLines() {
        return Stream.of(
                new KeyLinesParameters(
                        "no_features",
                        FeatureAvailability.NONE,
                        FeatureView.NONE,
                        List.of(ACTION_KEY_LINE)
                ),
                new KeyLinesParameters(
                        "key_only",
                        FeatureAvailability.KEY_ONLY,
                        FeatureView.NONE,
                        List.of(ACTION_KEY_LINE, KEY_ONLY_NONE_VIEW)
                ),
                new KeyLinesParameters(
                        "key_only_in_key_view",
                        FeatureAvailability.KEY_ONLY,
                        FeatureView.KEY,
                        List.of(ACTION_KEY_LINE, KEY_ONLY_KEY_VIEW)
                ),
                new KeyLinesParameters(
                        "verbose_only",
                        FeatureAvailability.VERBOSE_ONLY,
                        FeatureView.NONE,
                        List.of(ACTION_KEY_LINE, VERBOSE_ONLY_NONE_VIEW)
                ),
                new KeyLinesParameters(
                        "verbose_only_in_all_view",
                        FeatureAvailability.VERBOSE_ONLY,
                        FeatureView.ALL,
                        List.of(ACTION_KEY_LINE, VERBOSE_ONLY_ALL_VIEW)
                ),
                new KeyLinesParameters(
                        "key_and_verbose",
                        FeatureAvailability.BOTH,
                        FeatureView.NONE,
                        List.of(ACTION_KEY_LINE, BOTH_NONE_VIEW)
                ),
                new KeyLinesParameters(
                        "key_and_verbose_in_key_view",
                        FeatureAvailability.BOTH,
                        FeatureView.KEY,
                        List.of(ACTION_KEY_LINE, BOTH_KEY_VIEW)
                ),
                new KeyLinesParameters(
                        "key_and_verbose_in_all_view",
                        FeatureAvailability.BOTH,
                        FeatureView.ALL,
                        List.of(ACTION_KEY_LINE, BOTH_ALL_VIEW)
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void keyLines(KeyLinesParameters parameters) {
        // ARRANGE //
        AnnotatorSequence<String> sequence = sequenceWith(parameters.availability());

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                sequence,
                ONE_SEQUENCE_PROGRESS,
                parameters.effectiveView(),
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );

        // ASSERT //
        assertEquals(parameters.expectedKeyLines(), viewModel.keyLines());
    }

    @Test
    void sequenceViewModel__buildsTokenRowsWithLowConfidenceFlag() {
        // ARRANGE //
        AnnotatorSequence<String> sequence = taggedSequence(null, null);

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                sequence,
                ONE_SEQUENCE_PROGRESS,
                FeatureView.NONE,
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );

        // ASSERT //
        assertEquals("Sequence 1 of 1 (0 accepted, 0 skipped, 1 left)", viewModel.headerLine());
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
                ONE_SEQUENCE_PROGRESS,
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
                .features(List.of(Set.of(createFeature("CAP")), Set.of()))
                .build();

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                sequence,
                ONE_SEQUENCE_PROGRESS,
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
                ONE_SEQUENCE_PROGRESS,
                FeatureView.NONE,
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );

        // ASSERT //
        assertEquals(
                List.of(new TaggingViewModel.TokenRow("1", "jumps", "VB", "0.9700 (was 0.0200)", false, "VB (0.9700)")),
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
                        new TaggingViewModel.TokenRow("1", "jumps", "VB", "—", false, "DT (0.9000)")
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
                ONE_SEQUENCE_PROGRESS,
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
                ONE_SEQUENCE_PROGRESS,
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
            @Nullable String expectedSuggestionText,
            boolean expectedLowConfidence
    ) {}

    static Stream<SuggestionParameters> sequenceViewModel__suggestion() {
        return Stream.of(
                new SuggestionParameters(
                        "model_disagrees",
                        scoreMap("VB", 0.97, "NN", 0.02),
                        "NN",
                        "0.0200",
                        "VB (0.9700)",
                        true
                ),
                new SuggestionParameters(
                        "unknown_stored_tag",
                        scoreMap("DT", 0.9, "NN", 0.1),
                        "VB",
                        "—",
                        "DT (0.9000)",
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
                ONE_SEQUENCE_PROGRESS,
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
        assertEquals(parameters.expectedSuggestionText(), row.suggestionText());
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
                ONE_SEQUENCE_PROGRESS,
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

    @Test
    void showsControlCharactersInTokensAsSpaces() {
        // ARRANGE //
        List<String> tokens = List.of("a\nb", "c\u001b[31md");
        AnnotatorSequence<String> sequence = AnnotatorSequence.builder(tokenization(tokens), TAG_PROVIDER)
                .features(tokens.stream().map(token -> Set.of(createFeature("WORD_" + token))).toList())
                .build();

        // ACT //
        TaggingViewModel viewModel = sequenceViewModel(
                sequence,
                ONE_SEQUENCE_PROGRESS,
                FeatureView.KEY,
                TAG_PROVIDER,
                new DefaultFeatureFormat(),
                0.80,
                null,
                null
        );
        List<String> tokenLines = Stream.of(0, 1)
                .map(
                        position -> tagScreen(sequence, ONE_SEQUENCE_PROGRESS, position, TAG_PROVIDER, null).viewModel()
                                .tokenLine()
                )
                .toList();

        // ASSERT //
        List<String> expectedTokens = List.of("a b", "c [31md");
        assertEquals(expectedTokens, viewModel.tokenRows().stream().map(TaggingViewModel.TokenRow::token).toList());
        assertNotNull(viewModel.featureRows());
        assertEquals(expectedTokens, viewModel.featureRows().stream().map(TaggingViewModel.FeatureRow::token).toList());
        assertEquals(
                List.of("WORD_a b", "WORD_c [31md"),
                viewModel.featureRows().stream().map(TaggingViewModel.FeatureRow::featuresText).toList()
        );
        assertEquals(List.of("Token 1 of 2: a b", "Token 2 of 2: c [31md"), tokenLines);
    }

    private static AnnotatorSequence<String> storedTagSequence(Map<String, Double> scores, String storedTag) {
        TaggedSequence<String> tagged = new TaggedSequence<>(List.of("jumps"), List.of(Set.of()), List.of(scores));
        return AnnotatorSequence.builder(tagging(tagged), TAG_PROVIDER).initialTags(List.of(storedTag)).build();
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
        return AnnotatorSequence.builder(tagging(tagged), TAG_PROVIDER).features(key).verboseFeatures(verbose).build();
    }

    private static TaggedTokenization<String> tagging(TaggedSequence<String> tagged) {
        List<String> tokens = tagged.stream().map(PositionedToken::token).toList();
        return TaggedTokenizations.of(tagged, tokenization(tokens), tags -> 0.0);
    }

    @Test
    void tagScreen__listsEveryTagInCanonicalOrder() {
        // ARRANGE //
        AnnotatorSequence<String> sequence = AnnotatorSequence
                .builder(tokenization(List.of("the", "fox")), TAG_PROVIDER)
                .build();

        // ACT //
        TagScreen<String> screen = tagScreen(sequence, ONE_SEQUENCE_PROGRESS, 0, TAG_PROVIDER, null);

        // ASSERT //
        TagScreenViewModel viewModel = screen.viewModel();
        assertEquals("Sequence 1 of 1 (0 accepted, 0 skipped, 1 left)", viewModel.headerLine());
        assertEquals("Token 1 of 2: the", viewModel.tokenLine());
        assertEquals(
                List.of(
                        new TagScreenViewModel.TagRow("1", "DT", "—"),
                        new TagScreenViewModel.TagRow("2", "NN", "—"),
                        new TagScreenViewModel.TagRow("3", "VB", "—")
                ),
                viewModel.tagRows()
        );
        assertEquals(Map.of(1, "DT", 2, "NN", 3, "VB"), screen.tagsByNumber());
    }

    @Test
    void tagScreen__listsScoredTagsByConfidenceBeforeUnscoredTags() {
        // ARRANGE //
        AnnotatorSequence<String> sequence = taggedSequence(null, null);

        // ACT //
        TagScreenViewModel viewModel = tagScreen(sequence, ONE_SEQUENCE_PROGRESS, 0, TAG_PROVIDER, null).viewModel();

        // ASSERT //
        assertEquals(
                List.of(
                        new TagScreenViewModel.TagRow("1", "DT", "0.9000"),
                        new TagScreenViewModel.TagRow("2", "NN", "0.1000"),
                        new TagScreenViewModel.TagRow("3", "VB", "—")
                ),
                viewModel.tagRows()
        );
    }

    record TagScreenSearchParameters(
            String name,
            @Nullable TagSearch<String> search,
            @Nullable String expectedNoticeLine,
            Map<Integer, String> expectedTagsByNumber,
            String expectedKeyLine
    ) {}

    static Stream<TagScreenSearchParameters> tagScreen__search() {
        Map<Integer, String> allTags = Map.of(1, "DT", 2, "NN", 3, "VB");
        return Stream.of(
                new TagScreenSearchParameters("without_a_search", null, null, allTags, TAG_KEY_LINE),
                new TagScreenSearchParameters(
                        "matches_keep_their_numbers",
                        new TagSearch<>("b", List.of("DT", "VB")),
                        "Tags matching \"b\"",
                        Map.of(1, "DT", 3, "VB"),
                        FILTERED_TAG_KEY_LINE
                ),
                new TagScreenSearchParameters(
                        "no_match_lists_every_tag",
                        new TagSearch<>("xyz", List.of()),
                        "No tags match \"xyz\"",
                        allTags,
                        TAG_KEY_LINE
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void tagScreen__search(TagScreenSearchParameters parameters) {
        // ARRANGE //
        AnnotatorSequence<String> sequence = AnnotatorSequence.builder(tokenization(TOKENS), TAG_PROVIDER).build();

        // ACT //
        TagScreen<String> screen = tagScreen(sequence, ONE_SEQUENCE_PROGRESS, 0, TAG_PROVIDER, parameters.search());

        // ASSERT //
        TagScreenViewModel viewModel = screen.viewModel();
        assertEquals(parameters.expectedNoticeLine(), viewModel.noticeLine());
        assertEquals(parameters.expectedTagsByNumber(), screen.tagsByNumber());
        assertEquals(
                parameters.expectedTagsByNumber().keySet().stream().sorted().map(String::valueOf).toList(),
                viewModel.tagRows().stream().map(TagScreenViewModel.TagRow::number).toList()
        );
        assertEquals(parameters.expectedKeyLine(), viewModel.keyLine());
    }

    @Test
    void tagScreen__showsCurrentTagRatherThanStartingTag() {
        // ARRANGE //
        AnnotatorSequence<String> sequence = withCurrentTags(taggedSequence(null, null), List.of("VB", "NN"));

        // ACT //
        TagScreenViewModel viewModel = tagScreen(sequence, ONE_SEQUENCE_PROGRESS, 0, TAG_PROVIDER, null).viewModel();

        // ASSERT //
        assertEquals("DT", sequence.tokens().getFirst().initialTag());
        assertEquals("Current tag: VB", viewModel.currentTagLine());
    }

    record TextScreenViewModelParameters(String name, @Nullable String reason, @Nullable String expectedNoticeLine) {}

    static Stream<TextScreenViewModelParameters> textScreenViewModel() {
        return Stream.of(
                new TextScreenViewModelParameters("without_a_reason", null, null),
                new TextScreenViewModelParameters(
                        "with_a_reason",
                        "The tokenizer found no tokens.",
                        "Not applied: The tokenizer found no tokens."
                ),
                new TextScreenViewModelParameters(
                        "control_characters_in_the_reason",
                        "bad\r\ntext\u001b[31m",
                        "Not applied: bad text [31m"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void textScreenViewModel(TextScreenViewModelParameters parameters) {
        // ARRANGE //
        AnnotatorSequence<String> sequence = AnnotatorSequence
                .builder(new Tokenization(List.of(token("a"), excluded("\n"), token("b"))), TAG_PROVIDER)
                .build();

        // ACT //
        TextScreenViewModel viewModel = TaggingViewModels
                .textScreenViewModel(sequence, ONE_SEQUENCE_PROGRESS, parameters.reason());

        // ASSERT //
        assertEquals(
                new TextScreenViewModel(
                        "Sequence 1 of 1 (0 accepted, 0 skipped, 1 left)",
                        "a b",
                        "Edit the text",
                        parameters.expectedNoticeLine(),
                        TEXT_KEY_LINE
                ),
                viewModel
        );
    }
}
