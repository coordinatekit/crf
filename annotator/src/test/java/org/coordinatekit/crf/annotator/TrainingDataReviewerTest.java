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

import org.coordinatekit.crf.annotator.AnnotatorTestSupport.FixedTagger;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.ScriptedTaggingInterface;
import org.coordinatekit.crf.core.CrfInputException;
import org.coordinatekit.crf.core.StringTagProvider;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.io.EmptyTagSetException;
import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.io.Provenance;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.jline.terminal.Terminal;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorModels.taggingResult;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.accept;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.capturingTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.describe;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.initialTagsOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.quietTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.readOutput;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.taggerOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tagsOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeEntries;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeSequences;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeWithProvenance;
import static org.coordinatekit.crf.annotator.TaggingAction.EXIT;
import static org.coordinatekit.crf.annotator.TaggingAction.SKIP;
import static org.coordinatekit.crf.core.feature.Feature.createFeature;
import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrainingDataReviewerTest {
    private static final class SilentRejection extends RuntimeException implements CrfInputException {
        private static final long serialVersionUID = 1L;
    }

    record BuilderExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    static Stream<BuilderExceptionParameters> builder__exception() throws IOException {
        Terminal terminal = quietTerminal();
        CrfTagger<String> tagger = new FixedTagger(Map.of());
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        return Stream.of(
                new BuilderExceptionParameters(
                        "empty_tags",
                        () -> TrainingDataReviewer.<String>builder()
                                .tagProvider(new StringTagProvider("NN"))
                                .tagger(tagger)
                                .taggingInterface(new ScriptedTaggingInterface<>())
                                .terminal(terminal)
                                .build(),
                        EmptyTagSetException.class,
                        String.format(
                                "The tag provider must contain at least one tag. This can be accomplished by ensuring"
                                        + " `tags()` returns a value on `%s`.",
                                StringTagProvider.class.getName()
                        )
                ),
                new BuilderExceptionParameters(
                        "no_tagProvider",
                        () -> TrainingDataReviewer.<String>builder().build(),
                        IllegalStateException.class,
                        "tagProvider must be set"
                ),
                new BuilderExceptionParameters(
                        "no_tagger",
                        () -> TrainingDataReviewer.<String>builder()
                                .tagProvider(TAG_PROVIDER)
                                .taggingInterface(new ScriptedTaggingInterface<>())
                                .terminal(terminal)
                                .build(),
                        IllegalStateException.class,
                        "tagger must be set"
                ),
                new BuilderExceptionParameters(
                        "no_taggingInterface",
                        () -> TrainingDataReviewer.<String>builder().tagProvider(TAG_PROVIDER).build(),
                        IllegalStateException.class,
                        "taggingInterface must be set"
                ),
                new BuilderExceptionParameters(
                        "no_terminal",
                        () -> TrainingDataReviewer.<String>builder()
                                .tagProvider(TAG_PROVIDER)
                                .taggingInterface(new ScriptedTaggingInterface<>())
                                .build(),
                        IllegalStateException.class,
                        "terminal must be set"
                ),
                new BuilderExceptionParameters(
                        "no_trainingDataReader",
                        () -> reviewerBuilderWithoutTrainingData(tagger, terminal).trainingDataStreamer(xml).build(),
                        IllegalStateException.class,
                        "trainingDataReader must be set"
                ),
                new BuilderExceptionParameters(
                        "no_trainingDataStreamer",
                        () -> reviewerBuilderWithoutTrainingData(tagger, terminal).trainingDataReader(xml).build(),
                        IllegalStateException.class,
                        "trainingDataStreamer must be set"
                ),
                new BuilderExceptionParameters(
                        "streamer_cannot_write_provenance",
                        () -> reviewerBuilderWithoutTrainingData(tagger, terminal).trainingDataReader(xml)
                                .trainingDataStreamer(new LineTrainingData())
                                .build(),
                        IllegalStateException.class,
                        "trainingDataReader can read provenance, but trainingDataStreamer cannot write it; pass a"
                                + " method reference such as `format::readEntries` as the reader to drop provenance"
                ),
                new BuilderExceptionParameters(
                        "threshold_above_one",
                        () -> TrainingDataReviewer.<String>builder().threshold(1.1),
                        IllegalArgumentException.class,
                        "threshold must be in [0.0, 1.0], got: 1.1"
                ),
                new BuilderExceptionParameters(
                        "threshold_nan",
                        () -> TrainingDataReviewer.<String>builder().threshold(Double.NaN),
                        IllegalArgumentException.class,
                        "threshold must be in [0.0, 1.0], got: NaN"
                ),
                new BuilderExceptionParameters(
                        "threshold_negative",
                        () -> TrainingDataReviewer.<String>builder().threshold(-0.1),
                        IllegalArgumentException.class,
                        "threshold must be in [0.0, 1.0], got: -0.1"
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

    /** Returns the sequences with an untagged entry ahead of each, none of which the tagger knows. */
    private static List<TrainingEntry<String>> entriesAround(List<TrainingSequence<String>> sequences) {
        List<TrainingEntry<String>> entries = new ArrayList<>();
        for (TrainingSequence<String> sequence : sequences) {
            entries.add(untagged("N/A " + entries.size()));
            entries.add(tagged(sequence));
        }
        return entries;
    }

    private static String lines(String... lines) {
        return Arrays.stream(lines).map(line -> line + System.lineSeparator()).collect(Collectors.joining());
    }

    @Test
    void review__carriesProvenanceOver(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        TrainingSequence<String> sequence = words(List.of("the", "dog"), List.of("DT", "NN"));
        Path input = tempDirectory.resolve("input.xml");
        Provenance provenance = writeWithProvenance(xml, input, sequence);
        Path output = tempDirectory.resolve("output.xml");
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                taggerFlagging(Set.of(), List.of(sequence)),
                new ScriptedTaggingInterface<>(),
                quietTerminal()
        ).build();

        // ACT //
        reviewer.review(input, output, 1);

        // ASSERT //
        assertEquals(provenance, xml.readProvenance(output).orElseThrow());
    }

    @Test
    void review__emptyFileWritesEmptyCopy(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = writeSequences(tempDirectory.resolve("input.xml"));
        Path output = tempDirectory.resolve("output.xml");
        ByteArrayOutputStream terminalOutput = new ByteArrayOutputStream();
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                taggerFlagging(Set.of(), List.of()),
                new ScriptedTaggingInterface<>(),
                capturingTerminal(terminalOutput)
        ).build();

        // ACT //
        reviewer.review(input, output, 1);

        // ASSERT //
        assertEquals(List.of(), readOutput(output));
        assertEquals(
                lines("Reviewed 0 sequence(s): 0 not flagged, 0 confirmed, 0 changed, 0 skipped."),
                terminalOutput.toString(StandardCharsets.UTF_8)
        );
    }

    record ReviewExceptionParameters(
            String name,
            List<TrainingEntry<String>> entries,
            int startAt,
            Class<? extends Exception> expectedClass,
            Function<Path, String> expectedMessage
    ) {}

    static Stream<ReviewExceptionParameters> review__exception() {
        List<TrainingEntry<String>> three = sequences(3).stream().map(TrainingEntry::tagged).toList();
        return Stream.of(
                new ReviewExceptionParameters(
                        "start_at_beyond_last",
                        three,
                        4,
                        ReviewPreconditionException.class,
                        input -> "cannot start at sequence 4; " + input + " has 3 entry(ies)"
                ),
                new ReviewExceptionParameters(
                        "start_at_beyond_last_with_untagged_entries",
                        List.of(untagged("N/A"), tagged(words(List.of("the"), List.of("DT"))), untagged("hush")),
                        4,
                        ReviewPreconditionException.class,
                        input -> "cannot start at sequence 4; " + input + " has 3 entry(ies)"
                ),
                new ReviewExceptionParameters(
                        "start_at_negative",
                        three,
                        -1,
                        IllegalArgumentException.class,
                        input -> "startAt must be at least 1, got: -1"
                ),
                new ReviewExceptionParameters(
                        "start_at_two_on_empty_file",
                        List.of(),
                        2,
                        ReviewPreconditionException.class,
                        input -> "cannot start at sequence 2; " + input + " has 0 entry(ies)"
                ),
                new ReviewExceptionParameters(
                        "start_at_zero",
                        three,
                        0,
                        IllegalArgumentException.class,
                        input -> "startAt must be at least 1, got: 0"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__exception(ReviewExceptionParameters parameters, @TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = writeEntries(tempDirectory.resolve("input.xml"), parameters.entries());
        Path output = tempDirectory.resolve("output.xml");
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                taggerFlagging(Set.of(), parameters.entries().stream().flatMap(e -> e.sequence().stream()).toList()),
                new ScriptedTaggingInterface<>(),
                quietTerminal()
        ).build();

        // ACT //
        Exception exception = assertThrows(
                parameters.expectedClass(),
                () -> reviewer.review(input, output, parameters.startAt())
        );

        // ASSERT //
        assertEquals(parameters.expectedMessage().apply(input), exception.getMessage());
        assertFalse(Files.exists(output), "no output file after a failed precondition");
    }

    record ReviewFailurePropagatesParameters(
            String name,
            CrfTagger<String> tagger,
            TrainingDataReader<String> reader,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    static Stream<ReviewFailurePropagatesParameters> review__failurePropagates() {
        TrainingSequence<String> sequence = words(List.of("the", "dog"), List.of("DT", "NN"));
        CrfTagger<String> tagger = taggerFlagging(Set.of(), List.of(sequence));
        TrainingDataReader<String> reader = stream -> Stream.of(tagged(sequence));
        return Stream.of(
                new ReviewFailurePropagatesParameters(
                        "reader_input_failure_is_not_a_mismatch",
                        tagger,
                        stream -> Stream.of(true, false).map(readable -> {
                            if (!readable) {
                                throw new InvalidTrainingDataException("the second sequence is malformed");
                            }
                            return tagged(sequence);
                        }),
                        InvalidTrainingDataException.class,
                        "the second sequence is malformed"
                ),
                new ReviewFailurePropagatesParameters("tagger_configuration_failure", taggerOf(input -> {
                    throw new EmptyTagSetException("the model has no tags");
                }), reader, EmptyTagSetException.class, "the model has no tags"),
                new ReviewFailurePropagatesParameters("tagger_defect", taggerOf(input -> {
                    throw new IllegalStateException("broken tagger");
                }), reader, IllegalStateException.class, "broken tagger"),
                new ReviewFailurePropagatesParameters("tagger_io_failure", taggerOf(input -> {
                    throw new UncheckedIOException("unreadable", new IOException());
                }), reader, UncheckedIOException.class, "unreadable")
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__failurePropagates(ReviewFailurePropagatesParameters parameters, @TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        Path input = writeSequences(tempDirectory.resolve("input.xml"));
        Path output = tempDirectory.resolve("output.xml");
        TrainingDataReviewer<String> reviewer = reviewerBuilderWithoutTrainingData(parameters.tagger(), quietTerminal())
                .trainingDataReader(parameters.reader())
                .trainingDataStreamer(new XmlTrainingData<>(TAG_PROVIDER))
                .build();

        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), () -> reviewer.review(input, output, 1));

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
        assertFalse(Files.exists(output), "no output file after a failed first pass");
    }

    record ReviewFlaggingParameters(
            String name,
            double threshold,
            List<String> tags,
            List<Map<String, Double>> tagScores,
            boolean expectedFlagged
    ) {}

    static Stream<ReviewFlaggingParameters> review__flagging() {
        Map<String, Double> sure = Map.of("NN", 0.99);
        return Stream.of(
                new ReviewFlaggingParameters(
                        "above_threshold",
                        0.80,
                        List.of("NN"),
                        List.of(Map.of("NN", 0.81)),
                        false
                ),
                new ReviewFlaggingParameters("at_threshold", 0.80, List.of("NN"), List.of(Map.of("NN", 0.80)), false),
                new ReviewFlaggingParameters(
                        "confident_disagreement",
                        0.80,
                        List.of("NN"),
                        List.of(Map.of("NN", 0.02, "VB", 0.98)),
                        true
                ),
                new ReviewFlaggingParameters(
                        "just_below_threshold",
                        0.80,
                        List.of("NN"),
                        List.of(Map.of("NN", 0.7999)),
                        true
                ),
                new ReviewFlaggingParameters(
                        "one_low_token_in_long_sequence",
                        0.80,
                        List.of("NN", "NN", "NN", "NN", "NN"),
                        List.of(sure, sure, sure, Map.of("NN", 0.5), sure),
                        true
                ),
                new ReviewFlaggingParameters(
                        "stored_tag_unknown_to_model",
                        0.01,
                        List.of("NN"),
                        List.of(Map.of("VB", 1.0)),
                        true
                ),
                new ReviewFlaggingParameters(
                        "zero_threshold_flags_nothing",
                        0.0,
                        List.of("NN"),
                        List.of(Map.of("VB", 1.0)),
                        false
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__flagging(ReviewFlaggingParameters parameters, @TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        List<String> tokens = IntStream.range(0, parameters.tags().size()).mapToObj(index -> "t" + index).toList();
        TrainingSequence<String> sequence = words(tokens, parameters.tags());
        Path input = writeSequences(tempDirectory.resolve("input.xml"), sequence);
        ScriptedTaggingInterface<String> ui = new ScriptedTaggingInterface<>();
        ui.results.add(taggingResult(SKIP, List.of()));
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                new FixedTagger(Map.of(sequence.surface(), parameters.tagScores()), new WhitespaceTokenizer()),
                ui,
                quietTerminal()
        ).threshold(parameters.threshold()).build();

        // ACT //
        reviewer.review(input, tempDirectory.resolve("output.xml"), 1);

        // ASSERT //
        assertEquals(parameters.expectedFlagged() ? 1 : 0, ui.presented.size());
    }

    @Test
    void review__mixedInputKeepsOrderAndCountsEverySequence(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        List<TrainingSequence<String>> sequences = sequences(7);
        Path input = writeSequences(tempDirectory.resolve("input.xml"), sequences);
        Path output = tempDirectory.resolve("output.xml");
        ByteArrayOutputStream terminalOutput = new ByteArrayOutputStream();
        ScriptedTaggingInterface<String> ui = new ScriptedTaggingInterface<>();
        ui.results.add(accept("DT", "NN"));
        ui.results.add(accept("DT", "VB"));
        ui.results.add(taggingResult(SKIP, List.of()));
        ui.results.add(taggingResult(EXIT, List.of()));
        Set<String> flagged = Set.of("the w0", "the w2", "the w3", "the w4", "the w5");
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                taggerFlagging(flagged, sequences),
                ui,
                capturingTerminal(terminalOutput)
        ).build();

        // ACT //
        reviewer.review(input, output, 2);

        // ASSERT //
        List<TrainingSequence<String>> written = readOutput(output);
        assertEquals(
                sequences.stream().map(TrainingSequence::surface).toList(),
                written.stream().map(TrainingSequence::surface).toList()
        );
        List<String> stored = List.of("DT", "NN");
        assertEquals(
                List.of(stored, stored, stored, List.of("DT", "VB"), stored, stored, stored),
                written.stream().map(AnnotatorTestSupport::tagsOf).toList()
        );
        assertEquals(
                lines(
                        "Reviewed 7 sequence(s): 1 before the start, 1 not flagged, 1 confirmed, 1 changed,"
                                + " 1 skipped, 2 copied after exit.",
                        "Stopped at sequence 6 of 7. To continue, review " + output + " and start at sequence 6."
                ),
                terminalOutput.toString(StandardCharsets.UTF_8)
        );
    }

    @Test
    void review__nonEmptyOutputRejectedBeforeTagging(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = writeSequences(tempDirectory.resolve("input.xml"), sequences(1));
        Path output = writeSequences(tempDirectory.resolve("output.xml"), sequences(1));
        TrainingDataReviewer<String> reviewer = reviewerBuilder(taggerOf(surface -> {
            throw new AssertionError("tagger should not be invoked");
        }), new ScriptedTaggingInterface<>(), quietTerminal()).build();

        // ACT //
        ReviewPreconditionException exception = assertThrows(
                ReviewPreconditionException.class,
                () -> reviewer.review(input, output, 1)
        );

        // ASSERT //
        assertEquals("output must be absent or empty: " + output, exception.getMessage());
    }

    @Test
    void review__presentsStoredTagsAndCountsOnlyFlaggedFromStart(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        List<TrainingSequence<String>> sequences = sequences(5);
        Path input = writeSequences(tempDirectory.resolve("input.xml"), sequences);
        ScriptedTaggingInterface<String> ui = new ScriptedTaggingInterface<>();
        ui.results.add(taggingResult(SKIP, List.of()));
        ui.results.add(taggingResult(SKIP, List.of()));
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                taggerFlagging(Set.of("the w0", "the w2", "the w3"), sequences),
                ui,
                quietTerminal()
        ).build();

        // ACT //
        reviewer.review(input, tempDirectory.resolve("output.xml"), 2);

        // ASSERT //
        assertEquals(List.of("the w2", "the w3"), ui.presented.stream().map(TrainingDataReviewerTest::textOf).toList());
        assertEquals(List.of(1, 2), ui.presented.stream().map(AnnotatorSequence::sequenceNumber).toList());
        assertEquals(List.of(2, 2), ui.presented.stream().map(AnnotatorSequence::totalSequences).toList());
        AnnotatorSequence<String> first = ui.presented.getFirst();
        // The model prefers VB for the second token, but the stored tag is where editing starts.
        assertEquals(List.of("DT", "NN"), initialTagsOf(first));
        assertEquals(0.0, first.probabilityOf(List.of("DT", "NN")), "bound to the tagging's probability function");
    }

    record ReviewRejectedSequenceParameters(
            String name,
            List<TrainingSequence<String>> sequences,
            int startAt,
            Function<Path, String> expectedMessage,
            int expectedRejectedCount,
            int expectedFirstRejected,
            Class<? extends Exception> expectedCauseClass,
            @Nullable String expectedCauseMessage
    ) {}

    static Stream<ReviewRejectedSequenceParameters> review__rejectedSequence() {
        TrainingSequence<String> aligned = words(List.of("the", "dog"), List.of("DT", "NN"));
        TrainingSequence<String> rejected = words(List.of("why?"), List.of("NN"));
        TrainingSequence<String> rejectedAgain = words(List.of("who?"), List.of("NN"));
        TrainingSequence<String> silent = words(List.of("hush"), List.of("NN"));
        TrainingSequence<String> split = words(List.of("Smith,"), List.of("NN"));
        return Stream.of(
                new ReviewRejectedSequenceParameters(
                        "rejected_and_mismatched",
                        List.of(split, rejected),
                        1,
                        input -> "1 of 2 entries in " + input
                                + " were rejected by the tagger (first: sequence 2): cannot tag why? at all",
                        1,
                        2,
                        InvalidTrainingDataException.class,
                        "cannot tag why?\nat all"
                ),
                new ReviewRejectedSequenceParameters(
                        "rejected_before_the_start",
                        List.of(rejected, aligned),
                        2,
                        input -> "1 of 2 entries in " + input
                                + " were rejected by the tagger (first: sequence 1): cannot tag why? at all",
                        1,
                        1,
                        InvalidTrainingDataException.class,
                        "cannot tag why?\nat all"
                ),
                new ReviewRejectedSequenceParameters(
                        "rejected_surface",
                        List.of(rejected),
                        1,
                        input -> "1 of 1 entries in " + input
                                + " were rejected by the tagger (first: sequence 1): cannot tag why? at all",
                        1,
                        1,
                        InvalidTrainingDataException.class,
                        "cannot tag why?\nat all"
                ),
                new ReviewRejectedSequenceParameters(
                        "rejected_without_a_reason",
                        List.of(silent),
                        1,
                        input -> "1 of 1 entries in " + input + " were rejected by the tagger (first: sequence 1)",
                        1,
                        1,
                        SilentRejection.class,
                        null
                ),
                new ReviewRejectedSequenceParameters(
                        "two_rejected_names_the_first",
                        List.of(aligned, rejected, rejectedAgain),
                        1,
                        input -> "2 of 3 entries in " + input
                                + " were rejected by the tagger (first: sequence 2): cannot tag why? at all",
                        2,
                        2,
                        InvalidTrainingDataException.class,
                        "cannot tag why?\nat all"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__rejectedSequence(ReviewRejectedSequenceParameters parameters, @TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        Path input = writeSequences(tempDirectory.resolve("input.xml"), parameters.sequences());
        Path output = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> ui = new ScriptedTaggingInterface<>();
        TrainingDataReviewer<String> reviewer = reviewerBuilder(taggerMismatchingOrRejecting(), ui, quietTerminal())
                .build();

        // ACT //
        RejectedSequenceException exception = assertThrows(
                RejectedSequenceException.class,
                () -> reviewer.review(input, output, parameters.startAt())
        );

        // ASSERT //
        assertEquals(parameters.expectedMessage().apply(input), exception.getMessage());
        assertEquals(parameters.expectedRejectedCount(), exception.rejectedCount());
        assertEquals(parameters.expectedFirstRejected(), exception.firstRejected());
        assertEquals(parameters.sequences().size(), exception.totalCount());
        Throwable cause = assertInstanceOf(parameters.expectedCauseClass(), exception.getCause());
        assertEquals(parameters.expectedCauseMessage(), cause.getMessage());
        assertTrue(ui.presented.isEmpty(), "nothing is presented");
        assertFalse(Files.exists(output), "no output file after a rejection");
    }

    @Test
    void review__rejectsUnlistedTag(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = Files.writeString(tempDirectory.resolve("input.xml"), """
                <crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
                    <crf:Sequence><DT>the</DT><crf:Excluded> </crf:Excluded><JJ>red</JJ></crf:Sequence>
                </crf:Collection>
                """);
        Path output = tempDirectory.resolve("output.xml");
        List<TrainingSequence<String>> readableSequences = List.of(words(List.of("the", "red"), List.of("DT", "NN")));
        ScriptedTaggingInterface<String> ui = new ScriptedTaggingInterface<>();
        ui.results.add(taggingResult(SKIP, List.of()));
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                taggerFlagging(Set.of("the red"), readableSequences),
                ui,
                quietTerminal()
        ).build();

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> reviewer.review(input, output, 1)
        );

        // ASSERT //
        assertEquals(
                "The training data has an unknown tag 'JJ' on line 2; expected one of: DT, NN, VB.",
                exception.getMessage()
        );
        assertEquals(List.of(), ui.presented);
        assertFalse(Files.exists(output), "no output file after an unlisted tag");
    }

    @Test
    void review__resumesFromPrintedPosition(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        List<TrainingSequence<String>> sequences = sequences(3);
        Path input = writeSequences(tempDirectory.resolve("input.xml"), sequences);
        Path first = tempDirectory.resolve("first.xml");
        CrfTagger<String> tagger = taggerFlagging(Set.of("the w0", "the w1", "the w2"), sequences);
        ByteArrayOutputStream terminalOutput = new ByteArrayOutputStream();
        ScriptedTaggingInterface<String> stopped = new ScriptedTaggingInterface<>();
        stopped.results.add(accept("DT", "NN"));
        stopped.results.add(taggingResult(EXIT, List.of()));
        reviewerBuilder(tagger, stopped, capturingTerminal(terminalOutput)).build().review(input, first, 1);
        Matcher matcher = Pattern.compile("start at sequence (\\d+)")
                .matcher(terminalOutput.toString(StandardCharsets.UTF_8));
        assertTrue(matcher.find(), "expected a stop line");
        ScriptedTaggingInterface<String> resumed = new ScriptedTaggingInterface<>();
        resumed.results.add(taggingResult(SKIP, List.of()));
        resumed.results.add(taggingResult(SKIP, List.of()));

        // ACT //
        reviewerBuilder(tagger, resumed, quietTerminal()).build()
                .review(first, tempDirectory.resolve("second.xml"), Integer.parseInt(matcher.group(1)));

        // ASSERT //
        assertEquals(textOf(stopped.presented.getLast()), textOf(resumed.presented.getFirst()));
    }

    record ReviewStartAtParameters(String name, int startAt, List<String> expectedPresented, String expectedSummary) {}

    static Stream<ReviewStartAtParameters> review__startAt() {
        return Stream.of(
                new ReviewStartAtParameters(
                        "first_sequence",
                        1,
                        List.of("the w0", "the w1", "the w2"),
                        "Reviewed 3 sequence(s): 0 not flagged, 0 confirmed, 0 changed, 3 skipped."
                ),
                new ReviewStartAtParameters(
                        "last_sequence",
                        3,
                        List.of("the w2"),
                        "Reviewed 3 sequence(s): 2 before the start, 0 not flagged, 0 confirmed, 0 changed,"
                                + " 1 skipped."
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__startAt(ReviewStartAtParameters parameters, @TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        List<TrainingSequence<String>> sequences = sequences(3);
        Path input = writeSequences(tempDirectory.resolve("input.xml"), sequences);
        ByteArrayOutputStream terminalOutput = new ByteArrayOutputStream();
        ScriptedTaggingInterface<String> ui = new ScriptedTaggingInterface<>();
        ui.results.addAll(Collections.nCopies(parameters.expectedPresented().size(), taggingResult(SKIP, List.of())));
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                taggerFlagging(Set.of("the w0", "the w1", "the w2"), sequences),
                ui,
                capturingTerminal(terminalOutput)
        ).build();

        // ACT //
        reviewer.review(input, tempDirectory.resolve("output.xml"), parameters.startAt());

        // ASSERT //
        assertEquals(
                parameters.expectedPresented(),
                ui.presented.stream().map(TrainingDataReviewerTest::textOf).toList()
        );
        assertEquals(lines(parameters.expectedSummary()), terminalOutput.toString(StandardCharsets.UTF_8));
    }

    @Test
    void review__stopLinePrintsStartAtUngrouped(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        List<TrainingSequence<String>> sequences = sequences(1_001);
        Path input = writeSequences(tempDirectory.resolve("input.xml"), sequences);
        Path output = tempDirectory.resolve("output.xml");
        ByteArrayOutputStream terminalOutput = new ByteArrayOutputStream();
        ScriptedTaggingInterface<String> ui = new ScriptedTaggingInterface<>();
        ui.results.add(taggingResult(EXIT, List.of()));
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                taggerFlagging(Set.of("the w1000"), sequences),
                ui,
                capturingTerminal(terminalOutput)
        ).build();

        // ACT //
        reviewer.review(input, output, 1);

        // ASSERT //
        String grouped = String.format("%,d", 1_001);
        assertEquals(
                lines(
                        "Reviewed " + grouped + " sequence(s): " + String.format("%,d", 1_000)
                                + " not flagged, 0 confirmed, 0 changed, 0 skipped, 1 copied after exit.",
                        "Stopped at sequence " + grouped + " of " + grouped + ". To continue, review " + output
                                + " and start at sequence 1001."
                ),
                terminalOutput.toString(StandardCharsets.UTF_8)
        );
    }

    record ReviewTokenMismatchParameters(
            String name,
            List<TrainingSequence<String>> sequences,
            int startAt,
            Function<Path, String> expectedMessage,
            int expectedMismatchedCount,
            int expectedFirstMismatched,
            OptionalInt expectedFirstUnspaced
    ) {}

    static Stream<ReviewTokenMismatchParameters> review__tokenMismatch() {
        TrainingSequence<String> aligned = words(List.of("the", "dog"), List.of("DT", "NN"));
        TrainingSequence<String> split = words(List.of("Smith,"), List.of("NN"));
        TrainingSequence<String> unspaced = TrainingSequence.ofTokens(List.of("the", "dog"), List.of("DT", "NN"));
        String spacing = " has no text between its tokens. Check that the file kept its spacing, then retokenize it.";
        return Stream.of(
                new ReviewTokenMismatchParameters(
                        "before_the_start",
                        List.of(split, aligned),
                        2,
                        input -> "1 of 2 entries in " + input
                                + " do not match the model's tokenizer (first: sequence 1)."
                                + " Retokenize the file first.",
                        1,
                        1,
                        OptionalInt.empty()
                ),
                new ReviewTokenMismatchParameters(
                        "different_tokens",
                        List.of(aligned, split),
                        1,
                        input -> "1 of 2 entries in " + input
                                + " do not match the model's tokenizer (first: sequence 2)."
                                + " Retokenize the file first.",
                        1,
                        2,
                        OptionalInt.empty()
                ),
                new ReviewTokenMismatchParameters(
                        "no_excluded_text",
                        List.of(unspaced),
                        1,
                        input -> "1 of 1 entries in " + input
                                + " do not match the model's tokenizer (first: sequence 1)." + " Sequence 1" + spacing,
                        1,
                        1,
                        OptionalInt.of(1)
                ),
                new ReviewTokenMismatchParameters(
                        "no_excluded_text_after_the_first_mismatch",
                        List.of(split, aligned, unspaced),
                        1,
                        input -> "2 of 3 entries in " + input
                                + " do not match the model's tokenizer (first: sequence 1)." + " Sequence 3" + spacing,
                        2,
                        1,
                        OptionalInt.of(3)
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__tokenMismatch(ReviewTokenMismatchParameters parameters, @TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        Path input = writeSequences(tempDirectory.resolve("input.xml"), parameters.sequences());
        Path output = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> ui = new ScriptedTaggingInterface<>();
        TrainingDataReviewer<String> reviewer = reviewerBuilder(taggerMismatchingOrRejecting(), ui, quietTerminal())
                .build();

        // ACT //
        TokenMismatchException exception = assertThrows(
                TokenMismatchException.class,
                () -> reviewer.review(input, output, parameters.startAt())
        );

        // ASSERT //
        assertEquals(parameters.expectedMessage().apply(input), exception.getMessage());
        assertEquals(parameters.expectedMismatchedCount(), exception.mismatchedCount());
        assertEquals(parameters.expectedFirstMismatched(), exception.firstMismatched());
        assertEquals(parameters.expectedFirstUnspaced(), exception.firstUnspaced());
        assertEquals(parameters.sequences().size(), exception.totalCount());
        assertNull(exception.getCause());
        assertTrue(ui.presented.isEmpty(), "nothing is presented");
        assertFalse(Files.exists(output), "no output file after a mismatch");
    }

    record ReviewUntaggedEntriesParameters(
            String name,
            int startAt,
            List<TaggingResult<String>> results,
            List<String> expectedPresented,
            Function<Path, String[]> expectedSummary
    ) {}

    static Stream<ReviewUntaggedEntriesParameters> review__untaggedEntries() {
        return Stream.of(
                new ReviewUntaggedEntriesParameters(
                        "reviewed_to_the_end",
                        1,
                        List.of(taggingResult(SKIP, List.of()), taggingResult(SKIP, List.of())),
                        List.of("the w1", "the w2"),
                        output -> new String[] {
                                        "Reviewed 3 sequence(s): 1 not flagged, 0 confirmed, 0 changed, 2 skipped."}
                ),
                // Positions count every entry, so the fourth entry is the second sequence.
                new ReviewUntaggedEntriesParameters(
                        "started_and_stopped_by_entry_position",
                        3,
                        List.of(taggingResult(EXIT, List.of())),
                        List.of("the w1"),
                        output -> new String[] {
                                        "Reviewed 3 sequence(s): 1 before the start, 0 not flagged, 0 confirmed,"
                                                + " 0 changed, 0 skipped, 2 copied after exit.",
                                        "Stopped at sequence 4 of 6. To continue, review " + output
                                                + " and start at sequence 4."}
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__untaggedEntries(ReviewUntaggedEntriesParameters parameters, @TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE // the tagger fails the test if it is given the text of an untagged entry
        List<TrainingSequence<String>> sequences = sequences(3);
        Path input = writeEntries(tempDirectory.resolve("input.xml"), entriesAround(sequences));
        Path output = tempDirectory.resolve("output.xml");
        ByteArrayOutputStream terminalOutput = new ByteArrayOutputStream();
        ScriptedTaggingInterface<String> ui = new ScriptedTaggingInterface<>();
        ui.results.addAll(parameters.results());
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                taggerFlagging(Set.of("the w1", "the w2"), sequences),
                ui,
                capturingTerminal(terminalOutput)
        ).build();

        // ACT //
        reviewer.review(input, output, parameters.startAt());

        // ASSERT //
        assertEquals(describe(input), describe(output));
        assertEquals(
                parameters.expectedPresented(),
                ui.presented.stream().map(TrainingDataReviewerTest::textOf).toList()
        );
        assertEquals(
                lines(parameters.expectedSummary().apply(output)),
                terminalOutput.toString(StandardCharsets.UTF_8)
        );
    }

    record ReviewUntaggedEntriesCountInFailurePositionsParameters(
            String name,
            TrainingSequence<String> failing,
            Class<? extends RuntimeException> expectedClass,
            Function<Path, String> expectedMessage,
            Function<RuntimeException, List<Object>> positions,
            List<Object> expectedPositions
    ) {}

    static Stream<ReviewUntaggedEntriesCountInFailurePositionsParameters> review__untaggedEntriesCountInFailurePositions() {
        return Stream.of(
                new ReviewUntaggedEntriesCountInFailurePositionsParameters(
                        "mismatched",
                        TrainingSequence.ofTokens(List.of("the", "dog"), List.of("DT", "NN")),
                        TokenMismatchException.class,
                        input -> "1 of 4 entries in " + input
                                + " do not match the model's tokenizer (first: sequence 4). Sequence 4 has no text"
                                + " between its tokens. Check that the file kept its spacing, then retokenize it.",
                        exception -> {
                            TokenMismatchException mismatch = (TokenMismatchException) exception;
                            return List.of(
                                    mismatch.totalCount(),
                                    mismatch.mismatchedCount(),
                                    mismatch.firstMismatched(),
                                    mismatch.firstUnspaced()
                            );
                        },
                        List.of(4, 1, 4, OptionalInt.of(4))
                ),
                new ReviewUntaggedEntriesCountInFailurePositionsParameters(
                        "rejected",
                        words(List.of("why?"), List.of("NN")),
                        RejectedSequenceException.class,
                        input -> "1 of 4 entries in " + input
                                + " were rejected by the tagger (first: sequence 4): cannot tag why? at all",
                        exception -> {
                            RejectedSequenceException rejection = (RejectedSequenceException) exception;
                            return List
                                    .of(rejection.totalCount(), rejection.rejectedCount(), rejection.firstRejected());
                        },
                        List.of(4, 1, 4)
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__untaggedEntriesCountInFailurePositions(
            ReviewUntaggedEntriesCountInFailurePositionsParameters parameters,
            @TempDir Path tempDirectory
    ) throws IOException {
        // ARRANGE //
        Path input = writeEntries(
                tempDirectory.resolve("input.xml"),
                List.of(
                        untagged("N/A"),
                        tagged(words(List.of("thedog"), List.of("NN"))),
                        untagged("hush"),
                        tagged(parameters.failing())
                )
        );
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                taggerMismatchingOrRejecting(),
                new ScriptedTaggingInterface<>(),
                quietTerminal()
        ).build();

        // ACT //
        RuntimeException exception = assertThrows(
                parameters.expectedClass(),
                () -> reviewer.review(input, tempDirectory.resolve("output.xml"), 1)
        );

        // ASSERT //
        assertEquals(parameters.expectedMessage().apply(input), exception.getMessage());
        assertEquals(parameters.expectedPositions(), parameters.positions().apply(exception));
    }

    record ReviewWiresFeatureExtractorsParameters(
            String name,
            boolean extractorSet,
            boolean verboseExtractorSet,
            boolean expectedKeyAvailable
    ) {}

    static Stream<ReviewWiresFeatureExtractorsParameters> review__wiresFeatureExtractors() {
        return Stream.of(
                new ReviewWiresFeatureExtractorsParameters("no_feature_extractor", false, false, false),
                new ReviewWiresFeatureExtractorsParameters("with_feature_extractor", true, false, true),
                new ReviewWiresFeatureExtractorsParameters("with_verbose_feature_extractor", false, true, false)
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__wiresFeatureExtractors(ReviewWiresFeatureExtractorsParameters parameters, @TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        List<TrainingSequence<String>> sequences = sequences(1);
        Path input = writeSequences(tempDirectory.resolve("input.xml"), sequences);
        ScriptedTaggingInterface<String> ui = new ScriptedTaggingInterface<>();
        ui.results.add(taggingResult(SKIP, List.of()));
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                taggerFlagging(Set.of("the w0"), sequences),
                ui,
                quietTerminal()
        ).featureExtractor(parameters.extractorSet() ? (sequence, position) -> Set.of(createFeature("key")) : null)
                .verboseFeatureExtractor(
                        parameters.verboseExtractorSet() ? (sequence, position) -> Set.of(createFeature("verbose"))
                                : null
                )
                .build();

        // ACT //
        reviewer.review(input, tempDirectory.resolve("output.xml"), 1);

        // ASSERT //
        AnnotatorSequence<String> presented = ui.presented.getFirst();
        assertEquals(parameters.expectedKeyAvailable(), presented.featureAvailability().keyAvailable());
        assertTrue(presented.featureAvailability().verboseAvailable(), "the tagger's features back the verbose view");
        Set<Feature> expected = parameters.extractorSet() ? Set.of(createFeature("key")) : Set.of();
        assertEquals(expected, presented.tokens().getFirst().features());
        Set<Feature> expectedVerbose = parameters.verboseExtractorSet() ? Set.of(createFeature("verbose")) : Set.of();
        assertEquals(expectedVerbose, presented.tokens().getFirst().verboseFeatures());
    }

    record ReviewWritesByActionParameters(
            String name,
            TaggingResult<String> result,
            List<String> expectedTags,
            String expectedCounts
    ) {}

    static Stream<ReviewWritesByActionParameters> review__writesByAction() {
        List<String> stored = List.of("DT", "NN");
        return Stream.of(
                new ReviewWritesByActionParameters(
                        "accept_changed_tags",
                        accept("DT", "VB"),
                        List.of("DT", "VB"),
                        "0 confirmed, 1 changed, 0 skipped."
                ),
                new ReviewWritesByActionParameters(
                        "accept_stored_tags",
                        accept("DT", "NN"),
                        stored,
                        "1 confirmed, 0 changed, 0 skipped."
                ),
                new ReviewWritesByActionParameters(
                        "exit",
                        taggingResult(EXIT, List.of()),
                        stored,
                        "0 confirmed, 0 changed, 0 skipped, 1 copied after exit."
                ),
                new ReviewWritesByActionParameters(
                        "skip",
                        taggingResult(SKIP, List.of()),
                        stored,
                        "0 confirmed, 0 changed, 1 skipped."
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__writesByAction(ReviewWritesByActionParameters parameters, @TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        TrainingSequence<String> sequence = TrainingSequence.ofSegments(
                List.of(excluded("  "), token("DT", "the"), excluded(" \t "), token("NN", "dog"), excluded(" "))
        );
        Path input = writeSequences(tempDirectory.resolve("input.xml"), sequence);
        Path output = tempDirectory.resolve("output.xml");
        ByteArrayOutputStream terminalOutput = new ByteArrayOutputStream();
        ScriptedTaggingInterface<String> ui = new ScriptedTaggingInterface<>();
        ui.results.add(parameters.result());
        TrainingDataReviewer<String> reviewer = reviewerBuilder(
                taggerFlagging(Set.of(sequence.surface()), List.of(sequence)),
                ui,
                capturingTerminal(terminalOutput)
        ).build();

        // ACT //
        reviewer.review(input, output, 1);

        // ASSERT //
        List<TrainingSequence<String>> written = readOutput(output);
        assertEquals(1, written.size());
        assertEquals(parameters.expectedTags(), tagsOf(written.getFirst()));
        assertEquals(sequence.surface(), written.getFirst().surface(), "excluded text is kept as stored");
        assertTrue(
                terminalOutput.toString(StandardCharsets.UTF_8)
                        .startsWith(lines("Reviewed 1 sequence(s): 0 not flagged, " + parameters.expectedCounts())),
                "was: " + terminalOutput.toString(StandardCharsets.UTF_8)
        );
    }

    private static TrainingDataReviewer.Builder<String> reviewerBuilder(
            CrfTagger<String> tagger,
            TaggingInterface<String> taggingInterface,
            Terminal terminal
    ) {
        return TrainingDataReviewer.<String>builder()
                .tagProvider(TAG_PROVIDER)
                .tagger(tagger)
                .taggingInterface(taggingInterface)
                .terminal(terminal)
                .trainingData(new XmlTrainingData<>(TAG_PROVIDER));
    }

    private static TrainingDataReviewer.Builder<String> reviewerBuilderWithoutTrainingData(
            CrfTagger<String> tagger,
            Terminal terminal
    ) {
        return TrainingDataReviewer.<String>builder()
                .tagProvider(TAG_PROVIDER)
                .tagger(tagger)
                .taggingInterface(new ScriptedTaggingInterface<>())
                .terminal(terminal);
    }

    /** Returns sequences with the surfaces {@code the w0}, {@code the w1}, and so on. */
    private static List<TrainingSequence<String>> sequences(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> words(List.of("the", "w" + index), List.of("DT", "NN")))
                .toList();
    }

    /**
     * Returns a tagger that agrees with every stored tag, except on the last token of each surface in
     * {@code flagged}, where it prefers {@code VB}.
     */
    private static FixedTagger taggerFlagging(Set<String> flagged, List<TrainingSequence<String>> sequences) {
        Map<String, List<Map<String, Double>>> scores = new LinkedHashMap<>();
        for (TrainingSequence<String> sequence : sequences) {
            List<Map<String, Double>> tagScores = new ArrayList<>();
            for (String tag : tagsOf(sequence)) {
                tagScores.add(Map.of(tag, 0.95));
            }
            if (flagged.contains(sequence.surface())) {
                tagScores.set(tagScores.size() - 1, Map.of(tagsOf(sequence).getLast(), 0.40, "VB", 0.60));
            }
            scores.put(sequence.surface(), tagScores);
        }
        return new FixedTagger(scores, new WhitespaceTokenizer());
    }

    private static CrfTagger<String> taggerMismatchingOrRejecting() {
        Map<String, Double> doubtful = Map.of("NN", 0.1);
        FixedTagger fixed = new FixedTagger(
                Map.of(
                        "the dog",
                        List.of(doubtful, doubtful),
                        "thedog",
                        List.of(doubtful),
                        "Smith,",
                        List.of(doubtful, doubtful)
                )
        );
        return taggerOf(surface -> {
            if (surface.startsWith("wh")) {
                throw new InvalidTrainingDataException("cannot tag " + surface + "\nat all");
            }
            if (surface.equals("hush")) {
                throw new SilentRejection();
            }
            return fixed.tag(surface);
        });
    }

    private static String textOf(AnnotatorSequence<String> sequence) {
        return sequence.tokens().stream().map(AnnotatorToken::token).collect(Collectors.joining(" "));
    }
}
