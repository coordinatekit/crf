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

/**
 * Thrown when the input file of an annotation run cannot be decoded as UTF-8 text.
 */
@NullMarked
public final class InvalidInputFileException extends RuntimeException implements CrfInputException {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a message naming the input file and the failure that caused it.
     *
     * @param message the detail message
     * @param cause the decoding failure
     */
    public InvalidInputFileException(String message, Throwable cause) {
        super(message, cause);
    }
}
