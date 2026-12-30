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

import org.coordinatekit.crf.annotator.AnnotationSessionConfiguration;
import org.coordinatekit.crf.annotator.AnnotationSessionRunner;
import org.coordinatekit.crf.annotator.EntryFilters;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;

import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

import static org.coordinatekit.crf.cli.ResolvedServicesFactory.sessionBuilder;

/**
 * The {@code review} subcommand: presents the sequences of an XML training-data file whose stored
 * tags a model considers unlikely, in an {@link org.coordinatekit.crf.annotator.AnnotationSession}.
 *
 * <p>
 * The output holds one entry for each settled entry of the input. An entry that the model agrees
 * with, or that has no tags, is written as read, and running the same command again continues where
 * the last run stopped. A model is required, and the threshold decides which sequences are
 * presented as well as which rows are highlighted.
 *
 * <p>
 * This class parses the arguments, checks the named feature-configuration and model files, and
 * resolves the services. The {@link AnnotationSessionRunner} then checks the input, the output, and
 * the terminal. The model loads last, inside the session factory.
 *
 * <p>
 * Exit codes:
 *
 * <ul>
 * <li>{@code 0}: the session finished or was stopped by the user, there was nothing to do, or
 * {@code --help} or {@code --version} was requested;</li>
 * <li>{@code 1}: startup or the run failed;</li>
 * <li>{@code 2}: the arguments were rejected (missing required flag, invalid threshold, unknown
 * option, …).</li>
 * </ul>
 */
@NullMarked
@Command(name = "review", mixinStandardHelpOptions = true, versionProvider = CrfVersionProvider.class, description = "Present the sequences of an XML training-data file whose stored tags a model "
        + "considers unlikely, and write the result to another file.")
final class ReviewCommand implements Callable<Integer> {
    @Option(names = {"-i", "--input"}, required = true, description = "XML training-data file to review.")
    @Nullable
    Path input;

    @Option(names = {"-m", "--model"}, required = true, description = "Path to the serialized model that scores the "
            + "stored tags.")
    @Nullable
    Path model;

    @Mixin
    private final SubcommandOptions options;

    @Option(names = {"-o",
                    "--output"}, required = true, description = "XML output file; an existing output is continued.")
    @Nullable
    Path output;

    @Option(names = {"-t",
                    "--threshold"}, defaultValue = SubcommandOptions.DEFAULT_THRESHOLD_TEXT, description = "Score below which a stored tag flags its sequence (in [0.0, 1.0]; "
                            + "default ${DEFAULT-VALUE}).")
    double threshold;

    ReviewCommand(ResolvedServices.Builder servicesBuilder) {
        this.options = new SubcommandOptions(servicesBuilder);
    }

    @Override
    public Integer call() throws IOException {
        options.requireThreshold(threshold);
        Optional<ResolvedServices> services = options.resolveServices(model);
        return services.isEmpty() ? 1 : run(services.get(), services.get().tagProvider());
    }

    /** Captures the tag type, so that nothing here needs a raw type. */
    private <T extends Comparable<T>> int run(ResolvedServices services, TagProvider<T> tagProvider)
            throws IOException {
        XmlTrainingData<T> xml = new XmlTrainingData<>(tagProvider);
        AnnotationSessionConfiguration<T> configuration = AnnotationSessionConfiguration.<T>builder()
                .commandName(options.commandName())
                .input(Objects.requireNonNull(input, "input must not be null after parsing"), xml)
                .output(Objects.requireNonNull(output, "output must not be null after parsing"), xml)
                .build();
        return AnnotationSessionRunner.run(configuration, terminal -> {
            CrfTagger<T> tagger = Objects
                    .requireNonNull(services.loadTagger(tagProvider, model), "a model path must load a tagger");
            return sessionBuilder(services, tagProvider, tagger, terminal, threshold)
                    .filter(EntryFilters.doubtful(tagger, threshold))
                    .build();
        });
    }
}
