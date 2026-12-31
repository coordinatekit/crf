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
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.ONE_SEQUENCE_PROGRESS;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.initialTagsOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.presentToDecision;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.quietTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.scoreMap;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tokenization;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.withRejectedEdit;
import static org.coordinatekit.crf.annotator.TaggingAction.accept;
import static org.coordinatekit.crf.annotator.TaggingAction.changeTag;
import static org.coordinatekit.crf.annotator.TaggingAction.editText;
import static org.coordinatekit.crf.annotator.TaggingAction.exit;
import static org.coordinatekit.crf.annotator.TaggingAction.undo;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.ACTION_KEY_LINE;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.BOTH_ALL_VIEW;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.BOTH_KEY_VIEW;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.BOTH_NONE_VIEW;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.FILTERED_TAG_KEY_LINE;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.KEY_ONLY_KEY_VIEW;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.TAG_KEY_LINE;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.TEXT_KEY_LINE;
import static org.coordinatekit.crf.annotator.terminal.KeyLines.VERBOSE_ONLY_ALL_VIEW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.coordinatekit.crf.annotator.AnnotatorSequence;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.Answer;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.Choice;
import org.coordinatekit.crf.annotator.SessionProgress;
import org.coordinatekit.crf.annotator.TaggingAction;
import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.io.EmptyTagSetException;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.coordinatekit.crf.core.tag.TaggedSequence;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.coordinatekit.crf.core.tag.TaggedTokenizations;
import org.jline.terminal.Attributes;
import org.jline.terminal.Size;
import org.jline.terminal.Terminal;
import org.jline.terminal.impl.DumbTerminal;
import org.jline.utils.AttributedString;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;

class TerminalTaggingInterfaceTest {
    record ActionParameters(
            String name,
            Supplier<AnnotatorSequence<PartOfSpeech>> sequenceSupplier,
            String input,
            Choice expectedChoice,
            Function<AnnotatorSequence<PartOfSpeech>, List<PartOfSpeech>> expectedTags
    ) {}

    record BuilderExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    record FeaturesViewContentParameters(
            String name,
            Supplier<AnnotatorSequence<PartOfSpeech>> sequenceSupplier,
            String input,
            List<String> expectedRowPatterns,
            List<String> forbiddenSubstrings
    ) {}

    record FeaturesViewHeadingParameters(
            String name,
            Supplier<AnnotatorSequence<PartOfSpeech>> sequenceSupplier,
            String input,
            long expectedHeadingCount
    ) {}

    record InteractionResult<R> (R result, String output) {}

    enum PartOfSpeech {
        Adjective, Adverb, Determiner, Noun, Preposition, Verb
    }

    static final class PartOfSpeechTagProvider implements TagProvider<PartOfSpeech> {
        @Override
        public PartOfSpeech decode(@Nullable String tag) {
            return tag == null ? PartOfSpeech.Noun : PartOfSpeech.valueOf(tag);
        }

        @Override
        public String encode(PartOfSpeech rawTag) {
            return rawTag.name();
        }

        @Override
        public PartOfSpeech startingTag() {
            return PartOfSpeech.Noun;
        }

        @Override
        public SortedSet<PartOfSpeech> tags() {
            SortedSet<PartOfSpeech> sorted = new TreeSet<>();
            Collections.addAll(sorted, PartOfSpeech.values());
            return Collections.unmodifiableSortedSet(sorted);
        }
    }

    record ThresholdParameters(String name, double threshold) {}

    private static final String BOLD_YELLOW = AnnotatorTestSupport.boldYellowEscape();
    private static final String FEATURES_HEADING = "Features";
    // Start of the first key line; used to locate where the key lines begin in the output.
    private static final String KEY_LINES_PREFIX = "A accept";
    private static final List<Double> WITH_MODEL_CONFIDENCES = List
            .of(0.99, 0.55, 0.92, 0.97, 0.95, 0.88, 0.99, 0.62, 0.95, 0.91);

