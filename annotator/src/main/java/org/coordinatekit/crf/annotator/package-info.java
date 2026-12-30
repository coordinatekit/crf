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
/**
 * Interactive annotation: the public tagging contract and the orchestrators that drive it.
 *
 * <p>
 * The contract is {@link org.coordinatekit.crf.annotator.TaggingInterface}, which shows one state
 * of an {@link org.coordinatekit.crf.annotator.AnnotatorSequence} and returns one
 * {@link org.coordinatekit.crf.annotator.TaggingAction}. The orchestrators apply each action and
 * keep the tags and the undo history, so an implementation holds neither.
 *
 * <p>
 * Four orchestrators tie the I/O surface from {@code core} (tokenization, the training data format
 * interfaces) to the {@link org.coordinatekit.crf.annotator.TaggingInterface} presentation
 * contract. The {@link org.coordinatekit.crf.annotator.Annotator} reads plain text line by line and
 * persists each accepted sequence to the output file. Two others rewrite training data into a new
 * file: {@link org.coordinatekit.crf.annotator.RetokenizeReviewer} brings stored sequences in line
 * with a tokenizer, and {@link org.coordinatekit.crf.annotator.TrainingDataReviewer} corrects
 * labels that a model disagrees with. The {@link org.coordinatekit.crf.annotator.AnnotationSession}
 * presents the entries of an input file that a rule selects, and continues an unfinished output. It
 * is run through {@link org.coordinatekit.crf.annotator.AnnotationSessionRunner}, with an
 * {@link org.coordinatekit.crf.annotator.AnnotationSessionConfiguration} that names the files and
 * their formats. The default presentation implementation is
 * {@link org.coordinatekit.crf.annotator.terminal.TerminalTaggingInterface}, which renders to a
 * JLine terminal and lives in the {@code terminal} subpackage.
 */
@NullMarked
package org.coordinatekit.crf.annotator;

import org.jspecify.annotations.NullMarked;
