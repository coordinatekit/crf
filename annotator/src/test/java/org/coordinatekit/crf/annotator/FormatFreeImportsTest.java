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

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Guards the format-free seam: no main class in this module may depend on {@code XmlTrainingData},
 * so the caller chooses the training data format. (Javadoc may still link to it.)
 */
class FormatFreeImportsTest {
    @Test
    void mainClasses__dependOnNoXmlTrainingData() {
        // ARRANGE //
        JavaClasses classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackagesOf(FormatFreeImportsTest.class);

        // ACT + ASSERT //
        noClasses().should().dependOnClassesThat().belongToAnyOf(XmlTrainingData.class).check(classes);
    }
}