    static Stream<ActionParameters> action() {
        return Stream.of(
                new ActionParameters(
                        "accept",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "A\n",
                        Choice.ACCEPT,
                        AnnotatorTestSupport::initialTagsOf
                ),
                new ActionParameters(
                        "skip",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "S\n",
                        Choice.SKIP,
                        sequence -> List.of()
                ),
                new ActionParameters(
                        "exit",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "X\n",
                        Choice.EXIT,
                        sequence -> List.of()
                ),
                new ActionParameters(
                        "eof",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "",
                        Choice.EXIT,
                        sequence -> List.of()
                ),
                new ActionParameters(
                        "cancel_tag_screen_then_accept",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\n\003A\n",
                        Choice.ACCEPT,
                        AnnotatorTestSupport::initialTagsOf
                ),
                new ActionParameters(
                        "choose_tag_then_accept",
                        TerminalTaggingInterfaceTest::withModelAnnotatorSequence,
                        "2\n2\nA\n",
                        Choice.ACCEPT,
                        TerminalTaggingInterfaceTest::initialTagsWithSecondTokenSwapped
                ),
                new ActionParameters(
                        "undo_reverts_last_edit",
                        TerminalTaggingInterfaceTest::withModelAnnotatorSequence,
                        "2\n2\nU\nA\n",
                        Choice.ACCEPT,
                        AnnotatorTestSupport::initialTagsOf
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void action(ActionParameters parameters) throws Exception {
        // ARRANGE //
        var sequence = parameters.sequenceSupplier().get();

        // ACT //
        var interaction = run(parameters.input(), sequence);

        // ASSERT //
        assertEquals(parameters.expectedChoice(), interaction.result().choice());
        assertEquals(parameters.expectedTags().apply(sequence), interaction.result().tags());
    }

    private static void assertRowsInOrder(List<String> lines, List<String> patterns) {
        int searchFrom = 0;
        for (String rowPattern : patterns) {
            int matchIndex = -1;
            for (int index = searchFrom; index < lines.size(); index++) {
                if (lines.get(index).matches(rowPattern)) {
                    matchIndex = index;
                    break;
                }
            }
            assertTrue(
                    matchIndex >= 0,
                    "expected the final features section to have a row matching (in order): " + rowPattern
            );
            searchFrom = matchIndex + 1;
        }
    }

    // Builders are intentionally write-only: each case asserts the setter throws before build() is
    // reached.
    @SuppressWarnings("WriteOnlyObject")
    static Stream<BuilderExceptionParameters> builder__exception() {
        return Stream.of(
                new BuilderExceptionParameters(
                        "negativeThreshold",
                        () -> TerminalTaggingInterface.builder().threshold(-0.1),
                        IllegalArgumentException.class,
                        "threshold must be in [0.0, 1.0], got: -0.1"
                ),
                new BuilderExceptionParameters(
                        "thresholdAboveOne",
                        () -> TerminalTaggingInterface.builder().threshold(1.1),
                        IllegalArgumentException.class,
                        "threshold must be in [0.0, 1.0], got: 1.1"
                ),
                new BuilderExceptionParameters(
                        "thresholdNaN",
                        () -> TerminalTaggingInterface.builder().threshold(Double.NaN),
                        IllegalArgumentException.class,
                        "threshold must be in [0.0, 1.0], got: NaN"
                ),
                new BuilderExceptionParameters(
                        "maxTokenDisplayWidthZero",
                        () -> TerminalTaggingInterface.builder().maxTokenDisplayWidth(0),
                        IllegalArgumentException.class,
                        "maxTokenDisplayWidth must be positive, got: 0"
                ),
                new BuilderExceptionParameters(
                        "maxTokenDisplayWidthNegative",
                        () -> TerminalTaggingInterface.builder().maxTokenDisplayWidth(-5),
                        IllegalArgumentException.class,
                        "maxTokenDisplayWidth must be positive, got: -5"
                ),
                new BuilderExceptionParameters(
                        "buildWithoutTagProvider",
                        () -> TerminalTaggingInterface.builder().build(),
                        IllegalStateException.class,
                        "tagProvider must be set"
                ),
                new BuilderExceptionParameters(
                        "buildWithoutTerminal",
                        () -> TerminalTaggingInterface.<PartOfSpeech>builder()
                                .tagProvider(new PartOfSpeechTagProvider())
                                .build(),
                        IllegalStateException.class,
                        "terminal must be set"
                ),
                new BuilderExceptionParameters("buildWithEmptyTags", () -> {
                    try (Terminal terminal = quietTerminal()) {
                        TerminalTaggingInterface.<PartOfSpeech>builder()
                                .tagProvider(emptyTagProvider())
                                .terminal(terminal)
                                .build();
                    }
                },
                        EmptyTagSetException.class,
                        String.format(
                                "The tag provider must contain at least one tag. This can be accomplished by ensuring"
                                        + " `tags()` returns a value on `%s`.",
                                emptyTagProvider().getClass().getName()
                        )
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void builder__exception(BuilderExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    private static TagProvider<PartOfSpeech> emptyTagProvider() {
        return new TagProvider<>() {
            @Override
            public PartOfSpeech decode(@Nullable String tag) {
                return PartOfSpeech.Noun;
            }

            @Override
            public String encode(PartOfSpeech rawTag) {
                return rawTag.name();
            }

            @Override
            public PartOfSpeech startingTag() {
                return PartOfSpeech.Noun;
            }

            @Override
            public SortedSet<PartOfSpeech> tags() {
                return Collections.emptySortedSet();
            }
        };
    }

    /**
     * The verbose set for "fox" repeats the key feature {@code ANIMAL} so the all-features view
     * exercises key/verbose union deduplication.
     */
    private static AnnotatorSequence<PartOfSpeech> featureAnnotatorSequence(
            boolean includeKey,
            boolean includeVerbose
    ) {
        List<String> tokens = List.of("The", "fox", ".");
        List<Set<Feature>> embeddedFeatures = List.of(Set.of(), Set.of(), Set.of());
        Map<PartOfSpeech, Double> firstScores = scoreMap(PartOfSpeech.Determiner, 0.9, PartOfSpeech.Adjective, 0.1);
        Map<PartOfSpeech, Double> secondScores = scoreMap(PartOfSpeech.Noun, 0.95, PartOfSpeech.Verb, 0.05);
        Map<PartOfSpeech, Double> thirdScores = scoreMap(PartOfSpeech.Noun, 0.6, PartOfSpeech.Adverb, 0.4);
        var tagged = new TaggedSequence<>(tokens, embeddedFeatures, List.of(firstScores, secondScores, thirdScores));
        List<Set<Feature>> features = includeKey ? List
                .of(Set.of(createFeature("CAP")), Set.of(createFeature("LOWER"), createFeature("ANIMAL")), Set.of())
                : null;
        List<Set<Feature>> verboseFeatures = includeVerbose ? List.of(
                Set.of(createFeature("WINDOW_NEXT_fox")),
                Set.of(createFeature("ANIMAL")),
                Set.of(createFeature("PUNCT"))
        ) : null;
        return AnnotatorSequence.builder(tagging(tagged), new PartOfSpeechTagProvider())
                .features(features)
                .verboseFeatures(verboseFeatures)
                .build();
    }

    private static long featuresHeadingCount(String output) {
        return output.lines().filter(line -> line.trim().endsWith(FEATURES_HEADING)).count();
    }

    /** Returns the last rendered features section, i.e. the final visible view. */
    private static String featuresRegion(String output) {
        int headingIndex = output.lastIndexOf(FEATURES_HEADING);
        if (headingIndex < 0) {
            throw new AssertionError("features heading not found in output");
        }
        int end = output.indexOf(KEY_LINES_PREFIX, headingIndex);
        if (end < 0) {
            throw new AssertionError("key lines not found after features heading");
        }
        return output.substring(headingIndex, end);
    }

    static Stream<FeaturesViewContentParameters> featuresView__content() {
        return Stream.of(
                new FeaturesViewContentParameters(
                        "key_view_shows_sorted_features",
                        () -> featureAnnotatorSequence(true, true),
                        "F\nA\n",
                        List.of("1\\s+The\\s+CAP", "2\\s+fox\\s+ANIMAL, LOWER", "3\\s+\\.\\s+—"),
                        List.of("WINDOW_NEXT_fox", "PUNCT")
                ),
                new FeaturesViewContentParameters(
                        "all_view_shows_key_and_verbose_union",
                        () -> featureAnnotatorSequence(true, true),
                        "FA\nA\n",
                        List.of("1\\s+The\\s+CAP, WINDOW_NEXT_fox", "2\\s+fox\\s+ANIMAL, LOWER", "3\\s+\\.\\s+PUNCT"),
                        List.of()
                ),
                new FeaturesViewContentParameters(
                        "empty_feature_set_shows_placeholder",
                        () -> featureAnnotatorSequence(true, false),
                        "F\nA\n",
                        List.of("3\\s+\\.\\s+—"),
                        List.of()
                ),
                new FeaturesViewContentParameters(
                        "F_switches_from_all_view_to_key_view",
                        () -> featureAnnotatorSequence(true, true),
                        "FA\nF\nA\n",
                        List.of("1\\s+The\\s+CAP", "2\\s+fox\\s+ANIMAL, LOWER"),
                        List.of("WINDOW_NEXT_fox", "PUNCT")
                ),
                new FeaturesViewContentParameters(
                        "FA_switches_from_key_view_to_all_view",
                        () -> featureAnnotatorSequence(true, true),
                        "F\nFA\nA\n",
                        List.of("1\\s+The\\s+CAP, WINDOW_NEXT_fox", "3\\s+\\.\\s+PUNCT"),
                        List.of()
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void featuresView__content(FeaturesViewContentParameters parameters) throws Exception {
        // ARRANGE //
        var sequence = parameters.sequenceSupplier().get();

        // ACT //
        var interaction = run(parameters.input(), sequence);

        // ASSERT //
        assertEquals(Choice.ACCEPT, interaction.result().choice());
        String region = featuresRegion(interaction.output());
        assertRowsInOrder(region.lines().map(String::trim).toList(), parameters.expectedRowPatterns());
        for (String forbidden : parameters.forbiddenSubstrings()) {
            assertFalse(region.contains(forbidden), "expected the final features section not to contain: " + forbidden);
        }
    }

    static Stream<FeaturesViewHeadingParameters> featuresView__headingCount() {
        return Stream.of(
                new FeaturesViewHeadingParameters(
                        "F_ignored_without_features",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "F\nA\n",
                        0
                ),
                new FeaturesViewHeadingParameters(
                        "FA_ignored_with_key_features_only",
                        () -> featureAnnotatorSequence(true, false),
                        "FA\nA\n",
                        0
                ),
                new FeaturesViewHeadingParameters(
                        "F_ignored_with_verbose_features_only",
                        () -> featureAnnotatorSequence(false, true),
                        "F\nA\n",
                        0
                ),
                new FeaturesViewHeadingParameters(
                        "FA_shows_section_with_verbose_features_only",
                        () -> featureAnnotatorSequence(false, true),
                        "FA\nA\n",
                        1
                ),
                new FeaturesViewHeadingParameters(
                        "second_F_hides_section",
                        () -> featureAnnotatorSequence(true, false),
                        "F\nF\nA\n",
                        1
                ),
                new FeaturesViewHeadingParameters(
                        "second_FA_hides_section",
                        () -> featureAnnotatorSequence(true, true),
                        "FA\nFA\nA\n",
                        1
                ),
                new FeaturesViewHeadingParameters(
                        "view_persists_across_tag_screen_round_trip",
                        () -> featureAnnotatorSequence(true, false),
                        "F\n1\n\003A\n",
                        2
                ),
                new FeaturesViewHeadingParameters(
                        "lowercase_fa_recognized",
                        () -> featureAnnotatorSequence(true, true),
                        "fa\nA\n",
                        1
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void featuresView__headingCount(FeaturesViewHeadingParameters parameters) throws Exception {
        // ARRANGE //
        var sequence = parameters.sequenceSupplier().get();

        // ACT //
        var interaction = run(parameters.input(), sequence);

        // ASSERT //
        assertEquals(Choice.ACCEPT, interaction.result().choice());
        assertEquals(parameters.expectedHeadingCount(), featuresHeadingCount(interaction.output()));
    }

    // Distinct from the featuresView__headingCount cases: runSequences uses one interface across
    // multiple present() calls, so this verifies feature-view state persists between sequences.
    @Test
    void featureViewPersistsAcrossSequences() throws Exception {
        // ARRANGE //
        var sequences = List.of(featureAnnotatorSequence(true, false), featureAnnotatorSequence(true, false));

        // ACT //
        var interaction = runSequences("F\nA\nA\n", sequences);

        // ASSERT //
        assertEquals(Choice.ACCEPT, interaction.result().choice());
        assertEquals(2, featuresHeadingCount(interaction.output()));
    }

    // When a stored ALL view meets a key-only sequence, the view clamps to KEY on screen, so a single
    // F must hide it. Toggling off the clamped effective view (not the raw stored view) makes the
    // first F a real hide rather than a dead ALL -> KEY step.
    @Test
    void featureViewToggleHonorsClampAcrossSequences() throws Exception {
        // ARRANGE //
        var sequences = List.of(featureAnnotatorSequence(true, true), featureAnnotatorSequence(true, false));

        // ACT //
        var interaction = runSequences("FA\nA\nF\nA\n", sequences);

        // ASSERT //
        assertEquals(Choice.ACCEPT, interaction.result().choice());
        assertEquals(2, featuresHeadingCount(interaction.output()));
    }

    private static List<PartOfSpeech> initialTagsWithSecondTokenSwapped(AnnotatorSequence<PartOfSpeech> sequence) {
        List<PartOfSpeech> tags = new ArrayList<>(initialTagsOf(sequence));
        List<PartOfSpeech> canonicalTags = List.copyOf(sequence.tokens().get(1).alternativeTagScores().keySet());
        tags.set(1, canonicalTags.get(1));
        return tags;
    }

    record KeyLineParameters(
            String name,
            Supplier<AnnotatorSequence<PartOfSpeech>> sequenceSupplier,
            String input,
            String expectedKeyLine
    ) {}

    static Stream<KeyLineParameters> keyLineFollowsFeatureView() {
        return Stream.of(
                new KeyLineParameters(
                        "F_with_key_and_verbose_features",
                        () -> featureAnnotatorSequence(true, true),
                        "F\nA\n",
                        BOTH_KEY_VIEW
                ),
                new KeyLineParameters(
                        "FA_with_key_and_verbose_features",
                        () -> featureAnnotatorSequence(true, true),
                        "FA\nA\n",
                        BOTH_ALL_VIEW
                ),
                new KeyLineParameters(
                        "F_with_key_features_only",
                        () -> featureAnnotatorSequence(true, false),
                        "F\nA\n",
                        KEY_ONLY_KEY_VIEW
                ),
                new KeyLineParameters(
                        "FA_with_verbose_features_only",
                        () -> featureAnnotatorSequence(false, true),
                        "FA\nA\n",
                        VERBOSE_ONLY_ALL_VIEW
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void keyLineFollowsFeatureView(KeyLineParameters parameters) throws Exception {
        // ARRANGE //
        var sequence = parameters.sequenceSupplier().get();

        // ACT //
        var interaction = run(parameters.input(), sequence);

        // ASSERT //
        assertEquals(Choice.ACCEPT, interaction.result().choice());
        boolean keyLineFound = interaction.output()
                .lines()
                .anyMatch(line -> line.trim().equals(parameters.expectedKeyLine()));
        assertTrue(keyLineFound, "expected key line: " + parameters.expectedKeyLine());
    }

    private static AnnotatorSequence<PartOfSpeech> noModelAnnotatorSequence() {
        List<String> tokens = List.of("The", "quick", "brown", "fox", "jumps", "over", "the", "lazy", "dog", ".");
        return AnnotatorSequence.builder(tokenization(tokens), new PartOfSpeechTagProvider()).build();
    }

    @Test
    void noModelTagScreenListsEveryTagAtItsRowIndex() throws Exception {
        // ARRANGE //
        var sequence = noModelAnnotatorSequence();
        List<PartOfSpeech> tags = List.copyOf(new PartOfSpeechTagProvider().tags());

        // ACT //
        var interaction = run("1\n\003A\n", sequence);

        // ASSERT //
        String tagRegion = tagScreenRegion(interaction.output());
        for (int index = 0; index < tags.size(); index++) {
            int rowNumber = index + 1;
            PartOfSpeech tag = tags.get(index);
            String rowPattern = rowNumber + "\\s+" + tag.name() + "(\\s.*)?";
            boolean found = tagRegion.lines().map(String::trim).anyMatch(line -> line.matches(rowPattern));
            assertTrue(found, "expected tag-screen row " + rowNumber + " to list tag " + tag);
        }
    }

    record PresentNoticeShowsTypedTextParameters(String name, String text) {}

    static Stream<PresentNoticeShowsTypedTextParameters> present__noticeShowsTypedText() {
        return Stream.of(
                new PresentNoticeShowsTypedTextParameters("backslash", "a\\b"),
                new PresentNoticeShowsTypedTextParameters("trailing_backslash", "ab\\"),
                new PresentNoticeShowsTypedTextParameters("event_designator", "ab!#")
        );
    }

    @MethodSource
    @ParameterizedTest
    void present__noticeShowsTypedText(PresentNoticeShowsTypedTextParameters parameters) throws Exception {
        // ARRANGE //
        var sequence = simpleAnnotatorSequence();

        // ACT //
        var interaction = run("2\n" + parameters.text() + "\n\003A\n", sequence);

        // ASSERT //
        String output = AttributedString.stripAnsi(interaction.output());
        assertTrue(
                output.contains("No tags match \"" + parameters.text() + "\""),
                "expected the notice line to show the text as typed"
        );
        assertEquals(Choice.ACCEPT, interaction.result().choice());
    }

    @Test
    void present__promptsBelowTheKeysOnBothScreens() throws Exception {
        // ARRANGE //
        var sequence = featureAnnotatorSequence(true, true);

        // ACT //
        var interaction = run("1\n\003A\n", sequence);

        // ASSERT //
        String output = AttributedString.stripAnsi(interaction.output()).replace("\r", "");
        assertTrue(
                output.contains(BOTH_NONE_VIEW + "\n> "),
                "expected the prompt directly below the sequence screen's keys"
        );
        assertTrue(output.contains(TAG_KEY_LINE + "\n> "), "expected the prompt directly below the tag screen");
    }

    record PresentRejectedEditParameters(String name, String input, TaggingAction<PartOfSpeech> expectedAction) {}

    static Stream<PresentRejectedEditParameters> present__rejectedEdit() {
        return Stream.of(
                new PresentRejectedEditParameters("enter_returns_the_rejected_text", "\n", editText("Thee fox")),
                new PresentRejectedEditParameters("typed_text_is_added_to_it", "!\n", editText("Thee fox!")),
                new PresentRejectedEditParameters("cancel_reaches_the_sequence_screen", "\003A\n", accept()),
                new PresentRejectedEditParameters(
                        "editing_after_cancel_starts_from_the_surface",
                        "\003E\n\n",
                        editText("The fox")
                ),
                new PresentRejectedEditParameters("eof_exits", "", exit())
        );
    }

    @MethodSource
    @ParameterizedTest
    void present__rejectedEdit(PresentRejectedEditParameters parameters) throws Exception {
        // ARRANGE //
        var sequence = withRejectedEdit(simpleAnnotatorSequence(), "Thee fox", "The tokenizer found no tokens.");

        // ACT //
        var interaction = runOnTerminal(
                parameters.input(),
                builder -> {},
                ui -> ui.present(sequence, ONE_SEQUENCE_PROGRESS)
        );

        // ASSERT //
        assertEquals(parameters.expectedAction(), interaction.result());
        String output = AttributedString.stripAnsi(interaction.output()).replace("\r", "");
        String editor = "The fox\n\nEdit the text\nNot applied: The tokenizer found no tokens.\n\n" + TEXT_KEY_LINE
                + "\n> Thee fox";
        assertTrue(output.contains(editor), "expected the editor with the rejected text and its reason");
        assertEquals(
                output.indexOf("Not applied"),
                output.lastIndexOf("Not applied"),
                "expected the reason to be shown once"
        );
        int sequenceScreen = output.indexOf(ACTION_KEY_LINE);
        assertTrue(
                sequenceScreen < 0 || output.indexOf(editor) < sequenceScreen,
                "expected the editor before the sequence screen"
        );
    }

    record PresentReturnsParameters(
            String name,
            Supplier<AnnotatorSequence<PartOfSpeech>> sequenceSupplier,
            String input,
            TaggingAction<PartOfSpeech> expectedAction,
            long expectedHeadingCount
    ) {}

    static Stream<PresentReturnsParameters> present__returnsOneAction() {
        return Stream.of(
                new PresentReturnsParameters(
                        "tag_choice_returns_change",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\n2\n",
                        changeTag(1, PartOfSpeech.Verb),
                        0
                ),
                new PresentReturnsParameters(
                        "current_tag_choice_returns_change",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\n1\n",
                        changeTag(1, PartOfSpeech.Noun),
                        0
                ),
                new PresentReturnsParameters(
                        "full_name_returns_change_though_another_name_contains_it",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\nverb\n",
                        changeTag(1, PartOfSpeech.Verb),
                        0
                ),
                new PresentReturnsParameters(
                        "single_match_returns_change",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\nprep\n",
                        changeTag(1, PartOfSpeech.Preposition),
                        0
                ),
                new PresentReturnsParameters(
                        "listed_number_after_filtering_returns_change",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\ner\n4\n",
                        changeTag(1, PartOfSpeech.Adverb),
                        0
                ),
                new PresentReturnsParameters(
                        "hidden_number_does_not_return",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\ner\n1\n5\n",
                        changeTag(1, PartOfSpeech.Determiner),
                        0
                ),
                new PresentReturnsParameters(
                        "no_match_lists_every_tag",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\nxyz\n1\n",
                        changeTag(1, PartOfSpeech.Noun),
                        0
                ),
                new PresentReturnsParameters(
                        "enter_after_filtering_lists_every_tag",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\ner\n\n1\n",
                        changeTag(1, PartOfSpeech.Noun),
                        0
                ),
                new PresentReturnsParameters(
                        "search_after_filtering_covers_every_tag",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\ner\nnoun\n",
                        changeTag(1, PartOfSpeech.Noun),
                        0
                ),
                new PresentReturnsParameters(
                        "cancel_while_filtered_does_not_return",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\ner\n\003U\n",
                        undo(),
                        0
                ),
                new PresentReturnsParameters(
                        "c_searches_instead_of_cancelling",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\nC\n",
                        changeTag(1, PartOfSpeech.Adjective),
                        0
                ),
                new PresentReturnsParameters(
                        "undo_returns_with_nothing_to_undo",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "U\n",
                        undo(),
                        0
                ),
                new PresentReturnsParameters(
                        "feature_toggle_does_not_return",
                        () -> featureAnnotatorSequence(true, true),
                        "F\nFA\nA\n",
                        accept(),
                        2
                ),
                new PresentReturnsParameters(
                        "cancelled_edit_does_not_return",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\n\003U\n",
                        undo(),
                        0
                ),
                new PresentReturnsParameters(
                        "unrecognized_input_does_not_return",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "?\nA\n",
                        accept(),
                        0
                ),
                new PresentReturnsParameters(
                        "eof_in_tag_screen",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "2\n",
                        exit(),
                        0
                ),
                new PresentReturnsParameters(
                        "text_editor_opens_filled_in",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "E\n\n",
                        editText("The fox"),
                        0
                ),
                new PresentReturnsParameters(
                        "typed_text_is_added_at_the_end",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "e\n jumps\n",
                        editText("The fox jumps"),
                        0
                ),
                new PresentReturnsParameters(
                        "typed_text_keeps_event_designators_and_backslashes",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "E\n !! a\\b \\\n",
                        editText("The fox !! a\\b \\"),
                        0
                ),
                new PresentReturnsParameters(
                        "filled_in_text_keeps_edge_spaces",
                        () -> untaggedAnnotatorSequence("  The  fox  "),
                        "E\n\n",
                        editText("  The  fox  "),
                        0
                ),
                new PresentReturnsParameters(
                        "filled_in_text_keeps_event_designators_and_backslashes",
                        () -> untaggedAnnotatorSequence("a!! b\\c d\\"),
                        "E\n\n",
                        editText("a!! b\\c d\\"),
                        0
                ),
                new PresentReturnsParameters(
                        "filled_in_text_keeps_line_breaks_and_tabs",
                        () -> untaggedAnnotatorSequence("a\nb\tc"),
                        "E\n\n",
                        editText("a\nb\tc"),
                        0
                ),
                new PresentReturnsParameters(
                        "cancelled_text_edit_does_not_return",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "E\nabc\003U\n",
                        undo(),
                        0
                ),
                new PresentReturnsParameters(
                        "eof_in_text_screen",
                        TerminalTaggingInterfaceTest::simpleAnnotatorSequence,
                        "E\n",
                        exit(),
                        0
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void present__returnsOneAction(PresentReturnsParameters parameters) throws Exception {
        // ARRANGE //
        var sequence = parameters.sequenceSupplier().get();

        // ACT //
        var interaction = runOnTerminal(
                parameters.input(),
                builder -> {},
                ui -> ui.present(sequence, ONE_SEQUENCE_PROGRESS)
        );

        // ASSERT //
        assertEquals(parameters.expectedAction(), interaction.result());
        assertEquals(parameters.expectedHeadingCount(), featuresHeadingCount(interaction.output()));
    }

    @Test
    void present__showsModelSuggestionBesideStoredTag() throws Exception {
        // ARRANGE //
        var tagged = new TaggedSequence<>(
                List.of("The", "fox", "jumps"),
                List.of(Set.of(), Set.of(), Set.of()),
                List.of(
                        scoreMap(PartOfSpeech.Determiner, 0.99, PartOfSpeech.Noun, 0.01),
                        scoreMap(PartOfSpeech.Noun, 0.97, PartOfSpeech.Verb, 0.03),
                        scoreMap(PartOfSpeech.Verb, 0.97, PartOfSpeech.Noun, 0.02)
                )
        );
        var sequence = AnnotatorSequence.builder(tagging(tagged), new PartOfSpeechTagProvider())
                .initialTags(List.of(PartOfSpeech.Determiner, PartOfSpeech.Noun, PartOfSpeech.Noun))
                .build();

        // ACT //
        var interaction = run("3\n1\nA\n", sequence);

        // ASSERT //
        String firstScreen = sequenceScreenRegion(interaction.output());
        assertTrue(
                AttributedString.stripAnsi(firstScreen)
                        .lines()
                        .anyMatch(line -> line.matches("##\\s+Token\\s+Tag\\s+Confidence\\s+Suggestion\\s*")),
                "expected the Suggestion column header"
        );
        String firstRow = thirdTokenRow(firstScreen);
        assertTrue(firstRow.contains(BOLD_YELLOW), "expected the disagreeing row to be highlighted");
        assertTrue(
                AttributedString.stripAnsi(firstRow).matches(".*\\sVerb \\(0\\.9700\\)\\s*"),
                "expected the model suggestion"
        );

        // The last sequence header in the output belongs to the sequence screen redrawn after the edit.
        String editedRow = thirdTokenRow(
                interaction.output().substring(interaction.output().lastIndexOf("Sequence 1 of 1"))
        );
        assertFalse(editedRow.contains(BOLD_YELLOW), "expected the edited row not to be highlighted");
        assertTrue(editedRow.contains("0.9700 (was 0.0200)"), "expected the original confidence");
        assertTrue(
                AttributedString.stripAnsi(editedRow).matches(".*\\sVerb \\(0\\.9700\\)\\s*"),
                "expected the suggestion to remain"
        );

        assertEquals(Choice.ACCEPT, interaction.result().choice());
        assertEquals(
                List.of(PartOfSpeech.Determiner, PartOfSpeech.Noun, PartOfSpeech.Verb),
                interaction.result().tags()
        );
    }

    @Test
    void present__showsProgressAndSurfaceOnBothScreens() throws Exception {
        // ARRANGE //
        var sequence = AnnotatorSequence.builder(tagging(withModelTaggedSequence()), new PartOfSpeechTagProvider())
                .build();
        var progress = SessionProgress.builder().accepted(43).left(14).position(812, 5_000).skipped(3).build();
        String header = "Sequence 812 of 5,000 (43 accepted, 3 skipped, 14 left)";
        String lines = header + "\n" + sequence.surface() + "\n";

        // ACT //
        var interaction = runOnTerminal(
                "1\n\003A\n",
                builder -> builder.maxTokenDisplayWidth(30),
                ui -> presentToDecision(ui, sequence, progress, new PartOfSpeechTagProvider().tags())
        );

        // ASSERT //
        String sequenceRegion = AttributedString.stripAnsi(sequenceScreenRegion(interaction.output()));
        String tagRegion = AttributedString.stripAnsi(tagScreenRegion(interaction.output()));
        assertTrue(sequenceRegion.replace("\r", "").contains(lines), "expected both lines on the sequence screen");
        assertTrue(tagRegion.replace("\r", "").contains(lines), "expected both lines on the tag screen");
    }

    @Test
    void present__showsTextEditorWithoutANotice() throws Exception {
        // ARRANGE //
        var sequence = simpleAnnotatorSequence();

        // ACT //
        var interaction = runOnTerminal("E\n\n", builder -> {}, ui -> ui.present(sequence, ONE_SEQUENCE_PROGRESS));

        // ASSERT //
        String output = AttributedString.stripAnsi(interaction.output()).replace("\r", "");
        assertTrue(
                output.contains("The fox\n\nEdit the text\n\n" + TEXT_KEY_LINE + "\n> The fox"),
                "expected the editor below the keys, filled with the surface"
        );
    }

    record PresentTagScreenKeyLinesParameters(String name, String input, List<String> expectedKeyLines) {}

    static Stream<PresentTagScreenKeyLinesParameters> present__tagScreenKeyLines() {
        return Stream.of(
                new PresentTagScreenKeyLinesParameters(
                        "hidden_number_keeps_the_filter",
                        "2\ner\n1\n\003A\n",
                        List.of(TAG_KEY_LINE, FILTERED_TAG_KEY_LINE, FILTERED_TAG_KEY_LINE)
                ),
                new PresentTagScreenKeyLinesParameters(
                        "enter_removes_the_filter",
                        "2\ner\n\n\003A\n",
                        List.of(TAG_KEY_LINE, FILTERED_TAG_KEY_LINE, TAG_KEY_LINE)
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void present__tagScreenKeyLines(PresentTagScreenKeyLinesParameters parameters) throws Exception {
        // ARRANGE //
        var sequence = simpleAnnotatorSequence();

        // ACT //
        var interaction = run(parameters.input(), sequence);

        // ASSERT //
        List<String> keyLines = AttributedString.stripAnsi(interaction.output())
                .lines()
                .map(String::trim)
                .filter(line -> line.startsWith("# select tag"))
                .toList();
        assertEquals(parameters.expectedKeyLines(), keyLines);
    }

    @Test
    void present__totalLikelihoodTracksCurrentAndOriginal() throws Exception {
        // ARRANGE //
        // A scorer that depends on its argument, so the original and current totals diverge after an edit.
        ToDoubleFunction<List<PartOfSpeech>> probabilityFunction = tags -> 1.0
                / (1.0 + tags.stream().mapToInt(PartOfSpeech::ordinal).sum());
        var sequence = withModelScorerSequence(probabilityFunction);
        List<PartOfSpeech> initialTags = initialTagsOf(sequence);
        List<PartOfSpeech> editedTags = initialTagsWithSecondTokenSwapped(sequence);
        String original = String.format(Locale.US, "%.4f", probabilityFunction.applyAsDouble(initialTags));
        String current = String.format(Locale.US, "%.4f", probabilityFunction.applyAsDouble(editedTags));

        // ACT //
        var interaction = run("2\n2\nA\n", sequence);

        // ASSERT //
        // The leading value tracks the edited (current) tags while (was X) stays bound to the initial
        // tags, proving originalTotal binds to the initial tagging and currentTotal follows the current
        // tags.
        assertTrue(
                interaction.output().contains("Total likelihood: " + current + " (was " + original + ")"),
                "expected the post-edit total-likelihood line to track the current total and the original"
        );
    }

    private InteractionResult<Answer<PartOfSpeech>> run(String input, AnnotatorSequence<PartOfSpeech> sequence)
            throws Exception {
        return run(input, sequence, builder -> builder.maxTokenDisplayWidth(30));
    }

    private InteractionResult<Answer<PartOfSpeech>> run(
            String input,
            AnnotatorSequence<PartOfSpeech> sequence,
            Consumer<TerminalTaggingInterface.Builder<PartOfSpeech>> customize
    ) throws Exception {
        return runOnTerminal(
                input,
                customize,
                ui -> presentToDecision(ui, sequence, ONE_SEQUENCE_PROGRESS, new PartOfSpeechTagProvider().tags())
        );
    }

    /**
     * Builds an interface over a terminal scripted with {@code input}, applies {@code interaction} to
     * it, and returns its result alongside the terminal output.
     */
    private <R> InteractionResult<R> runOnTerminal(
            String input,
            Consumer<TerminalTaggingInterface.Builder<PartOfSpeech>> customize,
            Function<TerminalTaggingInterface<PartOfSpeech>, R> interaction
    ) throws Exception {
        ByteArrayInputStream in = new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Terminal terminal = new DumbTerminal("test", "ansi", in, out, StandardCharsets.UTF_8)) {
            // At the default size of zero by zero, JLine does not draw the prompt as a real terminal would.
            terminal.setSize(Size.of(120, 40));
            // A dumb terminal defines no interrupt character, so Ctrl-C has to be given one before JLine reads
            // it.
            Attributes attributes = terminal.getAttributes();
            attributes.setControlChar(Attributes.ControlChar.VINTR, 3);
            terminal.setAttributes(attributes);
            TerminalTaggingInterface.Builder<PartOfSpeech> builder = TerminalTaggingInterface.<PartOfSpeech>builder()
                    .tagProvider(new PartOfSpeechTagProvider())
                    .terminal(terminal);
            customize.accept(builder);
            R result = interaction.apply(builder.build());
            terminal.flush();
            return new InteractionResult<>(result, out.toString(StandardCharsets.UTF_8));
        }
    }

    /**
     * Presents every sequence against a single interface instance, so feature-view state carries from
     * one sequence to the next. Returns the last sequence's result alongside the combined output.
     */
    private InteractionResult<Answer<PartOfSpeech>> runSequences(
            String input,
            List<AnnotatorSequence<PartOfSpeech>> sequences
    ) throws Exception {
        return runOnTerminal(input, builder -> builder.maxTokenDisplayWidth(30), ui -> {
            Answer<PartOfSpeech> result = null;
            for (AnnotatorSequence<PartOfSpeech> sequence : sequences) {
                result = presentToDecision(ui, sequence, ONE_SEQUENCE_PROGRESS, new PartOfSpeechTagProvider().tags());
            }
            assertNotNull(result, "runSequences requires at least one sequence");
            return result;
        });
    }

    private static String sequenceScreenRegion(String output) {
        int end = output.indexOf(ACTION_KEY_LINE);
        if (end < 0) {
            throw new AssertionError("sequence-screen key line not found in output");
        }
        return output.substring(0, end + ACTION_KEY_LINE.length());
    }

    private static AnnotatorSequence<PartOfSpeech> simpleAnnotatorSequence() {
        List<String> tokens = List.of("The", "fox");
        List<Set<Feature>> features = List.of(Set.of(), Set.of());
        Map<PartOfSpeech, Double> firstScores = scoreMap(PartOfSpeech.Determiner, 0.9, PartOfSpeech.Adjective, 0.1);
        Map<PartOfSpeech, Double> secondScores = scoreMap(PartOfSpeech.Noun, 0.95, PartOfSpeech.Verb, 0.05);
        var tagged = new TaggedSequence<>(tokens, features, List.of(firstScores, secondScores));
        return AnnotatorSequence.builder(tagging(tagged), new PartOfSpeechTagProvider()).build();
    }

    private static TaggedTokenization<PartOfSpeech> tagging(TaggedSequence<PartOfSpeech> tagged) {
        return tagging(tagged, tags -> 0.0);
    }

    private static TaggedTokenization<PartOfSpeech> tagging(
            TaggedSequence<PartOfSpeech> tagged,
            ToDoubleFunction<List<PartOfSpeech>> probabilityFunction
    ) {
        List<String> tokens = tagged.stream().map(PositionedToken::token).toList();
        return TaggedTokenizations.of(tagged, tokenization(tokens), probabilityFunction);
    }

    /** Returns the output from below the first sequence screen to the first tag screen's key line. */
    private static String tagScreenRegion(String output) {
        int keyLineIndex = output.indexOf(ACTION_KEY_LINE);
        if (keyLineIndex < 0) {
            throw new AssertionError("sequence-screen key line not found in output");
        }
        int start = keyLineIndex + ACTION_KEY_LINE.length();
        int end = output.indexOf(TAG_KEY_LINE, start);
        if (end < 0) {
            throw new AssertionError("tag-screen key line not found in output");
        }
        return output.substring(start, end + TAG_KEY_LINE.length());
    }

    /** Returns the first rendered token row numbered 3, with its styling intact. */
    private static String thirdTokenRow(String screen) {
        return screen.lines()
                .filter(line -> AttributedString.stripAnsi(line).startsWith("3 "))
                .findFirst()
                .orElseThrow(() -> new AssertionError("third token row not found in output"));
    }

    static Stream<ThresholdParameters> thresholdAffectsStyledRowCount() {
        return Stream.of(
                new ThresholdParameters("zero_styles_none", 0.00),
                new ThresholdParameters("default_styles_below_080", 0.80),
                new ThresholdParameters("ninety_styles_below_090", 0.90),
                new ThresholdParameters("one_styles_everything", 1.00)
        );
    }

    @MethodSource
    @ParameterizedTest
    void thresholdAffectsStyledRowCount(ThresholdParameters parameters) throws Exception {
        // ARRANGE //
        var sequence = withModelAnnotatorSequence();
        // A row is styled exactly when its confidence falls below the threshold, so the expected count
        // is derived from the fixture's confidences rather than hard-coded.
        long expectedStyledRowCount = WITH_MODEL_CONFIDENCES.stream()
                .filter(confidence -> confidence < parameters.threshold())
                .count();

        // ACT //
        var interaction = run("A\n", sequence, builder -> builder.threshold(parameters.threshold()));

        // ASSERT //
        long styledLineCount = interaction.output().lines().filter(line -> line.contains(BOLD_YELLOW)).count();
        assertEquals(expectedStyledRowCount, styledLineCount);
    }

    @Test
    void tokenLongerThanMaxIsTruncatedInTableButFullInTagScreen() throws Exception {
        // ARRANGE //
        int maxWidth = 10;
        String longToken = "extraordinarily";
        var tokens = List.of(longToken, "normal");
        var features = List.<Set<Feature>>of(Set.of(), Set.of());
        Map<PartOfSpeech, Double> scores = new LinkedHashMap<>();
        scores.put(PartOfSpeech.Determiner, 0.95);
        scores.put(PartOfSpeech.Adjective, 0.03);
        scores.put(PartOfSpeech.Noun, 0.01);
        scores.put(PartOfSpeech.Verb, 0.005);
        scores.put(PartOfSpeech.Adverb, 0.003);
        scores.put(PartOfSpeech.Preposition, 0.002);
        var tagged = new TaggedSequence<>(tokens, features, List.of(scores, scores));
        var sequence = AnnotatorSequence.builder(tagging(tagged), new PartOfSpeechTagProvider()).build();

        // ACT //
        var interaction = run("1\n\003A\n", sequence, builder -> builder.maxTokenDisplayWidth(maxWidth));

        // ASSERT //
        String sequenceRegion = sequenceScreenRegion(interaction.output());
        String tagRegion = tagScreenRegion(interaction.output());
        assertTrue(sequenceRegion.contains("extraordi…"), "expected truncated token in sequence-screen table");
        long longTokenInSequenceRegion = sequenceRegion.lines().filter(line -> line.contains(longToken)).count();
        assertEquals(
                1,
                longTokenInSequenceRegion,
                "expected full token only on sequence-header line, not in table cell"
        );
        assertTrue(tagRegion.contains("Token 1 of 2: " + longToken), "expected full token in tag-screen header");
    }

    private static AnnotatorSequence<PartOfSpeech> untaggedAnnotatorSequence(String text) {
        return AnnotatorSequence.builder(new WhitespaceTokenizer().tokenize(text), new PartOfSpeechTagProvider())
                .build();
    }

    private static AnnotatorSequence<PartOfSpeech> withModelAnnotatorSequence() {
        return AnnotatorSequence.builder(tagging(withModelTaggedSequence()), new PartOfSpeechTagProvider()).build();
    }

    /**
     * The same fixture as {@link #withModelAnnotatorSequence()} but carrying
     * {@code probabilityFunction}, so {@link AnnotatorSequence#probabilityOf(List)} drives the
     * total-likelihood line.
     */
    private static AnnotatorSequence<PartOfSpeech> withModelScorerSequence(
            ToDoubleFunction<List<PartOfSpeech>> probabilityFunction
    ) {
        return AnnotatorSequence
                .builder(tagging(withModelTaggedSequence(), probabilityFunction), new PartOfSpeechTagProvider())
                .build();
    }

    private static TaggedSequence<PartOfSpeech> withModelTaggedSequence() {
        List<String> tokens = List.of("The", "quick", "brown", "fox", "jumps", "over", "the", "lazy", "dog", ".");
        List<PartOfSpeech> topTags = List.of(
                PartOfSpeech.Determiner,
                PartOfSpeech.Adjective,
                PartOfSpeech.Adjective,
                PartOfSpeech.Noun,
                PartOfSpeech.Verb,
                PartOfSpeech.Preposition,
                PartOfSpeech.Determiner,
                PartOfSpeech.Adjective,
                PartOfSpeech.Noun,
                PartOfSpeech.Noun
        );
        List<Set<Feature>> features = new ArrayList<>();
        List<Map<PartOfSpeech, Double>> tagScores = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            features.add(Set.of());
            Map<PartOfSpeech, Double> map = new LinkedHashMap<>();
            PartOfSpeech top = topTags.get(index);
            double topScore = WITH_MODEL_CONFIDENCES.get(index);
            map.put(top, topScore);
            double remaining = 1.0 - topScore;
            int otherCount = PartOfSpeech.values().length - 1;
            double per = remaining / otherCount;
            for (PartOfSpeech value : PartOfSpeech.values()) {
                if (value != top) {
                    map.put(value, per);
                }
            }
            tagScores.add(map);
        }
        return new TaggedSequence<>(tokens, features, tagScores);
    }
}
