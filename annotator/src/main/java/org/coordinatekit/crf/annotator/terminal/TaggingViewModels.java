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
import org.coordinatekit.crf.annotator.FeatureAvailability;
import org.coordinatekit.crf.annotator.SessionProgress;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.feature.FeatureFormat;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static org.coordinatekit.crf.annotator.terminal.TerminalDisplay.FEATURE_SEPARATOR;
import static org.coordinatekit.crf.annotator.terminal.TerminalDisplay.NULL_VALUE_PLACEHOLDER;

/**
 * Builds the terminal-free {@link TaggingViewModel}, {@link TagScreenViewModel}, and
 * {@link TextScreenViewModel} screen descriptions from a sequence and the display settings. Every
 * method here is pure: the derivations that turn tags, confidences, and features into displayed
 * text live here, away from the terminal, so they can be asserted on directly.
 */
final class TaggingViewModels {
    private static final String ACTION_KEY_LINE = "A accept   # change tag   E edit text   S skip   U undo   X exit";
    private static final String KEY_SEPARATOR = "   ";
    private static final String TEXT_KEY_LINE = "Enter apply   Ctrl-C cancel";

    private TaggingViewModels() {}

    /**
     * Returns the features shown for {@code token} under {@code effectiveView}. The
     * {@link FeatureView#KEY} view shows only the token's key features; any other view shows the union
     * of its key and verbose features.
     *
     * @param token the token whose features are shown
     * @param effectiveView the active feature view
     * @param <T> the tag type
     * @return the features to display
     */
    private static <T extends Comparable<T>> Set<Feature> displayedFeatures(
            AnnotatorToken<T> token,
            FeatureView effectiveView
    ) {
        if (effectiveView == FeatureView.KEY) {
            return token.features();
        }
        Set<Feature> union = new HashSet<>(token.features());
        union.addAll(token.verboseFeatures());
        return union;
    }

    /**
     * Formats a confidence {@code value} to four decimal places, or returns the
     * {@value TerminalDisplay#NULL_VALUE_PLACEHOLDER} placeholder when it is null.
     *
     * @param value the confidence value, or null when none is available
     * @return the formatted confidence
     */
    private static String formatConfidence(@Nullable Double value) {
        if (value == null) {
            return NULL_VALUE_PLACEHOLDER;
        }
        return String.format(Locale.US, "%.4f", value);
    }

    /**
     * Formats {@code value} as a grouped decimal count.
     *
     * @param value the value to format
     * @return the grouped count
     */
    private static String formatCount(int value) {
        return String.format(Locale.US, "%,d", value);
    }

    /**
     * Formats {@code features} as a sorted, comma-separated string, or returns the
     * {@value TerminalDisplay#NULL_VALUE_PLACEHOLDER} placeholder when the set is empty. Each feature
     * is rendered through {@code featureFormat} first, then the rendered strings are sorted — sorting
     * the rendered text rather than the features preserves the historical lexicographic display order,
     * which {@link Feature#compareTo(Feature)} would not (it orders by offset first). A feature can
     * contain its token, so the result passes through {@link #replaceControlCharacters(String)}.
     *
     * @param features the features to format
     * @param featureFormat the format rendering each feature to its displayed string
     * @return the formatted feature list
     */
    private static String formatFeatures(Set<Feature> features, FeatureFormat featureFormat) {
        if (features.isEmpty()) {
            return NULL_VALUE_PLACEHOLDER;
        }
        return replaceControlCharacters(
                features.stream().map(featureFormat::render).sorted().collect(Collectors.joining(FEATURE_SEPARATOR))
        );
    }

    /**
     * Formats {@code current}, appending {@code (was <original>)} when {@code showOriginal} is set.
     * Used for both per-token confidence and the total likelihood so a changed value shows alongside
     * the value for the initial tags. Both values are formatted with {@link #formatConfidence(Double)},
     * so either renders the {@value TerminalDisplay#NULL_VALUE_PLACEHOLDER} placeholder when null.
     *
     * @param current the current value, or null when none is available
     * @param original the original value to show in parentheses, or null when none is available
     * @param showOriginal whether to append the original value
     * @return the formatted text
     */
    private static String formatWithOriginal(
            @Nullable Double current,
            @Nullable Double original,
            boolean showOriginal
    ) {
        String text = formatConfidence(current);
        return showOriginal ? text + " (was " + formatConfidence(original) + ")" : text;
    }

