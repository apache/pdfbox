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

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.lang.reflect.Method;

import org.junit.Test;

public class KerningTableTest
{
    /**
     * An Apple kerning table with one subtable that declares 10 million of them.
     */
    @Test
    public void testSubtableCountLargerThanTable() throws Exception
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
        // load and initialize the classes and the logging of the warning first
        readTable(createAppleKerningTable(2));

        byte[] data = createAppleKerningTable(10000000);
        long threadId = Thread.currentThread().getId();
        long allocatedBefore = (Long) getAllocatedBytes.invoke(threadBean, threadId);
        IOException exception = readTable(data);
        long allocated = (Long) getAllocatedBytes.invoke(threadBean, threadId) - allocatedBefore;

        assertTrue(allocated + " bytes allocated", allocated < 1024 * 1024);
        assertNull(exception);
    }

    private static IOException readTable(byte[] data)
    {
        KerningTable table = new KerningTable(null);
        table.setLength(data.length);
        try
        {
            table.read(null, new MemoryTTFDataStream(new ByteArrayInputStream(data)));
            return null;
        }
        catch (IOException ex)
        {
            return ex;
        }
    }

    /**
     * Creates an Apple kerning table with one empty subtable which declares the given number of
     * subtables.
     */
    private static byte[] createAppleKerningTable(int numSubtables) throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x00010000); // version
        out.writeInt(numSubtables);
        out.writeInt(8); // subtable length
        out.writeShort(0); // coverage
        out.writeShort(0); // tupleIndex
        return bytes.toByteArray();
    }
}
