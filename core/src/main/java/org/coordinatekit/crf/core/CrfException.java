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

import org.jspecify.annotations.NullMarked;

/**
 * Marks an exception for an expected failure, one that a caller can report to a user without a
 * stack trace.
 *
 * <p>
 * An exception implements one of the two refinements, {@link CrfInputException} or
 * {@link CrfConfigurationException}, and never this interface alone. Java cannot catch an
 * interface, so a catch site catches {@code RuntimeException}, tests for this marker, and rethrows
 * anything else. I/O failures and defects carry no marker.
 */
@NullMarked
public interface CrfException {}
