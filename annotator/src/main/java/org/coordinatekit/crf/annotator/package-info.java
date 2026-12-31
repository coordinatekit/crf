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
 * Interactive annotation: the public tagging contract and the session that drives it.
 *
 * <p>
 * The contract is {@link org.coordinatekit.crf.annotator.TaggingInterface}, which shows one state
 * of an {@link org.coordinatekit.crf.annotator.AnnotatorSequence} with the
 * {@link org.coordinatekit.crf.annotator.SessionProgress progress} of the session, and returns one
 * {@link org.coordinatekit.crf.annotator.TaggingAction}. The session applies each action and keeps
 * the text, the tags, and the undo history, so an implementation holds none of them.
 *
 * <p>
 * The {@link org.coordinatekit.crf.annotator.AnnotationSession} ties the I/O surface from
 * {@code core} (tokenization, the training data format interfaces) to that contract. It presents
 * the entries of an input file that a rule selects, and continues an unfinished output. It is run
 * through {@link org.coordinatekit.crf.annotator.AnnotationSessionRunner}, with an
 * {@link org.coordinatekit.crf.annotator.AnnotationSessionConfiguration} that names the files and
 * their formats.
 *
 * <p>
 * The rule decides what a session is for. With
 * {@link org.coordinatekit.crf.annotator.EntryFilters#all EntryFilters.all} and an
 * {@link org.coordinatekit.crf.annotator.UntaggedPlainTextReader}, a session tags raw text. With
 * the {@link org.coordinatekit.crf.annotator.EntryFilters#misaligned EntryFilters.misaligned} rule,
 * it brings stored sequences in line with a tokenizer. With the
 * {@link org.coordinatekit.crf.annotator.EntryFilters#doubtful EntryFilters.doubtful} rule, it
 * corrects stored tags that a model finds unlikely. The default presentation implementation is
 * {@link org.coordinatekit.crf.annotator.terminal.TerminalTaggingInterface}, which renders to a
 * JLine terminal and lives in the {@code terminal} subpackage.
 */
@NullMarked
package org.coordinatekit.crf.annotator;

import org.jspecify.annotations.NullMarked;
