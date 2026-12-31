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

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * An edit to the text of a sequence that could not be prepared.
 *
 * <p>
 * The {@link AnnotatorSequence#rejectedEdit() sequence} that carries one still has the text,
 * tokens, and tags from before the edit. A {@link TaggingInterface} reopens its editor with the
 * {@link #text() text} and shows the {@link #reason() reason}.
 */
@NullMarked
public final class RejectedEdit {
    private final String reason;
    private final String text;

    RejectedEdit(String text, String reason) {
        this.reason = Objects.requireNonNull(reason, "reason must not be null");
        this.text = Objects.requireNonNull(text, "text must not be null");
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof RejectedEdit rejectedEdit && reason.equals(rejectedEdit.reason)
                && text.equals(rejectedEdit.text);
    }

    @Override
    public int hashCode() {
        return Objects.hash(reason, text);
    }

    /**
     * Returns why the text could not be prepared.
     *
     * @return the reason, on one line
     */
    public String reason() {
        return reason;
    }

    /**
     * Returns the text that was not applied.
     *
     * @return the text as the user typed it
     */
    public String text() {
        return text;
    }

    @Override
    public String toString() {
        return "RejectedEdit[reason=" + reason + ", text=" + text + "]";
    }
}
