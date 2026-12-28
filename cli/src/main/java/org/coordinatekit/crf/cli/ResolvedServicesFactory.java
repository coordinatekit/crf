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

import org.coordinatekit.crf.annotator.Annotator;
import org.coordinatekit.crf.annotator.AnnotatorRunner;
import org.coordinatekit.crf.annotator.RetokenizeReviewer;
import org.coordinatekit.crf.annotator.RetokenizeRunner;
import org.coordinatekit.crf.annotator.ReviewRunner;
import org.coordinatekit.crf.annotator.TaggingInterface;
import org.coordinatekit.crf.annotator.TrainingDataReviewer;
import org.coordinatekit.crf.annotator.terminal.TerminalTaggingInterface;
import org.coordinatekit.crf.core.CrfException;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.configuration.AssembledFeatureExtractors;
import org.coordinatekit.crf.core.feature.configuration.FeatureConfiguration;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.jline.terminal.Terminal;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Function;

/**
 * Builds the runner factories that turn a resolved {@link ResolvedServices} set into an
 * {@link Annotator}, {@link RetokenizeReviewer}, or {@link TrainingDataReviewer}.
 *
 * <p>
 * Resolution and model loading happen eagerly when a factory is requested, so a missing tag
 * provider or an unreadable model fails with a {@link CrfStartupException} before the runner opens
 * a terminal. The returned factory only assembles the terminal-bound objects when the runner
 * invokes it.
 *
 * <p>
 * The resolved services are untyped (see {@link ResolvedServices}); assembly therefore uses raw
 * builders and unchecked casts. There is no separate coherence check because none is needed: the
 * resolved full feature extractor and tag provider are shared into both the tagger and the
 * annotator/reviewer's verbose view, so their feature and tag types agree by construction. The key
 * feature extractor feeds the key view only, where its feature type is display-only — a mismatch
 * could at worst mis-render features, never throw. The only residual risk is a non-conformant
 * {@link org.coordinatekit.crf.core.tag.CrfTaggerLoader} that ignores those arguments instead of
 * building the tagger over them.
 *
 * <p>
 * The {@code crf} command reads and writes XML only, so every assembler gives its builder an
 * {@link XmlTrainingData}.
 */
@NullMarked
final class ResolvedServicesFactory {
    private static final String MISSING_FEATURE_EXTRACTOR_WARNING = "Warning: no FullFeatureExtractor is registered; the model will tag without features. Register a"
            + " FullFeatureExtractor for real features — a loaded model's suggestions are only"
            + " meaningful if it was trained with the same extractor.";

    private ResolvedServicesFactory() {
        throw new UnsupportedOperationException(
                "ResolvedServicesFactory is a utility class and cannot be instantiated"
        );
    }

    // The production path: builds the terminal-bound tagging interface, then delegates the extractor
    // routing to the package-private seam below.
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Annotator<?> annotator(
            ResolvedServices resolvedServices,
            @Nullable CrfTagger<?> tagger,
            Terminal terminal,
            double threshold
    ) {
        warnIfMissingFeatureExtractor(resolvedServices, tagger, terminal);
        TagProvider tagProvider = resolvedServices.tagProvider();
        TerminalTaggingInterface taggingInterface = TerminalTaggingInterface.builder()
                .tagProvider(tagProvider)
                .terminal(terminal)
                .threshold(threshold)
                .featureFormat(resolvedServices.featureFormat())
                .build();
        return annotator(resolvedServices, tagger, terminal, taggingInterface);
    }

    /**
     * Assembles an annotator over a supplied tagging interface, routing the key feature extractor to
     * the key view and the full feature extractor to the verbose view.
     *
     * <p>
     * This is the wiring seam exercised by tests: the production overload builds a
     * {@link TerminalTaggingInterface} and delegates here, while a test can supply a capturing
     * interface to observe which extractor reaches which view.
     */
    // The services are discovered independently, so their feature and tag types cannot be proven to
    // agree at compile time; the builders are driven raw and the result is returned as Annotator<?>.
    @SuppressWarnings({"rawtypes", "unchecked"})
    static Annotator<?> annotator(
            ResolvedServices resolvedServices,
            @Nullable CrfTagger<?> tagger,
            Terminal terminal,
            TaggingInterface taggingInterface
    ) {
        TagProvider tagProvider = resolvedServices.tagProvider();
        return Annotator.builder()
                .tagProvider(tagProvider)
                .trainingData(new XmlTrainingData(tagProvider))
                .taggingInterface(taggingInterface)
                .terminal(terminal)
                .tokenizer(resolvedServices.tokenizer())
                .featureExtractor(resolvedServices.keyFeatureExtractor())
                .verboseFeatureExtractor(resolvedServices.fullFeatureExtractor())
                .tagger(tagger)
                .build();
    }

