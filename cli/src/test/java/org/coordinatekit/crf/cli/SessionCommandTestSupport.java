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

import static org.coordinatekit.crf.cli.TestCrfTagger.scoring;
import static org.coordinatekit.crf.core.feature.Feature.createFeature;
import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.coordinatekit.crf.core.StringTagProvider;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.FeatureExtractor;
import org.coordinatekit.crf.core.io.EmptyTagSetException;
import org.coordinatekit.crf.core.io.Provenance;
import org.coordinatekit.crf.core.io.ProvenanceSource;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStyle;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import picocli.CommandLine;
import picocli.CommandLine.Model.CommandSpec;

/**
 * The wiring contract of a subcommand that runs a session, on top of
 * {@link CommandExecutionTestSupport}: its flags, and sessions run through
 * {@link CrfLauncher#commandLine(ResolvedServices.Builder)} on a {@link ScriptedTerminal}. The
 * behavior of the session itself is covered by {@code AnnotationSessionTest} and
 * {@code AnnotationSessionRunnerTest} in the annotator module.
 *
 * <p>
 * Subclasses supply the command through {@link #commandName}, {@link #newCommand}, and
 * {@link #inputEntries}. Every input holds, in order, the {@link #passedOverEntries}, and then two
 * entries that the session presents, with the texts {@code 123 Main} and {@code N/A unit}. Each
 * command therefore writes the same entries for those two, for the same answers.
 *
 * <p>
 * A command that {@link #requiresModel requires a model} is given one by {@link #runCommand} and
 * {@code parse} when the arguments name none, and {@link #servicesBuilder} registers a loader whose
 * tagger scores every token {@code NN} at {@code 0.5}.
 *
 * <p>
 * The input is an XML training-data file with a provenance header, and the output carries that
 * header over. A command whose input is in another format overrides {@link #writeInput} and
 * {@link #keepsProvenance}.
 */
abstract class SessionCommandTestSupport extends CommandExecutionTestSupport {
    private static final FeatureExtractor FULL_EXTRACTOR = (sequence, position) -> Set
            .of(createFeature("VERBOSE_" + sequence.get(position).token()));
    private static final FeatureExtractor KEY_EXTRACTOR = (sequence, position) -> Set
            .of(createFeature("KEY_" + sequence.get(position).token()));
    private static final Provenance PROVENANCE = Provenance.builder()
            .addSource(ProvenanceSource.builder("County addresses").build())
            .notes("Tagged by hand.")
            .build();
    /** What a session writes for {@code N/A unit} when it is skipped. */
    private static final TrainingEntry<String> SKIPPED_UNIT = untagged("N/A unit");
    private static final TagProvider<String> TAG_PROVIDER = new StringTagProvider(Set.of("NN", "VB"), "NN");
    static final TrainingEntry<String> TAGGED = tagged(
            TrainingSequence.ofSegments(List.of(token("NN", "the"), excluded(" "), token("VB", "dog")))
    );

    private final StringWriter commandError = new StringWriter();

    @TempDir
    Path modelDirectory;

    @RegisterExtension
    final ScriptedTerminal terminal = new ScriptedTerminal();

    static TrainingEntry<String> acceptedAddress(String firstTag) {
        return tagged(TrainingSequence.ofSegments(List.of(token(firstTag, "123"), excluded(" "), token("NN", "Main"))));
    }

