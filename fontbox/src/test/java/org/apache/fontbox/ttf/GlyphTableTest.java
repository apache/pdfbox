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
package org.apache.fontbox.ttf;

import static org.junit.Assert.assertNotNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import org.junit.Test;

/**
 * A font whose glyph data is damaged must be rejected while it is loaded, so that a fallback font
 * can be used instead.
 */
public class GlyphTableTest
{
    // offset far beyond the end of the font
    private static final int BAD_OFFSET = 100000;

    @Test
    public void testIntactFont() throws IOException
    {
        TrueTypeFont font = parse(createFont(false, 2));
        try
        {
            assertNotNull(font.getGlyph().getGlyph(1).getPath());
        }
        finally
        {
            font.close();
        }
    }

    @Test
    public void testDamagedLastGlyph()
    {
        byte[] fontData = createFont(true, 0);
        assertRejected(fontData);
    }

    /**
     * The empty glyphs at the end are skipped, the last glyph with an outline is read.
     */
    @Test
    public void testDamagedGlyphBeforeEmptyGlyphs()
    {
        byte[] fontData = createFont(true, 2);
        assertRejected(fontData);
    }

    private static TrueTypeFont parse(byte[] fontData) throws IOException
    {
        return new TTFParser(true).parse(new ByteArrayInputStream(fontData));
    }

    private static void assertRejected(byte[] fontData)
    {
        try
        {
            parse(fontData).close();
        }
        catch (IOException ex)
        {
            return;
        }
        throw new AssertionError("the damaged font was not rejected");
    }

    /**
     * Creates a font where glyph 0 is empty, glyphs 1 and 2 are triangles, followed by the given
     * number of empty glyphs. If damaged is true, glyph 2 points beyond the end of the font.
     */
    private static byte[] createFont(boolean damaged, int emptyGlyphs)
    {
        try
        {
            int numGlyphs = 3 + emptyGlyphs;
            ByteArrayOutputStream glyf = new ByteArrayOutputStream();
            DataOutputStream glyfOut = new DataOutputStream(glyf);
            long[] loca = new long[numGlyphs + 1];
            loca[0] = 0;
            loca[1] = 0;
            CompositeGlyphLimitTest.writeTriangle(glyfOut);
            loca[2] = glyf.size();
            CompositeGlyphLimitTest.writeTriangle(glyfOut);
            for (int gid = 3; gid <= numGlyphs; gid++)
            {
                loca[gid] = glyf.size();
            }
            if (damaged)
            {
                for (int gid = 2; gid <= numGlyphs; gid++)
                {
                    loca[gid] = BAD_OFFSET + (gid == 2 ? 0 : 40);
                }
            }

            ByteArrayOutputStream locaBytes = new ByteArrayOutputStream();
            DataOutputStream locaOut = new DataOutputStream(locaBytes);
            for (long offset : loca)
            {
                locaOut.writeInt((int) offset);
            }

            return CompositeGlyphLimitTest.createFontFile(
                    new String[] { "glyf", "head", "hhea", "hmtx", "loca", "maxp" },
                    new byte[][] { glyf.toByteArray(), CompositeGlyphLimitTest.createHead(),
                        CompositeGlyphLimitTest.createHhea(),
                        CompositeGlyphLimitTest.createHmtx(numGlyphs), locaBytes.toByteArray(),
                        CompositeGlyphLimitTest.createMaxp(numGlyphs, 1) });
        }
        catch (IOException ex)
        {
            throw new IllegalStateException(ex);
        }
    }
}
