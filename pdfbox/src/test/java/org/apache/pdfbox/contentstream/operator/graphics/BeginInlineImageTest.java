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
package org.apache.pdfbox.contentstream.operator.graphics;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSFloat;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;

/**
 * Tests for the BI operator.
 */
class BeginInlineImageTest
{
    /**
     * PDFBOX-6409: an inline image that is not an image mask is skipped without decoding its
     * data in a Type 3 glyph that starts with d1, where only image masks are painted. The image
     * uses an unknown filter, so decoding it would fail.
     */
    @Test
    void testSkipsImageInUncolouredGlyphWithoutDecoding() throws IOException
    {
        try (PDDocument doc = createDocumentWithGlyph("/W 1 /H 1 /BPC 8 /CS /G /F /Unknown"))
        {
            assertNotNull(new PDFRenderer(doc).renderImageWithDPI(0, 10));
        }
    }

    /**
     * PDFBOX-6409: an image mask in a Type 3 glyph that starts with d1 is still decoded. The image
     * uses an unknown filter, so decoding it fails.
     */
    @Test
    void testDecodesImageMaskInUncolouredGlyph() throws IOException
    {
        try (PDDocument doc = createDocumentWithGlyph("/W 1 /H 1 /IM true /F /Unknown"))
        {
            PDFRenderer renderer = new PDFRenderer(doc);
            IOException ex = assertThrows(IOException.class,
                    () -> renderer.renderImageWithDPI(0, 10));
            assertTrue(ex.getMessage().contains("Unknown"), ex.getMessage());
        }
    }

    /**
     * Creates a document with one page that shows a glyph of a Type 3 font. The glyph starts with
     * d1 and contains an inline image.
     *
     * @param imageParameters the entries of the inline image between BI and ID
     */
    private static PDDocument createDocumentWithGlyph(String imageParameters) throws IOException
    {
        PDDocument doc = new PDDocument();
        PDPage page = new PDPage();
        doc.addPage(page);

        COSDictionary font = new COSDictionary();
        font.setItem(COSName.TYPE, COSName.FONT);
        font.setItem(COSName.SUBTYPE, COSName.TYPE3);
        font.setItem(COSName.FONT_MATRIX, createArray(0.001f, 0, 0, 0.001f, 0, 0));
        font.setItem(COSName.FONT_BBOX, createArray(0, 0, 1000, 1000));
        font.setInt(COSName.FIRST_CHAR, 'A');
        font.setInt(COSName.LAST_CHAR, 'A');
        font.setItem(COSName.WIDTHS, createArray(1000));

        COSArray differences = new COSArray();
        differences.add(COSInteger.get('A'));
        differences.add(COSName.A);
        COSDictionary encoding = new COSDictionary();
        encoding.setItem(COSName.DIFFERENCES, differences);
        font.setItem(COSName.ENCODING, encoding);

        COSDictionary charProcs = new COSDictionary();
        charProcs.setItem(COSName.A, createStream(doc, "1000 0 0 0 1000 1000 d1 "
                + "q 1000 0 0 1000 0 0 cm BI " + imageParameters + " ID 0 EI Q"));
        font.setItem(COSName.CHAR_PROCS, charProcs);

        COSDictionary fonts = new COSDictionary();
        fonts.setItem(COSName.getPDFName("F0"), font);
        COSDictionary resources = new COSDictionary();
        resources.setItem(COSName.FONT, fonts);
        page.setResources(new PDResources(resources));
        page.setContents(createStream(doc, "BT /F0 12 Tf (A) Tj ET"));
        return doc;
    }

    private static COSArray createArray(float... values)
    {
        COSArray array = new COSArray();
        for (float value : values)
        {
            array.add(new COSFloat(value));
        }
        return array;
    }

    private static PDStream createStream(PDDocument doc, String content) throws IOException
    {
        PDStream stream = new PDStream(doc);
        try (OutputStream os = stream.createOutputStream())
        {
            os.write(content.getBytes(StandardCharsets.US_ASCII));
        }
        return stream;
    }
}
