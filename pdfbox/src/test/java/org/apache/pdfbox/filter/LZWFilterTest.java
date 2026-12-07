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
package org.apache.pdfbox.filter;

import static org.junit.Assert.assertArrayEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

import javax.imageio.stream.MemoryCacheImageOutputStream;

import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.junit.Test;

/**
 * Tests of the LZW filter with a code table which is full.
 */
public class LZWFilterTest
{
    // the length of the string of the last code of a full code table, see createRunStream()
    private static final int LAST_ENTRY_LENGTH = 4095 - 256;

    /**
     * A stream which fills the code table and continues without a clear table code, using the
     * existing entries, must be decoded correctly.
     *
     * @throws IOException
     */
    @Test
    public void testFullCodeTable() throws IOException
    {
        for (boolean earlyChange : new boolean[] { true, false })
        {
            int repeats = 100;
            byte[] encoded = createRunStream(earlyChange, repeats);
            COSDictionary parameters = new COSDictionary();
            parameters.setItem(COSName.FILTER, COSName.LZW_DECODE);
            if (!earlyChange)
            {
                COSDictionary decodeParams = new COSDictionary();
                decodeParams.setInt(COSName.EARLY_CHANGE, 0);
                parameters.setItem(COSName.DECODE_PARMS, decodeParams);
            }
            ByteArrayOutputStream decoded = new ByteArrayOutputStream();
            FilterFactory.INSTANCE.getFilter(COSName.LZW_DECODE)
                    .decode(new ByteArrayInputStream(encoded), decoded, parameters, 0);

            // the run fills the table with entries of 1, 2, ..., LAST_ENTRY_LENGTH times 'a'
            int expectedLength = LAST_ENTRY_LENGTH * (LAST_ENTRY_LENGTH + 1) / 2
                    + repeats * LAST_ENTRY_LENGTH;
            byte[] expected = new byte[expectedLength];
            Arrays.fill(expected, (byte) 'a');
            assertArrayEquals("earlyChange " + earlyChange, expected, decoded.toByteArray());
        }
    }

    /**
     * Creates an LZW stream of a run of 'a': the code of 'a' followed by the codes 258 to 4095,
     * each of them adds an entry which is one byte longer than the previous one, so that the
     * table is full. Then the last code is repeated the given number of times without a clear
     * table code.
     */
    private static byte[] createRunStream(boolean earlyChange, int repeats) throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bytes);
        try
        {
            int tableSize = 258;
            int chunk = 9;
            out.writeBits('a', chunk);
            for (int code = 258; code < 4096; code++)
            {
                out.writeBits(code, chunk);
                tableSize++;
                chunk = codeLength(tableSize, earlyChange);
            }
            for (int i = 0; i < repeats; i++)
            {
                out.writeBits(4095, chunk);
            }
            out.writeBits(LZWFilter.EOD, chunk);
            out.flush();
        }
        finally
        {
            out.close();
        }
        return bytes.toByteArray();
    }

    private static int codeLength(int tableSize, boolean earlyChange)
    {
        int size = tableSize + (earlyChange ? 1 : 0);
        if (size >= 2048)
        {
            return 12;
        }
        if (size >= 1024)
        {
            return 11;
        }
        if (size >= 512)
        {
            return 10;
        }
        return 9;
    }
}