    /**
     * Resolves the services, loads the optional model, and returns a factory that assembles an
     * annotator on the runner's terminal.
     *
     * @param servicesBuilder the builder whose {@link ResolvedServices.Builder#resolve() resolve}
     *        supplies the services
     * @param modelPath the model to load, or {@code null} to run without tag suggestions
     * @return a factory for {@link AnnotatorRunner}
     * @throws CrfStartupException if the services cannot be resolved or the model is not valid
     * @throws IOException if reading the model fails
     */
    static AnnotatorRunner.AnnotatorFactory annotatorFactory(
            ResolvedServices.Builder servicesBuilder,
            @Nullable Path modelPath
    ) throws IOException {
        ResolvedServices resolvedServices = servicesBuilder.resolve();
        CrfTagger<?> tagger = resolvedServices.loadTagger(modelPath);
        return (configuration, terminal) -> annotator(resolvedServices, tagger, terminal, configuration.threshold());
    }

    /**
     * Loads {@code file} as a feature configuration and wires the assembled full extractor, and the key
     * extractor when a node was marked key, onto {@code builder} as explicit overrides, or does nothing
     * when {@code file} is {@code null}.
     *
     * @param builder the services builder to wire the assembled extractors onto
     * @param file the feature-configuration file to load, or {@code null} to leave the builder
     *        untouched
     * @throws CrfStartupException if more than one feature configuration parser is registered, a
     *         feature extractor factory is duplicated or invalidly declared, {@code file} cannot be
     *         parsed, or its content is invalid
     * @throws UncheckedIOException if reading {@code file}, or a resource it names, fails
     */
    static void applyFeatureConfiguration(ResolvedServices.Builder builder, @Nullable Path file) {
        applyFeatureConfiguration(builder, file, FeatureConfiguration::load);
    }

    /**
     * Applies the feature configuration that {@code loader} reads from {@code file}. Tests use this
     * overload to make loading fail with a chosen exception.
     *
     * @param builder the services builder to wire the assembled extractors onto
     * @param file the feature-configuration file to load, or {@code null} to leave the builder
     *        untouched
     * @param loader reads and assembles the extractors declared in {@code file}
     * @throws CrfStartupException if {@code loader} throws a {@link CrfException}
     */
    static void applyFeatureConfiguration(
            ResolvedServices.Builder builder,
            @Nullable Path file,
            Function<Path, AssembledFeatureExtractors> loader
    ) {
        if (file == null) {
            return;
        }
        try {
            AssembledFeatureExtractors extractors = loader.apply(file);
            builder.fullFeatureExtractor(extractors.fullFeatureExtractor());
            extractors.keyFeatureExtractor().ifPresent(builder::keyFeatureExtractor);
        } catch (RuntimeException exception) {
            if (!(exception instanceof CrfException)) {
                throw exception;
            }
            throw CrfStartupException.loadFailure("feature configuration from " + file, exception);
        }
    }

    /**
     * Rejects a file named on the command line that is missing, unreadable, or a directory, so a
     * mistyped path fails before anything is loaded.
     *
     * @param description what the file is, such as {@code "input file"}
     * @param file the file to check, or {@code null} when the option was not given
     * @throws CrfStartupException if {@code file} cannot be read as a file
     */
    static void requireReadableFile(String description, @Nullable Path file) {
        if (file != null && (!Files.isReadable(file) || Files.isDirectory(file))) {
            throw new CrfStartupException(description + " does not exist or is not readable: " + file);
        }
    }

    // See annotator(...): the production path builds the tagging interface, then delegates the
    // extractor routing to the package-private seam below.
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static RetokenizeReviewer<?> reviewer(
            ResolvedServices resolvedServices,
            @Nullable CrfTagger<?> tagger,
            Terminal terminal,
            double threshold
    ) {
        warnIfMissingFeatureExtractor(resolvedServices, tagger, terminal);
        TagProvider tagProvider = resolvedServices.tagProvider();
        TerminalTaggingInterface taggingInterface = TerminalTaggingInterface.builder()
                .tagProvider(tagProvider)
                .terminal(terminal)
                .threshold(threshold)
                .featureFormat(resolvedServices.featureFormat())
                .build();
        return reviewer(resolvedServices, tagger, terminal, taggingInterface);
    }

    /**
     * Assembles a reviewer over a supplied tagging interface, routing the key feature extractor to the
     * key view and the full feature extractor to the verbose view.
     *
     * <p>
     * The reviewer counterpart to
     * {@link #annotator(ResolvedServices, CrfTagger, Terminal, TaggingInterface)}; the two seams stay
     * symmetric so a wiring swap is caught on either path.
     */
    // See annotator(...): the same erasure gap applies to the reviewer's services.
    @SuppressWarnings({"rawtypes", "unchecked"})
    static RetokenizeReviewer<?> reviewer(
            ResolvedServices resolvedServices,
            @Nullable CrfTagger<?> tagger,
            Terminal terminal,
            TaggingInterface taggingInterface
    ) {
        TagProvider tagProvider = resolvedServices.tagProvider();
        return RetokenizeReviewer.builder()
                .tagProvider(tagProvider)
                .trainingData(new XmlTrainingData(tagProvider))
                .taggingInterface(taggingInterface)
                .terminal(terminal)
                .tokenizer(resolvedServices.tokenizer())
                .featureExtractor(resolvedServices.keyFeatureExtractor())
                .verboseFeatureExtractor(resolvedServices.fullFeatureExtractor())
                .tagger(tagger)
                .build();
    }

