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

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Collections;

import org.junit.Test;

/**
 * Small GSUB tables must not create a huge number of entries through subtables that are
 * referenced many times.
 */
public class GlyphSubstitutionTableLimitTest
{
    /**
     * A single substitution lookup with 1000 subtable offsets that all point to the same subtable
     * with a coverage table of 1000 glyphs, which results in a million glyph ids when each
     * reference is read.
     */
    @Test(timeout = 60000)
    public void testSharedSubtables() throws IOException
    {
        byte[] data = createSharedSubtableGsub(1000, 1000);
        GlyphSubstitutionTable table = new GlyphSubstitutionTable(null);
        table.setLength(data.length);
        table.read(null, new MemoryTTFDataStream(new ByteArrayInputStream(data)));

        // the table is considered empty
        assertEquals(5, table.getSubstitution(5, new String[] { OpenTypeScript.INHERITED },
                Collections.singletonList("vert")));
    }

    /**
     * Creates a GSUB table with a single substitution lookup for the feature "vert" of the script
     * "latn". The lookup has the given number of subtable offsets, which all point to the same
     * subtable. It adds 1 to the glyph ids of its coverage table, which has the given number of
     * glyphs.
     */
    private static byte[] createSharedSubtableGsub(int subtables, int glyphs) throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        int scriptList = 10;
        int featureList = scriptList + 20;
        int lookupList = featureList + 14;
        out.writeShort(1); // majorVersion
        out.writeShort(0); // minorVersion
        out.writeShort(scriptList);
        out.writeShort(featureList);
        out.writeShort(lookupList);

        out.writeShort(1); // scriptCount
        out.writeBytes("latn");
        out.writeShort(8); // script offset
        out.writeShort(4); // defaultLangSys offset
        out.writeShort(0); // langSysCount
        out.writeShort(0); // lookupOrderOffset
        out.writeShort(0xFFFF); // requiredFeatureIndex
        out.writeShort(1); // featureIndexCount
        out.writeShort(0); // featureIndices

        out.writeShort(1); // featureCount
        out.writeBytes("vert");
        out.writeShort(8); // feature offset
        out.writeShort(0); // featureParamsOffset
        out.writeShort(1); // lookupIndexCount
        out.writeShort(0); // lookupListIndices

        out.writeShort(1); // lookupCount
        out.writeShort(4); // lookup offset
        out.writeShort(1); // lookupType: single substitution
        out.writeShort(0); // lookupFlag
        out.writeShort(subtables); // subTableCount
        for (int i = 0; i < subtables; i++)
        {
            out.writeShort(6 + 2 * subtables); // subtable offset
        }
        out.writeShort(1); // single substitution format 1
        out.writeShort(6); // coverage offset
        out.writeShort(1); // deltaGlyphID
        out.writeShort(1); // coverage format 1
        out.writeShort(glyphs);
        for (int i = 0; i < glyphs; i++)
        {
            out.writeShort(i);
        }
        return bytes.toByteArray();
    }
}
