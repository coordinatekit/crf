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
package org.coordinatekit.crf.annotator.terminal;

import org.coordinatekit.crf.annotator.AnnotatorSequence;
import org.coordinatekit.crf.annotator.AnnotatorToken;
import org.coordinatekit.crf.annotator.RejectedEdit;
import org.coordinatekit.crf.annotator.SessionProgress;
import org.coordinatekit.crf.annotator.TaggingAction;
import org.coordinatekit.crf.annotator.TaggingInterface;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.FeatureFormat;
import org.coordinatekit.crf.core.io.EmptyTagSetException;
import org.coordinatekit.crf.core.spi.CrfServices;
import org.jline.terminal.Terminal;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

import static org.coordinatekit.crf.annotator.TaggingAction.accept;
import static org.coordinatekit.crf.annotator.TaggingAction.changeTag;
import static org.coordinatekit.crf.annotator.TaggingAction.editText;
import static org.coordinatekit.crf.annotator.TaggingAction.exit;
import static org.coordinatekit.crf.annotator.TaggingAction.skip;
import static org.coordinatekit.crf.annotator.TaggingAction.undo;
import static org.coordinatekit.crf.annotator.terminal.TagSearch.tagSearch;
import static org.coordinatekit.crf.annotator.terminal.TaggingViewModels.sequenceViewModel;
import static org.coordinatekit.crf.annotator.terminal.TaggingViewModels.tagScreen;
import static org.coordinatekit.crf.annotator.terminal.TaggingViewModels.textScreenViewModel;

/**
 * A {@link TaggingInterface} implementation that drives a JLine-backed terminal.
 *
 * <p>
 * Each call to {@link #present(AnnotatorSequence, SessionProgress)} runs a render, read, and parse
 * loop over its collaborators until the input asks for a {@link TaggingAction}: a
 * {@link TerminalScreen} owns the terminal I/O, an {@link InputParser} maps input on the sequence
 * screen to a {@link TaggingCommand}, a {@link TagInputParser} maps input on the tag screen to a
 * {@link TagCommand}, a {@link TagSearch} finds tags by name, and a {@link SequenceScreenRenderer},
 * {@link TagScreenRenderer}, or {@link TextScreenRenderer} lays out a view model built by
 * {@link TaggingViewModels}. The text screen edits the text of the sequence in place, and takes the
 * line as typed. The text and the tags come from the sequence, and the only state this class keeps
 * between calls is the chosen feature view. The terminal supplied at construction is borrowed for
 * the duration of the call; this class never closes it.
 *
 * <p>
 * Instances are constructed via the nested {@link Builder}. The builder validates that the supplied
 * {@link TagProvider}'s {@link TagProvider#tags() tags} set is non-empty so that the tag screen has
 * at least one tag to offer.
 *
 * @param <T> the tag type
 * @see Builder
 */
public final class TerminalTaggingInterface<T extends Comparable<T>> implements TaggingInterface<T> {
    /**
     * Builder for {@link TerminalTaggingInterface}.
     *
     * <p>
     * {@link #tagProvider(TagProvider)} and {@link #terminal(Terminal)} are required. The other setters
     * carry sensible defaults: {@link #maxTokenDisplayWidth(int) maxTokenDisplayWidth} defaults to
     * {@code 30}, {@link #threshold(double) threshold} defaults to {@code 0.80}, and the
     * {@link #featureFormat(FeatureFormat) featureFormat} defaults to
     * {@link CrfServices#featureFormat()}.
     *
     * @param <T> the tag type
     */
    public static final class Builder<T extends Comparable<T>> {
        private @Nullable FeatureFormat featureFormat;
        private int maxTokenDisplayWidth = 30;
        private @Nullable TagProvider<T> tagProvider;
        private @Nullable Terminal terminal;
        private double threshold = 0.80;

        private Builder() {}

        /**
         * Builds the interface.
         *
         * @return a new {@link TerminalTaggingInterface}
         * @throws EmptyTagSetException if the supplied {@link TagProvider#tags()} set is empty
         * @throws IllegalStateException if {@link #tagProvider(TagProvider)} or {@link #terminal(Terminal)}
         *         have not been set
         */
        public TerminalTaggingInterface<T> build() {
            if (tagProvider == null) {
                throw new IllegalStateException("tagProvider must be set");
            }
            if (terminal == null) {
                throw new IllegalStateException("terminal must be set");
            }
            if (tagProvider.tags().isEmpty()) {
                throw new EmptyTagSetException(
                        String.format(
                                "The tag provider must contain at least one tag. This can be accomplished by ensuring"
                                        + " `tags()` returns a value on `%s`.",
                                tagProvider.getClass().getName()
                        )
                );
            }
            return new TerminalTaggingInterface<>(this);
        }

