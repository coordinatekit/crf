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

import org.coordinatekit.crf.core.CrfConfigurationException;
import org.jspecify.annotations.NullMarked;

import java.io.Serial;

/**
 * Thrown when a {@link org.coordinatekit.crf.core.TagProvider} that has no tags is used to generate
 * a schema or to build an annotator component.
 */
@NullMarked
public final class EmptyTagSetException extends IllegalStateException implements CrfConfigurationException {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a message naming the tag provider.
     *
     * @param message the detail message
     */
    public EmptyTagSetException(String message) {
        super(message);
    }
}
