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
package org.apache.fontbox.type1;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.List;
import org.apache.fontbox.util.Charsets;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;

public class Type1ParserTest
{
    private static final byte[] SEGMENT1 = ("%!FontType1-1.0: Test\n"
            + "1 dict begin\n"
            + "/FontName /Test def\n"
            + "currentdict end\n"
            + "currentfile eexec\n").getBytes(Charsets.US_ASCII);

    /**
     * A font with one subroutine that declares 10 million of them.
     */
    @Test
    public void testSubrsCountLargerThanFont() throws IOException
    {
        byte[] segment2 = encrypt("abcd/Private 1 dict dup begin\n"
                + "/Subrs 10000000 array\n"
                + "dup 0 5 RD abcde NP\n"
                + "ND\n"
                + "end\n"
                + "/CharStrings 0 dict dup begin\n"
                + "end\n");

        List<byte[]> subrs = Type1Font.createWithSegments(SEGMENT1, segment2)
                .getSubrsArray();

        assertNotNull(subrs.get(0));
        assertTrue(subrs.size() + " subroutines", subrs.size() <= segment2.length);
    }
    
    @Test
    public void testNegativeLength() throws IOException
    {
        byte[] segment2 = encrypt("/Private 1 dict dup begin\n"
                + "/lenIV 4 def\n"
                + "/CharStrings 1 dict dup begin\n"
                + "A -1 RD\n"
                + "end\n");
        try
        {
            Type1Font.createWithSegments(SEGMENT1, segment2);
            fail("should have thrown IOException");
        }
        catch (IOException ex)
        {
            assertEquals("Negative charstring length -1", ex.getMessage());
        }
    }

    /**
     * Encrypts the given text with the eexec encryption, its first 4 bytes are discarded when
     * decrypting.
     */
    private static byte[] encrypt(String text) throws IOException
    {
        byte[] plain = text.getBytes("ISO-8859-1");
        byte[] cipher = new byte[plain.length];
        int r = 55665;
        for (int i = 0; i < plain.length; i++)
        {
            int c = (plain[i] & 0xFF) ^ (r >> 8);
            cipher[i] = (byte) c;
            r = ((c + r) * 52845 + 22719) & 0xFFFF;
        }
        return cipher;
    }
}
