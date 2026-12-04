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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Composite glyphs that reference their components several times, or that are nested very deep,
 * must not make the glyph table parse the components over and over again or overflow the stack.
 */
class CompositeGlyphLimitTest
{
    // fonts with this many glyphs aren't cached by GlyphTable
    private static final int NUM_GLYPHS = 5000;

    /**
     * Each composite glyph references the next one four times, 15 levels deep, which results in
     * 4^15 glyph parses if the components are parsed again for each reference.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testRepeatedComponents() throws IOException
    {
        int depth = 15;
        GlyphData glyph = getTopGlyph(createFont(depth, 4, depth), depth);
        assertNotNull(glyph);
        assertTrue(glyph.getDescription().isComposite());
        assertEquals(4, ((GlyfCompositeDescript) glyph.getDescription()).getComponentCount());
    }

    /**
     * A chain of composite glyphs that is much deeper than any real font needs, with a
     * maximum depth in the maxp table that allows it.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testDeepCompositeChain() throws IOException
    {
        int depth = 20000;
        GlyphData glyph = getTopGlyph(createFont(depth, 1, 0xFFFF), depth);
        assertNotNull(glyph);
        assertTrue(glyph.getDescription().isComposite());
    }

    private static GlyphData getTopGlyph(byte[] fontData, int depth) throws IOException
    {
        TrueTypeFont font = new TTFParser(true).parse(new RandomAccessReadBuffer(fontData));
        try
        {
            return font.getGlyph().getGlyph(depth + 1);
        }
        finally
        {
            font.close();
        }
    }

    /**
     * Creates a font where glyph 1 is a triangle and each glyph from 2 to depth + 1 is a
     * composite glyph that references the glyph before it fanOut times.
     */
    private static byte[] createFont(int depth, int fanOut, int maxComponentDepth)
            throws IOException
    {
        int numGlyphs = Math.max(NUM_GLYPHS, depth + 2);

        ByteArrayOutputStream glyf = new ByteArrayOutputStream();
        DataOutputStream glyfOut = new DataOutputStream(glyf);
        long[] loca = new long[numGlyphs + 1];
        for (int gid = 0; gid < numGlyphs; gid++)
        {
            loca[gid] = glyf.size();
            if (gid == 1)
            {
                writeTriangle(glyfOut);
            }
            else if (gid > 1 && gid <= depth + 1)
            {
                writeComposite(glyfOut, gid - 1, fanOut);
            }
        }
        loca[numGlyphs] = glyf.size();

        ByteArrayOutputStream locaBytes = new ByteArrayOutputStream();
        DataOutputStream locaOut = new DataOutputStream(locaBytes);
        for (long offset : loca)
        {
            locaOut.writeInt((int) offset);
        }

        return createFontFile(new String[] { "glyf", "head", "hhea", "hmtx", "loca", "maxp" },
                new byte[][] { glyf.toByteArray(), createHead(), createHhea(),
                    createHmtx(numGlyphs), locaBytes.toByteArray(),
                    createMaxp(numGlyphs, maxComponentDepth) });
    }

    private static void writeTriangle(DataOutputStream out) throws IOException
    {
        out.writeShort(1); // numberOfContours
        writeBoundingBox(out);
        out.writeShort(2); // endPtsOfContours
        out.writeShort(0); // instructionLength
        for (int i = 0; i < 3; i++)
        {
            out.writeByte(0x01); // on curve, coordinates as 16 bit values
        }
        out.writeShort(0); // x coordinates as deltas
        out.writeShort(1000);
        out.writeShort(-500);
        out.writeShort(0); // y coordinates as deltas
        out.writeShort(0);
        out.writeShort(1000);
        out.writeByte(0); // padding
    }

