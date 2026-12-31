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

import org.jspecify.annotations.Nullable;

/**
 * An immutable, terminal-free description of the screen that edits the text of a sequence: the
 * header line, the surface line, the heading, an optional notice about an edit that was not
 * applied, and the key line. The editor itself is drawn by the line reader, below these.
 *
 * @param headerLine the sequence header shown above the screen
 * @param surfaceLine the sequence's text from before the edit, shown below the header
 * @param headingLine the line naming the screen
 * @param noticeLine the line saying why the last edit was not applied, or {@code null} when there
 *        is none
 * @param keyLine the keys the screen accepts
 */
record TextScreenViewModel(
        String headerLine,
        String surfaceLine,
        String headingLine,
        @Nullable String noticeLine,
        String keyLine
) {}
