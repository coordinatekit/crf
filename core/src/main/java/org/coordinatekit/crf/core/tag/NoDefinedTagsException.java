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
package org.coordinatekit.crf.core.tag;

import org.coordinatekit.crf.core.CrfConfigurationException;
import org.jspecify.annotations.NullMarked;

import java.io.Serial;
import java.util.Set;
import java.util.TreeSet;

/**
 * Thrown when a model holds none of the tags that the
 * {@link org.coordinatekit.crf.core.TagProvider} defines, so no token can be given a score.
 */
@NullMarked
public final class NoDefinedTagsException extends RuntimeException implements CrfConfigurationException {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a message listing both sets of tags in sorted order.
     *
     * @param modelTagNames the encoded names of the tags the model holds
     * @param definedTagNames the encoded names of the tags the provider defines
     */
    public NoDefinedTagsException(Set<String> modelTagNames, Set<String> definedTagNames) {
        super(
                "The model holds none of the defined tags. (model: " + sorted(modelTagNames) + "; defined: "
                        + sorted(definedTagNames) + ")"
        );
    }

    private static String sorted(Set<String> tagNames) {
        return String.join(", ", new TreeSet<>(tagNames));
    }
}
