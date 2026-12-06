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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.junit.jupiter.api.Test;

class NamingTableTest
{
    private static final int STRING_LENGTH = 32768;

    /**
     * The strings of a naming table of format 1 start after the language tag records, at the
     * offset given in the header.
     */
    @Test
    void testFormat1() throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        byte[] family = "Family".getBytes(StandardCharsets.UTF_16BE);
        byte[] psName = "PSName".getBytes(StandardCharsets.US_ASCII);
        byte[] languageTag = "en".getBytes(StandardCharsets.UTF_16BE);
        out.writeShort(1); // format
        out.writeShort(2); // count
        out.writeShort(6 + 2 * 12 + 2 + 4); // storage offset
        writeNameRecord(out, NameRecord.PLATFORM_WINDOWS, NameRecord.ENCODING_WINDOWS_UNICODE_BMP,
                NameRecord.LANGUAGE_WINDOWS_EN_US, NameRecord.NAME_FONT_FAMILY_NAME,
                family.length, 0);
        writeNameRecord(out, NameRecord.PLATFORM_MACINTOSH, NameRecord.ENCODING_MACINTOSH_ROMAN,
                NameRecord.LANGUAGE_MACINTOSH_ENGLISH, NameRecord.NAME_POSTSCRIPT_NAME,
                psName.length, family.length);
        out.writeShort(1); // language tag count
        out.writeShort(languageTag.length);
        out.writeShort(family.length + psName.length);
        out.write(family);
        out.write(psName);
        out.write(languageTag);

        NamingTable table = readTable(bytes.toByteArray());
        assertEquals("Family", table.getFontFamily());
        assertEquals("PSName", table.getPostScriptName());
    }

    /**
     * Name records referring to the same string get the same string, which is read only once.
     */
    @Test
    void testSameStrings() throws IOException
    {
        com.sun.management.ThreadMXBean threadBean = getThreadBean();
        // load and initialize the classes first
        readTable(createNamingTable(2, 0));

        byte[] data = createNamingTable(2000, 0);
        long threadId = Thread.currentThread().getId();
        long allocatedBefore = threadBean.getThreadAllocatedBytes(threadId);
        NamingTable table = readTable(data);
        long allocated = threadBean.getThreadAllocatedBytes(threadId) - allocatedBefore;

        assertTrue(allocated < 8 * 1024 * 1024, allocated + " bytes allocated");
        List<NameRecord> nameRecords = table.getNameRecords();
        assertEquals(2000, nameRecords.size());
        String string = nameRecords.get(0).getString();
        assertEquals(STRING_LENGTH, string.length());
        for (NameRecord nr : nameRecords)
        {
            assertSame(string, nr.getString());
        }
    }

    /**
     * The length of all strings read is limited, if the strings of many name records overlap.
     */
    @Test
    void testOverlappingStrings() throws IOException
    {
        com.sun.management.ThreadMXBean threadBean = getThreadBean();
        // load and initialize the classes and the logging of the warning first
        readTable(createNamingTable(200, 1));

        byte[] data = createNamingTable(2000, 1);
        long threadId = Thread.currentThread().getId();
        long allocatedBefore = threadBean.getThreadAllocatedBytes(threadId);
        NamingTable table = readTable(data);
        long allocated = threadBean.getThreadAllocatedBytes(threadId) - allocatedBefore;

        assertTrue(allocated < 8 * 1024 * 1024, allocated + " bytes allocated");
        List<NameRecord> nameRecords = table.getNameRecords();
        assertEquals(2000, nameRecords.size());
        assertEquals(STRING_LENGTH, nameRecords.get(0).getString().length());
        assertNull(nameRecords.get(1999).getString());
    }

    /**
     * Name records beyond the end of the table are ignored.
     */
    @Test
    void testCountLargerThanTable() throws IOException
    {
        byte[] data = createNamingTable(1, 0);
        // declare 65535 name records
        data[2] = (byte) 0xFF;
        data[3] = (byte) 0xFF;
        NamingTable table = readTable(data);
        assertEquals((data.length - 6) / 12, table.getNameRecords().size());
    }

    private static com.sun.management.ThreadMXBean getThreadBean()
    {
        assumeTrue(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean);
        com.sun.management.ThreadMXBean threadBean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        assumeTrue(threadBean.isThreadAllocatedMemorySupported());
        threadBean.setThreadAllocatedMemoryEnabled(true);
        return threadBean;
    }

    private static NamingTable readTable(byte[] data) throws IOException
    {
        NamingTable table = new NamingTable();
        table.setLength(data.length);
        table.read(null, new RandomAccessReadDataStream(new RandomAccessReadBuffer(data)));
        return table;
    }

    /**
     * Creates a naming table of format 0 with the given number of name records, whose strings
     * have a length of 32768 bytes and start at the given distance from each other.
     */
    private static byte[] createNamingTable(int count, int distance) throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(0); // format
        out.writeShort(count);
        out.writeShort(6 + count * 12); // storage offset
        for (int i = 0; i < count; i++)
        {
            writeNameRecord(out, NameRecord.PLATFORM_MACINTOSH,
                    NameRecord.ENCODING_MACINTOSH_ROMAN, NameRecord.LANGUAGE_MACINTOSH_ENGLISH,
                    256, STRING_LENGTH, i * distance);
        }
        out.write(new byte[STRING_LENGTH + count * distance]);
        return bytes.toByteArray();
    }

    private static void writeNameRecord(DataOutputStream out, int platformId, int encodingId,
            int languageId, int nameId, int length, int offset) throws IOException
    {
        out.writeShort(platformId);
        out.writeShort(encodingId);
        out.writeShort(languageId);
        out.writeShort(nameId);
        out.writeShort(length);
        out.writeShort(offset);
    }
}
