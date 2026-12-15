/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.component.pdf;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

/**
 * Handles pdf component configuration values.
 */
@UriParams
public class PdfConfiguration {
    private static final Map<String, PDRectangle> PAGE_MAP = new LinkedHashMap<>();

    static {
        PAGE_MAP.put("LETTER", PDRectangle.LETTER);
        PAGE_MAP.put("LEGAL", PDRectangle.LEGAL);
        PAGE_MAP.put("A0", PDRectangle.A0);
        PAGE_MAP.put("A1", PDRectangle.A1);
        PAGE_MAP.put("A2", PDRectangle.A2);
        PAGE_MAP.put("A3", PDRectangle.A3);
        PAGE_MAP.put("A4", PDRectangle.A4);
        PAGE_MAP.put("A5", PDRectangle.A5);
        PAGE_MAP.put("A6", PDRectangle.A6);
    }

    // the names before the catalog values, such as PAGE_SIZE_A4, which are still accepted
    private static final String OLD_PAGE_SIZE_PREFIX = "PAGE_SIZE_";

    @UriPath(description = "The operation to perform: create writes the text of the message body to a new PDF document;"
                           + " append writes the text of the message body on new pages at the end of the PDF document of"
                           + " the CamelPdfDocument header; extractText extracts the text of the PDF document in the"
                           + " message body with the PDFBox PDFTextStripper; merge merges the PDF files of the"
                           + " CamelPdfFilesToMerge header into one document.")
    @Metadata(required = true)
    private PdfOperation operation;
    @UriParam(defaultValue = "20",
              description = "The top margin of each page, in PDF points (1/72 inch), for the create and append operations:"
                            + " the baseline of the first line of a page is at this distance below the top edge of the page.")
    private int marginTop = 20;
    @UriParam(defaultValue = "20",
              description = "The bottom margin of each page, in PDF points (1/72 inch), for the create and append"
                            + " operations: the text continues on a new page when the baseline of the next line would be"
                            + " closer than this distance to the bottom edge of the page.")
    private int marginBottom = 20;
    @UriParam(defaultValue = "20",
              description = "The left margin of each page, in PDF points (1/72 inch), for the create and append"
                            + " operations: the lines start at this distance from the left edge of the page.")
    private int marginLeft = 20;
    @UriParam(defaultValue = "40",
              description = "The right margin of each page, in PDF points (1/72 inch), for the create and append"
                            + " operations. Only textProcessingFactory=autoFormatting uses it, to wrap the lines within"
                            + " the page width minus the left and right margins (at least 20 points must remain, or the"
                            + " operation fails); with lineTermination a long line runs past the right margin.")
    private int marginRight = 40;
    @UriParam(defaultValue = "14",
              description = "The font size, in PDF points (1/72 inch), of the text that the create and append operations"
                            + " write. The space between lines is twice the height of the bounding box of the font at this"
                            + " size.")
    private float fontSize = 14;
    @UriParam(defaultValue = "A4", enums = "LETTER,LEGAL,A0,A1,A2,A3,A4,A5,A6",
              description = "The size of the pages that the create and append operations add, in portrait orientation:"
                            + " a PDFBox PDRectangle of LETTER (8.5 x 11 inch), LEGAL (8.5 x 14 inch) or the ISO sizes"
                            + " A0 to A6. The value is case-insensitive, and the older names with the PAGE_SIZE_ prefix,"
                            + " such as PAGE_SIZE_A4, are also accepted. An unknown value fails when the endpoint is"
                            + " created.")
    private String pageSize = "A4";
    @UriParam(defaultValue = "HELVETICA", enums = "COURIER,COURIER_BOLD,COURIER_OBLIQUE,COURIER_BOLD_OBLIQUE,"
                                                  + "HELVETICA,HELVETICA_BOLD,HELVETICA_OBLIQUE,HELVETICA_BOLD_OBLIQUE,"
                                                  + "TIMES_ROMAN,TIMES_BOLD,TIMES_ITALIC,TIMES_BOLD_ITALIC,"
                                                  + "SYMBOL,ZAPF_DINGBATS",
              description = "The font to write the text with, for the create and append operations: one of the 14"
                            + " standard Type 1 fonts of PDF (the PDFBox Standard14Fonts), which are not embedded in the"
                            + " document. The value is case-sensitive. All of them except SYMBOL and ZAPF_DINGBATS use"
                            + " WinAnsiEncoding (Windows-1252), which has the Western European Latin characters only, not"
                            + " for example Polish, Cyrillic, Greek or Chinese characters; SYMBOL has Greek letters and"
                            + " mathematical symbols but no Latin letters, and ZAPF_DINGBATS has dingbats. A character that"
                            + " the font does not have fails the operation: to write it, use the fontFile option, which"
                            + " replaces this option when it is set.")
    private String font = "HELVETICA";
    @UriParam(description = "A TrueType font file to write the text with, for the create and append operations, instead"
                            + " of the standard font of the font option. Use it to write characters that the standard"
                            + " fonts do not have, such as Cyrillic, Greek or Chinese. The value is a resource URI, which"
                            + " can be prefixed with classpath: (the default), file:, http: or https:. The file is loaded"
                            + " once, when the endpoint is created, which fails when the file is missing or is not a font"
                            + " that PDFBox can load as a PDType0Font, such as an OpenType font with CFF outlines (most"
                            + " .otf files) or a font collection (.ttc). Only the characters that are written are"
                            + " embedded in the PDF document (a font subset).")
    @Metadata(supportFileReference = true)
    private String fontFile;
    // the content of fontFile, loaded when the endpoint is initialized
    private byte[] fontFileContent;
    @UriParam(defaultValue = "lineTermination",
              description = "How the create and append operations lay out the text of the message body. lineTermination"
                            + " writes each line of the text (ending at \\r\\n, \\r or \\n) as one line of the page,"
                            + " without wrapping, so a line that is longer than the page runs past its right edge; a tab is"
                            + " written as four spaces and other control characters are left out. autoFormatting splits the"
                            + " text into words at whitespace (so the line breaks of the text are not kept), and fills each"
                            + " line with as many words as fit between the left and right margins; a word that is longer"
                            + " than a line is broken across lines. Both start a new page when the bottom margin is"
                            + " reached.")
    private TextProcessingFactory textProcessingFactory = TextProcessingFactory.lineTermination;

