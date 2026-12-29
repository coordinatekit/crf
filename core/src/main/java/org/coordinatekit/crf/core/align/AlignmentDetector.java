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
package org.coordinatekit.crf.core.align;

import static org.coordinatekit.crf.core.align.AlignmentModels.exactMatchStrategy;
import static org.coordinatekit.crf.core.align.AlignmentModels.sequenceAlignment;

import org.coordinatekit.crf.core.CrfInputException;
import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.coordinatekit.crf.core.preprocessing.TrainingPositionedToken;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.coordinatekit.crf.core.preprocessing.Tokenizer;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Detects training sequences that no longer align with a tokenizer.
 *
 * <p>
 * Given a black-box {@link Tokenizer} and a {@link TrainingDataReader},
 * {@link #detectStreaming(Path)} produces an {@link AlignmentReport} that streams each stored
 * sequence's alignment: it reconstructs the surface, re-tokenizes it, and compares the result
 * against the stored token list using an {@link AlignmentStrategy} (the exact-match policy by
 * default). A sequence is <em>aligned</em> iff the strategy finds no differences between the
 * re-tokenized and stored token lists. {@link #detectMaterialized(Path)} captures those results
 * once for cheap repeated access, and the single-sequence comparison is exposed directly via
 * {@link #align(int, TrainingSequence)}. The detector is read-only: it mutates nothing, streams in
 * {@code O(1)} memory, and is safe to run headless or in CI to gauge the blast radius of a
 * tokenizer change.
 *
 * <p>
 * Untagged entries have no tokens to compare, so a report covers the tagged sequences alone. Each
 * {@link SequenceAlignment#sequenceIndex()} still counts every entry, so it matches the sequence's
 * position in the file.
 *
 * @param <T> the tag type of the training data
 * @see AlignmentReport
 * @see SequenceAlignment
 * @see AlignmentStrategy
 */
public final class AlignmentDetector<T extends Comparable<T>> {
    private final TrainingDataReader<T> reader;
    private final AlignmentStrategy strategy;
    private final Tokenizer tokenizer;

    /**
     * Constructs a detector over the given tokenizer and reader, using the exact-match strategy.
     *
     * @param tokenizer the tokenizer to re-tokenize reconstructed surfaces with
     * @param reader the reader used to read stored sequences from the training data
     * @throws NullPointerException if either argument is null
     */
    public AlignmentDetector(Tokenizer tokenizer, TrainingDataReader<T> reader) {
        this(tokenizer, reader, exactMatchStrategy());
    }

    /**
     * Constructs a detector over the given tokenizer, reader, and comparison strategy.
     *
     * @param tokenizer the tokenizer to re-tokenize reconstructed surfaces with
     * @param reader the reader used to read stored sequences from the training data
     * @param strategy the strategy used to compare stored and re-tokenized token lists
     * @throws NullPointerException if any argument is null
     */
    public AlignmentDetector(Tokenizer tokenizer, TrainingDataReader<T> reader, AlignmentStrategy strategy) {
        this.tokenizer = Objects.requireNonNull(tokenizer, "tokenizer must not be null");
        this.reader = Objects.requireNonNull(reader, "reader must not be null");
        this.strategy = Objects.requireNonNull(strategy, "strategy must not be null");
    }

    /**
     * Aligns a single stored sequence against the tokenizer.
     *
     * <p>
     * The sequence's {@link TrainingSequence#surface() surface} is reconstructed and re-tokenized, then
     * the result is compared against its stored tokens. If the tokenizer throws an exception that
     * implements {@link CrfInputException}, the alignment is reported as
     * {@link AlignmentStatus#UNTOKENIZABLE} rather than propagating. Any other tokenizer exception
     * propagates.
     *
     * @param sequenceIndex the zero-based index of the sequence within its source file
     * @param sequence the stored training sequence
     * @return the alignment result
     */
    public SequenceAlignment<T> align(int sequenceIndex, TrainingSequence<T> sequence) {
        List<String> storedTokens = sequence.stream().map(TrainingPositionedToken::token).toList();
        String surface = sequence.surface();

        List<String> retokenizedTokens;
        try {
            retokenizedTokens = tokenizer.tokenize(surface).sequence().stream().map(PositionedToken::token).toList();
        } catch (RuntimeException exception) {
            if (!(exception instanceof CrfInputException)) {
                throw exception;
            }
            String message = exception.getMessage();
            String failureReason = message != null ? message : exception.toString();
            return sequenceAlignment(
                    sequenceIndex,
                    AlignmentStatus.UNTOKENIZABLE,
                    sequence,
                    List.of(),
                    null,
                    failureReason
            );
        }

        TokenComparison comparison = strategy.compare(storedTokens, retokenizedTokens);
        AlignmentStatus status = comparison.aligned() ? AlignmentStatus.ALIGNED : AlignmentStatus.MISALIGNED;
        return sequenceAlignment(sequenceIndex, status, sequence, retokenizedTokens, comparison, null);
    }

    /**
     * Streams each stored sequence's alignment from a file in document order.
     *
     * <p>
     * Reads the stored entries with the configured {@link TrainingDataReader} and aligns each tagged
     * one against the tokenizer via {@link #align(int, TrainingSequence)}. The index is assigned during
     * the sequential traversal and advances for every entry, tagged or not. Keeps the reader
     * encapsulated here while {@link StreamingAlignmentReport} owns the public freshness and
     * stream-closing contract over this stream.
     *
     * @param trainingDataFile the training data file to read
     * @return a lazy, ordered stream of per-sequence alignments that must be closed after use
     * @throws IOException if the file cannot be opened
     */
    Stream<SequenceAlignment<T>> alignSequences(Path trainingDataFile) throws IOException {
        AtomicInteger index = new AtomicInteger();
        return reader.readEntries(trainingDataFile).flatMap(entry -> {
            int sequenceIndex = index.getAndIncrement();
            return entry.sequence().stream().map(sequence -> align(sequenceIndex, sequence));
        });
    }

    /**
     * Builds an in-memory {@link MaterializedAlignmentReport} over a training data file.
     *
     * <p>
     * Reads and tokenizes {@code trainingDataFile} once, capturing every {@link SequenceAlignment} so
     * the returned report's accessors are cheap and need no file handle. Equivalent to
     * {@link #detectStreaming(Path) detectStreaming(trainingDataFile)}{@code .materialize()}.
     *
     * @param trainingDataFile the training data file to inspect
     * @return an in-memory report over the file
     * @throws IOException if the file cannot be opened
     * @throws InvalidTrainingDataException if the XML reader reads a file that is not well-formed CRF
     *         training XML
     * @throws java.io.UncheckedIOException if the XML reader fails to read the file after opening it
     * @throws NullPointerException if {@code trainingDataFile} is null
     */
    public MaterializedAlignmentReport<T> detectMaterialized(Path trainingDataFile) throws IOException {
        return detectStreaming(trainingDataFile).materialize();
    }

    /**
     * Builds a lazy {@link StreamingAlignmentReport} over a training data file.
     *
     * <p>
     * No I/O happens here: the returned report pairs this detector with {@code trainingDataFile} and
     * streams each sequence's alignment on demand via {@link StreamingAlignmentReport#sequences()}. See
     * {@link StreamingAlignmentReport} for the live-view cost and the stream-closing contract.
     *
     * @param trainingDataFile the training data file to inspect
     * @return a lazy report over the file
     * @throws NullPointerException if {@code trainingDataFile} is null
     */
    public StreamingAlignmentReport<T> detectStreaming(Path trainingDataFile) {
        Objects.requireNonNull(trainingDataFile, "trainingDataFile must not be null");
        return new StreamingAlignmentReport<>(this, trainingDataFile);
    }
}
