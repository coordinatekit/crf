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
package org.coordinatekit.crf.core.feature;

import org.coordinatekit.crf.core.CrfConfigurationException;
import org.jspecify.annotations.NullMarked;

import java.io.Serial;

/**
 * Thrown when a lookup dictionary cannot be read as a set of values: the document declares an
 * unsupported encoding, is not well-formed XML, or carries a {@code DOCTYPE}, or the XPath
 * expression that selects the values is invalid or does not select nodes.
 */
@NullMarked
public final class InvalidDictionaryException extends RuntimeException implements CrfConfigurationException {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a message describing what is wrong with the dictionary and the
     * failure that caused it.
     *
     * @param message the detail message
     * @param cause the encoding, XML, or XPath failure
     */
    public InvalidDictionaryException(String message, Throwable cause) {
        super(message, cause);
    }
}
