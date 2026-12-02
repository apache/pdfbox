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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.function.ThrowingRunnable;

import junit.framework.TestCase;

public class Type1CharStringParserTest extends TestCase
{
    private static final int CALLSUBR = 10;
    private static final int RETURN = 11;
    private static final int ENDCHAR = 14;
    private static final int RMOVETO = 21;
    // operand 0
    private static final int NUMBER_0 = 139;
    // operand 100
    private static final int NUMBER_100 = 239;
    // largest operand with a single byte encoding
    private static final int MAX_SINGLE_BYTE_NUMBER = 107;

    private CharStringCommand COMMAND_RMOVETO = new CharStringCommand(RMOVETO);
    private CharStringCommand COMMAND_ENDCHAR = new CharStringCommand(ENDCHAR);

    public void testSubrCallingItself()
    {
        final byte[] loop = { (byte) NUMBER_0, CALLSUBR };
        final List<byte[]> subrs = Collections.singletonList(loop);
        final Type1CharStringParser parser = new Type1CharStringParser("test", null);

        assertThrows(IOException.class, new ThrowingRunnable()
        {
            @Override
            public void run() throws Throwable
            {
                parser.parse(loop, subrs);
            }
        });
    }

    public void testSubrsCallingEachOther()
    {
        final byte[] first = { (byte) (NUMBER_0 + 1), CALLSUBR };
        byte[] second = { (byte) NUMBER_0, CALLSUBR };
        final List<byte[]> subrs = Arrays.asList(first, second);
        final Type1CharStringParser parser = new Type1CharStringParser("test", null);

        assertThrows(IOException.class, new ThrowingRunnable()
        {
            @Override
            public void run() throws Throwable
            {
                parser.parse(first, subrs);
            }
        });
    }

    public void testSubrsNestedUpToLimit() throws IOException
    {
        List<byte[]> subrs = createSubrChain(Type1CharStringParser.MAX_SUBR_NESTING);
        byte[] charString = { (byte) NUMBER_0, CALLSUBR, ENDCHAR };

        final Type1CharStringParser parser = new Type1CharStringParser("test", null);
        List<Object> sequence = parser.parse(charString, subrs);

        assertEquals(Arrays.asList(100, 100, COMMAND_RMOVETO, COMMAND_ENDCHAR), sequence);
    }

    public void testSubrsNestedBeyondLimit()
    {
        final List<byte[]> subrs = createSubrChain(Type1CharStringParser.MAX_SUBR_NESTING + 1);
        final byte[] charString = { (byte) NUMBER_0, CALLSUBR, ENDCHAR };
        final Type1CharStringParser parser = new Type1CharStringParser("test", null);

        assertThrows(IOException.class, new ThrowingRunnable()
        {
            @Override
            public void run() throws Throwable
            {
                parser.parse(charString, subrs);
            }
        });
    }

    public void testSubrsCallingNextTwice() throws InterruptedException
    {
        // each subroutine calls the next one twice: 2^64 calls without a limit for the total work;
        // the chain stays within the nesting limit, so only the limit for the total work stops it
        int count = 64;
        assertTrue(count < Type1CharStringParser.MAX_SUBR_NESTING);
        assertTrue(count <= MAX_SINGLE_BYTE_NUMBER);
        final List<byte[]> subrs = new ArrayList<byte[]>();
        for (int i = 1; i <= count; i++)
        {
            subrs.add(new byte[] { (byte) (NUMBER_0 + i), CALLSUBR, (byte) (NUMBER_0 + i), CALLSUBR,
                    RETURN });
        }
        subrs.add(new byte[] { RETURN });
        final byte[] charString = { (byte) NUMBER_0, CALLSUBR, ENDCHAR };
        final Type1CharStringParser parser = new Type1CharStringParser("test", "a");

        assertIOExceptionWithinTimeout(new ThrowingRunnable()
        {
            @Override
            public void run() throws Throwable
            {
                parser.parse(charString, subrs);
            }
        });
    }

    public void testSubrBytesLimitPerGlyph() throws IOException
    {
        // a subroutine using two thirds of the limit
        byte[] subr = new byte[(int) (Type1CharStringParser.MAX_SUBR_BYTES * 2 / 3)];
        Arrays.fill(subr, (byte) NUMBER_0);
        subr[subr.length - 1] = RETURN;
        final List<byte[]> subrs = Collections.singletonList(subr);
        byte[] callOnce = { (byte) NUMBER_0, CALLSUBR, ENDCHAR };
        final byte[] callTwice = { (byte) NUMBER_0, CALLSUBR, (byte) NUMBER_0, CALLSUBR, ENDCHAR };
        final Type1CharStringParser parser = new Type1CharStringParser("test", "a");

        // the limit applies to each call of parse() separately
        parser.parse(callOnce, subrs);
        parser.parse(callOnce, subrs);
        // calling it twice within one glyph exceeds the limit
        assertThrows(IOException.class, new ThrowingRunnable()
        {
            @Override
            public void run() throws Throwable
            {
                parser.parse(callTwice, subrs);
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

    /**
     * Creates subroutines where each one calls the next one and the last one contains the path.
     */
    private static List<byte[]> createSubrChain(int length)
    {
        // the subroutine numbers must fit the single byte operand encoding
        assertTrue(length - 1 <= MAX_SINGLE_BYTE_NUMBER);
        List<byte[]> subrs = new ArrayList<byte[]>();
        for (int i = 1; i < length; i++)
        {
            subrs.add(new byte[] { (byte) (NUMBER_0 + i), CALLSUBR, RETURN });
        }
        subrs.add(new byte[] { (byte) NUMBER_100, (byte) NUMBER_100, RMOVETO, RETURN });
        return subrs;
    }
}
