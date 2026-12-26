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
package org.coordinatekit.crf.core.util;

import org.coordinatekit.crf.core.CrfInputException;
import org.jspecify.annotations.NullMarked;

import java.io.Serial;

/**
 * Thrown when a file does not deserialize into the expected object, such as a file that is not a
 * serialized object, or one that holds an object of another type.
 */
@NullMarked
public final class DeserializationException extends RuntimeException implements CrfInputException {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a message describing why the file was rejected.
     *
     * @param message the detail message
     */
    public DeserializationException(String message) {
        super(message);
    }

    /**
     * Constructs the exception with a message describing why the file was rejected and the failure that
     * caused it.
     *
     * @param message the detail message
     * @param cause the deserialization failure
     */
    public DeserializationException(String message, Throwable cause) {
        super(message, cause);
    }
}
