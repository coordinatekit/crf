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

import static org.coordinatekit.crf.cli.TestCrfTagger.taggerOf;
import static org.coordinatekit.crf.core.feature.Feature.createFeature;
import static org.coordinatekit.crf.annotator.AnnotatorModels.taggingResult;
import static org.coordinatekit.crf.annotator.TaggingAction.EXIT;
import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.coordinatekit.crf.annotator.Annotator;
import org.coordinatekit.crf.annotator.AnnotatorConfiguration;
import org.coordinatekit.crf.annotator.AnnotatorRunner;
import org.coordinatekit.crf.annotator.AnnotatorSequence;
import org.coordinatekit.crf.annotator.AnnotatorToken;
import org.coordinatekit.crf.annotator.RetokenizeConfiguration;
import org.coordinatekit.crf.annotator.RetokenizeReviewer;
import org.coordinatekit.crf.annotator.ReviewConfiguration;
import org.coordinatekit.crf.annotator.ReviewPreconditionException;
import org.coordinatekit.crf.annotator.ReviewRunner;
import org.coordinatekit.crf.annotator.TaggingInterface;
import org.coordinatekit.crf.annotator.TaggingResult;
import org.coordinatekit.crf.annotator.TrainingDataReviewer;
import org.coordinatekit.crf.core.InputSequence;
import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.Sequence;
import org.coordinatekit.crf.core.StringTagProvider;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.feature.DefaultFeatureFormat;
import org.coordinatekit.crf.core.feature.FeatureExtractor;
import org.coordinatekit.crf.core.feature.FeatureFormat;
import org.coordinatekit.crf.core.feature.configuration.FeatureConfigurationParseException;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.coordinatekit.crf.core.tag.CrfTaggerLoader;
import org.coordinatekit.crf.core.tag.TaggedSequence;
import org.coordinatekit.crf.core.tag.TaggedTokenizations;
import org.jline.terminal.Terminal;
import org.jline.terminal.impl.DumbTerminal;
import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStyle;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tests {@link ResolvedServicesFactory}: that a fully wired {@link ResolvedServices} builder yields
 * factories whose {@code create} assembles a real {@link Annotator}, {@link RetokenizeReviewer}, or
 * {@link TrainingDataReviewer}, with a model (stub tagger) and, where the flow allows it, without
 * one (null tagger), and that the default-extractor warning is emitted only when a model is loaded
 * over an unresolved feature extractor. The wiring tests drive an assembled component through the
 * package-private tagging-interface seam with a capturing interface, pinning that the key extractor
 * reaches the key view and the full extractor reaches the verbose view: a swap of the two builder
 * lines fails them. One test drives the review factory through a scripted terminal to show that the
 * configured threshold reaches both the reviewer and the tagging interface. Behavioral coverage of
 * the flows lives in {@code AnnotatorRunnerTest}, {@code RetokenizeRunnerTest}, and
 * {@code ReviewRunnerTest}. The resolution precedence and the model-loading guards are covered by
 * {@link ResolvedServicesTest}.
 */
class ResolvedServicesFactoryTest {
    /** Assembles a CLI component from a factory, given a terminal; mirrors {@code create}. */
    interface Assembly {
        Object create(Terminal terminal) throws IOException;
    }

    record AssemblyParameters(String name, Assembly assembly) {}

    /** A tagging interface that records the presented sequence and exits to end the loop. */
    private static final class CapturingTaggingInterface implements TaggingInterface<String> {
        private final List<AnnotatorSequence<String>> presented = new ArrayList<>();

        @Override
        public TaggingResult<String> present(AnnotatorSequence<String> sequence) {
            presented.add(sequence);
            return taggingResult(EXIT, List.of());
        }
    }

