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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 *
 * @author Tilman Hausherr
 */
class TestCMapSubtable
{
    /**
     * Test that we get multiple encodings from cmap table
     */
    @Test
    void testPDFBox5328() throws IOException
    {
        List<Integer> expectedCharCodes = Arrays.asList(19981, 63847);
        int gid = 8712;
        File fontFile = new File("target/fonts", "NotoSansSC-Regular.otf");
        OTFParser otfParser = new OTFParser(false);
        OpenTypeFont otf = otfParser.parse(new RandomAccessReadBufferedFile(fontFile));

        CmapLookup unicodeCmapLookup = otf.getUnicodeCmapLookup();
        List<Integer> charCodes = unicodeCmapLookup.getCharCodes(gid);
        Assertions.assertEquals(expectedCharCodes, charCodes);

        CmapTable cmapTable = otf.getCmap();

        CmapSubtable unicodeFullCmapTable = cmapTable.getSubtable(CmapTable.PLATFORM_UNICODE, CmapTable.ENCODING_UNICODE_2_0_FULL);
        CmapSubtable unicodeBmpCmapTable = cmapTable.getSubtable(CmapTable.PLATFORM_UNICODE, CmapTable.ENCODING_UNICODE_2_0_BMP);

        List<Integer> unicodeBmpCharCodes = unicodeBmpCmapTable.getCharCodes(gid);
        List<Integer> unicodeFullCharCodes = unicodeFullCmapTable.getCharCodes(gid);

        Assertions.assertEquals(expectedCharCodes, unicodeBmpCharCodes);
        Assertions.assertEquals(expectedCharCodes, unicodeFullCharCodes);
    }

    /**
     * PDFBOX-4106: getting different gid depending of vertical substitions enabled or not.
     *
     * @throws IOException 
     */
    @Test
    void testVerticalSubstitution() throws IOException
    {
        File ipaFont = new File("target/fonts/ipag00303", "ipag.ttf");
        TrueTypeFont ttf = new TTFParser().parse(new RandomAccessReadBufferedFile(ipaFont));
        
        CmapLookup unicodeCmapLookup1 = ttf.getUnicodeCmapLookup();
        int hgid1 = unicodeCmapLookup1.getGlyphId('「');
        int hgid2 = unicodeCmapLookup1.getGlyphId('」');
        ttf.enableVerticalSubstitutions();
        CmapLookup unicodeCmapLookup2 = ttf.getUnicodeCmapLookup();
        int vgid1 = unicodeCmapLookup2.getGlyphId('「');
        int vgid2 = unicodeCmapLookup2.getGlyphId('」');
        Assertions.assertEquals(441, hgid1);
        Assertions.assertEquals(442, hgid2);
        Assertions.assertEquals(7392, vgid1);
        Assertions.assertEquals(7393, vgid2);
    }

    /**
     * Two format 13 groups for all character codes, the second one starts again at 0. The second
     * group exceeds the number of character codes and is ignored.
     */
    @Test
    void testFormat13OverlappingGroups() throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(2); // numGroups
        out.writeInt(0); // startCharCode
        out.writeInt(0x10FFFE); // endCharCode
        out.writeInt(1); // glyphID
        out.writeInt(0);
        out.writeInt(0x10FFFF);
        out.writeInt(2);

        CmapSubtable cmapSubtable = new CmapSubtable();
        cmapSubtable.processSubtype13(createDataStream(bytes), 10);
        Assertions.assertEquals(1, cmapSubtable.getGlyphId(0));
        Assertions.assertEquals(0, cmapSubtable.getGlyphId(0x10FFFF));
    }

    /**
     * Same as {@link #testFormat13OverlappingGroups()} for format 12.
     */
    @Test
    void testFormat12OverlappingGroups() throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(2); // numGroups
        out.writeInt(0); // startCharCode
        out.writeInt(0x10FFFE); // endCharCode
        out.writeInt(0); // startGlyphID
        out.writeInt(0);
        out.writeInt(0x10FFFF);
        out.writeInt(5);

        CmapSubtable cmapSubtable = new CmapSubtable();
        cmapSubtable.processSubtype12(createDataStream(bytes), 10);
        Assertions.assertEquals(0, cmapSubtable.getGlyphId(0));
        Assertions.assertEquals(9, cmapSubtable.getGlyphId(9));
    }

    /**
     * 18 format 4 segments that all map the codes 0 to 65534. 17 of them map 1114095 codes, the
     * 18th exceeds the number of character codes and is ignored.
     */
    @Test
    void testFormat4OverlappingSegments() throws IOException
    {
        int segCount = 18;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(segCount * 2); // segCountX2
        out.writeShort(0); // searchRange
        out.writeShort(0); // entrySelector
        out.writeShort(0); // rangeShift
        for (int i = 0; i < segCount; i++)
        {
            out.writeShort(65534); // endCode
        }
        out.writeShort(0); // reservedPad
        for (int i = 0; i < segCount; i++)
        {
            out.writeShort(0); // startCode
        }
        for (int i = 0; i < segCount; i++)
        {
            out.writeShort(i); // idDelta
        }
        for (int i = 0; i < segCount; i++)
        {
            out.writeShort(0); // idRangeOffset
        }

        CmapSubtable cmapSubtable = new CmapSubtable();
        cmapSubtable.processSubtype4(createDataStream(bytes), 100);
        Assertions.assertEquals(16, cmapSubtable.getGlyphId(0));
    }

    private static TTFDataStream createDataStream(ByteArrayOutputStream bytes) throws IOException
    {
        return new RandomAccessReadDataStream(new ByteArrayInputStream(bytes.toByteArray()));
    }
}
