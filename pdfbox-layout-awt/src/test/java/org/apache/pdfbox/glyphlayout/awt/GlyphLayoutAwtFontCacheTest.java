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
package org.apache.pdfbox.glyphlayout.awt;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.awt.FontFormatException;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Test of caching.
 * Without caching every creation of an awt.Font object creates a temporary file,
 * temp space is filling up for long-running programs.
 * <p>
 * With caching, only one awt.Font is created for a font and the font attributes,
 * only few temp files are needed.
 *
 * @author Volker Kunert
 */
class GlyphLayoutAwtFontCacheTest extends TestBase
{
    /**
     * The test checks, that loading the same font results in the same font object,
     * and Font.createFont is called only once.
     *
     * @throws IOException
     * @throws FontFormatException
     */
    @Test
    void testCachingSameFont() throws IOException, FontFormatException
    {
        final int n = 2;
        Font[] awtFonts = new Font[n];
        for (int i=0; i<n; i++)
        {
            GlyphLayoutProcessorAwt glyphLayoutProcessor = new GlyphLayoutProcessorAwt();
            try (PDDocument doc = new PDDocument();
                 InputStream fontStream = GlyphLayoutAwtFontCacheTest.class.getResourceAsStream("/ttf/Arimo-Regular.ttf"))
            {
                PDType0Font font = glyphLayoutProcessor.loadFont(doc, fontStream);
                awtFonts[i] = glyphLayoutProcessor.getAwtFont(font);
            }
        }
        assertSame(awtFonts[0], awtFonts[1], "Equal fonts are not identical, cache is not working");
    }

    /**
     * The test checks, that loading the same font results in the same font object,
     * and Font.createFont is called only once.
     *
     * @throws IOException
     * @throws FontFormatException
     */
    @Test
    void testCachingDifferentFont() throws IOException, FontFormatException
    {
        final int n = 4;
        String[] fontPaths = new String[] {
                         "/ttf/NotoSansArabic-Regular.ttf",
                          "/ttf/Arimo-Regular.ttf"};

        Font[] awtFonts = new Font[n];
        for (int i=0; i<n; i++) {
            GlyphLayoutProcessorAwt glyphLayoutProcessor = new GlyphLayoutProcessorAwt();
            try (PDDocument doc = new PDDocument();
                 InputStream fontStream = GlyphLayoutAwtFontCacheTest.class.getResourceAsStream(fontPaths[i % 2]))
            {
                PDType0Font font = glyphLayoutProcessor.loadFont(doc, fontStream);
                awtFonts[i] = glyphLayoutProcessor.getAwtFont(font);
            }
        }
        assertNotSame(awtFonts[0], awtFonts[1], "Different fonts are identical, cache is not working");
        assertSame(awtFonts[0], awtFonts[2], "Equal fonts (0,2) are not identical, cache is not working");
        assertSame(awtFonts[1], awtFonts[3], "Equal fonts (1,3) are not identical, cache is not working");
    }

    /**
     * The test checks, that loading the same font with tha same options results in the same font object,
     * and Font.createFont is called only once. Different Options result in different font objects
     *
     * @throws IOException
     * @throws FontFormatException
     */
    @Test
    void testCachingDifferentOptions() throws IOException, FontFormatException
    {
        String fontPath = "/ttf/DejaVuSans.ttf";
        GlyphLayoutFontLoaderAwt.FontOptions[] fontOptions = new GlyphLayoutFontLoaderAwt.FontOptions[]
            {
                new GlyphLayoutFontLoaderAwt.FontOptions(),
                new GlyphLayoutFontLoaderAwt.FontOptions(),
                new GlyphLayoutFontLoaderAwt.FontOptions().setLigaturesOn(),
                new GlyphLayoutFontLoaderAwt.FontOptions().setLigaturesOn(),
                new GlyphLayoutFontLoaderAwt.FontOptions().setKerningOn(),
                new GlyphLayoutFontLoaderAwt.FontOptions().setKerningOn(),
                new GlyphLayoutFontLoaderAwt.FontOptions().setLigaturesOn().setKerningOn(),
                new GlyphLayoutFontLoaderAwt.FontOptions().setLigaturesOn().setKerningOn()
            };
        int n = fontOptions.length;

        Font[] awtFonts = new Font[fontOptions.length];
        for (int i=0; i<n; i++)
        {
            GlyphLayoutProcessorAwt glyphLayoutProcessor = new GlyphLayoutProcessorAwt();
            try (PDDocument doc = new PDDocument();
                 InputStream fontStream = GlyphLayoutAwtFontCacheTest.class.getResourceAsStream(fontPath))
            {
                PDType0Font font = glyphLayoutProcessor.loadFont(doc, fontStream,  fontOptions[i]);
                awtFonts[i] = glyphLayoutProcessor.getAwtFont(font);
            }
            if (i > 0 )
            {
                if (i % 2 == 1)
                {
                    assertSame(awtFonts[i-1], awtFonts[i], "Equal fonts are not identical, cache is not working");
                }
                else
                {
                    assertNotSame(awtFonts[i-1], awtFonts[i], "Different fonts are identical, cache is not working");
                }
            }
        }
    }
}
