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
import org.coordinatekit.crf.core.io.Provenance;
import org.coordinatekit.crf.core.io.ProvenanceSource;
import org.coordinatekit.crf.core.io.TrainingSequenceWriter;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jline.terminal.Terminal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorModels.taggingResult;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.quietTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.readOutput;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tagsOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tokensOf;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeSequences;
import static org.coordinatekit.crf.annotator.TaggingAction.ACCEPT;
import static org.coordinatekit.crf.annotator.TaggingAction.EXIT;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runs the annotate and retokenize flows over {@link LineTrainingData} and mixed formats. */
class TrainingDataFormatTest {
    private static final class ScriptedTaggingInterface implements TaggingInterface<String> {
        final List<AnnotatorSequence<String>> presented = new ArrayList<>();
        final Deque<TaggingResult<String>> results = new ArrayDeque<>();

        ScriptedTaggingInterface(List<TaggingResult<String>> script) {
            results.addAll(script);
        }

        @Override
        public TaggingResult<String> present(AnnotatorSequence<String> sequence) {
            presented.add(sequence);
            return results.removeFirst();
        }
    }

    private static TaggingResult<String> accept(String... tags) {
        return taggingResult(ACCEPT, List.of(tags));
    }

    @Test
    void annotate__resumesLineFile(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("input.txt");
        Files.write(inputFile, List.of("the quick brown", "Smith,  Jones", "a lazy dog"));
        Path outputFile = tempDirectory.resolve("output.lines");
        ScriptedTaggingInterface first = new ScriptedTaggingInterface(
                List.of(accept("DT", "NN", "NN"), taggingResult(EXIT, List.of()))
        );
        ScriptedTaggingInterface second = new ScriptedTaggingInterface(
                List.of(accept("NN", "VB", "NN"), accept("DT", "NN", "VB"))
        );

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

    private static Annotator<String> annotator(TaggingInterface<String> tagging, Terminal terminal) {
        return Annotator.<String>builder()
                .tagProvider(TAG_PROVIDER)
                .trainingData(new LineTrainingData())
                .taggingInterface(tagging)
                .terminal(terminal)
                .tokenizer(new PunctuationTokenizer())
                .build();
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
        ScriptedTaggingInterface tagging = new ScriptedTaggingInterface(List.of(accept("NN", "VB", "NN")));

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerBuilder(tagging, terminal).trainingDataSequencer(xml)
                    .trainingDataStreamer(xml)
                    .trainingDataProvenanceReader(input -> xml.readProvenance(input))
                    .trainingDataProvenanceWriter((output, header) -> xml.writer(output, header))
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
        ScriptedTaggingInterface tagging = new ScriptedTaggingInterface(List.of(accept("NN", "VB", "NN")));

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
        ScriptedTaggingInterface tagging = new ScriptedTaggingInterface(List.of(accept("NN", "VB", "NN")));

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
    void review__shortcutReplacesEarlierProvenanceRoles(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = writeLines(
                tempDirectory.resolve("input.lines"),
                words(List.of("the", "quick", "brown"), List.of("DT", "NN", "NN"))
        );
        Path outputFile = tempDirectory.resolve("output.lines");

        // ACT //
        try (Terminal terminal = quietTerminal()) {
            reviewerBuilder(new ScriptedTaggingInterface(List.of()), terminal)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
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
    void review__xmlInputToLineOutputDropsProvenance(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        Path inputFile = tempDirectory.resolve("input.xml");
        writeWithProvenance(xml, inputFile);
        Path outputFile = tempDirectory.resolve("output.lines");
        ScriptedTaggingInterface tagging = new ScriptedTaggingInterface(List.of(accept("NN", "VB", "NN")));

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
