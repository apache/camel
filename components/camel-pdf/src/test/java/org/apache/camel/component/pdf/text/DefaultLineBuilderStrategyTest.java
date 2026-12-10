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
package org.apache.camel.component.pdf.text;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.component.pdf.PdfConfiguration;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultLineBuilderStrategyTest {

    // A line builder that is correct returns in a few milliseconds; the generous bound only guards against a
    // regression that stops it from returning at all, so the build does not block on it.
    private static final long RETURN_WITHIN_MILLIS = 10_000L;

    @Test
    void buildLinesSplitsWordLongerThanLineIntoMultipleLines() throws Exception {
        PdfConfiguration configuration = new PdfConfiguration();
        DefaultLineBuilderStrategy strategy = new DefaultLineBuilderStrategy(configuration);

        // a single word far wider than an A4 line at the default font size
        String longWord = "a".repeat(2000);

        Collection<String> lines = buildLinesWithinBound(strategy, List.of(longWord));

        assertTrue(lines.size() > 1, "a word wider than the line should wrap onto several lines");
        // the wrapped lines together contain every character of the original word
        StringBuilder rebuilt = new StringBuilder();
        for (String line : lines) {
            rebuilt.append(line.replace(" ", ""));
        }
        assertEquals(longWord, rebuilt.toString());
    }

    @Test
    void buildLinesReturnsForWordThatFillsLineWithoutTrailingSpace() throws Exception {
        PdfConfiguration configuration = new PdfConfiguration();
        DefaultLineBuilderStrategy strategy = new DefaultLineBuilderStrategy(configuration);
        float fontSize = configuration.getFontSize();
        float allowedLineWidth = strategy.getAllowedLineWidth();

        PDFont font;
        try (PDDocument document = new PDDocument()) {
            font = PdfUtils.createFont(configuration, document);
        }
        float spaceWidth = PdfUtils.getFontWidth(" ", font, fontSize);

        // Build a word whose width fits the line but whose width once a trailing space is added does not. Prefix
        // widths grow monotonically and 'i' is narrower than a space in Helvetica, so a length that lands in that
        // one-space window always exists.
        StringBuilder builder = new StringBuilder();
        String fillingWord = null;
        for (int length = 1; length <= 10_000; length++) {
            builder.append('i');
            float width = PdfUtils.getFontWidth(builder.toString(), font, fontSize);
            if (width > allowedLineWidth) {
                break;
            }
            if (width + spaceWidth > allowedLineWidth) {
                fillingWord = builder.toString();
                break;
            }
        }
        assertNotNull(fillingWord, "could not build a word that fills the line without its trailing space");

        Collection<String> lines = buildLinesWithinBound(strategy, List.of(fillingWord));

        assertEquals(1, lines.size());
        assertTrue(new ArrayList<>(lines).get(0).contains(fillingWord));
    }

    @Test
    void buildLinesReturnsWhenSingleCharacterWiderThanLine() throws Exception {
        PdfConfiguration configuration = new PdfConfiguration();
        configuration.setPageSize("A6");
        configuration.setFontSize(300);
        DefaultLineBuilderStrategy strategy = new DefaultLineBuilderStrategy(configuration);

        // at this font size a single glyph is wider than the content width of the page
        String word = "WWW";

        Collection<String> lines = buildLinesWithinBound(strategy, List.of(word));

        // one character is placed on each line, and the word still finishes
        assertEquals(word.length(), lines.size());
    }

    private static Collection<String> buildLinesWithinBound(DefaultLineBuilderStrategy strategy, List<String> words)
            throws Exception {
        AtomicReference<Collection<String>> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                result.set(strategy.buildLines(words));
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        worker.setDaemon(true);
        worker.start();
        worker.join(RETURN_WITHIN_MILLIS);
        assertFalse(worker.isAlive(), "buildLines did not return within " + RETURN_WITHIN_MILLIS + " ms");
        if (failure.get() != null) {
            throw new IllegalStateException(failure.get());
        }
        return result.get();
    }
}
