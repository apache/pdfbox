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
package org.apache.pdfbox.pdmodel.common.function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.lang.reflect.Method;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSFloat;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.junit.Test;

/**
 * The sample table of a type 0 function must not be allocated from the declared /Size alone.
 */
public class TestPDFunctionType0
{
    /**
     * A function that declares a million samples, but has no sample data.
     */
    @Test
    public void testSizeLargerThanSampleData() throws Exception
    {
        ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
        Method getAllocatedBytes;
        try
        {
            // com.sun.management.ThreadMXBean, not available on all JVMs
            getAllocatedBytes = Class.forName("com.sun.management.ThreadMXBean")
                    .getMethod("getThreadAllocatedBytes", long.class);
        }
        catch (ClassNotFoundException ex)
        {
            getAllocatedBytes = null;
        }
        assumeTrue(getAllocatedBytes != null
                && getAllocatedBytes.getDeclaringClass().isInstance(threadBean));
        // load and initialize the classes first
        createFunction(new int[] { 2 }, new byte[0]).eval(new float[] { 0.5f });

        PDFunctionType0 function = createFunction(new int[] { 1000000 }, new byte[0]);
        long threadId = Thread.currentThread().getId();
        long allocatedBefore = (Long) getAllocatedBytes.invoke(threadBean, threadId);
        float[] result = function.eval(new float[] { 0.5f });
        long allocated = (Long) getAllocatedBytes.invoke(threadBean, threadId) - allocatedBefore;

        assertEquals(0, result[0], 0);
        assertTrue(allocated + " bytes allocated", allocated < 1024 * 1024);
    }

    /**
     * A function whose number of samples overflows an int.
     */
    @Test
    public void testSizeOverflow() throws IOException
    {
        PDFunctionType0 function = createFunction(new int[] { 65536, 65536 }, new byte[4]);

        assertEquals(0, function.eval(new float[] { 0.5f, 0.5f })[0], 0);
    }

    /**
     * Creates a type 0 function with the given /Size, one output value and 8 bits per sample.
     */
    private static PDFunctionType0 createFunction(int[] size, byte[] data) throws IOException
    {
        COSStream stream = new COSStream();
        stream.setInt(COSName.FUNCTION_TYPE, 0);
        COSArray domain = new COSArray();
        COSArray sizeArray = new COSArray();
        for (int s : size)
        {
            domain.add(COSInteger.ZERO);
            domain.add(COSInteger.ONE);
            sizeArray.add(COSInteger.get(s));
        }
        stream.setItem(COSName.DOMAIN, domain);
        COSArray range = new COSArray();
        range.add(COSInteger.ZERO);
        range.add(new COSFloat(1));
        stream.setItem(COSName.RANGE, range);
        stream.setItem(COSName.SIZE, sizeArray);
        stream.setInt(COSName.BITS_PER_SAMPLE, 8);
        OutputStream out = stream.createOutputStream();
        try
        {
            out.write(data);
        }
        finally
        {
            out.close();
        }
        return new PDFunctionType0(stream);
    }
}