    private static final String FEATURE_CONFIGURATION_NAMESPACE = "https://coordinatekit.org/schema/crf/feature-configuration";
    private static final FeatureExtractor FEATURE_EXTRACTOR = (sequence, position) -> Set.of();
    private static final FeatureFormat FEATURE_FORMAT = new DefaultFeatureFormat();
    private static final FeatureExtractor FULL_EXTRACTOR = (sequence, position) -> Set
            .of(createFeature("VERBOSE_" + sequence.get(position).token()));
    private static final FeatureExtractor KEY_EXTRACTOR = (sequence, position) -> Set
            .of(createFeature("KEY_" + sequence.get(position).token()));
    private static final TagProvider<String> TAG_PROVIDER = new StringTagProvider(Set.of("NN"), "NN");
    private static final CrfTagger<String> TAGGER = taggerOf(input -> {
        throw new UnsupportedOperationException("not used");
    });
    private static final CrfTaggerLoader TAGGER_LOADER = TestCrfTaggerLoader.returning(TAGGER);

    @Test
    void annotator__routesKeyToKeyViewAndFullToVerboseView(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("input.txt");
        Files.writeString(inputFile, "the quick brown" + System.lineSeparator(), StandardCharsets.UTF_8);
        Path outputFile = tempDirectory.resolve("output.xml");
        ResolvedServices resolvedServices = routingServices();
        CapturingTaggingInterface tagging = new CapturingTaggingInterface();

        // ACT //
        try (Terminal terminal = dumbTerminal(OutputStream.nullOutputStream())) {
            ResolvedServicesFactory.annotator(resolvedServices, null, terminal, tagging)
                    .annotate(inputFile, outputFile);
        }

        // ASSERT //
        assertEquals(1, tagging.presented.size(), "exactly one sequence should be presented");
        assertRoutedToViews(tagging.presented.getFirst());
    }

    private static AnnotatorConfiguration annotatorConfiguration() {
        return AnnotatorConfiguration.builder().input(Path.of("in.txt")).output(Path.of("out.xml")).build();
    }

    record LoadFailureParameters(String name, RuntimeException thrown, String expectedReason) {}

    static Stream<LoadFailureParameters> applyFeatureConfiguration__loadFailuresWrappedAsStartupException() {
        return Stream.of(
                new LoadFailureParameters("input_marker", new ReviewPreconditionException("bad input"), "bad input"),
                new LoadFailureParameters("configuration_marker", new CrfStartupException("bad setup"), "bad setup")
        );
    }

    @MethodSource
    @ParameterizedTest
    void applyFeatureConfiguration__loadFailuresWrappedAsStartupException(LoadFailureParameters parameters) {
        // ARRANGE //
        ResolvedServices.Builder builder = ResolvedServices.builder();
        Path file = Path.of("features.xml");

        // ACT //
        CrfStartupException exception = assertThrows(
                CrfStartupException.class,
                () -> ResolvedServicesFactory.applyFeatureConfiguration(builder, file, ignored -> {
                    throw parameters.thrown();
                })
        );

        // ASSERT //
        assertEquals(
                "failed to load feature configuration from " + file + ": " + parameters.expectedReason(),
                exception.getMessage()
        );
        assertSame(parameters.thrown(), exception.getCause(), "the boundary should preserve the cause");
    }

    @Test
    void applyFeatureConfiguration__malformedFileTranslatesToStartupException(@TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        Path file = tempDirectory.resolve("features.xml");
        Files.writeString(file, "not xml");
        ResolvedServices.Builder builder = ResolvedServices.builder();

        // ACT //
        CrfStartupException exception = assertThrows(
                CrfStartupException.class,
                () -> ResolvedServicesFactory.applyFeatureConfiguration(builder, file)
        );

        // ASSERT //
        String message = exception.getMessage();
        assertNotNull(message);
        assertTrue(
                message.contains("failed to load feature configuration from " + file),
                "message should name the file; was: " + message
        );
        Throwable cause = exception.getCause();
        assertInstanceOf(FeatureConfigurationParseException.class, cause);
        assertTrue(
                message.contains(cause.getMessage()),
                "message should append the underlying reason; was: " + message
        );
    }

