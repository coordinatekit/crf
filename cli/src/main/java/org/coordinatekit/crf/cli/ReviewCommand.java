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

import org.coordinatekit.crf.annotator.ReviewConfiguration;
import org.coordinatekit.crf.annotator.ReviewRunner;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.Callable;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Spec;

/**
 * The {@code review} subcommand: parses the standard flags into a {@link ReviewConfiguration} and
 * delegates to {@link ReviewRunner}.
 *
 * <p>
 * The peer of {@link RetokenizeCommand} for the label review flow, with one difference: a model is
 * required, because its scores decide which sequences to present. This class owns only argument
 * parsing; picocli handles the {@code --help} / {@code --version} short-circuit and maps a rejected
 * argument list to exit {@code 2}, and a bad threshold or start position is translated to the same
 * exit {@code 2}. The domain services are resolved through {@link ResolvedServicesFactory} before
 * the runner opens a terminal; the interactive-terminal precondition, the fresh-pass precondition,
 * and the remaining exit codes live in {@link ReviewRunner}.
 *
 * <p>
 * Exit codes:
 *
 * <ul>
 * <li>{@code 0}: the review completed or was stopped by the user (or {@code --help} was
 * requested);</li>
 * <li>{@code 1}: the services could not be resolved, the terminal could not be opened, a
 * precondition was violated, or the review failed;</li>
 * <li>{@code 2}: the arguments were rejected (missing required flag, invalid threshold or start
 * position, unknown option, …).</li>
 * </ul>
 */
@NullMarked
@Command(name = "review", mixinStandardHelpOptions = true, versionProvider = CrfVersionProvider.class, description = "Find the sequences in an XML training-data file whose stored tags a model "
        + "considers unlikely, re-tag them via an interactive prompt, and write a corrected XML file.")
final class ReviewCommand implements Callable<Integer> {
    @Option(names = "--feature-configuration", description = "Feature-configuration file (for example features.xml) "
            + "that declares the extractors to use. Optional; overrides any registered feature extractor.")
    @Nullable
    Path featureConfiguration;

    @Option(names = {"-i", "--input"}, required = true, description = "XML training-data file to review.")
    @Nullable
    Path input;

    @Option(names = {"-m", "--model"}, required = true, description = "Path to the serialized model that scores the "
            + "stored tags.")
    @Nullable
    Path model;

    @Option(names = {"-o", "--output"}, required = true, description = "XML output file; must be absent or empty.")
    @Nullable
    Path output;

    private final ResolvedServices.Builder servicesBuilder;

    @Spec
    @Nullable
    CommandSpec spec;

    @Option(names = "--start-at", defaultValue = ReviewConfiguration.DEFAULT_START_AT_TEXT, description = "Position "
            + "of the first sequence to present, counting from 1. Use digits only: 1001, not 1,001. Earlier "
            + "sequences are written as stored (default ${DEFAULT-VALUE}).")
    int startAt;

    @Option(names = "--tagger-loader", description = "Name of the model loader to select when more than one is on "
            + "the classpath (for example \"mallet\"). Optional; a single registered loader is selected automatically.")
    @Nullable
    String taggerLoader;

    @Option(names = {"-t",
                    "--threshold"}, defaultValue = ReviewConfiguration.DEFAULT_THRESHOLD_TEXT, description = "Score below which a stored tag flags its sequence (in [0.0, 1.0]; "
                            + "default ${DEFAULT-VALUE}).")
    double threshold;

    ReviewCommand(ResolvedServices.Builder servicesBuilder) {
        this.servicesBuilder = servicesBuilder;
    }

    @Override
    public Integer call() throws IOException {
        ReviewConfiguration configuration = configuration();
        ReviewRunner.ReviewerFactory factory;
        try {
            ResolvedServicesFactory.requireReadableFile("input file", input);
            ResolvedServicesFactory.requireReadableFile("feature configuration file", featureConfiguration);
            ResolvedServicesFactory.requireReadableFile("model file", model);
            ResolvedServicesFactory.applyFeatureConfiguration(servicesBuilder, featureConfiguration);
            servicesBuilder.taggerLoaderName(taggerLoader);
            factory = ResolvedServicesFactory.trainingDataReviewerFactory(servicesBuilder, configuration.model());
        } catch (CrfStartupException exception) {
            commandLine().getErr().println(exception.getMessage());
            return 1;
        }
        return ReviewRunner.run(configuration, factory);
    }

    private CommandLine commandLine() {
        return Objects.requireNonNull(spec, "spec must be injected by picocli").commandLine();
    }

    /**
     * Builds the configuration from the parsed flags. Package-private so the parsing seam can be
     * asserted directly.
     *
     * @return the parsed configuration
     * @throws ParameterException if the threshold is outside {@code [0.0, 1.0]} or the start position
     *         is less than {@code 1}
     */
    ReviewConfiguration configuration() {
        try {
            return ReviewConfiguration.builder()
                    .input(Objects.requireNonNull(input, "input must not be null after parsing"))
                    .model(Objects.requireNonNull(model, "model must not be null after parsing"))
                    .output(Objects.requireNonNull(output, "output must not be null after parsing"))
                    .startAt(startAt)
                    .threshold(threshold)
                    .build();
        } catch (IllegalArgumentException exception) {
            throw new ParameterException(commandLine(), exception.getMessage());
        }
    }
}
