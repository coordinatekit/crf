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
 * Thrown when the files given to an {@link AnnotationSession} cannot be used, such as an input file
 * that does not exist or an output file that holds more entries than the input file.
 */
@NullMarked
public final class SessionFileException extends RuntimeException implements CrfInputException {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a message naming the files and what is wrong with them.
     *
     * @param message the detail message
     */
    SessionFileException(String message) {
        super(message);
    }

    /**
     * Constructs the exception for a file that failed to be read.
     *
     * @param message the detail message
     * @param cause the failure of the read
     */
    SessionFileException(String message, Throwable cause) {
        super(message, cause);
    }
}
