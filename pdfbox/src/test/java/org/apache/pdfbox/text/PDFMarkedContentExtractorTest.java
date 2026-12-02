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
package org.apache.pdfbox.text;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.util.List;

import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.documentinterchange.markedcontent.PDMarkedContent;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.Test;

/**
 * Regression tests for {@link PDFMarkedContentExtractor}.
 */
public class PDFMarkedContentExtractorTest
{
    /**
     * Text at the same position as identical text on an earlier page must not be suppressed as
     * an overlapping duplicate when one extractor instance processes several pages.
     */
    @Test
    public void testSameTextOnSeveralPagesWithReusedInstance() throws IOException
    {
        PDDocument doc = new PDDocument();
        try
        {
            addPage(doc, "Header", true);
            addPage(doc, "Header", true);

            PDFMarkedContentExtractor extractor = new PDFMarkedContentExtractor();
            for (PDPage page : doc.getPages())
            {
                extractor.processPage(page);
            }

            List<PDMarkedContent> markedContents = extractor.getMarkedContents();
            assertEquals(2, markedContents.size());
            assertEquals("Header", getText(markedContents.get(0)));
            assertEquals("Header", getText(markedContents.get(1)));
        }
        finally
        {
            doc.close();
        }
    }

    /**
     * Marked content left open at the end of a page must not swallow the marked content of the
     * next page when one extractor instance processes several pages.
     */
    @Test
    public void testUnclosedMarkedContentDoesNotSpanPages() throws IOException
    {
        PDDocument doc = new PDDocument();
        try
        {
            addPage(doc, "First", false);
            addPage(doc, "Second", true);

            PDFMarkedContentExtractor extractor = new PDFMarkedContentExtractor();
            for (PDPage page : doc.getPages())
            {
                extractor.processPage(page);
            }

            List<PDMarkedContent> markedContents = extractor.getMarkedContents();
            assertEquals(2, markedContents.size());
            assertEquals("First", getText(markedContents.get(0)));
            assertEquals("Second", getText(markedContents.get(1)));
        }
        finally
        {
            doc.close();
        }
    }

    private static void addPage(PDDocument doc, String text, boolean closeMarkedContent)
            throws IOException
    {
        PDPage page = new PDPage();
        doc.addPage(page);
        PDPageContentStream cs = new PDPageContentStream(doc, page);
        try
        {
            cs.beginMarkedContent(COSName.P);
            cs.beginText();
            cs.setFont(PDType1Font.HELVETICA, 12);
            cs.newLineAtOffset(100, 700);
            cs.showText(text);
            cs.endText();
            if (closeMarkedContent)
            {
                cs.endMarkedContent();
            }
        }
        finally
        {
            cs.close();
        }
    }

    private static String getText(PDMarkedContent markedContent)
    {
        StringBuilder sb = new StringBuilder();
        for (Object content : markedContent.getContents())
        {
            if (content instanceof TextPosition)
            {
                sb.append(((TextPosition) content).getUnicode());
            }
            else if (content instanceof PDMarkedContent)
            {
                sb.append(getText((PDMarkedContent) content));
            }
        }
        return sb.toString();
    }
}
