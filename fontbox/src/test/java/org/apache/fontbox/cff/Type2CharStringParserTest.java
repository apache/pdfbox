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
package org.apache.fontbox.cff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class Type2CharStringParserTest
{
    private static final int CALLSUBR = 10;
    private static final int RETURN = 11;
    private static final int ENDCHAR = 14;
    private static final int RMOVETO = 21;
    private static final int CALLGSUBR = 29;
    // operand 100
    private static final int NUMBER_100 = 239;
    // operand -107, which is subroutine 0 in an index with less than 1240 subroutines
    private static final int SUBR_0 = 32;
    // largest subroutine number with a single byte operand encoding
    private static final int MAX_SINGLE_BYTE_SUBR = 214;
    // operand 0
    private static final int NUMBER_0 = 139;

    private CharStringCommand COMMAND_RMOVETO = CharStringCommand.getInstance(RMOVETO);
    private CharStringCommand COMMAND_ENDCHAR = CharStringCommand.getInstance(ENDCHAR);

    @Test
    void testFixedPointOperand() throws IOException
    {
        // 255 followed by a 16.16 fixed point number: 0x00018000 = 1.5, 0xFFFE8000 = -1.5
        byte[] charString = { (byte) 255, 0x00, 0x01, (byte) 0x80, 0x00,
                (byte) 255, (byte) 0xFF, (byte) 0xFE, (byte) 0x80, 0x00, RMOVETO, ENDCHAR };

        List<Object> sequence = new Type2CharStringParser("test").parse(charString, new byte[0][], null, null);

        assertEquals(1.5, ((Number) sequence.get(0)).doubleValue());
        assertEquals(-1.5, ((Number) sequence.get(1)).doubleValue());
    }

    @Test
    void testLocalSubrCallingItself()
    {
        byte[] loop = { SUBR_0, CALLSUBR };
        byte[][] localSubrIndex = { loop };
        Type2CharStringParser parser = new Type2CharStringParser("test");

        assertThrows(IOException.class,
                () -> parser.parse(loop, new byte[0][], localSubrIndex, "test"));
    }

    @Test
    void testGlobalSubrCallingItself()
    {
        byte[] loop = { SUBR_0, CALLGSUBR };
        byte[][] globalSubrIndex = { loop };
        Type2CharStringParser parser = new Type2CharStringParser("test");

        assertThrows(IOException.class, () -> parser.parse(loop, globalSubrIndex, null, "test"));
    }

    @Test
    void testSubrsCallingEachOther()
    {
        byte[] first = { SUBR_0 + 1, CALLSUBR };
        byte[] second = { SUBR_0, CALLSUBR };
        byte[][] localSubrIndex = { first, second };
        Type2CharStringParser parser = new Type2CharStringParser("test");

        assertThrows(IOException.class,
                () -> parser.parse(first, new byte[0][], localSubrIndex, "test"));
    }

    @Test
    void testSubrsNestedUpToLimit() throws IOException
    {
        byte[][] localSubrIndex = createSubrChain(Type2CharStringParser.MAX_SUBR_NESTING);
        byte[] charString = { SUBR_0, CALLSUBR, ENDCHAR };

        List<Object> sequence = new Type2CharStringParser("test").parse(charString, new byte[0][],
                localSubrIndex, "test");

        assertEquals(Arrays.asList(100, 100, COMMAND_RMOVETO, COMMAND_ENDCHAR),
                sequence);
    }

    @Test
    void testSubrsNestedBeyondLimit()
    {
        byte[][] localSubrIndex = createSubrChain(Type2CharStringParser.MAX_SUBR_NESTING + 1);
        byte[] charString = { SUBR_0, CALLSUBR, ENDCHAR };
        Type2CharStringParser parser = new Type2CharStringParser("test");

        assertThrows(IOException.class,
                () -> parser.parse(charString, new byte[0][], localSubrIndex, "test"));
    }

    @Test
    // a separate thread is needed, a CPU bound loop doesn't react to an interrupt
    @Timeout(value = 10, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testSubrsCallingNextTwice()
    {
        // each subroutine calls the next one twice: 2^49 calls without a limit for the total work;
        // the chain stays within the nesting limit, so only the limit for the total work stops it
        int count = Type2CharStringParser.MAX_SUBR_NESTING - 1;
        assertTrue(count <= MAX_SINGLE_BYTE_SUBR);
        byte[][] localSubrIndex = new byte[count + 1][];
        for (int i = 0; i < count; i++)
        {
            byte next = (byte) (SUBR_0 + i + 1);
            localSubrIndex[i] = new byte[] { next, CALLSUBR, next, CALLSUBR, RETURN };
        }
        localSubrIndex[count] = new byte[] { RETURN };
        byte[] charString = { SUBR_0, CALLSUBR, ENDCHAR };
        Type2CharStringParser parser = new Type2CharStringParser("test");

        assertThrows(IOException.class,
                () -> parser.parse(charString, new byte[0][], localSubrIndex, "a"));
    }

    @Test
    void testSubrBytesLimitPerGlyph() throws IOException
    {
        // a subroutine using two thirds of the limit
        byte[] subr = new byte[(int) (Type2CharStringParser.MAX_SUBR_BYTES * 2 / 3)];
        Arrays.fill(subr, (byte) NUMBER_0);
        subr[subr.length - 1] = RETURN;
        byte[][] localSubrIndex = { subr };
        byte[] callOnce = { SUBR_0, CALLSUBR, ENDCHAR };
        byte[] callTwice = { SUBR_0, CALLSUBR, SUBR_0, CALLSUBR, ENDCHAR };
        Type2CharStringParser parser = new Type2CharStringParser("test");

        // the limit applies to each glyph separately
        parser.parse(callOnce, new byte[0][], localSubrIndex, "a");
        parser.parse(callOnce, new byte[0][], localSubrIndex, "b");
        // calling it twice within one glyph exceeds the limit
        assertThrows(IOException.class,
                () -> parser.parse(callTwice, new byte[0][], localSubrIndex, "c"));
    }

    @Test
    void testPDFBox6415()
    {
        assertThrows(IOException.class,
                () -> new Type2CharStringParser("invalid-subr-test-font").parse(
                new byte[] { (byte) 251, 0, 10 },
                new byte[0][],
                new byte[][] { { 11 } },
                null));
        assertThrows(IOException.class,
                () -> new Type2CharStringParser("invalid-subr-test-font").parse(
                new byte[] { 33, 10 },
                new byte[0][],
                new byte[][] { { 11 } },
                null));

        // these two by Claude Sonnet 5.6
        // callsubr without any operand
        assertThrows(IOException.class,
                () -> new Type2CharStringParser("invalid-subr-test-font").parse(
                new byte[] { 10 },
                new byte[0][],
                new byte[][] { { 11 } },
                null));
        // callsubr following a command (endchar) instead of a number
        assertThrows(IOException.class,
                () -> new Type2CharStringParser("invalid-subr-test-font").parse(
                new byte[] { 14, 10 },
                new byte[0][],
                new byte[][] { { 11 } },
                null));
    }

    /**
     * PDFBOX-6415: an empty subroutine called with no other data on the stack.
     *
     * @throws IOException if the charstring can't be parsed
     */
    @Test
    void testEmptySubroutine() throws IOException
    {
        byte[][] emptySubr = new byte[][] { { } };
        // 32 is the operand -107, i.e. subroutine 0, 10 is callsubr and 29 is callgsubr
        assertTrue(new Type2CharStringParser("invalid-subr-test-font").parse(
                new byte[] { 32, 10 }, new byte[0][], emptySubr, "test").isEmpty());
        assertTrue(new Type2CharStringParser("invalid-subr-test-font").parse(
                new byte[] { 32, 29 }, emptySubr, null, "test").isEmpty());
    }

    /**
     * Creates subroutines where each one calls the next one and the last one contains the path.
     */
    private static byte[][] createSubrChain(int length)
    {
        // the subroutine numbers must fit the single byte operand encoding
        assertTrue(length - 1 <= MAX_SINGLE_BYTE_SUBR);
        byte[][] subrs = new byte[length][];
        for (int i = 1; i < length; i++)
        {
            subrs[i - 1] = new byte[] { (byte) (SUBR_0 + i), CALLSUBR, RETURN };
        }
        subrs[length - 1] = new byte[] { (byte) NUMBER_100, (byte) NUMBER_100, RMOVETO, RETURN };
        return subrs;
    }
}
