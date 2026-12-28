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

import org.coordinatekit.crf.annotator.AnnotatorConfiguration;
import org.coordinatekit.crf.annotator.AnnotatorRunner;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.Callable;

import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;

/**
 * The {@code annotate} subcommand: parses the standard flags into an {@link AnnotatorConfiguration}
 * and delegates to {@link AnnotatorRunner}.
 *
 * <p>
 * This command owns only argument parsing; picocli handles the {@code --help} / {@code --version}
 * short-circuit and maps a rejected argument list to exit {@code 2}. A bad threshold is translated
 * to the same exit {@code 2} by re-throwing the builder's validation as a
 * {@link ParameterException}. The domain services are resolved through
 * {@link ResolvedServicesFactory} before the runner opens a terminal, so a missing tag provider or
 * unreadable model fails fast with exit {@code 1}; the remaining exit codes and the
 * interactive-terminal precondition live in {@link AnnotatorRunner}.
 *
 * <p>
 * Exit codes:
 *
 * <ul>
 * <li>{@code 0} — annotation completed (or {@code --help} was requested);</li>
 * <li>{@code 1} — the services could not be resolved, the terminal could not be opened, or the
 * annotation run failed;</li>
 * <li>{@code 2} — picocli rejected the arguments (missing required flag, invalid threshold, unknown
 * option, …).</li>
 * </ul>
 */
@NullMarked
@Command(name = "annotate", mixinStandardHelpOptions = true, versionProvider = CrfVersionProvider.class, description = "Walk an input file line-by-line, tag each sequence via an interactive "
        + "prompt, and append accepted sequences to an XML training-data file.")
final class AnnotatorCommand implements Callable<Integer> {
    @Option(names = {"-i",
                    "--input"}, required = true, description = "Plain-text input file (UTF-8), one sequence per line.")
    @Nullable
    Path input;

    @Option(names = {"-m", "--model"}, description = "Path to a serialized model. Optional; if absent the annotator "
            + "runs without tag suggestions.")
    @Nullable
    Path model;

    @Mixin
    private final SubcommandOptions options;

    @Option(names = {"-o", "--output"}, required = true, description = "XML output file; created or appended.")
    @Nullable
    Path output;

    @Option(names = {"-t",
                    "--threshold"}, defaultValue = AnnotatorConfiguration.DEFAULT_THRESHOLD_TEXT, description = "Confidence below which tokens are highlighted (in [0.0, 1.0]; "
                            + "default ${DEFAULT-VALUE}).")
    double threshold;

    AnnotatorCommand(ResolvedServices.Builder servicesBuilder) {
        this.options = new SubcommandOptions(servicesBuilder);
    }

    @Override
    public Integer call() throws IOException {
        AnnotatorConfiguration configuration = configuration();
        var factory = options
                .assembleFactory(input, model, builder -> ResolvedServicesFactory.annotatorFactory(builder, model));
        if (factory.isEmpty()) {
            return 1;
        }
        return AnnotatorRunner.run(configuration, factory.orElseThrow());
    }

    /**
     * Builds the configuration from the parsed flags. Package-private so the parsing seam can be
     * asserted directly.
     *
     * @return the parsed configuration
     * @throws ParameterException if the threshold is outside {@code [0.0, 1.0]}
     */
    AnnotatorConfiguration configuration() {
        try {
            return AnnotatorConfiguration.builder()
                    .input(Objects.requireNonNull(input, "input must not be null after parsing"))
                    .model(model)
                    .output(Objects.requireNonNull(output, "output must not be null after parsing"))
                    .threshold(threshold)
                    .build();
        } catch (IllegalArgumentException exception) {
            throw new ParameterException(options.commandLine(), exception.getMessage());
        }
    }
}