    public PdfOperation getOperation() {
        return operation;
    }

    /**
     * The operation to perform: create writes the text of the message body to a new PDF document; append writes the
     * text of the message body on new pages at the end of the PDF document of the CamelPdfDocument header; extractText
     * extracts the text of the PDF document in the message body with the PDFBox PDFTextStripper; merge merges the PDF
     * files of the CamelPdfFilesToMerge header into one document.
     */
    public void setOperation(String operation) {
        this.operation = PdfOperation.valueOf(operation);
    }

    /**
     * The operation to perform: create writes the text of the message body to a new PDF document; append writes the
     * text of the message body on new pages at the end of the PDF document of the CamelPdfDocument header; extractText
     * extracts the text of the PDF document in the message body with the PDFBox PDFTextStripper; merge merges the PDF
     * files of the CamelPdfFilesToMerge header into one document.
     */
    public void setOperation(PdfOperation operation) {
        this.operation = operation;
    }

    public int getMarginTop() {
        return marginTop;
    }

    /**
     * The top margin of each page, in PDF points (1/72 inch), for the create and append operations: the baseline of the
     * first line of a page is at this distance below the top edge of the page.
     */
    public void setMarginTop(int marginTop) {
        this.marginTop = marginTop;
    }

    public int getMarginBottom() {
        return marginBottom;
    }

    /**
     * The bottom margin of each page, in PDF points (1/72 inch), for the create and append operations: the text
     * continues on a new page when the baseline of the next line would be closer than this distance to the bottom edge
     * of the page.
     */
    public void setMarginBottom(int marginBottom) {
        this.marginBottom = marginBottom;
    }

    public int getMarginLeft() {
        return marginLeft;
    }

    /**
     * The left margin of each page, in PDF points (1/72 inch), for the create and append operations: the lines start at
     * this distance from the left edge of the page.
     */
    public void setMarginLeft(int marginLeft) {
        this.marginLeft = marginLeft;
    }

    public int getMarginRight() {
        return marginRight;
    }

    /**
     * The right margin of each page, in PDF points (1/72 inch), for the create and append operations. Only
     * textProcessingFactory=autoFormatting uses it, to wrap the lines within the page width minus the left and right
     * margins (at least 20 points must remain, or the operation fails); with lineTermination a long line runs past the
     * right margin.
     */
    public void setMarginRight(int marginRight) {
        this.marginRight = marginRight;
    }

    public float getFontSize() {
        return fontSize;
    }

    /**
     * The font size, in PDF points (1/72 inch), of the text that the create and append operations write. The space
     * between lines is twice the height of the bounding box of the font at this size.
     */
    public void setFontSize(float fontSize) {
        this.fontSize = fontSize;
    }

