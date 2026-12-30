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

/**
 * Hears what happens during an {@link AnnotationSession} run, so that the caller decides what to
 * print.
 */
@FunctionalInterface
@NullMarked
interface SessionListener {
    /**
     * Reports that a sequence could not be processed. The session goes on to the next one.
     *
     * @param sequenceNumber the 1-based number of the sequence among all entries of the input
     * @param reason why it failed, on one line
     */
    void sequenceFailed(int sequenceNumber, String reason);
}
