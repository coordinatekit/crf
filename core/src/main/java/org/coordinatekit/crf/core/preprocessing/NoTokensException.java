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
package org.coordinatekit.crf.core.preprocessing;

import org.coordinatekit.crf.core.CrfInputException;
import org.jspecify.annotations.NullMarked;

import java.io.Serial;

/**
 * Thrown when a {@link Tokenizer} finds no token in its input.
 *
 * <p>
 * A {@link Tokenization} needs at least one token, so it throws this for segments that are all
 * excluded text. A tokenizer that finds nothing to tokenize can also throw it itself.
 */
@NullMarked
public final class NoTokensException extends IllegalArgumentException implements CrfInputException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** Constructs the exception with its fixed message. */
    public NoTokensException() {
        super("The tokenizer found no tokens.");
    }
}
