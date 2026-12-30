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

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

import picocli.CommandLine;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Spec;

/**
 * The options and startup steps that every {@code crf} subcommand shares, mixed into a command with
 * {@link picocli.CommandLine.Mixin}.
 *
 * <p>
 * An option belongs here only when it means the same thing to every subcommand. Options such as
 * {@code --model} and {@code --threshold} differ between them, so each command declares its own.
 */
@NullMarked
final class SubcommandOptions {
    /** Assembles a runner factory from a services builder that the shared options have configured. */
    interface FactoryAssembler<F> {
        F assemble(ResolvedServices.Builder servicesBuilder) throws IOException;
    }

    /** The highlighting threshold of a session command when {@code --threshold} is not given. */
    static final String DEFAULT_THRESHOLD_TEXT = "0.80";

    @Option(names = "--feature-configuration", description = "Feature-configuration file (for example features.xml) "
            + "that declares the extractors to use. Optional; overrides any registered feature extractor.")
    @Nullable
    Path featureConfiguration;

    private final ResolvedServices.Builder servicesBuilder;

    // MIXEE injects the spec of the command that mixes this in, not the spec of the mixin itself.
    @Spec(Spec.Target.MIXEE)
    @Nullable
    CommandSpec spec;

    @Option(names = "--tagger-loader", description = "Name of the model loader to select when more than one is on "
            + "the classpath (for example \"mallet\"). Optional; a single registered loader is selected automatically.")
    @Nullable
    String taggerLoader;

    SubcommandOptions(ResolvedServices.Builder servicesBuilder) {
        this.servicesBuilder = servicesBuilder;
    }

    /**
     * Checks the named files, applies the shared options to the services builder, and assembles the
     * command's runner factory. A startup failure is printed to the command's error stream.
     *
     * @param input the input file named on the command line, or {@code null} if none was given
     * @param model the model file named on the command line, or {@code null} if none was given
     * @param assembler assembles the factory from the configured services builder
     * @return the factory, or an empty result if startup failed
     * @throws IOException if the assembler fails to read a file
     */
    <F> Optional<F> assembleFactory(@Nullable Path input, @Nullable Path model, FactoryAssembler<F> assembler)
            throws IOException {
        try {
            ResolvedServicesFactory.requireReadableFile("input file", input);
            configureServices(model);
            return Optional.of(assembler.assemble(servicesBuilder));
        } catch (CrfStartupException exception) {
            commandLine().getErr().println(exception.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Returns the command line of the command that mixes in these options.
     *
     * @return the command line
     */
    CommandLine commandLine() {
        return Objects.requireNonNull(spec, "spec must be injected by picocli").commandLine();
    }

    /**
     * Returns the name of the command as it was typed, such as {@code crf revisit}.
     *
     * @return the qualified name of the command that mixes in these options
     */
    String commandName() {
        return commandLine().getCommandSpec().qualifiedName();
    }

    /** Checks the files that configure the services and applies the shared options to the builder. */
    private void configureServices(@Nullable Path model) {
        ResolvedServicesFactory.requireReadableFile("feature configuration file", featureConfiguration);
        ResolvedServicesFactory.requireReadableFile("model file", model);
        ResolvedServicesFactory.applyFeatureConfiguration(servicesBuilder, featureConfiguration);
        servicesBuilder.taggerLoaderName(taggerLoader);
    }

    /**
     * Rejects a highlighting threshold that is outside {@code [0.0, 1.0]}.
     *
     * @param threshold the parsed value of {@code --threshold}
     * @throws ParameterException if {@code threshold} is outside {@code [0.0, 1.0]} or is {@code NaN}
     */
    void requireThreshold(double threshold) {
        if (Double.isNaN(threshold) || threshold < 0.0 || threshold > 1.0) {
            throw new ParameterException(commandLine(), "threshold must be in [0.0, 1.0], got: " + threshold);
        }
    }

    /**
     * Checks the named feature-configuration and model files, applies the shared options to the
     * services builder, and resolves the services. A startup failure, including a model with no loader
     * to read it, is printed as one line to the command's error stream, after the command name.
     *
     * <p>
     * The input is not checked here, because the session runner checks it after the services resolve.
     *
     * @param model the model file named on the command line, or {@code null} if none was given
     * @return the services, or an empty result if startup failed
     */
    Optional<ResolvedServices> resolveServices(@Nullable Path model) {
        try {
            configureServices(model);
            ResolvedServices services = servicesBuilder.resolve();
            if (model != null) {
                services.requireTaggerLoader(model);
            }
            return Optional.of(services);
        } catch (CrfStartupException exception) {
            commandLine().getErr()
                    .println(commandName() + ": " + String.valueOf(exception.getMessage()).replaceAll("\\R+", " "));
            return Optional.empty();
        }
    }
}
