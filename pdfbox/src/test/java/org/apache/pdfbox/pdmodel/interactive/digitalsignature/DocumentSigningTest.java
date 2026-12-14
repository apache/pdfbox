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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Security;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageTree;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.SecurityProvider;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.visible.PDVisibleSigProperties;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.visible.PDVisibleSignDesigner;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDField;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.util.Hex;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cms.CMSException;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.SignerInformation;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder;
import org.bouncycastle.crypto.prng.FixedSecureRandom;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.util.Selector;
import org.bouncycastle.util.Store;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

/**
 * Tests for signing documents with {@link PDDocument#addSignature(PDSignature, SignatureInterface,
 * SignatureOptions)} and {@link PDDocument#saveIncrementalForExternalSigning(OutputStream)}. Each
 * test runs twice: once with a {@link SignatureInterface} and once with external signing. Tests
 * that don't depend on that only run once.
 * <p>
 * These tests were moved from the examples module (PDFBOX-6423). They don't need network access.
 */
@RunWith(Parameterized.class)
public class DocumentSigningTest
{
    private static final File IN_DIR =
            new File("src/test/resources/org/apache/pdfbox/pdmodel/interactive/digitalsignature");
    private static final File OUT_DIR = new File("target/test-output/signing");
    private static final File TARGET_PDF_DIR = new File("target/pdfs");
    private static final File JPEG_FILE = new File(IN_DIR, "stamp.jpg");

    private static TestSigner signer;

    /**
     * Whether signing is done with external signing ({@code true}) or with a SignatureInterface
     * ({@code false}).
     */
    @Parameterized.Parameter
    public boolean externallySign;

    @Parameterized.Parameters
    public static Collection<Boolean> signingTypes()
    {
        return Arrays.asList(false, true);
    }

    @BeforeClass
    public static void init() throws IOException, GeneralSecurityException
    {
        Security.addProvider(SecurityProvider.getProvider());
        signer = new TestSigner();
        OUT_DIR.mkdirs();
    }

    /**
     * Signs a PDF using the "adbe.pkcs7.detached" SubFilter with the SHA-256 digest.
     */
    @Test
    public void testSignDetachedWithSha256()
            throws IOException, GeneralSecurityException, CMSException, OperatorCreationException
    {
        File inFile = new File(IN_DIR, "sign_me.pdf");
        File outFile = new File(OUT_DIR, outputFileName("signed"));

        signDetached(inFile, outFile, null, externallySign);

        checkSignature(inFile, outFile);
    }

    /**
     * Signs a PDF with a visible signature built by {@link PDVisibleSignDesigner}.
     */
    @Test
    public void testSignWithVisibleSignatureFromDesigner()
            throws IOException, GeneralSecurityException, CMSException, OperatorCreationException
    {
        File inFile = new File(IN_DIR, "sign_me_visible.pdf");
        File outFile = new File(OUT_DIR, outputFileName("signed_visible"));

        signVisible(inFile, outFile, 0, 0, null, externallySign);

        checkSignature(inFile, outFile);
    }

    /**
     * PDFBOX-3978: sign an existing signature field visibly and externally, in a file that has
     * been signed before.
     */
    @Test
    public void testSignExistingFieldOfSignedFileExternally()
            throws IOException, GeneralSecurityException, CMSException, OperatorCreationException
    {
        if (!externallySign)
        {
            return; // the parameter isn't used, run only once
        }

        File inFile = new File(OUT_DIR, "EmptySignatureForm.pdf");
        File signedFile1 = new File(OUT_DIR, "EmptySignatureForm-signed1.pdf");
        File signedFile2 = new File(OUT_DIR, "EmptySignatureForm-signed2.pdf");

        createEmptySignatureForm(inFile);

        signDetached(inFile, signedFile1, null, false);
        checkSignature(inFile, signedFile1);
        PDDocument doc = PDDocument.load(signedFile1);
        try
        {
            assertEquals(1, doc.getSignatureDictionaries().size());
        }
        finally
        {
            doc.close();
        }

        signVisible(signedFile1, signedFile2, 0, 0, "Signature1", true);
        checkSignature(signedFile1, signedFile2);
        doc = PDDocument.load(signedFile2);
        try
        {
            assertEquals(2, doc.getSignatureDictionaries().size());
        }
        finally
        {
            doc.close();
        }
    }

