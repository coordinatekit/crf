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

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.ONE_SEQUENCE_PROGRESS;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.tokenization;
import static org.coordinatekit.crf.annotator.TaggingAction.accept;
import static org.coordinatekit.crf.annotator.TaggingAction.changeTag;
import static org.coordinatekit.crf.annotator.TaggingAction.exit;
import static org.coordinatekit.crf.annotator.TaggingAction.skip;
import static org.coordinatekit.crf.annotator.TaggingAction.undo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SequencePresenterTest {
    /** Returns its actions in order and records the current tags and progress of each presentation. */
    private static final class ActionsTaggingInterface implements TaggingInterface<String> {
        private final Deque<TaggingAction<String>> actions;
        final List<SessionProgress> presentedProgress = new ArrayList<>();
        final List<List<String>> presentedTags = new ArrayList<>();

        ActionsTaggingInterface(List<TaggingAction<String>> actions) {
            this.actions = new ArrayDeque<>(actions);
        }

        @Override
        public TaggingAction<String> present(AnnotatorSequence<String> sequence, SessionProgress progress) {
            presentedProgress.add(progress);
            presentedTags.add(sequence.currentTags());
            return actions.removeFirst();
        }
    }

    private static final List<String> STARTING_TAGS = List.of("NN", "NN");

    private static SequencePresenter.Decision<String> accepted(List<String> tags) {
        return new SequencePresenter.Decision<>(SequencePresenter.Outcome.ACCEPT, tags);
    }

    record PresentParameters(
            String name,
            List<TaggingAction<String>> actions,
            SequencePresenter.Decision<String> expectedDecision,
            List<List<String>> expectedPresentedTags
    ) {}

    static Stream<PresentParameters> present() {
        return Stream.of(
                new PresentParameters(
                        "accept_without_changes",
                        List.of(accept()),
                        accepted(STARTING_TAGS),
                        List.of(STARTING_TAGS)
                ),
                new PresentParameters(
                        "accept_with_changes",
                        List.of(changeTag(0, "DT"), changeTag(1, "VB"), accept()),
                        accepted(List.of("DT", "VB")),
                        List.of(STARTING_TAGS, List.of("DT", "NN"), List.of("DT", "VB"))
                ),
                new PresentParameters(
                        "skip_after_change",
                        List.of(changeTag(0, "DT"), skip()),
                        new SequencePresenter.Decision<>(SequencePresenter.Outcome.SKIP, List.<String>of()),
                        List.of(STARTING_TAGS, List.of("DT", "NN"))
                ),
                new PresentParameters(
                        "exit_after_change",
                        List.of(changeTag(0, "DT"), exit()),
                        new SequencePresenter.Decision<>(SequencePresenter.Outcome.EXIT, List.<String>of()),
                        List.of(STARTING_TAGS, List.of("DT", "NN"))
                ),
                new PresentParameters(
                        "undo_reverts_most_recent_first",
                        List.of(changeTag(0, "DT"), changeTag(0, "VB"), undo(), undo(), accept()),
                        accepted(STARTING_TAGS),
                        List.of(
                                STARTING_TAGS,
                                List.of("DT", "NN"),
                                List.of("VB", "NN"),
                                List.of("DT", "NN"),
                                STARTING_TAGS
                        )
                ),
                new PresentParameters(
                        "undo_with_nothing_to_undo",
                        List.of(undo(), accept()),
                        accepted(STARTING_TAGS),
                        List.of(STARTING_TAGS, STARTING_TAGS)
                ),
                new PresentParameters(
                        "choosing_current_tag_adds_nothing_to_undo",
                        List.of(changeTag(0, "DT"), changeTag(0, "DT"), undo(), accept()),
                        accepted(STARTING_TAGS),
                        List.of(STARTING_TAGS, List.of("DT", "NN"), List.of("DT", "NN"), STARTING_TAGS)
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void present(PresentParameters parameters) {
        // ARRANGE //
        ActionsTaggingInterface taggingInterface = new ActionsTaggingInterface(parameters.actions());
        SequencePresenter<String> presenter = new SequencePresenter<>(
                taggingInterface,
                sequence(),
                ONE_SEQUENCE_PROGRESS,
                TAG_PROVIDER.tags()
        );

        // ACT //
        SequencePresenter.Decision<String> decision = presenter.present();

        // ASSERT //
        assertEquals(parameters.expectedDecision(), decision);
        assertEquals(parameters.expectedPresentedTags(), taggingInterface.presentedTags);
        assertEquals(
                Collections.nCopies(parameters.expectedPresentedTags().size(), ONE_SEQUENCE_PROGRESS),
                taggingInterface.presentedProgress
        );
    }

    record PresentExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    static Stream<PresentExceptionParameters> present__exception() {
        return Stream.of(
                new PresentExceptionParameters(
                        "position_past_last_token",
                        () -> new SequencePresenter<>(
                                new ActionsTaggingInterface(List.of(changeTag(2, "DT"))),
                                sequence(),
                                ONE_SEQUENCE_PROGRESS,
                                TAG_PROVIDER.tags()
                        ).present(),
                        IllegalArgumentException.class,
                        "the tagging interface returned a change tag action for a position past the last token, "
                                + "position: 2, tag: DT, tokens: 2"
                ),
                new PresentExceptionParameters(
                        "tag_not_defined",
                        () -> new SequencePresenter<>(
                                new ActionsTaggingInterface(List.of(changeTag(0, "JJ"))),
                                sequence(),
                                ONE_SEQUENCE_PROGRESS,
                                TAG_PROVIDER.tags()
                        ).present(),
                        IllegalArgumentException.class,
                        "the tagging interface returned a change tag action with a tag the tag provider does not "
                                + "define, position: 0, tag: JJ"
                ),
                new PresentExceptionParameters(
                        "tag_among_token_choices_but_not_defined",
                        () -> new SequencePresenter<>(
                                new ActionsTaggingInterface(List.of(changeTag(0, "DT"))),
                                sequence(),
                                ONE_SEQUENCE_PROGRESS,
                                Set.of("NN")
                        ).present(),
                        IllegalArgumentException.class,
                        "the tagging interface returned a change tag action with a tag the tag provider does not "
                                + "define, position: 0, tag: DT"
                ),
                new PresentExceptionParameters(
                        "null_action",
                        () -> new SequencePresenter<>(
                                returning(null),
                                sequence(),
                                ONE_SEQUENCE_PROGRESS,
                                TAG_PROVIDER.tags()
                        ).present(),
                        NullPointerException.class,
                        "the tagging interface returned no action"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void present__exception(PresentExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    @Test
    void present__passesThroughInterfaceException() {
        // ARRANGE //
        AnnotatorTestSupport.ComponentInputException failure = new AnnotatorTestSupport.ComponentInputException(
                "no input"
        );
        SequencePresenter<String> presenter = new SequencePresenter<>((sequence, progress) -> {
            throw failure;
        }, sequence(), ONE_SEQUENCE_PROGRESS, TAG_PROVIDER.tags());

        // ACT //
        Exception exception = assertThrows(AnnotatorTestSupport.ComponentInputException.class, presenter::present);

        // ASSERT //
        assertSame(failure, exception);
    }

    @SuppressWarnings({"DataFlowIssue", "NullAway"})
    private static TaggingInterface<String> returning(@Nullable TaggingAction<String> action) {
        return (sequence, progress) -> action;
    }

    private static AnnotatorSequence<String> sequence() {
        return AnnotatorSequence.builder(tokenization(List.of("the", "fox")), TAG_PROVIDER).build();
    }
}