        /**
         * Sets the feature format used to render each structured feature to its displayed string. Defaults
         * to {@link CrfServices#featureFormat()} — the single registered format, or the built-in fallback.
         * The display renders features through this format and never sees the model's flat strings
         * otherwise.
         *
         * @param featureFormat the feature format, must not be null
         * @return this builder
         */
        public Builder<T> featureFormat(FeatureFormat featureFormat) {
            this.featureFormat = Objects.requireNonNull(featureFormat, "featureFormat must not be null");
            return this;
        }

        /**
         * Sets the maximum display width (in terminal cells) used for the token column on the sequence
         * screen.
         *
         * @param maxTokenDisplayWidth the maximum width, must be positive
         * @return this builder
         * @throws IllegalArgumentException if {@code maxTokenDisplayWidth} is not positive
         */
        public Builder<T> maxTokenDisplayWidth(int maxTokenDisplayWidth) {
            if (maxTokenDisplayWidth <= 0) {
                throw new IllegalArgumentException(
                        "maxTokenDisplayWidth must be positive, got: " + maxTokenDisplayWidth
                );
            }
            this.maxTokenDisplayWidth = maxTokenDisplayWidth;
            return this;
        }

        /**
         * Sets the tag provider, whose {@link TagProvider#tags()} set defines the tag space offered on the
         * tag screen.
         *
         * @param tagProvider the tag provider, must not be null
         * @return this builder
         */
        public Builder<T> tagProvider(TagProvider<T> tagProvider) {
            this.tagProvider = Objects.requireNonNull(tagProvider, "tagProvider must not be null");
            return this;
        }

        /**
         * Sets the JLine terminal used for input and output. Ownership is not transferred; the caller is
         * responsible for closing it.
         *
         * @param terminal the terminal, must not be null
         * @return this builder
         */
        public Builder<T> terminal(Terminal terminal) {
            this.terminal = Objects.requireNonNull(terminal, "terminal must not be null");
            return this;
        }

        /**
         * Sets the confidence threshold below which token rows are highlighted (bold + yellow) on the
         * sequence screen. A row is highlighted when the score of its current tag is strictly less than
         * this value. On a token that has model scores, a current tag without one counts as {@code 0.0}. A
         * token without model scores is never highlighted.
         *
         * @param threshold the threshold, in the closed interval {@code [0.0, 1.0]}
         * @return this builder
         * @throws IllegalArgumentException if {@code threshold} is outside {@code [0.0, 1.0]} or is
         *         {@code NaN}
         */
        public Builder<T> threshold(double threshold) {
            if (Double.isNaN(threshold) || threshold < 0.0 || threshold > 1.0) {
                throw new IllegalArgumentException("threshold must be in [0.0, 1.0], got: " + threshold);
            }
            this.threshold = threshold;
            return this;
        }
    }

    private final FeatureFormat featureFormat;
    private final FeatureViewState featureViewState;
    private final InputParser inputParser;
    private final TerminalScreen screen;
    private final SequenceScreenRenderer sequenceScreenRenderer;
    private final TagInputParser tagInputParser;
    private final TagProvider<T> tagProvider;
    private final TagScreenRenderer tagScreenRenderer;
    private final TextScreenRenderer textScreenRenderer;
    private final double threshold;

    /**
     * Creates an interface from {@code builder}, wiring its collaborators over the supplied terminal.
     *
     * @param builder the builder holding the tag provider, terminal, and display settings
     */
    private TerminalTaggingInterface(Builder<T> builder) {
        this.tagProvider = Objects.requireNonNull(builder.tagProvider, "tagProvider must be set");
        this.threshold = builder.threshold;
        this.featureFormat = builder.featureFormat != null ? builder.featureFormat : CrfServices.featureFormat();
        this.screen = new TerminalScreen(Objects.requireNonNull(builder.terminal, "terminal must be set"));
        this.featureViewState = new FeatureViewState();
        this.inputParser = new InputParser();
        this.sequenceScreenRenderer = new SequenceScreenRenderer(builder.maxTokenDisplayWidth);
        this.tagInputParser = new TagInputParser();
        this.tagScreenRenderer = new TagScreenRenderer();
        this.textScreenRenderer = new TextScreenRenderer();
    }

    /**
     * Returns a new builder for {@link TerminalTaggingInterface}.
     *
     * @param <T> the tag type
     * @return a new builder with default values
     */
    public static <T extends Comparable<T>> Builder<T> builder() {
        return new Builder<>();
    }

    /**
     * Runs the text screen once, with the editor holding {@code initialText}.
     *
     * @param sequence the sequence being annotated
     * @param progress the position of the sequence in the input and the counts of the session
     * @param initialText the text to edit
     * @param reason why {@code initialText} was not applied, or {@code null} when it was not rejected
     * @return the edit to the line read, or {@code null} when the edit was cancelled or the input ended
     */
    private @Nullable TaggingAction<T> editSurface(
            AnnotatorSequence<T> sequence,
            SessionProgress progress,
            String initialText,
            @Nullable String reason
    ) {
        screen.render(textScreenRenderer, textScreenViewModel(sequence, progress, reason));
        String line = screen.readLine(initialText);
        return line == null ? null : editText(line);
    }

