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

import static org.coordinatekit.crf.core.io.XmlTrainingData.CRF_SCHEMA_NAMESPACE_URI;
import static org.coordinatekit.crf.core.io.XmlTrainingData.PROVENANCE_ELEMENT_NAME;

import org.coordinatekit.crf.core.UncheckedCrfException;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Reads and writes the {@code <crf:Provenance>} header of a training data document.
 *
 * <p>
 * {@link XmlTrainingData} owns the surrounding document. The methods here work on a StAX reader or
 * writer that it has already opened, and never close it.
 */
@NullMarked
final class XmlProvenance {
    private static final String LICENSE_ELEMENT_NAME = "License";

    private static final String LOCATION_ELEMENT_NAME = "Location";

    private static final String NAME_ELEMENT_NAME = "Name";

    private static final String NOTES_ELEMENT_NAME = "Notes";

    private static final String RETRIEVED_ELEMENT_NAME = "Retrieved";

    private static final String SOURCE_ELEMENT_NAME = "Source";

    private XmlProvenance() {}

    /**
     * Advances to the next child of the element the reader is inside.
     *
     * <p>
     * Each child must be consumed through its end tag before the next call, so that the first end tag
     * seen here is the parent's.
     *
     * @param reader the reader to advance
     * @return {@code true} if the reader is on a child's start tag, {@code false} if it reached the
     *         parent's end tag
     * @throws XMLStreamException if the document is malformed or ends inside the element
     */
    static boolean nextChildElement(XMLStreamReader reader) throws XMLStreamException {
        while (true) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                return true;
            }
            if (event == XMLStreamConstants.END_ELEMENT) {
                return false;
            }
        }
    }

    /**
     * Parses a {@code Provenance} element, matching its descendants by local name in any namespace.
     *
     * <p>
     * Child order is not enforced, which is left to {@link XmlTrainingData#validate(InputStream)}.
     *
     * @param reader the reader, positioned on the element's start tag
     * @return the parsed provenance, with the reader left on the element's end tag
     * @throws XMLStreamException if the document is malformed
     * @throws UncheckedCrfException if the header is malformed
     */
    static Provenance parseProvenance(XMLStreamReader reader) throws XMLStreamException {
        Provenance.Builder provenance = Provenance.builder();
        boolean hasNotes = false;
        while (nextChildElement(reader)) {
            String childName = reader.getLocalName();
            switch (childName) {
                case NOTES_ELEMENT_NAME -> {
                    if (hasNotes) {
                        throw provenanceFailure("duplicate element '" + childName + "'");
                    }
                    hasNotes = true;
                    provenance.notes(readProvenanceText(reader));
                }
                case SOURCE_ELEMENT_NAME -> provenance.addSource(parseProvenanceSource(reader));
                default -> throw provenanceFailure("unknown element '" + childName + "'");
            }
        }
        return provenance.build();
    }

    /**
     * Parses a {@code Source} element of a provenance header.
     *
     * @param reader the reader, positioned on the element's start tag
     * @return the parsed source, with the reader left on the element's end tag
     * @throws XMLStreamException if the document is malformed
     * @throws UncheckedCrfException if a child is unknown, duplicated, or not plain text, the name is
     *         missing or blank, or the retrieval date cannot be parsed
     */
    private static ProvenanceSource parseProvenanceSource(XMLStreamReader reader) throws XMLStreamException {
        Map<String, String> values = new HashMap<>();
        while (nextChildElement(reader)) {
            String childName = reader.getLocalName();
            switch (childName) {
                case LICENSE_ELEMENT_NAME, LOCATION_ELEMENT_NAME, NAME_ELEMENT_NAME, RETRIEVED_ELEMENT_NAME -> {
                    if (values.put(childName, readProvenanceText(reader)) != null) {
                        throw provenanceFailure("duplicate element '" + childName + "'");
                    }
                }
                default -> throw provenanceFailure("unknown element '" + childName + "'");
            }
        }

        String name = values.get(NAME_ELEMENT_NAME);
        if (name == null || name.isBlank()) {
            throw provenanceFailure(
                    "element '" + SOURCE_ELEMENT_NAME + "' has a missing or blank '" + NAME_ELEMENT_NAME + "'"
            );
        }
        ProvenanceSource.Builder source = ProvenanceSource.builder(name)
                .license(values.get(LICENSE_ELEMENT_NAME))
                .location(values.get(LOCATION_ELEMENT_NAME));

        String retrieved = values.get(RETRIEVED_ELEMENT_NAME);
        if (retrieved != null && !retrieved.isBlank()) {
            try {
                // ISO_DATE accepts the offset that xs:date allows; LocalDate drops it.
                source.retrieved(LocalDate.parse(retrieved.strip(), DateTimeFormatter.ISO_DATE));
            } catch (DateTimeParseException e) {
                throw new UncheckedCrfException(
                        "Invalid provenance header: element '" + RETRIEVED_ELEMENT_NAME + "' is not a date: '"
                                + retrieved.strip() + "'.",
                        e
                );
            }
        }
        return source.build();
    }

    private static UncheckedCrfException provenanceFailure(String problem) {
        return new UncheckedCrfException("Invalid provenance header: " + problem + ".");
    }

    /**
     * Reads the text of a header element, which may not contain child elements.
     *
     * @param reader the reader, positioned on the element's start tag
     * @return the verbatim text, with the reader left on the element's end tag
     * @throws XMLStreamException if the document is malformed
     * @throws UncheckedCrfException if the element contains a child element
     */
    private static String readProvenanceText(XMLStreamReader reader) throws XMLStreamException {
        String elementName = reader.getLocalName();
        StringBuilder text = new StringBuilder();
        while (true) {
            switch (reader.next()) {
                case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> text.append(reader.getText());
                case XMLStreamConstants.END_ELEMENT -> {
                    return text.toString();
                }
                case XMLStreamConstants.START_ELEMENT -> throw provenanceFailure(
                        "element '" + elementName + "' must contain only text but contains '" + reader.getLocalName()
                                + "'"
                );
                default -> {
                    // Ignore comments, processing instructions, and other event types.
                }
            }
        }
    }

    static void writeProvenance(XMLStreamWriter writer, Provenance provenance) throws XMLStreamException {
        writer.writeCharacters("    ");
        writer.writeStartElement(CRF_SCHEMA_NAMESPACE_URI, PROVENANCE_ELEMENT_NAME);
        writer.writeCharacters("\n");
        for (ProvenanceSource source : provenance.sources()) {
            writer.writeCharacters("        ");
            writer.writeStartElement(CRF_SCHEMA_NAMESPACE_URI, SOURCE_ELEMENT_NAME);
            writer.writeCharacters("\n");
            writeProvenanceText(writer, "            ", NAME_ELEMENT_NAME, source.name());
            writeProvenanceText(writer, "            ", LOCATION_ELEMENT_NAME, source.location());
            writeProvenanceText(writer, "            ", LICENSE_ELEMENT_NAME, source.license());
            writeProvenanceText(
                    writer,
                    "            ",
                    RETRIEVED_ELEMENT_NAME,
                    Objects.toString(source.retrieved(), null)
            );
            writer.writeCharacters("        ");
            writer.writeEndElement();
            writer.writeCharacters("\n");
        }
        writeProvenanceText(writer, "        ", NOTES_ELEMENT_NAME, provenance.notes());
        writer.writeCharacters("    ");
        writer.writeEndElement();
        writer.writeCharacters("\n");
    }

    private static void writeProvenanceText(
            XMLStreamWriter writer,
            String indentation,
            String elementName,
            @Nullable String value
    ) throws XMLStreamException {
        if (value == null) {
            return;
        }
        writer.writeCharacters(indentation);
        writer.writeStartElement(CRF_SCHEMA_NAMESPACE_URI, elementName);
        writer.writeCharacters(value);
        writer.writeEndElement();
        writer.writeCharacters("\n");
    }
}
