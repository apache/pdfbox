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

package org.apache.pdfbox.pdfparser;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.junit.jupiter.api.Test;

class TestBaseParser
{

    @Test
    void testBaseParserStackOverflow()
    {
        // PDFBOX-6041
        try (InputStream is = TestBaseParser.class.getResourceAsStream("PDFBOX-6041-example.pdf"))
        {
            Loader.loadPDF(new RandomAccessReadBuffer(is)).close();
        }
        catch (IOException exception)
        {
            assertEquals("Missing root object specification in trailer.", exception.getMessage());
        }
    }

    @Test
    void testReadLiteralStringEndOfLineMarkers() throws IOException
    {
        // PDFBOX-6337: ISO 32000-1 7.3.4.2 literal string EOL rules
        assertLiteralString("a\nb", "(a\r\nb)");
        assertLiteralString("c\nd", "(c\rd)");
        assertLiteralString("x\ny", "(x\ny)");
        assertLiteralString("a\n\nb", "(a\r\rb)");
        assertLiteralString("e\nf", "(e\\\n\nf)");
        assertLiteralString("e\nf", "(e\\\n\rf)");
        assertLiteralString("e\nf", "(e\\\r\n\nf)");
        assertLiteralString("e\nf", "(e\\\r\n\r\nf)");
        assertLiteralString("e\nf", "(e\\\r\r\nf)");
        assertLiteralString("gh", "(g\\\r\nh)");
        assertLiteralString("gh", "(g\\\rh)");
        assertLiteralString("gh", "(g\\\nh)");
        assertLiteralString("a\r\nb", "(a\\r\\nb)");
        assertLiteralString("\r", "(\\015)");
        assertLiteralString("\001\nb", "(\\1\r\nb)");
        assertLiteralString("a\n", "(a\r)");
        assertLiteralString("a\n", "(a\r\n)");
        assertLiteralString("a", "(a\\\r)");
        assertLiteralString("a", "(a\\\r\n)");
        assertLiteralString("a\n", "(a\r");
        assertLiteralString("a", "(a\\\r");

        // Verify stream position is preserved immediately after closing parenthesis
        for (String[] pair : new String[][] {
                { "a\nb", "(a\r\nb) " },
                { "a\n", "(a\r) " },
                { "a", "(a\\\r) " } })
        {
            try (RandomAccessReadBuffer buffer = new RandomAccessReadBuffer(
                    pair[1].getBytes(StandardCharsets.ISO_8859_1)))
            {
                BaseParser parser = new BaseParser(buffer)
                {
                };
                assertArrayEquals(pair[0].getBytes(StandardCharsets.ISO_8859_1),
                        parser.readLiteralString());
                assertEquals(' ', buffer.read());
            }
        }
    }

    private void assertLiteralString(String expected, String literal) throws IOException
    {
        try (RandomAccessReadBuffer buffer = new RandomAccessReadBuffer(
                literal.getBytes(StandardCharsets.ISO_8859_1)))
        {
            BaseParser parser = new BaseParser(buffer)
            {
            };
            assertArrayEquals(expected.getBytes(StandardCharsets.ISO_8859_1),
                    parser.readLiteralString());
        }
    }

}