    /**
     * Runs the tag screen for the token at {@code position} until the annotator selects a tag, cancels
     * with Ctrl-C, or the input stream closes.
     *
     * @param sequence the sequence being annotated
     * @param progress the position of the sequence in the input and the counts of the session
     * @param position the zero-based index of the token whose tag is being chosen
     * @return the change to the chosen tag, or {@code null} when the edit was cancelled or the input
     *         ended
     */
    private @Nullable TaggingAction<T> editToken(
            AnnotatorSequence<T> sequence,
            SessionProgress progress,
            int position
    ) {
        List<T> tags = List.copyOf(sequence.tokens().get(position).alternativeTagScores().keySet());
        TagSearch<T> search = null;
        while (true) {
            TagScreen<T> tagScreen = tagScreen(sequence, progress, position, tagProvider, search);
            screen.render(tagScreenRenderer, tagScreen.viewModel());

            String input = screen.readLine();
            if (input == null) {
                return null;
            }

            TagCommand command = tagInputParser.parse(input, tagScreen.tagsByNumber().keySet());
            switch (command.kind()) {
                case FIND_TAGS -> {
                    search = tagSearch(command.text(), tags, tagProvider);
                    if (search.matches().size() == 1) {
                        return changeTag(position, search.matches().getFirst());
                    }
                }
                // A number that is not listed: the loop redraws the tag screen as it is.
                case NOOP -> {
                }
                case SELECT_TAG -> {
                    return changeTag(position, Objects.requireNonNull(tagScreen.tagsByNumber().get(command.number())));
                }
                case SHOW_ALL -> search = null;
            }
        }
    }

    /**
     * Renders the sequence screen for {@code sequence} and processes input until it asks for an action.
     * {@code A}, {@code S}, and {@code X} accept, skip, and exit, {@code U} undoes the most recent
     * change, {@code E} opens the text of the sequence for editing, and typing a token number opens the
     * tag screen for that token. {@code F} and {@code FA} toggle the feature sections when the sequence
     * carries features. The toggles, a cancelled edit, and unrecognized input redraw the screen without
     * returning.
     *
     * <p>
     * A sequence with a {@link AnnotatorSequence#rejectedEdit() rejected edit} opens the editor first,
     * with the rejected text and the reason. Cancelling it shows the sequence screen.
     *
     * @param sequence the sequence to present
     * @param progress the position of the sequence in the input and the counts of the session
     * @return the action, which is {@link TaggingAction#exit() exit} when the input stream closes
     */
    @Override
    public TaggingAction<T> present(AnnotatorSequence<T> sequence, SessionProgress progress) {
        Objects.requireNonNull(sequence, "sequence must not be null");
        Objects.requireNonNull(progress, "progress must not be null");

        List<T> initialTags = sequence.tokens().stream().map(AnnotatorToken::initialTag).toList();
        Double originalTotal = sequence.probabilityOf(initialTags);
        Double currentTotal = sequence.currentTags().equals(initialTags) ? originalTotal
                : sequence.probabilityOf(sequence.currentTags());
        RejectedEdit rejectedEdit = sequence.rejectedEdit().orElse(null);
        if (rejectedEdit != null) {
            TaggingAction<T> action = editSurface(sequence, progress, rejectedEdit.text(), rejectedEdit.reason());
            if (action != null) {
                return action;
            }
        }
        while (true) {
            TaggingViewModel viewModel = sequenceViewModel(
                    sequence,
                    progress,
                    featureViewState.effectiveFeatureView(sequence.featureAvailability()),
                    tagProvider,
                    featureFormat,
                    threshold,
                    currentTotal,
                    originalTotal
            );
            screen.render(sequenceScreenRenderer, viewModel);

            String input = screen.readLine();
            if (input == null) {
                return exit();
            }

            TaggingCommand command = inputParser.parse(input, sequence.tokens().size());
            TaggingAction<T> action = switch (command.kind()) {
                case ACCEPT -> accept();
                case EDIT_TEXT -> editSurface(sequence, progress, sequence.surface(), null);
                case EDIT_TOKEN -> editToken(sequence, progress, command.position());
                case EXIT -> exit();
                // Unrecognized or empty input: the loop redraws the sequence screen.
                case NOOP -> null;
                case SKIP -> skip();
                case TOGGLE_ALL_FEATURES -> {
                    featureViewState.toggleAllFeatures(sequence.featureAvailability());
                    yield null;
                }
                case TOGGLE_KEY_FEATURES -> {
                    featureViewState.toggleKeyFeatures(sequence.featureAvailability());
                    yield null;
                }
                case UNDO -> undo();
            };
            if (action != null) {
                return action;
            }
        }
    }
}