    /**
     * Builds the key lines shown at the bottom of the sequence screen. The first line lists the
     * actions, which are always offered. The second lists the feature keys that work on the sequence,
     * and is left out when the sequence carries no features. {@code F} is listed when key features are
     * available, and it hides them in the {@link FeatureView#KEY} view. {@code FA} is listed when
     * verbose features are available, and it hides the features in the {@link FeatureView#ALL} view.
     *
     * @param availability which feature sources the sequence carries
     * @param effectiveView the feature view in effect for the sequence
     * @return the key lines, in display order
     */
    private static List<String> keyLines(FeatureAvailability availability, FeatureView effectiveView) {
        List<String> featureKeys = new ArrayList<>(2);
        if (availability.keyAvailable()) {
            featureKeys.add(effectiveView == FeatureView.KEY ? "F hide features" : "F show key features");
        }
        if (availability.verboseAvailable()) {
            featureKeys.add(effectiveView == FeatureView.ALL ? "FA hide features" : "FA show all features");
        }
        return featureKeys.isEmpty() ? List.of(ACTION_KEY_LINE)
                : List.of(ACTION_KEY_LINE, String.join(KEY_SEPARATOR, featureKeys));
    }

    /**
     * Returns {@code text} with each line break, tab, or other control character shown as one space.
     * The pair {@code \r\n} is one line break.
     *
     * @param text the text to display
     * @return the text, safe to print on one line
     */
    private static String replaceControlCharacters(String text) {
        return text.replaceAll("\\R|\\p{Cc}", " ");
    }

    /**
     * Builds the header line shown above every screen: the sequence's position in the input, followed
     * by the counts of the session.
     *
     * @param progress the position and the counts to show
     * @return the header line
     */
    private static String sequenceHeaderLine(SessionProgress progress) {
        return "Sequence " + formatCount(progress.sequenceNumber()) + " of " + formatCount(progress.totalSequences())
                + " (" + formatCount(progress.accepted()) + " accepted, " + formatCount(progress.skipped())
                + " skipped, " + formatCount(progress.left()) + " left)";
    }

