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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.io.RandomAccessBuffer;
import org.apache.pdfbox.io.RandomAccessRead;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.SignatureInterface;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDField;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;
import org.junit.Test;

/**
 * Tests that the signature is written into the signature dictionary added with
 * {@link PDDocument#addSignature(PDSignature, SignatureInterface)}.
 */
public class COSWriterSignatureTest
{
    private static final byte[] SIGNATURE_BYTES = { 0x30, (byte) 0x82, 0x01, (byte) 0xAB, 0x7F };

    private static final int[] PLACEHOLDER_BYTE_RANGE = { 0, 1000000000, 1000000000, 1000000000 };

    private static final String OTHER_FIELD = "Other";

    private static final SignatureInterface SIGNER = new SignatureInterface()
    {
        @Override
        public byte[] sign(InputStream content) throws IOException
        {
            IOUtils.toByteArray(content);
            return SIGNATURE_BYTES;
        }
    };

    /**
     * Creates a document with an unsigned signature field whose signature dictionary is a direct
     * object of the AcroForm and of the page annotations, so that it is written again in the
     * incremental update, before and after the added signature.
     */
    private static byte[] createDocumentWithUnsignedField() throws IOException
    {
        PDDocument doc = new PDDocument();
        try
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
            COSString contents = new COSString(new byte[100]);
            contents.setForceHexForm(true);
            signature.setItem(COSName.CONTENTS, contents);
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
        finally
        {
            doc.close();
        }
    }

    @Test
    public void testSignatureWrittenIntoAddedDictionary() throws IOException
    {
        byte[] signedPDF;
        PDDocument doc = PDDocument.load(createDocumentWithUnsignedField());
        try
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
        finally
        {
            doc.close();
        }

        doc = PDDocument.load(signedPDF);
        RandomAccessRead pdfFile = new RandomAccessBuffer(signedPDF);
        try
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
        finally
        {
            pdfFile.close();
            doc.close();
        }
    }

    @Test
    public void testSigningRequiresAddedSignature() throws IOException
    {
        byte[] pdf = createDocumentWithUnsignedField();
        PDDocument doc = PDDocument.load(pdf);
        try
        {
            doc.saveIncrementalForExternalSigning(new ByteArrayOutputStream());
            fail("IllegalStateException expected");
        }
        catch (IllegalStateException ex)
        {
            // expected
        }
        finally
        {
            doc.close();
        }

        doc = PDDocument.load(pdf);
        RandomAccessRead input = new RandomAccessBuffer(pdf);
        try
        {
            COSWriter writer = new COSWriter(new ByteArrayOutputStream(), input);
            writer.write(doc, SIGNER);
            fail("IllegalStateException expected");
        }
        catch (IllegalStateException ex)
        {
            // expected
        }
        finally
        {
            input.close();
            doc.close();
        }
    }

    @Test
    public void testIncrementalSaveWithoutAddedSignature() throws IOException
    {
        byte[] pdf = createDocumentWithUnsignedField();
        byte[] updatedPDF;
        PDDocument doc = PDDocument.load(pdf);
        try
        {
            doc.getDocumentCatalog().getAcroForm().getCOSObject().setNeedToBeUpdated(true);
            doc.getDocumentCatalog().getCOSObject().setNeedToBeUpdated(true);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.saveIncremental(baos);
            updatedPDF = baos.toByteArray();
        }
        finally
        {
            doc.close();
        }
        assertTrue(updatedPDF.length > pdf.length);
        doc = PDDocument.load(updatedPDF);
        try
        {
            PDSignatureField field = (PDSignatureField) doc.getDocumentCatalog().getAcroForm()
                    .getField(OTHER_FIELD);
            assertArrayEquals(PLACEHOLDER_BYTE_RANGE, field.getSignature().getByteRange());
            assertEquals(100, field.getSignature().getContents().length);
        }
        finally
        {
            doc.close();
        }
    }
}