    /**
     * Resolves the services, loads the optional model, and returns a factory that assembles a reviewer
     * on the runner's terminal.
     *
     * @param servicesBuilder the builder whose {@link ResolvedServices.Builder#resolve() resolve}
     *        supplies the services
     * @param modelPath the model to load, or {@code null} to re-tag without tag suggestions
     * @return a factory for {@link RetokenizeRunner}
     * @throws CrfStartupException if the services cannot be resolved or the model is not valid
     * @throws IOException if reading the model fails
     */
    static RetokenizeRunner.ReviewerFactory reviewerFactory(
            ResolvedServices.Builder servicesBuilder,
            @Nullable Path modelPath
    ) throws IOException {
        ResolvedServices resolvedServices = servicesBuilder.resolve();
        CrfTagger<?> tagger = resolvedServices.loadTagger(modelPath);
        return (configuration, terminal) -> reviewer(resolvedServices, tagger, terminal, configuration.threshold());
    }

    // See annotator(...): the production path builds the tagging interface, then delegates the
    // extractor routing to the package-private seam below. The one threshold goes to both the
    // interface and the reviewer, so a highlighted row is what explains why a sequence was flagged.
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static TrainingDataReviewer<?> trainingDataReviewer(
            ResolvedServices resolvedServices,
            CrfTagger<?> tagger,
            Terminal terminal,
            double threshold
    ) {
        warnIfMissingFeatureExtractor(resolvedServices, tagger, terminal);
        TagProvider tagProvider = resolvedServices.tagProvider();
        TerminalTaggingInterface taggingInterface = TerminalTaggingInterface.builder()
                .tagProvider(tagProvider)
                .terminal(terminal)
                .threshold(threshold)
                .featureFormat(resolvedServices.featureFormat())
                .build();
        return trainingDataReviewer(resolvedServices, tagger, terminal, threshold, taggingInterface);
    }

    /**
     * Assembles a training data reviewer over a supplied tagging interface, routing the key feature
     * extractor to the key view and the full feature extractor to the verbose view.
     *
     * <p>
     * No tokenizer is set, because the reviewer uses the tagger's.
     */
    // See annotator(...): the same erasure gap applies to the reviewer's services.
    @SuppressWarnings({"rawtypes", "unchecked"})
    static TrainingDataReviewer<?> trainingDataReviewer(
            ResolvedServices resolvedServices,
            CrfTagger<?> tagger,
            Terminal terminal,
            double threshold,
            TaggingInterface taggingInterface
    ) {
        TagProvider tagProvider = resolvedServices.tagProvider();
        return TrainingDataReviewer.builder()
                .tagProvider(tagProvider)
                .trainingData(new XmlTrainingData(tagProvider))
                .taggingInterface(taggingInterface)
                .terminal(terminal)
                .threshold(threshold)
                .featureExtractor(resolvedServices.keyFeatureExtractor())
                .verboseFeatureExtractor(resolvedServices.fullFeatureExtractor())
                .tagger(tagger)
                .build();
    }

    /**
     * Resolves the services, loads the model, and returns a factory that assembles a training data
     * reviewer on the runner's terminal.
     *
     * @param servicesBuilder the builder whose {@link ResolvedServices.Builder#resolve() resolve}
     *        supplies the services
     * @param modelPath the model that scores the stored tags
     * @return a factory for {@link ReviewRunner}
     * @throws CrfStartupException if the services cannot be resolved or the model is not valid
     * @throws IOException if reading the model fails
     */
    static ReviewRunner.ReviewerFactory trainingDataReviewerFactory(
            ResolvedServices.Builder servicesBuilder,
            Path modelPath
    ) throws IOException {
        ResolvedServices resolvedServices = servicesBuilder.resolve();
        CrfTagger<?> tagger = Objects
                .requireNonNull(resolvedServices.loadTagger(modelPath), "a model path must load a tagger");
        return (
                configuration,
                terminal) -> trainingDataReviewer(resolvedServices, tagger, terminal, configuration.threshold());
    }

    /**
     * Writes a warning to {@code terminal} when a model was loaded but {@code resolvedServices}
     * resolved without a full feature extractor, and flushes it.
     *
     * <p>
     * The warning is model-centric — a missing extractor only undermines a loaded model's suggestions —
     * so it stays silent when no model was loaded ({@code tagger == null}). It keys on the full
     * extractor because that is the one the model is built over.
     *
     * @param resolvedServices the resolved set of services
     * @param tagger the loaded tagger, or {@code null} when no model was supplied
     * @param terminal the terminal to warn on
     */
    private static void warnIfMissingFeatureExtractor(
            ResolvedServices resolvedServices,
            @Nullable CrfTagger<?> tagger,
            Terminal terminal
    ) {
        if (tagger != null && resolvedServices.fullFeatureExtractor() == null) {
            terminal.writer().write(MISSING_FEATURE_EXTRACTOR_WARNING + System.lineSeparator());
            terminal.writer().flush();
        }
    }
}
