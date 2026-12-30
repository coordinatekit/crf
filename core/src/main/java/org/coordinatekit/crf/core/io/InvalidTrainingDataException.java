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
package org.coordinatekit.crf.core.io;

import org.coordinatekit.crf.core.CrfInputException;
import org.jspecify.annotations.NullMarked;

import java.io.Serial;

/**
 * Thrown when training data cannot be used: a document is not well-formed XML, carries a
 * {@code DOCTYPE} declaration, does not match its schema, or cannot be appended to, or text is not
 * in its declared encoding. Writing a sequence with an empty token or a character that XML 1.0 does
 * not allow throws it too.
 *
 * <p>
 * An I/O failure while reading the data is not one of these cases, and surfaces as an
 * {@link java.io.UncheckedIOException} or an {@link java.io.IOException}.
 */
@NullMarked
public final class InvalidTrainingDataException extends RuntimeException implements CrfInputException {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a message describing what is wrong with the training data.
     *
     * @param message the detail message
     */
    public InvalidTrainingDataException(String message) {
        super(message);
    }

    /**
     * Constructs the exception with a message describing what is wrong with the training data and the
     * failure that caused it.
     *
     * @param message the detail message
     * @param cause the failure that made the data unusable
     */
    public InvalidTrainingDataException(String message, Throwable cause) {
        super(message, cause);
    }
}
