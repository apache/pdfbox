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
package org.apache.pdfbox.pdfwriter;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.io.RandomAccessRead;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.SignatureInterface;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDField;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;
import org.junit.jupiter.api.Test;

/**
 * Tests that the signature is written into the signature dictionary added with
 * {@link PDDocument#addSignature(PDSignature, SignatureInterface)}.
 */
class COSWriterSignatureTest
{
    private static final byte[] SIGNATURE_BYTES = { 0x30, (byte) 0x82, 0x01, (byte) 0xAB, 0x7F };

    private static final int[] PLACEHOLDER_BYTE_RANGE = { 0, 1000000000, 1000000000, 1000000000 };

    private static final String OTHER_FIELD = "Other";

    private static final SignatureInterface SIGNER = content ->
    {
        IOUtils.toByteArray(content);
        return SIGNATURE_BYTES;
    };

    /**
     * Creates a document with an unsigned signature field whose signature dictionary is a direct
     * object of the AcroForm and of the page annotations, so that it is written again in the
     * incremental update, before and after the added signature.
     */
    private static byte[] createDocumentWithUnsignedField() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDAcroForm acroForm = new PDAcroForm(doc);
            doc.getDocumentCatalog().setAcroForm(acroForm);

            COSArray byteRange = new COSArray();
            for (int value : PLACEHOLDER_BYTE_RANGE)
            {
                byteRange.add(COSInteger.get(value));
            }
            COSDictionary signature = new COSDictionary();
            signature.setItem(COSName.TYPE, COSName.SIG);
            signature.setItem(COSName.FILTER, COSName.ADOBE_PPKLITE);
            signature.setItem(COSName.SUB_FILTER, COSName.ADBE_PKCS7_DETACHED);
            signature.setItem(COSName.BYTERANGE, byteRange);
            signature.setItem(COSName.CONTENTS, new COSString(new byte[100], true));
            signature.setDirect(true);

            COSDictionary field = new COSDictionary();
            field.setItem(COSName.TYPE, COSName.ANNOT);
            field.setItem(COSName.SUBTYPE, COSName.WIDGET);
            field.setItem(COSName.RECT, new COSArray());
            field.setItem(COSName.FT, COSName.SIG);
            field.setString(COSName.T, OTHER_FIELD);
            field.setItem(COSName.V, signature);
            field.setDirect(true);

            COSArray fields = new COSArray();
            fields.add(field);
            acroForm.getCOSObject().setItem(COSName.FIELDS, fields);
            COSArray annots = new COSArray();
            annots.add(field);
            page.getCOSObject().setItem(COSName.ANNOTS, annots);

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            return baos.toByteArray();
        }
    }

    @Test
    void testSignatureWrittenIntoAddedDictionary() throws IOException
    {
        byte[] signedPDF;
        try (PDDocument doc = Loader.loadPDF(createDocumentWithUnsignedField()))
        {
            PDSignature signature = new PDSignature();
            signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
            signature.setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED);
            doc.addSignature(signature, SIGNER);
            assertSame(signature, doc.getAddedSignature());
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.saveIncremental(baos);
            signedPDF = baos.toByteArray();
        }

        try (PDDocument doc = Loader.loadPDF(signedPDF);
             RandomAccessRead pdfFile = new RandomAccessReadBuffer(signedPDF))
        {
            PDSignature added = null;
            PDSignature other = null;
            for (PDField field : doc.getDocumentCatalog().getAcroForm().getFieldTree())
            {
                if (field instanceof PDSignatureField)
                {
                    PDSignature signature = ((PDSignatureField) field).getSignature();
                    if (OTHER_FIELD.equals(field.getPartialName()))
                    {
                        other = signature;
                    }
                    else
                    {
                        added = signature;
                    }
                }
            }
            assertNotNull(added);
            assertNotNull(other);

            assertTrue(added.coversWholeDocument(pdfFile));
            byte[] contents = added.getContents();
            assertArrayEquals(SIGNATURE_BYTES, Arrays.copyOf(contents, SIGNATURE_BYTES.length));

            assertArrayEquals(PLACEHOLDER_BYTE_RANGE, other.getByteRange());
            assertArrayEquals(new byte[100], other.getContents());
        }
    }

    @Test
    void testSigningRequiresAddedSignature() throws IOException
    {
        byte[] pdf = createDocumentWithUnsignedField();
        try (PDDocument doc = Loader.loadPDF(pdf))
        {
            assertThrows(IllegalStateException.class,
                    () -> doc.saveIncrementalForExternalSigning(new ByteArrayOutputStream()));
        }
        try (PDDocument doc = Loader.loadPDF(pdf);
             RandomAccessRead input = new RandomAccessReadBuffer(pdf))
        {
            COSWriter writer = new COSWriter(new ByteArrayOutputStream(), input);
            assertThrows(IllegalStateException.class, () -> writer.write(doc, SIGNER));
        }
    }

    @Test
    void testIncrementalSaveWithoutAddedSignature() throws IOException
    {
        byte[] pdf = createDocumentWithUnsignedField();
        byte[] updatedPDF;
        try (PDDocument doc = Loader.loadPDF(pdf))
        {
            doc.getDocumentCatalog().getAcroForm().getCOSObject().setNeedToBeUpdated(true);
            doc.getDocumentCatalog().getCOSObject().setNeedToBeUpdated(true);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.saveIncremental(baos);
            updatedPDF = baos.toByteArray();
        }
        assertTrue(updatedPDF.length > pdf.length);
        try (PDDocument doc = Loader.loadPDF(updatedPDF))
        {
            PDSignatureField field = (PDSignatureField) doc.getDocumentCatalog().getAcroForm()
                    .getField(OTHER_FIELD);
            assertArrayEquals(PLACEHOLDER_BYTE_RANGE, field.getSignature().getByteRange());
            assertEquals(100, field.getSignature().getContents().length);
        }
    }
}
