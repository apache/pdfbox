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
package org.apache.pdfbox.cos;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import junit.framework.Test;
import junit.framework.TestSuite;

import org.apache.pdfbox.pdfwriter.COSWriter;
import org.junit.Assert;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNotEquals;

/**
 * A test case for COSInteger
 *
 * @author Koch
 */
public class TestCOSInteger extends TestCOSNumber
{
    public void setUp() throws IOException
    {
        testCOSBase = COSNumber.get("0");
    }

    /**
     * Tests equals() - ensures that the Object.equals() contract is obeyed. These are tested over
     * a range of arbitrary values to ensure Consistency, Reflexivity, Symmetry, Transitivity and
     * non-nullity.
     */
    public void testEquals()
    {
        // Consistency
        for (int i = -1000; i < 3000; i += 200)
        {
            COSInteger test1 = COSInteger.get(i);
            COSInteger test2 = COSInteger.get(i);
            COSInteger test3 = COSInteger.get(i);
            // Reflexive (x == x)
            Assert.assertEquals(test1, test1);
            // Symmetric is preserved ( x==y then y===x)
            Assert.assertEquals(test2, test1);
            Assert.assertEquals(test1, test2);
            // Transitive (if x==y && y==z then x===z)
            Assert.assertEquals(test1, test2);
            Assert.assertEquals(test2, test3);
            Assert.assertEquals(test1, test3);

            COSInteger test4 = COSInteger.get(i + 1);
            Assert.assertNotEquals(test4, test1);
        }
    }

    /**
     * Tests hashCode() - ensures that the Object.hashCode() contract is obeyed over a range of
     * arbitrary values.
     */
    public void testHashCode()
    {
        for (int i = -1000; i < 3000; i += 200)
        {
            COSInteger test1 = COSInteger.get(i);
            COSInteger test2 = COSInteger.get(i);
            Assert.assertEquals(test1.hashCode(), test2.hashCode());
            
            COSInteger test3 = COSInteger.get(i + 1);
            assertNotSame(test3.hashCode(), test1.hashCode());
        }
    }

    @Override
    public void testFloatValue()
    {
        for (int i = -1000; i < 3000; i += 200)
        {
            assertEquals((float) i, COSInteger.get(i).floatValue());
        }
    }

    @Override
    public void testDoubleValue()
    {
        for (int i = -1000; i < 3000; i += 200)
        {
            assertEquals((double) i, COSInteger.get(i).doubleValue());
        }
    }

    @Override
    public void testIntValue()
    {
        for (int i = -1000; i < 3000; i += 200)
        {
            Assert.assertEquals(i, COSInteger.get(i).intValue());
        }
    }

    @Override
    public void testLongValue()
    {
        for (int i = -1000; i < 3000; i += 200)
        {
            Assert.assertEquals((long) i, COSInteger.get(i).longValue());
        }
    }

    @Override
    public void testAccept()
    {
        ByteArrayOutputStream outStream = new ByteArrayOutputStream();
        COSWriter visitor = new COSWriter(outStream);
        int index = 0;
        try
        {
            for (int i = -1000; i < 3000; i += 200)
            {
                index = i;
                COSInteger cosInt = COSInteger.get(i);
                cosInt.accept(visitor);
                assertArrayEquals(String.valueOf(i).getBytes("ISO-8859-1"), outStream.toByteArray());
                outStream.reset();
            }
        }
        catch (Exception e)
        {
            fail("Failed to write " + index + " exception: " + e.getMessage());
        }
    }

    /**
     * Tests writePDF() - this method takes an {@link java.io.OutputStream} and writes this object to it.
     */
    public void testWritePDF()
    {
        ByteArrayOutputStream outStream = new ByteArrayOutputStream();
        int index = 0;
        try
        {
            for (int i = -1000; i < 3000; i += 200)
            {
                index = i;
                COSInteger cosInt = COSInteger.get(i);
                cosInt.writePDF(outStream);
                assertArrayEquals(String.valueOf(i).getBytes("ISO-8859-1"), outStream.toByteArray());
                outStream.reset();
            }
        }
        catch (Exception e)
        {
            fail("Failed to write " + index + " exception: " + e.getMessage());
        }
    }

    public void testIntegerEqualsDoesNotTruncate()
    {
        long l = 0x100000000l;
        COSInteger reallyLong = COSInteger.get(l);
        COSInteger zero = COSInteger.ZERO;
        assertNotEquals(zero, reallyLong);
        assertEquals(l, reallyLong.longValue());
    }

    /**
     * This will get the suite of test that this class holds.
     *
     * @return All of the tests that this class holds.
     */
    public static Test suite()
    {
        return new TestSuite(TestCOSInteger.class);
    }
}
