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
import static org.coordinatekit.crf.core.io.XmlTrainingData.SEQUENCE_ELEMENT_NAME;
import static org.coordinatekit.crf.core.io.XmlTrainingData.SKIPPED_SEQUENCE_ELEMENT_NAME;
import static org.coordinatekit.crf.core.io.XmlTrainingData.closeReader;
import static org.coordinatekit.crf.core.io.XmlTrainingData.isAbsentOrEmpty;
import static org.coordinatekit.crf.core.io.XmlTrainingData.nestedInputFailure;
import static org.coordinatekit.crf.core.io.XmlTrainingData.newHardenedInputFactory;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import javax.xml.stream.Location;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

/**
 * Completes a training data file that was left unfinished, such as by a JVM that died while
 * appending to it.
 *
 * <p>
 * {@link XmlTrainingData} decides how a document is written and passes in the bytes that open and
 * close it. A file is cut back to the last point that can be closed, and is changed only after the
 * result has been read.
 */
@NullMarked
final class XmlRecovery {
    /**
     * What reading a document from start to end found.
     *
     * @param wholeEntries the number of entries whose end tag was reached
     * @param damage the failure that stopped the reading, or {@code null} if the document is complete
     */
    private record DocumentScan(int wholeEntries, @Nullable XMLStreamException damage) {}

    /**
     * The first bytes of a stream, up to a fixed length.
     */
    static final class LengthLimitedInputStream extends InputStream {
        private final InputStream input;
        private long remaining;

        LengthLimitedInputStream(InputStream input, long length) {
            this.input = input;
            this.remaining = length;
        }

        @Override
        public void close() throws IOException {
            input.close();
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int next = input.read();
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
            int count = input.read(buffer, offset, (int) Math.min(length, remaining));
            if (count > 0) {
                remaining -= count;
            }
            return count;
        }
    }

    private final byte[] closeTagBytes;
    private final byte[] closeTagNeedle;
    private final byte[] openDocumentBytes;
    private final String rootElementName;