    /**
     * PDFBOX-5243: sign an encrypted file visibly twice; both signature widgets must be on the
     * page.
     */
    @Test
    public void testAddSecondVisibleSignatureToEncryptedFile()
            throws IOException, GeneralSecurityException, CMSException, OperatorCreationException
    {
        File inFile = new File(TARGET_PDF_DIR, "PDFBOX-2469-FormI-9-English.pdf");
        File signedFile1 = new File(OUT_DIR, outputFileName("2signed_visible"));
        File signedFile2 = new File(OUT_DIR, outputFileName("2signed_visible_signed_visible"));

        signVisible(inFile, signedFile1, 0, 0, null, externallySign);
        checkSignature(inFile, signedFile1);

        signVisible(signedFile1, signedFile2, 200, 100, null, externallySign);
        checkSignature(signedFile1, signedFile2);

        PDDocument doc = PDDocument.load(signedFile2);
        try
        {
            List<PDAnnotation> annotations = doc.getPage(0).getAnnotations();
            assertEquals(2, annotations.size());
        }
        finally
        {
            doc.close();
        }
    }

    /**
     * PDFBOX-3811: calling saveIncrementalForExternalSigning() more than once must bring the same
     * result.
     */
    @Test
    public void testRepeatedExternalSigningSaveGivesSameResult()
            throws IOException, GeneralSecurityException
    {
        if (!externallySign)
        {
            return; // the parameter isn't used, run only once
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        PDDocument document = new PDDocument();
        try
        {
            PDPage page = new PDPage();
            document.addPage(page);
            new PDPageContentStream(document, page).close();
            document.save(baos);
        }
        finally
        {
            document.close();
        }

        document = PDDocument.load(baos.toByteArray());
        try
        {
            // for stable digest
            document.setDocumentId(12345L);

            PDSignature signature = new PDSignature();
            signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
            signature.setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED);
            document.addSignature(signature);
            int[] reserveByteRange = signature.getByteRange();

            String digestString = calculateDigestString(document
                    .saveIncrementalForExternalSigning(new ByteArrayOutputStream())
                    .getContent());
            try
            {
                document.saveIncrementalForExternalSigning(new ByteArrayOutputStream());
                fail("IllegalStateException should have been thrown");
            }
            catch (IllegalStateException ex)
            {
                // expected
            }
            signature.setByteRange(reserveByteRange);
            assertEquals(digestString, calculateDigestString(document
                    .saveIncrementalForExternalSigning(new ByteArrayOutputStream())
                    .getContent()));
        }
        finally
        {
            document.close();
        }
    }

