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
package org.coordinatekit.crf.core;

/**
 * Unchecked base class of the service discovery and feature configuration exceptions.
 *
 * <p>
 * Only the exceptions in {@code org.coordinatekit.crf.core.spi} and
 * {@code org.coordinatekit.crf.core.feature.configuration} extend this class. Failures to load
 * training data or a model do not, so catching this class misses them. A catch site that covers
 * every expected failure catches {@link RuntimeException}, tests for {@link CrfException}, and
 * rethrows anything else.
 */
public class UncheckedCrfException extends RuntimeException {
    /**
     * Constructs a new exception with no detail message.
     */
    public UncheckedCrfException() {
        super();
    }

    /**
     * Constructs a new exception with the specified detail message.
     *
     * @param message the detail message
     */
    public UncheckedCrfException(String message) {
        super(message);
    }

    /**
     * Constructs a new exception with the specified cause.
     *
     * @param cause the cause of this exception
     */
    public UncheckedCrfException(Throwable cause) {
        super(cause);
    }

    /**
     * Constructs a new exception with the specified detail message and cause.
     *
     * @param message the detail message
     * @param cause the cause of this exception
     */
    public UncheckedCrfException(String message, Throwable cause) {
        super(message, cause);
    }
}
