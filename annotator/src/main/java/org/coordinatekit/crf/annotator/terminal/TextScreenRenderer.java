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
package org.coordinatekit.crf.annotator.terminal;

import org.jline.utils.AttributedStringBuilder;

/**
 * Lays out a {@link TextScreenViewModel} into a JLine {@link AttributedStringBuilder}: the header
 * and surface line, the heading with any notice, and the key line. A blank line separates each of
 * these parts.
 */
final class TextScreenRenderer {
    /**
     * Appends the text screen described by {@code viewModel} to {@code builder}.
     *
     * @param builder the builder to append to
     * @param viewModel the screen description to lay out
     */
    void appendTo(AttributedStringBuilder builder, TextScreenViewModel viewModel) {
        builder.append(viewModel.headerLine());
        builder.append(System.lineSeparator());
        builder.append(viewModel.surfaceLine());
        builder.append(System.lineSeparator());
        builder.append(System.lineSeparator());
        builder.append(viewModel.headingLine());
        builder.append(System.lineSeparator());
        String noticeLine = viewModel.noticeLine();
        if (noticeLine != null) {
            builder.append(noticeLine);
            builder.append(System.lineSeparator());
        }
        builder.append(System.lineSeparator());
        builder.append(viewModel.keyLine());
    }
}