    /**
     * Create a simple form PDF, sign it, reload it, change a field value, incrementally save it.
     * This must not break the signature, and the value and its display must have changed as
     * expected. Do this both for the old and new incremental save methods.
     */
    @Test
    public void testChangeFieldAfterSigningKeepsSignatureValid()
            throws IOException, GeneralSecurityException, CMSException, OperatorCreationException
    {
        File formFile = new File(OUT_DIR, outputFileName("SimpleForm"));
        File signedFile = new File(OUT_DIR, outputFileName("SimpleForm_signed"));
        File resavedFile1 =
                new File(OUT_DIR, outputFileName("SimpleForm_signed_incrementallyresaved1"));
        File resavedFile2 =
                new File(OUT_DIR, outputFileName("SimpleForm_signed_incrementallyresaved2"));

        createSimpleForm(formFile);
        signDetached(formFile, signedFile, null, externallySign);
        checkSignature(formFile, signedFile);

        BufferedImage oldImage;
        BufferedImage expectedImage1;
        PDDocument doc = PDDocument.load(signedFile);
        FileOutputStream fileOutputStream = new FileOutputStream(resavedFile1);
        try
        {
            oldImage = new PDFRenderer(doc).renderImage(0);

            PDField field = doc.getDocumentCatalog().getAcroForm().getField("SampleField");
            field.setValue("New Value 1");

            // PDFBOX-4509: only "Helv" font should be there
            Collection<COSName> fonts = (Collection<COSName>) field.getWidgets().get(0)
                    .getAppearance().getNormalAppearance().getAppearanceStream().getResources()
                    .getFontNames();
            assertTrue(fonts.contains(COSName.HELV));
            assertEquals(1, fonts.size());

            expectedImage1 = new PDFRenderer(doc).renderImage(0);
            assertImagesDiffer(oldImage, expectedImage1);

            // old style incremental save: create a "path" from the root to the objects that need
            // an update
            doc.getDocumentCatalog().getCOSObject().setNeedToBeUpdated(true);
            doc.getDocumentCatalog().getAcroForm().getCOSObject().setNeedToBeUpdated(true);
            field.getCOSObject().setNeedToBeUpdated(true);
            PDAppearanceDictionary appearance = field.getWidgets().get(0).getAppearance();
            appearance.getCOSObject().setNeedToBeUpdated(true);
            ((COSDictionary) appearance.getNormalAppearance().getCOSObject())
                    .setNeedToBeUpdated(true);
            doc.saveIncremental(fileOutputStream);
        }
        finally
        {
            fileOutputStream.close();
            doc.close();
        }
        checkSignature(formFile, resavedFile1);
        doc = PDDocument.load(resavedFile1);
        try
        {
            PDField field = doc.getDocumentCatalog().getAcroForm().getField("SampleField");
            assertEquals("New Value 1", field.getValueAsString());
            // equality proves that the appearance has been updated too
            assertImagesEqual(expectedImage1, new PDFRenderer(doc).renderImage(0));
        }
        finally
        {
            doc.close();
        }

        BufferedImage expectedImage2;
        doc = PDDocument.load(signedFile);
        fileOutputStream = new FileOutputStream(resavedFile2);
        try
        {
            PDField field = doc.getDocumentCatalog().getAcroForm().getField("SampleField");
            field.setValue("New Value 2");
            expectedImage2 = new PDFRenderer(doc).renderImage(0);
            assertImagesDiffer(oldImage, expectedImage2);

            // new style incremental save: add only the objects that have changed
            Set<COSDictionary> objectsToWrite = new HashSet<COSDictionary>();
            objectsToWrite.add(field.getCOSObject());
            objectsToWrite.add(field.getWidgets().get(0).getAppearance().getCOSObject());
            objectsToWrite.add((COSDictionary) field.getWidgets().get(0).getAppearance()
                    .getNormalAppearance().getCOSObject());
            doc.saveIncremental(fileOutputStream, objectsToWrite);
        }
        finally
        {
            fileOutputStream.close();
            doc.close();
        }
        checkSignature(formFile, resavedFile2);
        doc = PDDocument.load(resavedFile2);
        try
        {
            PDField field = doc.getDocumentCatalog().getAcroForm().getField("SampleField");
            assertEquals("New Value 2", field.getValueAsString());
            assertImagesEqual(expectedImage2, new PDFRenderer(doc).renderImage(0));
        }
        finally
        {
            doc.close();
        }
    }

    /**
     * PDFBOX-4784: with a fixed SecureRandom, signing an encrypted file twice gives the same
     * bytes; with the default one it doesn't.
     */
    @Test
    public void testFixedSecureRandomGivesReproducibleSignature() throws IOException
    {
        if (!externallySign)
        {
            return; // the parameter isn't used, run only once
        }

        Date signingTime = new Date();

        byte[] defaultSignedOne = signEncryptedForExternalSigning(null, signingTime);
        byte[] defaultSignedTwo = signEncryptedForExternalSigning(null, signingTime);
        assertFalse(Arrays.equals(defaultSignedOne, defaultSignedTwo));

        // a zero placeholder value for FixedSecureRandom is used
        // (a secure value should be provided for real use-cases)
        byte[] fixedRandomSignedOne = signEncryptedForExternalSigning(
                new FixedSecureRandom(new byte[128]), signingTime);
        byte[] fixedRandomSignedTwo = signEncryptedForExternalSigning(
                new FixedSecureRandom(new byte[128]), signingTime);
        assertArrayEquals(fixedRandomSignedOne, fixedRandomSignedTwo);
    }

