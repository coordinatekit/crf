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

import org.coordinatekit.crf.core.CrfConfigurationException;
import org.coordinatekit.crf.core.CrfInputException;
import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.Sequence;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.feature.FeatureExtractor;
import org.coordinatekit.crf.core.io.EmptyTagSetException;
import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.coordinatekit.crf.core.preprocessing.InvalidInputException;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.preprocessing.Tokenizer;
import org.coordinatekit.crf.core.preprocessing.TrainingPositionedToken;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorSupport.extractDisplayFeatures;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.oneLineMessage;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.requireTags;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.resolveVerboseFeatures;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.tokensOf;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.toSegments;
import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;

/**
 * Takes the entries of an input file in order, presents the ones that a rule selects, and writes
 * each to an output file.
 *
 * <p>
 * The output holds one entry for each input entry that the session has settled, in input order, so
 * a later session on the same files continues where this one stopped. An entry that the rule passes
 * over is written as read. A selected entry's text is split by the {@link Tokenizer} and presented
 * through the {@link TaggingInterface}. {@link TaggingAction#accept() Accept} writes its tokens
 * with the chosen tags, {@link TaggingAction#skip() skip} writes its text untagged, and
 * {@link TaggingAction#exit() exit} ends the session without writing it.
 *
 * <p>
 * {@link TaggingAction#editText(String) Edit text} splits and tags a new text in place of the
 * entry's. A token outside the edited part keeps its tag. An accept then writes the new text, and a
 * skip still writes the entry's. A new text that cannot be prepared leaves the sequence as it was,
 * which is presented once more with a {@link RejectedEdit} that says why.
 *
 * <p>
 * Each sequence is presented with a {@link SessionProgress} that holds its position in the input
 * and counts the selected sequences of the whole input, so a later session shows the counts that an
 * uninterrupted one would show. A sequence that fails counts as skipped from the time it is
 * reached.
 *
 * <p>
 * The rule is a {@link Predicate} that is true for an entry to present, such as
 * {@link EntryFilters#untagged()}. It sees every entry of the input before the first one is
 * presented, including the entries that earlier sessions settled.
 *
 * <p>
 * A token starts from its stored tag when the entry has tags and the tokenizer splits its text into
 * the stored tokens. Otherwise it starts from the top tag of the {@link CrfTagger}, or from
 * {@link TagProvider#startingTag()} when there is no tagger.
 *
 * <p>
 * A sequence that the rule or the preparation of its entry fails on is reported and held back, and
 * the session goes on. It is written untagged once a later entry settles its position, and is
 * otherwise tried again by the next session. A failure of the setup, such as a
 * {@link TokenizerMismatchException}, or of a read or write, ends the session instead.
 *
 * <p>
 * Instances are constructed via the nested {@link Builder}. A caller outside this package runs one
 * through {@link AnnotationSessionRunner}, with an {@link AnnotationSessionConfiguration} that
 * names the files.
 *
 * @param <T> the tag type
 * @see Builder
 * @see EntryFilters
 */
@NullMarked
public final class AnnotationSession<T extends Comparable<T>> {
    /**
     * Builder for {@link AnnotationSession}.
     *
     * <p>
     * {@link #filter(Predicate)}, {@link #tagProvider(TagProvider)},
     * {@link #taggingInterface(TaggingInterface)}, and {@link #tokenizer(Tokenizer)} are required.
     *
     * @param <T> the tag type
     */
    public static final class Builder<T extends Comparable<T>> {
        private @Nullable FeatureExtractor featureExtractor;
        private @Nullable Predicate<TrainingEntry<T>> filter;
        private @Nullable CrfTagger<T> tagger;
        private @Nullable TaggingInterface<T> taggingInterface;
        private @Nullable TagProvider<T> tagProvider;
        private @Nullable Tokenizer tokenizer;
        private @Nullable FeatureExtractor verboseFeatureExtractor;

        private Builder() {}

        /**
         * Builds the session.
         *
         * @return a new {@link AnnotationSession}
         * @throws EmptyTagSetException if the supplied {@link TagProvider#tags()} set is empty
         * @throws IllegalStateException if {@link #tagProvider(TagProvider) tagProvider},
         *         {@link #tokenizer(Tokenizer) tokenizer}, {@link #filter(Predicate) filter}, or
         *         {@link #taggingInterface(TaggingInterface) taggingInterface} has not been set
         */
        public AnnotationSession<T> build() {
            if (tagProvider == null) {
                throw new IllegalStateException("tagProvider must be set");
            } else if (tokenizer == null) {
                throw new IllegalStateException("tokenizer must be set");
            } else if (filter == null) {
                throw new IllegalStateException("filter must be set");
            } else if (taggingInterface == null) {
                throw new IllegalStateException("taggingInterface must be set");
            }
            requireTags(tagProvider);

            return new AnnotationSession<>(this);
        }

