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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.ActionsTaggingInterface;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.Answer;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.ComponentInputException;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.FixedTagger;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.PunctuationTokenizer;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.ScriptedTaggingInterface;
import org.coordinatekit.crf.core.StringTagProvider;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.feature.FeatureExtractor;
import org.coordinatekit.crf.core.io.EmptyTagSetException;
import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.io.TrainingDataAppender;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.preprocessing.Segments;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.preprocessing.Tokenizer;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.coordinatekit.crf.core.tag.TaggedSequence;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.coordinatekit.crf.core.tag.TaggedTokenizations;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.accept;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.describe;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.exit;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.initialTagsOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.readOutput;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.scoreMap;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.skip;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.taggerOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.taggerWithTagNames;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.annotator.TaggingAction.changeTag;
import static org.coordinatekit.crf.annotator.TaggingAction.editText;
import static org.coordinatekit.crf.annotator.TaggingAction.undo;
import static org.coordinatekit.crf.core.align.AlignmentModels.exactMatchStrategy;
import static org.coordinatekit.crf.core.feature.Feature.createFeature;
import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AnnotationSessionTest {
    /** The line format, with a writer that cannot store the text {@code unstorable}. */
    private record RejectingFormat(String unstorable, InvalidTrainingDataException failure)
            implements TrainingDataAppender<String>, TrainingDataReader<String> {
        @Override
        public TrainingEntryWriter<String> appendingWriter(Path output) throws IOException {
            TrainingEntryWriter<String> writer = new LineTrainingData().appendingWriter(output);
            return new TrainingEntryWriter<>() {
                @Override
                public void close() throws IOException {
                    writer.close();
                }

                @Override
                public void flush() throws IOException {
                    writer.flush();
                }

                @Override
                public void write(TrainingEntry<String> entry) throws IOException {
                    if (entry.surface().equals(unstorable)) {
                        throw failure;
                    }
                    writer.write(entry);
                }
            };
        }

        @Override
        public Stream<TrainingEntry<String>> readEntries(InputStream input) throws IOException {
            return new LineTrainingData().readEntries(input);
        }

        @Override
        public void recover(Path output) throws IOException {
            new LineTrainingData().recover(output);
        }
    }

    @TempDir
    Path directory;

    private final List<String> failures = new ArrayList<>();
    private final ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
    private final ScriptedTaggingInterface<String> taggingInterface = new ScriptedTaggingInterface<>();

    private AnnotationSession.Builder<String> builder() {
        return AnnotationSession.<String>builder()
                .tagProvider(TAG_PROVIDER)
                .tokenizer(new PunctuationTokenizer())
                .filter(AnnotationSessionTest::rule)
                .taggingInterface(taggingInterface);
    }

    record BuilderExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    @SuppressWarnings({"DataFlowIssue", "NullAway"})
    static Stream<BuilderExceptionParameters> builder__exception() {
        return Stream.of(
                new BuilderExceptionParameters(
                        "missing_tag_provider",
                        () -> AnnotationSession.<String>builder().build(),
                        IllegalStateException.class,
                        "tagProvider must be set"
                ),
                new BuilderExceptionParameters(
                        "missing_tokenizer",
                        () -> AnnotationSession.<String>builder().tagProvider(TAG_PROVIDER).build(),
                        IllegalStateException.class,
                        "tokenizer must be set"
                ),
                new BuilderExceptionParameters(
                        "missing_filter",
                        () -> AnnotationSession.<String>builder()
                                .tagProvider(TAG_PROVIDER)
                                .tokenizer(new WhitespaceTokenizer())
                                .build(),
                        IllegalStateException.class,
                        "filter must be set"
                ),
                new BuilderExceptionParameters(
                        "missing_tagging_interface",
                        () -> AnnotationSession.<String>builder()
                                .tagProvider(TAG_PROVIDER)
                                .tokenizer(new WhitespaceTokenizer())
                                .filter(EntryFilters.all())
                                .build(),
                        IllegalStateException.class,
                        "taggingInterface must be set"
                ),
                new BuilderExceptionParameters(
                        "null_filter",
                        () -> AnnotationSession.<String>builder().filter(null),
                        NullPointerException.class,
                        "filter must not be null"
                ),
                new BuilderExceptionParameters(
                        "null_tagging_interface",
                        () -> AnnotationSession.<String>builder().taggingInterface(null),
                        NullPointerException.class,
                        "taggingInterface must not be null"
                ),
                new BuilderExceptionParameters(
                        "null_tag_provider",
                        () -> AnnotationSession.<String>builder().tagProvider(null),
                        NullPointerException.class,
                        "tagProvider must not be null"
                ),
                new BuilderExceptionParameters(
                        "null_tokenizer",
                        () -> AnnotationSession.<String>builder().tokenizer(null),
                        NullPointerException.class,
                        "tokenizer must not be null"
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

    @Test
    void builder__rejectsEmptyTagSet() {
        // ARRANGE //
        AnnotationSession.Builder<String> builder = AnnotationSession.<String>builder()
                .tagProvider(new StringTagProvider(Set.of(), "NN"))
                .tokenizer(new WhitespaceTokenizer())
                .filter(EntryFilters.all())
                .taggingInterface(taggingInterface);

        // ACT + ASSERT //
        assertThrows(EmptyTagSetException.class, builder::build);
    }

    /** Returns a tokenizer that throws {@code failure} for {@code text} and splits every other text. */
    private static Tokenizer failingOn(String text, RuntimeException failure) {
        return input -> {
            if (input.equals(text)) {
                throw failure;
            }
            return new PunctuationTokenizer().tokenize(input);
        };
    }

    private static List<Set<Feature>> features(String... names) {
        return Stream.of(names).map(name -> Set.of(createFeature(name))).toList();
    }

    private SessionFiles<String> files(List<TrainingEntry<String>> entries) throws IOException {
        Path input = directory.resolve("input.lines");
        try (var writer = new LineTrainingData().appendingWriter(input)) {
            for (TrainingEntry<String> entry : entries) {
                writer.write(entry);
            }
        }
        return new SessionFiles<>(input, new LineTrainingData(), outputFile(), new LineTrainingData());
    }

    private static List<TrainingEntry<String>> lines(String... surfaces) {
        return Stream.of(surfaces).map(TrainingEntry::<String>untagged).toList();
    }

    private Path outputFile() {
        return directory.resolve("output.lines");
    }

    private List<SessionProgress> presentedProgress() {
        return List.copyOf(taggingInterface.presentedProgress);
    }

    private List<String> presentedSurfaces() {
        return taggingInterface.presented.stream().map(AnnotatorSequence::surface).toList();
    }

    /** Returns the progress with its values in the order the header shows them. */
    private static SessionProgress progress(
            int sequenceNumber,
            int totalSequences,
            int accepted,
            int skipped,
            int left
    ) {
        return SessionProgress.builder()
                .accepted(accepted)
                .left(left)
                .position(sequenceNumber, totalSequences)
                .skipped(skipped)
                .build();
    }

    /**
     * The rule of the run tests: an entry that starts with {@code pass} is passed over, one that holds
     * {@code !} fails the rule, and every other one is selected. {@link PunctuationTokenizer} fails to
     * prepare one that holds {@code ?}.
     */
    private static boolean rule(TrainingEntry<String> entry) {
        if (entry.surface().contains("!")) {
            throw new ComponentInputException("rejected by the rule");
        }
        return !entry.surface().startsWith("pass");
    }

    private SessionSummary run(AnnotationSession<String> session, SessionFiles<String> files) throws IOException {
        return session
                .run(files, files.check(), (sequenceNumber, reason) -> failures.add(sequenceNumber + ": " + reason));
    }

    record RunParameters(
            String name,
            List<String> surfaces,
            @Nullable String existingOutput,
            List<Answer<String>> answers,
            List<String> expectedOutput,
            SessionSummary expectedSummary,
            List<Integer> expectedFailures,
            List<String> expectedResumedOutput,
            List<String> expectedResumedSurfaces,
            List<Integer> expectedResumedFailures
    ) {}

    static Stream<RunParameters> run() {
        String rejected = "b!";
        String unpreparable = "b?";
        return Stream.of(
                new RunParameters(
                        "accept_every_sequence",
                        List.of("a", "b"),
                        null,
                        List.of(accept("NN"), accept("VB")),
                        List.of("tagged:a", "tagged:b"),
                        new SessionSummary(2, 1, 0, 0, 2, 0, 2, 0),
                        List.of(),
                        List.of("tagged:a", "tagged:b"),
                        List.of(),
                        List.of()
                ),
                new RunParameters(
                        "skip",
                        List.of("a", "b"),
                        null,
                        List.of(skip(), accept("NN")),
                        List.of("untagged:a", "tagged:b"),
                        new SessionSummary(1, 0, 0, 0, 2, 1, 2, 0),
                        List.of(),
                        List.of("untagged:a", "tagged:b"),
                        List.of(),
                        List.of()
                ),
                new RunParameters(
                        "exit_on_the_first_sequence",
                        List.of("a", "b"),
                        null,
                        List.of(exit()),
                        List.of(),
                        new SessionSummary(0, 0, 0, 0, 0, 0, 2, 0),
                        List.of(),
                        List.of("untagged:a", "untagged:b"),
                        List.of("a", "b"),
                        List.of()
                ),
                new RunParameters(
                        "exit_on_a_later_sequence",
                        List.of("a", "b", "c"),
                        null,
                        List.of(accept("NN"), exit()),
                        List.of("tagged:a"),
                        new SessionSummary(1, 0, 0, 0, 1, 0, 3, 0),
                        List.of(),
                        List.of("tagged:a", "untagged:b", "untagged:c"),
                        List.of("b", "c"),
                        List.of()
                ),
                new RunParameters(
                        "pass_over",
                        List.of("pass1", "a", "pass2"),
                        null,
                        List.of(accept("NN")),
                        List.of("untagged:pass1", "tagged:a", "untagged:pass2"),
                        new SessionSummary(1, 0, 0, 2, 3, 0, 3, 0),
                        List.of(),
                        List.of("untagged:pass1", "tagged:a", "untagged:pass2"),
                        List.of(),
                        List.of()
                ),
                new RunParameters(
                        "rule_fails_in_the_middle",
                        List.of("a", rejected, "c"),
                        null,
                        List.of(accept("NN"), accept("NN")),
                        List.of("tagged:a", "untagged:b!", "tagged:c"),
                        new SessionSummary(2, 0, 1, 0, 3, 0, 3, 0),
                        List.of(2),
                        List.of("tagged:a", "untagged:b!", "tagged:c"),
                        List.of(),
                        List.of()
                ),
                new RunParameters(
                        "rule_fails_at_the_end",
                        List.of("a", rejected),
                        null,
                        List.of(accept("NN")),
                        List.of("tagged:a"),
                        new SessionSummary(1, 0, 1, 0, 1, 0, 2, 1),
                        List.of(2),
                        List.of("tagged:a"),
                        List.of(),
                        List.of(2)
                ),
                new RunParameters(
                        "rule_fails_on_every_sequence",
                        List.of("a!", rejected),
                        null,
                        List.of(),
                        List.of(),
                        new SessionSummary(0, 0, 2, 0, 0, 0, 2, 2),
                        List.of(1, 2),
                        List.of(),
                        List.of(),
                        List.of(1, 2)
                ),
                new RunParameters(
                        "preparing_fails_in_the_middle",
                        List.of("a", unpreparable, "c"),
                        null,
                        List.of(accept("NN"), accept("NN")),
                        List.of("tagged:a", "untagged:b?", "tagged:c"),
                        new SessionSummary(2, 0, 1, 0, 3, 0, 3, 0),
                        List.of(2),
                        List.of("tagged:a", "untagged:b?", "tagged:c"),
                        List.of(),
                        List.of()
                ),
                new RunParameters(
                        "preparing_fails_at_the_end",
                        List.of("a", unpreparable),
                        null,
                        List.of(accept("NN")),
                        List.of("tagged:a"),
                        new SessionSummary(1, 0, 1, 0, 1, 0, 2, 1),
                        List.of(2),
                        List.of("tagged:a"),
                        List.of(),
                        List.of(2)
                ),
                new RunParameters(
                        "preparing_fails_on_every_sequence",
                        List.of("a?", unpreparable),
                        null,
                        List.of(),
                        List.of(),
                        new SessionSummary(0, 0, 2, 0, 0, 0, 2, 2),
                        List.of(1, 2),
                        List.of(),
                        List.of(),
                        List.of(1, 2)
                ),
                new RunParameters(
                        "passed_over_entry_settles_a_failure",
                        List.of(unpreparable, "pass"),
                        null,
                        List.of(),
                        List.of("untagged:b?", "untagged:pass"),
                        new SessionSummary(0, 0, 1, 1, 2, 0, 2, 0),
                        List.of(1),
                        List.of("untagged:b?", "untagged:pass"),
                        List.of(),
                        List.of()
                ),
                new RunParameters(
                        "exit_settles_an_earlier_failure",
                        List.of(unpreparable, "c"),
                        null,
                        List.of(exit()),
                        List.of("untagged:b?"),
                        new SessionSummary(0, 0, 1, 0, 1, 0, 2, 0),
                        List.of(1),
                        List.of("untagged:b?", "untagged:c"),
                        List.of("c"),
                        List.of()
                ),
                new RunParameters(
                        "settled_failure_is_not_reported_again",
                        List.of(rejected, unpreparable, "c"),
                        "=b%21\n=b%3F\n",
                        List.of(exit()),
                        List.of("untagged:b!", "untagged:b?"),
                        new SessionSummary(0, 0, 0, 0, 2, 0, 3, 0),
                        List.of(),
                        List.of("untagged:b!", "untagged:b?", "untagged:c"),
                        List.of("c"),
                        List.of()
                ),
                new RunParameters(
                        "output_cut_off_in_its_last_entry",
                        List.of("a", "b"),
                        "=a\nNN=b",
                        List.of(accept("VB")),
                        List.of("untagged:a", "tagged:b"),
                        new SessionSummary(1, 1, 0, 0, 2, 0, 2, 0),
                        List.of(),
                        List.of("untagged:a", "tagged:b"),
                        List.of(),
                        List.of()
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void run(RunParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines(parameters.surfaces().toArray(String[]::new)));
        String existingOutput = parameters.existingOutput();
        if (existingOutput != null) {
            Files.writeString(outputFile(), existingOutput);
        }
        taggingInterface.results.addAll(parameters.answers());
        AnnotationSession<String> session = builder().build();

        // ACT //
        SessionSummary summary = run(session, files);

        // ASSERT //
        assertEquals(parameters.expectedSummary(), summary);
        assertEquals(parameters.expectedOutput(), describe(outputFile(), new LineTrainingData()));
        assertEquals(parameters.expectedFailures(), takeFailedSequenceNumbers());

        // ACT //
        taggingInterface.presented.clear();
        parameters.surfaces().forEach(unused -> taggingInterface.results.add(skip()));
        run(session, files);

        // ASSERT //
        assertEquals(parameters.expectedResumedOutput(), describe(outputFile(), new LineTrainingData()));
        assertEquals(parameters.expectedResumedSurfaces(), presentedSurfaces());
        assertEquals(parameters.expectedResumedFailures(), takeFailedSequenceNumbers());
    }

    @Test
    void run__completeOutputPresentsNothingAndAsksTheRuleNothing() throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a", "b"));
        Files.writeString(outputFile(), "=a\n=b\n");
        AnnotationSession<String> session = builder().filter(entry -> {
            throw new AssertionError("the rule was asked about " + entry.surface());
        }).build();

        // ACT //
        SessionSummary summary = run(session, files);

        // ASSERT //
        assertEquals(new SessionSummary(0, 0, 0, 0, 2, 0, 2, 0), summary);
        assertEquals(List.of(), presentedSurfaces());
        assertEquals("=a\n=b\n", Files.readString(outputFile()));
    }

    record EditChangedParameters(String name, List<TaggingAction<String>> actions, int expectedChanged) {}

    static Stream<EditChangedParameters> run__countsAnEditAsChanged() {
        return Stream.of(
                new EditChangedParameters("edited_text", List.of(editText("c"), TaggingAction.accept()), 1),
                new EditChangedParameters("edited_spacing", List.of(editText("a "), TaggingAction.accept()), 1),
                new EditChangedParameters("edit_undone", List.of(editText("c"), undo(), TaggingAction.accept()), 0),
                new EditChangedParameters(
                        "edited_back_to_the_first_text",
                        List.of(editText("c"), editText("a"), TaggingAction.accept()),
                        0
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__countsAnEditAsChanged(EditChangedParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a"));
        AnnotationSession<String> session = builder()
                .taggingInterface(new ActionsTaggingInterface(parameters.actions()))
                .build();

        // ACT //
        SessionSummary summary = run(session, files);

        // ASSERT //
        assertEquals(1, summary.accepted());
        assertEquals(parameters.expectedChanged(), summary.changed());
    }

    record ChangedParameters(String name, Answer<String> answer, int expectedChanged) {}

    static Stream<ChangedParameters> run__countsChangedAgainstTheInitialTags() {
        return Stream.of(
                new ChangedParameters("accepted_as_shown", accept("VB"), 0),
                new ChangedParameters("accepted_with_another_tag", accept("NN"), 1)
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__countsChangedAgainstTheInitialTags(ChangedParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(List.of(tagged(words(List.of("a"), List.of("VB")))));
        taggingInterface.results.add(parameters.answer());

        // ACT //
        SessionSummary summary = run(builder().build(), files);

        // ASSERT //
        assertEquals(1, summary.accepted());
        assertEquals(parameters.expectedChanged(), summary.changed());
    }

    @Test
    void run__doubtfulRuleMismatchInALateSequenceLeavesNoOutput() throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(
                List.of(
                        tagged(words(List.of("a", "fox"), List.of("DT", "VB"))),
                        tagged(words(List.of("Smith,"), List.of("NN")))
                )
        );
        CrfTagger<String> tagger = new FixedTagger(
                Map.of(
                        "a fox",
                        List.of(scoreMap("DT", 0.9, "NN", 0.1), scoreMap("NN", 0.9, "VB", 0.1)),
                        "Smith,",
                        List.of(Map.of("NN", 1.0), Map.of("NN", 1.0))
                )
        );
        AnnotationSession<String> session = builder().tagger(tagger)
                .filter(EntryFilters.doubtful(tagger, 0.80))
                .build();

        // ACT //
        TokenMismatchException exception = assertThrows(TokenMismatchException.class, () -> run(session, files));

        // ASSERT //
        assertEquals(
                "The model splits the stored sequence `Smith,` into other tokens, first at token 1."
                        + " Stored: `Smith,`. Model: `Smith`. Retokenize the file first.",
                exception.getMessage()
        );
        assertEquals(List.of(), taggingInterface.presented);
        assertFalse(Files.exists(outputFile()));
    }

    @Test
    void run__doubtfulRulePresentsStoredTagsThatTheModelFindsUnlikely() throws IOException {
        // ARRANGE //
        SessionFiles<String> lineFiles = files(
                List.of(
                        tagged(words(List.of("the", "dog"), List.of("DT", "NN"))),
                        tagged(words(List.of("what?"), List.of("VB"))),
                        untagged("Brown, Lee"),
                        tagged(words(List.of("a", "fox"), List.of("DT", "VB")))
                )
        );
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        Path output = directory.resolve("output.xml");
        SessionFiles<String> files = new SessionFiles<>(lineFiles.input(), new LineTrainingData(), output, xml);
        // The tokenizer rejects "what?" before its scores are used, and the skipped entry has none.
        CrfTagger<String> tagger = new FixedTagger(
                Map.of(
                        "the dog",
                        List.of(scoreMap("DT", 0.9, "NN", 0.1), scoreMap("NN", 0.9, "VB", 0.1)),
                        "what?",
                        List.of(),
                        "a fox",
                        List.of(scoreMap("DT", 0.9, "NN", 0.1), scoreMap("NN", 0.9, "VB", 0.1))
                )
        );
        taggingInterface.results.add(accept("DT", "NN"));
        AnnotationSession<String> session = builder().tagger(tagger)
                .filter(EntryFilters.doubtful(tagger, 0.80))
                .build();

        // ACT //
        SessionSummary summary = run(session, files);

        // ASSERT //
        assertEquals(new SessionSummary(1, 1, 1, 2, 4, 0, 4, 0), summary);
        assertEquals(List.of(4), presentedProgress().stream().map(SessionProgress::sequenceNumber).toList());
        assertEquals(List.of("DT", "VB"), initialTagsOf(taggingInterface.presented.getFirst()));
        assertEquals(
                List.of(
                        "2: The input sequence `what?` is invalid with the following reason: `The input string contains"
                                + " an unsupported '?' character`."
                ),
                failures
        );
        assertEquals(
                List.of("tagged:the dog", "untagged:what?", "untagged:Brown, Lee", "tagged:a fox"),
                describe(output)
        );
        assertEquals(
                List.of(List.of("DT", "NN"), List.of("DT", "NN")),
                readOutput(output).stream().map(AnnotatorTestSupport::tagsOf).toList()
        );
    }

    record ExtractsDisplayFeaturesParameters(
            String name,
            UnaryOperator<AnnotationSession.Builder<String>> configure,
            boolean expectedKeyAvailable,
            List<Set<Feature>> expectedFeatures,
            boolean expectedVerboseAvailable,
            List<Set<Feature>> expectedVerboseFeatures
    ) {}

    static Stream<ExtractsDisplayFeaturesParameters> run__extractsDisplayFeatures() {
        FeatureExtractor key = (sequence, position) -> Set.of(createFeature("KEY_" + sequence.get(position).token()));
        FeatureExtractor verbose = (sequence, position) -> Set
                .of(createFeature("VERBOSE_" + sequence.get(position).token()));
        FeatureExtractor positionAndNextToken = (sequence, position) -> {
            String next = position + 1 < sequence.size() ? "NEXT_" + sequence.get(position + 1).token() : "END";
            return Set.of(createFeature(position + ":" + next));
        };
        List<Set<Feature>> none = List.of(Set.of(), Set.of(), Set.of());
        List<Set<Feature>> keys = features("KEY_the", "KEY_quick", "KEY_brown");
        List<Set<Feature>> verboseKeys = features("VERBOSE_the", "VERBOSE_quick", "VERBOSE_brown");
        List<Set<Feature>> embedded = features("embedded1", "embedded2", "embedded3");
        CrfTagger<String> tagger = taggerWithFeatures(embedded);
        return Stream.of(
                new ExtractsDisplayFeaturesParameters(
                        "no_feature_sources",
                        builder -> builder,
                        false,
                        none,
                        false,
                        none
                ),
                new ExtractsDisplayFeaturesParameters(
                        "key_extractor_alone",
                        builder -> builder.featureExtractor(key),
                        true,
                        keys,
                        false,
                        none
                ),
                new ExtractsDisplayFeaturesParameters(
                        "key_extractor_sees_the_whole_sequence_and_positions",
                        builder -> builder.featureExtractor(positionAndNextToken),
                        true,
                        features("0:NEXT_quick", "1:NEXT_brown", "2:END"),
                        false,
                        none
                ),
                new ExtractsDisplayFeaturesParameters(
                        "verbose_extractor_alone",
                        builder -> builder.verboseFeatureExtractor(verbose),
                        false,
                        none,
                        true,
                        verboseKeys
                ),
                new ExtractsDisplayFeaturesParameters(
                        "key_and_verbose_extractors",
                        builder -> builder.featureExtractor(key).verboseFeatureExtractor(verbose),
                        true,
                        keys,
                        true,
                        verboseKeys
                ),
                new ExtractsDisplayFeaturesParameters(
                        "tagger_features_fill_the_verbose_view",
                        builder -> builder.tagger(tagger),
                        false,
                        none,
                        true,
                        embedded
                ),
                new ExtractsDisplayFeaturesParameters(
                        "key_extractor_keeps_the_tagger_features",
                        builder -> builder.featureExtractor(key).tagger(tagger),
                        true,
                        keys,
                        true,
                        embedded
                ),
                new ExtractsDisplayFeaturesParameters(
                        "verbose_extractor_overrides_the_tagger_features",
                        builder -> builder.featureExtractor(key).tagger(tagger).verboseFeatureExtractor(verbose),
                        true,
                        keys,
                        true,
                        verboseKeys
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__extractsDisplayFeatures(ExtractsDisplayFeaturesParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("the quick brown"));
        taggingInterface.results.add(skip());

        // ACT //
        run(parameters.configure().apply(builder()).build(), files);

        // ASSERT //
        AnnotatorSequence<String> presented = taggingInterface.presented.getFirst();
        assertEquals(parameters.expectedKeyAvailable(), presented.featureAvailability().keyAvailable());
        assertEquals(parameters.expectedFeatures(), presented.tokens().stream().map(AnnotatorToken::features).toList());
        assertEquals(parameters.expectedVerboseAvailable(), presented.featureAvailability().verboseAvailable());
        assertEquals(
                parameters.expectedVerboseFeatures(),
                presented.tokens().stream().map(AnnotatorToken::verboseFeatures).toList()
        );
    }

    record FailedWriteParameters(
            String name,
            List<String> surfaces,
            List<Answer<String>> answers,
            String unstorable,
            List<Integer> expectedFailures
    ) {}

    static Stream<FailedWriteParameters> run__failedWritePropagates() {
        return Stream.of(
                new FailedWriteParameters(
                        "accepted",
                        List.of("a", "b", "c"),
                        List.of(accept("NN"), accept("NN")),
                        "b",
                        List.of()
                ),
                new FailedWriteParameters(
                        "skipped",
                        List.of("a", "b", "c"),
                        List.of(accept("NN"), skip()),
                        "b",
                        List.of()
                ),
                new FailedWriteParameters(
                        "passed_over",
                        List.of("a", "pass", "c"),
                        List.of(accept("NN")),
                        "pass",
                        List.of()
                ),
                // The one failure reported is that of preparing the entry, not that of writing it.
                new FailedWriteParameters("held", List.of("a", "b?", "c"), List.of(accept("NN")), "b?", List.of(2))
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__failedWritePropagates(FailedWriteParameters parameters) throws IOException {
        // ARRANGE //
        files(lines(parameters.surfaces().toArray(String[]::new)));
        InvalidTrainingDataException failure = new InvalidTrainingDataException("The text cannot be stored.");
        SessionFiles<String> files = new SessionFiles<>(
                directory.resolve("input.lines"),
                new LineTrainingData(),
                outputFile(),
                new RejectingFormat(parameters.unstorable(), failure)
        );
        taggingInterface.results.addAll(parameters.answers());
        AnnotationSession<String> session = builder().build();

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> run(session, files)
        );

        // ASSERT //
        assertEquals(failure, exception);
        assertEquals(parameters.expectedFailures(), takeFailedSequenceNumbers());
        assertEquals(List.of("tagged:a"), describe(outputFile(), new LineTrainingData()));
    }

    record FailureReasonParameters(String name, RuntimeException failure, String expectedReason) {}

    static Stream<FailureReasonParameters> run__failureReason() {
        return Stream.of(
                new FailureReasonParameters("message", new ComponentInputException("bad line"), "bad line"),
                new FailureReasonParameters(
                        "line_breaks_collapsed",
                        new ComponentInputException("first\r\n\nsecond\nthird"),
                        "first second third"
                ),
                new FailureReasonParameters(
                        "no_message",
                        new ComponentInputException(null),
                        ComponentInputException.class.getName()
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__failureReason(FailureReasonParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a"));
        AnnotationSession<String> session = builder().filter(entry -> {
            throw parameters.failure();
        }).build();

        // ACT //
        run(session, files);

        // ASSERT //
        assertEquals(List.of("1: " + parameters.expectedReason()), failures);
    }

    record FatalEditFailureParameters(
            String name,
            UnaryOperator<AnnotationSession.Builder<String>> configure,
            Class<? extends RuntimeException> expectedClass
    ) {}

    static Stream<FatalEditFailureParameters> run__fatalEditFailure() {
        CrfTagger<String> whitespaceTagger = new FixedTagger(
                Map.of("a", List.of(Map.of("NN", 1.0)), "x,", List.of(Map.of("NN", 1.0))),
                new WhitespaceTokenizer()
        );
        return Stream.of(
                new FatalEditFailureParameters(
                        "tokenizer_mismatch",
                        builder -> builder.tagger(whitespaceTagger),
                        TokenizerMismatchException.class
                ),
                new FatalEditFailureParameters(
                        "configuration",
                        builder -> builder.tokenizer(failingOn("x,", new EmptyTagSetException("setup is wrong"))),
                        EmptyTagSetException.class
                ),
                new FatalEditFailureParameters(
                        "input_output",
                        builder -> builder
                                .tokenizer(failingOn("x,", new UncheckedIOException(new IOException("disk is gone")))),
                        UncheckedIOException.class
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__fatalEditFailure(FatalEditFailureParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a"));
        ActionsTaggingInterface actions = new ActionsTaggingInterface(List.of(editText("x,")));
        AnnotationSession<String> session = parameters.configure().apply(builder().taggingInterface(actions)).build();

        // ACT //
        assertThrows(parameters.expectedClass(), () -> run(session, files));

        // ASSERT //
        assertEquals(List.of("a"), actions.presented.stream().map(AnnotatorSequence::surface).toList());
        assertEquals("", Files.readString(outputFile()));
        assertEquals(List.of(), failures);
        assertEquals(List.of(), logAppender.list);
    }

    record FatalFailureParameters(String name, RuntimeException failure, Site site, @Nullable String existingOutput) {}

    enum Site {
        RULE, TAGGER, TOKENIZER
    }

    static Stream<FatalFailureParameters> run__fatalFailure() {
        RuntimeException configuration = new EmptyTagSetException("setup is wrong");
        RuntimeException inputOutput = new UncheckedIOException(new IOException("disk is gone"));
        return Stream.of(
                new FatalFailureParameters("configuration_from_rule", configuration, Site.RULE, null),
                new FatalFailureParameters("io_from_rule", inputOutput, Site.RULE, null),
                new FatalFailureParameters("configuration_from_rule_at_settled", configuration, Site.RULE, "=a\n"),
                new FatalFailureParameters("configuration_from_tokenizer", configuration, Site.TOKENIZER, null),
                new FatalFailureParameters("io_from_tokenizer", inputOutput, Site.TOKENIZER, null),
                new FatalFailureParameters("configuration_from_tagger", configuration, Site.TAGGER, null),
                new FatalFailureParameters("io_from_tagger", inputOutput, Site.TAGGER, null)
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__fatalFailure(FatalFailureParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a", "b"));
        String existingOutput = parameters.existingOutput();
        if (existingOutput != null) {
            Files.writeString(outputFile(), existingOutput);
        }
        AnnotationSession.Builder<String> builder = builder().filter(EntryFilters.all());
        switch (parameters.site()) {
            case RULE -> builder.filter(entry -> {
                if (entry.surface().equals("a")) {
                    throw parameters.failure();
                }
                return true;
            });
            case TAGGER -> builder.tagger(taggerOf(input -> {
                throw parameters.failure();
            }));
            case TOKENIZER -> builder.tokenizer(input -> {
                throw parameters.failure();
            });
        }
        AnnotationSession<String> session = builder.build();

        // ACT //
        RuntimeException exception = assertThrows(RuntimeException.class, () -> run(session, files));

        // ASSERT //
        assertEquals(parameters.failure(), exception);
        assertEquals(List.of(), failures);
        // A rule that fails ends the session before the output is created.
        assertEquals(parameters.site() != Site.RULE || existingOutput != null, Files.exists(outputFile()));
    }

    @Test
    void run__flushesEachEntryBeforeTheNextPresentation() throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a", "b", "c"));
        List<String> outputAtEachPresentation = new ArrayList<>();
        TaggingInterface<String> recording = (sequence, progress) -> {
            try {
                outputAtEachPresentation.add(Files.readString(outputFile()));
            } catch (IOException exception) {
                throw new UncheckedIOException(exception);
            }
            return TaggingAction.skip();
        };

        AnnotationSession<String> session = builder().taggingInterface(recording)
                .filter(entry -> !entry.surface().equals("b"))
                .build();

        // ACT //
        run(session, files);

        // ASSERT //
        assertEquals(List.of("", "=a\n=b\n"), outputAtEachPresentation);
    }

    record PropagatedFailureParameters(String name, RuntimeException failure) {}

    static Stream<PropagatedFailureParameters> run__interfaceFailurePropagates() {
        return Stream.of(
                new PropagatedFailureParameters("defect", new IllegalStateException("broken screen")),
                new PropagatedFailureParameters("input", new ComponentInputException("bad input"))
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__interfaceFailurePropagates(PropagatedFailureParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a", "b"));
        taggingInterface.results.add(accept("NN"));
        taggingInterface.throwAfterScriptedResults = parameters.failure();
        AnnotationSession<String> session = builder().build();

        // ACT //
        RuntimeException exception = assertThrows(RuntimeException.class, () -> run(session, files));

        // ASSERT //
        assertEquals(parameters.failure(), exception);
        assertEquals(List.of("tagged:a"), describe(outputFile(), new LineTrainingData()));
    }

    record LoggingParameters(String name, RuntimeException failure, boolean fromRule, boolean expectedLogged) {}

    static Stream<LoggingParameters> run__logsStackTrace() {
        return Stream.of(
                new LoggingParameters("unexpected_from_rule", new IllegalStateException("bug"), true, true),
                new LoggingParameters("unexpected_from_preparing", new IllegalStateException("bug"), false, true),
                new LoggingParameters("input_from_rule", new ComponentInputException("bad"), true, false),
                new LoggingParameters("input_from_preparing", new ComponentInputException("bad"), false, false)
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__logsStackTrace(LoggingParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a"));
        AnnotationSession.Builder<String> builder = builder();
        if (parameters.fromRule()) {
            builder.filter(entry -> {
                throw parameters.failure();
            });
        } else {
            builder.tokenizer(input -> {
                throw parameters.failure();
            });
        }

        // ACT //
        run(builder.build(), files);

        // ASSERT //
        assertEquals(1, failures.size());
        assertEquals(parameters.expectedLogged() ? 1 : 0, logAppender.list.size());
        if (parameters.expectedLogged()) {
            ILoggingEvent event = logAppender.list.getFirst();
            assertEquals(Level.WARN, event.getLevel());
            assertEquals("Could not process sequence 1.", event.getFormattedMessage());
            assertNotNull(event.getThrowableProxy());
        }
    }

    @Test
    void run__lossyTokenizerFailsTheSequence() throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a "));
        Tokenizer lossy = input -> new Tokenization(List.of(Segments.token(input.strip())));

        // ACT //
        SessionSummary summary = run(builder().tokenizer(lossy).build(), files);

        // ASSERT //
        assertEquals(new SessionSummary(0, 0, 1, 0, 0, 0, 1, 1), summary);
        assertEquals(
                List.of(
                        "1: The input sequence `a ` is invalid with the following reason: `the tokenizer does not"
                                + " keep this text unchanged`."
                ),
                failures
        );
        assertEquals(List.of(), presentedSurfaces());
        assertEquals(List.of(), logAppender.list);
    }

    @Test
    void run__misalignedRulePresentsOnlyWhatTheTokenizerNowSplitsDifferently() throws IOException {
        // ARRANGE //
        SessionFiles<String> lineFiles = files(
                List.of(
                        tagged(words(List.of("the", "dog"), List.of("DT", "NN"))),
                        tagged(words(List.of("Smith,", "Jones"), List.of("NN", "NN"))),
                        untagged("Brown, Lee"),
                        tagged(words(List.of("what?"), List.of("VB"))),
                        tagged(words(List.of("Young,", "Diaz"), List.of("NN", "NN"))),
                        tagged(words(List.of("a", "fox"), List.of("DT", "NN")))
                )
        );
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        Path output = directory.resolve("output.xml");
        SessionFiles<String> files = new SessionFiles<>(lineFiles.input(), new LineTrainingData(), output, xml);
        taggingInterface.results.add(accept("NN", "VB", "NN"));
        taggingInterface.results.add(skip());
        AnnotationSession<String> session = builder()
                .filter(EntryFilters.misaligned(new PunctuationTokenizer(), exactMatchStrategy()))
                .build();

        // ACT //
        SessionSummary summary = run(session, files);

        // ASSERT //
        assertEquals(new SessionSummary(1, 1, 1, 3, 6, 1, 6, 0), summary);
        assertEquals(List.of(2, 5), presentedProgress().stream().map(SessionProgress::sequenceNumber).toList());
        assertEquals(
                List.of(
                        "4: The input sequence `what?` is invalid with the following reason: `The input string contains"
                                + " an unsupported '?' character`."
                ),
                failures
        );
        assertEquals(
                List.of(
                        "tagged:the dog",
                        "tagged:Smith, Jones",
                        "untagged:Brown, Lee",
                        "untagged:what?",
                        "untagged:Young, Diaz",
                        "tagged:a fox"
                ),
                describe(output)
        );
        List<TrainingSequence<String>> written = readOutput(output);
        assertEquals(
                List.of(List.of("the", "dog"), List.of("Smith", ",", "Jones"), List.of("a", "fox")),
                written.stream().map(AnnotatorTestSupport::tokensOf).toList()
        );
        assertEquals(
                List.of(List.of("DT", "NN"), List.of("NN", "VB", "NN"), List.of("DT", "NN")),
                written.stream().map(AnnotatorTestSupport::tagsOf).toList()
        );
    }

    @Test
    void run__numbersSequencesByTheirPlaceInTheInput() throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("pass", "a", "pass"));
        taggingInterface.results.add(skip());

        // ACT //
        run(builder().build(), files);

        // ASSERT //
        SessionProgress presented = presentedProgress().getFirst();
        assertEquals(2, presented.sequenceNumber());
        assertEquals(3, presented.totalSequences());
    }

    @Test
    void run__offersEveryDefinedTag() throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a"));
        CrfTagger<String> tagger = new FixedTagger(Map.of("a", List.of(scoreMap("DT", 0.9, "NN", 0.1))));
        taggingInterface.results.add(skip());

        // ACT //
        run(builder().tagger(tagger).build(), files);

        // ASSERT //
        Map<String, @Nullable Double> scores = taggingInterface.presented.getFirst()
                .tokens()
                .getFirst()
                .alternativeTagScores();
        assertEquals(TAG_PROVIDER.tags(), scores.keySet());
        assertNull(scores.get("VB"));
    }

    @Test
    void run__passedOverEntriesAreWrittenAsReadAndAcceptedTextKeepsItsSpacing() throws IOException {
        // ARRANGE //
        TrainingEntry<String> passedTagged = tagged(
                TrainingSequence.ofSegments(List.of(token("VB", "pass,"), excluded("  ")))
        );
        SessionFiles<String> files = files(List.of(passedTagged, untagged("pass  x "), untagged("  a,  b ")));
        taggingInterface.results.add(accept("DT", "NN", "VB"));

        // ACT //
        run(builder().build(), files);

        // ASSERT //
        List<String> written = Files.readAllLines(outputFile());
        assertEquals(Files.readAllLines(directory.resolve("input.lines")).subList(0, 2), written.subList(0, 2));
        assertEquals("=++\tDT=a\tNN=%2C\t=++\tVB=b\t=+", written.get(2));
    }

    record ProgressParameters(
            String name,
            List<String> surfaces,
            @Nullable String existingOutput,
            List<Answer<String>> answers,
            int expectedSelected,
            List<SessionProgress> expectedProgress
    ) {}

    static Stream<ProgressParameters> run__progress() {
        return Stream.of(
                new ProgressParameters(
                        "accept_and_skip",
                        List.of("a", "b", "c"),
                        null,
                        List.of(accept("NN"), skip(), accept("NN")),
                        3,
                        List.of(progress(1, 3, 0, 0, 3), progress(2, 3, 1, 0, 2), progress(3, 3, 1, 1, 1))
                ),
                new ProgressParameters(
                        "passed_over_before_between_and_after",
                        List.of("pass1", "a", "pass2", "b", "pass3"),
                        null,
                        List.of(accept("NN"), accept("NN")),
                        2,
                        List.of(progress(2, 5, 0, 0, 2), progress(4, 5, 1, 0, 1))
                ),
                new ProgressParameters(
                        "passed_over_entry_tagged_in_the_output",
                        List.of("pass1", "a", "b"),
                        "NN=pass1\n",
                        List.of(accept("NN"), accept("NN")),
                        2,
                        List.of(progress(2, 3, 0, 0, 2), progress(3, 3, 1, 0, 1))
                ),
                new ProgressParameters(
                        "rule_failure",
                        List.of("a", "b!", "c"),
                        null,
                        List.of(accept("NN"), accept("NN")),
                        3,
                        List.of(progress(1, 3, 0, 0, 3), progress(3, 3, 1, 1, 1))
                ),
                new ProgressParameters(
                        "preparation_failure",
                        List.of("a", "b?", "c"),
                        null,
                        List.of(accept("NN"), accept("NN")),
                        3,
                        List.of(progress(1, 3, 0, 0, 3), progress(3, 3, 1, 1, 1))
                ),
                new ProgressParameters(
                        "existing_output",
                        List.of("a", "b", "pass", "c", "d"),
                        "NN=a\n=b\n=pass\n",
                        List.of(accept("NN"), accept("NN")),
                        4,
                        List.of(progress(4, 5, 1, 1, 2), progress(5, 5, 2, 1, 1))
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__progress(ProgressParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines(parameters.surfaces().toArray(String[]::new)));
        String existingOutput = parameters.existingOutput();
        if (existingOutput != null) {
            Files.writeString(outputFile(), existingOutput);
        }
        taggingInterface.results.addAll(parameters.answers());

        // ACT //
        run(builder().build(), files);

        // ASSERT //
        List<SessionProgress> actual = presentedProgress();
        assertEquals(parameters.expectedProgress(), actual);
        for (SessionProgress progress : actual) {
            assertEquals(parameters.expectedSelected(), progress.accepted() + progress.skipped() + progress.left());
        }
    }

    record ProgressAfterStopParameters(String name, int stopAt) {}

    static Stream<ProgressAfterStopParameters> run__progressAfterStop() {
        return Stream.of(
                new ProgressAfterStopParameters("first_sequence", 0),
                new ProgressAfterStopParameters("after_a_preparation_failure", 1),
                new ProgressAfterStopParameters("after_a_skip", 2),
                new ProgressAfterStopParameters("after_a_rule_failure", 3)
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__progressAfterStop(ProgressAfterStopParameters parameters) throws IOException {
        // ARRANGE //
        // Six sequences are selected, and a, c, e, and f are presented.
        SessionFiles<String> files = files(lines("a", "pass1", "b?", "c", "d!", "e", "pass2", "f"));
        List<Answer<String>> answers = List.of(accept("NN"), skip(), accept("VB"), skip());
        List<SessionProgress> uninterrupted = List
                .of(progress(1, 8, 0, 0, 6), progress(4, 8, 1, 1, 4), progress(6, 8, 1, 3, 2), progress(8, 8, 2, 3, 1));
        AnnotationSession<String> session = builder().build();
        int stopAt = parameters.stopAt();
        taggingInterface.results.addAll(answers.subList(0, stopAt));
        taggingInterface.results.add(exit());

        // ACT //
        run(session, files);
        List<SessionProgress> beforeStop = presentedProgress();
        taggingInterface.presented.clear();
        taggingInterface.presentedProgress.clear();
        taggingInterface.results.addAll(answers.subList(stopAt, answers.size()));
        run(session, files);

        // ASSERT //
        assertEquals(uninterrupted.subList(0, stopAt + 1), beforeStop);
        assertEquals(uninterrupted.subList(stopAt, uninterrupted.size()), presentedProgress());
    }

    @Test
    void run__readerFailurePropagates() throws IOException {
        // ARRANGE //
        files(lines("a"));
        InvalidTrainingDataException failure = new InvalidTrainingDataException("The file is damaged.");
        int[] reads = new int[1];
        // The count succeeds and the selection fails.
        TrainingDataReader<String> failing = input -> {
            if (reads[0]++ > 0) {
                throw failure;
            }
            return new LineTrainingData().readEntries(input);
        };
        SessionFiles<String> failingFiles = new SessionFiles<>(
                directory.resolve("input.lines"),
                failing,
                outputFile(),
                new LineTrainingData()
        );
        AnnotationSession<String> session = builder().build();

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> run(session, failingFiles)
        );

        // ASSERT //
        assertEquals(failure, exception);
        assertFalse(Files.exists(outputFile()));
    }

    record RejectedEditParameters(
            String name,
            String text,
            Function<String, Tokenization> tokenize,
            String expectedReason,
            boolean expectedLogged
    ) {}

    static Stream<RejectedEditParameters> run__rejectedEdit() {
        return Stream.of(
                new RejectedEditParameters(
                        "text_without_tokens",
                        "rejected",
                        input -> new Tokenization(List.of(Segments.excluded(input))),
                        "The tokenizer found no tokens.",
                        false
                ),
                new RejectedEditParameters(
                        "text_the_tokenizer_does_not_keep",
                        "rejected ",
                        input -> new Tokenization(List.of(Segments.token(input.strip()))),
                        "The input sequence `rejected ` is invalid with the following reason: `the tokenizer does not"
                                + " keep this text unchanged`.",
                        false
                ),
                new RejectedEditParameters("input_failure_on_two_lines", "rejected", input -> {
                    throw new ComponentInputException("first\nsecond");
                }, "first second", false),
                new RejectedEditParameters("unexpected_exception", "rejected", input -> {
                    throw new IllegalStateException("bug");
                }, "bug", true)
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__rejectedEdit(RejectedEditParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a", "b"));
        Tokenizer tokenizer = input -> input.startsWith("rejected") ? parameters.tokenize().apply(input)
                : new PunctuationTokenizer().tokenize(input);
        ActionsTaggingInterface actions = new ActionsTaggingInterface(
                List.of(editText(parameters.text()), TaggingAction.accept(), TaggingAction.accept())
        );
        AnnotationSession<String> session = builder().tokenizer(tokenizer).taggingInterface(actions).build();

        // ACT //
        SessionSummary summary = run(session, files);

        // ASSERT //
        assertEquals(new SessionSummary(2, 0, 0, 0, 2, 0, 2, 0), summary);
        assertEquals(List.of("a", "a", "b"), actions.presented.stream().map(AnnotatorSequence::surface).toList());
        assertEquals(
                List.of(
                        Optional.empty(),
                        Optional.of(new RejectedEdit(parameters.text(), parameters.expectedReason())),
                        Optional.empty()
                ),
                actions.presented.stream().map(AnnotatorSequence::rejectedEdit).toList()
        );
        assertEquals(List.of("NN=a", "NN=b"), Files.readAllLines(outputFile()));
        assertEquals(List.of(), failures);
        assertEquals(parameters.expectedLogged() ? 1 : 0, logAppender.list.size());
        if (parameters.expectedLogged()) {
            ILoggingEvent event = logAppender.list.getFirst();
            assertEquals(Level.WARN, event.getLevel());
            assertEquals("Could not prepare the edited text of sequence 1.", event.getFormattedMessage());
            assertNotNull(event.getThrowableProxy());
        }
    }

    @Test
    void run__repeatedSequencesAreEachPresented() throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a", "a"));
        taggingInterface.results.addAll(List.of(accept("NN"), accept("VB")));

        // ACT //
        run(builder().build(), files);

        // ASSERT //
        assertEquals(List.of("a", "a"), presentedSurfaces());
        assertEquals(List.of("NN=a", "VB=a"), Files.readAllLines(outputFile()));
    }

    @Test
    void run__ruleSeesEveryEntryBeforeTheFirstPresentation() throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a", "b", "c"));
        Files.writeString(outputFile(), "=a\n");
        List<String> seen = new ArrayList<>();
        List<List<String>> seenAtEachPresentation = new ArrayList<>();
        AnnotationSession<String> session = builder().filter(entry -> {
            seen.add(entry.surface());
            return true;
        }).taggingInterface((sequence, progress) -> {
            seenAtEachPresentation.add(List.copyOf(seen));
            return TaggingAction.exit();
        }).build();

        // ACT //
        run(session, files);

        // ASSERT //
        assertEquals(List.of(List.of("a", "b", "c")), seenAtEachPresentation);
    }

    @Test
    void run__skipAfterAnEditWritesTheOriginalText() throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a b"));
        AnnotationSession<String> session = builder()
                .taggingInterface(new ActionsTaggingInterface(List.of(editText("c"), TaggingAction.skip())))
                .build();

        // ACT //
        SessionSummary summary = run(session, files);

        // ASSERT //
        assertEquals(new SessionSummary(0, 0, 0, 0, 1, 1, 1, 0), summary);
        assertEquals(List.of("=a+b"), Files.readAllLines(outputFile()));
    }

    record StartingTagsParameters(
            String name,
            TrainingEntry<String> entry,
            boolean withTagger,
            List<String> expectedTags
    ) {}

    static Stream<StartingTagsParameters> run__startingTags() {
        TrainingEntry<String> unchanged = tagged(words(List.of("x", "y"), List.of("VB", "DT")));
        // The tokenizer splits "x," in two, so the stored token no longer matches.
        TrainingEntry<String> retokenized = tagged(words(List.of("x,"), List.of("VB")));
        TrainingEntry<String> untaggedEntry = untagged("x y");
        return Stream.of(
                new StartingTagsParameters("stored_unchanged_without_model", unchanged, false, List.of("VB", "DT")),
                new StartingTagsParameters("stored_unchanged_with_model", unchanged, true, List.of("VB", "DT")),
                new StartingTagsParameters("stored_retokenized_without_model", retokenized, false, List.of("NN", "NN")),
                new StartingTagsParameters("stored_retokenized_with_model", retokenized, true, List.of("DT", "DT")),
                new StartingTagsParameters("untagged_without_model", untaggedEntry, false, List.of("NN", "NN")),
                new StartingTagsParameters("untagged_with_model", untaggedEntry, true, List.of("DT", "DT"))
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__startingTags(StartingTagsParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(List.of(parameters.entry()));
        AnnotationSession.Builder<String> builder = builder();
        if (parameters.withTagger()) {
            List<Map<String, Double>> scores = List.of(scoreMap("DT", 0.9, "NN", 0.1), scoreMap("DT", 0.9, "NN", 0.1));
            builder.tagger(new FixedTagger(Map.of(parameters.entry().surface(), scores)));
        }
        taggingInterface.results.add(skip());

        // ACT //
        run(builder.build(), files);

        // ASSERT //
        assertEquals(parameters.expectedTags(), initialTagsOf(taggingInterface.presented.getFirst()));
    }

    @Test
    void run__textWithNoTokensFailsTheSequence() throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a"));
        Tokenizer excludingEverything = input -> new Tokenization(List.of(Segments.excluded(input)));

        // ACT //
        run(builder().tokenizer(excludingEverything).build(), files);

        // ASSERT //
        assertEquals(List.of("1: The tokenizer found no tokens."), failures);
        assertEquals(List.of(), logAppender.list);
    }

    @Test
    void run__tokenizerMismatchKeepsTheEntriesAlreadyWritten() throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a", "b?", "x,"));
        WhitespaceTokenizer whitespace = new WhitespaceTokenizer();
        Function<String, TaggedTokenization<String>> tag = input -> new FixedTagger(
                Map.of(input, List.of(scoreMap("DT", 0.9, "NN", 0.1))),
                whitespace
        ).tag(input);
        CrfTagger<String> tagger = taggerOf(tag);
        taggingInterface.results.add(accept("DT"));
        AnnotationSession<String> session = builder().tagger(tagger).build();

        // ACT //
        TokenizerMismatchException exception = assertThrows(
                TokenizerMismatchException.class,
                () -> run(session, files)
        );

        // ASSERT //
        assertEquals(
                "The tokenizer and the model split sequence 3 differently, first at token 1. Tokenizer: `x`."
                        + " Model: `x,`. Use the tokenizer that the model was trained with.",
                exception.getMessage()
        );
        // The failure held for "b?" is not written, so the next run retries it.
        assertEquals(List.of("tagged:a"), describe(outputFile(), new LineTrainingData()));
    }

    record UndefinedStoredTagParameters(String name, String badSurface, @Nullable String existingOutput) {}

    static Stream<UndefinedStoredTagParameters> run__undefinedStoredTag() {
        return Stream.of(
                new UndefinedStoredTagParameters("selected_with_absent_output", "b c", null),
                new UndefinedStoredTagParameters("selected_with_existing_output", "b c", "=a\n"),
                new UndefinedStoredTagParameters("passed_over_with_absent_output", "pass c", null),
                new UndefinedStoredTagParameters("passed_over_with_existing_output", "pass c", "=a\n"),
                new UndefinedStoredTagParameters("already_settled", "b c", "=a\n=b\n")
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__undefinedStoredTag(UndefinedStoredTagParameters parameters) throws IOException {
        // ARRANGE //
        // The second tag of the bad entry is the undefined one, which LineTrainingData reads as it is.
        List<String> badTokens = List.of(parameters.badSurface().split(" "));
        SessionFiles<String> files = files(
                List.of(untagged("a"), tagged(words(badTokens, List.of("NN", "XX"))), untagged("d"))
        );
        String existingOutput = parameters.existingOutput();
        if (existingOutput != null) {
            Files.writeString(outputFile(), existingOutput);
        }
        List<String> seen = new ArrayList<>();
        AnnotationSession<String> session = builder().filter(entry -> {
            seen.add(entry.surface());
            return rule(entry);
        }).build();

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> run(session, files)
        );

        // ASSERT //
        assertEquals(
                "Sequence 2 in " + directory.resolve("input.lines")
                        + " has the tag XX, which the tag provider does not define.",
                exception.getMessage()
        );
        assertEquals(List.of("a"), seen);
        assertEquals(List.of(), presentedSurfaces());
        assertEquals(List.of(), failures);
        if (existingOutput == null) {
            assertFalse(Files.exists(outputFile()));
        } else {
            assertEquals(existingOutput, Files.readString(outputFile()));
        }
    }

    record UndefinedTagNameParameters(String name, @Nullable String encoded, String expectedName) {}

    static Stream<UndefinedTagNameParameters> run__undefinedStoredTagName() {
        return Stream.of(
                new UndefinedTagNameParameters("encoded_name", "x-tag", "x-tag"),
                new UndefinedTagNameParameters("not_encodable", null, "XX")
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__undefinedStoredTagName(UndefinedTagNameParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(List.of(tagged(words(List.of("a"), List.of("XX")))));
        StringTagProvider tagProvider = new StringTagProvider(TAG_PROVIDER.tags(), TAG_PROVIDER.startingTag()) {
            @Override
            public @Nullable String encode(String rawTag) {
                return parameters.encoded();
            }
        };
        AnnotationSession<String> session = builder().tagProvider(tagProvider).build();

        // ACT //
        InvalidTrainingDataException exception = assertThrows(
                InvalidTrainingDataException.class,
                () -> run(session, files)
        );

        // ASSERT //
        assertEquals(
                "Sequence 1 in " + directory.resolve("input.lines") + " has the tag " + parameters.expectedName()
                        + ", which the tag provider does not define.",
                exception.getMessage()
        );
    }

    record EditedTextParameters(
            String name,
            boolean withTagger,
            List<TaggingAction<String>> actions,
            String expectedLine
    ) {}

    static Stream<EditedTextParameters> run__writesTheEditedText() {
        return Stream.of(
                new EditedTextParameters(
                        "without_a_tagger",
                        false,
                        List.of(changeTag(0, "VB"), editText("a  c,"), TaggingAction.accept()),
                        "VB=a\t=++\tNN=c\tNN=%2C"
                ),
                new EditedTextParameters(
                        "with_a_tagger",
                        true,
                        List.of(editText("a  c,"), TaggingAction.accept()),
                        "VB=a\t=++\tDT=c\tDT=%2C"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void run__writesTheEditedText(EditedTextParameters parameters) throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a b"));
        AnnotationSession.Builder<String> builder = builder()
                .taggingInterface(new ActionsTaggingInterface(parameters.actions()));
        if (parameters.withTagger()) {
            // The kept token keeps VB, though the tagger gives it DT in the edited text.
            Map<String, Double> verb = scoreMap("VB", 0.9, "DT", 0.1);
            Map<String, Double> determiner = scoreMap("DT", 0.9, "VB", 0.1);
            builder.tagger(
                    new FixedTagger(
                            Map.of("a b", List.of(verb, verb), "a  c,", List.of(determiner, determiner, determiner))
                    )
            );
        }

        // ACT //
        SessionSummary summary = run(builder.build(), files);

        // ASSERT //
        assertEquals(new SessionSummary(1, 1, 0, 0, 1, 0, 1, 0), summary);
        assertEquals(List.of(parameters.expectedLine()), Files.readAllLines(outputFile()));
    }

    @Test
    void run__writesTheTokenizersSegments() throws IOException {
        // ARRANGE //
        SessionFiles<String> files = files(lines("a b"));
        // The same tokens as the tokenizer's, with a tokenization that lost the space between them.
        CrfTagger<String> tagger = taggerOf(
                input -> TaggedTokenizations.of(
                        new TaggedSequence<>(
                                List.of("a", "b"),
                                List.of(Set.<Feature>of(), Set.<Feature>of()),
                                List.of(scoreMap("DT", 0.9, "NN", 0.1), scoreMap("DT", 0.9, "NN", 0.1))
                        ),
                        new Tokenization(List.of(Segments.token("a"), Segments.token("b"))),
                        tags -> 0.0
                )
        );
        taggingInterface.results.add(accept("DT", "DT"));

        // ACT //
        run(builder().tagger(tagger).build(), files);

        // ASSERT //
        assertEquals(List.of("DT=a\t=+\tDT=b"), Files.readAllLines(outputFile()));
        assertEquals(List.of("a", "b"), tokens(taggingInterface.presented.getFirst()));
        assertEquals(List.of("a b"), presentedSurfaces());
    }

    @BeforeEach
    void setUp() {
        Logger logger = (Logger) LoggerFactory.getLogger(AnnotationSession.class);
        logger.setAdditive(false);
        logAppender.start();
        logger.addAppender(logAppender);
    }

    private static CrfTagger<String> taggerWithFeatures(List<Set<Feature>> features) {
        return taggerOf(
                input -> TaggedTokenizations.of(
                        new TaggedSequence<>(
                                List.of("the", "quick", "brown"),
                                features,
                                features.stream().map(unused -> Map.of("NN", 1.0)).toList()
                        ),
                        new WhitespaceTokenizer().tokenize(input),
                        tags -> 0.0
                )
        );
    }

    private List<Integer> takeFailedSequenceNumbers() {
        List<Integer> numbers = failures.stream()
                .map(failure -> Integer.valueOf(failure.substring(0, failure.indexOf(':'))))
                .toList();
        failures.clear();
        return numbers;
    }

    @AfterEach
    void tearDown() {
        Logger logger = (Logger) LoggerFactory.getLogger(AnnotationSession.class);
        logger.detachAppender(logAppender);
        logger.setAdditive(true);
    }

    private static List<String> tokens(AnnotatorSequence<String> sequence) {
        return sequence.tokens().stream().map(AnnotatorToken::token).toList();
    }

    record UndefinedModelTagsParameters(
            String name,
            @Nullable Set<String> tagNames,
            String prefix,
            List<String> expected
    ) {}

    static Stream<UndefinedModelTagsParameters> undefinedModelTags() {
        return Stream.of(
                new UndefinedModelTagsParameters("no_tagger", null, "", List.of()),
                new UndefinedModelTagsParameters("all_defined", Set.of("DT", "NN"), "", List.of()),
                new UndefinedModelTagsParameters(
                        "undefined_in_sorted_order",
                        Set.of("Floor", "NN", "Building"),
                        "",
                        List.of("Building", "Floor")
                ),
                new UndefinedModelTagsParameters("compared_by_encoded_name", Set.of("x-NN", "NN"), "x-", List.of("NN"))
        );
    }

    @MethodSource
    @ParameterizedTest
    void undefinedModelTags(UndefinedModelTagsParameters parameters) {
        // ARRANGE //
        StringTagProvider tagProvider = new StringTagProvider(TAG_PROVIDER.tags(), TAG_PROVIDER.startingTag()) {
            @Override
            public String encode(String rawTag) {
                return parameters.prefix() + rawTag;
            }
        };
        Set<String> tagNames = parameters.tagNames();
        AnnotationSession<String> session = builder().tagProvider(tagProvider)
                .tagger(tagNames == null ? null : taggerWithTagNames(tagNames))
                .build();

        // ACT //
        List<String> actual = session.undefinedModelTags();

        // ASSERT //
        assertEquals(parameters.expected(), actual);
    }
}
