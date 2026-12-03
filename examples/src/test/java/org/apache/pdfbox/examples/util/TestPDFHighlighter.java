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
package org.apache.pdfbox.examples.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.io.StringWriter;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link PDFHighlighter}.
 */
class TestPDFHighlighter
{
    private static final String TEXT = "Hello C++ abc a.c aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa!";

    /**
     * PDFBOX-6363: search words must be matched literally, not interpreted as regular expressions.
     */
    @Test
    void testSearchWordsAreLiteral() throws IOException
    {
        // regex metacharacters must not throw PatternSyntaxException
        assertEquals("[6:3]", highlight("C++"));
        assertEquals("[]", highlight("[abc"));
        assertEquals("[7:2]", highlight("++"));
        assertEquals("[]", highlight("*c"));
        // "." must only match a literal dot, not any character
        assertEquals("[14:3]", highlight("a.c"));
        // matching is still case-insensitive
        assertEquals("[0:5]", highlight("hELLO"));
        assertEquals("[0:5, 6:3]", highlight("hello", "c++"));
    }

    /**
     * PDFBOX-6363: a search word with nested quantifiers must not cause catastrophic backtracking.
     */
    @Test
    void testNoCatastrophicBacktracking()
    {
        assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> assertEquals("[]", highlight("((a+)+)+z")));
    }

    private static String highlight(String... words) throws IOException
    {
        StringWriter xml = new StringWriter();
        try (PDDocument doc = new PDDocument())
        {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page))
            {
                cs.beginText();
                cs.setFont(new PDType1Font(FontName.HELVETICA), 10);
                cs.newLineAtOffset(20, 700);
                cs.showText(TEXT);
                cs.endText();
            }
            new PDFHighlighter().generateXMLHighlight(doc, words, xml);
        }
        StringBuilder sb = new StringBuilder("[");
        Matcher m = Pattern.compile("<loc pg=0 pos=(\\d+) len=(\\d+)>").matcher(xml.toString());
        while (m.find())
        {
            if (sb.length() > 1)
            {
                sb.append(", ");
            }
            sb.append(m.group(1)).append(':').append(m.group(2));
        }
        return sb.append(']').toString();
    }
}