        /**
         * Sets the feature extractor used to compute the key display features shown by the feature view of
         * the tagging interface. When {@code null}, the key-feature view is not offered. The extracted
         * features have no effect on tagging or the written training data. A sequence whose features cannot
         * be extracted fails like any other that cannot be prepared.
         *
         * @param featureExtractor the display feature extractor, or {@code null} to disable the feature
         *        display
         * @return this builder
         */
        public Builder<T> featureExtractor(@Nullable FeatureExtractor featureExtractor) {
            this.featureExtractor = featureExtractor;
            return this;
        }

        /**
         * Sets the rule that selects the entries to present.
         *
         * <p>
         * Each session asks the rule about every entry again, so the rule has to give the same answer for
         * the same entry each time. Otherwise the {@link SessionProgress} counts differ from one session to
         * the next.
         *
         * @param filter the rule, true for an entry to present
         * @return this builder
         * @throws NullPointerException if {@code filter} is {@code null}
         * @see EntryFilters
         */
        public Builder<T> filter(Predicate<TrainingEntry<T>> filter) {
            this.filter = Objects.requireNonNull(filter, "filter must not be null");
            return this;
        }

        /**
         * Sets the CRF tagger used to suggest tags. Its tokenizer must split text as the
         * {@link #tokenizer(Tokenizer) tokenizer} does.
         *
         * @param tagger the tagger, or {@code null} to run without tag suggestions
         * @return this builder
         */
        public Builder<T> tagger(@Nullable CrfTagger<T> tagger) {
            this.tagger = tagger;
            return this;
        }

        /**
         * Sets the tagging interface used to present each selected sequence to the user.
         *
         * @param taggingInterface the tagging interface
         * @return this builder
         * @throws NullPointerException if {@code taggingInterface} is {@code null}
         */
        public Builder<T> taggingInterface(TaggingInterface<T> taggingInterface) {
            this.taggingInterface = Objects.requireNonNull(taggingInterface, "taggingInterface must not be null");
            return this;
        }

        /**
         * Sets the tag provider, whose {@link TagProvider#tags()} set defines the tag space.
         *
         * @param tagProvider the tag provider
         * @return this builder
         * @throws NullPointerException if {@code tagProvider} is {@code null}
         */
        public Builder<T> tagProvider(TagProvider<T> tagProvider) {
            this.tagProvider = Objects.requireNonNull(tagProvider, "tagProvider must not be null");
            return this;
        }

        /**
         * Sets the tokenizer that splits the text of each selected entry. The tokens and excluded runs that
         * it returns are the ones written for an accepted sequence.
         *
         * @param tokenizer the tokenizer
         * @return this builder
         * @throws NullPointerException if {@code tokenizer} is {@code null}
         */
        public Builder<T> tokenizer(Tokenizer tokenizer) {
            this.tokenizer = Objects.requireNonNull(tokenizer, "tokenizer must not be null");
            return this;
        }

        /**
         * Sets the feature extractor used to compute the verbose display features shown only by the
         * all-features view of the tagging interface. When {@code null} and a {@link #tagger(CrfTagger)
         * tagger} is configured, the view shows the tagger's own features. The extracted features have no
         * effect on tagging or the written training data. A sequence whose features cannot be extracted
         * fails like any other that cannot be prepared.
         *
         * @param verboseFeatureExtractor the verbose display feature extractor, or {@code null} to use the
         *        tagger fallback (or no verbose display)
         * @return this builder
         */
        public Builder<T> verboseFeatureExtractor(@Nullable FeatureExtractor verboseFeatureExtractor) {
            this.verboseFeatureExtractor = verboseFeatureExtractor;
            return this;
        }
    }

    /** The writer of one run, with what the run has counted and what it still holds back. */
    private static final class Progress<T extends Comparable<T>> {
        int accepted;
        int changed;
        private final int earlierAccepted;
        private final int earlierSkipped;
        int failed;
        /** The failed sequences not yet written, which a later entry settles. */
        private final List<TrainingEntry<T>> held = new ArrayList<>();
        int passedOver;
        private final int selected;
        private int settled;
        int skipped;
        private final int total;
        private final TrainingEntryWriter<T> writer;

