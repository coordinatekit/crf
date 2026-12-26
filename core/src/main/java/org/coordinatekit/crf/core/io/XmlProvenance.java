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

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.xml.XMLConstants;
import javax.xml.stream.Location;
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
     * Rejects any attribute on a header element outside the XML Schema instance namespace.
     *
     * @param reader the reader, positioned on the element's start tag
     * @throws InvalidTrainingDataException if the element has such an attribute
     */
    private static void checkAttributes(XMLStreamReader reader) {
        for (int index = 0; index < reader.getAttributeCount(); index++) {
            if (XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI.equals(reader.getAttributeNamespace(index))) {
                continue;
            }
            String prefix = reader.getAttributePrefix(index);
            String attributeName = reader.getAttributeLocalName(index);
            if (prefix != null && !prefix.isEmpty()) {
                attributeName = prefix + ":" + attributeName;
            }
            throw provenanceFailure(
                    reader.getLocation(),
                    "element '" + reader.getLocalName() + "' has an unexpected attribute '" + attributeName + "'"
            );
        }
    }

    /**
     * Rejects a {@code Provenance} element among the root's children after the first, matched by local
     * name in any namespace.
     *
     * <p>
     * A {@code Provenance} element nested inside another child is not a header and is ignored.
     *
     * @param reader the reader, positioned on the first child's start tag, or on its end tag if it was
     *        a header that has been parsed
     * @param hasHeader whether the first child was a header
     * @throws XMLStreamException if the document is malformed or ends before the root closes
     * @throws InvalidTrainingDataException if a later child is a {@code Provenance} element
     */
    static void checkNoLaterHeader(XMLStreamReader reader, boolean hasHeader) throws XMLStreamException {
        if (!hasHeader) {
            skipElement(reader);
        }
        while (nextChildElement(reader)) {
            if (PROVENANCE_ELEMENT_NAME.equals(reader.getLocalName())) {
                throw provenanceFailure(
                        reader.getLocation(),
                        hasHeader ? "duplicate element '" + PROVENANCE_ELEMENT_NAME + "'"
                                : "element '" + PROVENANCE_ELEMENT_NAME
                                        + "' must be the first child of the root element"
                );
            }
            skipElement(reader);
        }
    }

    /**
     * Returns a header value as the builders hold it, stripped and with its line breaks normalized.
     *
     * @param field the name of the value, used in the exception message
     * @param value the value as the caller passed it
     * @return the stripped value, with each {@code \r\n} or {@code \r} replaced by {@code \n}
     * @throws IllegalArgumentException if the stripped value contains a character that XML does not
     *         allow
     */
    static String cleanValue(String field, String value) {
        String stripped = value.strip();
        int index = indexOfForbiddenCharacter(stripped);
        if (index >= 0) {
            int leading = value.length() - value.stripLeading().length();
            throw new IllegalArgumentException(
                    field + " may not contain " + codePointLabel(stripped.codePointAt(index)) + " at index "
                            + (leading + index) + ", which XML does not allow"
            );
        }
        return normalizeLineBreaks(stripped);
    }

    private static String codePointLabel(int codePoint) {
        return String.format("U+%04X", codePoint);
    }

    /**
     * Finds the first code point that XML 1.0 does not allow in a document, including an unpaired
     * surrogate.
     *
     * @param value the text to search
     * @return the {@code char} index of the code point, or {@code -1} if every code point is allowed
     */
    static int indexOfForbiddenCharacter(String value) {
        int index = 0;
        while (index < value.length()) {
            int codePoint = value.codePointAt(index);
            boolean allowed = codePoint == 0x9 || codePoint == 0xA || codePoint == 0xD
                    || (codePoint >= 0x20 && codePoint <= 0xD7FF) || (codePoint >= 0xE000 && codePoint <= 0xFFFD)
                    || codePoint >= 0x10000;
            if (!allowed) {
                return index;
            }
            index += Character.charCount(codePoint);
        }
        return -1;
    }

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
     * Advances to the next child of a header element, which may hold no text of its own.
     *
     * <p>
     * This advances as {@link #nextChildElement(XMLStreamReader)} does, and rejects text other than
     * whitespace.
     *
     * @param reader the reader to advance
     * @param parentName the local name of the element the reader is inside
     * @return {@code true} if the reader is on a child's start tag, {@code false} if it reached the
     *         parent's end tag
     * @throws XMLStreamException if the document is malformed or ends inside the element
     * @throws InvalidTrainingDataException if the element contains text
     */
    private static boolean nextHeaderChild(XMLStreamReader reader, String parentName) throws XMLStreamException {
        StringBuilder text = new StringBuilder();
        Location textLocation = null;
        while (true) {
            int event = reader.next();
            if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA) {
                text.append(reader.getText());
                if (!reader.isWhiteSpace()) {
                    textLocation = reader.getLocation();
                }
            } else if (event == XMLStreamConstants.START_ELEMENT || event == XMLStreamConstants.END_ELEMENT) {
                if (textLocation != null) {
                    throw provenanceFailure(
                            textLocation,
                            "element '" + parentName + "' contains unexpected text '" + text.toString().strip() + "'"
                    );
                }
                return event == XMLStreamConstants.START_ELEMENT;
            }
        }
    }

    /**
     * Replaces each {@code \r\n} or {@code \r} with {@code \n}, as an XML parser does on reading.
     *
     * @param value the text to normalize
     * @return the normalized text
     */
    static String normalizeLineBreaks(String value) {
        return value.replace("\r\n", "\n").replace('\r', '\n');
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
     * @throws InvalidTrainingDataException if the header is malformed
     */
    static Provenance parseProvenance(XMLStreamReader reader) throws XMLStreamException {
        checkAttributes(reader);
        Provenance.Builder provenance = Provenance.builder();
        boolean hasNotes = false;
        while (nextHeaderChild(reader, PROVENANCE_ELEMENT_NAME)) {
            String childName = reader.getLocalName();
            switch (childName) {
                case NOTES_ELEMENT_NAME -> {
                    if (hasNotes) {
                        throw provenanceFailure(reader.getLocation(), "duplicate element '" + childName + "'");
                    }
                    hasNotes = true;
                    provenance.notes(readProvenanceText(reader));
                }
                case SOURCE_ELEMENT_NAME -> provenance.addSource(parseProvenanceSource(reader));
                default -> throw provenanceFailure(reader.getLocation(), "unknown element '" + childName + "'");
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
     * @throws InvalidTrainingDataException if a child is unknown, duplicated, or not plain text, the
     *         element has loose text, an element has an unexpected attribute, a value contains a
     *         character that XML 1.0 does not allow, the name is missing or blank, or the retrieval
     *         date cannot be parsed
     */
    private static ProvenanceSource parseProvenanceSource(XMLStreamReader reader) throws XMLStreamException {
        checkAttributes(reader);
        Location sourceLocation = reader.getLocation();
        Location retrievedLocation = sourceLocation;
        Map<String, String> values = new HashMap<>();
        while (nextHeaderChild(reader, SOURCE_ELEMENT_NAME)) {
            String childName = reader.getLocalName();
            switch (childName) {
                case LICENSE_ELEMENT_NAME, LOCATION_ELEMENT_NAME, NAME_ELEMENT_NAME, RETRIEVED_ELEMENT_NAME -> {
                    Location childLocation = reader.getLocation();
                    if (RETRIEVED_ELEMENT_NAME.equals(childName)) {
                        retrievedLocation = childLocation;
                    }
                    if (values.put(childName, readProvenanceText(reader)) != null) {
                        throw provenanceFailure(childLocation, "duplicate element '" + childName + "'");
                    }
                }
                default -> throw provenanceFailure(reader.getLocation(), "unknown element '" + childName + "'");
            }
        }

        String name = values.get(NAME_ELEMENT_NAME);
        if (name == null || name.isBlank()) {
            throw provenanceFailure(
                    sourceLocation,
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
                throw provenanceFailure(
                        retrievedLocation,
                        "element '" + RETRIEVED_ELEMENT_NAME + "' is not a date: '" + retrieved.strip() + "'",
                        e
                );
            }
        }
        return source.build();
    }

    private static InvalidTrainingDataException provenanceFailure(Location location, String problem) {
        return provenanceFailure(location, problem, null);
    }

    /**
     * Returns the exception for a malformed header.
     *
     * @param location where the problem is, left out of the message when the parser has no line
     * @param problem what is wrong, without a trailing period
     * @param cause the underlying exception, or {@code null} if there is none
     * @return the exception to throw
     */
    private static InvalidTrainingDataException provenanceFailure(
            Location location,
            String problem,
            @Nullable Throwable cause
    ) {
        int line = location.getLineNumber();
        String position = line < 0 ? "" : " at line " + line + ", column " + location.getColumnNumber();
        String message = "Invalid provenance header" + position + ": " + problem + ".";
        return cause == null ? new InvalidTrainingDataException(message)
                : new InvalidTrainingDataException(message, cause);
    }

    /**
     * Reads the text of a header element, which may not contain child elements.
     *
     * @param reader the reader, positioned on the element's start tag
     * @return the verbatim text, with the reader left on the element's end tag
     * @throws XMLStreamException if the document is malformed
     * @throws InvalidTrainingDataException if the element has an unexpected attribute or a child
     *         element, or its stripped text contains a character that XML 1.0 does not allow
     */
    private static String readProvenanceText(XMLStreamReader reader) throws XMLStreamException {
        checkAttributes(reader);
        Location location = reader.getLocation();
        String elementName = reader.getLocalName();
        StringBuilder text = new StringBuilder();
        while (true) {
            switch (reader.next()) {
                case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> text.append(reader.getText());
                case XMLStreamConstants.END_ELEMENT -> {
                    // An XML 1.1 document can reference characters that the builders reject.
                    String stripped = text.toString().strip();
                    int index = indexOfForbiddenCharacter(stripped);
                    if (index >= 0) {
                        throw provenanceFailure(
                                location,
                                "element '" + elementName + "' contains " + codePointLabel(stripped.codePointAt(index))
                                        + ", which XML 1.0 does not allow"
                        );
                    }
                    return text.toString();
                }
                case XMLStreamConstants.START_ELEMENT -> throw provenanceFailure(
                        reader.getLocation(),
                        "element '" + elementName + "' must contain only text but contains '" + reader.getLocalName()
                                + "'"
                );
                default -> {
                    // Ignore comments, processing instructions, and other event types.
                }
            }
        }
    }

    /**
     * Advances to the end tag of the element the reader is on.
     *
     * <p>
     * This counts depth rather than recursing, because the input decides how deeply elements nest.
     *
     * @param reader the reader, positioned on the element's start tag
     * @throws XMLStreamException if the document is malformed or ends inside the element
     */
    private static void skipElement(XMLStreamReader reader) throws XMLStreamException {
        int depth = 1;
        while (depth > 0) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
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
