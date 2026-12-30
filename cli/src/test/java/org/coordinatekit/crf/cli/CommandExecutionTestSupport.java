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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.coordinatekit.crf.core.StringTagProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import picocli.CommandLine;

/**
 * Shared execution contract for the {@code annotate}, {@code retokenize}, {@code review}, and
 * {@code revisit} subcommands: the exit codes picocli produces for help, a startup failure, a
 * rejected argument list, and the version flag. These cases never touch a session, so they live
 * here once; each command's parsing is tested in its own subclass. Subclasses supply the command
 * under test via {@link #commandName} and {@link #newCommand}, and override {@link #requiresModel}
 * when the command cannot be parsed without {@code --model}. The input and model contents are
 * irrelevant to every case here, so an empty file stands in where a case must pass the file checks,
 * and a neutral literal where the arguments are rejected first.
 */
abstract class CommandExecutionTestSupport {
    private record Execution(int exitCode, String out, String err) {}

    record ExitTwoParameters(String name, List<String> arguments, List<String> expectedErrorSubstrings) {}

    @RegisterExtension
    final CapturedStandardStreams streams = new CapturedStandardStreams();

    /** Asserts that {@code arguments} exit {@code 2} with every expected substring on stderr. */
    void assertExitsTwo(List<String> expectedErrorSubstrings, String... arguments) {
        Execution execution = execute(arguments);

        assertEquals(2, execution.exitCode());
        for (String expected : expectedErrorSubstrings) {
            assertTrue(
                    execution.err().contains(expected),
                    "expected stderr to contain '" + expected + "'; was: " + execution.err()
            );
        }
    }

    static void assertMessageContains(Throwable exception, String... fragments) {
        String message = exception.getMessage();
        assertNotNull(message, "expected a detail message");
        for (String fragment : fragments) {
            assertTrue(message.contains(fragment), "expected message to contain \"" + fragment + "\"; was: " + message);
        }
    }

    /** Returns the name of the subcommand under test, such as {@code revisit}. */
    abstract String commandName();

    private Execution execute(String... arguments) {
        return execute(ResolvedServices.builder(), arguments);
    }

    private Execution execute(ResolvedServices.Builder servicesBuilder, String... arguments) {
        CommandLine commandLine = new CommandLine(newCommand(servicesBuilder));
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        commandLine.setOut(new PrintWriter(out));
        commandLine.setErr(new PrintWriter(err));
        int exitCode = commandLine.execute(arguments);
        // A session runner reports to the standard error stream rather than to picocli's writer.
        String standardError = standardErrorLines().stream()
                .map(line -> line + System.lineSeparator())
                .collect(Collectors.joining());
        return new Execution(exitCode, out.toString(), err + standardError);
    }

    @Test
    void execute__helpFlagPrintsUsageAndReturnsZero() {
        // ACT //
        Execution execution = execute("--help");

        // ASSERT //
        assertEquals(0, execution.exitCode());
        assertTrue(execution.out().contains("--input"), "help should list the options; was: " + execution.out());
    }

    @Test
    void execute__malformedFeatureConfigurationFailsFast(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        // Proves --feature-configuration reaches ResolvedServicesFactory.applyFeatureConfiguration before
        // the tag provider is resolved, mirroring execute__unknownTaggerLoaderNameFailsFast.
        Path file = tempDirectory.resolve("features.xml");
        Files.writeString(file, "not xml");
        Path input = Files.createFile(tempDirectory.resolve("input"));
        Path model = Files.createFile(tempDirectory.resolve("model"));

        // ACT //
        Execution execution = execute(
                withRequiredModel(
                        model.toString(),
                        "--input",
                        input.toString(),
                        "--output",
                        "output.xml",
                        "--feature-configuration",
                        file.toString()
                )
        );

        // ASSERT //
        assertEquals(1, execution.exitCode());
        assertTrue(
                execution.err().contains("failed to load feature configuration from " + file),
                "stderr should name the malformed file; was: " + execution.err()
        );
    }

    @Test
    void execute__missingComponentsReturnsExitCodeOne(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = Files.createFile(tempDirectory.resolve("input"));
        Path model = Files.createFile(tempDirectory.resolve("model"));

        // ACT //
        Execution execution = execute(
                withRequiredModel(model.toString(), "--input", input.toString(), "--output", "output.xml")
        );

        // ASSERT //
        assertEquals(1, execution.exitCode());
        assertTrue(
                execution.err().contains("TagProvider"),
                "stderr should guide the user to register a TagProvider; was: " + execution.err()
        );
    }