    /**
     * Builds the sequence-screen description: the header, the surface line, one row per token, an
     * optional feature section when {@code effectiveView} is not {@link FeatureView#NONE}, an optional
     * total-likelihood line, and the key lines.
     *
     * <p>
     * Each token's confidence reflects its {@link AnnotatorSequence#currentTags() current tag}, looked
     * up from the token's {@link AnnotatorToken#alternativeTagScores() alternative-tag scores} rather
     * than its initial tag. Once a token's current tag diverges from its
     * {@link AnnotatorToken#initialTag() initial tag}, the cell also shows the original value as
     * {@code current (was original)}, and the low-confidence highlight follows the current value.
     *
     * <p>
     * A row is low-confidence when its value is below {@code threshold}. On a token that has model
     * scores, a current tag without one counts as {@code 0.0} for the highlight, and its confidence
     * still shows as absent. A token without model scores is never highlighted.
     *
     * <p>
     * The total-likelihood line is {@code null} (omitted) when {@code currentTotal} is {@code null},
     * the no-model case. Otherwise it shows the current total, appending {@code (was originalTotal)}
     * when the current tags differ from the initial tags.
     *
     * @param sequence the sequence to present
     * @param progress the position of the sequence in the input and the counts of the session
     * @param effectiveView the feature view in effect for the sequence
     * @param tagProvider the tag provider used to render tags
     * @param featureFormat the format rendering each feature to its displayed string
     * @param threshold the confidence threshold below which a row is flagged low-confidence
     * @param currentTotal the total likelihood of the current tags, or {@code null} when no scorer is
     *        available (no model)
     * @param originalTotal the total likelihood of the sequence's initial tags, or {@code null} when no
     *        scorer is available (no model)
     * @param <T> the tag type
     * @return the sequence view model
     */
    static <T extends Comparable<T>> TaggingViewModel sequenceViewModel(
            AnnotatorSequence<T> sequence,
            SessionProgress progress,
            FeatureView effectiveView,
            TagProvider<T> tagProvider,
            FeatureFormat featureFormat,
            double threshold,
            @Nullable Double currentTotal,
            @Nullable Double originalTotal
    ) {
        List<AnnotatorToken<T>> tokens = sequence.tokens();
        List<TaggingViewModel.TokenRow> tokenRows = new ArrayList<>(tokens.size());
        boolean tagsChanged = false;
        for (int index = 0; index < tokens.size(); index++) {
            AnnotatorToken<T> token = tokens.get(index);
            T currentTag = sequence.currentTags().get(index);
            boolean changed = !currentTag.equals(token.initialTag());
            tagsChanged |= changed;
            Double current = token.alternativeTagScores().get(currentTag);
            boolean scored = token.alternativeTagScores().values().stream().anyMatch(Objects::nonNull);
            boolean lowConfidence = scored && (current == null ? 0.0 : current) < threshold;
            tokenRows.add(
                    new TaggingViewModel.TokenRow(
                            String.valueOf(index + 1),
                            replaceControlCharacters(token.token()),
                            tagToString(tagProvider, currentTag),
                            formatWithOriginal(current, token.initialConfidence(), changed),
                            lowConfidence,
                            suggestion(token, tagProvider)
                    )
            );
        }

        List<TaggingViewModel.FeatureRow> featureRows = null;
        if (effectiveView != FeatureView.NONE) {
            featureRows = new ArrayList<>(tokens.size());
            for (int index = 0; index < tokens.size(); index++) {
                AnnotatorToken<T> token = tokens.get(index);
                featureRows.add(
                        new TaggingViewModel.FeatureRow(
                                String.valueOf(index + 1),
                                replaceControlCharacters(token.token()),
                                formatFeatures(displayedFeatures(token, effectiveView), featureFormat)
                        )
                );
            }
        }

        String totalLikelihoodText = currentTotal == null ? null
                : formatWithOriginal(currentTotal, originalTotal, tagsChanged);

        return new TaggingViewModel(
                sequenceHeaderLine(progress),
                surfaceLine(sequence),
                tokenRows,
                featureRows,
                totalLikelihoodText,
                keyLines(sequence.featureAvailability(), effectiveView)
        );
    }

    /**
     * Returns the model's suggestion for {@code token}, such as {@code Street (0.9417)}, or
     * {@code null} when it has none.
     *
     * <p>
     * A token has a suggestion when its top-scoring tag scores strictly higher than the
     * {@link AnnotatorToken#initialConfidence() initial confidence}. An initial tag that the model gave
     * no score counts as {@code 0.0}, and a token without model scores has no suggestion. The
     * comparison is against the initial tag and not the current one, so a change of tag neither adds,
     * removes, nor changes a suggestion. An edit to the text brings new scores, so it can do all three.
     *
     * @param token the token to compare
     * @param tagProvider the tag provider used to render the suggested tag
     * @param <T> the tag type
     * @return the suggestion, or {@code null} when no tag outscores the initial tag
     */
    private static <T extends Comparable<T>> @Nullable String suggestion(
            AnnotatorToken<T> token,
            TagProvider<T> tagProvider
    ) {
        Iterator<Map.Entry<T, @Nullable Double>> scores = token.alternativeTagScores().entrySet().iterator();
        if (!scores.hasNext()) {
            return null;
        }
        Map.Entry<T, @Nullable Double> top = scores.next();
        Double topScore = top.getValue();
        Double initialConfidence = token.initialConfidence();
        if (topScore == null || topScore <= (initialConfidence == null ? 0.0 : initialConfidence)) {
            return null;
        }
        return tagToString(tagProvider, top.getKey()) + " (" + formatConfidence(topScore) + ")";
    }

    /**
     * Returns the line shown below the header: the sequence's {@link AnnotatorSequence#surface()
     * surface}, passed through {@link #replaceControlCharacters(String)}.
     *
     * @param sequence the sequence to describe
     * @param <T> the tag type
     * @return the surface line
     */
    private static <T extends Comparable<T>> String surfaceLine(AnnotatorSequence<T> sequence) {
        return replaceControlCharacters(sequence.surface());
    }