    private static void writeComposite(DataOutputStream out, int component, int count)
            throws IOException
    {
        out.writeShort(-1); // numberOfContours
        writeBoundingBox(out);
        for (int i = 0; i < count; i++)
        {
            int flags = GlyfCompositeComp.ARG_1_AND_2_ARE_WORDS | GlyfCompositeComp.ARGS_ARE_XY_VALUES;
            if (i < count - 1)
            {
                flags |= GlyfCompositeComp.MORE_COMPONENTS;
            }
            out.writeShort(flags);
            out.writeShort(component);
            out.writeShort(i * 10); // x offset
            out.writeShort(0); // y offset
        }
    }

    private static void writeBoundingBox(DataOutputStream out) throws IOException
    {
        out.writeShort(0);
        out.writeShort(0);
        out.writeShort(1000);
        out.writeShort(1000);
    }

    private static byte[] createHead() throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x00010000); // version
        out.writeInt(0x00010000); // fontRevision
        out.writeInt(0); // checkSumAdjustment
        out.writeInt(0x5F0F3CF5); // magicNumber
        out.writeShort(0); // flags
        out.writeShort(1000); // unitsPerEm
        out.writeLong(0); // created
        out.writeLong(0); // modified
        writeBoundingBox(out);
        out.writeShort(0); // macStyle
        out.writeShort(8); // lowestRecPPEM
        out.writeShort(2); // fontDirectionHint
        out.writeShort(1); // indexToLocFormat: long offsets
        out.writeShort(0); // glyphDataFormat
        return bytes.toByteArray();
    }

    private static byte[] createHhea() throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x00010000); // version
        out.writeShort(1000); // ascender
        out.writeShort(0); // descender
        out.writeShort(0); // lineGap
        out.writeShort(1000); // advanceWidthMax
        out.writeShort(0); // minLeftSideBearing
        out.writeShort(0); // minRightSideBearing
        out.writeShort(1000); // xMaxExtent
        out.writeShort(1); // caretSlopeRise
        out.writeShort(0); // caretSlopeRun
        out.writeShort(0); // caretOffset
        for (int i = 0; i < 4; i++)
        {
            out.writeShort(0); // reserved
        }
        out.writeShort(0); // metricDataFormat
        out.writeShort(1); // numberOfHMetrics
        return bytes.toByteArray();
    }

    private static byte[] createHmtx(int numGlyphs) throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(1000); // advanceWidth
        out.writeShort(0); // leftSideBearing
        for (int i = 1; i < numGlyphs; i++)
        {
            out.writeShort(0); // leftSideBearing
        }
        return bytes.toByteArray();
    }

    private static byte[] createMaxp(int numGlyphs, int maxComponentDepth) throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x00010000); // version
        out.writeShort(numGlyphs);
        out.writeShort(3); // maxPoints
        out.writeShort(1); // maxContours
        out.writeShort(0); // maxCompositePoints
        out.writeShort(0); // maxCompositeContours
        out.writeShort(2); // maxZones
        out.writeShort(0); // maxTwilightPoints
        out.writeShort(0); // maxStorage
        out.writeShort(0); // maxFunctionDefs
        out.writeShort(0); // maxInstructionDefs
        out.writeShort(0); // maxStackElements
        out.writeShort(0); // maxSizeOfInstructions
        out.writeShort(4); // maxComponentElements
        out.writeShort(maxComponentDepth);
        return bytes.toByteArray();
    }

    /**
     * Creates a font file with the given tables, which must be sorted by tag.
     */
    private static byte[] createFontFile(String[] tags, byte[][] tables) throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x00010000); // sfntVersion
        out.writeShort(tags.length);
        out.writeShort(0); // searchRange
        out.writeShort(0); // entrySelector
        out.writeShort(0); // rangeShift
        int offset = 12 + 16 * tags.length;
        for (int i = 0; i < tags.length; i++)
        {
            out.writeBytes(tags[i]);
            out.writeInt(0); // checksum
            out.writeInt(offset);
            out.writeInt(tables[i].length);
            offset += (tables[i].length + 3) & ~3;
        }
        for (byte[] table : tables)
        {
            out.write(table);
            for (int i = table.length; (i & 3) != 0; i++)
            {
                out.writeByte(0);
            }
        }
        return bytes.toByteArray();
    }
}
