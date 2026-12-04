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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import org.apache.fontbox.ttf.model.GsubData;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Small GSUB tables must not create a huge number of glyph ids or substitutions, e.g. through
 * large coverage ranges or through subtables and lookups that are referenced many times.
 */
class GlyphSubstitutionTableLimitTest
{
    /**
     * A coverage table with 100 ranges that each cover all glyph ids, 600 bytes in total.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testCoverageWithManyLargeRanges() throws IOException
    {
        assumeTrue(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean);
        com.sun.management.ThreadMXBean threadBean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        assumeTrue(threadBean.isThreadAllocatedMemorySupported());
        threadBean.setThreadAllocatedMemoryEnabled(true);
        byte[] data = createSingleSubstitutionGsub(1, 100);
        // load and initialize the classes first
        readTable(createSingleSubstitutionGsub(1, 1));

        long threadId = Thread.currentThread().getId();
        long allocatedBefore = threadBean.getThreadAllocatedBytes(threadId);
        GlyphSubstitutionTable table = readTable(data);
        long allocated = threadBean.getThreadAllocatedBytes(threadId) - allocatedBefore;

        assertFalse(table.getSupportedScriptTags().isEmpty());
        assertTrue(allocated < 16 * 1024 * 1024, allocated + " bytes allocated");
    }

    /**
     * 20 feature records with different tags, all using the same lookup that substitutes all
     * glyph ids.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testManyFeaturesSharingOneLookup() throws IOException
    {
        GsubData gsubData = readTable(createSingleSubstitutionGsub(20, 1)).getGsubData();

        long substitutions = 0;
        for (String feature : gsubData.getSupportedFeatures())
        {
            substitutions += gsubData.getFeature(feature).getAllGlyphIdsForSubstitution().size();
        }
        assertTrue(substitutions > 0);
        assertTrue(substitutions <= 0x10000, substitutions + " substitutions");
    }

    /**
     * A ligature lookup with 1000 ligature sets that all point to the same ligature set with 1000
     * ligatures, which results in a million ligatures when each reference is read.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testSharedLigatureSets() throws IOException
    {
        GlyphSubstitutionTable table = readTable(createSharedLigatureSetGsub(1000, 1000));

        // the table is considered empty
        assertTrue(table.getSupportedScriptTags().isEmpty());
        assertEquals(5, table.getSubstitution(5, new String[] { OpenTypeScript.INHERITED },
                Collections.singletonList("liga")));
    }

    private static GlyphSubstitutionTable readTable(byte[] data) throws IOException
    {
        GlyphSubstitutionTable table = new GlyphSubstitutionTable();
        table.setLength(data.length);
        table.read(null, new RandomAccessReadDataStream(new RandomAccessReadBuffer(data)));
        return table;
    }

    /**
     * Creates a GSUB table with the given number of features for the script "latn". All features
     * use the same single substitution lookup with a coverage table with the given number of
     * ranges, each from glyph id 0 to 65535.
     */
    private static byte[] createSingleSubstitutionGsub(int features, int ranges)
            throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        writeHeader(out, features);
        out.writeShort(1); // lookupCount
        out.writeShort(4); // lookup offset
        writeLookup(out, 1);
        out.writeShort(1); // single substitution format 1
        out.writeShort(6); // coverage offset
        out.writeShort(1); // deltaGlyphID
        out.writeShort(2); // coverage format 2
        out.writeShort(ranges);
        for (int i = 0; i < ranges; i++)
        {
            out.writeShort(0); // startGlyphID
            out.writeShort(0xFFFF); // endGlyphID
            out.writeShort(0); // startCoverageIndex
        }
        return bytes.toByteArray();
    }

    /**
     * Creates a GSUB table with a ligature lookup for the feature "liga". The coverage table has
     * the given number of glyphs, and the ligature set offsets for all of them point to the same
     * ligature set, which has the given number of offsets that all point to the same ligature.
     */
    private static byte[] createSharedLigatureSetGsub(int glyphs, int ligatures)
            throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        writeHeader(out, 1);
        out.writeShort(1); // lookupCount
        out.writeShort(4); // lookup offset
        writeLookup(out, 4);
        int coverage = 6 + 2 * glyphs;
        int ligatureSet = coverage + 4 + 2 * glyphs;
        out.writeShort(1); // ligature substitution format 1
        out.writeShort(coverage);
        out.writeShort(glyphs); // ligatureSetCount
        for (int i = 0; i < glyphs; i++)
        {
            out.writeShort(ligatureSet);
        }
        out.writeShort(1); // coverage format 1
        out.writeShort(glyphs);
        for (int i = 0; i < glyphs; i++)
        {
            out.writeShort(i);
        }
        out.writeShort(ligatures); // ligatureCount
        for (int i = 0; i < ligatures; i++)
        {
            out.writeShort(2 + 2 * ligatures);
        }
        out.writeShort(5000); // ligatureGlyph
        out.writeShort(2); // componentCount
        out.writeShort(7); // second component
        return bytes.toByteArray();
    }

    /**
     * Writes the GSUB header, the script list with the script "latn" and a default language
     * system that uses all features, and the feature list. All features use the same feature
     * table, which uses lookup 0. The lookup list follows.
     */
    private static void writeHeader(DataOutputStream out, int features) throws IOException
    {
        int scriptList = 10;
        int featureList = scriptList + 18 + 2 * features;
        int lookupList = featureList + 2 + 6 * features + 6;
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
        out.writeShort(features);
        for (int i = 0; i < features; i++)
        {
            out.writeShort(i);
        }

        out.writeShort(features);
        for (int i = 0; i < features; i++)
        {
            out.writeBytes(features == 1 ? "liga" : String.format("f%03d", i));
            out.writeShort(2 + 6 * features); // feature offset
        }
        out.writeShort(0); // featureParamsOffset
        out.writeShort(1); // lookupIndexCount
        out.writeShort(0); // lookupListIndices
    }

    private static void writeLookup(DataOutputStream out, int lookupType) throws IOException
    {
        out.writeShort(lookupType);
        out.writeShort(0); // lookupFlag
        out.writeShort(1); // subTableCount
        out.writeShort(8); // subtable offset
    }
}
