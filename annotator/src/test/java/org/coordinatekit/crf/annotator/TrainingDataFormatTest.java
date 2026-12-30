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

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.exit;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.Answer;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.PunctuationTokenizer;
import org.coordinatekit.crf.annotator.AnnotatorTestSupport.ScriptedTaggingInterface;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jline.terminal.Terminal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.accept;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.quietTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.readLines;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.words;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.writeLines;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runs the annotate flow over {@link LineTrainingData}. */
class TrainingDataFormatTest {
    @Test
    void annotate__resumesLineFile(@TempDir Path tempDirectory) throws Exception {
        // ARRANGE //
        Path inputFile = tempDirectory.resolve("input.txt");
        Files.write(inputFile, List.of("the quick brown", "Smith,  Jones", "a lazy dog"));
        Path outputFile = tempDirectory.resolve("output.lines");
        ScriptedTaggingInterface<String> first = scripted(accept("DT", "NN", "NN"), exit());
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
                    .trainingDataReader(lines)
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

    @SafeVarargs
    private static ScriptedTaggingInterface<String> scripted(Answer<String>... script) {
        ScriptedTaggingInterface<String> tagging = new ScriptedTaggingInterface<>();
        tagging.results.addAll(List.of(script));
        return tagging;
    }
}
