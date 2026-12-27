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

import org.coordinatekit.crf.annotator.AnnotatorTestSupport.PunctuationTokenizer;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.ScriptedTaggingInterface;
import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.io.Provenance;
import org.coordinatekit.crf.core.io.ProvenanceSource;
import org.coordinatekit.crf.core.io.TrainingDataProvenanceReader;
import org.coordinatekit.crf.core.io.TrainingDataProvenanceWriter;
import org.coordinatekit.crf.core.io.TrainingDataSequencer;
import org.coordinatekit.crf.core.io.TrainingDataStreamer;
import org.coordinatekit.crf.core.io.TrainingSequenceWriter;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jline.terminal.Terminal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorModels.taggingResult;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.accept;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.assertMessageContains;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.quietTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.readOutput;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tagsOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tokensOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.annotator.TaggingAction.EXIT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs the annotate and retokenize flows over {@link LineTrainingData} and mixed formats. */
class TrainingDataFormatTest {
    /** A line format that can also read provenance, but cannot write it. */
    private static final class ProvenanceReadingLineFormat
            implements TrainingDataProvenanceReader, TrainingDataSequencer<String>, TrainingDataStreamer<String> {
        private final LineTrainingData lines = new LineTrainingData();

        @Override
        public Stream<TrainingSequence<String>> read(InputStream input) throws IOException {
            return lines.read(input);
        }

        @Override
        public Optional<Provenance> readProvenance(InputStream input) {
            return Optional.empty();
        }

        @Override
        public TrainingSequenceWriter<String> writer(OutputStream output) throws IOException {
            return lines.writer(output);
        }
    }

    /** A line format that can also write provenance, but cannot read it. */
    private static final class ProvenanceWritingLineFormat implements TrainingDataProvenanceWriter<String>,
            TrainingDataSequencer<String>, TrainingDataStreamer<String> {
        private final LineTrainingData lines = new LineTrainingData();

        @Override
        public Stream<TrainingSequence<String>> read(InputStream input) throws IOException {
            return lines.read(input);
        }

        @Override
        public TrainingSequenceWriter<String> writer(OutputStream output) throws IOException {
            return lines.writer(output);
        }

        @Override
        public TrainingSequenceWriter<String> writer(OutputStream output, Provenance provenance) {
            throw new AssertionError("no provenance is read, so none should be written");
        }
    }

    @RegisterExtension
    final CapturedStandardStreams streams = new CapturedStandardStreams();

    @Test
    void annotate__resumesLineFile(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("input.txt");
        Files.write(inputFile, List.of("the quick brown", "Smith,  Jones", "a lazy dog"));
        Path outputFile = tempDirectory.resolve("output.lines");
        ScriptedTaggingInterface<String> first = scripted(accept("DT", "NN", "NN"), taggingResult(EXIT, List.of()));
        ScriptedTaggingInterface<String> second = scripted(accept("NN", "VB", "NN"), accept("DT", "NN", "VB"));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            annotator(first, terminal).annotate(inputFile, outputFile);
            annotator(second, terminal).annotate(inputFile, outputFile);
        }