    public PDRectangle getPageSize() {
        return toPageSize(pageSize);
    }

    /**
     * The size of the pages that the create and append operations add, in portrait orientation: a PDFBox PDRectangle of
     * LETTER (8.5 x 11 inch), LEGAL (8.5 x 14 inch) or the ISO sizes A0 to A6. The value is case-insensitive, and the
     * older names with the PAGE_SIZE_ prefix, such as PAGE_SIZE_A4, are also accepted. An unknown value fails when the
     * endpoint is created.
     */
    public void setPageSize(String pageSize) {
        // fail on an unknown value when the endpoint is configured, rather than when the first page is made
        toPageSize(pageSize);
        this.pageSize = pageSize;
    }

    private static PDRectangle toPageSize(String pageSize) {
        String name = pageSize != null ? pageSize.trim().toUpperCase(Locale.ROOT) : "";
        if (name.startsWith(OLD_PAGE_SIZE_PREFIX)) {
            name = name.substring(OLD_PAGE_SIZE_PREFIX.length());
        }
        PDRectangle answer = PAGE_MAP.get(name);
        if (answer == null) {
            throw new IllegalArgumentException(
                    String.format("Unknown pageSize %s: use one of %s", pageSize, String.join(", ", PAGE_MAP.keySet())));
        }
        return answer;
    }

    public String getFont() {
        return font;
    }

    /**
     * The font to write the text with, for the create and append operations: one of the 14 standard Type 1 fonts of PDF
     * (the PDFBox Standard14Fonts), which are not embedded in the document. The value is case-sensitive. All of them
     * except SYMBOL and ZAPF_DINGBATS use WinAnsiEncoding (Windows-1252), which has the Western European Latin
     * characters only, not for example Polish, Cyrillic, Greek or Chinese characters; SYMBOL has Greek letters and
     * mathematical symbols but no Latin letters, and ZAPF_DINGBATS has dingbats. A character that the font does not
     * have fails the operation: to write it, use the fontFile option, which replaces this option when it is set.
     */
    public void setFont(String font) {
        this.font = font;
    }

    public String getFontFile() {
        return fontFile;
    }

    /**
     * A TrueType font file to write the text with, for the create and append operations, instead of the standard font
     * of the font option. Use it to write characters that the standard fonts do not have, such as Cyrillic, Greek or
     * Chinese. The value is a resource URI, which can be prefixed with classpath: (the default), file:, http: or
     * https:. The file is loaded once, when the endpoint is created, which fails when the file is missing or is not a
     * font that PDFBox can load as a PDType0Font, such as an OpenType font with CFF outlines (most .otf files) or a
     * font collection (.ttc). Only the characters that are written are embedded in the PDF document (a font subset).
     */
    public void setFontFile(String fontFile) {
        this.fontFile = fontFile;
    }

    /**
     * The content of the font file of the fontFile option, which the endpoint loads when it is initialized. This is not
     * an endpoint option.
     */
    public byte[] getFontFileContent() {
        return fontFileContent;
    }

    public void setFontFileContent(byte[] fontFileContent) {
        this.fontFileContent = fontFileContent;
    }

    public TextProcessingFactory getTextProcessingFactory() {
        return textProcessingFactory;
    }

    /**
     * How the create and append operations lay out the text of the message body. lineTermination writes each line of
     * the text (ending at \r\n, \r or \n) as one line of the page, without wrapping, so a line that is longer than the
     * page runs past its right edge; a tab is written as four spaces and other control characters are left out.
     * autoFormatting splits the text into words at whitespace (so the line breaks of the text are not kept), and fills
     * each line with as many words as fit between the left and right margins; a word that is longer than a line is
     * broken across lines. Both start a new page when the bottom margin is reached.
     */
    public void setTextProcessingFactory(TextProcessingFactory textProcessingFactory) {
        this.textProcessingFactory = textProcessingFactory;
    }

    /**
     * How the create and append operations lay out the text of the message body. lineTermination writes each line of
     * the text (ending at \r\n, \r or \n) as one line of the page, without wrapping, so a line that is longer than the
     * page runs past its right edge; a tab is written as four spaces and other control characters are left out.
     * autoFormatting splits the text into words at whitespace (so the line breaks of the text are not kept), and fills
     * each line with as many words as fit between the left and right margins; a word that is longer than a line is
     * broken across lines. Both start a new page when the bottom margin is reached.
     */
    public void setTextProcessingFactory(String textProcessingFactory) {
        this.textProcessingFactory = TextProcessingFactory.valueOf(textProcessingFactory);
    }
}