    /**
     * PDFBOX-5521: a usage rights (UR3) signature must not interfere with signing.
     * PDFBOX-6071: sign a file whose /ByteRange is longer than the file.
     */
    @Test
    public void testSignDocumentWithUsageRightsSignature()
            throws IOException, GeneralSecurityException, CMSException, OperatorCreationException
    {
        File inFile = new File(TARGET_PDF_DIR, "PDFBOX-5521-santander_freistellungsauftrag.pdf");
        File outFile = new File(OUT_DIR,
                outputFileName("PDFBOX-5521-santander_freistellungsauftrag_signed"));
        signDetached(inFile, outFile, null, externallySign);
        checkSignature(inFile, outFile);

        byte[] ba = readFile(inFile);
        // change /ByteRange from [ 0 2490 14292 2385472] to [ 0 2490 14292 2985472]
        ba[2434] = '9';
        File inFile2 = new File(OUT_DIR,
                outputFileName("PDFBOX-6071-santander_freistellungsauftrag"));
        OutputStream os = new FileOutputStream(inFile2);
        try
        {
            os.write(ba);
        }
        finally
        {
            os.close();
        }
        File outFile2 = new File(OUT_DIR,
                outputFileName("PDFBOX-6071-santander_freistellungsauftrag_signed"));
        signDetached(inFile2, outFile2, null, externallySign);
        checkSignature(inFile2, outFile2);
    }

    /**
     * PDFBOX-6289: sign an encrypted PDF and check that the placeholder wasn't encrypted.
     */
    @Test
    public void testSignEncryptedFileKeepsPlaceholderUnencrypted()
            throws IOException, GeneralSecurityException, CMSException, OperatorCreationException
    {
        String password = "12345";
        File encryptedFile = new File(OUT_DIR, outputFileName("PDFBOX-6289-encrypted"));
        File signedFile = new File(OUT_DIR, outputFileName("PDFBOX-6289-encrypted_signed"));

        PDDocument doc = PDDocument.load(new File(IN_DIR, "sign_me.pdf"));
        try
        {
            StandardProtectionPolicy spp =
                    new StandardProtectionPolicy("owner", password, new AccessPermission());
            spp.setPreferAES(true);
            doc.protect(spp);
            doc.save(encryptedFile);
        }
        finally
        {
            doc.close();
        }

        signDetached(encryptedFile, signedFile, password, externallySign);

        checkSignature(encryptedFile, signedFile, password);

        doc = PDDocument.load(signedFile, password);
        try
        {
            byte[] contents = doc.getLastSignatureDictionary().getContents();
            for (int i = 1; i <= 5; ++i)
            {
                assertEquals(0, contents[contents.length - i]);
            }
        }
        finally
        {
            doc.close();
        }
    }

    private String outputFileName(String baseName)
    {
        return baseName + (externallySign ? "_ext" : "") + ".pdf";
    }