        Progress(TrainingEntryWriter<T> writer, SessionFiles.Counts counts, Selection selection) {
            BitSet settledSelected = selection.selected().get(0, counts.settled());
            BitSet settledAccepted = (BitSet) settledSelected.clone();
            settledAccepted.and(counts.tagged());
            this.earlierAccepted = settledAccepted.cardinality();
            this.earlierSkipped = settledSelected.cardinality() - earlierAccepted;
            this.selected = selection.selected().cardinality();
            this.settled = counts.settled();
            this.total = counts.total();
            this.writer = writer;
        }

        void hold(TrainingEntry<T> entry) {
            held.add(entry);
        }

        /**
         * Returns the progress at the sequence with this number: its position in the input and the counts
         * over the selected sequences. A failed sequence counts as skipped from the time it is reached,
         * whether or not it has been written.
         */
        SessionProgress sessionProgress(int sequenceNumber) {
            int allAccepted = earlierAccepted + accepted;
            int allSkipped = earlierSkipped + skipped + failed;
            return SessionProgress.builder()
                    .accepted(allAccepted)
                    .left(selected - allAccepted - allSkipped)
                    .position(sequenceNumber, total)
                    .skipped(allSkipped)
                    .build();
        }

        SessionSummary summary() {
            return new SessionSummary(accepted, changed, failed, passedOver, settled, skipped, total, held.size());
        }

        /** Writes an entry and flushes it, so that a killed run keeps it. */
        void write(TrainingEntry<T> entry) throws IOException {
            writer.write(entry);
            writer.flush();
            settled++;
        }

        /** Writes the held entries, which has to happen before any later entry is written. */
        void writeHeld() throws IOException {
            for (TrainingEntry<T> entry : held) {
                write(entry);
            }
            held.clear();
        }
    }

    /**
     * What the rule decided for each entry of the input, by zero-based position.
     *
     * @param selected the positions of the sequences that the progress counts cover: the entries to
     *        present and the entries that the rule failed on
     * @param failures the positions that the rule failed on, with its exception. They are in
     *        {@code selected} too, so they are looked up first.
     */
    private record Selection(BitSet selected, Map<Integer, RuntimeException> failures) {}

    private static final Logger LOG = LoggerFactory.getLogger(AnnotationSession.class);

    private final @Nullable FeatureExtractor featureExtractor;
    private final Predicate<TrainingEntry<T>> filter;
    private final @Nullable CrfTagger<T> tagger;
    private final TaggingInterface<T> taggingInterface;
    private final TagProvider<T> tagProvider;
    private final Tokenizer tokenizer;
    private final @Nullable FeatureExtractor verboseFeatureExtractor;

    private AnnotationSession(Builder<T> builder) {
        this.featureExtractor = builder.featureExtractor;
        this.filter = Objects.requireNonNull(builder.filter, "filter must be set");
        this.tagger = builder.tagger;
        this.taggingInterface = Objects.requireNonNull(builder.taggingInterface, "taggingInterface must be set");
        this.tagProvider = Objects.requireNonNull(builder.tagProvider, "tagProvider must be set");
        this.tokenizer = Objects.requireNonNull(builder.tokenizer, "tokenizer must be set");
        this.verboseFeatureExtractor = builder.verboseFeatureExtractor;
    }

    /**
     * Returns a new builder for {@link AnnotationSession}.
     *
     * @param <T> the tag type
     * @return a new builder with no values set
     */
    public static <T extends Comparable<T>> Builder<T> builder() {
        return new Builder<>();
    }

    private void fail(
            Progress<T> progress,
            TrainingEntry<T> entry,
            int sequenceNumber,
            RuntimeException exception,
            SessionListener listener
    ) {
        // An input failure says enough in its message. Anything else needs its stack trace to be fixed.
        if (!(exception instanceof CrfInputException)) {
            LOG.warn("Could not process sequence {}.", sequenceNumber, exception);
        }
        listener.sequenceFailed(sequenceNumber, oneLineMessage(exception));
        progress.failed++;
        progress.hold(untagged(entry.surface()));
    }

