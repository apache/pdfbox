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
package org.apache.pdfbox.io;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Compares the readers with an array, doing random reads, peeks, rewinds and seeks, which cross
 * the borders of their chunks, pages, buffers and readers.
 */
class RandomAccessReadPeekRewindTest
{
    private static final int LENGTH = 10000;
    private static final int OPERATIONS = 20000;

    @TempDir
    File tempDir;

    private static byte[] data()
    {
        byte[] data = new byte[LENGTH];
        new Random(LENGTH).nextBytes(data);
        return data;
    }

    @Test
    void testBufferOfArray() throws IOException
    {
        byte[] data = data();
        for (long seed = 0; seed < 5; seed++)
        {
            try (RandomAccessRead reader = new RandomAccessReadBuffer(data))
            {
                check(reader, data, true, seed);
            }
        }
    }

    @Test
    void testBufferOfStream() throws IOException
    {
        byte[] data = data();
        for (long seed = 0; seed < 5; seed++)
        {
            // read in chunks of 4 KB
            try (RandomAccessRead reader = new RandomAccessReadBuffer(new ByteArrayInputStream(data)))
            {
                check(reader, data, true, seed);
            }
        }
    }

    @Test
    void testReadWriteBuffer() throws IOException
    {
        byte[] data = data();
        for (long seed = 0; seed < 5; seed++)
        {
            try (RandomAccessReadWriteBuffer reader = new RandomAccessReadWriteBuffer(1000))
            {
                reader.write(data, 0, 3000);
                reader.write(data, 3000, LENGTH - 3000);
                reader.seek(0);
                check(reader, data, true, seed);
            }
        }
    }

    @Test
    void testBufferedFile() throws IOException
    {
        byte[] data = data();
        File file = new File(tempDir, "data.bin");
        Files.write(file.toPath(), data);
        for (long seed = 0; seed < 5; seed++)
        {
            // pages of 4 KB
            try (RandomAccessRead reader = new RandomAccessReadBufferedFile(file))
            {
                check(reader, data, true, seed);
            }
        }
    }

    @Test
    void testView() throws IOException
    {
        byte[] data = data();
        byte[] viewData = Arrays.copyOfRange(data, 100, LENGTH - 50);
        for (long seed = 0; seed < 5; seed++)
        {
            try (RandomAccessRead parent = new RandomAccessReadBuffer(new ByteArrayInputStream(data));
                    RandomAccessRead reader = parent.createView(100, viewData.length))
            {
                check(reader, viewData, true, seed);
            }
        }
    }

    @Test
    void testSequence() throws IOException
    {
        byte[] data = data();
        for (long seed = 0; seed < 5; seed++)
        {
            try (RandomAccessRead reader = new SequenceRandomAccessRead(Arrays.asList(
                    new RandomAccessReadBuffer(Arrays.copyOfRange(data, 0, 3000)),
                    new RandomAccessReadBuffer(new ByteArrayInputStream(Arrays.copyOfRange(data, 3000, 3001))),
                    new RandomAccessReadBuffer(new ByteArrayInputStream(Arrays.copyOfRange(data, 3001, LENGTH))))))
            {
                check(reader, data, true, seed);
            }
        }
    }

    @Test
    void testNonSeekable() throws IOException
    {
        byte[] data = data();
        for (long seed = 0; seed < 5; seed++)
        {
            try (RandomAccessRead reader = new NonSeekableRandomAccessReadInputStream(
                    new ByteArrayInputStream(data)))
            {
                check(reader, data, false, seed);
            }
        }
    }

    private static void check(RandomAccessRead reader, byte[] data, boolean seekable, long seed)
            throws IOException
    {
        Random random = new Random(seed);
        int position = 0;
        // a reader that can't seek can only rewind what was read since the last rewind
        int rewindable = 0;
        for (int i = 0; i < OPERATIONS; i++)
        {
            String context = "seed " + seed + ", operation " + i + ", position " + position;
            int operation = random.nextInt(seekable ? 6 : 5);
            switch (operation)
            {
            case 0:
            case 1:
                // single bytes, as the parsers read
                int count = 1 + random.nextInt(operation == 0 ? 3 : 300);
                for (int j = 0; j < count; j++)
                {
                    assertEquals(position < data.length ? data[position] & 0xff : -1, reader.peek(),
                            context);
                    assertEquals(position < data.length ? data[position] & 0xff : -1, reader.read(),
                            context);
                    if (position < data.length)
                    {
                        position++;
                        rewindable++;
                    }
                }
                break;
            case 2:
                int bytes = random.nextInt(Math.min(seekable ? position : rewindable, 2048) + 1);
                reader.rewind(bytes);
                position -= bytes;
                rewindable = 0;
                break;
            case 3:
                byte[] buffer = new byte[1 + random.nextInt(5000)];
                int read = reader.read(buffer, 0, buffer.length);
                if (position == data.length)
                {
                    assertEquals(-1, read, context);
                }
                else
                {
                    // fewer bytes than asked may be read, at the end of a chunk or reader
                    assertEquals(true, read > 0, context);
                    assertEquals(true, read <= Math.min(buffer.length, data.length - position), context);
                    for (int j = 0; j < read; j++)
                    {
                        assertEquals(data[position + j], buffer[j], context);
                    }
                    position += read;
                    rewindable += read;
                }
                break;
            case 4:
                // a reader that can't seek only knows the end after trying to read beyond it
                if (seekable || position < data.length)
                {
                    assertEquals(position >= data.length, reader.isEOF(), context);
                }
                break;
            default:
                position = random.nextInt(data.length + 1);
                reader.seek(position);
                break;
            }
            assertEquals(position, reader.getPosition(), context);
        }
    }
}
