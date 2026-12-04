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

package org.apache.fontbox.ttf.table.common;

import java.util.Arrays;

/**
 * This class models the
 * <a href="https://docs.microsoft.com/en-us/typography/opentype/spec/chapter2#coverage-format-2">Coverage format 2</a>
 * in the Open Type layout common tables.
 * 
 * @author Palash Ray
 *
 */
public class CoverageTableFormat2 extends CoverageTableFormat1
{
    private final RangeRecord[] rangeRecords;

    // The ranges aren't expanded into a glyph array, as each range record can cover 65536 glyphs.
    // The coverage index of a glyph is its position in the concatenation of all ranges.
    private final int[] startGlyphIds;
    private final int[] endGlyphIds;
    private final int[] startIndices;
    private final int size;
    private final boolean sorted;

    public CoverageTableFormat2(int coverageFormat, RangeRecord[] rangeRecords)
    {
        super(coverageFormat, new int[0]);
        this.rangeRecords = rangeRecords;
        int count = 0;
        int index = 0;
        boolean isSorted = true;
        int[] starts = new int[rangeRecords.length];
        int[] ends = new int[rangeRecords.length];
        int[] indices = new int[rangeRecords.length];
        for (RangeRecord rangeRecord : rangeRecords)
        {
            int start = rangeRecord.getStartGlyphID();
            int end = rangeRecord.getEndGlyphID();
            if (end < start || (long) index + end - start + 1 > Integer.MAX_VALUE)
            {
                // empty range, or the indices would overflow
                continue;
            }
            if (count > 0 && start <= ends[count - 1])
            {
                // the specification requires sorted ranges without overlaps
                isSorted = false;
            }
            starts[count] = start;
            ends[count] = end;
            indices[count] = index;
            index += end - start + 1;
            count++;
        }
        startGlyphIds = Arrays.copyOf(starts, count);
        endGlyphIds = Arrays.copyOf(ends, count);
        startIndices = Arrays.copyOf(indices, count);
        size = index;
        sorted = isSorted;
    }

    public RangeRecord[] getRangeRecords()
    {
        return rangeRecords;
    }

    @Override
    public int getCoverageIndex(int gid)
    {
        if (sorted)
        {
            int range = Arrays.binarySearch(startGlyphIds, gid);
            if (range < 0)
            {
                // the range starting before the glyph
                range = -range - 2;
            }
            if (range >= 0 && gid <= endGlyphIds[range])
            {
                return startIndices[range] + gid - startGlyphIds[range];
            }
            return -1;
        }
        for (int range = 0; range < startGlyphIds.length; range++)
        {
            if (gid >= startGlyphIds[range] && gid <= endGlyphIds[range])
            {
                return startIndices[range] + gid - startGlyphIds[range];
            }
        }
        return -1;
    }

    @Override
    public int getGlyphId(int index)
    {
        if (index < 0 || index >= size)
        {
            throw new ArrayIndexOutOfBoundsException(index);
        }
        int range = Arrays.binarySearch(startIndices, index);
        if (range < 0)
        {
            // the range starting before the index
            range = -range - 2;
        }
        return startGlyphIds[range] + index - startIndices[range];
    }

    @Override
    public int getSize()
    {
        return size;
    }

    /**
     * Returns the glyph ids of all ranges. The array is created with each call.
     *
     * @return the glyph ids of all ranges
     */
    @Override
    public int[] getGlyphArray()
    {
        int[] glyphArray = new int[size];
        for (int range = 0; range < startGlyphIds.length; range++)
        {
            for (int gid = startGlyphIds[range]; gid <= endGlyphIds[range]; gid++)
            {
                glyphArray[startIndices[range] + gid - startGlyphIds[range]] = gid;
            }
        }
        return glyphArray;
    }

    @Override
    public String toString()
    {
        return String.format("CoverageTableFormat2[coverageFormat=%d]", getCoverageFormat());
    }
}
