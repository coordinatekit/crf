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
import org.coordinatekit.crf.core.io.TrainingDataProvenanceReader;
import org.coordinatekit.crf.core.io.TrainingDataProvenanceWriter;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.coordinatekit.crf.core.io.TrainingDataStreamer;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;

/**
 * Rewrites a training data file into a new one, asking a {@link SequenceStep} what to write for
 * each tagged sequence. An untagged entry is written through as it is, without calling the step.
 *
 * <p>
 * The output of a pass that returns holds exactly one entry per input entry, in document order, and
 * each one is flushed as soon as it is written. A step that stops the pass leaves the remaining
 * entries to be copied through unchanged, so the output is still a complete dataset.
 *
 * <p>
 * A pass that throws, whether from the step, the reader, or the writer, can leave a well-formed
 * file that holds only the entries written so far.
 *
 * <p>
 * Provenance is supported according to what the reader and the streamer implement:
 * {@link TrainingDataProvenanceReader} and {@link TrainingDataProvenanceWriter} respectively.
 *
 * @param <T> the tag type
 */
@NullMarked
final class TrainingDataRewriter<T extends Comparable<T>> {
    /**
     * What a {@link SequenceStep} decided for one sequence.
     *
     * @param <T> the tag type
     * @param sequence the sequence to write in place of the one presented
     * @param stop whether to copy every later entry through without calling the step
     */
    record Outcome<T extends Comparable<T>> (TrainingSequence<T> sequence, boolean stop) {
        /**
         * Returns an outcome that writes {@code sequence} and continues the pass.
         *
         * @param <T> the tag type
         * @param sequence the sequence to write
         * @return the outcome
         */
        static <T extends Comparable<T>> Outcome<T> proceed(TrainingSequence<T> sequence) {
            return new Outcome<>(sequence, false);
        }

        /**
         * Returns an outcome that writes {@code sequence} and stops the pass.
         *
         * @param <T> the tag type
         * @param sequence the sequence to write
         * @return the outcome
         */
        static <T extends Comparable<T>> Outcome<T> stop(TrainingSequence<T> sequence) {
            return new Outcome<>(sequence, true);
        }
    }

    /**
     * Decides what to write for each tagged sequence of a rewrite.
     *
     * @param <T> the tag type
     */
    @FunctionalInterface
    interface SequenceStep<T extends Comparable<T>> {
        /**
         * Decides what to write for one sequence.
         *
         * @param index the zero-based position of the sequence among all entries of the input
         * @param sequence the stored sequence
         * @return the sequence to write, and whether to stop the pass
         * @throws IOException if the step fails to read or write
         */
        Outcome<T> apply(int index, TrainingSequence<T> sequence) throws IOException;
    }

    private final @Nullable TrainingDataProvenanceReader trainingDataProvenanceReader;
    private final @Nullable TrainingDataProvenanceWriter<T> trainingDataProvenanceWriter;
    private final TrainingDataReader<T> trainingDataReader;
    private final TrainingDataStreamer<T> trainingDataStreamer;

    /**
     * Constructs a rewriter for one training data format.
     *
     * @param reader the reader that reads the input file
     * @param streamer the streamer that writes the output file
     */
    TrainingDataRewriter(TrainingDataReader<T> reader, TrainingDataStreamer<T> streamer) {
        this.trainingDataReader = reader;
        this.trainingDataStreamer = streamer;
        this.trainingDataProvenanceReader = reader instanceof TrainingDataProvenanceReader provenanceReader
                ? provenanceReader
                : null;
        this.trainingDataProvenanceWriter = provenanceWriterOf(streamer);
    }

    /**
     * Counts the entries in a training data file, tagged or not, parsing every one of them.
     *
     * <p>
     * This is a full read of the file, separate from the one {@link #rewrite} makes.
     *
     * @param input the file to scan
     * @return the number of entries in the file
     * @throws IOException if the file cannot be opened or closed, or the reader fails to read it
     * @throws org.coordinatekit.crf.core.io.InvalidTrainingDataException if the file is malformed; a
     *         format may report this with a different
     *         {@link org.coordinatekit.crf.core.CrfInputException}
     * @throws java.io.UncheckedIOException if reading the file fails after it is opened
     */
    int count(Path input) throws IOException {
        try (Stream<TrainingEntry<T>> stream = trainingDataReader.readEntries(input)) {
            // Not Stream.count(), which may skip the pipeline of a sized source and so parse nothing. Every
            // entry has to be parsed here, so malformed input fails before the output is created.
            int count = 0;
            for (Iterator<TrainingEntry<T>> entries = stream.iterator(); entries.hasNext(); entries.next()) {
                count++;
            }
            return count;
        }
    }

    /**
     * Opens the output writer, recording {@code provenance} when the input has some.
     *
     * @param output the output stream the writer takes ownership of
     * @param provenance the input's provenance, or {@code null} when there is none to carry over
     * @return a writer positioned to emit new entries
     * @throws IOException if writing the start of the document fails
     */
    private TrainingEntryWriter<T> openWriter(OutputStream output, @Nullable Provenance provenance) throws IOException {
        if (provenance == null) {
            return trainingDataStreamer.writer(output);
        }
        return Objects
                .requireNonNull(
                        trainingDataProvenanceWriter,
                        "trainingDataProvenanceWriter must be set when provenance is read"
                )
                .writer(output, provenance);
    }

