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
package org.apache.pdfbox.tools;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.fdf.FDFDocument;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests how the command-line tools handle encrypted documents.
 */
public class EncryptedDocumentTest
{
    private static final String OWNER = "owner";
    private static final String USER = "user";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private File dir;
    private final PrintStream originalErr = System.err;
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @Before
    public void setUp()
    {
        dir = folder.getRoot();
        err.reset();
        System.setErr(new PrintStream(err));
    }

    @After
    public void restoreStreams()
    {
        System.setErr(originalErr);
    }

    @Test
    public void testDecryptNeedsOwnerPassword() throws IOException
    {
        // all permissions are granted, but that doesn't replace the owner password
        File in = createEncrypted("all.pdf", new AccessPermission());
        File out = new File(dir, "out.pdf");
        try
        {
            Decrypt.main(new String[] { "-password", USER, in.getPath(), out.getPath() });
            fail("decrypted with the user password");
        }
        catch (IOException e)
        {
            // expected
        }
        assertFalse(out.exists());

        Decrypt.main(new String[] { "-password", OWNER, in.getPath(), out.getPath() });
        assertNotEncrypted(out);
    }

    @Test
    public void testDecodeAndDecompressNeedOwnerPassword() throws IOException
    {
        File in = createEncrypted("all.pdf", new AccessPermission());
        File out = new File(dir, "out.pdf");
        try
        {
            WriteDecodedDoc.main(new String[] { "-password", USER, in.getPath(), out.getPath() });
            fail("decoded with the user password");
        }
        catch (IOException e)
        {
            // expected
        }
        assertFalse(out.exists());
        DecompressObjectstreams.main(new String[] { "-password", USER, in.getPath(), out.getPath() });
        assertFalse(out.exists());

        WriteDecodedDoc.main(new String[] { "-password", OWNER, in.getPath(), out.getPath() });
        assertNotEncrypted(out);
        DecompressObjectstreams.main(new String[] { "-password", OWNER, in.getPath(), out.getPath() });
        assertNotEncrypted(out);
    }

    @Test
    public void testSplit() throws IOException
    {
        AccessPermission noAssembly = new AccessPermission();
        noAssembly.setCanAssembleDocument(false);
        File restricted = createEncrypted("restricted.pdf", noAssembly);
        assertRefused(new String[] { "-password", USER, restricted.getPath() }, "split");
        assertFalse(new File(dir, "restricted-1.pdf").exists());

        AccessPermission noExtraction = new AccessPermission();
        noExtraction.setCanExtractContent(false);
        File in = createEncrypted("in.pdf", noExtraction);

        // the user password keeps the encryption, with a random owner password
        PDFSplit.main(new String[] { "-password", USER, in.getPath() });
        assertTrue(err.toString().contains("random owner password"));
        File part = new File(dir, "in-1.pdf");
        assertUserAccess(part, USER, noExtraction);
        try
        {
            PDDocument.load(part, OWNER).close();
            fail("the owner password of the input was kept");
        }
        catch (InvalidPasswordException e)
        {
            // expected
        }

        // the owner password is kept if given
        PDFSplit.main(new String[] { "-password", USER, "-ownerPassword", OWNER, in.getPath() });
        assertUserAccess(part, USER, noExtraction);
        assertOwnerAccess(part, OWNER);

        // a wrong owner password is refused
        assertTrue(part.delete());
        assertRefused(new String[] { "-password", USER, "-ownerPassword", USER, in.getPath() },
                "split");
        assertFalse(part.exists());
    }

    @Test
    public void testMerge() throws IOException
    {
        AccessPermission noExtraction = new AccessPermission();
        noExtraction.setCanExtractContent(false);
        AccessPermission noModification = new AccessPermission();
        noModification.setCanModify(false);
        File in1 = createEncrypted("in1.pdf", noExtraction);
        File in2 = createEncrypted("in2.pdf", noModification);
        File out = new File(dir, "out.pdf");

        // the output only grants what both inputs grant
        PDFMerger.main(new String[] { "-password", USER, in1.getPath(), in2.getPath(),
                out.getPath() });
        AccessPermission expected = new AccessPermission();
        expected.setCanExtractContent(false);
        expected.setCanModify(false);
        assertUserAccess(out, USER, expected);
        PDDocument doc = PDDocument.load(out, USER);
        try
        {
            assertEquals(4, doc.getNumberOfPages());
        }
        finally
        {
            doc.close();
        }

        AccessPermission noAssembly = new AccessPermission();
        noAssembly.setCanAssembleDocument(false);
        File restricted = createEncrypted("restricted.pdf", noAssembly);
        assertTrue(out.delete());
        assertRefused(new String[] { "-password", USER, in1.getPath(), restricted.getPath(),
                out.getPath() }, "merge");
        assertFalse(out.exists());
    }

