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

import org.coordinatekit.crf.core.io.Provenance;
import org.coordinatekit.crf.core.io.TrainingDataAppender;
import org.coordinatekit.crf.core.io.TrainingDataProvenanceReader;
import org.coordinatekit.crf.core.io.TrainingDataProvenanceWriter;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorSupport.countEntries;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.provenanceWriterOf;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.requireProvenanceWriter;

/**
 * The input and output files of an {@link AnnotationSession}, with their formats.
 *
 * <p>
 * The output holds one entry for each settled entry of the input, in the same order, so its entry
 * count is the position at which a later run continues. Nothing here needs a model, so a caller can
 * check the files before loading one.
 *
 * @param <T> the tag type
 */
@NullMarked
final class SessionFiles<T extends Comparable<T>> {
    /**
     * How far the output has come through the input.
     *
     * @param settled the number of entries in the output
     * @param total the number of entries in the input
     */
    record Counts(int settled, int total) {
        /**
         * Returns whether the output holds every entry of the input.
         *
         * @return {@code true} when nothing is left to do
         */
        boolean complete() {
            return settled == total;
        }
    }

    private final Path input;
    private final @Nullable TrainingDataProvenanceReader inputProvenanceReader;
    private final TrainingDataReader<T> inputReader;
    private final Path output;
    private final TrainingDataAppender<T> outputAppender;
    private final @Nullable TrainingDataProvenanceWriter<T> outputProvenanceWriter;
    private final TrainingDataReader<T> outputReader;

    /**
     * Constructs the files of a session. Neither file is touched.
     *
     * @param input the file to read entries from
     * @param inputReader the reader of the input's format
     * @param output the file to continue
     * @param outputFormat the format of the output
     * @param <F> the output format type
     * @throws IllegalStateException if the input reader is a {@link TrainingDataProvenanceReader} and
     *         the output format is not a {@link TrainingDataProvenanceWriter}
     * @throws NullPointerException if any argument is {@code null}
     */
    <F extends TrainingDataReader<T> & TrainingDataAppender<T>> SessionFiles(
            Path input,
            TrainingDataReader<T> inputReader,
            Path output,
            F outputFormat
    ) {
        this.input = Objects.requireNonNull(input, "input must not be null");
        this.inputReader = Objects.requireNonNull(inputReader, "inputReader must not be null");
        this.output = Objects.requireNonNull(output, "output must not be null");
        Objects.requireNonNull(outputFormat, "outputFormat must not be null");
        requireProvenanceWriter(inputReader, outputFormat, "the input reader", "the output format");
        this.inputProvenanceReader = inputReader instanceof TrainingDataProvenanceReader provenanceReader
                ? provenanceReader
                : null;
        this.outputAppender = outputFormat;
        this.outputProvenanceWriter = provenanceWriterOf(outputFormat);
        this.outputReader = outputFormat;
    }

    /**
     * Counts the entries of the input and then of the output, first recovering an output that a killed
     * run left unfinished. An input that cannot be counted leaves the output untouched.
     *
     * @return the counts
     * @throws SessionFileException if the output holds more entries than the input
     * @throws IOException if either file cannot be read, or the output cannot be recovered
     * @throws org.coordinatekit.crf.core.io.InvalidTrainingDataException if either file is malformed; a
     *         format may report this with a different
     *         {@link org.coordinatekit.crf.core.CrfInputException}
     * @throws java.io.UncheckedIOException if reading a file fails after it is opened
     */
    Counts check() throws IOException {
        // The input comes first, so that an input that cannot be read leaves the output as it was.
        int total = countEntries(inputReader, input);
        int settled = 0;
        if (!isOutputAbsentOrEmpty()) {
            // Before counting, or a partly written entry that still parses would count as settled.
            outputAppender.recover(output);
            settled = countEntries(outputReader, output);
        }
        if (settled > total) {
            throw new SessionFileException(
                    String.format(
                            Locale.getDefault(),
                            "The output %s holds %,d entries, more than the %,d in the input %s.",
                            output,
                            settled,
                            total,
                            input
                    )
            );
        }
        return new Counts(settled, total);
    }

    /**
     * Returns the file that entries are read from.
     *
     * @return the input file
     */
    Path input() {
        return input;
    }

    private boolean isOutputAbsentOrEmpty() throws IOException {
        return !Files.exists(output) || Files.size(output) == 0;
    }

    /**
     * Opens a writer that appends to the output. An absent or empty output is first given the input's
     * provenance, when there is any. Existing output keeps its own.
     *
     * @return the writer
     * @throws IOException if the input's provenance cannot be read, or the output cannot be written
     * @throws org.coordinatekit.crf.core.io.InvalidTrainingDataException if the input's provenance is
     *         malformed, or the existing output cannot be appended to
     * @throws java.io.UncheckedIOException if reading a file fails after it is opened
     */
    TrainingEntryWriter<T> openWriter() throws IOException {
        if (inputProvenanceReader != null && isOutputAbsentOrEmpty()) {
            Optional<Provenance> provenance = inputProvenanceReader.readProvenance(input);
            if (provenance.isPresent()) {
                writeProvenance(provenance.get());
            }
        }
        return outputAppender.appendingWriter(output);
    }

    /**
     * Reads the entries of the input.
     *
     * @return every entry in document order, in a stream that the caller closes
     * @throws IOException if the input cannot be opened
     */
    Stream<TrainingEntry<T>> readInput() throws IOException {
        return inputReader.readEntries(input);
    }

    /** Creates the output as a complete document that holds the provenance and no entries. */
    private void writeProvenance(Provenance provenance) throws IOException {
        TrainingDataProvenanceWriter<T> writer = Objects
                .requireNonNull(outputProvenanceWriter, "outputProvenanceWriter must be set when provenance is read");
        try (OutputStream stream = Files.newOutputStream(output)) {
            writer.writer(stream, provenance).close();
        }
    }
}