    /**
     * Returns {@code streamer} as a provenance writer.
     *
     * @param <T> the tag type
     * @param streamer the streamer that writes the output file
     * @return the streamer itself, or {@code null} if it cannot write provenance
     */
    private static <T extends Comparable<T>> @Nullable TrainingDataProvenanceWriter<T> provenanceWriterOf(
            TrainingDataStreamer<T> streamer
    ) {
        if (streamer instanceof TrainingDataProvenanceWriter<?> writer) {
            // The format's tag type is not reified, so the writer is assumed to share it.
            @SuppressWarnings("unchecked")
            TrainingDataProvenanceWriter<T> typedWriter = (TrainingDataProvenanceWriter<T>) writer;
            return typedWriter;
        }
        return null;
    }

    /**
     * Reads the provenance of a training data file.
     *
     * @param input the file to read
     * @return the provenance, or {@code null} when the file has none or the reader cannot read it
     * @throws IOException if the file cannot be opened or closed, or the reader fails to read it
     * @throws org.coordinatekit.crf.core.io.InvalidTrainingDataException if the file is malformed, or
     *         its provenance is misplaced or repeated; a format may report this with a different
     *         {@link org.coordinatekit.crf.core.CrfInputException}
     * @throws java.io.UncheckedIOException if reading the file fails after it is opened
     */
    @Nullable
    Provenance readProvenance(Path input) throws IOException {
        return trainingDataProvenanceReader == null ? null
                : trainingDataProvenanceReader.readProvenance(input).orElse(null);
    }

    /**
     * Writes {@code output} from {@code input}, one entry at a time, as {@code step} decides.
     *
     * <p>
     * The arguments are checked before {@code output} is opened, so a rejected call leaves an existing
     * file as it was.
     *
     * @param input the training data file to rewrite
     * @param output the file to write, which must be absent or empty and differ from {@code input}
     * @param provenance the provenance to record in the output, or {@code null} to record none
     * @param step called for each tagged sequence until it stops the pass
     * @return the number of tagged sequences copied through after the step stopped the pass, which
     *         excludes the sequence that stopped it and every untagged entry
     * @throws ReviewPreconditionException if {@code input} and {@code output} are the same path, or
     *         {@code output} already exists and is non-empty
     * @throws IOException if the input cannot be opened, read, or closed, the output cannot be checked
     *         or written, or the step fails
     * @throws org.coordinatekit.crf.core.io.InvalidTrainingDataException if the input is malformed, or
     *         a sequence holds text that the output format cannot store; a format may report either
     *         with a different {@link org.coordinatekit.crf.core.CrfInputException}
     * @throws java.io.UncheckedIOException if reading the input fails after it is opened
     * @throws IllegalArgumentException if {@code provenance} is given and the streamer cannot write it
     */
    int rewrite(Path input, Path output, @Nullable Provenance provenance, SequenceStep<T> step) throws IOException {
        if (provenance != null && trainingDataProvenanceWriter == null) {
            throw new IllegalArgumentException("provenance was given, but the streamer cannot write it");
        }
        validateFreshPass(input, output);
        int copied = 0;
        try (OutputStream outputStream = Files.newOutputStream(output);
                TrainingEntryWriter<T> writer = openWriter(outputStream, provenance);
                Stream<TrainingEntry<T>> stream = trainingDataReader.readEntries(input)) {
            int index = 0;
            boolean stopped = false;
            for (Iterator<TrainingEntry<T>> entries = stream.iterator(); entries.hasNext(); index++) {
                TrainingEntry<T> entry = entries.next();
                Optional<TrainingSequence<T>> sequence = entry.sequence();
                if (sequence.isEmpty()) {
                    writeThrough(writer, entry);
                } else if (stopped) {
                    writeThrough(writer, entry);
                    copied++;
                } else {
                    Outcome<T> outcome = step.apply(index, sequence.get());
                    writeThrough(writer, tagged(outcome.sequence()));
                    stopped = outcome.stop();
                }
            }
        }
        return copied;
    }

    /**
     * Validates the precondition of a fresh rewrite: the input and output must be different paths, and
     * the output must be absent or empty.
     *
     * <p>
     * {@link #rewrite} runs this check itself. A caller that does costly or fallible work before
     * rewriting can also run it ahead of that work.
     *
     * @param input the training data file to rewrite
     * @param output the file to write
     * @throws ReviewPreconditionException if {@code input} and {@code output} are the same path, or
     *         {@code output} already exists and is non-empty
     * @throws IOException if probing the output file's size fails
     */
    static void validateFreshPass(Path input, Path output) throws IOException {
        if (input.equals(output)) {
            throw new ReviewPreconditionException("input and output must be different paths: " + input);
        }
        if (Files.exists(output) && Files.size(output) > 0) {
            throw new ReviewPreconditionException("output must be absent or empty: " + output);
        }
    }

    /**
     * Writes a single entry to the output and flushes immediately, so a crash leaves every
     * already-written entry intact.
     *
     * @param writer the output writer
     * @param entry the entry to write
     * @throws IOException if writing or flushing fails
     */
    private void writeThrough(TrainingEntryWriter<T> writer, TrainingEntry<T> entry) throws IOException {
        writer.write(entry);
        writer.flush();
    }
}