    static Stream<ExitTwoParameters> execute__rejectsBadArguments() {
        return Stream.of(
                new ExitTwoParameters(
                        "missing_input",
                        List.of("--output", "output.xml"),
                        List.of("Missing required option: '--input=<input>'")
                ),
                new ExitTwoParameters(
                        "missing_output",
                        List.of("--input", "input"),
                        List.of("Missing required option: '--output=<output>'")
                ),
                new ExitTwoParameters(
                        "threshold_negative",
                        List.of("--input", "input", "--output", "output.xml", "--threshold", "-0.1"),
                        List.of("threshold must be in [0.0, 1.0], got: -0.1")
                ),
                new ExitTwoParameters(
                        "threshold_above_one",
                        List.of("--input", "input", "--output", "output.xml", "--threshold", "1.1"),
                        List.of("threshold must be in [0.0, 1.0], got: 1.1")
                ),
                new ExitTwoParameters(
                        "unknown_flag",
                        List.of("--input", "input", "--output", "output.xml", "--bogus", "value"),
                        List.of("bogus", "Unknown option")
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void execute__rejectsBadArguments(ExitTwoParameters parameters) {
        // ACT & ASSERT //
        assertExitsTwo(
                parameters.expectedErrorSubstrings(),
                withRequiredModel("model", parameters.arguments().toArray(String[]::new))
        );
    }

    @Test
    void execute__unknownTaggerLoaderNameFailsFast(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = Files.createFile(tempDirectory.resolve("input"));
        Path model = Files.createFile(tempDirectory.resolve("model"));

        // ACT //
        // mallet is the only loader bundled on the CLI classpath, so an unknown --tagger-loader name fails
        // during resolution (before the tag provider is read), proving the flag reaches the services
        // builder.
        Execution execution = execute(
                withRequiredModel(
                        model.toString(),
                        "--input",
                        input.toString(),
                        "--output",
                        "output.xml",
                        "--tagger-loader",
                        "nope"
                )
        );

        // ASSERT //
        assertEquals(1, execution.exitCode());
        assertTrue(execution.err().contains("nope"), "stderr should name the unknown loader; was: " + execution.err());
    }

    record UnreadableFileParameters(String name, String option, String fileName, String expectedDescription) {}

    static Stream<UnreadableFileParameters> execute__unreadableFileReturnsExitCodeOne() {
        return Stream.of(
                new UnreadableFileParameters(
                        "feature_configuration_missing",
                        "--feature-configuration",
                        "missing",
                        "feature configuration file"
                ),
                new UnreadableFileParameters("model_missing", "--model", "missing", "model file")
        );
    }

    @MethodSource
    @ParameterizedTest
    void execute__unreadableFileReturnsExitCodeOne(UnreadableFileParameters parameters, @TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        Path input = Files.createFile(tempDirectory.resolve("input"));
        Path model = Files.createFile(tempDirectory.resolve("model"));
        Path unreadable = tempDirectory.resolve(parameters.fileName());
        List<String> arguments = new ArrayList<>(List.of("--input", input.toString(), "--output", "output.xml"));
        arguments.addAll(List.of(parameters.option(), unreadable.toString()));

        // picocli rejects a repeated option, so the case that names a model supplies the only one.
        String[] allArguments = parameters.option().equals("--model") ? arguments.toArray(String[]::new)
                : withRequiredModel(model.toString(), arguments.toArray(String[]::new));

        // ACT //
        Execution execution = execute(allArguments);

        // ASSERT //
        assertEquals(1, execution.exitCode());
        assertEquals(
                startupFailurePrefix() + parameters.expectedDescription() + " does not exist or is not readable: "
                        + unreadable + System.lineSeparator(),
                execution.err()
        );
    }

    record UnreadableInputParameters(String name, String fileName) {}

    static Stream<UnreadableInputParameters> execute__unreadableInputReturnsExitCodeOne() {
        return Stream.of(
                new UnreadableInputParameters("input_directory", "directory"),
                new UnreadableInputParameters("input_missing", "missing")
        );
    }

    @MethodSource
    @ParameterizedTest
    void execute__unreadableInputReturnsExitCodeOne(UnreadableInputParameters parameters, @TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        Files.createDirectory(tempDirectory.resolve("directory"));
        Path model = Files.createFile(tempDirectory.resolve("model"));
        Path input = tempDirectory.resolve(parameters.fileName());
        // A session command resolves its services before it checks the input, so they have to resolve.
        ResolvedServices.Builder servicesBuilder = ResolvedServices.builder()
                .tagProvider(new StringTagProvider(Set.of("NN"), "NN"));

        // ACT //
        Execution execution = execute(
                servicesBuilder,
                withRequiredModel(
                        model.toString(),
                        "--input",
                        input.toString(),
                        "--output",
                        tempDirectory.resolve("output.xml").toString()
                )
        );

        // ASSERT //
        assertEquals(1, execution.exitCode());
        assertEquals(unreadableInputMessage(input) + System.lineSeparator(), execution.err());
    }

    @Test
    void execute__versionFlagPrintsVersionAndReturnsZero() {
        // ACT //
        Execution execution = execute("--version");

        // ASSERT //
        assertEquals(0, execution.exitCode());
        assertFalse(execution.out().isBlank(), "version output should not be blank");
        assertTrue(
                execution.out().contains("crf (development build)"),
                "version output should be the documented loose-classpath fallback; was: " + execution.out()
        );
    }

    abstract Callable<Integer> newCommand(ResolvedServices.Builder servicesBuilder);

    /** Whether the command under test requires {@code --model}. */
    boolean requiresModel() {
        return false;
    }

    /** Returns the lines written to the standard error stream, without SLF4J's own. */
    List<String> standardErrorLines() {
        return streams.err().lines().filter(line -> !line.startsWith("SLF4J(")).toList();
    }

    /** Returns what the command under test puts in front of the message of a startup failure. */
    String startupFailurePrefix() {
        // The command stands alone in the shared cases, so it has no "crf" in front of its name.
        return commandName() + ": ";
    }

    /** Returns the message that the command under test prints for an input it cannot read. */
    String unreadableInputMessage(Path input) {
        return commandName() + ": The input " + input
                + (Files.isDirectory(input) ? " is a directory." : " does not exist.");
    }

    /** Returns {@code arguments}, followed by {@code --model model} when the command requires one. */
    String[] withRequiredModel(String model, String... arguments) {
        List<String> allArguments = new ArrayList<>(List.of(arguments));
        if (requiresModel()) {
            allArguments.addAll(List.of("--model", model));
        }
        return allArguments.toArray(String[]::new);
    }
}
