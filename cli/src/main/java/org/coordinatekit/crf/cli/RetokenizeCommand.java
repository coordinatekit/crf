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
import static org.coordinatekit.crf.core.align.AlignmentModels.exactMatchStrategy;

/**
 * The {@code retokenize} subcommand: presents the sequences of an XML training-data file that the
 * tokenizer now splits differently, in an
 * {@link org.coordinatekit.crf.annotator.AnnotationSession}.
 *
 * <p>
 * The output holds one entry for each settled entry of the input. An entry that is still split as
 * stored, or that has no tags, is written as read, and running the same command again continues
 * where the last run stopped.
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
@Command(name = "retokenize", mixinStandardHelpOptions = true, versionProvider = CrfVersionProvider.class, description = "Present the sequences of an XML training-data file that the tokenizer now "
        + "splits differently, and write the result to another file.")
final class RetokenizeCommand implements Callable<Integer> {
    @Option(names = {"-i",
                    "--input"}, required = true, description = "XML training-data file to bring in line with the tokenizer.")
    @Nullable
    Path input;

    @Option(names = {"-m",
                    "--model"}, description = "Path to a serialized model. Optional; if absent the sequences are "
                            + "tagged without suggestions.")
    @Nullable
    Path model;

    @Mixin
    private final SubcommandOptions options;

    @Option(names = {"-o",
                    "--output"}, required = true, description = "XML output file; an existing output is continued.")
    @Nullable
    Path output;

    @Option(names = {"-t",
                    "--threshold"}, defaultValue = SubcommandOptions.DEFAULT_THRESHOLD_TEXT, description = "Confidence below which tokens are highlighted (in [0.0, 1.0]; "
                            + "default ${DEFAULT-VALUE}).")
    double threshold;

    RetokenizeCommand(ResolvedServices.Builder servicesBuilder) {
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
        return AnnotationSessionRunner.run(
                configuration,
                terminal -> sessionBuilder(
                        services,
                        tagProvider,
                        services.loadTagger(tagProvider, model),
                        terminal,
                        threshold
                ).filter(EntryFilters.misaligned(services.tokenizer(), exactMatchStrategy())).build()
        );
    }
}
