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

import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import org.junit.function.ThrowingRunnable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class Type2CharStringParserTest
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

    private final CharStringCommand COMMAND_RMOVETO = new CharStringCommand(RMOVETO);
    private final CharStringCommand COMMAND_ENDCHAR = new CharStringCommand(ENDCHAR);

    @Test
    public void testFixedPointOperand() throws IOException
    {
        // 255 followed by a 16.16 fixed point number: 0x00018000 = 1.5, 0xFFFE8000 = -1.5
        byte[] charString = { (byte) 255, 0x00, 0x01, (byte) 0x80, 0x00,
                (byte) 255, (byte) 0xFF, (byte) 0xFE, (byte) 0x80, 0x00, RMOVETO, ENDCHAR };

        List<Object> sequence = new Type2CharStringParser("test", "test").parse(charString, new byte[0][], null);

        assertEquals(1.5d, ((Number) sequence.get(0)).doubleValue(), 0d);
        assertEquals(-1.5d, ((Number) sequence.get(1)).doubleValue(), 0d);
    }

    @Test
    public void testLocalSubrCallingItself()
    {
        final byte[] loop = { SUBR_0, CALLSUBR };
        final byte[][] localSubrIndex = { loop };
        final Type2CharStringParser parser = new Type2CharStringParser("test", null);

        assertThrows(IOException.class, new ThrowingRunnable()
        {
            @Override
            public void run() throws Throwable
            {
                parser.parse(loop, new byte[0][], localSubrIndex);
            }
        });
    }

    @Test
    public void testGlobalSubrCallingItself()
    {
        final byte[] loop = { SUBR_0, CALLGSUBR };
        final byte[][] globalSubrIndex = { loop };
        final Type2CharStringParser parser = new Type2CharStringParser("test", null);

        assertThrows(IOException.class, new ThrowingRunnable()
        {
            @Override
            public void run() throws Throwable
            {
                parser.parse(loop, globalSubrIndex, null);
            }
        });
    }

    @Test
    public void testSubrsCallingEachOther()
    {
        final byte[] first = { SUBR_0 + 1, CALLSUBR };
        byte[] second = { SUBR_0, CALLSUBR };
        final byte[][] localSubrIndex = { first, second };
        final Type2CharStringParser parser = new Type2CharStringParser("test", null);

        assertThrows(IOException.class, new ThrowingRunnable()
        {
            @Override
            public void run() throws Throwable
            {
                parser.parse(first, new byte[0][], localSubrIndex);
            }
        });
    }

    @Test
    public void testSubrsNestedUpToLimit() throws IOException
    {
        byte[][] localSubrIndex = createSubrChain(Type2CharStringParser.MAX_SUBR_NESTING);
        byte[] charString = { SUBR_0, CALLSUBR, ENDCHAR };
        Type2CharStringParser parser = new Type2CharStringParser("test", null);
        List<Object> sequence = parser.parse(charString, new byte[0][], localSubrIndex);

        assertEquals(Arrays.asList(100, 100, COMMAND_RMOVETO, COMMAND_ENDCHAR), sequence);
    }

    @Test
    public void testSubrsNestedBeyondLimit()
    {
        final byte[][] localSubrIndex = createSubrChain(Type2CharStringParser.MAX_SUBR_NESTING + 1);
        final byte[] charString = { SUBR_0, CALLSUBR, ENDCHAR };
        final Type2CharStringParser parser = new Type2CharStringParser("test", null);

        assertThrows(IOException.class, new ThrowingRunnable()
        {
            @Override
            public void run() throws Throwable
            {
                parser.parse(charString, new byte[0][], localSubrIndex);
            }
        });
    }

    @Test
    public void testSubrsCallingNextTwice() throws InterruptedException
    {
        // each subroutine calls the next one twice: 2^49 calls without a limit for the total work;
        // the chain stays within the nesting limit, so only the limit for the total work stops it
        int count = Type2CharStringParser.MAX_SUBR_NESTING - 1;
        assertTrue(count <= MAX_SINGLE_BYTE_SUBR);
        final byte[][] localSubrIndex = new byte[count + 1][];
        for (int i = 0; i < count; i++)
        {
            byte next = (byte) (SUBR_0 + i + 1);
            localSubrIndex[i] = new byte[] { next, CALLSUBR, next, CALLSUBR, RETURN };
        }
        localSubrIndex[count] = new byte[] { RETURN };
        final byte[] charString = { SUBR_0, CALLSUBR, ENDCHAR };
        final Type2CharStringParser parser = new Type2CharStringParser("test", "a");

        assertIOExceptionWithinTimeout(new ThrowingRunnable()
        {
            @Override
            public void run() throws Throwable
            {
                parser.parse(charString, new byte[0][], localSubrIndex);
            }
        });
    }

    @Test
    public void testSubrBytesLimitPerGlyph() throws IOException
    {
        // a subroutine using two thirds of the limit
        byte[] subr = new byte[(int) (Type2CharStringParser.MAX_SUBR_BYTES * 2 / 3)];
        Arrays.fill(subr, (byte) NUMBER_0);
        subr[subr.length - 1] = RETURN;
        final byte[][] localSubrIndex = { subr };
        byte[] callOnce = { SUBR_0, CALLSUBR, ENDCHAR };
        final byte[] callTwice = { SUBR_0, CALLSUBR, SUBR_0, CALLSUBR, ENDCHAR };
        final Type2CharStringParser parser = new Type2CharStringParser("test", "a");

        // the limit applies to each call of parse() separately
        parser.parse(callOnce, new byte[0][], localSubrIndex);
        parser.parse(callOnce, new byte[0][], localSubrIndex);
        // calling it twice within one glyph exceeds the limit
        assertThrows(IOException.class, new ThrowingRunnable()
        {
            @Override
            public void run() throws Throwable
            {
                parser.parse(callTwice, new byte[0][], localSubrIndex);
            }
        });
    }

    /**
     * Asserts that the given code throws an IOException within 10 seconds. The code runs in a
     * separate thread because a CPU bound loop doesn't react to an interrupt.
     */
    private static void assertIOExceptionWithinTimeout(final ThrowingRunnable runnable)
            throws InterruptedException
    {
        final Throwable[] thrown = new Throwable[1];
        Thread thread = new Thread(new Runnable()
        {
            @Override
            public void run()
            {
                try
                {
                    runnable.run();
                }
                catch (Throwable t)
                {
                    thrown[0] = t;
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
        thread.join(10000);
        assertFalse("parsing didn't finish within 10 seconds", thread.isAlive());
        assertTrue("expected IOException, got " + thrown[0], thrown[0] instanceof IOException);
    }

    @Test(expected=IOException.class)
    public void testPDFBox6415_1() throws IOException
    {
        new Type2CharStringParser("invalid-subr-test-font", "badglyph").parse(
                new byte[] { (byte) 251, 0, 10 },
                new byte[0][],
                new byte[][] { { 11 } });
    }

    @Test(expected = IOException.class)
    public void testPDFBox6415_2() throws IOException
    {
        new Type2CharStringParser("invalid-subr-test-font", "badglyph").parse(
                new byte[] { 33, 10 },
                new byte[0][],
                new byte[][] { { 11 } });
    }

    @Test(expected = IOException.class)
    public void testPDFBox6415_3() throws IOException
    {
        // By Claude Sonnet 5.6
        // callsubr without any operand
        new Type2CharStringParser("invalid-subr-test-font", "badglyph").parse(
                new byte[] { 10 },
                new byte[0][],
                new byte[][] { { 11 } });
    }

    @Test(expected = IOException.class)
    public void testPDFBox6415_4() throws IOException
    {
        // By Claude Sonnet 5.6
        // callsubr following a command (endchar) instead of a number
        new Type2CharStringParser("invalid-subr-test-font", "badglyph").parse(
                new byte[] { 14, 10 },
                new byte[0][],
                new byte[][] { { 11 } });
    }

    /**
     * PDFBOX-6415: an empty subroutine called with no other data on the stack.
     *
     * @throws IOException if the charstring can't be parsed
     */
    @Test
    public void testEmptySubroutine() throws IOException
    {
        byte[][] emptySubr = new byte[][] { { } };
        // 32 is the operand -107, i.e. subroutine 0, 10 is callsubr and 29 is callgsubr
        assertTrue(new Type2CharStringParser("invalid-subr-test-font", "badglyph").parse(
                new byte[] { 32, 10 }, new byte[0][], emptySubr).isEmpty());
        assertTrue(new Type2CharStringParser("invalid-subr-test-font", "badglyph").parse(
                new byte[] { 32, 29 }, emptySubr, null).isEmpty());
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
