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
package org.apache.pdfbox.pdmodel.interactive.digitalsignature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.io.RandomAccessRead;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Tests for the byte range checks of {@link PDSignature}.
 */
class PDSignatureTest
{
    private static final byte[] SIGNATURE_BYTES = { 0x30, (byte) 0x82, 0x01, (byte) 0xAB, 0x7F };

    private static byte[] signedPDF;

    @BeforeAll
    static void createSignedPDF() throws IOException
    {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument())
        {
            doc.addPage(new PDPage());
            doc.save(baos);
        }
        try (PDDocument doc = Loader.loadPDF(baos.toByteArray()))
        {
            PDSignature signature = new PDSignature();
            signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
            signature.setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED);
            doc.addSignature(signature, content ->
            {
                IOUtils.toByteArray(content);
                return SIGNATURE_BYTES;
            });
            baos.reset();
            doc.saveIncremental(baos);
        }
        signedPDF = baos.toByteArray();
    }

    @Test
    void testSignedDocument() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(signedPDF);
             RandomAccessRead pdfFile = new RandomAccessReadBuffer(signedPDF))
        {
            PDSignature signature = doc.getLastSignatureDictionary();
            assertTrue(signature.isByteRangeValid(pdfFile));
            assertTrue(signature.coversWholeDocument(pdfFile));
            assertEquals(SIGNATURE_BYTES.length,
                    countLeadingBytes(signature.getContents(), SIGNATURE_BYTES));
        }
    }

    @Test
    void testAppendedUpdate() throws IOException
    {
        byte[] update = "\n% appended update\n".getBytes(StandardCharsets.US_ASCII);
        byte[] updatedPDF = Arrays.copyOf(signedPDF, signedPDF.length + update.length);
        System.arraycopy(update, 0, updatedPDF, signedPDF.length, update.length);
        try (PDDocument doc = Loader.loadPDF(signedPDF);
             RandomAccessRead pdfFile = new RandomAccessReadBuffer(updatedPDF))
        {
            PDSignature signature = doc.getLastSignatureDictionary();
            assertTrue(signature.isByteRangeValid(pdfFile));
            assertFalse(signature.coversWholeDocument(pdfFile));
        }
    }

    @Test
    void testInvalidByteRange() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(signedPDF);
             RandomAccessRead pdfFile = new RandomAccessReadBuffer(signedPDF))
        {
            PDSignature signature = doc.getLastSignatureDictionary();
            int[] byteRange = signature.getByteRange();
            int[][] invalidRanges = {
                { byteRange[0], byteRange[1], byteRange[2] },
                { byteRange[0], byteRange[1], byteRange[2], byteRange[3], 0, 0 },
                { 1, byteRange[1] - 1, byteRange[2], byteRange[3] },
                { byteRange[0], byteRange[1] + 1, byteRange[2], byteRange[3] },
                { byteRange[0], byteRange[1], byteRange[2] - 1, byteRange[3] + 1 },
                { byteRange[0], byteRange[1], byteRange[2], byteRange[3] + 1 },
                { byteRange[0], byteRange[1], byteRange[2], -1 },
                { byteRange[0], -byteRange[1], byteRange[2], byteRange[3] },
                { byteRange[0], byteRange[2], byteRange[1], byteRange[3] }
            };
            for (int[] invalidRange : invalidRanges)
            {
                setByteRange(signature, invalidRange);
                assertFalse(signature.isByteRangeValid(pdfFile), Arrays.toString(invalidRange));
                assertFalse(signature.coversWholeDocument(pdfFile), Arrays.toString(invalidRange));
            }
            setByteRange(signature, byteRange);
            assertTrue(signature.isByteRangeValid(pdfFile));
        }
    }

    @Test
    void testContentsDifferentFromGap() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(signedPDF);
             RandomAccessRead pdfFile = new RandomAccessReadBuffer(signedPDF))
        {
            PDSignature signature = doc.getLastSignatureDictionary();
            byte[] contents = signature.getContents();
            contents[1] ^= 1;
            signature.setContents(contents);
            assertFalse(signature.isByteRangeValid(pdfFile));
        }
    }

    @Test
    void testGapNotHex() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(signedPDF))
        {
            PDSignature signature = doc.getLastSignatureDictionary();
            int gapStart = signature.getByteRange()[1];

            byte[] modifiedPDF = signedPDF.clone();
            modifiedPDF[gapStart + 3] = 'G';
            try (RandomAccessRead pdfFile = new RandomAccessReadBuffer(modifiedPDF))
            {
                assertFalse(signature.isByteRangeValid(pdfFile));
            }

            modifiedPDF = signedPDF.clone();
            modifiedPDF[gapStart] = '(';
            try (RandomAccessRead pdfFile = new RandomAccessReadBuffer(modifiedPDF))
            {
                assertFalse(signature.isByteRangeValid(pdfFile));
            }
        }
    }

    private static void setByteRange(PDSignature signature, int[] byteRange)
    {
        COSArray array = new COSArray();
        for (int value : byteRange)
        {
            array.add(COSInteger.get(value));
        }
        signature.getCOSObject().setItem(COSName.BYTERANGE, array);
    }

    private static int countLeadingBytes(byte[] contents, byte[] expected)
    {
        int count = 0;
        while (count < expected.length && contents[count] == expected[count])
        {
            count++;
        }
        return count;
    }
}