    @Test
    public void testOverlay() throws IOException
    {
        AccessPermission noModification = new AccessPermission();
        noModification.setCanModify(false);
        File restricted = createEncrypted("restricted.pdf", noModification);
        File overlay = createEncrypted("overlay.pdf", new AccessPermission(), "Overlay text");
        File out = new File(dir, "out.pdf");
        assertRefused(new String[] { restricted.getPath(), overlay.getPath(), "-password", USER,
                out.getPath() }, "overlay");
        assertFalse(out.exists());

        AccessPermission noPrinting = new AccessPermission();
        noPrinting.setCanPrint(false);
        File in = createEncrypted("in.pdf", noPrinting);
        OverlayPDF.main(new String[] { in.getPath(), overlay.getPath(), "-password", USER,
                out.getPath() });
        assertUserAccess(out, USER, noPrinting);
        PDDocument doc = PDDocument.load(out, USER);
        try
        {
            assertTrue(new PDFTextStripper().getText(doc).contains("Overlay text"));
        }
        finally
        {
            doc.close();
        }

        AccessPermission noExtraction = new AccessPermission();
        noExtraction.setCanExtractContent(false);
        File restrictedOverlay = createEncrypted("restrictedOverlay.pdf", noExtraction);
        assertTrue(out.delete());
        assertRefused(new String[] { in.getPath(), restrictedOverlay.getPath(), "-password", USER,
                out.getPath() }, "overlay");
        assertFalse(out.exists());
    }

    @Test
    public void testFormData() throws IOException
    {
        File fdf = new File(dir, "data.fdf");
        FDFDocument fdfDocument = new FDFDocument();
        try
        {
            fdfDocument.save(fdf);
        }
        finally
        {
            fdfDocument.close();
        }
        File out = new File(dir, "out.pdf");

        AccessPermission noFillIn = new AccessPermission();
        noFillIn.setCanFillInForm(false);
        File restricted = createEncrypted("restricted.pdf", noFillIn);
        assertRefused(new String[] { "-password", USER, restricted.getPath(), fdf.getPath(),
                out.getPath() }, "import:fdf");
        assertFalse(out.exists());

        AccessPermission noExtraction = new AccessPermission();
        noExtraction.setCanExtractContent(false);
        File in = createEncrypted("in.pdf", noExtraction);
        ImportFDF.main(new String[] { "-password", USER, in.getPath(), fdf.getPath(),
                out.getPath() });
        assertUserAccess(out, USER, noExtraction);

        File outFdf = new File(dir, "out.fdf");
        assertRefused(new String[] { "-password", USER, in.getPath(), outFdf.getPath() },
                "export:fdf");
        assertFalse(outFdf.exists());
    }

    @Test
    public void testRender() throws IOException
    {
        AccessPermission noExtraction = new AccessPermission();
        noExtraction.setCanExtractContent(false);
        File in = createEncrypted("in.pdf", noExtraction);
        assertRefused(new String[] { "-password", USER, in.getPath() }, "render");
        assertFalse(new File(dir, "in1.jpg").exists());
    }

    private static void assertRefused(String[] args, String tool) throws IOException
    {
        try
        {
            if ("split".equals(tool))
            {
                PDFSplit.main(args);
            }
            else if ("merge".equals(tool))
            {
                PDFMerger.main(args);
            }
            else if ("overlay".equals(tool))
            {
                OverlayPDF.main(args);
            }
            else if ("import:fdf".equals(tool))
            {
                ImportFDF.main(args);
            }
            else if ("export:fdf".equals(tool))
            {
                ExportFDF.main(args);
            }
            else
            {
                PDFToImage.main(args);
            }
            fail(tool + " wasn't refused");
        }
        catch (InvalidPasswordException e)
        {
            throw e;
        }
        catch (IOException e)
        {
            // expected
        }
    }

    private File createEncrypted(String name, AccessPermission permission) throws IOException
    {
        return createEncrypted(name, permission, null);
    }

    private File createEncrypted(String name, AccessPermission permission, String text)
            throws IOException
    {
        File file = new File(dir, name);
        PDDocument doc = new PDDocument();
        try
        {
            doc.addPage(new PDPage());
            doc.addPage(new PDPage());
            if (text != null)
            {
                PDPageContentStream cs = new PDPageContentStream(doc, doc.getPage(0));
                cs.beginText();
                cs.setFont(PDType1Font.HELVETICA, 12);
                cs.newLineAtOffset(100, 700);
                cs.showText(text);
                cs.endText();
                cs.close();
            }
            StandardProtectionPolicy policy = new StandardProtectionPolicy(OWNER, USER, permission);
            policy.setEncryptionKeyLength(256);
            doc.protect(policy);
            doc.save(file);
        }
        finally
        {
            doc.close();
        }
        return file;
    }

    private static void assertNotEncrypted(File file) throws IOException
    {
        PDDocument doc = PDDocument.load(file);
        try
        {
            assertFalse(doc.isEncrypted());
        }
        finally
        {
            doc.close();
        }
    }

    private static void assertUserAccess(File file, String password, AccessPermission expected)
            throws IOException
    {
        PDDocument doc = PDDocument.load(file, password);
        try
        {
            assertTrue(doc.isEncrypted());
            AccessPermission ap = doc.getCurrentAccessPermission();
            assertTrue("opened with the owner password", ap.isReadOnly());
            assertEquals(expected.getPermissionBytes(), ap.getPermissionBytes());
        }
        finally
        {
            doc.close();
        }
    }

    private static void assertOwnerAccess(File file, String password) throws IOException
    {
        PDDocument doc = PDDocument.load(file, password);
        try
        {
            assertTrue(doc.isEncrypted());
            assertFalse("not opened with the owner password",
                    doc.getCurrentAccessPermission().isReadOnly());
        }
        finally
        {
            doc.close();
        }
    }
}
