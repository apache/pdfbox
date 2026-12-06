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

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;

import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.junit.jupiter.api.Test;

class KerningTableTest
{
    /**
     * An Apple kerning table with one subtable that declares 10 million of them.
     */
    @Test
    void testSubtableCountLargerThanTable() throws IOException
    {
        assumeTrue(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean);
        com.sun.management.ThreadMXBean threadBean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        assumeTrue(threadBean.isThreadAllocatedMemorySupported());
        threadBean.setThreadAllocatedMemoryEnabled(true);
        // load and initialize the classes and the logging of the warning first
        readTable(createAppleKerningTable(2));

        byte[] data = createAppleKerningTable(10_000_000);
        long threadId = Thread.currentThread().getId();
        long allocatedBefore = threadBean.getThreadAllocatedBytes(threadId);
        IOException exception = readTable(data);
        long allocated = threadBean.getThreadAllocatedBytes(threadId) - allocatedBefore;

        assertTrue(allocated < 1024 * 1024, allocated + " bytes allocated");
        assertNull(exception);
    }

    private static IOException readTable(byte[] data)
    {
        KerningTable table = new KerningTable();
        table.setLength(data.length);
        try
        {
            table.read(null, new RandomAccessReadDataStream(new RandomAccessReadBuffer(data)));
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
