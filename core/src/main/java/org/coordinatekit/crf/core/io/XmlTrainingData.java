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

import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;

import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.preprocessing.SegmentKind;
import org.coordinatekit.crf.core.preprocessing.TrainingSegment;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;

import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.stream.*;
import javax.xml.transform.Source;
import javax.xml.transform.sax.SAXSource;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.CharConversionException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.io.UncheckedIOException;
import java.io.UnsupportedEncodingException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Reads and writes CRF training data in XML format, and generates XSD schemas for tag validation.
 *
 * <p>
 * This class provides functionality for:
 * <ul>
 * <li>Reading training entries, tagged and untagged, from XML input streams</li>
 * <li>Writing training entries to output streams or files, with optional append to existing
 * files</li>
 * <li>Reading and writing the optional provenance header of a training data file</li>
 * <li>Generating XSD schemas that define valid tag elements</li>
 * <li>Validating documents against the fixed structural grammar and the generated tag
 * vocabulary</li>
 * </ul>
 *
 * <p>
 * Two namespaces are in play. The <em>structural grammar</em>
 * ({@code https://coordinatekit.org/schema/crf/training-data}) is fixed and library-owned: it
 * defines the {@code <crf:Collection>} / {@code <crf:Provenance>} / {@code <crf:Sequence>} /
 * {@code <crf:SkippedSequence>} / {@code <crf:Excluded>} shape and lives in the static
 * {@code training-data.xsd} resource. The <em>tag vocabulary</em> is dynamic and per-
 * {@link TagProvider}: {@link #generateSchema(OutputStream)} emits one element declaration per tag.
 * The {@link XmlTrainingDataConfiguration#targetNamespace() target namespace} is optional: with one
 * configured, the tags are declared in it and the writer declares it as the document's default
 * namespace; with none (the default), the tags are declared in no namespace, matching the bare tag
 * elements the writer emits. Either way the library's own output validates against the schema it
 * generates.
 *
 * <p>
 * When reading XML, {@code <crf:Excluded>} runs in the CRF schema namespace
 * ({@code https://coordinatekit.org/schema/crf/training-data}) are captured verbatim as excluded
 * segments, so a sequence's original surface text can be reconstructed. Other CRF-namespace
 * structural elements, such as {@code <crf:Sequence>} and {@code <crf:Collection>}, are skipped,
 * leaving only the tag elements to process.
 *
 * <p>
 * A {@code <crf:SkippedSequence>} element is an untagged {@link TrainingEntry}: text that has a
 * position among the sequences but no tags, such as
 * {@code <crf:SkippedSequence>123 Main St N/A</crf:SkippedSequence>}. Its text is read verbatim,
 * and an empty element is still an entry. {@link #readSequences(InputStream)} leaves these entries
 * out.
 *
 * <p>
 * Reading checks each token against the tag set. When {@link TagProvider#tags()} is non-empty, a
 * token whose element name is not the encoded name of a listed tag fails the read with
 * {@link InvalidTrainingDataException}, before {@link TagProvider#decode} sees the name. Only local
 * names are compared, so the element's namespace does not matter. Elements that yield no token,
 * because they are empty or nest another element, are dropped unchecked. An empty tag set means the
 * tags are inferred from the data, and every name is accepted.
 *
 * <p>
 * Whitespace in token, excluded, and untagged text is part of the text. A carriage return is
 * written as {@code &#xD;} so that it reads back as written. A raw one in a file, as in a document
 * saved with Windows line endings, is read as a line feed, as XML requires. An entry with a
 * character that XML 1.0 does not allow, such as a form feed, is refused with
 * {@link InvalidTrainingDataException} before any of it is written. A sequence with an empty token
 * is refused the same way, because reading would drop the token.
 *
 * <p>
 * A {@code <Sequence>} that yields no token, such as an empty element or one that holds only
 * excluded text, also fails the read with {@link InvalidTrainingDataException}.
 *
 * <p>
 * When writing XML, the root element is configured by
 * {@link XmlTrainingDataConfiguration#rootElementName()} in the CRF schema namespace (defaulting to
 * {@code <crf:Collection>}). Each tagged entry is serialized as a {@code <crf:Sequence>} element
 * with its tag elements inline, and each untagged entry as a {@code <crf:SkippedSequence>} element
 * around its text. The writer adds no line breaks inside either element, so an entry spans several
 * lines only when its text holds a line feed.
 *
 * <p>
 * A file may carry one {@code <crf:Provenance>} header, the first child of the root, recording
 * where its data came from. {@link #readProvenance(InputStream)} reads it and rejects a header that
 * is misplaced or repeated, {@link #writer(OutputStream, Provenance)} writes it into a new
 * document, and {@link #readEntries(InputStream)} ignores it:
 *
 * <pre>
 * {@code
 * <crf:Provenance>
 *     <crf:Source>
 *         <crf:Name>County open data portal, street addresses</crf:Name>
 *         <crf:Retrieved>2026-11-02</crf:Retrieved>
 *     </crf:Source>
 *     <crf:Notes>Tagged by hand.</crf:Notes>
 * </crf:Provenance>
 * }
 * </pre>
 *
 * <p>
 * {@code XmlTrainingData} instances hold no mutable observable state (the compiled validation
 * schema is lazily computed but immutable and derived from the configuration) and may be safely
 * shared across threads to act as factories. Individual reader streams and writer instances are not
 * thread-safe.
 *
 * @param <T> the type of tag used in training sequences
 * @see TrainingDataAppender
 * @see TrainingDataProvenanceReader
 * @see TrainingDataProvenanceWriter
 * @see TrainingDataReader
 * @see TrainingDataStreamer
 * @see TrainingDataValidator
 * @see TrainingSchemaGenerator
 */
@NullMarked
public class XmlTrainingData<T extends Comparable<T>>
        implements TrainingDataAppender<T>, TrainingDataProvenanceReader, TrainingDataProvenanceWriter<T>,
        TrainingDataReader<T>, TrainingDataStreamer<T>, TrainingDataValidator, TrainingSchemaGenerator {

    /**
     * Collects validation problems instead of aborting on the first one, so a single
     * {@link #validate(InputStream)} call can report every error in a document.
     *
     * <p>
     * Warnings are ignored because they do not render a document invalid. Recoverable errors are
     * reported through {@link #error(SAXParseException)} as the validator continues; a fatal error is
     * reported through {@link #fatalError(SAXParseException)} and then rethrown by the validator, which
     * {@link #recordFatal(SAXException)} reconciles so it is not counted twice.
     */
    private static final class CollectingErrorHandler implements ErrorHandler {
        private final List<String> errors = new ArrayList<>();

        @Override
        public void error(SAXParseException exception) {
            errors.add(format(exception));
        }

        @Override
        public void fatalError(SAXParseException exception) {
            errors.add(format(exception));
        }

        /**
         * Formats a parse exception with its location, when available.
         *
         * @param exception the parse exception to format
         * @return a human-readable message, prefixed with line and column when the parser supplied them
         */
        private static String format(SAXParseException exception) {
            String message = Objects.requireNonNullElse(exception.getMessage(), "unknown error");
            int line = exception.getLineNumber();
            if (line < 0) {
                return message;
            }
            return "line " + line + ", column " + exception.getColumnNumber() + ": " + message;
        }

        /**
         * Records a fatal exception thrown out of {@code validate}, unless one was already collected.
         *
         * <p>
         * The validator calls {@link #fatalError(SAXParseException)} before rethrowing, so in the common
         * case the problem is already recorded and this is a no-op. A non-parse {@link SAXException} that
         * never reached the handler is recorded by its message.
         *
         * @param exception the exception thrown by the validator
         */
        void recordFatal(SAXException exception) {
            if (errors.isEmpty()) {
                errors.add(Objects.requireNonNullElse(exception.getMessage(), "unknown error"));
            }
        }

        /**
         * Throws an {@link InvalidTrainingDataException} aggregating every collected problem, if any.
         *
         * @throws InvalidTrainingDataException if one or more validation problems were collected
         */
        void throwIfInvalid() {
            if (!errors.isEmpty()) {
                throw new InvalidTrainingDataException(
                        "The training data document is invalid:\n" + String.join("\n", errors)
                );
            }
        }

        @Override
        public void warning(SAXParseException exception) {
            // Warnings do not render a document invalid and are intentionally ignored.
        }
    }

    /**
     * What reading a document from start to end found.
     *
     * @param wholeEntries the number of entries whose end tag was reached
     * @param damage the failure that stopped the reading, or {@code null} if the document is complete
     */
    private record DocumentScan(int wholeEntries, @Nullable XMLStreamException damage) {}

    /**
     * An iterator that lazily parses training entries from an XML stream.
     *
     * <p>
     * This iterator reads {@code <Sequence>} and {@code <SkippedSequence>} elements from the XML and
     * converts each one into a {@link TrainingEntry}. Inside a sequence, {@code <crf:Excluded>}
     * elements are captured as excluded segments and other elements in the CRF schema namespace are
     * skipped.
     *
     * @param <T> the type of tag used in training sequences
     */
    private static class EntryIterator<T extends Comparable<T>> implements Iterator<TrainingEntry<T>> {
        private boolean finished = false;
        private final Set<String> knownTagNames = new LinkedHashSet<>();
        private @Nullable TrainingEntry<T> next;
        private final XMLStreamReader reader;
        private final TagProvider<T> tagProvider;

        /**
         * Constructs a new entry iterator.
         *
         * @param tagProvider the provider for decoding tag names
         * @param reader the XML stream reader positioned at the start of the document
         */
        EntryIterator(TagProvider<T> tagProvider, XMLStreamReader reader) {
            this.reader = reader;
            this.tagProvider = tagProvider;
            for (T tag : tagProvider.tags()) {
                String tagName = tagProvider.encode(tag);
                if (tagName != null) {
                    knownTagNames.add(tagName);
                }
            }
        }

        @Override
        public boolean hasNext() {
            if (finished) {
                return false;
            }
            if (next != null) {
                return true;
            }
            next = readNextEntry();
            return next != null;
        }

        @Override
        public TrainingEntry<T> next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            TrainingEntry<T> result = Objects.requireNonNull(next);
            next = null;
            return result;
        }

        /**
         * Parses a single sequence element and its child elements.
         *
         * <p>
         * The reader should be positioned just after the opening {@code <Sequence>} tag. This method reads
         * all child elements until the closing {@code </Sequence>} tag is reached, assembling segments in
         * document order. {@code <crf:Excluded>} elements in the CRF schema namespace are captured verbatim
         * as {@link SegmentKind#EXCLUDED} segments (preserving whitespace, never trimmed), but an empty
         * (zero-length) excluded run is dropped; other CRF-namespace elements are skipped; non-CRF elements
         * become token segments, also verbatim, dropped when empty. A token element that contains a nested
         * child element is skipped and logged rather than aborting the parse. A segment that would be kept
         * as a token is rejected when the tag set is non-empty and does not list its element name.
         *
         * @return the parsed training sequence
         * @throws InvalidTrainingDataException if a token's element name is not a listed tag, or the
         *         sequence holds no tokens
         * @throws XMLStreamException if an error occurs while reading
         */
        private TrainingSequence<T> parseSequence() throws XMLStreamException {
            List<TrainingSegment<T>> segments = new ArrayList<>();
            int depth = 1;
            // Taken before the loop, which moves the reader past the element.
            int sequenceLineNumber = reader.getLocation().getLineNumber();

            while (reader.hasNext() && depth > 0) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    if (CRF_SCHEMA_NAMESPACE_URI.equals(reader.getNamespaceURI())) {
                        if (EXCLUDED_ELEMENT_NAME.equals(reader.getLocalName())) {
                            String excludedText = readElementText();
                            if (excludedText != null && !excludedText.isEmpty()) {
                                segments.add(excluded(excludedText));
                            }
                        } else {
                            skipElement();
                        }
                    } else {
                        String localName = reader.getLocalName();
                        // Taken before readElementText(), which moves the reader past the element.
                        int lineNumber = reader.getLocation().getLineNumber();
                        String raw = readElementText();
                        if (raw != null && !raw.isEmpty()) {
                            if (!knownTagNames.isEmpty() && !knownTagNames.contains(localName)) {
                                throw new InvalidTrainingDataException(
                                        "The training data has an unknown tag '" + localName + "' on line " + lineNumber
                                                + "; expected one of: " + String.join(", ", knownTagNames) + "."
                                );
                            }
                            segments.add(token(tagProvider.decode(localName), raw));
                        }
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    depth--;
                }
            }

            if (segments.stream().noneMatch(segment -> segment.kind() == SegmentKind.TOKEN)) {
                throw new InvalidTrainingDataException(
                        "The training data has a " + SEQUENCE_ELEMENT_NAME + " with no tokens on line "
                                + sequenceLineNumber + "; it needs at least one."
                );
            }
            return TrainingSequence.ofSegments(segments);
        }

        /**
         * Parses a single skipped sequence element into an untagged entry.
         *
         * <p>
         * The reader should be positioned on the {@code <SkippedSequence>} start tag. The text is taken
         * verbatim. A child element is rejected, because dropping the entry would shift the position of
         * every later one.
         *
         * @return the untagged entry
         * @throws InvalidTrainingDataException if the element holds a child element
         * @throws XMLStreamException if an error occurs while reading
         */
        private TrainingEntry<T> parseSkippedSequence() throws XMLStreamException {
            // Taken before readElementText(), which moves the reader past the element.
            int lineNumber = reader.getLocation().getLineNumber();
            String text = readElementText();
            if (text == null) {
                throw new InvalidTrainingDataException(
                        "The training data has a child element inside " + SKIPPED_SEQUENCE_ELEMENT_NAME + " on line "
                                + lineNumber + "; it may hold only text."
                );
            }
            return untagged(text);
        }

        /**
         * Reads the verbatim text content of the current element.
         *
         * <p>
         * The reader should be positioned on the element's start tag. This method accumulates
         * {@code CHARACTERS} and {@code CDATA} content until the matching end element, never trimming. If a
         * nested start element is encountered (which the schema forbids but a hand-authored document may
         * contain), this method still consumes through the matching end element and returns {@code null},
         * leaving the caller to decide what that means.
         *
         * @return the verbatim text content, or {@code null} if the element contained a child element
         * @throws XMLStreamException if an error occurs while reading
         */
        private @Nullable String readElementText() throws XMLStreamException {
            StringBuilder text = new StringBuilder();
            boolean hasChildElement = false;
            int depth = 1;

            while (reader.hasNext() && depth > 0) {
                int event = reader.next();
                switch (event) {
                    case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                        if (!hasChildElement) {
                            text.append(reader.getText());
                        }
                    }
                    case XMLStreamConstants.START_ELEMENT -> {
                        hasChildElement = true;
                        depth++;
                    }
                    case XMLStreamConstants.END_ELEMENT -> depth--;
                    default -> {
                        // Ignore comments, processing instructions, and other event types.
                    }
                }
            }

            if (hasChildElement) {
                LOG.debug("An element run contained a nested child element.");
                return null;
            }
            return text.toString();
        }

        /**
         * Advances the reader to the next {@code <Sequence>} or {@code <SkippedSequence>} element and
         * parses it.
         *
         * @return the next entry, or {@code null} if no more entries exist
         */
        private @Nullable TrainingEntry<T> readNextEntry() {
            try {
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.DTD) {
                        throw new InvalidTrainingDataException(DOCTYPE_REJECTED_MESSAGE);
                    }
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        String localName = reader.getLocalName();
                        if (SEQUENCE_ELEMENT_NAME.equals(localName)) {
                            return tagged(parseSequence());
                        }
                        if (SKIPPED_SEQUENCE_ELEMENT_NAME.equals(localName)) {
                            return parseSkippedSequence();
                        }
                    }
                }
                finished = true;
                return null;
            } catch (XMLStreamException e) {
                throw readFailure(e);
            }
        }

        /**
         * Skips the current element and all of its nested content.
         *
         * <p>
         * The reader should be positioned on a start element. This method advances the reader past the
         * matching end element, effectively skipping the entire element tree.
         *
         * @throws XMLStreamException if an error occurs while reading
         */
        private void skipElement() throws XMLStreamException {
            int depth = 1;
            while (reader.hasNext() && depth > 0) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    depth++;
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    depth--;
                }
            }
        }
    }

    /**
     * The first bytes of a stream, up to a fixed length.
     */
    private static final class LengthLimitedInputStream extends FilterInputStream {
        private long remaining;

        LengthLimitedInputStream(InputStream input, long length) {
            super(input);
            this.remaining = length;
        }

        @Override
        public int available() throws IOException {
            return (int) Math.min(super.available(), remaining);
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int next = super.read();
            if (next >= 0) {
                remaining--;
            }
            return next;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int count = super.read(buffer, offset, (int) Math.min(length, remaining));
            if (count > 0) {
                remaining -= count;
            }
            return count;
        }
    }

    /**
     * A {@link TrainingEntryWriter} that writes training entries to an {@link OutputStream}.
     *
     * <p>
     * Entry content is emitted through a {@link XMLStreamWriter} so escaping and element structure
     * follow the standard XML rules. The root close tag is written as a raw byte fragment on
     * {@link #close()} because StAX has no entry point for emitting a close tag for a parent that was
     * never opened through the writer.
     *
     * <p>
     * The output is a valid XML document only after {@link #close()} returns.
     *
     * @param <T> the type of tag used in the sequences
     */
    private static class StreamEntryWriter<T extends Comparable<T>> implements TrainingEntryWriter<T> {
        private boolean closed;
        private final byte[] closeTagBytes;
        private final OutputStream output;
        private final TagProvider<T> tagProvider;
        private final XMLStreamWriter xmlWriter;

        StreamEntryWriter(TagProvider<T> tagProvider, OutputStream output, byte[] closeTagBytes) throws IOException {
            this.closeTagBytes = closeTagBytes;
            this.output = output;
            this.tagProvider = tagProvider;
            try {
                this.xmlWriter = XMLOutputFactory.newInstance().createXMLStreamWriter(output, "UTF-8");
                this.xmlWriter.setPrefix("crf", CRF_SCHEMA_NAMESPACE_URI);
            } catch (XMLStreamException e) {
                throw new IOException("Failed to initialize XML stream writer.", e);
            }
        }

        @Override
        public void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            try {
                try {
                    xmlWriter.flush();
                    xmlWriter.close();
                } catch (XMLStreamException e) {
                    throw new IOException("Failed to close XML stream writer.", e);
                }
                output.write(closeTagBytes);
                output.flush();
            } finally {
                output.close();
            }
        }

        @Override
        public void flush() throws IOException {
            if (closed) {
                throw new IOException("Cannot flush after close.");
            }
            try {
                xmlWriter.flush();
            } catch (XMLStreamException e) {
                throw new IOException("Failed to flush XML stream writer.", e);
            }
            output.flush();
        }

        /**
         * Refuses text that holds a character XML 1.0 does not allow.
         *
         * @param text the text of one element
         * @param offset the index in the sequence at which the text starts
         * @throws InvalidTrainingDataException if the text holds such a character
         */
        private static void requireXmlCharacters(String text, int offset) {
            int forbiddenIndex = XmlProvenance.indexOfForbiddenCharacter(text);
            if (forbiddenIndex >= 0) {
                throw new InvalidTrainingDataException(
                        "The sequence cannot be written as XML: it contains "
                                + XmlProvenance.codePointLabel(text.codePointAt(forbiddenIndex)) + " at index "
                                + (offset + forbiddenIndex) + ", which XML does not allow."
                );
            }
        }

        @Override
        public void write(TrainingEntry<T> entry) throws IOException {
            if (closed) {
                throw new IOException("Cannot write after close.");
            }
            Optional<TrainingSequence<T>> sequence = entry.sequence();
            if (sequence.isPresent()) {
                writeSequence(sequence.get());
            } else {
                writeSkippedSequence(entry.surface());
            }
        }

        private void writeSequence(TrainingSequence<T> sequence) throws IOException {
            // Validate the entire sequence before emitting any bytes: a tag that encodes to null is a
            // TagProvider contract violation, text that XML cannot hold would leave the file
            // unreadable, and reading drops an empty token. Throwing here keeps a
            // half-written <crf:Sequence> out of the stream. The resolved names are reused by the write
            // pass below.
            List<String> encodedTagNames = new ArrayList<>();
            int segmentStart = 0;
            for (TrainingSegment<T> segment : sequence.segments()) {
                if (segment.kind() != SegmentKind.EXCLUDED) {
                    T tag = Objects.requireNonNull(segment.tag());
                    String tagName = tagProvider.encode(tag);
                    if (tagName == null) {
                        throw new IllegalArgumentException(
                                "Tag '" + tag + "' encodes to null and cannot be serialized."
                        );
                    }
                    encodedTagNames.add(tagName);
                    if (segment.text().isEmpty()) {
                        throw new InvalidTrainingDataException(
                                "The sequence cannot be written as XML: the token tagged '" + tagName + "' at index "
                                        + segmentStart + " is empty, and reading would drop it."
                        );
                    }
                }
                // Each segment is checked alone, not as part of the surface: a surrogate pair split
                // across two segments would put half of it in each element.
                requireXmlCharacters(segment.text(), segmentStart);
                segmentStart += segment.text().length();
            }
            try {
                Iterator<String> tagNames = encodedTagNames.iterator();
                xmlWriter.writeCharacters("    ");
                xmlWriter.writeStartElement(CRF_SCHEMA_NAMESPACE_URI, SEQUENCE_ELEMENT_NAME);
                for (TrainingSegment<T> segment : sequence.segments()) {
                    if (segment.kind() == SegmentKind.EXCLUDED) {
                        xmlWriter.writeStartElement(CRF_SCHEMA_NAMESPACE_URI, EXCLUDED_ELEMENT_NAME);
                        writeText(xmlWriter, segment.text());
                        xmlWriter.writeEndElement();
                    } else {
                        xmlWriter.writeStartElement(tagNames.next());
                        writeText(xmlWriter, segment.text());
                        xmlWriter.writeEndElement();
                    }
                }
                xmlWriter.writeEndElement();
                xmlWriter.writeCharacters("\n");
            } catch (XMLStreamException e) {
                throw new IOException("Failed to write training sequence.", e);
            }
        }

        private void writeSkippedSequence(String text) throws IOException {
            requireXmlCharacters(text, 0);
            try {
                xmlWriter.writeCharacters("    ");
                xmlWriter.writeStartElement(CRF_SCHEMA_NAMESPACE_URI, SKIPPED_SEQUENCE_ELEMENT_NAME);
                writeText(xmlWriter, text);
                xmlWriter.writeEndElement();
                xmlWriter.writeCharacters("\n");
            } catch (XMLStreamException e) {
                throw new IOException("Failed to write skipped sequence.", e);
            }
        }

        private static void writeText(XMLStreamWriter writer, String text) throws XMLStreamException {
            // A parser turns a raw carriage return into a line feed, so each is written as a reference.
            int start = 0;
            for (int index = text.indexOf('\r'); index >= 0; index = text.indexOf('\r', start)) {
                writer.writeCharacters(text.substring(start, index));
                writer.writeEntityRef("#xD");
                start = index + 1;
            }
            writer.writeCharacters(text.substring(start));
        }
    }

    /**
     * The namespace URI for CRF structural elements.
     *
     * <p>
     * Elements in this namespace (such as {@code <crf:Sequence>} and {@code <crf:Excluded>}) are used
     * for document structure and are excluded when reading training data.
     */
    public static final String CRF_SCHEMA_NAMESPACE_URI = "https://coordinatekit.org/schema/crf/training-data";

    private static final String DOCTYPE_REJECTED_MESSAGE = "Training data must not contain a DOCTYPE declaration; "
            + "DTDs are disabled to prevent XXE and entity-expansion attacks.";

    /**
     * The local name of the element that wraps a run of excluded characters dropped by a tokenizer.
     *
     * <p>
     * Each {@code <crf:Excluded>} element in the CRF namespace preserves the characters between,
     * before, or after tokens so a sequence's original surface text can be reconstructed.
     */
    public static final String EXCLUDED_ELEMENT_NAME = "Excluded";

    private static final Logger LOG = LoggerFactory.getLogger(XmlTrainingData.class);

    /**
     * The local name of the element that records where the data in a file came from.
     *
     * <p>
     * A {@code <crf:Provenance>} element in the CRF namespace is optional, and when present it is the
     * first child of the root.
     */
    public static final String PROVENANCE_ELEMENT_NAME = "Provenance";

    /**
     * The local name of the element that contains a training sequence.
     *
     * <p>
     * Each {@code <Sequence>} element in the CRF namespace contains a single training example, with
     * child elements representing tagged tokens.
     */
    public static final String SEQUENCE_ELEMENT_NAME = "Sequence";

    /**
     * The local name of the element that holds text with no tags.
     *
     * <p>
     * Each {@code <crf:SkippedSequence>} element in the CRF namespace is one untagged
     * {@link TrainingEntry}, and may appear wherever a {@code <crf:Sequence>} may.
     */
    public static final String SKIPPED_SEQUENCE_ELEMENT_NAME = "SkippedSequence";

    /**
     * The classpath resource name of the fixed structural grammar, resolved relative to this class.
     */
    private static final String STRUCTURAL_SCHEMA_RESOURCE = "training-data.xsd";

    private static final String XML_SCHEMA_NAMESPACE_URI = "http://www.w3.org/2001/XMLSchema";

    private final byte[] closeTagBytes;
    private final byte[] closeTagNeedle;
    private final XmlTrainingDataConfiguration configuration;
    private final byte[] openDocumentBytes;
    private final TagProvider<T> tagProvider;
    private volatile @Nullable Schema validationSchema;

    /**
     * Constructs an {@code XmlTrainingData} instance with default configuration.
     *
     * <p>
     * The default configuration uses {@link XmlTrainingDataConfiguration#DEFAULT_ROOT_ELEMENT_NAME} as
     * the root element local name and leaves the target namespace unset, so generated schemas and
     * written documents place their tag elements in no namespace.
     *
     * @param tagProvider the provider for encoding and decoding tags
     */
    public XmlTrainingData(TagProvider<T> tagProvider) {
        this(tagProvider, XmlTrainingDataConfiguration.defaults());
    }

    /**
     * Constructs an {@code XmlTrainingData} instance with the given configuration.
     *
     * @param tagProvider the provider for encoding and decoding tags
     * @param configuration the configuration controlling root element name and schema target namespace
     */
    public XmlTrainingData(TagProvider<T> tagProvider, XmlTrainingDataConfiguration configuration) {
        this.tagProvider = tagProvider;
        this.configuration = configuration;
        String rootElementName = configuration.rootElementName();
        String targetNamespace = configuration.targetNamespace();
        String defaultNamespaceDeclaration = (targetNamespace == null || targetNamespace.isBlank()) ? ""
                : " xmlns=\"" + targetNamespace + "\"";
        this.openDocumentBytes = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + "<crf:" + rootElementName
                + " xmlns:crf=\"" + CRF_SCHEMA_NAMESPACE_URI + "\"" + defaultNamespaceDeclaration + ">\n")
                        .getBytes(StandardCharsets.UTF_8);
        this.closeTagBytes = ("</crf:" + rootElementName + ">\n").getBytes(StandardCharsets.UTF_8);
        this.closeTagNeedle = ("</crf:" + rootElementName + ">").getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Constructs an {@code XmlTrainingData} instance with a target namespace for schema generation.
     *
     * @param tagProvider the provider for encoding and decoding tags
     * @param targetNamespace the target namespace URI for generated schemas, or {@code null} if schema
     *        generation is not needed
     * @deprecated since 0.2.0 — pass an {@link XmlTrainingDataConfiguration} via
     *             {@link #XmlTrainingData(TagProvider, XmlTrainingDataConfiguration)} instead. The
     *             configuration object also lets callers customize the root element name.
     */
    @Deprecated(since = "0.2.0")
    public XmlTrainingData(TagProvider<T> tagProvider, @Nullable String targetNamespace) {
        this(tagProvider, XmlTrainingDataConfiguration.builder().targetNamespace(targetNamespace).build());
    }

    /**
     * Translates a reader's failure while checking a file for appending.
     *
     * @param path the file being checked, used in the error message
     * @param exception the reader's failure
     * @return the exception to throw when the file is malformed
     * @throws IOException if the file could not be read
     */
    private static InvalidTrainingDataException appendFailure(Path path, XMLStreamException exception)
            throws IOException {
        IOException inputFailure = nestedInputFailure(exception);
        if (inputFailure != null) {
            throw inputFailure;
        }
        Location location = exception.getLocation();
        String linePart = location == null || location.getLineNumber() <= 0 ? ""
                : " on line " + location.getLineNumber();
        return new InvalidTrainingDataException(
                "Cannot append to '" + path + "': malformed XML" + linePart + ".",
                exception
        );
    }

    /**
     * Opens a training entry writer that appends to the given file.
     *
     * <p>
     * If the file is missing or empty, a fresh document with the configured root element is written. An
     * existing file is first {@link #recover(Path) recovered}, which checks that its root is the
     * configured {@link XmlTrainingDataConfiguration#rootElementName() root local name} in the CRF
     * schema namespace and drops a partly written last entry. The root close tag is then dropped so
     * subsequent writes append in the right position. An {@link InvalidTrainingDataException} is thrown
     * without modifying the file if it cannot be recovered, or if it does not end with that close tag,
     * as when the root is written with a default namespace or closes itself.
     *
     * <p>
     * The file is a valid XML document only after {@link TrainingEntryWriter#close()} returns. If the
     * JVM dies before {@code close} runs, the file will be missing a root close tag; passing it back to
     * this method, or to {@link #recover(Path)}, completes it.
     *
     * <p>
     * The returned writer's {@link TrainingEntryWriter#write(TrainingEntry) write} throws
     * {@link InvalidTrainingDataException} for an empty token or text that XML 1.0 does not allow, and
     * writes none of that entry.
     *
     * @param output the path of the training data file to append to
     * @return a writer positioned to append new entries
     * @throws IOException if the file cannot be opened, read, or prepared for append
     * @throws InvalidTrainingDataException if the existing file cannot be recovered or appended to
     */
    @Override
    public TrainingEntryWriter<T> appendingWriter(Path output) throws IOException {
        recover(output);
        if (isAbsentOrEmpty(output)) {
            return openNewFile(output);
        }

        try (FileChannel channel = FileChannel.open(output, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            long closeTagOffset = findLastOffset(channel, closeTagNeedle, channel.size());
            if (closeTagOffset < 0) {
                throw new InvalidTrainingDataException(
                        "Cannot append to '" + output + "': expected it to end with </crf:"
                                + configuration.rootElementName() + ">."
                );
            }
            channel.truncate(closeTagOffset);
        }
        OutputStream stream = Files.newOutputStream(output, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
        return openWriterClosingOnFailure(stream, null);
    }

    /**
     * Closes the XML stream reader, wrapping any exception in an unchecked exception.
     *
     * @param reader the reader to close
     */
    private static void closeReader(XMLStreamReader reader) {
        try {
            reader.close();
        } catch (XMLStreamException e) {
            throw new UncheckedIOException(
                    "Could not close the training data reader: " + e.getMessage(),
                    new IOException(e)
            );
        }
    }

    private static byte[] crfCloseTag(String localName) {
        return ("</crf:" + localName + ">").getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Locates where the last close tag of a CRF element ends.
     *
     * @param channel the readable file channel to scan
     * @param localName the local name of the element
     * @return the byte offset just past the close tag, or {@code -1} if no close tag is found
     * @throws IOException if reading from the channel fails
     */
    private static long findEndOfLast(FileChannel channel, String localName) throws IOException {
        byte[] closeTag = crfCloseTag(localName);
        long offset = findLastOffset(channel, closeTag, channel.size());
        return offset < 0 ? -1 : offset + closeTag.length;
    }

    /**
     * Locates where the root's opening tag ends in a file that holds no whole entry or header.
     *
     * <p>
     * The tag is found only as this instance writes it. Cutting a file there must not drop a header, so
     * a file whose next content could be the start of one is treated as having no such tag.
     *
     * @param path the file to read
     * @return the byte offset just past the root's opening tag, or {@code -1} if the file cannot be cut
     *         there
     * @throws IOException if the file cannot be read
     */
    private long findEndOfRootTag(Path path) throws IOException {
        // openDocumentBytes ends with a newline, which a killed run may not have written.
        byte[] rootTag = Arrays.copyOf(openDocumentBytes, openDocumentBytes.length - 1);
        byte[] header = ("<crf:" + PROVENANCE_ELEMENT_NAME).getBytes(StandardCharsets.UTF_8);
        try (InputStream input = new BufferedInputStream(Files.newInputStream(path))) {
            if (!Arrays.equals(input.readNBytes(rootTag.length), rootTag)) {
                return -1;
            }
            int next = input.read();
            while (next == ' ' || next == '\t' || next == '\r' || next == '\n') {
                next = input.read();
            }
            int matched = 0;
            while (matched < header.length && next == header[matched]) {
                matched++;
                next = input.read();
            }
            boolean startsHeader = matched > 0 && (matched == header.length || next < 0);
            return startsHeader ? -1 : rootTag.length;
        }
    }

    /**
     * Locates where the last entry, tagged or untagged, starts before an offset.
     *
     * @param channel the readable file channel to scan
     * @param end the byte offset to search up to
     * @return the byte offset where the entry's opening tag begins, or {@code -1} if there is none
     * @throws IOException if reading from the channel fails
     */
    private static long findLastEntryStart(FileChannel channel, long end) throws IOException {
        byte[] sequence = ("<crf:" + SEQUENCE_ELEMENT_NAME).getBytes(StandardCharsets.UTF_8);
        byte[] skippedSequence = ("<crf:" + SKIPPED_SEQUENCE_ELEMENT_NAME).getBytes(StandardCharsets.UTF_8);
        return Math.max(findLastOffset(channel, sequence, end), findLastOffset(channel, skippedSequence, end));
    }

    /**
     * Locates the byte offset of the last occurrence of a byte sequence that ends before an offset.
     *
     * <p>
     * Scans backward from {@code end} in fixed-size chunks so memory usage is bounded regardless of
     * file size. Chunks overlap by {@code needle.length - 1} bytes so an occurrence straddling a chunk
     * boundary is still detected.
     *
     * @param channel the readable file channel to scan
     * @param needle the UTF-8 bytes to search for
     * @param end the byte offset to search up to
     * @return the byte offset where the occurrence begins, or {@code -1} if there is none
     * @throws IOException if reading from the channel fails
     */
    private static long findLastOffset(FileChannel channel, byte[] needle, long end) throws IOException {
        final int chunkSize = 8192;
        final int overlap = needle.length - 1;
        long chunkEnd = end;

        while (chunkEnd >= needle.length) {
            long chunkStart = Math.max(0L, chunkEnd - chunkSize);
            int length = (int) (chunkEnd - chunkStart);
            ByteBuffer buffer = ByteBuffer.allocate(length);
            long readPosition = chunkStart;
            while (buffer.hasRemaining()) {
                int read = channel.read(buffer, readPosition);
                if (read < 0) {
                    break;
                }
                readPosition += read;
            }
            byte[] bytes = buffer.array();
            for (int i = length - needle.length; i >= 0; i--) {
                boolean matched = true;
                for (int j = 0; j < needle.length; j++) {
                    if (bytes[i + j] != needle[j]) {
                        matched = false;
                        break;
                    }
                }
                if (matched) {
                    return chunkStart + i;
                }
            }
            if (chunkStart == 0) {
                break;
            }
            chunkEnd = chunkStart + overlap;
        }
        return -1;
    }

    /**
     * Chooses where to cut an unfinished file: after the last whole entry, else after the header, else
     * after the root's opening tag.
     *
     * @param path the file being recovered
     * @param channel a readable channel on the same file
     * @return the number of bytes to keep, or {@code -1} if there is nowhere to cut
     * @throws IOException if the file cannot be read
     */
    private long findRecoveryOffset(Path path, FileChannel channel) throws IOException {
        long entryEnd = Math.max(
                findEndOfLast(channel, SEQUENCE_ELEMENT_NAME),
                findEndOfLast(channel, SKIPPED_SEQUENCE_ELEMENT_NAME)
        );
        if (entryEnd >= 0) {
            return entryEnd;
        }
        long headerEnd = findEndOfLast(channel, PROVENANCE_ELEMENT_NAME);
        return headerEnd >= 0 ? headerEnd : findEndOfRootTag(path);
    }

    /**
     * {@inheritDoc}
     *
     * @throws EmptyTagSetException if the tag provider has no tags
     * @throws UncheckedIOException if the schema cannot be written to {@code output}
     */
    @Override
    public void generateSchema(OutputStream output) {
        if (tagProvider.tags().isEmpty()) {
            throw new EmptyTagSetException(String.format("""
                    The tag provider must contain at least one tag. \
                    This can be accomplished by ensuring `tags()` returns a value on `%s`.\
                    """, tagProvider.getClass().getName()));
        }

        XMLOutputFactory factory = XMLOutputFactory.newInstance();

        try {
            XMLStreamWriter writer = factory.createXMLStreamWriter(output, "UTF-8");
            try {
                generateSchema(writer);
            } finally {
                writer.close();
            }
        } catch (XMLStreamException e) {
            Throwable nested = e.getNestedException();
            IOException cause = nested instanceof IOException failure ? failure : new IOException(e);
            throw new UncheckedIOException("Could not write the training data schema: " + e.getMessage(), cause);
        }
    }

    /**
     * Writes the complete XSD schema document to the given writer.
     *
     * @param writer the XML stream writer to write the schema to
     * @throws XMLStreamException if an error occurs while writing
     */
    private void generateSchema(XMLStreamWriter writer) throws XMLStreamException {
        writer.writeStartDocument("UTF-8", "1.0");
        writer.writeCharacters("\n");

        String targetNamespace = configuration.targetNamespace();
        writer.writeStartElement("xs", "schema", XML_SCHEMA_NAMESPACE_URI);
        writer.writeNamespace("xs", XML_SCHEMA_NAMESPACE_URI);
        if (targetNamespace != null && !targetNamespace.isBlank()) {
            // Declare the target namespace as the default so unprefixed references such as
            // type="TagType" resolve into it; without this the generated schema cannot be compiled.
            // With no target namespace the unprefixed references resolve into no namespace, where
            // TagType is likewise declared.
            writer.writeDefaultNamespace(targetNamespace);
            writer.writeAttribute("targetNamespace", targetNamespace);
            writer.writeAttribute("elementFormDefault", "qualified");
        }
        writer.writeCharacters("\n");

        generateSchemaTagType(writer);
        generateSchemaTags(writer);

        writer.writeEndElement();
        writer.writeCharacters("\n");
        writer.writeEndDocument();
    }

    /**
     * Writes a single element declaration for a tag.
     *
     * @param writer the XML stream writer to write the element declaration to
     * @param tagName the name of the tag element to declare
     * @throws XMLStreamException if an error occurs while writing
     */
    private void generateSchemaTagElement(XMLStreamWriter writer, String tagName) throws XMLStreamException {
        writer.writeCharacters("    ");
        writer.writeEmptyElement(XML_SCHEMA_NAMESPACE_URI, "element");
        writer.writeAttribute("name", tagName);
        writer.writeAttribute("type", "TagType");
        writer.writeCharacters("\n");
    }

    /**
     * Writes element declarations for all tags from the tag provider.
     *
     * @param writer the XML stream writer to write the element declarations to
     * @throws XMLStreamException if an error occurs while writing
     */
    private void generateSchemaTags(XMLStreamWriter writer) throws XMLStreamException {
        for (T tag : tagProvider.tags()) {
            String tagName = tagProvider.encode(tag);
            if (tagName != null) {
                generateSchemaTagElement(writer, tagName);
            }
        }
    }

    /**
     * Writes the {@code TagType} complex type definition to the schema.
     *
     * <p>
     * The generated type is a mixed content type extending {@code xs:string}, allowing tag elements to
     * contain text content.
     *
     * @param writer the XML stream writer to write the type definition to
     * @throws XMLStreamException if an error occurs while writing
     */
    private void generateSchemaTagType(XMLStreamWriter writer) throws XMLStreamException {
        writer.writeCharacters("    ");
        writer.writeStartElement(XML_SCHEMA_NAMESPACE_URI, "complexType");
        writer.writeAttribute("name", "TagType");
        writer.writeAttribute("mixed", "true");
        writer.writeCharacters("\n");

        writer.writeCharacters("        ");
        writer.writeStartElement(XML_SCHEMA_NAMESPACE_URI, "simpleContent");
        writer.writeCharacters("\n");

        writer.writeCharacters("            ");
        writer.writeEmptyElement(XML_SCHEMA_NAMESPACE_URI, "extension");
        writer.writeAttribute("base", "xs:string");
        writer.writeCharacters("\n");

        writer.writeCharacters("        ");
        writer.writeEndElement();
        writer.writeCharacters("\n");

        writer.writeCharacters("    ");
        writer.writeEndElement();
        writer.writeCharacters("\n\n");
    }

    /**
     * Wraps an untrusted input stream in a {@link SAXSource} backed by a parser that disables DTDs and
     * external entities.
     *
     * <p>
     * The validator parses through this reader, so {@code <!DOCTYPE>} declarations and external-entity
     * references in the document are blocked before they can resolve. This is the same
     * {@code disallow-doctype-decl} hardening {@code XPathFeatureExtractor.getXPathValues} applies; it
     * defends against DTD-based XXE and entity-expansion ("billion laughs") attacks. Setting the
     * feature on the {@link Validator} alone is not sufficient, because the JDK does not enforce it for
     * a {@link StreamSource}.
     *
     * @param input the untrusted input stream to read the document from
     * @return a SAX source backed by a hardened reader
     * @throws IllegalStateException if the hardened parser cannot be configured
     */
    private static SAXSource hardenedSource(InputStream input) {
        SAXParserFactory parserFactory = SAXParserFactory.newInstance();
        parserFactory.setNamespaceAware(true);
        try {
            parserFactory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            parserFactory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            parserFactory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            parserFactory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            XMLReader reader = parserFactory.newSAXParser().getXMLReader();
            return new SAXSource(reader, new InputSource(input));
        } catch (ParserConfigurationException | SAXException e) {
            throw new IllegalStateException("The XML parser could not be hardened: " + e.getMessage(), e);
        }
    }

    private static boolean holdsSecondEntryStart(FileChannel channel, long from) throws IOException {
        long last = findLastEntryStart(channel, channel.size());
        return last >= from && findLastEntryStart(channel, last) >= from;
    }

    private static boolean isAbsentOrEmpty(Path path) throws IOException {
        return !Files.exists(path) || Files.size(path) == 0;
    }

    /**
     * Loads the fixed structural grammar from the classpath, substituting the root element name when a
     * non-default root is configured.
     *
     * <p>
     * The static {@code training-data.xsd} declares the document root as
     * {@link XmlTrainingDataConfiguration#DEFAULT_ROOT_ELEMENT_NAME}. A custom root local name is
     * applied by a single in-memory substitution of that element declaration's {@code name} attribute,
     * so the resource stays the one source of truth for the grammar. The substitution requires the
     * default root declaration to appear exactly once; if the resource is reformatted so it no longer
     * matches, the substitution fails loudly rather than silently producing an invalid grammar.
     *
     * @param rootElementName the configured root element local name
     * @return the structural schema bytes, with the root declaration renamed if necessary
     * @throws IllegalStateException if the resource is missing, or does not contain exactly one default
     *         root element declaration to substitute
     * @throws UncheckedIOException if the resource cannot be read
     */
    private static byte[] loadStructuralSchema(String rootElementName) {
        byte[] schemaBytes;
        try (InputStream resource = XmlTrainingData.class.getResourceAsStream(STRUCTURAL_SCHEMA_RESOURCE)) {
            if (resource == null) {
                throw new IllegalStateException(
                        "The structural schema resource '" + STRUCTURAL_SCHEMA_RESOURCE
                                + "' was not found on the classpath."
                );
            }
            schemaBytes = resource.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "The structural schema resource '" + STRUCTURAL_SCHEMA_RESOURCE + "' could not be read: "
                            + e.getMessage(),
                    e
            );
        }

        if (XmlTrainingDataConfiguration.DEFAULT_ROOT_ELEMENT_NAME.equals(rootElementName)) {
            return schemaBytes;
        }
        String original = new String(schemaBytes, StandardCharsets.UTF_8);
        String target = "<xs:element name=\"" + XmlTrainingDataConfiguration.DEFAULT_ROOT_ELEMENT_NAME + "\">";
        int index = original.indexOf(target);
        if (index < 0 || index != original.lastIndexOf(target)) {
            throw new IllegalStateException(
                    "Expected exactly one root element declaration (" + target + ") in the structural schema "
                            + "resource '" + STRUCTURAL_SCHEMA_RESOURCE + "' but found "
                            + (index < 0 ? "none" : "more than one") + "; the resource may have been reformatted."
            );
        }
        String schema = original.substring(0, index) + "<xs:element name=\"" + rootElementName + "\">"
                + original.substring(index + target.length());
        return schema.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Returns the I/O failure that {@code exception} wraps.
     *
     * <p>
     * The reader reports a failed read and a badly encoded document the same way, as a nested
     * {@link IOException}. An encoding problem is a fault in the document, so it is not returned.
     *
     * @param exception the reader's failure
     * @return the I/O failure, or {@code null} if the document itself is at fault
     */
    private static @Nullable IOException nestedInputFailure(XMLStreamException exception) {
        Throwable nested = exception.getNestedException();
        if (nested instanceof IOException failure && !(failure instanceof CharConversionException)
                && !(failure instanceof UnsupportedEncodingException)) {
            return failure;
        }
        return null;
    }

    /**
     * Creates an {@link XMLInputFactory} hardened against DTD-based XXE and entity-expansion attacks.
     *
     * <p>
     * The reference StAX factory enables {@link XMLInputFactory#SUPPORT_DTD} and
     * {@link XMLInputFactory#IS_SUPPORTING_EXTERNAL_ENTITIES} by default, which lets a
     * {@code <!DOCTYPE>} with nested internal entities expand ("billion laughs") and external entities
     * resolve (XXE) while parsing untrusted training data. Setting {@code SUPPORT_DTD} to {@code false}
     * stops the parser from processing internal entity declarations — an entity reference then fails as
     * undeclared rather than expanding — and disabling external entities blocks XXE.
     *
     * <p>
     * The exact handling of a {@code <!DOCTYPE>} under {@code SUPPORT_DTD=false} is implementation-
     * specific: stricter StAX implementations reject it at reader creation, while the JDK reference
     * implementation surfaces it as a {@link XMLStreamConstants#DTD} event. To match the
     * {@code disallow-doctype-decl} posture {@link #hardenedSource(InputStream)} applies on the
     * validation path — rejecting <em>any</em> document carrying a DOCTYPE outright, regardless of
     * implementation — callers reject the {@code DTD} event explicitly while reading.
     *
     * @return a hardened StAX input factory
     */
    private static XMLInputFactory newHardenedInputFactory() {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return factory;
    }

    /**
     * Compiles the structural grammar and the generated tag vocabulary into a single validating schema.
     *
     * <p>
     * The tag schema is generated in memory by {@link #generateSchema(OutputStream)}, which enforces
     * the non-empty-tag precondition. Compiling both schemas together resolves the structural grammar's
     * strict namespaced-tag wildcard against the tag schema's global element declarations without an
     * {@code xs:import}. The no-namespace tag wildcard is lax, so undeclared no-namespace tags are
     * permitted (an open vocabulary) rather than rejected.
     *
     * @return a schema that validates a document against both the structure and the tag vocabulary
     * @throws EmptyTagSetException if the tag set is empty
     * @throws SchemaCompilationException if either schema cannot be compiled
     */
    private Schema newValidationSchema() {
        ByteArrayOutputStream tagSchemaBuffer = new ByteArrayOutputStream();
        generateSchema(tagSchemaBuffer);
        byte[] structuralSchema = loadStructuralSchema(configuration.rootElementName());

        SchemaFactory schemaFactory = SchemaFactory.newInstance(XML_SCHEMA_NAMESPACE_URI);
        try {
            schemaFactory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            schemaFactory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            schemaFactory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        } catch (SAXException e) {
            throw new IllegalStateException("The schema factory could not be hardened: " + e.getMessage(), e);
        }
        Source[] sources = {new StreamSource(new ByteArrayInputStream(structuralSchema)),
                        new StreamSource(new ByteArrayInputStream(tagSchemaBuffer.toByteArray()))};
        try {
            return schemaFactory.newSchema(sources);
        } catch (SAXException e) {
            throw new SchemaCompilationException(
                    "The training data schema could not be compiled: " + e.getMessage(),
                    e
            );
        }
    }

    /**
     * Returns the start of a document followed by its provenance header.
     *
     * <p>
     * The header is rendered in memory, so a failure happens before any output is touched.
     *
     * @param provenance the header to render
     * @return the UTF-8 bytes of the prolog, root opening tag, and header
     * @throws IOException if the header cannot be rendered
     */
    private byte[] openDocumentWithHeader(Provenance provenance) throws IOException {
        Objects.requireNonNull(provenance, "provenance may not be null");
        ByteArrayOutputStream document = new ByteArrayOutputStream();
        document.write(openDocumentBytes);
        try {
            XMLStreamWriter writer = XMLOutputFactory.newInstance().createXMLStreamWriter(document, "UTF-8");
            writer.setPrefix("crf", CRF_SCHEMA_NAMESPACE_URI);
            XmlProvenance.writeProvenance(writer, provenance);
            writer.close();
        } catch (XMLStreamException e) {
            throw new IOException("Failed to write the provenance header.", e);
        }
        return document.toByteArray();
    }

    /**
     * Creates or truncates a file and opens a writer that starts it with the prolog and root opening
     * tag.
     *
     * @param output the path of the file
     * @return a writer that owns the file's stream
     * @throws IOException if the file cannot be opened or written
     */
    private TrainingEntryWriter<T> openNewFile(Path output) throws IOException {
        OutputStream stream = Files.newOutputStream(
                output,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING
        );
        return openWriterClosingOnFailure(stream, openDocumentBytes);
    }

    /**
     * Wraps a freshly opened stream in a {@link StreamEntryWriter}, optionally writing a prolog first,
     * and closes the stream if either step fails.
     *
     * <p>
     * The returned writer takes ownership of the stream, so try-with-resources cannot be used at the
     * call site — closing the stream would defeat the purpose of returning it. If writing the prolog or
     * constructing the writer throws, this method closes the stream itself (suppressing any close error
     * onto the original failure) so the file handle is not leaked.
     *
     * @param stream the freshly opened stream that the writer will own
     * @param prolog bytes to write before constructing the writer, or {@code null} to skip
     * @return a writer that owns the stream
     * @throws IOException if writing the prolog or constructing the writer fails
     */
    private TrainingEntryWriter<T> openWriterClosingOnFailure(OutputStream stream, byte @Nullable [] prolog)
            throws IOException {
        try {
            if (prolog != null) {
                stream.write(prolog);
            }
            return new StreamEntryWriter<>(tagProvider, stream, closeTagBytes);
        } catch (Throwable failure) {
            try {
                stream.close();
            } catch (IOException suppressed) {
                failure.addSuppressed(suppressed);
            }
            throw failure;
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * The document is parsed with DTDs and external entities disabled, so a {@code <!DOCTYPE>}
     * declaration is rejected and DTD-based XXE and entity expansion ("billion laughs") attacks in
     * untrusted input cannot resolve.
     *
     * <p>
     * When {@link TagProvider#tags()} is non-empty, every token must sit under a listed tag. The check
     * runs as the returned stream reaches each sequence.
     *
     * <p>
     * A {@code <crf:SkippedSequence>} element becomes an untagged entry that holds its text verbatim.
     *
     * @throws InvalidTrainingDataException if the document is not well-formed XML, carries a
     *         {@code DOCTYPE} declaration, has a token under an unlisted tag, or has an element inside
     *         a {@code <crf:SkippedSequence>}, from this call or from the returned stream
     * @throws UncheckedIOException if the document cannot be read, from this call or from the returned
     *         stream
     */
    @Override
    public Stream<TrainingEntry<T>> readEntries(InputStream input) {
        XMLInputFactory factory = newHardenedInputFactory();

        try {
            XMLStreamReader reader = factory.createXMLStreamReader(input);
            Iterator<TrainingEntry<T>> iterator = new EntryIterator<>(tagProvider, reader);
            Spliterator<TrainingEntry<T>> spliterator = Spliterators
                    .spliteratorUnknownSize(iterator, Spliterator.ORDERED | Spliterator.NONNULL);
            return StreamSupport.stream(spliterator, false).onClose(() -> closeReader(reader));
        } catch (XMLStreamException e) {
            throw readFailure(e);
        }
    }

    /**
     * Translates a reader's failure into the exception to throw for it.
     *
     * @param exception the reader's failure
     * @return an {@link UncheckedIOException} for a failed read, and otherwise an
     *         {@link InvalidTrainingDataException}
     */
    private static RuntimeException readFailure(XMLStreamException exception) {
        IOException inputFailure = nestedInputFailure(exception);
        if (inputFailure != null) {
            return new UncheckedIOException(
                    "Could not read the training data: " + inputFailure.getMessage(),
                    inputFailure
            );
        }
        // The JDK puts a line break before "Message:", which would split the CLI's one-line error.
        String message = Objects.requireNonNullElse(exception.getMessage(), "unknown error").replace('\n', ' ');
        return new InvalidTrainingDataException("The training data is not well-formed XML: " + message, exception);
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * The header must be the root's first child, and the document must be complete through its root
     * close tag. The header's elements are matched by local name in any namespace. The order of its
     * children is left to {@link #validate(InputStream)} to check.
     *
     * <p>
     * The whole document is read, so the cost grows with its size. A file that an interrupted session
     * left without its root close tag is rejected until {@link #recover(Path)} has completed it.
     *
     * <p>
     * The document is parsed with DTDs and external entities disabled, so a {@code <!DOCTYPE>}
     * declaration is rejected.
     *
     * @throws InvalidTrainingDataException if the document is not well-formed XML through its root
     *         close tag, carries a {@code DOCTYPE} declaration, has a header that is misplaced or
     *         repeated, or has a header with an unknown or duplicate element, a source without a name,
     *         an element nested in a text value, an unparseable date, stray text, an unexpected
     *         attribute, or a character that XML 1.0 does not allow
     * @throws UncheckedIOException if the document cannot be read
     */
    @Override
    public Optional<Provenance> readProvenance(InputStream input) {
        try {
            XMLStreamReader reader = newHardenedInputFactory().createXMLStreamReader(input);
            try {
                int event = reader.next();
                while (event != XMLStreamConstants.START_ELEMENT) {
                    if (event == XMLStreamConstants.DTD) {
                        throw new InvalidTrainingDataException(DOCTYPE_REJECTED_MESSAGE);
                    }
                    event = reader.next();
                }
                if (!XmlProvenance.nextChildElement(reader)) {
                    return Optional.empty();
                }
                boolean hasHeader = PROVENANCE_ELEMENT_NAME.equals(reader.getLocalName());
                Optional<Provenance> header = hasHeader ? Optional.of(XmlProvenance.parseProvenance(reader))
                        : Optional.empty();
                XmlProvenance.checkNoLaterHeader(reader, hasHeader);
                return header;
            } finally {
                closeReader(reader);
            }
        } catch (XMLStreamException e) {
            throw readFailure(e);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * A failed read surfaces as an {@link UncheckedIOException}, so this method declares no checked
     * exception.
     *
     * @throws InvalidTrainingDataException if the document is not well-formed XML, carries a
     *         {@code DOCTYPE} declaration, has a token under an unlisted tag, or has an element inside
     *         a {@code <crf:SkippedSequence>}, from this call or from the returned stream
     * @throws UncheckedIOException if the document cannot be read, from this call or from the returned
     *         stream
     */
    @Override
    public Stream<TrainingSequence<T>> readSequences(InputStream input) {
        return readEntries(input).flatMap(entry -> entry.sequence().stream());
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * An unfinished file is cut after its last whole {@code <crf:Sequence>} or
     * {@code <crf:SkippedSequence>}, or else after its header or its root's opening tag, and the root
     * close tag is written there. A file cut inside its {@code <crf:Provenance>} header is rejected,
     * because it holds no entries and recovering it would drop the header. A file cut inside its root's
     * opening tag is rejected too. So is a file whose part to be cut holds the root close tag or more
     * than one entry, since a killed run leaves at most one partly written entry there.
     *
     * <p>
     * The document is parsed with DTDs and external entities disabled, so a {@code <!DOCTYPE>}
     * declaration is rejected.
     *
     * @throws InvalidTrainingDataException if the root is not the configured one, the file carries a
     *         {@code DOCTYPE} declaration, or it is damaged somewhere other than its unfinished end
     */
    @Override
    public void recover(Path output) throws IOException {
        if (isAbsentOrEmpty(output)) {
            return;
        }
        validateAppendable(output, configuration.rootElementName());

        DocumentScan found;
        try (InputStream input = Files.newInputStream(output)) {
            found = scanDocument(input);
        }
        XMLStreamException damage = found.damage();
        if (damage == null) {
            return;
        }

        ByteArrayOutputStream ending = new ByteArrayOutputStream();
        ending.write('\n');
        ending.write(closeTagBytes);
        try (FileChannel channel = FileChannel.open(output, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            long length = findRecoveryOffset(output, channel);
            // A killed run leaves no root close tag past the cut, and at most one partly written entry.
            if (length < 0 || findLastOffset(channel, closeTagNeedle, channel.size()) >= length
                    || holdsSecondEntryStart(channel, length)) {
                throw appendFailure(output, damage);
            }
            // Read what the file would become before changing it. The count catches a whole entry past
            // the cut that is written in a form the search does not know, such as <crf:SkippedSequence/>.
            try (InputStream completed = new SequenceInputStream(
                    new LengthLimitedInputStream(Files.newInputStream(output), length),
                    new ByteArrayInputStream(ending.toByteArray())
            )) {
                DocumentScan recovered = scanDocument(completed);
                if (recovered.damage() != null || recovered.wholeEntries() < found.wholeEntries()) {
                    throw appendFailure(output, damage);
                }
            }
            // A kill between these two steps leaves a file that can be recovered again.
            channel.truncate(length);
            ByteBuffer buffer = ByteBuffer.wrap(ending.toByteArray());
            while (buffer.hasRemaining()) {
                channel.write(buffer, length + buffer.position());
            }
        }
    }

    /**
     * Reads a whole document, counting its entries, to find out whether it is complete.
     *
     * @param input the document
     * @return the whole entries read, and the failure that stopped the reading if there was one
     * @throws IOException if the document cannot be read
     */
    private static DocumentScan scanDocument(InputStream input) throws IOException {
        int depth = 0;
        int wholeEntries = 0;
        try {
            XMLStreamReader reader = newHardenedInputFactory().createXMLStreamReader(input);
            try {
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        depth++;
                    } else if (event == XMLStreamConstants.END_ELEMENT) {
                        String localName = reader.getLocalName();
                        if (depth == 2 && (SEQUENCE_ELEMENT_NAME.equals(localName)
                                || SKIPPED_SEQUENCE_ELEMENT_NAME.equals(localName))) {
                            wholeEntries++;
                        }
                        depth--;
                    }
                }
            } finally {
                closeReader(reader);
            }
        } catch (XMLStreamException e) {
            IOException inputFailure = nestedInputFailure(e);
            if (inputFailure != null) {
                throw inputFailure;
            }
            return new DocumentScan(wholeEntries, e);
        }
        return new DocumentScan(wholeEntries, null);
    }

    private TrainingEntryWriter<T> startDocument(OutputStream output, byte[] prolog) throws IOException {
        output.write(prolog);
        return new StreamEntryWriter<>(tagProvider, output, closeTagBytes);
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * The document is parsed with DTDs and external entities disabled, so DTD-based XXE and entity
     * expansion ("billion laughs") attacks in untrusted input cannot resolve.
     *
     * <p>
     * Tag elements validate against the generated tag vocabulary, which follows the configured
     * {@link XmlTrainingDataConfiguration#targetNamespace() target namespace}: with a target namespace
     * the tags are declared in it (and the writer declares it as the document default); with none they
     * are declared in no namespace, matching the bare tag elements the writer emits by default. A
     * document whose tags sit in a different namespace than the instance is configured for does not
     * validate.
     *
     * @throws EmptyTagSetException if the tag set is empty
     * @throws InvalidTrainingDataException if the document is invalid
     * @throws SchemaCompilationException if the schema cannot be compiled
     * @throws UncheckedIOException if the document cannot be read
     */
    @Override
    public void validate(InputStream input) {
        Schema schema = validationSchema();
        CollectingErrorHandler errorHandler = new CollectingErrorHandler();
        Validator validator = schema.newValidator();
        try {
            validator.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            validator.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            validator.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        } catch (SAXException e) {
            throw new IllegalStateException("The validator could not be hardened: " + e.getMessage(), e);
        }
        validator.setErrorHandler(errorHandler);
        try {
            validator.validate(hardenedSource(input));
        } catch (SAXException e) {
            errorHandler.recordFatal(e);
        } catch (UnsupportedEncodingException e) {
            // The message of an UnsupportedEncodingException is only the encoding name.
            throw new InvalidTrainingDataException(
                    "The training data declares an unsupported encoding: " + e.getMessage(),
                    e
            );
        } catch (CharConversionException e) {
            throw new InvalidTrainingDataException("The training data is not well-formed XML: " + e.getMessage(), e);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the training data: " + e.getMessage(), e);
        }
        errorHandler.throwIfInvalid();
    }

    /**
     * Validates that the file's first start element matches the configured root local name in the CRF
     * schema namespace.
     *
     * <p>
     * Content past the first start element is not inspected, so a file whose tail is missing or
     * truncated passes. {@link #recover(Path)} checks the rest.
     *
     * <p>
     * The file is parsed with DTDs and external entities disabled, so a {@code <!DOCTYPE>} declaration
     * is rejected before any DTD-based XXE or entity-expansion ("billion laughs") attack can resolve.
     *
     * @param path the file path to validate, also used in error messages
     * @param rootElementName the expected root element local name
     * @throws IOException if the file cannot be read
     * @throws InvalidTrainingDataException if the file is malformed before reaching a start element,
     *         carries a DOCTYPE declaration, contains no start element, or has an unexpected root
     *         element
     */
    private static void validateAppendable(Path path, String rootElementName) throws IOException {
        XMLInputFactory factory = newHardenedInputFactory();
        try (InputStream input = Files.newInputStream(path)) {
            XMLStreamReader reader;
            try {
                reader = factory.createXMLStreamReader(input);
            } catch (XMLStreamException e) {
                throw appendFailure(path, e);
            }
            try {
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.DTD) {
                        throw new InvalidTrainingDataException(
                                "Cannot append to '" + path + "': DOCTYPE declarations are not allowed."
                        );
                    }
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        String namespace = reader.getNamespaceURI();
                        String localName = reader.getLocalName();
                        if (!CRF_SCHEMA_NAMESPACE_URI.equals(namespace) || !rootElementName.equals(localName)) {
                            String namespacePart = (namespace == null || namespace.isEmpty()) ? ""
                                    : "{" + namespace + "}";
                            throw new InvalidTrainingDataException(
                                    "Cannot append to '" + path + "': expected root <crf:" + rootElementName
                                            + "> in namespace '" + CRF_SCHEMA_NAMESPACE_URI + "' but found <"
                                            + namespacePart + localName + ">."
                            );
                        }
                        return;
                    }
                }
                throw new InvalidTrainingDataException("Cannot append to '" + path + "': no root element found.");
            } catch (XMLStreamException e) {
                throw appendFailure(path, e);
            } finally {
                try {
                    reader.close();
                } catch (XMLStreamException ignored) {
                    // Close failures during validation are not actionable.
                }
            }
        }
    }

    /**
     * Returns the compiled validation schema, computing and caching it on first use.
     *
     * <p>
     * The compiled {@link Schema} is immutable, thread-safe, and depends only on the {@code final}
     * configuration and tag provider, so it is computed once via {@link #newValidationSchema()} and
     * reused across calls. Double-checked locking on the {@code volatile} field guards concurrent first
     * access.
     *
     * @return the schema that validates documents against the structure and the tag vocabulary
     * @throws EmptyTagSetException if the tag set is empty
     * @throws SchemaCompilationException if either schema cannot be compiled
     */
    private Schema validationSchema() {
        Schema schema = validationSchema;
        if (schema == null) {
            synchronized (this) {
                schema = validationSchema;
                if (schema == null) {
                    schema = newValidationSchema();
                    validationSchema = schema;
                }
            }
        }
        return schema;
    }

    /**
     * Opens a single-pass training entry writer to the given output stream.
     *
     * <p>
     * The XML prolog and the configured root opening element are written immediately; each call to
     * {@link TrainingEntryWriter#write(TrainingEntry)} appends a {@code <crf:Sequence>} or
     * {@code <crf:SkippedSequence>} element. The matching root close tag is written when
     * {@link TrainingEntryWriter#close()} is invoked.
     *
     * <p>
     * The output is a valid XML document only after {@code close()} returns.
     *
     * <p>
     * The returned writer's {@link TrainingEntryWriter#write(TrainingEntry) write} throws
     * {@link InvalidTrainingDataException} for an empty token or text that XML 1.0 does not allow, and
     * writes none of that entry.
     *
     * @param output the output stream to write training data to
     * @return a single-pass training entry writer
     * @throws IOException if writing the document prolog or root element fails
     */
    @Override
    public TrainingEntryWriter<T> writer(OutputStream output) throws IOException {
        return startDocument(output, openDocumentBytes);
    }

    /**
     * Opens a single-pass training entry writer whose document starts with a provenance header.
     *
     * <p>
     * This writes as {@link #writer(OutputStream)} does, with the {@code <crf:Provenance>} element
     * ahead of the first entry. Values that are {@code null} are omitted from the header.
     *
     * <p>
     * The returned writer's {@link TrainingEntryWriter#write(TrainingEntry) write} throws
     * {@link InvalidTrainingDataException} for an empty token or text that XML 1.0 does not allow, and
     * writes none of that entry.
     *
     * @param output the output stream to write training data to
     * @param provenance the header to write
     * @return a single-pass training entry writer
     * @throws IOException if writing the document prolog, root element, or header fails
     * @throws NullPointerException if provenance is null
     */
    @Override
    public TrainingEntryWriter<T> writer(OutputStream output, Provenance provenance) throws IOException {
        return startDocument(output, openDocumentWithHeader(provenance));
    }
}