    /**
     * Returns the key line of the tag screen. {@code Enter} is listed only while the list is filtered.
     *
     * @param filtered whether the screen leaves tags out
     * @return the key line
     */
    private static String tagKeyLine(boolean filtered) {
        List<String> keys = new ArrayList<>(List.of("# select tag", "text find tag"));
        if (filtered) {
            keys.add("Enter show all");
        }
        keys.add("Ctrl-C cancel");
        return String.join(KEY_SEPARATOR, keys);
    }

    /**
     * Builds the tag screen for the token at {@code position}: the terminal-free view model paired with
     * the listed tags, keyed by the number on their row. Tags are numbered by their place in the full
     * list in canonical order. A search with matches leaves the other rows out, and the rows that
     * remain keep their numbers. A search without matches lists every tag.
     *
     * @param sequence the sequence being annotated
     * @param progress the position of the sequence in the input and the counts of the session
     * @param position the zero-based index of the token whose tag is being chosen
     * @param tagProvider the tag provider used to render tags
     * @param search the search to show, or {@code null} to list every tag without a notice
     * @param <T> the tag type
     * @return the tag screen
     */
    static <T extends Comparable<T>> TagScreen<T> tagScreen(
            AnnotatorSequence<T> sequence,
            SessionProgress progress,
            int position,
            TagProvider<T> tagProvider,
            @Nullable TagSearch<T> search
    ) {
        AnnotatorToken<T> token = sequence.tokens().get(position);
        String tokenLine = "Token " + formatCount(position + 1) + " of " + formatCount(sequence.tokens().size()) + ": "
                + replaceControlCharacters(token.token());
        List<T> matches = search == null ? List.of() : search.matches();
        boolean filtered = !matches.isEmpty();
        String noticeLine = null;
        if (search != null) {
            noticeLine = (filtered ? "Tags matching \"" : "No tags match \"") + search.text() + "\"";
        }
        List<TagScreenViewModel.TagRow> tagRows = new ArrayList<>(token.alternativeTagScores().size());
        Map<Integer, T> tagsByNumber = new HashMap<>();
        int number = 1;
        for (Map.Entry<T, @Nullable Double> entry : token.alternativeTagScores().entrySet()) {
            if (!filtered || matches.contains(entry.getKey())) {
                tagRows.add(
                        new TagScreenViewModel.TagRow(
                                String.valueOf(number),
                                tagToString(tagProvider, entry.getKey()),
                                formatConfidence(entry.getValue())
                        )
                );
                tagsByNumber.put(number, entry.getKey());
            }
            number++;
        }
        TagScreenViewModel viewModel = new TagScreenViewModel(
                sequenceHeaderLine(progress),
                surfaceLine(sequence),
                tokenLine,
                "Current tag: " + tagToString(tagProvider, sequence.currentTags().get(position)),
                noticeLine,
                tagRows,
                tagKeyLine(filtered)
        );
        return new TagScreen<>(viewModel, tagsByNumber);
    }

    /**
     * Renders {@code tag} for display, using the tag provider's encoding when available and falling
     * back to {@link String#valueOf(Object)} otherwise.
     *
     * @param tagProvider the tag provider
     * @param tag the tag to render
     * @param <T> the tag type
     * @return the display string for the tag
     */
    static <T extends Comparable<T>> String tagToString(TagProvider<T> tagProvider, T tag) {
        String encoded = tagProvider.encode(tag);
        return encoded != null ? encoded : String.valueOf(tag);
    }

    /**
     * Builds the screen that edits the text of {@code sequence}. The reason passes through
     * {@link #replaceControlCharacters(String)}.
     *
     * @param sequence the sequence whose text is edited
     * @param progress the position of the sequence in the input and the counts of the session
     * @param reason why the last edit was not applied, or {@code null} to show no notice
     * @param <T> the tag type
     * @return the text screen view model
     */
    static <T extends Comparable<T>> TextScreenViewModel textScreenViewModel(
            AnnotatorSequence<T> sequence,
            SessionProgress progress,
            @Nullable String reason
    ) {
        return new TextScreenViewModel(
                sequenceHeaderLine(progress),
                surfaceLine(sequence),
                "Edit the text",
                reason == null ? null : "Not applied: " + replaceControlCharacters(reason),
                TEXT_KEY_LINE
        );
    }
}