    /**
     * Prepares a text for presentation, starting from the tags of {@code stored} when the tokenizer
     * splits the text into its tokens. The result holds the tokenizer's tokenization.
     *
     * @throws TokenizerMismatchException if the tagger splits the text into other tokens than the
     *         tokenizer does
     * @throws InvalidInputException if the tokenizer does not keep the text unchanged
     */
    private AnnotatorSequence<T> prepare(String text, @Nullable TrainingSequence<T> stored, int sequenceNumber) {
        Tokenization tokenization = tokenizer.tokenize(text);
        List<String> tokens = tokensOf(tokenization.sequence());
        TaggedTokenization<T> tagged = null;
        if (tagger != null) {
            tagged = tagger.tag(text);
            List<String> taggedTokens = tokensOf(tagged.taggedSequence());
            if (!taggedTokens.equals(tokens)) {
                throw new TokenizerMismatchException(sequenceNumber, tokens, taggedTokens);
            }
        }
        // Writing such a tokenization would silently change the stored text.
        if (!tokenization.surface().equals(text)) {
            throw new InvalidInputException(text, "the tokenizer does not keep this text unchanged");
        }

        AnnotatorSequence.Builder<T> builder = tagged != null ? AnnotatorSequence.builder(tagged, tagProvider)
                : AnnotatorSequence.builder(tokenization, tagProvider);
        if (stored != null && tokensOf(stored).equals(tokens)) {
            builder.initialTags(stored.stream().map(TrainingPositionedToken::tag).toList());
        }
        Sequence<? extends PositionedToken> presentedTokens = tagged != null ? tagged.taggedSequence()
                : tokenization.sequence();
        List<Set<Feature>> features = extractDisplayFeatures(featureExtractor, presentedTokens);
        List<Set<Feature>> verboseFeatures = resolveVerboseFeatures(verboseFeatureExtractor, tagged, presentedTokens);
        return builder.features(features).tokenization(tokenization).verboseFeatures(verboseFeatures).build();
    }

    /**
     * Prepares an edited text of the sequence with this number.
     *
     * @return the sequence of the new text, with the tags of {@code previous} outside the edited part,
     *         or {@code previous} with a {@link RejectedEdit} when the text cannot be prepared
     */
    private AnnotatorSequence<T> prepareEdit(AnnotatorSequence<T> previous, String text, int sequenceNumber) {
        AnnotatorSequence<T> edited;
        try {
            edited = prepare(text, null, sequenceNumber);
        } catch (RuntimeException exception) {
            requireSequenceFailure(exception);
            if (!(exception instanceof CrfInputException)) {
                LOG.warn("Could not prepare the edited text of sequence {}.", sequenceNumber, exception);
            }
            return previous.withRejectedEdit(new RejectedEdit(text, oneLineMessage(exception)));
        }
        return edited.withTagsKeptFrom(previous);
    }

    /**
     * Settles one entry that follows the last one in the output, or holds it back.
     *
     * @return {@code false} when the user ended the session
     */
    private boolean process(
            Progress<T> progress,
            Selection selection,
            TrainingEntry<T> entry,
            int index,
            SessionListener listener
    ) throws IOException {
        RuntimeException filterFailure = selection.failures().get(index);
        if (filterFailure != null) {
            fail(progress, entry, index + 1, filterFailure, listener);
            return true;
        }
        if (!selection.selected().get(index)) {
            progress.writeHeld();
            progress.write(entry);
            progress.passedOver++;
            return true;
        }

        // Outside the try, so that wrong counts are not reported as a failure of this sequence.
        SessionProgress sessionProgress = progress.sessionProgress(index + 1);
        AnnotatorSequence<T> prepared;
        try {
            prepared = prepare(entry.surface(), entry.sequence().orElse(null), index + 1);
        } catch (RuntimeException exception) {
            requireSequenceFailure(exception);
            fail(progress, entry, index + 1, exception, listener);
            return true;
        }

        // Ahead of presenting, so that an exit leaves the earlier failures settled.
        progress.writeHeld();
        SequencePresenter.Decision<T> decision = new SequencePresenter<>(
                taggingInterface,
                prepared,
                sessionProgress,
                tagProvider.tags(),
                (sequence, text) -> prepareEdit(sequence, text, index + 1)
        ).present();
        return switch (decision.outcome()) {
            case ACCEPT -> {
                AnnotatorSequence<T> accepted = decision.sequence();
                progress.write(
                        tagged(TrainingSequence.ofSegments(toSegments(accepted.tokenization(), accepted.currentTags())))
                );
                progress.accepted++;
                if (!accepted.surface().equals(prepared.surface())
                        || !accepted.currentTags().equals(prepared.currentTags())) {
                    progress.changed++;
                }
                yield true;
            }
            case SKIP -> {
                progress.write(untagged(entry.surface()));
                progress.skipped++;
                yield true;
            }
            case EXIT -> false;
        };
    }