        // ASSERT //
        assertEquals(
                List.of(List.of("Smith", ",", "Jones"), List.of("a", "lazy", "dog")),
                second.presented.stream()
                        .map(sequence -> sequence.tokens().stream().map(AnnotatorToken::token).toList())
                        .toList(),
                "the line finished in the first session is skipped"
        );
        List<TrainingSequence<String>> written = readLines(outputFile);
        assertEquals(
                List.of(List.of("the", "quick", "brown"), List.of("Smith", ",", "Jones"), List.of("a", "lazy", "dog")),
                written.stream().map(AnnotatorTestSupport::tokensOf).toList()
        );
        assertEquals(
                List.of(List.of("DT", "NN", "NN"), List.of("NN", "VB", "NN"), List.of("DT", "NN", "VB")),
                written.stream().map(AnnotatorTestSupport::tagsOf).toList()
        );
        assertEquals(
                List.of("the quick brown", "Smith,  Jones", "a lazy dog"),
                written.stream().map(TrainingSequence::surface).toList()
        );
    }

    @Test
    void annotate__separateRolesReadAndAppend(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("input.txt");
        Files.write(inputFile, List.of("the quick brown", "a lazy dog"));
        Path outputFile = writeLines(
                tempDirectory.resolve("output.lines"),
                words(List.of("the", "quick", "brown"), List.of("DT", "NN", "NN"))
        );
        LineTrainingData lines = new LineTrainingData();
        ScriptedTaggingInterface<String> tagging = scripted(accept("DT", "NN", "VB"));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            Annotator.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .trainingDataAppender(lines)
                    .trainingDataSequencer(lines)
                    .taggingInterface(tagging)
                    .terminal(terminal)
                    .tokenizer(new PunctuationTokenizer())
                    .build()
                    .annotate(inputFile, outputFile);
        }

        // ASSERT //
        assertEquals(1, tagging.presented.size(), "the sequence already in the output is skipped");
        assertEquals(
                List.of(List.of("the", "quick", "brown"), List.of("a", "lazy", "dog")),
                readLines(outputFile).stream().map(AnnotatorTestSupport::tokensOf).toList()
        );
    }

    private static Annotator<String> annotator(TaggingInterface<String> tagging, Terminal terminal) {
        return Annotator.<String>builder()
                .tagProvider(TAG_PROVIDER)
                .trainingData(new LineTrainingData())
                .taggingInterface(tagging)
                .terminal(terminal)
                .tokenizer(new PunctuationTokenizer())
                .build();
    }

    @Test
    void builder__shortcutWithProvenanceReaderOnlyThrows() throws Exception {
        // ARRANGE //
        try (Terminal terminal = quietTerminal()) {
            RetokenizeReviewer.Builder<String> builder = reviewerBuilder(scripted(), terminal)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .trainingData(new ProvenanceReadingLineFormat());

            // ACT //
            IllegalStateException exception = assertThrows(IllegalStateException.class, builder::build);

            // ASSERT //
            assertMessageContains(exception, "trainingDataSequencer can read provenance");
        }
    }

    private static List<TrainingSequence<String>> readLines(Path file) throws IOException {
        try (Stream<TrainingSequence<String>> stream = new LineTrainingData().read(file)) {
            return stream.toList();
        }
    }

    @Test
    void review__carriesProvenanceThroughSeparateRoles(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        Path inputFile = tempDirectory.resolve("input.xml");
        Provenance provenance = writeWithProvenance(xml, inputFile);
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = scripted(accept("NN", "VB", "NN"));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerBuilder(tagging, terminal).trainingDataSequencer(xml)
                    .trainingDataStreamer(new XmlTrainingData<>(TAG_PROVIDER))
                    .build()
                    .review(inputFile, outputFile);
        }

        // ASSERT //
        assertEquals(Optional.of(provenance), xml.readProvenance(outputFile));
        assertEquals(List.of("Smith", ",", "Jones"), tokensOf(readOutput(outputFile).getFirst()));
    }

    @Test
    void review__lineFile(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeLines(
                tempDirectory.resolve("input.lines"),
                words(List.of("the", "quick", "brown"), List.of("DT", "NN", "NN")), // aligned
                words(List.of("Smith,", "Jones"), List.of("NN", "NN")), // misaligned
                words(List.of("what?"), List.of("VB")), // untokenizable
                words(List.of("a", "lazy", "dog"), List.of("DT", "NN", "NN")) // aligned
        );
        Path outputFile = tempDirectory.resolve("output.lines");
        ScriptedTaggingInterface<String> tagging = scripted(accept("NN", "VB", "NN"));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerBuilder(tagging, terminal).trainingData(new LineTrainingData())
                    .build()
                    .review(inputFile, outputFile);
        }

        // ASSERT //
        List<TrainingSequence<String>> written = readLines(outputFile);
        assertEquals(
                List.of(
                        List.of("the", "quick", "brown"),
                        List.of("Smith", ",", "Jones"),
                        List.of("what?"),
                        List.of("a", "lazy", "dog")
                ),
                written.stream().map(AnnotatorTestSupport::tokensOf).toList()
        );
        assertEquals(
                List.of(List.of("DT", "NN", "NN"), List.of("NN", "VB", "NN"), List.of("VB"), List.of("DT", "NN", "NN")),
                written.stream().map(AnnotatorTestSupport::tagsOf).toList()
        );
        assertEquals(
                List.of("the quick brown", "Smith, Jones", "what?", "a lazy dog"),
                written.stream().map(TrainingSequence::surface).toList()
        );
    }

    @Test
    void review__lineInputToXmlOutput(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeLines(
                tempDirectory.resolve("input.lines"),
                words(List.of("Smith,", "Jones"), List.of("NN", "NN"))
        );
        Path outputFile = tempDirectory.resolve("output.xml");
        ScriptedTaggingInterface<String> tagging = scripted(accept("NN", "VB", "NN"));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerBuilder(tagging, terminal).trainingDataSequencer(new LineTrainingData())
                    .trainingDataStreamer(new XmlTrainingData<>(TAG_PROVIDER))
                    .build()
                    .review(inputFile, outputFile);
        }

        // ASSERT //
        List<TrainingSequence<String>> written = readOutput(outputFile);
        assertEquals(1, written.size());
        assertEquals(List.of("Smith", ",", "Jones"), tokensOf(written.getFirst()));
        assertEquals(List.of("NN", "VB", "NN"), tagsOf(written.getFirst()));
        assertEquals("Smith, Jones", written.getFirst().surface());
    }

    @Test
    void review__malformedLaterSequenceInSizedStreamCreatesNoOutput(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = Files.createFile(tempDirectory.resolve("input.lines"));
        Path outputFile = tempDirectory.resolve("output.lines");
        // A list-backed stream knows its size, so Stream.count() would not parse any of it.
        TrainingDataSequencer<String> sized = input -> Stream.of("the", "malformed").toList().stream().map(entry -> {
            if (entry.equals("malformed")) {
                throw new InvalidTrainingDataException("The entry is malformed.");
            }
            return words(List.of(entry), List.of("DT"));
        });

        try (Terminal terminal = quietTerminal()) {
            RetokenizeReviewer<String> reviewer = reviewerBuilder(scripted(), terminal).trainingDataSequencer(sized)
                    .trainingDataStreamer(new LineTrainingData())
                    .build();

            // ACT //
            assertThrows(InvalidTrainingDataException.class, () -> reviewer.review(inputFile, outputFile));
        }

        // ASSERT //
        assertFalse(Files.exists(outputFile), "the output is not created for input that does not parse");
    }

    @SuppressWarnings("UnnecessaryMethodReference")
    @Test
    void review__methodReferenceAfterShortcutDropsProvenance(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        Path inputFile = tempDirectory.resolve("input.xml");
        writeWithProvenance(xml, inputFile);
        Path outputFile = tempDirectory.resolve("output.lines");
        ScriptedTaggingInterface<String> tagging = scripted(accept("NN", "VB", "NN"));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerBuilder(tagging, terminal).trainingData(xml)
                    .trainingDataSequencer(xml::read)
                    .trainingDataStreamer(new LineTrainingData())
                    .build()
                    .review(inputFile, outputFile);
        }

        // ASSERT //
        List<TrainingSequence<String>> written = readLines(outputFile);
        assertEquals(1, written.size(), "the output holds the sequence and nothing from the provenance");
        assertEquals(List.of("Smith", ",", "Jones"), tokensOf(written.getFirst()));
    }

    @Test
    void review__shortcutReplacesEarlierFormat(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeLines(
                tempDirectory.resolve("input.lines"),
                words(List.of("the", "quick", "brown"), List.of("DT", "NN", "NN"))
        );
        Path outputFile = tempDirectory.resolve("output.lines");

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerBuilder(scripted(), terminal).trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .trainingData(new LineTrainingData())
                    .build()
                    .review(inputFile, outputFile); // an XML provenance reader would reject the line file
        }

        // ASSERT //
        assertEquals(
                List.of(List.of("the", "quick", "brown")),
                readLines(outputFile).stream().map(AnnotatorTestSupport::tokensOf).toList()
        );
    }

    @Test
    void review__shortcutWithProvenanceWriterOnlyCarriesNothing(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeLines(
                tempDirectory.resolve("input.lines"),
                words(List.of("the", "quick", "brown"), List.of("DT", "NN", "NN"))
        );
        Path outputFile = tempDirectory.resolve("output.lines");

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerBuilder(scripted(), terminal).trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .trainingData(new ProvenanceWritingLineFormat())
                    .build()
                    .review(inputFile, outputFile); // an XML provenance reader would reject the line file
        }

        // ASSERT //
        assertEquals(
                List.of(List.of("the", "quick", "brown")),
                readLines(outputFile).stream().map(AnnotatorTestSupport::tokensOf).toList()
        );
    }

    // Passing xml itself would expose its provenance support, which the method reference hides.
    @SuppressWarnings("UnnecessaryMethodReference")
    @Test
    void review__xmlInputToLineOutputDropsProvenance(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        Path inputFile = tempDirectory.resolve("input.xml");
        writeWithProvenance(xml, inputFile);
        Path outputFile = tempDirectory.resolve("output.lines");
        ScriptedTaggingInterface<String> tagging = scripted(accept("NN", "VB", "NN"));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerBuilder(tagging, terminal).trainingDataSequencer(xml::read)
                    .trainingDataStreamer(new LineTrainingData())
                    .build()
                    .review(inputFile, outputFile);
        }

        // ASSERT //
        List<TrainingSequence<String>> written = readLines(outputFile);
        assertEquals(1, written.size(), "the output holds the sequence and nothing from the provenance");
        assertEquals(List.of("Smith", ",", "Jones"), tokensOf(written.getFirst()));
    }

    private static RetokenizeReviewer.Builder<String> reviewerBuilder(
            TaggingInterface<String> tagging,
            Terminal terminal
    ) {
        return RetokenizeReviewer.<String>builder()
                .tagProvider(TAG_PROVIDER)
                .taggingInterface(tagging)
                .terminal(terminal)
                .tokenizer(new PunctuationTokenizer());
    }

    @Test
    void run__malformedLineFileReturnsExitCodeOne(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("input.lines");
        Files.writeString(inputFile, "no separator");
        RetokenizeConfiguration configuration = RetokenizeConfiguration.builder()
                .input(inputFile)
                .output(tempDirectory.resolve("output.lines"))
                .build();
        RetokenizeRunner.ReviewerFactory factory = (parsed, terminal) -> reviewerBuilder(scripted(), terminal)
                .trainingData(new LineTrainingData())
                .build();

        // ACT //
        int exitCode;
        try (Terminal terminal = quietTerminal()) {
            exitCode = RetokenizeRunner.run(configuration, factory, terminal);
        }

        // ASSERT //
        assertEquals(1, exitCode);
        String stderr = streams.err();
        assertTrue(
                stderr.startsWith("Retokenize failed: A segment has no '=' separator: "),
                "expected stderr to report the format's failure; was: " + stderr
        );
        assertEquals(1, stderr.lines().count(), "expected a one-line error; was: " + stderr);
    }

    @SafeVarargs
    private static ScriptedTaggingInterface<String> scripted(TaggingResult<String>... script) {
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.addAll(List.of(script));
        return tagging;
    }

    @SafeVarargs
    private static Path writeLines(Path file, TrainingSequence<String>... sequences) throws IOException {
        try (TrainingSequenceWriter<String> writer = new LineTrainingData().appendingWriter(file)) {
            for (TrainingSequence<String> sequence : sequences) {
                writer.write(sequence);
            }
        }
        return file;
    }

    /**
     * Writes one misaligned sequence to an XML file under a provenance header, and returns the header.
     */
    private static Provenance writeWithProvenance(XmlTrainingData<String> xml, Path file) throws IOException {
        Provenance provenance = Provenance.builder()
                .addSource(ProvenanceSource.builder("Portal").build())
                .notes("Tagged by hand.")
                .build();
        try (TrainingSequenceWriter<String> writer = xml.writer(Files.newOutputStream(file), provenance)) {
            writer.write(words(List.of("Smith,", "Jones"), List.of("NN", "NN")));
        }
        return provenance;
    }
}