    private static PDSignature createSignature(String name, String location, String reason)
    {
        PDSignature signature = new PDSignature();
        signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
        signature.setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED);
        signature.setName(name);
        signature.setLocation(location);
        signature.setReason(reason);
        signature.setSignDate(Calendar.getInstance());
        return signature;
    }

    /**
     * Adds the signature to the document, saves it incrementally and signs it, either with the
     * {@link SignatureInterface} or with external signing.
     */
    private static void addSignatureAndSave(PDDocument doc, PDSignature signature,
            SignatureOptions signatureOptions, boolean externallySign, OutputStream output)
            throws IOException
    {
        if (externallySign)
        {
            doc.addSignature(signature, signatureOptions);
            ExternalSigningSupport externalSigning = doc.saveIncrementalForExternalSigning(output);
            externalSigning.setSignature(signer.sign(externalSigning.getContent()));
        }
        else
        {
            doc.addSignature(signature, signer, signatureOptions);
            doc.saveIncremental(output);
        }
    }

    private static void signDetached(File inFile, File outFile, String password,
            boolean externallySign) throws IOException
    {
        PDDocument doc = PDDocument.load(inFile, password);
        SignatureOptions signatureOptions = new SignatureOptions();
        FileOutputStream fos = new FileOutputStream(outFile);
        try
        {
            PDSignature signature = createSignature("Test User", "Test Location", "Testing");
            addSignatureAndSave(doc, signature, signatureOptions, externallySign, fos);
        }
        finally
        {
            fos.close();
            signatureOptions.close();
            doc.close();
        }
    }

    /**
     * Signs with a visible signature on the first page. If a field name is given, that existing
     * unsigned signature field is used, otherwise a new one is created.
     */
    private static void signVisible(File inFile, File outFile, int x, int y, String fieldName,
            boolean externallySign) throws IOException
    {
        PDDocument doc = PDDocument.load(inFile);
        InputStream imageStream = new FileInputStream(JPEG_FILE);
        SignatureOptions signatureOptions = new SignatureOptions();
        FileOutputStream fos = new FileOutputStream(outFile);
        try
        {
            PDVisibleSignDesigner designer = new PDVisibleSignDesigner(doc, imageStream, 1);
            designer.xAxis(x).yAxis(y).zoom(-50).adjustForRotation();
            PDVisibleSigProperties properties = new PDVisibleSigProperties();
            properties.signerName("name").signerLocation("location").signatureReason("Security")
                    .preferredSize(0).page(1).visualSignEnabled(true)
                    .setPdVisibleSignature(designer);
            properties.buildSignature();

            PDSignature signature = createSignature(properties.getSignerName(),
                    properties.getSignerLocation(), properties.getSignatureReason());
            if (fieldName != null)
            {
                PDSignatureField signatureField =
                        (PDSignatureField) doc.getDocumentCatalog().getAcroForm().getField(fieldName);
                assertNull(signatureField.getSignature());
                signatureField.getCOSObject().setItem(COSName.V, signature);
            }

            signatureOptions.setVisualSignature(properties.getVisibleSignature());
            signatureOptions.setPage(properties.getPage() - 1);
            addSignatureAndSave(doc, signature, signatureOptions, externallySign, fos);
        }
        finally
        {
            fos.close();
            signatureOptions.close();
            imageStream.close();
            doc.close();
        }
    }

    private static byte[] signEncryptedForExternalSigning(SecureRandom secureRandom,
            Date signingTime) throws IOException
    {
        PDDocument doc = PDDocument.load(new File(IN_DIR, "sign_me_protected.pdf"), " ");
        try
        {
            if (secureRandom != null)
            {
                doc.getEncryption().getSecurityHandler().setCustomSecureRandom(secureRandom);
            }

            PDSignature signature = new PDSignature();
            signature.setName("Test User");
            Calendar cal = Calendar.getInstance();
            cal.setTime(signingTime);
            signature.setSignDate(cal);

            doc.addSignature(signature);
            doc.setDocumentId(12345L);
            ExternalSigningSupport externalSigning =
                    doc.saveIncrementalForExternalSigning(new ByteArrayOutputStream());
            return IOUtils.toByteArray(externalSigning.getContent());
        }
        finally
        {
            doc.close();
        }
    }

    private static void createEmptySignatureForm(File file) throws IOException
    {
        PDDocument document = new PDDocument();
        try
        {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDAcroForm acroForm = createAcroForm(document);

            // gets the name "Signature1"
            PDSignatureField signatureField = new PDSignatureField(acroForm);
            PDAnnotationWidget widget = signatureField.getWidgets().get(0);
            widget.setRectangle(new PDRectangle(50, 650, 200, 50));
            widget.setPage(page);
            widget.setPrinted(true);
            page.getAnnotations().add(widget);
            acroForm.getFields().add(signatureField);

            document.save(file);
        }
        finally
        {
            document.close();
        }
    }

    private static void createSimpleForm(File file) throws IOException
    {
        PDDocument document = new PDDocument();
        try
        {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDAcroForm acroForm = createAcroForm(document);

            PDTextField textBox = new PDTextField(acroForm);
            textBox.setPartialName("SampleField");
            textBox.setDefaultAppearance("/Helv 12 Tf 0 0 1 rg");
            acroForm.getFields().add(textBox);

            PDAnnotationWidget widget = textBox.getWidgets().get(0);
            widget.setRectangle(new PDRectangle(50, 750, 200, 50));
            widget.setPage(page);
            widget.setPrinted(true);
            page.getAnnotations().add(widget);

            textBox.setValue("Sample field content");

            document.save(file);
        }
        finally
        {
            document.close();
        }
    }

    private static PDAcroForm createAcroForm(PDDocument document)
    {
        PDResources resources = new PDResources();
        resources.put(COSName.HELV, PDType1Font.HELVETICA);
        PDAcroForm acroForm = new PDAcroForm(document);
        document.getDocumentCatalog().setAcroForm(acroForm);
        acroForm.setDefaultResources(resources);
        acroForm.setDefaultAppearance("/Helv 0 Tf 0 g");
        return acroForm;
    }

    private static byte[] readFile(File file) throws IOException
    {
        InputStream is = new FileInputStream(file);
        try
        {
            return IOUtils.toByteArray(is);
        }
        finally
        {
            is.close();
        }
    }

    private static String calculateDigestString(InputStream inputStream)
            throws IOException, GeneralSecurityException
    {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return Hex.getString(md.digest(IOUtils.toByteArray(inputStream)));
    }

    private static void assertImagesDiffer(BufferedImage image1, BufferedImage image2)
    {
        assertEquals(image1.getWidth(), image2.getWidth());
        assertEquals(image1.getHeight(), image2.getHeight());
        assertEquals(image1.getType(), image2.getType());
        int[] data1 = ((DataBufferInt) image1.getRaster().getDataBuffer()).getData();
        int[] data2 = ((DataBufferInt) image2.getRaster().getDataBuffer()).getData();
        assertEquals(data1.length, data2.length);
        assertFalse(Arrays.equals(data1, data2));
    }

    private static void assertImagesEqual(BufferedImage expected, BufferedImage actual)
    {
        assertEquals(expected.getWidth(), actual.getWidth());
        assertEquals(expected.getHeight(), actual.getHeight());
        assertEquals(expected.getType(), actual.getType());
        assertArrayEquals(((DataBufferInt) expected.getRaster().getDataBuffer()).getData(),
                ((DataBufferInt) actual.getRaster().getDataBuffer()).getData());
    }

    private static void checkSignature(File origFile, File signedFile)
            throws IOException, GeneralSecurityException, CMSException, OperatorCreationException
    {
        checkSignature(origFile, signedFile, null);
    }

    /**
     * Checks the page structure and every signature of the signed file. This check fails with a
     * file created with the code before PDFBOX-3011 was solved.
     */
    private static void checkSignature(File origFile, File signedFile, String password)
            throws IOException, GeneralSecurityException, CMSException, OperatorCreationException
    {
        String origPageKey;
        PDDocument document = PDDocument.load(origFile, password);
        try
        {
            origPageKey = document.getDocumentCatalog().getCOSObject().getItem(COSName.PAGES)
                    .toString();
        }
        finally
        {
            document.close();
        }
        byte[] totalFileContent = readFile(signedFile);
        document = PDDocument.load(signedFile, password);
        try
        {
            // early detection of problems in the page structure
            int p = 0;
            PDPageTree pageTree = document.getPages();
            for (PDPage page : pageTree)
            {
                assertEquals(p, pageTree.indexOf(page));
                ++p;
            }

            // PDFBOX-4261: check that object number stays the same
            assertEquals(origPageKey,
                    document.getDocumentCatalog().getCOSObject().getItem(COSName.PAGES).toString());

            List<PDSignature> signatureDictionaries = document.getSignatureDictionaries();
            assertFalse("no signature found", signatureDictionaries.isEmpty());
            for (PDSignature sig : signatureDictionaries)
            {
                byte[] contents = sig.getContents();

                // getSignedContent() must bring the same content from an InputStream
                // and from a byte array
                byte[] signedContent1 =
                        sig.getSignedContent(new ByteArrayInputStream(totalFileContent));
                byte[] signedContent2 = sig.getSignedContent(totalFileContent);
                assertArrayEquals(signedContent1, signedContent2);

                // all getContents() methods must return the same content
                assertArrayEquals(contents, sig.getContents(totalFileContent));
                InputStream is = new FileInputStream(signedFile);
                try
                {
                    assertArrayEquals(contents, sig.getContents(is));
                }
                finally
                {
                    is.close();
                }

                CMSSignedData signedData = new CMSSignedData(
                        new CMSProcessableByteArray(signedContent1),
                        new ByteArrayInputStream(contents));
                Store<X509CertificateHolder> certificatesStore = signedData.getCertificates();
                SignerInformation signerInformation =
                        signedData.getSignerInfos().getSigners().iterator().next();
                @SuppressWarnings("unchecked")
                Collection<X509CertificateHolder> matches = certificatesStore
                        .getMatches((Selector<X509CertificateHolder>) signerInformation.getSID());
                X509CertificateHolder certificateHolder = matches.iterator().next();
                assertArrayEquals(signer.getCertificate().getEncoded(),
                        certificateHolder.getEncoded());
                assertNull("unexpected unsigned attributes, e.g. a timestamp",
                        signerInformation.getUnsignedAttributes());
                assertTrue("Signature verification failed", signerInformation.verify(
                        new JcaSimpleSignerInfoVerifierBuilder().build(certificateHolder)));
            }
        }
        finally
        {
            document.close();
        }
    }
}