    @Test
    void applyFeatureConfiguration__nullFileIsNoop() {
        // ARRANGE //
        ResolvedServices.Builder builder = builder();

        // ACT //
        ResolvedServicesFactory.applyFeatureConfiguration(builder, null);

        // ASSERT //
        assertSame(FEATURE_EXTRACTOR, builder.resolve().fullFeatureExtractor());
    }

    record UnrecognizedFailureParameters(String name, RuntimeException thrown) {}

    static Stream<UnrecognizedFailureParameters> applyFeatureConfiguration__unrecognizedFailurePropagates() {
        return Stream.of(
                new UnrecognizedFailureParameters("defect", new IllegalStateException("broken invariant")),
                new UnrecognizedFailureParameters(
                        "unchecked_io_exception",
                        new UncheckedIOException(new IOException("disk gone"))
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void applyFeatureConfiguration__unrecognizedFailurePropagates(UnrecognizedFailureParameters parameters) {
        // ARRANGE //
        ResolvedServices.Builder builder = ResolvedServices.builder();

        // ACT //
        RuntimeException propagated = assertThrows(
                RuntimeException.class,
                () -> ResolvedServicesFactory.applyFeatureConfiguration(builder, Path.of("features.xml"), ignored -> {
                    throw parameters.thrown();
                })
        );

        // ASSERT //
        assertSame(parameters.thrown(), propagated);
    }

    @Test
    void applyFeatureConfiguration__wiresAssembledExtractors(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path file = writeFeatureConfiguration(
                tempDirectory,
                "<extractor type=\"window\"><parameter name=\"before\" value=\"1\"/>"
                        + "<parameter name=\"after\" value=\"0\"/>"
                        + "<extractor type=\"composite\" key=\"true\"><extractor type=\"length\"/></extractor>"
                        + "</extractor>"
        );
        ResolvedServices.Builder builder = configuredBuilder();

        // ACT //
        ResolvedServicesFactory.applyFeatureConfiguration(builder, file);

        // ASSERT //
        ResolvedServices resolved = builder.resolve();
        FeatureExtractor full = resolved.fullFeatureExtractor();
        FeatureExtractor key = resolved.keyFeatureExtractor();
        assertNotNull(full);
        assertNotNull(key);
        assertEquals(Set.of("LENGTH=3", "PREV_1__LENGTH=2"), renderFeatures(full, List.of("ab", "cde"), 1));
        assertEquals(Set.of("LENGTH=3"), renderFeatures(key, List.of("ab", "cde"), 1));
    }

    @Test
    void applyFeatureConfiguration__withoutKeyMarkerLeavesKeyUnset(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path file = writeFeatureConfiguration(tempDirectory, "<extractor type=\"length\"/>");
        ResolvedServices.Builder builder = configuredBuilder();

        // ACT //
        ResolvedServicesFactory.applyFeatureConfiguration(builder, file);

        // ASSERT //
        ResolvedServices resolved = builder.resolve();
        assertNotNull(resolved.fullFeatureExtractor());
        assertNull(resolved.keyFeatureExtractor());
    }

    private static void assertRoutedToViews(AnnotatorSequence<String> presented) {
        assertEquals(
                List.of(
                        Set.of(createFeature("KEY_the")),
                        Set.of(createFeature("KEY_quick")),
                        Set.of(createFeature("KEY_brown"))
                ),
                presented.tokens().stream().map(AnnotatorToken::features).toList(),
                "the key feature extractor must reach the key view"
        );
        assertEquals(
                List.of(
                        Set.of(createFeature("VERBOSE_the")),
                        Set.of(createFeature("VERBOSE_quick")),
                        Set.of(createFeature("VERBOSE_brown"))
                ),
                presented.tokens().stream().map(AnnotatorToken::verboseFeatures).toList(),
                "the full feature extractor must reach the verbose view"
        );
    }

    private static ResolvedServices.Builder builder() {
        return ResolvedServices.builder()
                .tagProvider(TAG_PROVIDER)
                .fullFeatureExtractor(FEATURE_EXTRACTOR)
                .tokenizer(new WhitespaceTokenizer())
                .taggerLoader(TAGGER_LOADER);
    }

    private static ResolvedServices.Builder configuredBuilder() {
        return ResolvedServices.builder().tagProvider(TAG_PROVIDER).tokenizer(new WhitespaceTokenizer());
    }

    private static DumbTerminal dumbTerminal(OutputStream output) throws IOException {
        return new DumbTerminal("test", "ansi", new ByteArrayInputStream(new byte[0]), output, StandardCharsets.UTF_8);
    }

    static Stream<AssemblyParameters> factory__assemblesWithoutThrowing() {
        return Stream.of(
                new AssemblyParameters(
                        "annotator_with_model",
                        terminal -> ResolvedServicesFactory.annotatorFactory(builder(), Path.of("model.bin"))
                                .create(annotatorConfiguration(), terminal)
                ),
                new AssemblyParameters(
                        "annotator_without_model",
                        terminal -> ResolvedServicesFactory.annotatorFactory(builder(), null)
                                .create(annotatorConfiguration(), terminal)
                ),
                new AssemblyParameters(
                        "retokenize_reviewer_with_model",
                        terminal -> ResolvedServicesFactory.retokenizeReviewerFactory(builder(), Path.of("model.bin"))
                                .create(retokenizeConfiguration(), terminal)
                ),
                new AssemblyParameters(
                        "retokenize_reviewer_without_model",
                        terminal -> ResolvedServicesFactory.retokenizeReviewerFactory(builder(), null)
                                .create(retokenizeConfiguration(), terminal)
                ),
                new AssemblyParameters(
                        "training_data_reviewer",
                        terminal -> ResolvedServicesFactory.trainingDataReviewerFactory(builder(), Path.of("model.bin"))
                                .create(reviewConfiguration(Path.of("in.xml"), Path.of("out.xml"), 0.80), terminal)
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void factory__assemblesWithoutThrowing(AssemblyParameters parameters) throws IOException {
        // ACT //
        Object assembled;
        try (Terminal terminal = dumbTerminal(OutputStream.nullOutputStream())) {
            assembled = parameters.assembly().create(terminal);
        }

        // ASSERT //
        assertNotNull(assembled, parameters.name() + " factory should assemble a non-null instance");
    }

    record WarningParameters(String name, Assembly assembly, boolean expectWarning) {}

    static Stream<WarningParameters> factory__warning() {
        return Stream.of(
                new WarningParameters(
                        "annotator_explicit_extractor_no_warning",
                        terminal -> ResolvedServicesFactory.annotatorFactory(builder(), null)
                                .create(annotatorConfiguration(), terminal),
                        false
                ),
                new WarningParameters(
                        "annotator_missing_extractor_with_model_warns",
                        terminal -> ResolvedServicesFactory
                                .annotatorFactory(configuredBuilder().taggerLoader(TAGGER_LOADER), Path.of("model.bin"))
                                .create(annotatorConfiguration(), terminal),
                        true
                ),
                new WarningParameters(
                        "annotator_missing_extractor_without_model_no_warning",
                        terminal -> ResolvedServicesFactory.annotatorFactory(configuredBuilder(), null)
                                .create(annotatorConfiguration(), terminal),
                        false
                ),
                new WarningParameters(
                        "retokenize_reviewer_explicit_extractor_no_warning",
                        terminal -> ResolvedServicesFactory.retokenizeReviewerFactory(builder(), null)
                                .create(retokenizeConfiguration(), terminal),
                        false
                ),
                new WarningParameters(
                        "retokenize_reviewer_missing_extractor_with_model_warns",
                        terminal -> ResolvedServicesFactory
                                .retokenizeReviewerFactory(
                                        configuredBuilder().taggerLoader(TAGGER_LOADER),
                                        Path.of("model.bin")
                                )
                                .create(retokenizeConfiguration(), terminal),
                        true
                ),
                new WarningParameters(
                        "retokenize_reviewer_missing_extractor_without_model_no_warning",
                        terminal -> ResolvedServicesFactory.retokenizeReviewerFactory(configuredBuilder(), null)
                                .create(retokenizeConfiguration(), terminal),
                        false
                ),
                new WarningParameters(
                        "training_data_reviewer_explicit_extractor_no_warning",
                        terminal -> ResolvedServicesFactory.trainingDataReviewerFactory(builder(), Path.of("model.bin"))
                                .create(reviewConfiguration(Path.of("in.xml"), Path.of("out.xml"), 0.80), terminal),
                        false
                ),
                new WarningParameters(
                        "training_data_reviewer_missing_extractor_with_model_warns",
                        terminal -> ResolvedServicesFactory
                                .trainingDataReviewerFactory(
                                        configuredBuilder().taggerLoader(TAGGER_LOADER),
                                        Path.of("model.bin")
                                )
                                .create(reviewConfiguration(Path.of("in.xml"), Path.of("out.xml"), 0.80), terminal),
                        true
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void factory__warning(WarningParameters parameters) throws IOException {
        // ARRANGE //
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        // ACT //
        try (Terminal terminal = dumbTerminal(output)) {
            parameters.assembly().create(terminal);
        }

        // ASSERT //
        boolean warned = output.toString(StandardCharsets.UTF_8).contains("no FullFeatureExtractor is registered");
        assertEquals(parameters.expectWarning(), warned, "warning mismatch; output was: " + output);
        assertEquals(
                parameters.expectWarning(),
                output.toString(StandardCharsets.UTF_8).contains("--feature-configuration"),
                "the warning should name the flag that fixes it; output was: " + output
        );
    }

    private static Set<String> renderFeatures(FeatureExtractor extractor, List<String> tokens, int position) {
        Sequence<PositionedToken> sequence = new InputSequence(tokens);
        return extractor.extractAt(sequence, position).stream().map(FEATURE_FORMAT::render).collect(Collectors.toSet());
    }

    private static RetokenizeConfiguration retokenizeConfiguration() {
        return RetokenizeConfiguration.builder().input(Path.of("in.xml")).output(Path.of("out.xml")).build();
    }

    @Test
    void retokenizeReviewer__routesKeyToKeyViewAndFullToVerboseView(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("input.xml");
        writeMisalignedSequence(inputFile);
        Path outputFile = tempDirectory.resolve("output.xml");
        ResolvedServices resolvedServices = routingServices();
        CapturingTaggingInterface tagging = new CapturingTaggingInterface();

        // ACT //
        try (Terminal terminal = dumbTerminal(OutputStream.nullOutputStream())) {
            ResolvedServicesFactory.retokenizeReviewer(resolvedServices, null, terminal, tagging)
                    .review(inputFile, outputFile);
        }

        // ASSERT //
        assertEquals(1, tagging.presented.size(), "exactly one sequence should be presented");
        assertRoutedToViews(tagging.presented.getFirst());
    }

    private static ReviewConfiguration reviewConfiguration(Path input, Path output, double threshold) {
        return ReviewConfiguration.builder()
                .input(input)
                .model(Path.of("model.bin"))
                .output(output)
                .threshold(threshold)
                .build();
    }

    private static ResolvedServices routingServices() {
        return ResolvedServices.builder()
                .tagProvider(TAG_PROVIDER)
                .tokenizer(new WhitespaceTokenizer())
                .fullFeatureExtractor(FULL_EXTRACTOR)
                .keyFeatureExtractor(KEY_EXTRACTOR)
                .resolve();
    }

    /**
     * A tagger that splits on whitespace and gives every token the tag {@code NN} with {@code score}.
     */
    private static CrfTagger<String> scoringTagger(double score) {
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

    @Test
    void trainingDataReviewer__routesKeyToKeyViewAndFullToVerboseView(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("input.xml");
        writeSpacedSequence(inputFile);
        Path outputFile = tempDirectory.resolve("output.xml");
        ResolvedServices resolvedServices = routingServices();
        CapturingTaggingInterface tagging = new CapturingTaggingInterface();

        // ACT //
        try (Terminal terminal = dumbTerminal(OutputStream.nullOutputStream())) {
            ResolvedServicesFactory.trainingDataReviewer(resolvedServices, scoringTagger(0.5), terminal, 0.80, tagging)
                    .review(inputFile, outputFile, 1);
        }

        // ASSERT //
        assertEquals(1, tagging.presented.size(), "exactly one sequence should be presented");
        assertRoutedToViews(tagging.presented.getFirst());
    }

    record TrainingDataReviewerFactoryThresholdParameters(String name, double threshold, boolean expectPresented) {}

    static Stream<TrainingDataReviewerFactoryThresholdParameters> trainingDataReviewerFactory__threshold() {
        return Stream.of(
                new TrainingDataReviewerFactoryThresholdParameters("score_below_configured_threshold", 0.90, true),
                new TrainingDataReviewerFactoryThresholdParameters(
                        "score_above_default_threshold",
                        ReviewConfiguration.DEFAULT_THRESHOLD,
                        false
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void trainingDataReviewerFactory__threshold(
            TrainingDataReviewerFactoryThresholdParameters parameters,
            @TempDir Path tempDirectory
    ) throws IOException {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("input.xml");
        writeSpacedSequence(inputFile);
        Path outputFile = tempDirectory.resolve("output.xml");
        ReviewRunner.ReviewerFactory factory = ResolvedServicesFactory.trainingDataReviewerFactory(
                builder().taggerLoader(TestCrfTaggerLoader.returning(scoringTagger(0.85))),
                Path.of("model.bin")
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayInputStream input = new ByteArrayInputStream("X\n".getBytes(StandardCharsets.UTF_8));

        // ACT //
        try (Terminal terminal = new DumbTerminal("test", "ansi", input, output, StandardCharsets.UTF_8)) {
            factory.create(reviewConfiguration(inputFile, outputFile, parameters.threshold()), terminal)
                    .review(inputFile, outputFile, 1);
        }

        // ASSERT //
        String written = output.toString(StandardCharsets.UTF_8);
        assertEquals(
                parameters.expectPresented(),
                written.contains("Stopped at sequence 1 of 1."),
                "the stop line shows whether the sequence was presented; output was: " + written
        );
        // The tagging interface highlights with its own threshold, so this fails if it kept the default.
        String boldYellow = new AttributedString("X", AttributedStyle.BOLD.foreground(AttributedStyle.YELLOW)).toAnsi();
        assertEquals(
                parameters.expectPresented(),
                written.contains(boldYellow.substring(0, boldYellow.indexOf('X'))),
                "a presented sequence should highlight the flagged row; output was: " + written
        );
    }

    private static Path writeFeatureConfiguration(Path directory, String extractorsBody) throws IOException {
        Path file = directory.resolve("features.xml");
        Files.writeString(
                file,
                "<featureExtractors xmlns=\"" + FEATURE_CONFIGURATION_NAMESPACE + "\">" + extractorsBody
                        + "</featureExtractors>"
        );
        return file;
    }

    /**
     * Writes a one-sequence XML file whose single stored token re-tokenizes into three under
     * {@link WhitespaceTokenizer}, so the reviewer sees it as misaligned and presents it.
     */
    private static void writeMisalignedSequence(Path inputFile) throws IOException {
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        try (var writer = xml.appendingWriter(inputFile)) {
            writer.write(tagged(TrainingSequence.ofTokens(List.of("the quick brown"), List.of("NN"))));
        }
    }

    /**
     * Writes a one-sequence XML file whose stored tokens and spacing match what
     * {@link WhitespaceTokenizer} produces, so the training data reviewer can score it.
     */
    private static void writeSpacedSequence(Path inputFile) throws IOException {
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        try (var writer = xml.appendingWriter(inputFile)) {
            writer.write(
                    tagged(
                            TrainingSequence.ofSegments(
                                    List.of(
                                            token("NN", "the"),
                                            excluded(" "),
                                            token("NN", "quick"),
                                            excluded(" "),
                                            token("NN", "brown")
                                    )
                            )
                    )
            );
        }
    }
}