    /**
     * Rejects an entry with a stored tag that the tag provider does not define. A format's reader may
     * let one through, and the session would offer it and write it back.
     *
     * @throws InvalidTrainingDataException if the entry holds such a tag
     */
    private void requireDefinedTags(TrainingEntry<T> entry, int sequenceNumber, Path input) {
        TrainingSequence<T> stored = entry.sequence().orElse(null);
        if (stored == null) {
            return;
        }
        for (TrainingPositionedToken<T> token : stored) {
            if (!tagProvider.tags().contains(token.tag())) {
                // The name the file holds. A provider may not encode a tag that it does not define.
                String encoded = tagProvider.encode(token.tag());
                throw new InvalidTrainingDataException(
                        String.format(
                                Locale.getDefault(),
                                "Sequence %,d in %s has the tag %s, which the tag provider does not define.",
                                sequenceNumber,
                                input,
                                encoded != null ? encoded : String.valueOf(token.tag())
                        )
                );
            }
        }
    }

    /**
     * Rethrows an exception from the rule or from preparing a sequence that would repeat for every
     * sequence, and returns for one that fails this sequence alone.
     */
    private static void requireSequenceFailure(RuntimeException exception) {
        if (exception instanceof CrfConfigurationException || exception instanceof UncheckedIOException) {
            throw exception;
        }
    }

    /**
     * Runs one session over the files, from the first entry that the output does not hold. It prints
     * nothing.
     *
     * <p>
     * When the output already holds every entry, the rule is not asked and no writer is opened.
     *
     * @param files the input and output of the session
     * @param counts the result of {@link SessionFiles#check()} on {@code files}
     * @param listener hears of each sequence that fails
     * @return the counts of the run
     * @throws IllegalArgumentException if the tagging interface changes the tag of a position past the
     *         last token, or to a tag that the tag provider does not define
     * @throws TokenizerMismatchException if the tagger and the tokenizer split an entry or an edited
     *         text differently
     * @throws TokenMismatchException if the rule is {@link EntryFilters#doubtful} and the tagger splits
     *         a stored sequence into other tokens
     * @throws IOException if either file cannot be read, or the output cannot be written
     * @throws InvalidTrainingDataException if either file is malformed, an entry holds text that the
     *         output format cannot store, or an input entry has a stored tag that the tag provider does
     *         not define; such a tag is found before the output is opened for writing
     * @throws java.io.UncheckedIOException if reading a file fails after it is opened, or the rule or
     *         the preparation of a sequence throws one
     */
    SessionSummary run(SessionFiles<T> files, SessionFiles.Counts counts, SessionListener listener) throws IOException {
        if (counts.complete()) {
            return new SessionSummary(0, 0, 0, 0, counts.settled(), 0, counts.total(), 0);
        }
        Selection selection = select(files);
        // Opened after selecting, so that a failing setup leaves no new file, and before the first
        // presentation, so that an unwritable output fails before any tagging is lost.
        try (TrainingEntryWriter<T> writer = files.openWriter(); Stream<TrainingEntry<T>> stream = files.readInput()) {
            Progress<T> progress = new Progress<>(writer, counts, selection);
            int index = 0;
            for (Iterator<TrainingEntry<T>> entries = stream.iterator(); entries.hasNext(); index++) {
                TrainingEntry<T> entry = entries.next();
                if (index >= counts.settled() && !process(progress, selection, entry, index, listener)) {
                    break;
                }
            }
            return progress.summary();
        }
    }

    /** Checks the stored tags of every entry of the input and applies the rule to it. */
    private Selection select(SessionFiles<T> files) throws IOException {
        BitSet selected = new BitSet();
        Map<Integer, RuntimeException> failures = new HashMap<>();
        try (Stream<TrainingEntry<T>> stream = files.readInput()) {
            int index = 0;
            for (Iterator<TrainingEntry<T>> entries = stream.iterator(); entries.hasNext(); index++) {
                TrainingEntry<T> entry = entries.next();
                // Outside the try, so that an undefined tag ends the session.
                requireDefinedTags(entry, index + 1, files.input());
                try {
                    selected.set(index, filter.test(entry));
                } catch (RuntimeException exception) {
                    requireSequenceFailure(exception);
                    selected.set(index);
                    failures.put(index, exception);
                }
            }
        }
        return new Selection(selected, failures);
    }

    /**
     * Returns the names of the model's tags that the tag provider does not define, whose scores the
     * session ignores.
     *
     * @return the encoded names in sorted order, empty when there is no tagger
     */
    List<String> undefinedModelTags() {
        if (tagger == null) {
            return List.of();
        }
        Set<String> definedNames = tagProvider.tags()
                .stream()
                .map(tagProvider::encode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return tagger.tagNames().stream().filter(name -> !definedNames.contains(name)).sorted().toList();
    }
}
