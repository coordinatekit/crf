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

import org.coordinatekit.crf.core.CrfInputException;
import org.jspecify.annotations.NullMarked;

import java.io.Serial;
import java.nio.file.Path;

/**
 * Thrown when a {@link TrainingDataReviewer#review(Path, Path, int) review} finds stored sequences
 * that cannot be scored, because the tagger rejects their surface or does not reproduce their
 * tokens.
 *
 * <p>
 * The model scores one tag per token of its own tokenization, so mismatched tokens have no scores.
 * Retokenizing the file with {@link RetokenizeReviewer} repairs a mismatch. It cannot help when
 * excluded text, such as the spacing between tokens, was never stored, because the original surface
 * cannot be recovered from the file. Nor does it repair a rejected sequence. When any sequence is
 * rejected, the cause is the tagger's exception for the first one.
 */
@NullMarked
public final class UnreviewableTrainingDataException extends RuntimeException implements CrfInputException {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a message describing the unreviewable sequences.
     *
     * @param message the detail message
     */
    public UnreviewableTrainingDataException(String message) {
        super(message);
    }

    /**
     * Constructs the exception with a message describing the unreviewable sequences and the tagger's
     * rejection of one of them.
     *
     * @param message the detail message
     * @param cause the tagger's exception for the first rejected sequence
     */
    public UnreviewableTrainingDataException(String message, Throwable cause) {
        super(message, cause);
    }
}
