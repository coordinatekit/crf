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

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.exit;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.skip;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.FixedTagger;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.ComponentInputException;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.PunctuationTokenizer;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.ScriptedTaggingInterface;
import org.coordinatekit.crf.core.StringTagProvider;
import org.coordinatekit.crf.core.io.EmptyTagSetException;
import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.io.Provenance;
import org.coordinatekit.crf.core.io.ProvenanceSource;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.preprocessing.InvalidInputException;
import org.coordinatekit.crf.core.preprocessing.Segments;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.preprocessing.Tokenizer;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jline.terminal.Terminal;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.accept;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.assertMessageContains;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.assertUntokenizableWarning;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.capturingTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.describe;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.initialTagsOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.quietTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.readOutput;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tagsOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tokensOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeEntries;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeInput;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeSequences;
import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RetokenizeReviewerTest {
    record BuilderExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    record PreconditionParameters(
            String name,
            boolean outputEqualsInput,
            boolean preexistingOutput,
            String expectedSubstring
    ) {}

    @SuppressWarnings("SequencedCollectionMethodCanBeUsed")
    @Test
    void aligned__copiedThroughUnchanged(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(
                tempDirectory,
                words(List.of("the", "quick", "brown"), List.of("DT", "NN", "NN")),
                words(List.of("a", "lazy", "dog"), List.of("DT", "NN", "NN"))
        );
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerWith(tagging, terminal).review(inputFile, outputFile);
        }

        // ASSERT //
        assertEquals(0, tagging.presented.size(), "aligned sequences must never be presented");
        List<TrainingSequence<String>> written = readOutput(outputFile);
        assertEquals(2, written.size());
        assertEquals(List.of("the", "quick", "brown"), tokensOf(written.get(0)));
        assertEquals(List.of("DT", "NN", "NN"), tagsOf(written.get(0)));
        assertEquals("the quick brown", written.get(0).surface());
        assertEquals(List.of("a", "lazy", "dog"), tokensOf(written.get(1)));
        assertEquals("a lazy dog", written.get(1).surface());
    }

    @SuppressWarnings({"DataFlowIssue", "NullAway"})
    static Stream<BuilderExceptionParameters> builder__exception() {
        return Stream.of(
                new BuilderExceptionParameters(
                        "no_tagProvider",
                        () -> RetokenizeReviewer.<String>builder()
                                .taggingInterface(new ScriptedTaggingInterface<>())
                                .terminal(quietTerminal())
                                .tokenizer(new PunctuationTokenizer())
                                .build(),
                        IllegalStateException.class,
                        "tagProvider must be set"
                ),
                new BuilderExceptionParameters(
                        "no_taggingInterface",
                        () -> RetokenizeReviewer.<String>builder()
                                .tagProvider(TAG_PROVIDER)
                                .terminal(quietTerminal())
                                .tokenizer(new PunctuationTokenizer())
                                .build(),
                        IllegalStateException.class,
                        "taggingInterface must be set"
                ),
                new BuilderExceptionParameters(
                        "no_terminal",
                        () -> RetokenizeReviewer.<String>builder()
                                .tagProvider(TAG_PROVIDER)
                                .taggingInterface(new ScriptedTaggingInterface<>())
                                .tokenizer(new PunctuationTokenizer())
                                .build(),
                        IllegalStateException.class,
                        "terminal must be set"
                ),
                new BuilderExceptionParameters(
                        "no_tokenizer",
                        () -> RetokenizeReviewer.<String>builder()
                                .tagProvider(TAG_PROVIDER)
                                .taggingInterface(new ScriptedTaggingInterface<>())
                                .terminal(quietTerminal())
                                .build(),
                        IllegalStateException.class,
                        "tokenizer must be set"
                ),
                new BuilderExceptionParameters(
                        "empty_tags",
                        () -> RetokenizeReviewer.<String>builder()
                                .tagProvider(new StringTagProvider("NN"))
                                .taggingInterface(new ScriptedTaggingInterface<>())
                                .terminal(quietTerminal())
                                .tokenizer(new PunctuationTokenizer())
                                .build(),
                        EmptyTagSetException.class,
                        String.format(
                                "The tag provider must contain at least one tag. This can be accomplished by ensuring"
                                        + " `tags()` returns a value on `%s`.",
                                StringTagProvider.class.getName()
                        )
                ),
                new BuilderExceptionParameters(
                        "no_trainingDataReader",
                        () -> builderWithoutTrainingData().trainingDataStreamer(new XmlTrainingData<>(TAG_PROVIDER))
                                .build(),
                        IllegalStateException.class,
                        "trainingDataReader must be set"
                ),
                new BuilderExceptionParameters(
                        "no_trainingDataStreamer",
                        () -> builderWithoutTrainingData().trainingDataReader(new XmlTrainingData<>(TAG_PROVIDER))
                                .build(),
                        IllegalStateException.class,
                        "trainingDataStreamer must be set"
                ),
                new BuilderExceptionParameters(
                        "streamer_cannot_write_provenance",
                        () -> builderWithoutTrainingData().trainingDataReader(new XmlTrainingData<>(TAG_PROVIDER))
                                .trainingDataStreamer(new LineTrainingData())
                                .build(),
                        IllegalStateException.class,
                        "trainingDataReader can read provenance, but trainingDataStreamer cannot write it; pass a"
                                + " method reference such as `format::readEntries` as the reader to drop provenance"
                ),
                new BuilderExceptionParameters(
                        "streamer_replaced_after_shortcut",
                        () -> builderWithoutTrainingData().trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                                .trainingDataStreamer(new LineTrainingData())
                                .build(),
                        IllegalStateException.class,
                        "trainingDataReader can read provenance, but trainingDataStreamer cannot write it; pass a"
                                + " method reference such as `format::readEntries` as the reader to drop provenance"
                ),
                new BuilderExceptionParameters(
                        "null_trainingData",
                        () -> RetokenizeReviewer.<String>builder().trainingData(null),
                        NullPointerException.class,
                        "trainingData must not be null"
                ),
                new BuilderExceptionParameters(
                        "null_trainingDataReader",
                        () -> RetokenizeReviewer.<String>builder().trainingDataReader(null),
                        NullPointerException.class,
                        "trainingDataReader must not be null"
                ),
                new BuilderExceptionParameters(
                        "null_trainingDataStreamer",
                        () -> RetokenizeReviewer.<String>builder().trainingDataStreamer(null),
                        NullPointerException.class,
                        "trainingDataStreamer must not be null"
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

    private static RetokenizeReviewer.Builder<String> builderWithoutTrainingData() throws IOException {
        return RetokenizeReviewer.<String>builder()
                .tagProvider(TAG_PROVIDER)
                .taggingInterface(new ScriptedTaggingInterface<>())
                .terminal(quietTerminal())
                .tokenizer(new PunctuationTokenizer());
    }

    /**
     * A tokenizer that throws {@code failure} for any surface containing a comma and otherwise
     * tokenizes like {@link PunctuationTokenizer}.
     */
    private static Tokenizer commaRejectingTokenizer(RuntimeException failure) {
        PunctuationTokenizer delegate = new PunctuationTokenizer();
        return input -> {
            if (input.indexOf(',') >= 0) {
                throw failure;
            }
            return delegate.tokenize(input);
        };
    }

    @Test
    void exit__copiesCurrentAndRemainingThrough(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeThreeMisaligned(tempDirectory);
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(exit());

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerWith(tagging, terminal).review(inputFile, outputFile);
        }

        // ASSERT //
        assertEquals(1, tagging.presented.size(), "EXIT must stop presenting after the first misaligned sequence");
        List<TrainingSequence<String>> written = readOutput(outputFile);
        assertEquals(3, written.size(), "the exited sequence and every remaining sequence are copied through");
        assertEquals(List.of("Smith,", "Jones"), tokensOf(written.get(0)), "exited sequence kept as stored");
        assertEquals(List.of("Brown,", "Lee"), tokensOf(written.get(1)), "remaining sequences not re-tokenized");
        assertEquals(List.of("Young,", "Diaz"), tokensOf(written.get(2)));
    }

    @Test
    void freshPass__emptyOutputAllowed(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("the", "quick", "brown"), List.of("DT", "NN", "NN")));
        Path outputFile = tempDirectory.resolve("output.xml");
        Files.createFile(outputFile);
        assertEquals(0, Files.size(outputFile), "precondition: the output file starts empty");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerWith(tagging, terminal).review(inputFile, outputFile);
        }

        // ASSERT //
        List<TrainingSequence<String>> written = readOutput(outputFile);
        assertEquals(1, written.size(), "an existing empty output file is accepted and overwritten");
        assertEquals(List.of("the", "quick", "brown"), tokensOf(written.getFirst()));
    }

    @Test
    void invariant__outputCountAndOrderPreservedForMixedInput(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeMixedInput(tempDirectory);
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(accept("NN", "VB", "NN"));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerWith(tagging, terminal).review(inputFile, outputFile);
        }

        // ASSERT //
        assertEquals(1, tagging.presented.size(), "only the single misaligned sequence is presented");
        assertEquals(2, tagging.presented.getFirst().sequenceNumber(), "N reflects document-order position");
        assertEquals(4, tagging.presented.getFirst().totalSequences(), "M counts every input sequence");

        List<TrainingSequence<String>> written = readOutput(outputFile);
        assertEquals(4, written.size(), "output holds exactly one sequence per input sequence");
        assertEquals(List.of("the", "quick", "brown"), tokensOf(written.get(0)));
        assertEquals(List.of("Smith", ",", "Jones"), tokensOf(written.get(1)), "accepted sequence re-tokenized");
        assertEquals(List.of("what?"), tokensOf(written.get(2)), "untokenizable sequence kept as stored");
        assertEquals(List.of("a", "lazy", "dog"), tokensOf(written.get(3)));
    }

    @Test
    void misaligned__acceptWritesRetokenizedWithNewExcludedRuns(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("Smith,", "Jones"), List.of("NN", "NN")));
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(accept("NN", "VB", "NN"));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerWith(tagging, terminal).review(inputFile, outputFile);
        }

        // ASSERT //
        assertEquals(1, tagging.presented.size());
        assertEquals(List.of("Smith", ",", "Jones"), presentedTokens(tagging.presented.getFirst()));

        List<TrainingSequence<String>> written = readOutput(outputFile);
        assertEquals(1, written.size());
        assertEquals(
                List.of("Smith", ",", "Jones"),
                tokensOf(written.getFirst()),
                "tokens come from the new tokenizer"
        );
        assertEquals(List.of("NN", "VB", "NN"), tagsOf(written.getFirst()), "tags come from the scripted result");
        assertEquals(
                "Smith, Jones",
                written.getFirst().surface(),
                "the new tokenizer's excluded runs must reproduce the original surface"
        );
    }

    @Test
    void misaligned__skipKeepsOriginal(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("Smith,", "Jones"), List.of("NN", "NN")));
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(skip());

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerWith(tagging, terminal).review(inputFile, outputFile);
        }

        // ASSERT //
        assertEquals(1, tagging.presented.size());
        List<TrainingSequence<String>> written = readOutput(outputFile);
        assertEquals(1, written.size());
        assertEquals(List.of("Smith,", "Jones"), tokensOf(written.getFirst()), "SKIP keeps the original tokens");
        assertEquals(List.of("NN", "NN"), tagsOf(written.getFirst()), "SKIP keeps the original tags");
    }

    @Test
    void noTagger__startsAtStartingTag(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("Smith,", "Jones"), List.of("NN", "NN")));
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(accept("NN", "NN", "NN"));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerWith(tagging, terminal).review(inputFile, outputFile);
        }

        // ASSERT //
        AnnotatorSequence<String> presented = tagging.presented.getFirst();
        assertEquals(
                List.of("NN", "NN", "NN"),
                initialTagsOf(presented),
                "without a tagger every token starts at the provider's starting tag"
        );
    }

    private static List<String> presentedTokens(AnnotatorSequence<String> sequence) {
        return sequence.tokens().stream().map(AnnotatorToken::token).toList();
    }

    @Test
    void provenance__carriedOver(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Provenance provenance = Provenance.builder()
                .addSource(ProvenanceSource.builder("County & city portal").license("CC0").build())
                .notes("Tagged by hand.")
                .build();
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        Path inputFile = tempDirectory.resolve("input.xml");
        try (TrainingEntryWriter<String> writer = xml.writer(Files.newOutputStream(inputFile), provenance)) {
            writer.write(tagged(words(List.of("Smith,", "Jones"), List.of("NN", "NN"))));
        }
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(accept("NN", "VB", "NN"));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerWith(tagging, terminal).review(inputFile, outputFile);
        }

        // ASSERT //
        assertEquals(Optional.of(provenance), xml.readProvenance(outputFile));
        assertEquals(List.of("Smith", ",", "Jones"), tokensOf(readOutput(outputFile).getFirst()));
    }

    record ProvenanceInvalidThrowsBeforePromptParameters(String name, String body) {}

    static Stream<ProvenanceInvalidThrowsBeforePromptParameters> provenance__invalidThrowsBeforePrompt() {
        String header = "<crf:Provenance><crf:Notes>n</crf:Notes></crf:Provenance>";
        String sequence = "<crf:Sequence><NN>Smith,</NN></crf:Sequence>";
        return Stream.of(
                new ProvenanceInvalidThrowsBeforePromptParameters(
                        "malformed",
                        "<crf:Provenance><crf:Source/></crf:Provenance>" + sequence
                ),
                new ProvenanceInvalidThrowsBeforePromptParameters("misplaced", sequence + header),
                new ProvenanceInvalidThrowsBeforePromptParameters("second_header", header + header + sequence)
        );
    }

    @MethodSource
    @ParameterizedTest
    void provenance__invalidThrowsBeforePrompt(
            ProvenanceInvalidThrowsBeforePromptParameters parameters,
            @TempDir Path tempDirectory
    ) throws Exception {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("input.xml");
        Files.writeString(
                inputFile,
                "<crf:Collection xmlns:crf=\"https://coordinatekit.org/schema/crf/training-data\">" + parameters.body()
                        + "</crf:Collection>\n"
        );
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            RetokenizeReviewer<String> reviewer = reviewerWith(tagging, terminal);
            assertThrows(InvalidTrainingDataException.class, () -> reviewer.review(inputFile, outputFile));
        }

        // ASSERT //
        assertEquals(0, tagging.presented.size(), "nothing is prompted for an invalid header");
        assertFalse(Files.exists(outputFile), "no output file is created for an invalid header");
    }

    @Test
    void provenance__noneGained(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("the", "quick", "brown"), List.of("DT", "NN", "NN")));
        Path outputFile = tempDirectory.resolve("output.xml");

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerWith(new ScriptedTaggingInterface<>(), terminal).review(inputFile, outputFile);
        }

        // ASSERT //
        assertFalse(Files.readString(outputFile).contains("Provenance"));
    }

    record ReviewAlignmentInputFailureCopiesThroughParameters(
            String name,
            @Nullable String message,
            String expectedReason
    ) {}

    static Stream<ReviewAlignmentInputFailureCopiesThroughParameters> review__alignmentInputFailureCopiesThrough() {
        return Stream.of(
                new ReviewAlignmentInputFailureCopiesThroughParameters(
                        "with_message",
                        "the component rejected the sequence",
                        "the component rejected the sequence"
                ),
                new ReviewAlignmentInputFailureCopiesThroughParameters(
                        "without_message",
                        null,
                        ComponentInputException.class.getName()
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__alignmentInputFailureCopiesThrough(
            ReviewAlignmentInputFailureCopiesThroughParameters parameters,
            @TempDir Path tempDirectory
    ) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(
                tempDirectory,
                words(List.of("Smith,", "Jones"), List.of("NN", "NN")), // tokenizer rejects the comma
                words(List.of("Young.", "Diaz"), List.of("NN", "NN")) // comma-free; presented and re-tagged
        );
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(accept("DT", "NN", "NN"));
        ByteArrayOutputStream captured = new ByteArrayOutputStream();

        // ACT //
        try (Terminal terminal = capturingTerminal(captured)) {
            RetokenizeReviewer.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .taggingInterface(tagging)
                    .terminal(terminal)
                    .tokenizer(commaRejectingTokenizer(new ComponentInputException(parameters.message())))
                    .build()
                    .review(inputFile, outputFile);
            terminal.flush();
        }

        // ASSERT //
        assertUntokenizableWarning(
                captured.toString(StandardCharsets.UTF_8),
                1,
                "was copied through unchanged",
                parameters.expectedReason()
        );
        assertEquals(1, tagging.presented.size(), "only the comma-free sequence reaches presentation");
        assertEquals(
                List.of(List.of("Smith,", "Jones"), List.of("Young", ".", "Diaz")),
                readOutput(outputFile).stream().map(AnnotatorTestSupport::tokensOf).toList()
        );
    }

    record ReviewAlignmentOtherFailurePropagatesParameters(String name, RuntimeException failure) {}

    static Stream<ReviewAlignmentOtherFailurePropagatesParameters> review__alignmentOtherFailurePropagates() {
        return Stream.of(
                new ReviewAlignmentOtherFailurePropagatesParameters("unmarked", new IllegalStateException("a defect")),
                new ReviewAlignmentOtherFailurePropagatesParameters(
                        "configuration_failure",
                        new EmptyTagSetException("no tags")
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__alignmentOtherFailurePropagates(
            ReviewAlignmentOtherFailurePropagatesParameters parameters,
            @TempDir Path tempDirectory
    ) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("Smith,", "Jones"), List.of("NN", "NN")));
        Path outputFile = tempDirectory.resolve("output.xml");

        try (Terminal terminal = quietTerminal()) {
            RetokenizeReviewer<String> reviewer = RetokenizeReviewer.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .taggingInterface(new ScriptedTaggingInterface<>())
                    .terminal(terminal)
                    .tokenizer(throwingTokenizer(parameters.failure()))
                    .build();

            // ACT //
            RuntimeException thrown = assertThrows(
                    RuntimeException.class,
                    () -> reviewer.review(inputFile, outputFile)
            );

            // ASSERT //
            assertSame(parameters.failure(), thrown);
        }
    }

    static Stream<PreconditionParameters> review__preconditionException() {
        return Stream.of(
                new PreconditionParameters("existing_non_empty_output", false, true, "must be absent or empty"),
                new PreconditionParameters("input_equals_output", true, false, "must be different")
        );
    }

    @MethodSource
    @ParameterizedTest
    void review__preconditionException(PreconditionParameters parameters, @TempDir Path tempDirectory)
            throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("the", "quick", "brown"), List.of("DT", "NN", "NN")));
        Path outputFile;
        if (parameters.outputEqualsInput()) {
            outputFile = inputFile;
        } else if (parameters.preexistingOutput()) {
            outputFile = writeSequences(
                    tempDirectory.resolve("existing.xml"),
                    words(List.of("already", "here"), List.of("NN", "NN"))
            );
        } else {
            outputFile = tempDirectory.resolve("output.xml");
        }

        // ACT & ASSERT //
        try (Terminal terminal = quietTerminal()) {
            RetokenizeReviewer<String> reviewer = reviewerWith(new ScriptedTaggingInterface<>(), terminal);
            ReviewPreconditionException exception = assertThrows(
                    ReviewPreconditionException.class,
                    () -> reviewer.review(inputFile, outputFile)
            );
            assertMessageContains(exception, parameters.expectedSubstring());
        }
    }

    private static RetokenizeReviewer<String> reviewerWith(TaggingInterface<String> tagging, Terminal terminal) {
        return RetokenizeReviewer.<String>builder()
                .tagProvider(TAG_PROVIDER)
                .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                .taggingInterface(tagging)
                .terminal(terminal)
                .tokenizer(new PunctuationTokenizer())
                .build();
    }

    @Test
    void summary__reportsExitedEarlyCopy(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeThreeMisaligned(tempDirectory);
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(exit());
        ByteArrayOutputStream captured = new ByteArrayOutputStream();

        // ACT //
        try (Terminal terminal = capturingTerminal(captured)) {
            reviewerWith(tagging, terminal).review(inputFile, outputFile);
            terminal.flush();
        }

        // ASSERT //
        String output = captured.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("Reviewed 3 sequence(s):"), "summary header should report the total: " + output);
        assertTrue(
                output.contains("Exited early; copied 3 sequence(s) through unchanged."),
                "EXIT summary should report the copied count without an off-by-one: " + output
        );
    }

    @Test
    void summary__reportsPerStatusCounts(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeMixedInput(tempDirectory);
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(accept("NN", "VB", "NN"));
        ByteArrayOutputStream captured = new ByteArrayOutputStream();

        // ACT //
        try (Terminal terminal = capturingTerminal(captured)) {
            reviewerWith(tagging, terminal).review(inputFile, outputFile);
            terminal.flush();
        }

        // ASSERT //
        String output = captured.toString(StandardCharsets.UTF_8);
        assertTrue(
                output.contains("Reviewed 4 sequence(s): 2 aligned, 1 re-tagged, 0 skipped, 1 untokenizable."),
                "summary should report each per-status count: " + output
        );
    }

    @MethodSource("review__alignmentInputFailureCopiesThrough")
    @ParameterizedTest
    void tagger__inputFailureCopiesThrough(
            ReviewAlignmentInputFailureCopiesThroughParameters parameters,
            @TempDir Path tempDirectory
    ) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(
                tempDirectory,
                words(List.of("Smith,", "Jones"), List.of("NN", "NN")), // tagger tokenizer rejects the comma
                words(List.of("Young.", "Diaz"), List.of("NN", "NN")) // comma-free; presented and re-tagged
        );
        Path outputFile = tempDirectory.resolve("output.xml");
        FixedTagger tagger = new FixedTagger(
                Map.of(
                        "Smith, Jones",
                        List.of(Map.of("NN", 1.0)),
                        "Young. Diaz",
                        List.of(Map.of("NN", 1.0), Map.of("VB", 1.0), Map.of("DT", 1.0))
                ),
                commaRejectingTokenizer(new ComponentInputException(parameters.message()))
        );
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(accept("DT", "NN", "NN"));
        ByteArrayOutputStream captured = new ByteArrayOutputStream();

        // ACT //
        try (Terminal terminal = capturingTerminal(captured)) {
            RetokenizeReviewer.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .tagger(tagger)
                    .taggingInterface(tagging)
                    .terminal(terminal)
                    .tokenizer(new PunctuationTokenizer())
                    .build()
                    .review(inputFile, outputFile);
            terminal.flush();
        }

        // ASSERT //
        assertUntokenizableWarning(
                captured.toString(StandardCharsets.UTF_8),
                1,
                "was copied through unchanged",
                parameters.expectedReason()
        );
        assertEquals(1, tagging.presented.size(), "only the comma-free sequence reaches presentation");
        assertEquals(
                List.of(List.of("Smith,", "Jones"), List.of("Young", ".", "Diaz")),
                readOutput(outputFile).stream().map(AnnotatorTestSupport::tokensOf).toList()
        );
    }

    @MethodSource("review__alignmentOtherFailurePropagates")
    @ParameterizedTest
    void tagger__otherFailurePropagates(
            ReviewAlignmentOtherFailurePropagatesParameters parameters,
            @TempDir Path tempDirectory
    ) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("Smith,", "Jones"), List.of("NN", "NN")));
        Path outputFile = tempDirectory.resolve("output.xml");
        FixedTagger tagger = new FixedTagger(
                Map.of("Smith, Jones", List.of(Map.of("NN", 1.0))),
                throwingTokenizer(parameters.failure())
        );

        try (Terminal terminal = quietTerminal()) {
            RetokenizeReviewer<String> reviewer = RetokenizeReviewer.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .tagger(tagger)
                    .taggingInterface(new ScriptedTaggingInterface<>())
                    .terminal(terminal)
                    .tokenizer(new PunctuationTokenizer())
                    .build();

            // ACT //
            RuntimeException thrown = assertThrows(
                    RuntimeException.class,
                    () -> reviewer.review(inputFile, outputFile)
            );

            // ASSERT //
            assertSame(parameters.failure(), thrown);
        }
    }

    @Test
    void tagger__suggestsInitialTags(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("Smith,", "Jones"), List.of("NN", "NN")));
        Path outputFile = tempDirectory.resolve("output.xml");
        FixedTagger tagger = new FixedTagger(
                Map.of("Smith, Jones", List.of(Map.of("NN", 1.0), Map.of("VB", 1.0), Map.of("DT", 1.0)))
        );
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(accept("NN", "VB", "DT"));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            RetokenizeReviewer.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .tagger(tagger)
                    .taggingInterface(tagging)
                    .terminal(terminal)
                    .tokenizer(new PunctuationTokenizer())
                    .build()
                    .review(inputFile, outputFile);
        }

        // ASSERT //
        AnnotatorSequence<String> presented = tagging.presented.getFirst();
        assertEquals(
                List.of("Smith", ",", "Jones"),
                presentedTokens(presented),
                "tagger's tokenization drives presentation"
        );
        assertEquals(
                List.of("NN", "VB", "DT"),
                initialTagsOf(presented),
                "the tagger's suggested tags should surface to the tagging interface"
        );
    }

    @Test
    void tagger__tokenizationDisagreementFailsLoud(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        // The tagger tokenizes the surface whole (one token); the authority PunctuationTokenizer splits
        // it into three. Persisting must use the authority, so an ACCEPT carrying the tagger's one-token
        // count must fail loudly in toSegments rather than emit wrong-but-valid XML.
        Path inputFile = writeInput(tempDirectory, words(List.of("Smith,", "Jones"), List.of("NN", "NN")));
        Path outputFile = tempDirectory.resolve("output.xml");
        FixedTagger tagger = new FixedTagger(
                Map.of("Smith, Jones", List.of(Map.of("NN", 1.0))),
                wholeSurfaceTokenizer()
        );
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(accept("NN"));

        // ACT & ASSERT //
        try (Terminal terminal = quietTerminal()) {
            RetokenizeReviewer<String> reviewer = RetokenizeReviewer.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .tagger(tagger)
                    .taggingInterface(tagging)
                    .terminal(terminal)
                    .tokenizer(new PunctuationTokenizer())
                    .build();
            IllegalArgumentException exception = assertThrows(
                    IllegalArgumentException.class,
                    () -> reviewer.review(inputFile, outputFile)
            );
            assertMessageContains(exception, "one tag per token segment");
        }
    }

    @Test
    void tagger__untokenizableSurfaceCopiedThroughWithWarning(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        // Both sequences misalign under the authority PunctuationTokenizer. The tagger's own tokenizer
        // rejects the comma surface the authority accepts, so present()'s tag(surface) throws an
        // InvalidInputException; the sequence must be copied through with a warning rather than crash the
        // pass. The comma-free second sequence proves review continues.
        Path inputFile = writeInput(
                tempDirectory,
                words(List.of("Smith,", "Jones"), List.of("NN", "NN")), // tagger tokenizer rejects the comma
                words(List.of("Young.", "Diaz"), List.of("NN", "NN")) // comma-free; presented and re-tagged
        );
        Path outputFile = tempDirectory.resolve("output.xml");
        FixedTagger tagger = new FixedTagger(
                Map.of(
                        "Smith, Jones",
                        List.of(Map.of("NN", 1.0)),
                        "Young. Diaz",
                        List.of(Map.of("NN", 1.0), Map.of("VB", 1.0), Map.of("DT", 1.0))
                ),
                commaRejectingTokenizer(
                        new InvalidInputException(
                                "Smith, Jones",
                                "the tagger tokenizer rejected an unsupported ',' character"
                        )
                )
        );
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(accept("DT", "NN", "NN"));
        ByteArrayOutputStream captured = new ByteArrayOutputStream();

        // ACT //
        try (Terminal terminal = capturingTerminal(captured)) {
            RetokenizeReviewer.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .tagger(tagger)
                    .taggingInterface(tagging)
                    .terminal(terminal)
                    .tokenizer(new PunctuationTokenizer())
                    .build()
                    .review(inputFile, outputFile);
            terminal.flush();
        }

        // ASSERT //
        assertEquals(1, tagging.presented.size(), "only the comma-free sequence reaches presentation");
        List<TrainingSequence<String>> written = readOutput(outputFile);
        assertEquals(2, written.size(), "every input sequence is written exactly once");
        assertEquals(
                List.of("Smith,", "Jones"),
                tokensOf(written.get(0)),
                "the sequence the tagger could not tokenize is copied through unchanged"
        );
        assertEquals(
                List.of("Young", ".", "Diaz"),
                tokensOf(written.get(1)),
                "the following sequence is still re-tokenized and re-tagged"
        );
        assertEquals(List.of("DT", "NN", "NN"), tagsOf(written.get(1)));

        String output = captured.toString(StandardCharsets.UTF_8);
        assertTrue(
                output.contains("1 untokenizable"),
                "the summary must count the sequence as untokenizable: " + output
        );
        assertUntokenizableWarning(
                output,
                1,
                "was copied through unchanged",
                "the tagger tokenizer rejected an unsupported ',' character"
        );
    }

    private static Tokenizer throwingTokenizer(RuntimeException failure) {
        return input -> {
            throw failure;
        };
    }

    @Test
    void untagged__copiedThroughUnseenAndLeftOutOfSummary(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE // the tokenizer would reject "what?" with a warning if it were ever given it
        Path inputFile = writeEntries(
                tempDirectory.resolve("input.xml"),
                List.of(
                        untagged("Brown, Lee N/A"),
                        tagged(words(List.of("Smith,", "Jones"), List.of("NN", "NN"))),
                        untagged("what?"),
                        tagged(words(List.of("the", "fox"), List.of("DT", "NN"))),
                        tagged(words(List.of("Young,", "Diaz"), List.of("NN", "NN"))),
                        untagged(""),
                        tagged(words(List.of("a", "dog"), List.of("DT", "NN")))
                )
        );
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.add(accept("NN", "VB", "NN"));
        tagging.results.add(exit());
        ByteArrayOutputStream captured = new ByteArrayOutputStream();

        // ACT //
        try (Terminal terminal = capturingTerminal(captured)) {
            reviewerWith(tagging, terminal).review(inputFile, outputFile);
            terminal.flush();
        }

        // ASSERT //
        assertEquals(
                List.of(
                        "untagged:Brown, Lee N/A",
                        "tagged:Smith, Jones",
                        "untagged:what?",
                        "tagged:the fox",
                        "tagged:Young, Diaz",
                        "untagged:",
                        "tagged:a dog"
                ),
                describe(outputFile)
        );
        assertEquals(List.of(2, 5), tagging.presented.stream().map(AnnotatorSequence::sequenceNumber).toList());
        assertEquals(List.of(7, 7), tagging.presented.stream().map(AnnotatorSequence::totalSequences).toList());
        assertEquals(
                "Reviewed 4 sequence(s): 1 aligned, 1 re-tagged, 0 skipped, 0 untokenizable. Exited early;"
                        + " copied 2 sequence(s) through unchanged." + System.lineSeparator(),
                captured.toString(StandardCharsets.UTF_8)
        );
    }

    @Test
    void untokenizable__copiedThroughWithWarning(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("what?"), List.of("NN")));
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        ByteArrayOutputStream captured = new ByteArrayOutputStream();

        // ACT //
        try (Terminal terminal = capturingTerminal(captured)) {
            reviewerWith(tagging, terminal).review(inputFile, outputFile);
            terminal.flush();
        }

        // ASSERT //
        assertEquals(0, tagging.presented.size(), "untokenizable sequences are never presented");
        List<TrainingSequence<String>> written = readOutput(outputFile);
        assertEquals(1, written.size());
        assertEquals(List.of("what?"), tokensOf(written.getFirst()), "untokenizable sequence copied through unchanged");

        String output = captured.toString(StandardCharsets.UTF_8);
        assertUntokenizableWarning(
                output,
                1,
                "was copied through unchanged",
                "The input string contains an unsupported '?' character"
        );
    }

    @Test
    void untokenizable__sequenceWithNoTokensCopiedThroughWithWarning(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeInput(tempDirectory, words(List.of("---"), List.of("NN")));
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        ByteArrayOutputStream captured = new ByteArrayOutputStream();

        // ACT //
        try (Terminal terminal = capturingTerminal(captured)) {
            RetokenizeReviewer.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .taggingInterface(tagging)
                    .terminal(terminal)
                    .tokenizer(input -> new Tokenization(List.of(Segments.excluded(input))))
                    .build()
                    .review(inputFile, outputFile);
            terminal.flush();
        }

        // ASSERT //
        assertUntokenizableWarning(
                captured.toString(StandardCharsets.UTF_8),
                1,
                "was copied through unchanged",
                "The tokenizer found no tokens."
        );
        assertEquals(
                List.of(List.of("---")),
                readOutput(outputFile).stream().map(AnnotatorTestSupport::tokensOf).toList()
        );
    }

    /**
     * A tokenizer that emits the whole surface as a single token, to force a token-count disagreement.
     */
    private static Tokenizer wholeSurfaceTokenizer() {
        return input -> new Tokenization(List.of(Segments.token(input)));
    }

    /** Writes the four-sequence aligned / misaligned->accept / untokenizable / aligned fixture. */
    private static Path writeMixedInput(Path tempDirectory) throws IOException {
        return writeInput(
                tempDirectory,
                words(List.of("the", "quick", "brown"), List.of("DT", "NN", "NN")), // aligned
                words(List.of("Smith,", "Jones"), List.of("NN", "NN")), // misaligned -> accept
                words(List.of("what?"), List.of("NN")), // untokenizable
                words(List.of("a", "lazy", "dog"), List.of("DT", "NN", "NN")) // aligned
        );
    }

    /** Writes three sequences that all misalign under {@link PunctuationTokenizer}. */
    private static Path writeThreeMisaligned(Path tempDirectory) throws IOException {
        return writeInput(
                tempDirectory,
                words(List.of("Smith,", "Jones"), List.of("NN", "NN")),
                words(List.of("Brown,", "Lee"), List.of("NN", "NN")),
                words(List.of("Young,", "Diaz"), List.of("NN", "NN"))
        );
    }
}