    /**
     * Constructs a recovery for documents with the given root.
     *
     * @param rootElementName the root element local name
     * @param openDocumentBytes the XML declaration and the root's opening tag, ending in a newline
     * @param closeTagBytes the root's close tag, ending in a newline
     */
    XmlRecovery(String rootElementName, byte[] openDocumentBytes, byte[] closeTagBytes) {
        this.closeTagBytes = closeTagBytes;
        this.closeTagNeedle = crfCloseTag(rootElementName);
        this.openDocumentBytes = openDocumentBytes;
        this.rootElementName = rootElementName;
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
     * The tag is found only as {@link XmlTrainingData} writes it. Cutting a file there must lose
     * nothing but a partly written entry, so the tag counts only when what follows it, after whitespace
     * and NUL bytes, is nothing or the start of an entry. Anything else, such as a comment or a header
     * under another prefix, leaves the file with no such tag.
     *
     * @param channel a readable channel on the file, left open with its position moved
     * @return the byte offset just past the root's opening tag, or {@code -1} if the file cannot be cut
     *         there
     * @throws IOException if the file cannot be read
     */
    private long findEndOfRootTag(FileChannel channel) throws IOException {
        // openDocumentBytes ends with a newline, which a killed run may not have written.
        byte[] rootTag = Arrays.copyOf(openDocumentBytes, openDocumentBytes.length - 1);
        channel.position(0);
        // Not closed, because closing the stream would close the channel.
        InputStream input = new BufferedInputStream(Channels.newInputStream(channel));
        if (!Arrays.equals(input.readNBytes(rootTag.length), rootTag)) {
            return -1;
        }
        // A power loss can leave NUL bytes where written text should be.
        int next;
        do {
            input.mark(1);
            next = input.read();
        } while (next == 0 || isXmlWhitespace(next));
        input.reset();
        int longestStartLength = ("<crf:" + SKIPPED_SEQUENCE_ELEMENT_NAME).length();
        String rest = new String(input.readNBytes(longestStartLength), StandardCharsets.UTF_8);
        int nul = rest.indexOf('\0');
        String written = nul < 0 ? rest : rest.substring(0, nul);
        boolean safeToCut = written.isEmpty() || startsEntry(written, SEQUENCE_ELEMENT_NAME)
                || startsEntry(written, SKIPPED_SEQUENCE_ELEMENT_NAME);
        return safeToCut ? rootTag.length : -1;
    }

    /**
     * Locates the root close tag that ends a file, which only whitespace may follow.
     *
     * @param channel a readable channel on the file, left open with its position moved
     * @return the byte offset where the close tag begins, or {@code -1} if the file does not end with
     *         it
     * @throws IOException if reading from the channel fails
     */
    long findFinalRootCloseTag(FileChannel channel) throws IOException {
        long offset = findRootCloseTag(channel);
        if (offset < 0) {
            return -1;
        }
        channel.position(offset + closeTagNeedle.length);
        // Not closed, because closing the stream would close the channel.
        InputStream input = new BufferedInputStream(Channels.newInputStream(channel));
        int next = input.read();
        while (isXmlWhitespace(next)) {
            next = input.read();
        }
        return next < 0 ? offset : -1;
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
     * @param channel a readable channel on the file being recovered
     * @return the number of bytes to keep, or {@code -1} if there is nowhere to cut
     * @throws IOException if the file cannot be read
     */
    private long findRecoveryOffset(FileChannel channel) throws IOException {
        long entryEnd = Math.max(
                findEndOfLast(channel, SEQUENCE_ELEMENT_NAME),
                findEndOfLast(channel, SKIPPED_SEQUENCE_ELEMENT_NAME)
        );
        if (entryEnd >= 0) {
            return entryEnd;
        }
        long headerEnd = findEndOfLast(channel, PROVENANCE_ELEMENT_NAME);
        return headerEnd >= 0 ? headerEnd : findEndOfRootTag(channel);
    }

    /**
     * Locates the last root close tag in a file.
     *
     * @param channel a readable channel on the file
     * @return the byte offset where the close tag begins, or {@code -1} if there is none
     * @throws IOException if reading from the channel fails
     */
    private long findRootCloseTag(FileChannel channel) throws IOException {
        return findLastOffset(channel, closeTagNeedle, channel.size());
    }

    private static boolean holdsSecondEntryStart(FileChannel channel, long from) throws IOException {
        long last = findLastEntryStart(channel, channel.size());
        return last >= from && findLastEntryStart(channel, last) >= from;
    }

    private static boolean isXmlWhitespace(int character) {
        return character == ' ' || character == '\t' || character == '\r' || character == '\n';
    }

    /**
     * Completes an unfinished file, as {@link XmlTrainingData#recover(Path)} describes. A missing,
     * empty, or complete file is left as it is.
     *
     * @param output the path of the training data file
     * @throws IOException if the file cannot be read or written
     * @throws InvalidTrainingDataException if the file cannot be recovered
     */
    void recover(Path output) throws IOException {
        if (isAbsentOrEmpty(output)) {
            return;
        }
        validateAppendable(output);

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
            long length = findRecoveryOffset(channel);
            // A killed run leaves no root close tag past the cut, and at most one partly written entry.
            if (length < 0 || findRootCloseTag(channel) >= length || holdsSecondEntryStart(channel, length)) {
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
     * Refuses a file in an encoding other than the one entries are written in.
     *
     * @param path the file being checked, used in the error message
     * @param reader a reader positioned at the start of the file
     * @throws InvalidTrainingDataException if the declared or detected encoding is not UTF-8
     */
    private static void requireUtf8(Path path, XMLStreamReader reader) {
        String utf8 = StandardCharsets.UTF_8.name();
        @Nullable
        String declared = reader.getCharacterEncodingScheme();
        @Nullable
        String encoding = declared == null || utf8.equalsIgnoreCase(declared) ? reader.getEncoding() : declared;
        if (encoding != null && !utf8.equalsIgnoreCase(encoding)) {
            throw new InvalidTrainingDataException(
                    "Cannot append to '" + path + "': it is encoded in " + encoding
                            + ", and entries are written in UTF-8."
            );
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

    /**
     * Whether text is the opening tag of an entry with anything after it, or a part of that tag too
     * long to be the start of anything but an entry.
     */
    private static boolean startsEntry(String text, String elementName) {
        String openingTag = "<crf:" + elementName;
        return text.startsWith(openingTag) || (text.length() > "<crf:".length() && openingTag.startsWith(text));
    }

    /**
     * Validates that the file is encoded in UTF-8 and that its first start element matches the
     * configured root local name in the CRF schema namespace.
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
     * @throws IOException if the file cannot be read
     * @throws InvalidTrainingDataException if the file is malformed before reaching a start element, is
     *         not encoded in UTF-8, carries a DOCTYPE declaration, contains no start element, or has an
     *         unexpected root element
     */
    private void validateAppendable(Path path) throws IOException {
        XMLInputFactory factory = newHardenedInputFactory();
        try (InputStream input = Files.newInputStream(path)) {
            XMLStreamReader reader;
            try {
                reader = factory.createXMLStreamReader(input);
            } catch (XMLStreamException e) {
                throw appendFailure(path, e);
            }
            try {
                requireUtf8(path, reader);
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
}