    /** Returns a model file that exists, whose content no loader of these tests reads. */
    private String defaultModel() {
        Path model = modelDirectory.resolve("default-model.bin");
        try {
            if (Files.notExists(model)) {
                Files.createFile(model);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return model.toString();
    }

    /**
     * Returns the text of a training-data file with {@code entries}, under the provenance header when
     * {@link #keepsProvenance} is true.
     */
    String document(Path directory, List<TrainingEntry<String>> entries) throws IOException {
        Path file = directory.resolve("expected.xml");
        // The appending writer would add to the document of an earlier call.
        Files.deleteIfExists(file);
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        if (keepsProvenance()) {
            try (OutputStream stream = Files.newOutputStream(file);
                    TrainingEntryWriter<String> writer = xml.writer(stream, PROVENANCE)) {
                writeEntries(writer, entries);
            }
        } else {
            try (TrainingEntryWriter<String> writer = xml.appendingWriter(file)) {
                writeEntries(writer, entries);
            }
        }
        return Files.readString(file);
    }

    @Test
    void execute__acceptsAndSkipsInPosition(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = writeInput(tempDirectory);
        String originalInput = Files.readString(input);
        Path output = tempDirectory.resolve("out.xml");
        // Gives the first token its second tag, accepts, and then skips.
        terminal.script("1\n2\nA\nS\n");

        // ACT //
        int exitCode = runCommand(servicesBuilder(), "-i", input.toString(), "-o", output.toString());

        // ASSERT //
        assertEquals(0, exitCode);
        assertEquals(
                expectedOutput(tempDirectory, List.of(acceptedAddress("VB"), SKIPPED_UNIT)),
                Files.readString(output)
        );
        assertEquals(originalInput, Files.readString(input), "the input is never modified");
        assertEquals(
                passedOverEntries().isEmpty(),
                terminal.output().contains("Sequence 1 of " + totalSequences()),
                "the first sequence is presented only when nothing is passed over"
        );
    }

    record FeatureViewParameters(String name, String command, boolean expectFullFeatures) {}

    static Stream<FeatureViewParameters> execute__featureView() {
        return Stream.of(
                new FeatureViewParameters("key_view", "F", false),
                new FeatureViewParameters("all_features_view", "FA", true)
        );
    }

    @MethodSource
    @ParameterizedTest
    void execute__featureView(FeatureViewParameters parameters, @TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = writeInput(tempDirectory);
        terminal.script(parameters.command() + "\nX\n");

        // ACT //
        int exitCode = runCommand(
                servicesBuilder().keyFeatureExtractor(KEY_EXTRACTOR).fullFeatureExtractor(FULL_EXTRACTOR),
                "-i",
                input.toString(),
                "-o",
                tempDirectory.resolve("out.xml").toString()
        );

        // ASSERT //
        assertEquals(0, exitCode);
        assertTrue(terminal.output().contains("KEY_123"), "both views show the key features");
        assertEquals(
                parameters.expectFullFeatures(),
                terminal.output().contains("VERBOSE_123"),
                "only the all-features view shows the full extractor's features"
        );
    }

    record LoaderNotCalledParameters(
            String name,
            String inputName,
            String outputName,
            int expectedExitCode,
            String expectedOutput,
            List<String> expectedErrorMessages
    ) {}

    static Stream<LoaderNotCalledParameters> execute__loaderNotCalled() {
        return Stream.of(
                new LoaderNotCalledParameters(
                        "input_missing",
                        "missing",
                        "out.xml",
                        1,
                        "",
                        List.of("The input %1$s does not exist.")
                ),
                new LoaderNotCalledParameters(
                        "output_is_input",
                        "input",
                        "input",
                        1,
                        "",
                        List.of("The input %1$s and the output %2$s are the same file.")
                ),
                new LoaderNotCalledParameters(
                        "output_complete",
                        "input",
                        "complete.xml",
                        0,
                        "%2$s is already complete: it holds all %3$d sequences.",
                        List.of()
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void execute__loaderNotCalled(LoaderNotCalledParameters parameters, @TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        writeInput(tempDirectory);
        Files.writeString(tempDirectory.resolve("complete.xml"), document(tempDirectory, inputEntries()));
        Path model = Files.createFile(tempDirectory.resolve("model.bin"));
        Path input = tempDirectory.resolve(parameters.inputName());
        Path output = tempDirectory.resolve(parameters.outputName());
        TestCrfTaggerLoader loader = TestCrfTaggerLoader.throwing(new IllegalStateException("the loader was called"));

        // ACT //
        int exitCode = runCommand(
                servicesBuilder().taggerLoader(loader),
                "-i",
                input.toString(),
                "-o",
                output.toString(),
                "-m",
                model.toString()
        );

        // ASSERT //
        assertEquals(parameters.expectedExitCode(), exitCode);
        assertNull(loader.capturedFeatureExtractor(), "the tagger loader must not be called");
        assertEquals(
                String.format(parameters.expectedOutput(), input, output, totalSequences()),
                streams.out().strip()
        );
        assertEquals(
                parameters.expectedErrorMessages()
                        .stream()
                        .map(message -> "crf " + commandName() + ": " + String.format(message, input, output))
                        .toList(),
                standardErrorLines()
        );
    }

    record MissingFeatureExtractorParameters(
            String name,
            boolean withModel,
            @Nullable FeatureExtractor fullFeatureExtractor,
            boolean expectWarning
    ) {}

    static Stream<MissingFeatureExtractorParameters> execute__missingFeatureExtractorWarning() {
        return Stream.of(
                new MissingFeatureExtractorParameters("model_without_extractor_warns", true, null, true),
                new MissingFeatureExtractorParameters("model_with_extractor", true, FULL_EXTRACTOR, false),
                new MissingFeatureExtractorParameters("no_model", false, null, false)
        );
    }

    @MethodSource
    @ParameterizedTest
    void execute__missingFeatureExtractorWarning(
            MissingFeatureExtractorParameters parameters,
            @TempDir Path tempDirectory
    ) throws IOException {
        assumeTrue(parameters.withModel() || !requiresModel(), "this command cannot run without a model");

        // ARRANGE //
        Path input = writeInput(tempDirectory);
        ResolvedServices.Builder servicesBuilder = servicesBuilder()
                .taggerLoader(TestCrfTaggerLoader.returning(scoring(0.5)));
        FeatureExtractor fullFeatureExtractor = parameters.fullFeatureExtractor();
        if (fullFeatureExtractor != null) {
            servicesBuilder.fullFeatureExtractor(fullFeatureExtractor);
        }
        List<String> arguments = new ArrayList<>(
                List.of("-i", input.toString(), "-o", tempDirectory.resolve("out.xml").toString())
        );
        if (parameters.withModel()) {
            arguments.addAll(List.of("-m", Files.createFile(tempDirectory.resolve("model.bin")).toString()));
        }
        terminal.script("X\n");

        // ACT //
        int exitCode = runCommand(servicesBuilder, arguments.toArray(String[]::new));

        // ASSERT //
        assertEquals(0, exitCode);
        assertEquals(
                parameters.expectWarning(),
                terminal.output().contains("no FullFeatureExtractor is registered"),
                "warning mismatch; output was: " + terminal.output()
        );
        assertEquals(
                parameters.expectWarning(),
                terminal.output().contains("--feature-configuration"),
                "the warning should name the flag that fixes it; output was: " + terminal.output()
        );
    }

    @Test
    void execute__missingTaggerLoaderLeavesOutputUnchanged(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = writeInput(tempDirectory);
        Path model = Files.createFile(tempDirectory.resolve("model.bin"));
        Path output = tempDirectory.resolve("out.xml");
        String complete = expectedOutput(tempDirectory, List.of(acceptedAddress("NN")));
        // Cut off in the last entry, so that opening the output for the session would rewrite it.
        String unfinished = complete.substring(0, complete.lastIndexOf("</crf:Sequence>"));
        Files.writeString(output, unfinished);
        terminal.script("");

        // ACT //
        int exitCode = ResolvedServicesTest.withoutTaggerLoaderService(
                () -> runCommand(
                        plainServicesBuilder(),
                        "-i",
                        input.toString(),
                        "-o",
                        output.toString(),
                        "-m",
                        model.toString()
                )
        );

        // ASSERT //
        assertEquals(1, exitCode);
        assertEquals(
                "crf " + commandName() + ": a model was supplied (--model " + model
                        + ") but no TaggerLoader service is available; the distribution bundles the mallet loader,"
                        + " so this means it was stripped from the classpath — restore the mallet module (or another"
                        + " TaggerLoader provider)" + System.lineSeparator(),
                commandError.toString()
        );
        assertEquals(List.of(), standardErrorLines());
        assertEquals(unfinished, Files.readString(output));
    }

    @Test
    void execute__modelLoadFailureReportsOneLine(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = writeInput(tempDirectory);
        Path model = Files.createFile(tempDirectory.resolve("model.bin"));
        Path output = tempDirectory.resolve("out.xml");
        terminal.script("");

        // ACT //
        int exitCode = runCommand(
                servicesBuilder().taggerLoader(TestCrfTaggerLoader.throwing(new EmptyTagSetException("first\nsecond"))),
                "-i",
                input.toString(),
                "-o",
                output.toString(),
                "-m",
                model.toString()
        );

        // ASSERT //
        assertEquals(1, exitCode);
        assertEquals(
                List.of("crf " + commandName() + ": failed to load the model from " + model + ": first second"),
                standardErrorLines()
        );
        assertFalse(Files.exists(output), "a model that fails to load leaves no output");
    }

    record ResumedSessionParameters(
            String name,
            UnaryOperator<String> interruption,
            String resumeInput,
            int expectedSettledPresented
    ) {}

    static Stream<ResumedSessionParameters> execute__resumedSession() {
        return Stream.of(
                new ResumedSessionParameters("stopped_by_exit", UnaryOperator.identity(), "S\n", 1),
                new ResumedSessionParameters(
                        "cut_off_in_last_entry",
                        content -> content.substring(0, content.lastIndexOf("</crf:Sequence>")),
                        "A\nS\n",
                        0
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void execute__resumedSession(ResumedSessionParameters parameters, @TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path input = writeInput(tempDirectory);
        Path output = tempDirectory.resolve("out.xml");
        String[] arguments = {"-i", input.toString(), "-o", output.toString()};
        terminal.script("A\nX\n");
        assertEquals(0, runCommand(servicesBuilder(), arguments));
        Files.writeString(output, parameters.interruption().apply(Files.readString(output)));
        terminal.script(parameters.resumeInput());

        // ACT //
        int exitCode = runCommand(servicesBuilder(), arguments);

        // ASSERT //
        assertEquals(0, exitCode);
        int settled = passedOverEntries().size() + parameters.expectedSettledPresented();
        // An output with nothing settled starts over, which is not announced.
        assertEquals(
                settled > 0,
                terminal.output().contains("Continuing at sequence " + (settled + 1) + " of " + totalSequences() + "."),
                "unexpected terminal output: " + terminal.output()
        );
        assertTrue(
                terminal.output().contains("Sequence " + (settled + 1) + " of " + totalSequences()),
                "unexpected terminal output: " + terminal.output()
        );
        // The same file that accepting the first presented sequence and skipping the second gives in one
        // run.
        assertEquals(
                expectedOutput(tempDirectory, List.of(acceptedAddress("NN"), SKIPPED_UNIT)),
                Files.readString(output)
        );
    }

    @Test
    void execute__startupFailureNamesTheCommand(@TempDir Path tempDirectory) {
        // ARRANGE //
        Path model = tempDirectory.resolve("missing.crf");

        // ACT //
        int exitCode = runCommand(servicesBuilder(), "-i", "in.xml", "-o", "out.xml", "-m", model.toString());

        // ASSERT //
        assertEquals(1, exitCode);
        assertEquals(
                "crf " + commandName() + ": model file does not exist or is not readable: " + model
                        + System.lineSeparator(),
                commandError.toString()
        );
    }

    @Test
    void execute__startupFailureReportsOneLine() {
        // ACT //
        int exitCode = runCommand(
                plainServicesBuilder(),
                "-i",
                "in.xml",
                "-o",
                "out.xml",
                "--tagger-loader",
                "first\nsecond"
        );

        // ASSERT //
        assertEquals(1, exitCode);
        assertEquals(
                "crf " + commandName()
                        + ": no CrfTaggerLoader named \"first second\" is on the classpath; available: mallet"
                        + System.lineSeparator(),
                commandError.toString()
        );
    }

    record ThresholdAcceptedParameters(String name, String threshold) {}

    static Stream<ThresholdAcceptedParameters> execute__thresholdBoundariesAccepted() {
        return Stream.of(
                new ThresholdAcceptedParameters("lower_bound", "0.0"),
                new ThresholdAcceptedParameters("upper_bound", "1.0")
        );
    }

    @MethodSource
    @ParameterizedTest
    void execute__thresholdBoundariesAccepted(ThresholdAcceptedParameters parameters, @TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        Path input = writeInput(tempDirectory);
        terminal.script("X\n");

        // ACT //
        int exitCode = runCommand(
                servicesBuilder(),
                "-i",
                input.toString(),
                "-o",
                tempDirectory.resolve("out.xml").toString(),
                "--threshold",
                parameters.threshold()
        );

        // ASSERT //
        assertEquals(0, exitCode, "inclusive boundary must be accepted");
    }

    @Test
    void execute__thresholdNotANumberRejected() {
        // ACT & ASSERT //
        assertExitsTwo(
                List.of("threshold must be in [0.0, 1.0], got: NaN"),
                withRequiredModel("model", "--input", "input", "--output", "output.xml", "--threshold", "NaN")
        );
    }

    record ThresholdHighlightingParameters(String name, List<String> thresholdArguments, boolean expectHighlight) {}

    static Stream<ThresholdHighlightingParameters> execute__thresholdReachesHighlighting() {
        return Stream.of(
                new ThresholdHighlightingParameters("score_below_given_threshold", List.of("-t", "0.90"), true),
                new ThresholdHighlightingParameters("score_above_default_threshold", List.of(), false)
        );
    }

    @MethodSource
    @ParameterizedTest
    void execute__thresholdReachesHighlighting(ThresholdHighlightingParameters parameters, @TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        Path input = writeInput(tempDirectory);
        List<String> arguments = new ArrayList<>(
                List.of(
                        "-i",
                        input.toString(),
                        "-o",
                        tempDirectory.resolve("out.xml").toString(),
                        "-m",
                        Files.createFile(tempDirectory.resolve("model.bin")).toString()
                )
        );
        arguments.addAll(parameters.thresholdArguments());
        terminal.script("X\n");

        // ACT //
        int exitCode = runCommand(
                servicesBuilder().taggerLoader(TestCrfTaggerLoader.returning(scoring(0.85))),
                arguments.toArray(String[]::new)
        );

        // ASSERT //
        assertEquals(0, exitCode);
        String boldYellow = new AttributedString("X", AttributedStyle.BOLD.foreground(AttributedStyle.YELLOW)).toAnsi();
        assertEquals(
                parameters.expectHighlight(),
                terminal.output().contains(boldYellow.substring(0, boldYellow.indexOf('X'))),
                "highlight mismatch; output was: " + terminal.output()
        );
    }

    /** Returns the output that holds the passed-over entries and then {@code presented}. */
    private String expectedOutput(Path directory, List<TrainingEntry<String>> presented) throws IOException {
        List<TrainingEntry<String>> entries = new ArrayList<>(passedOverEntries());
        entries.addAll(presented);
        return document(directory, entries);
    }

    /** Returns the entries of the input, the {@link #passedOverEntries} first. */
    abstract List<TrainingEntry<String>> inputEntries();

    /** Whether the input carries the provenance, which the output then keeps. */
    boolean keepsProvenance() {
        return true;
    }

    private CommandSpec parse(String... arguments) {
        CommandLine commandLine = new CommandLine(newCommand(ResolvedServices.builder()));
        commandLine.parseArgs(withModelWhenNoneIsGiven("model", arguments));
        return commandLine.getCommandSpec();
    }

    @Test
    void parse__defaults() {
        // ACT //
        CommandSpec command = parse("--input", "in.xml", "--output", "out.xml");

        // ASSERT //
        assertEquals(Path.of("in.xml"), value(command, "--input"));
        assertEquals(Path.of("out.xml"), value(command, "--output"));
        assertEquals(requiresModel() ? Path.of("model") : null, value(command, "--model"));
        assertEquals(0.80, value(command, "--threshold"));
    }

    @Test
    void parse__longAndShortFlagsParseIdentically() {
        // ACT //
        CommandSpec longCommand = parse(
                "--input",
                "in.xml",
                "--output",
                "out.xml",
                "--model",
                "model.bin",
                "--threshold",
                "0.5"
        );
        CommandSpec shortCommand = parse("-i", "in.xml", "-o", "out.xml", "-m", "model.bin", "-t", "0.5");

        // ASSERT //
        for (String option : List.of("--input", "--model", "--output", "--threshold")) {
            assertEquals(value(longCommand, option), value(shortCommand, option), option);
        }
    }

    /** Returns the entries at the start of the input that the command writes without presenting. */
    List<TrainingEntry<String>> passedOverEntries() {
        return List.of(TAGGED);
    }

    /** Returns a services builder with no tagger loader set, so that loader resolution runs. */
    static ResolvedServices.Builder plainServicesBuilder() {
        return ResolvedServices.builder().tagProvider(TAG_PROVIDER).tokenizer(new WhitespaceTokenizer());
    }

    /** Runs the subcommand under test with {@code arguments} and returns the exit code. */
    int runCommand(ResolvedServices.Builder servicesBuilder, String... arguments) {
        CommandLine commandLine = CrfLauncher.commandLine(servicesBuilder);
        commandLine.setErr(new PrintWriter(commandError, true));
        List<String> allArguments = new ArrayList<>(List.of(commandName()));
        allArguments.addAll(List.of(withModelWhenNoneIsGiven(defaultModel(), arguments)));
        return commandLine.execute(allArguments.toArray(String[]::new));
    }

    ResolvedServices.Builder servicesBuilder() {
        ResolvedServices.Builder servicesBuilder = plainServicesBuilder();
        if (requiresModel()) {
            servicesBuilder.taggerLoader(TestCrfTaggerLoader.returning(scoring(0.5)));
        }
        return servicesBuilder;
    }

    private int totalSequences() {
        return inputEntries().size();
    }

    private static @Nullable Object value(CommandSpec command, String option) {
        return command.findOption(option).getValue();
    }

    private String[] withModelWhenNoneIsGiven(String model, String... arguments) {
        List<String> given = List.of(arguments);
        return given.contains("-m") || given.contains("--model") ? arguments : withRequiredModel(model, arguments);
    }

    private static void writeEntries(TrainingEntryWriter<String> writer, List<TrainingEntry<String>> entries)
            throws IOException {
        for (TrainingEntry<String> entry : entries) {
            writer.write(entry);
        }
    }

    private Path writeInput(Path directory) throws IOException {
        Path input = directory.resolve("input");
        writeInput(input, inputEntries());
        return input;
    }

    /** Writes {@code entries} to {@code input} in the format that the command reads. */
    void writeInput(Path input, List<TrainingEntry<String>> entries) throws IOException {
        Files.writeString(input, document(Objects.requireNonNull(input.getParent()), entries));
    }
}
