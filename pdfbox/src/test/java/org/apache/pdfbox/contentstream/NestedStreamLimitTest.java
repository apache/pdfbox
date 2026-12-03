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
package org.apache.pdfbox.contentstream;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSFloat;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Streams that call other streams several times multiply the work with each level, although the
 * nesting depth is limited. Without a limit for the work, these documents don't finish.
 */
class NestedStreamLimitTest
{
    private static final int DEPTH = 20;
    private static final String FAN_OUT = "AAAA";

    // Cheap operators in each nested stream, so that the limit is reached after a few thousand
    // glyphs or forms, and not only after millions of them, which takes long on slow machines.
    private static final String PADDING = createPadding(200);

    /**
     * Each glyph of a Type 3 font shows four glyphs of the next Type 3 font.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testType3GlyphFanOut() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDPage page = new PDPage();
            doc.addPage(page);
            COSDictionary font = null;
            for (int i = DEPTH - 1; i >= 0; i--)
            {
                font = createType3Font(doc, font);
            }
            COSDictionary fonts = new COSDictionary();
            fonts.setItem(COSName.getPDFName("F0"), font);
            COSDictionary resources = new COSDictionary();
            resources.setItem(COSName.FONT, fonts);
            page.setResources(new PDResources(resources));
            page.setContents(createStream(doc, "BT /F0 12 Tf (A) Tj ET"));

            assertNotNull(new PDFRenderer(doc).renderImageWithDPI(0, 10));
        }
    }

    /**
     * Each form XObject draws the next form XObject four times.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testFormFanOut() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDFormXObject form = null;
            for (int i = DEPTH - 1; i >= 0; i--)
            {
                String content = form == null ? "0 0 1 1 re f" : "/N Do /N Do /N Do /N Do";
                PDFormXObject outer = new PDFormXObject(createStream(doc, PADDING + content));
                outer.setBBox(new PDRectangle(10, 10));
                if (form != null)
                {
                    PDResources formResources = new PDResources();
                    formResources.put(COSName.getPDFName("N"), form);
                    outer.setResources(formResources);
                }
                form = outer;
            }
            PDResources resources = new PDResources();
            resources.put(COSName.getPDFName("X0"), form);
            page.setResources(resources);
            page.setContents(createStream(doc, "/X0 Do"));

            assertNotNull(new PDFTextStripper().getText(doc));
        }
    }

    /**
     * Creates a Type 3 font with the glyph "A". The glyph shows four "A" of the given font, or
     * fills a rectangle if there is none.
     */
    private static COSDictionary createType3Font(PDDocument doc, COSDictionary nextFont)
            throws IOException
    {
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

        String glyph = nextFont == null ? "0 0 1000 1000 re f" : "BT /N 1000 Tf (" + FAN_OUT + ") Tj ET";
        COSDictionary charProcs = new COSDictionary();
        charProcs.setItem(COSName.A, createStream(doc, "1000 0 0 0 1000 1000 d1 " + PADDING + glyph));
        font.setItem(COSName.CHAR_PROCS, charProcs);

        if (nextFont != null)
        {
            COSDictionary fonts = new COSDictionary();
            fonts.setItem(COSName.getPDFName("N"), nextFont);
            COSDictionary resources = new COSDictionary();
            resources.setItem(COSName.FONT, fonts);
            font.setItem(COSName.RESOURCES, resources);
        }
        return font;
    }

    private static String createPadding(int count)
    {
        StringBuilder padding = new StringBuilder();
        for (int i = 0; i < count; i++)
        {
            padding.append("1 w ");
        }
        return padding.toString();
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
