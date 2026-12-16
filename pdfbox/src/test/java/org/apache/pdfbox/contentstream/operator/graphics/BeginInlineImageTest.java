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

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSFloat;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.filter.FilterFactory;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.Test;

/**
 * Tests for the BI operator.
 */
public class BeginInlineImageTest
{
    /**
     * PDFBOX-6409: an inline image that is not an image mask is skipped without decoding its
     * data in a Type 3 glyph that starts with d1, where only image masks are painted. The image
     * uses an unknown filter, so decoding it would fail.
     */
    @Test
    public void testSkipsImageInUncolouredGlyphWithoutDecoding() throws IOException
    {
        PDDocument doc = createDocumentWithGlyph("/W 1 /H 1 /BPC 8 /CS /G /F /Unknown");
        try
        {
            assertNotNull(new PDFRenderer(doc).renderImageWithDPI(0, 10));
        }
        finally
        {
            doc.close();
        }
    }

    /**
     * PDFBOX-6409: an image mask in a Type 3 glyph that starts with d1 is still decoded. The image
     * uses an unknown filter, so decoding it fails.
     */
    @Test
    public void testDecodesImageMaskInUncolouredGlyph() throws IOException
    {
        PDDocument doc = createDocumentWithGlyph("/W 1 /H 1 /IM true /F /Unknown");
        try
        {
            new PDFRenderer(doc).renderImageWithDPI(0, 10);
            fail("decoding the image mask should have failed");
        }
        catch (IOException ex)
        {
            assertTrue(ex.getMessage(), ex.getMessage().contains("Unknown"));
        }
        finally
        {
            doc.close();
        }
    }

    /**
     * PDFBOX-6409: an inline image whose data decodes into far more data than its dimensions
     * need is skipped, and the rest of the page is rendered.
     */
    @Test
    public void testSkipsImageDecodingIntoTooMuchData() throws IOException
    {
        // 1 MB of zeros compresses to about 1 KB, the image needs 1 byte
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        FilterFactory.INSTANCE.getFilter(COSName.FLATE_DECODE).encode(
                new ByteArrayInputStream(new byte[1024 * 1024]), encoded, new COSDictionary(), 0);
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        content.write("q 100 0 0 100 0 0 cm BI /W 1 /H 1 /BPC 8 /CS /G /F /Fl ID "
                .getBytes("US-ASCII"));
        content.write(encoded.toByteArray());
        content.write(" EI Q".getBytes("US-ASCII"));

        PDDocument doc = new PDDocument();
        try
        {
            PDPage page = new PDPage();
            doc.addPage(page);
            page.setContents(createStream(doc, content.toByteArray()));
            assertNotNull(new PDFRenderer(doc).renderImageWithDPI(0, 10));
        }
        finally
        {
            doc.close();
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
        charProcs.setItem(COSName.A, createStream(doc, ("1000 0 0 0 1000 1000 d1 "
                + "q 1000 0 0 1000 0 0 cm BI " + imageParameters + " ID 0 EI Q")
                .getBytes("US-ASCII")));
        font.setItem(COSName.CHAR_PROCS, charProcs);

        COSDictionary fonts = new COSDictionary();
        fonts.setItem(COSName.getPDFName("F0"), font);
        COSDictionary resources = new COSDictionary();
        resources.setItem(COSName.FONT, fonts);
        page.setResources(new PDResources(resources));
        page.setContents(createStream(doc, "BT /F0 12 Tf (A) Tj ET".getBytes("US-ASCII")));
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

    private static PDStream createStream(PDDocument doc, byte[] content) throws IOException
    {
        PDStream stream = new PDStream(doc);
        OutputStream os = stream.createOutputStream();
        try
        {
            os.write(content);
        }
        finally
        {
            os.close();
        }
        return stream;
    }
}
